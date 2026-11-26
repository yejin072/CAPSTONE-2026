"""Read-only, indexed access to the CareMate DUR SQLite database.

The database is treated as immutable at runtime. Each method opens a read-only
SQLite connection, uses the on-disk indexes, fetches a bounded result set, and
closes the connection. It never loads the complete DUR tables into Python.
"""
from __future__ import annotations

import os
import sqlite3
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator, Sequence


EXPECTED_SCHEMA_VERSION = 2
SQLITE_CACHE_KIB = 8192
MAX_ITEM_CODES = 100
MAX_RESULT_ROWS = 5000
COMBINATION_RULE_TYPE = "combination_prohibition"


class DurDatabaseError(RuntimeError):
    """Raised when the configured DUR database is missing or invalid."""


def default_database_path() -> Path:
    configured = os.getenv("DUR_DB_PATH")
    if configured:
        return Path(configured).expanduser().resolve()
    return Path(__file__).resolve().with_name("dur_compact.db")


def _normalize_codes(values: Sequence[str]) -> list[str]:
    normalized: list[str] = []
    seen: set[str] = set()

    for value in values:
        if value is None:
            continue
        code = str(value).strip()
        if not code or code in seen:
            continue
        seen.add(code)
        normalized.append(code)

    if len(normalized) > MAX_ITEM_CODES:
        raise ValueError(
            f"한 번에 조회할 품목코드는 최대 {MAX_ITEM_CODES}개입니다."
        )

    return normalized


def _validate_limit(limit: int) -> int:
    if not isinstance(limit, int) or not 1 <= limit <= MAX_RESULT_ROWS:
        raise ValueError(f"조회 limit은 1~{MAX_RESULT_ROWS} 범위여야 합니다.")
    return limit


class DurRepository:
    """Small repository for exact-key DUR lookups."""

    def __init__(self, db_path: str | Path | None = None):
        self.db_path = (
            Path(db_path).expanduser().resolve()
            if db_path is not None
            else default_database_path()
        )

    @contextmanager
    def _connection(self) -> Iterator[sqlite3.Connection]:
        if not self.db_path.is_file():
            raise DurDatabaseError(
                "DUR SQLite 파일을 찾을 수 없습니다: "
                f"{self.db_path}. DUR_DB_PATH 환경변수를 확인하세요."
            )

        # immutable=1 is appropriate only because the runtime DB is deployed
        # as a read-only, versioned file and is never modified in-place.
        uri = self.db_path.as_uri() + "?mode=ro&immutable=1"
        connection: sqlite3.Connection | None = None

        try:
            connection = sqlite3.connect(
                uri,
                uri=True,
                timeout=5.0,
                check_same_thread=True,
            )
            connection.row_factory = sqlite3.Row
            connection.execute("PRAGMA query_only = ON")
            connection.execute(f"PRAGMA cache_size = -{SQLITE_CACHE_KIB}")
            connection.execute("PRAGMA mmap_size = 0")

            version = connection.execute(
                "PRAGMA user_version"
            ).fetchone()[0]
            if version != EXPECTED_SCHEMA_VERSION:
                raise DurDatabaseError(
                    "DUR DB 스키마 버전이 맞지 않습니다. "
                    f"기대값={EXPECTED_SCHEMA_VERSION}, 실제값={version}"
                )

            yield connection
        except sqlite3.Error as error:
            raise DurDatabaseError(
                f"DUR SQLite 조회 중 오류가 발생했습니다: {error}"
            ) from error
        finally:
            if connection is not None:
                connection.close()

    @staticmethod
    def _rows_as_dicts(
        cursor: sqlite3.Cursor,
    ) -> list[dict[str, object]]:
        return [dict(row) for row in cursor.fetchall()]

    def get_rules_for_items(
        self,
        item_seqs: Sequence[str],
        *,
        include_combination_counterparts: bool = True,
        rule_types: Sequence[str] | None = None,
        limit: int = 500,
    ) -> list[dict[str, object]]:
        """Return rules attached to supplied items using separate indexed scans.

        The direct item lookup uses idx_dur_rules_item_seq. The optional
        combination-counterpart lookup uses the mixture_item_seq index.
        Results are deduplicated by the row id and bounded by limit.
        """
        codes = _normalize_codes(item_seqs)
        if not codes:
            return []

        limit = _validate_limit(limit)
        normalized_types: list[str] | None = None

        if rule_types is not None:
            normalized_types = list(
                dict.fromkeys(
                    str(value).strip()
                    for value in rule_types
                    if str(value).strip()
                )
            )
            if not normalized_types:
                return []

        placeholders = ", ".join("?" for _ in codes)
        type_filter = ""
        type_parameters: list[object] = []

        if normalized_types is not None:
            type_placeholders = ", ".join("?" for _ in normalized_types)
            type_filter = f" AND rule_type IN ({type_placeholders})"
            type_parameters = list(normalized_types)

        with self._connection() as connection:
            # First branch: rows where one of the supplied products is ITEM_SEQ.
            direct_sql = (
                "SELECT * FROM dur_rules "
                f"WHERE item_seq IN ({placeholders})"
                + type_filter
                + " ORDER BY id LIMIT ?"
            )
            direct_parameters = list(codes) + type_parameters + [limit]
            direct_rows = self._rows_as_dicts(
                connection.execute(direct_sql, direct_parameters)
            )

            rows_by_id = {
                int(row["id"]): row
                for row in direct_rows
            }

            # Second branch: rows where a supplied product is the mixture side.
            allow_counterpart_lookup = (
                include_combination_counterparts
                and (
                    normalized_types is None
                    or COMBINATION_RULE_TYPE in normalized_types
                )
            )

            if allow_counterpart_lookup:
                counterpart_sql = (
                    "SELECT * FROM dur_rules "
                    f"WHERE rule_type = ? AND mixture_item_seq IN ({placeholders}) "
                    "ORDER BY id LIMIT ?"
                )
                counterpart_parameters = (
                    [COMBINATION_RULE_TYPE] + list(codes) + [limit]
                )
                counterpart_rows = self._rows_as_dicts(
                    connection.execute(
                        counterpart_sql,
                        counterpart_parameters,
                    )
                )
                for row in counterpart_rows:
                    rows_by_id[int(row["id"])] = row

            ordered = [
                rows_by_id[row_id]
                for row_id in sorted(rows_by_id)
            ]
            return ordered[:limit]

    def get_rule_counts_for_item(
        self,
        item_seq: str,
        *,
        include_combination_counterparts: bool = True,
    ) -> dict[str, int]:
        """Count every distinct rule row related to one exact product code.

        The query includes rows where the code is ITEM_SEQ and, optionally,
        combination-prohibition rows where it is MIXTURE_ITEM_SEQ. UNION
        deduplicates a row if the code happens to occur on both sides.
        Only grouped counts are returned; full rule rows are not loaded.
        """
        code = str(item_seq).strip()
        if not code:
            return {}

        if include_combination_counterparts:
            matched_rows_sql = """
                SELECT id, rule_type
                FROM dur_rules
                WHERE item_seq = ?

                UNION

                SELECT id, rule_type
                FROM dur_rules
                WHERE rule_type = ?
                  AND mixture_item_seq = ?
            """
            parameters: tuple[object, ...] = (
                code,
                COMBINATION_RULE_TYPE,
                code,
            )
        else:
            matched_rows_sql = """
                SELECT id, rule_type
                FROM dur_rules
                WHERE item_seq = ?
            """
            parameters = (code,)

        sql = f"""
            SELECT rule_type, COUNT(*) AS rule_count
            FROM ({matched_rows_sql}) AS matched_rules
            GROUP BY rule_type
            ORDER BY rule_type
        """

        with self._connection() as connection:
            rows = connection.execute(sql, parameters).fetchall()
            return {
                str(row["rule_type"]): int(row["rule_count"])
                for row in rows
            }

    def get_combination_prohibitions(
        self,
        item_seq_a: str,
        item_seq_b: str,
        *,
        limit: int = 100,
    ) -> list[dict[str, object]]:
        """Find an exact combination pair in either orientation.

        Two equality searches are combined with UNION ALL so SQLite can use
        all three columns of idx_dur_rules_pair for each orientation instead
        of scanning the complete combination-prohibition prefix.
        """
        code_a = str(item_seq_a).strip()
        code_b = str(item_seq_b).strip()
        if not code_a or not code_b:
            return []

        limit = _validate_limit(limit)
        sql = """
            SELECT *
            FROM dur_rules
            WHERE rule_type = ?
              AND item_seq = ?
              AND mixture_item_seq = ?

            UNION ALL

            SELECT *
            FROM dur_rules
            WHERE rule_type = ?
              AND item_seq = ?
              AND mixture_item_seq = ?

            LIMIT ?
        """
        parameters = (
            COMBINATION_RULE_TYPE,
            code_a,
            code_b,
            COMBINATION_RULE_TYPE,
            code_b,
            code_a,
            limit,
        )

        with self._connection() as connection:
            cursor = connection.execute(sql, parameters)
            return self._rows_as_dicts(cursor)

    def get_product_info(
        self,
        item_seq: str,
        *,
        limit: int = 20,
    ) -> list[dict[str, object]]:
        """Return DUR product metadata for one exact ITEM_SEQ."""
        code = str(item_seq).strip()
        if not code:
            return []

        limit = _validate_limit(limit)
        sql = """
            SELECT *
            FROM dur_product_info
            WHERE item_seq = ?
            ORDER BY id
            LIMIT ?
        """

        with self._connection() as connection:
            cursor = connection.execute(sql, (code, limit))
            return self._rows_as_dicts(cursor)

    def get_import_summary(self) -> list[dict[str, object]]:
        """Return the nine small import audit records, not the DUR datasets."""
        with self._connection() as connection:
            cursor = connection.execute(
                """
                SELECT api_name, api_total_count, fetched_count,
                       matched_count, unmatched_count, status
                FROM dur_import_runs
                ORDER BY id
                """
            )
            return self._rows_as_dicts(cursor)

    def explain_pair_lookup(self) -> list[str]:
        """Return query plans for both indexed orientations of a pair lookup."""
        sql = """
            EXPLAIN QUERY PLAN
            SELECT *
            FROM dur_rules
            WHERE rule_type = ?
              AND item_seq = ?
              AND mixture_item_seq = ?

            UNION ALL

            SELECT *
            FROM dur_rules
            WHERE rule_type = ?
              AND item_seq = ?
              AND mixture_item_seq = ?

            LIMIT 100
        """
        with self._connection() as connection:
            rows = connection.execute(
                sql,
                (
                    COMBINATION_RULE_TYPE,
                    "197900070",
                    "202603242",
                    COMBINATION_RULE_TYPE,
                    "202603242",
                    "197900070",
                ),
            ).fetchall()
            return [str(row[3]) for row in rows]
