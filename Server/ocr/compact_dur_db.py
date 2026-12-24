"""Build a compact SQLite copy of dur.db without duplicated raw_json columns.

- Reads the original database in read-only mode.
- Copies every other column from all four tables.
- Recreates indexes after data transfer.
- Verifies row counts and exact values for every retained column.
- Runs PRAGMA integrity_check.
- Writes dur_compact.db separately; never overwrites dur.db.
"""
from __future__ import annotations

import argparse
import os
import re
import shutil
import sqlite3
from pathlib import Path


TABLES = (
    "dur_rules",
    "dur_product_info",
    "dur_import_runs",
    "dur_import_pages",
)
BATCH_SIZE = 2000
COMMIT_EVERY = 20000


def get_columns(connection: sqlite3.Connection, table: str) -> list[str]:
    rows = connection.execute(f"PRAGMA table_info({table})").fetchall()
    return [row[1] for row in rows]


def get_order_columns(connection: sqlite3.Connection, table: str) -> list[str]:
    rows = connection.execute(f"PRAGMA table_info({table})").fetchall()
    primary_keys = sorted(
        ((row[5], row[1]) for row in rows if row[5]),
        key=lambda item: item[0],
    )
    if primary_keys:
        return [name for _, name in primary_keys]
    if "id" in get_columns(connection, table):
        return ["id"]
    raise RuntimeError(f"{table}: 안정적인 행 비교용 기본키를 찾지 못했습니다.")


def create_compact_schema(
    connection: sqlite3.Connection,
    schema_path: Path,
) -> list[str]:
    schema = schema_path.read_text(encoding="utf-8")

    # raw_json duplicates values already represented by normalized columns.
    # The original source values have already been exported to the verified
    # dur_original.jsonl.gz archive outside the repository.
    schema, removed = re.subn(
        r",\s*raw_json TEXT NOT NULL",
        "",
        schema,
        flags=re.IGNORECASE,
    )
    if removed != 2:
        raise RuntimeError(
            f"스키마에서 raw_json 컬럼을 2개 제거해야 하지만 {removed}개만 찾았습니다."
        )

    # Build indexes after copying rows, which is faster for a large import.
    index_statements = re.findall(
        r"CREATE INDEX IF NOT EXISTS .*?;",
        schema,
        flags=re.IGNORECASE | re.DOTALL,
    )
    schema_without_indexes = re.sub(
        r"CREATE INDEX IF NOT EXISTS .*?;",
        "",
        schema,
        flags=re.IGNORECASE | re.DOTALL,
    )

    connection.executescript(schema_without_indexes)

    for table in ("dur_rules", "dur_product_info"):
        if "raw_json" in get_columns(connection, table):
            raise RuntimeError(f"{table}에 raw_json 컬럼이 남아 있습니다.")

    return index_statements


def copy_table(
    source: sqlite3.Connection,
    target: sqlite3.Connection,
    table: str,
) -> int:
    source_columns = get_columns(source, table)
    target_columns = get_columns(target, table)

    expected_columns = [name for name in source_columns if name != "raw_json"]
    if target_columns != expected_columns:
        raise RuntimeError(
            f"{table} 컬럼 구성이 예상과 다릅니다.\n"
            f"원본에서 raw_json 제외: {expected_columns}\n"
            f"대상: {target_columns}"
        )

    columns_sql = ", ".join(f'"{name}"' for name in target_columns)
    placeholders = ", ".join("?" for _ in target_columns)

    select_sql = f"SELECT {columns_sql} FROM {table}"
    insert_sql = (
        f"INSERT INTO {table} ({columns_sql}) "
        f"VALUES ({placeholders})"
    )

    expected_count = source.execute(
        f"SELECT COUNT(*) FROM {table}"
    ).fetchone()[0]

    print(f"\n[{table}] {expected_count:,}건 복사 시작", flush=True)

    source_cursor = source.execute(select_sql)
    copied = 0

    while True:
        rows = source_cursor.fetchmany(BATCH_SIZE)
        if not rows:
            break

        target.executemany(insert_sql, rows)
        copied += len(rows)

        if copied % COMMIT_EVERY == 0 or copied == expected_count:
            target.commit()
            print(
                f"  {copied:,}/{expected_count:,}건",
                flush=True,
            )

    if copied != expected_count:
        raise RuntimeError(
            f"{table} 복사 건수 불일치: {copied:,}/{expected_count:,}"
        )

    return copied


def verify_table(
    source: sqlite3.Connection,
    target: sqlite3.Connection,
    table: str,
) -> int:
    source_columns = [name for name in get_columns(source, table) if name != "raw_json"]
    target_columns = get_columns(target, table)

    if source_columns != target_columns:
        raise RuntimeError(f"{table}: 검증 중 컬럼 불일치")

    source_count = source.execute(
        f"SELECT COUNT(*) FROM {table}"
    ).fetchone()[0]
    target_count = target.execute(
        f"SELECT COUNT(*) FROM {table}"
    ).fetchone()[0]

    if source_count != target_count:
        raise RuntimeError(
            f"{table}: 행 수 불일치 {source_count:,}/{target_count:,}"
        )

    columns_sql = ", ".join(f'"{name}"' for name in source_columns)
    order_sql = ", ".join(
        f'"{name}"' for name in get_order_columns(source, table)
    )

    source_cursor = source.execute(
        f"SELECT {columns_sql} FROM {table} ORDER BY {order_sql}"
    )
    target_cursor = target.execute(
        f"SELECT {columns_sql} FROM {table} ORDER BY {order_sql}"
    )

    compared = 0
    while True:
        source_rows = source_cursor.fetchmany(BATCH_SIZE)
        target_rows = target_cursor.fetchmany(BATCH_SIZE)

        if not source_rows and not target_rows:
            break

        if source_rows != target_rows:
            # Locate the first mismatching record for diagnostics.
            for offset, (left, right) in enumerate(zip(source_rows, target_rows)):
                if left != right:
                    raise RuntimeError(
                        f"{table}: {compared + offset + 1:,}번째 행 값 불일치"
                    )
            raise RuntimeError(f"{table}: 검증 중 행 수가 달라졌습니다.")

        compared += len(source_rows)

    print(f"{table}: {compared:,}건 · 보존 컬럼 전체 값 일치", flush=True)
    return compared


def main() -> int:
    parser = argparse.ArgumentParser(
        description="기존 DUR DB에서 raw_json을 제외한 압축형 SQLite 생성"
    )
    parser.add_argument(
        "--source",
        default="Server/ocr/dur.db",
        help="기존 원본 DB 경로",
    )
    parser.add_argument(
        "--output",
        default="Server/ocr/dur_compact.db",
        help="새 DB 경로 (원본 DB와 별도 파일)",
    )
    parser.add_argument(
        "--reset",
        action="store_true",
        help="이전 실패로 남은 dur_compact_building.db만 삭제",
    )
    args = parser.parse_args()

    script_dir = Path(__file__).resolve().parent
    repo_root = script_dir.parents[1]
    source_path = (repo_root / args.source).resolve()
    output_path = (repo_root / args.output).resolve()
    building_path = output_path.with_name(
        output_path.stem + "_building" + output_path.suffix
    )
    schema_path = script_dir / "dur_schema.sql"

    if not source_path.is_file():
        print(f"원본 DB가 없습니다: {source_path}")
        return 2
    if not schema_path.is_file():
        print(f"스키마 파일이 없습니다: {schema_path}")
        return 2
    if source_path == output_path or source_path == building_path:
        print("출력 파일은 원본 DB와 다른 경로여야 합니다.")
        return 2
    if output_path.exists():
        print("새 DB 파일이 이미 있어 덮어쓰지 않고 중단합니다.")
        print(output_path)
        return 2
    if building_path.exists() and not args.reset:
        print("이전 실행의 building 파일이 있습니다.")
        print(building_path)
        print("내용을 확인한 뒤 다시 만들려면 --reset을 사용하세요.")
        return 2
    if args.reset and building_path.exists():
        building_path.unlink()

    output_path.parent.mkdir(parents=True, exist_ok=True)
    free_bytes = shutil.disk_usage(output_path.parent).free

    print("========== DUR 압축형 DB 생성 ==========")
    print("원본:", source_path)
    print("원본 크기: %.1f MiB" % (source_path.stat().st_size / 1024 / 1024))
    print("새 DB:", output_path)
    print("임시 DB:", building_path)
    print("남은 디스크 공간: %.2f GiB" % (free_bytes / 1024**3))
    print("제외할 중복 컬럼: dur_rules.raw_json, dur_product_info.raw_json")
    print("기존 dur.db 수정/삭제: 없음")

    source = None
    target = None
    success = False

    try:
        source_uri = source_path.as_uri() + "?mode=ro"
        source = sqlite3.connect(source_uri, uri=True)
        source.execute("PRAGMA query_only = ON")

        target = sqlite3.connect(str(building_path), timeout=120)
        target.execute("PRAGMA busy_timeout = 120000")
        target.execute("PRAGMA synchronous = NORMAL")
        target.execute("PRAGMA journal_mode = DELETE")

        index_statements = create_compact_schema(target, schema_path)

        source_tables = {
            row[0]
            for row in source.execute(
                "SELECT name FROM sqlite_master WHERE type='table'"
            )
        }
        missing_tables = set(TABLES) - source_tables
        if missing_tables:
            raise RuntimeError(
                "원본 DB에 필수 테이블이 없습니다: "
                + ", ".join(sorted(missing_tables))
            )

        copied_counts = {}
        for table in TABLES:
            copied_counts[table] = copy_table(source, target, table)

        print("\n========== 인덱스 생성 ==========", flush=True)
        for statement in index_statements:
            target.execute(statement)
        target.commit()
        print(f"인덱스 {len(index_statements)}개 생성 완료")

        print("\n========== 원본과 데이터 전체 대조 ==========", flush=True)
        for table in TABLES:
            verify_table(source, target, table)

        print("\n========== SQLite 무결성 검사 ==========", flush=True)
        result = target.execute("PRAGMA integrity_check").fetchone()[0]
        if result != "ok":
            raise RuntimeError(f"새 DB 무결성 검사 실패: {result}")
        print("integrity_check: ok")

        target_version = target.execute(
            "PRAGMA user_version"
        ).fetchone()[0]
        print("SQLite schema version:", target_version)

        source.close()
        source = None
        target.close()
        target = None

        if output_path.exists():
            raise FileExistsError(
                f"최종 출력 경로가 이미 생성되어 반영하지 않았습니다: {output_path}"
            )
        os.replace(building_path, output_path)
        success = True

        compact_size = output_path.stat().st_size
        source_size = source_path.stat().st_size

        print("\n========== 최종 결과 ==========")
        for table, count in copied_counts.items():
            print(f"{table}: {count:,}건")
        print("원본 DB 크기: %.1f MiB" % (source_size / 1024 / 1024))
        print("새 DB 크기: %.1f MiB" % (compact_size / 1024 / 1024))
        print(
            "절감 용량: %.1f MiB"
            % ((source_size - compact_size) / 1024 / 1024)
        )
        print("새 DB:", output_path)
        print("기존 dur.db는 그대로 보존했습니다.")
        return 0

    except KeyboardInterrupt:
        print("\n사용자가 중단했습니다. 기존 dur.db는 변경되지 않았습니다.")
        print("중간 파일:", building_path)
        return 130
    except Exception as error:
        print(f"\n압축형 DB 생성 실패: {error}")
        print("기존 dur.db는 변경되지 않았습니다.")
        print("중간 파일은 진단을 위해 보존했습니다:", building_path)
        return 1
    finally:
        if source is not None:
            source.close()
        if target is not None:
            target.close()


if __name__ == "__main__":
    raise SystemExit(main())