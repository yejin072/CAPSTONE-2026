"""Import all 9 MFDS DUR APIs into a local SQLite database.

- Sequential requests only; default page size is 500.
- Every source row is preserved in raw_json, including rows not linked to drug_data.json.
- Progress is committed page by page and can be resumed after interruption.
- Data is built in dur_building.db and moved to dur.db only after all APIs finish.
- This script does not change drug_data.json or the Flask application.
"""
from __future__ import annotations

import argparse
import json
import math
import os
import sqlite3
import time
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

import requests


BASE_URL = (
    "https://apis.data.go.kr/1471000/"
    "DURPrdlstInfoService03/"
)

# key, Korean label, API operation, table type, stable rule type
APIS = [
    ("combination_prohibition", "병용금기", "getUsjntTabooInfoList03", "rule", True),
    ("age_prohibition", "특정연령대금기", "getSpcifyAgrdeTabooInfoList03", "rule", False),
    ("elderly_caution", "노인주의", "getOdsnAtentInfoList03", "rule", False),
    ("pregnancy_prohibition", "임부금기", "getPwnmTabooInfoList03", "rule", False),
    ("efficacy_duplication", "효능군중복", "getEfcyDplctInfoList03", "rule", False),
    ("dosage_caution", "용량주의", "getCpctyAtentInfoList03", "rule", False),
    ("duration_caution", "투여기간주의", "getMdctnPdAtentInfoList03", "rule", False),
    ("tablet_splitting_caution", "서방정분할주의", "getSeobangjeongPartitnAtentInfoList03", "rule", False),
    ("dur_product_info", "DUR품목정보", "getDurPrdlstInfoList03", "product", False),
]

RULE_COLUMNS = [
    "rule_type", "dur_seq",
    "item_seq", "item_name", "item_entp_name", "item_link_status",
    "ingr_code", "ingr_name", "ingr_eng_name",
    "mixture_dur_seq", "mixture_item_seq", "mixture_item_name",
    "mixture_entp_name", "mixture_link_status",
    "mixture_ingr_code", "mixture_ingr_name", "mixture_ingr_eng_name",
    "type_code", "type_name", "mix_type", "mix", "main_ingr",
    "effect_name", "sers_name", "form_code", "form_name",
    "form_code_name", "etc_otc_code", "etc_otc_name",
    "class_code", "class_name", "prohbt_content", "remark",
    "notification_date", "item_permit_date", "mixture_item_permit_date",
    "change_date", "mixture_change_date", "bizrno",
    "source_api", "source_page", "imported_at", "raw_json",
]

PRODUCT_COLUMNS = [
    "item_seq", "item_name", "entp_name", "item_permit_date",
    "etc_otc_code", "class_no", "chart", "bar_code", "material_name",
    "ee_doc_id", "ud_doc_id", "nb_doc_id", "insert_file",
    "storage_method", "valid_term", "reexam_target", "reexam_date",
    "pack_unit", "edi_code", "cancel_date", "cancel_name",
    "type_code", "type_name", "change_date", "bizrno",
    "item_link_status", "source_api", "source_page", "imported_at",
    "raw_json",
]


def now_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def local_name(tag: str) -> str:
    return tag.split("}")[-1]


def find_text(root: ET.Element, wanted: str) -> str | None:
    for element in root.iter():
        if local_name(element.tag) == wanted:
            return element.text
    return None


def item_to_dict(item: ET.Element) -> dict[str, str | None]:
    values: dict[str, str | None] = {}
    for child in item:
        values[local_name(child.tag)] = child.text
    return values


def clean_code(value: str | None) -> str | None:
    if value is None:
        return None
    value = str(value).strip()
    return value if value else None


def link_status(value: str | None, known_item_seqs: set[str]) -> str:
    code = clean_code(value)
    if code is None:
        return "missing_item_seq"
    if code in known_item_seqs:
        return "matched"
    return "not_in_drug_data"


def pick(row: dict[str, str | None], *keys: str) -> str | None:
    for key in keys:
        value = row.get(key)
        if value is not None and str(value).strip() != "":
            return value
    return None


def make_rule_record(
    row: dict[str, str | None],
    rule_type: str,
    operation: str,
    page_no: int,
    imported_at: str,
    known_item_seqs: set[str],
    is_combination: bool,
) -> dict[str, object]:
    mixture_seq = clean_code(row.get("MIXTURE_ITEM_SEQ"))
    return {
        "rule_type": rule_type,
        "dur_seq": row.get("DUR_SEQ"),
        "item_seq": clean_code(row.get("ITEM_SEQ")),
        "item_name": row.get("ITEM_NAME"),
        "item_entp_name": row.get("ENTP_NAME"),
        "item_link_status": link_status(row.get("ITEM_SEQ"), known_item_seqs),
        "ingr_code": clean_code(row.get("INGR_CODE")),
        "ingr_name": pick(row, "INGR_KOR_NAME", "INGR_NAME"),
        "ingr_eng_name": row.get("INGR_ENG_NAME"),
        "mixture_dur_seq": row.get("MIXTURE_DUR_SEQ"),
        "mixture_item_seq": mixture_seq,
        "mixture_item_name": row.get("MIXTURE_ITEM_NAME"),
        "mixture_entp_name": row.get("MIXTURE_ENTP_NAME"),
        "mixture_link_status": (
            link_status(mixture_seq, known_item_seqs)
            if is_combination else "not_applicable"
        ),
        "mixture_ingr_code": clean_code(row.get("MIXTURE_INGR_CODE")),
        "mixture_ingr_name": pick(
            row, "MIXTURE_INGR_KOR_NAME", "MIXTURE_INGR_NAME"
        ),
        "mixture_ingr_eng_name": row.get("MIXTURE_INGR_ENG_NAME"),
        "type_code": row.get("TYPE_CODE"),
        "type_name": row.get("TYPE_NAME"),
        "mix_type": row.get("MIX_TYPE"),
        "mix": row.get("MIX"),
        "main_ingr": row.get("MAIN_INGR"),
        "effect_name": row.get("EFFECT_NAME"),
        "sers_name": row.get("SERS_NAME"),
        "form_code": row.get("FORM_CODE"),
        "form_name": row.get("FORM_NAME"),
        "form_code_name": row.get("FORM_CODE_NAME"),
        "etc_otc_code": row.get("ETC_OTC_CODE"),
        "etc_otc_name": row.get("ETC_OTC_NAME"),
        "class_code": row.get("CLASS_CODE"),
        "class_name": row.get("CLASS_NAME"),
        "prohbt_content": row.get("PROHBT_CONTENT"),
        "remark": row.get("REMARK"),
        "notification_date": row.get("NOTIFICATION_DATE"),
        "item_permit_date": row.get("ITEM_PERMIT_DATE"),
        "mixture_item_permit_date": row.get("MIXTURE_ITEM_PERMIT_DATE"),
        "change_date": row.get("CHANGE_DATE"),
        "mixture_change_date": row.get("MIXTURE_CHANGE_DATE"),
        "bizrno": row.get("BIZRNO"),
        "source_api": operation,
        "source_page": page_no,
        "imported_at": imported_at,
        "raw_json": json.dumps(row, ensure_ascii=False, separators=(",", ":")),
    }


def make_product_record(
    row: dict[str, str | None],
    operation: str,
    page_no: int,
    imported_at: str,
    known_item_seqs: set[str],
) -> dict[str, object]:
    return {
        "item_seq": clean_code(row.get("ITEM_SEQ")),
        "item_name": row.get("ITEM_NAME"),
        "entp_name": row.get("ENTP_NAME"),
        "item_permit_date": row.get("ITEM_PERMIT_DATE"),
        "etc_otc_code": row.get("ETC_OTC_CODE"),
        "class_no": row.get("CLASS_NO"),
        "chart": row.get("CHART"),
        "bar_code": row.get("BAR_CODE"),
        "material_name": row.get("MATERIAL_NAME"),
        "ee_doc_id": row.get("EE_DOC_ID"),
        "ud_doc_id": row.get("UD_DOC_ID"),
        "nb_doc_id": row.get("NB_DOC_ID"),
        "insert_file": row.get("INSERT_FILE"),
        "storage_method": row.get("STORAGE_METHOD"),
        "valid_term": row.get("VALID_TERM"),
        "reexam_target": row.get("REEXAM_TARGET"),
        "reexam_date": row.get("REEXAM_DATE"),
        "pack_unit": row.get("PACK_UNIT"),
        "edi_code": row.get("EDI_CODE"),
        "cancel_date": row.get("CANCEL_DATE"),
        "cancel_name": row.get("CANCEL_NAME"),
        "type_code": row.get("TYPE_CODE"),
        "type_name": row.get("TYPE_NAME"),
        "change_date": row.get("CHANGE_DATE"),
        "bizrno": row.get("BIZRNO"),
        "item_link_status": link_status(row.get("ITEM_SEQ"), known_item_seqs),
        "source_api": operation,
        "source_page": page_no,
        "imported_at": imported_at,
        "raw_json": json.dumps(row, ensure_ascii=False, separators=(",", ":")),
    }


def request_page(
    session: requests.Session,
    operation: str,
    api_key: str,
    page_no: int,
    page_size: int,
    retries: int,
) -> tuple[int, list[dict[str, str | None]]]:
    url = BASE_URL + operation
    params = {
        "serviceKey": api_key,
        "pageNo": str(page_no),
        "numOfRows": str(page_size),
        "type": "xml",
    }

    for attempt in range(retries + 1):
        try:
            response = session.get(url, params=params, timeout=(20, 90))
            response.raise_for_status()
            root = ET.fromstring(response.content)

            result_code = find_text(root, "resultCode")
            result_message = find_text(root, "resultMsg")
            if result_code and result_code != "00":
                raise RuntimeError(
                    f"{operation} page {page_no}: "
                    f"API resultCode={result_code}, message={result_message}"
                )

            total_text = find_text(root, "totalCount")
            if total_text is None:
                raise RuntimeError(
                    f"{operation} page {page_no}: totalCount가 응답에 없습니다."
                )

            total_count = int(total_text)
            items = [
                item_to_dict(element)
                for element in root.iter()
                if local_name(element.tag) == "item"
            ]
            return total_count, items

        except (requests.RequestException, ET.ParseError) as error:
            if attempt >= retries:
                raise
            wait_seconds = min(2 ** attempt, 30)
            print(
                f"  재시도 {attempt + 1}/{retries}: {error} "
                f"({wait_seconds}초 후 재요청)",
                flush=True,
            )
            time.sleep(wait_seconds)

    raise RuntimeError("페이지 요청을 완료하지 못했습니다.")


def load_known_item_seqs(data_path: Path) -> set[str]:
    if not data_path.exists():
        raise FileNotFoundError(f"기존 품목 파일이 없습니다: {data_path}")

    with data_path.open("r", encoding="utf-8") as file:
        records = json.load(file)

    if not isinstance(records, list):
        raise ValueError("drug_data.json 최상위 구조가 리스트가 아닙니다.")

    return {
        str(record["item_seq"]).strip()
        for record in records
        if isinstance(record, dict) and record.get("item_seq") is not None
    }


def initialize_database(db_path: Path, schema_path: Path, reset: bool) -> sqlite3.Connection:
    if reset and db_path.exists():
        db_path.unlink()

    existed = db_path.exists()
    connection = sqlite3.connect(str(db_path), timeout=60)
    connection.execute("PRAGMA foreign_keys = ON")
    connection.execute("PRAGMA busy_timeout = 60000")

    if existed:
        version = connection.execute("PRAGMA user_version").fetchone()[0]
        if version != 2:
            connection.close()
            raise RuntimeError(
                f"임시 DB 스키마 버전이 {version}입니다. "
                "기존 임시 DB를 보존하려면 이름을 바꾸고, "
                "처음부터 다시 만들려면 --reset을 사용하세요."
            )
    else:
        schema_text = schema_path.read_text(encoding="utf-8")
        connection.executescript(schema_text)
        connection.commit()

    return connection


def insert_page(
    connection: sqlite3.Connection,
    table: str,
    columns: list[str],
    records: list[dict[str, object]],
) -> None:
    if not records:
        return

    column_sql = ", ".join(columns)
    placeholder_sql = ", ".join("?" for _ in columns)
    sql = f"INSERT INTO {table} ({column_sql}) VALUES ({placeholder_sql})"
    values = [tuple(record[column] for column in columns) for record in records]
    connection.executemany(sql, values)


def import_one_api(
    connection: sqlite3.Connection,
    session: requests.Session,
    api_key: str,
    api_info: tuple[str, str, str, str, bool],
    page_size: int,
    retries: int,
    pause: float,
    known_item_seqs: set[str],
) -> None:
    key, label, operation, table_kind, is_combination = api_info

    existing_run = connection.execute(
        "SELECT api_total_count, page_size, status, fetched_count "
        "FROM dur_import_runs WHERE api_name = ?",
        (key,),
    ).fetchone()

    if existing_run and existing_run[2] == "completed":
        print(
            f"\n[{label}] 이미 완료되어 건너뜀 "
            f"({existing_run[3]}/{existing_run[0]}건)",
            flush=True,
        )
        return

    total_count, first_page_items = request_page(
        session, operation, api_key, 1, page_size, retries
    )

    if existing_run:
        old_total, old_page_size = existing_run[0], existing_run[1]
        if old_total != total_count:
            raise RuntimeError(
                f"{label}: 이어받기 중 API totalCount가 바뀌었습니다 "
                f"({old_total} -> {total_count}). "
                "기존 임시 DB와 새 API 데이터가 섞이지 않도록 중단했습니다. "
                "처음부터 다시 받으려면 --reset을 사용하세요."
            )
        if old_page_size != page_size:
            raise RuntimeError(
                f"{label}: 기존 임시 DB page_size={old_page_size}, "
                f"현재 요청 page_size={page_size}가 다릅니다. "
                "같은 값으로 실행하거나 --reset을 사용하세요."
            )
    else:
        connection.execute(
            """
            INSERT INTO dur_import_runs (
                api_name, started_at, api_total_count, page_size,
                fetched_count, matched_count, unmatched_count,
                failed_count, status, notes
            ) VALUES (?, ?, ?, ?, 0, 0, 0, 0, 'in_progress', NULL)
            """,
            (key, now_iso(), total_count, page_size),
        )
        connection.commit()

    page_count = math.ceil(total_count / page_size) if total_count else 0
    saved_pages = {
        row[0]
        for row in connection.execute(
            "SELECT page_no FROM dur_import_pages WHERE api_name = ?",
            (key,),
        ).fetchall()
    }

    print(
        f"\n========== {label} =========="
        f"\n전체 {total_count:,}건 / {page_count:,}페이지 "
        f"/ 이미 저장된 페이지 {len(saved_pages):,}개",
        flush=True,
    )

    fetched_this_run = 0

    for page_no in range(1, page_count + 1):
        if page_no in saved_pages:
            continue

        if page_no == 1:
            page_total, rows = total_count, first_page_items
        else:
            page_total, rows = request_page(
                session, operation, api_key, page_no, page_size, retries
            )

        if page_total != total_count:
            raise RuntimeError(
                f"{label} page {page_no}: 수집 중 totalCount가 변경됨 "
                f"({total_count} -> {page_total})."
            )

        expected_count = min(page_size, total_count - (page_no - 1) * page_size)
        if len(rows) != expected_count:
            raise RuntimeError(
                f"{label} page {page_no}: 예상 {expected_count}건, "
                f"실제 {len(rows)}건. 불완전한 페이지는 저장하지 않았습니다."
            )

        timestamp = now_iso()
        if table_kind == "rule":
            records = [
                make_rule_record(
                    row=row,
                    rule_type=key,
                    operation=operation,
                    page_no=page_no,
                    imported_at=timestamp,
                    known_item_seqs=known_item_seqs,
                    is_combination=is_combination,
                )
                for row in rows
            ]
            insert_page(connection, "dur_rules", RULE_COLUMNS, records)
            matched_count = sum(
                record["item_link_status"] == "matched"
                for record in records
            )
            unmatched_count = len(records) - matched_count
        else:
            records = [
                make_product_record(
                    row=row,
                    operation=operation,
                    page_no=page_no,
                    imported_at=timestamp,
                    known_item_seqs=known_item_seqs,
                )
                for row in rows
            ]
            insert_page(connection, "dur_product_info", PRODUCT_COLUMNS, records)
            matched_count = sum(
                record["item_link_status"] == "matched"
                for record in records
            )
            unmatched_count = len(records) - matched_count

        connection.execute(
            """
            INSERT INTO dur_import_pages (
                api_name, page_no, fetched_count, completed_at
            ) VALUES (?, ?, ?, ?)
            """,
            (key, page_no, len(rows), timestamp),
        )
        connection.execute(
            """
            UPDATE dur_import_runs
            SET fetched_count = fetched_count + ?,
                matched_count = matched_count + ?,
                unmatched_count = unmatched_count + ?,
                status = 'in_progress'
            WHERE api_name = ?
            """,
            (len(rows), matched_count, unmatched_count, key),
        )
        connection.commit()

        fetched_this_run += len(rows)

        if page_no == 1 or page_no % 10 == 0 or page_no == page_count:
            total_saved = connection.execute(
                "SELECT fetched_count FROM dur_import_runs WHERE api_name = ?",
                (key,),
            ).fetchone()[0]
            print(
                f"  페이지 {page_no:,}/{page_count:,} 완료 "
                f"| 이번 실행 {fetched_this_run:,}건 "
                f"| 누적 {total_saved:,}/{total_count:,}건",
                flush=True,
            )

        if pause > 0 and page_no < page_count:
            time.sleep(pause)

    final_count = connection.execute(
        "SELECT fetched_count FROM dur_import_runs WHERE api_name = ?",
        (key,),
    ).fetchone()[0]

    if final_count != total_count:
        raise RuntimeError(
            f"{label}: 저장 건수 {final_count}건이 API 전체 건수 "
            f"{total_count}건과 일치하지 않습니다."
        )

    connection.execute(
        """
        UPDATE dur_import_runs
        SET completed_at = ?, status = 'completed'
        WHERE api_name = ?
        """,
        (now_iso(), key),
    )
    connection.commit()
    print(f"[{label}] 완료: {final_count:,}건", flush=True)


def print_audit(connection: sqlite3.Connection) -> None:
    print("\n========== 수집 결과 요약 ==========")
    for row in connection.execute(
        """
        SELECT api_name, api_total_count, fetched_count,
               matched_count, unmatched_count, status
        FROM dur_import_runs
        ORDER BY id
        """
    ):
        print(
            f"{row[0]}: {row[2]:,}/{row[1]:,}건 "
            f"| 연결 {row[3]:,} | 미연결 {row[4]:,} | {row[5]}"
        )

    combo = connection.execute(
        """
        SELECT
            COUNT(*),
            SUM(CASE WHEN mixture_link_status = 'matched' THEN 1 ELSE 0 END),
            SUM(CASE WHEN mixture_link_status = 'not_in_drug_data' THEN 1 ELSE 0 END),
            SUM(CASE WHEN mixture_link_status = 'missing_item_seq' THEN 1 ELSE 0 END)
        FROM dur_rules
        WHERE rule_type = 'combination_prohibition'
        """
    ).fetchone()
    print("\n병용금기 상대 품목코드 연결:")
    print(
        f"전체 {combo[0]:,}건 | 연결 {combo[1] or 0:,}건 "
        f"| 미연결 {combo[2] or 0:,}건 | 코드 누락 {combo[3] or 0:,}건"
    )

    print("\n========== 기존 품목과 연결되지 않은 예시 ==========")
    for row in connection.execute(
        """
        SELECT rule_type, item_seq, item_name
        FROM dur_rules
        WHERE item_link_status != 'matched'
        LIMIT 20
        """
    ):
        print(f"{row[0]} | ITEM_SEQ={row[1]} | {row[2]}")

    for row in connection.execute(
        """
        SELECT item_seq, item_name
        FROM dur_product_info
        WHERE item_link_status != 'matched'
        LIMIT 20
        """
    ):
        print(f"dur_product_info | ITEM_SEQ={row[0]} | {row[1]}")

    print("\n========== 기존 품목과 연결되지 않은 병용 상대 예시 ==========")
    for row in connection.execute(
        """
        SELECT item_seq, mixture_item_seq, item_name, mixture_item_name
        FROM dur_rules
        WHERE rule_type = 'combination_prohibition'
          AND mixture_link_status != 'matched'
        LIMIT 20
        """
    ):
        print(
            f"{row[0]} ({row[2]}) <-> "
            f"{row[1]} ({row[3]})"
        )

    rule_count = connection.execute(
        "SELECT COUNT(*) FROM dur_rules"
    ).fetchone()[0]
    product_count = connection.execute(
        "SELECT COUNT(*) FROM dur_product_info"
    ).fetchone()[0]
    print("\nDUR 규칙 행:", f"{rule_count:,}")
    print("DUR 품목정보 행:", f"{product_count:,}")
    print("총 저장 행:", f"{rule_count + product_count:,}")

def main() -> int:
    parser = argparse.ArgumentParser(
        description="MFDS DUR API 9종을 페이지별로 SQLite에 수집"
    )
    parser.add_argument("--page-size", type=int, default=500)
    parser.add_argument("--pause", type=float, default=0.2)
    parser.add_argument("--retries", type=int, default=5)
    parser.add_argument(
        "--reset",
        action="store_true",
        help="dur_building.db만 삭제하고 수집을 처음부터 다시 시작",
    )
    parser.add_argument(
        "--replace",
        action="store_true",
        help="수집 완료 후 기존 dur.db가 있으면 새 DB로 교체",
    )
    args = parser.parse_args()

    if not 1 <= args.page_size <= 500:
        print("--page-size는 1~500으로 지정해 주세요. (검증한 최대 페이지 크기: 500)")
        return 2
    if args.pause < 0:
        print("--pause는 0 이상이어야 합니다.")
        return 2
    if args.retries < 0:
        print("--retries는 0 이상이어야 합니다.")
        return 2

    api_key = os.getenv("DUR_API_KEY")
    if not api_key:
        print("환경변수 DUR_API_KEY가 설정되어 있지 않습니다.")
        return 2

    script_dir = Path(__file__).resolve().parent
    source_path = script_dir / "drug_data.json"
    schema_path = script_dir / "dur_schema.sql"
    output_path = script_dir / "dur.db"
    building_path = script_dir / "dur_building.db"

    if output_path.exists() and not args.replace:
        print(
            f"{output_path}가 이미 있습니다. 기존 DB를 보호하기 위해 중단합니다. "
            "교체하려는 경우에만 --replace를 추가하세요."
        )
        return 2

    try:
        known_item_seqs = load_known_item_seqs(source_path)
    except (OSError, json.JSONDecodeError, ValueError, TypeError) as error:
        print(f"drug_data.json을 읽지 못했습니다: {error}")
        return 2

    if not schema_path.exists():
        print(f"SQLite 스키마 파일이 없습니다: {schema_path}")
        return 2

    print("CareMate DUR 전체 데이터 수집")
    print("기존 품목 수:", f"{len(known_item_seqs):,}")
    print("API 개수:", len(APIS))
    print("페이지 크기:", args.page_size)
    print("요청 간 대기:", args.pause, "초")
    print("임시 DB:", building_path)
    print("최종 DB:", output_path)
    print("기존 drug_data.json 수정: 없음")
    print("연결되지 않는 DUR 행도 원본 그대로 저장: 예")

    connection = None
    session = requests.Session()
    session.headers.update({"User-Agent": "CareMate-DUR-Data-Importer/1.0"})

    try:
        connection = initialize_database(
            building_path, schema_path, args.reset
        )

        for api_info in APIS:
            import_one_api(
                connection=connection,
                session=session,
                api_key=api_key,
                api_info=api_info,
                page_size=args.page_size,
                retries=args.retries,
                pause=args.pause,
                known_item_seqs=known_item_seqs,
            )

        incomplete = connection.execute(
            "SELECT COUNT(*) FROM dur_import_runs WHERE status != 'completed'"
        ).fetchone()[0]
        if incomplete:
            raise RuntimeError(f"완료되지 않은 API가 {incomplete}개 있습니다.")

        integrity = connection.execute("PRAGMA integrity_check").fetchone()[0]
        if integrity != "ok":
            raise RuntimeError(f"SQLite 무결성 검사 실패: {integrity}")

        print_audit(connection)
        connection.close()
        connection = None
        session.close()

        # Only replace the final DB after all APIs and integrity checks pass.
        os.replace(building_path, output_path)
        print("\n전체 수집 및 검증 완료")
        print("최종 DB:", output_path)
        print("DB 크기:", f"{output_path.stat().st_size / (1024 * 1024):.1f} MiB")
        return 0

    except KeyboardInterrupt:
        print(
            "\n사용자가 중단했습니다. 완료된 페이지는 임시 DB에 저장되어 있습니다. "
            "같은 명령으로 다시 실행하면 이어받습니다."
        )
        return 130
    except Exception as error:
        print(f"\n수집 중단: {error}")
        print(
            "완료된 페이지는 dur_building.db에 보존되어 있습니다. "
            "원인이 일시적이면 같은 명령으로 다시 실행하세요. "
            "API totalCount가 바뀌었다는 오류라면 --reset으로 새로 수집해야 합니다."
        )
        return 1
    finally:
        if connection is not None:
            connection.close()
        session.close()


if __name__ == "__main__":
    raise SystemExit(main())