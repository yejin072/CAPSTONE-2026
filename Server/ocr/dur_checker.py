"""Preliminary DUR rule retrieval for a list of recognized prescription medicines.

This module retrieves official DUR records. It deliberately does not make a
clinical safety decision: patient-specific applicability and structured dose
interpretation require additional verified logic.
"""
from __future__ import annotations

from datetime import date
from itertools import combinations
from typing import Any, Mapping, Sequence


RULE_TYPE_LABELS = {
    "combination_prohibition": "병용금기",
    "age_prohibition": "특정연령대금기",
    "elderly_caution": "노인주의",
    "pregnancy_prohibition": "임부금기",
    "breastfeeding_caution": "수유부주의",
    "efficacy_duplication": "효능군중복",
    "dosage_caution": "용량주의",
    "duration_caution": "투여기간주의",
    "tablet_splitting_caution": "서방정분할주의",
}

SINGLE_ITEM_RULE_TYPES = (
    "age_prohibition",
    "elderly_caution",
    "pregnancy_prohibition",
    "breastfeeding_caution",
    "efficacy_duplication",
    "dosage_caution",
    "duration_caution",
    "tablet_splitting_caution",
)

RESULT_LIMIT_PER_MEDICINE = 5000
RESULT_LIMIT_PER_PAIR = 5000


def _clean(value: Any) -> str:
    if value is None:
        return ""
    return str(value).strip()


class DurChecker:
    """Collect DUR records for recognized medicines without auto-clearing risk."""

    def __init__(self, repository: Any):
        self.repository = repository

    def _resolve_medicine(
        self,
        item_seq: str,
        supplied_name: str,
    ) -> dict[str, str]:
        name = supplied_name
        if not name:
            product_rows = self.repository.get_product_info(item_seq, limit=1)
            if product_rows:
                name = _clean(product_rows[0].get("item_name"))

        return {
            "item_seq": item_seq,
            "item_name": name or "(DUR 품목정보에서 이름을 찾지 못함)",
        }

    @staticmethod
    def _single_rule_view(row: Mapping[str, Any]) -> dict[str, Any]:
        rule_type = _clean(row.get("rule_type"))
        return {
            "rule_type": rule_type,
            "rule_type_label": RULE_TYPE_LABELS.get(rule_type, rule_type),
            "dur_seq": row.get("dur_seq"),
            "item_seq": row.get("item_seq"),
            "item_name": row.get("item_name"),
            "ingredient_code": row.get("ingr_code"),
            "ingredient_name": row.get("ingr_name"),
            "type_code": row.get("type_code"),
            "type_name": row.get("type_name"),
            "effect_name": row.get("effect_name"),
            "form_name": row.get("form_name"),
            "prohbt_content": row.get("prohbt_content"),
            "remark": row.get("remark"),
            "source_api": row.get("source_api"),
        }

    @staticmethod
    def _combination_rule_view(
        row: Mapping[str, Any],
        code_a: str,
        code_b: str,
        medicine_by_code: Mapping[str, Mapping[str, str]],
    ) -> dict[str, Any]:
        row_item_code = _clean(row.get("item_seq"))
        row_mixture_code = _clean(row.get("mixture_item_seq"))

        if row_item_code == code_a and row_mixture_code == code_b:
            ingr_a = row.get("ingr_name")
            ingr_b = row.get("mixture_ingr_name")
            ingr_code_a = row.get("ingr_code")
            ingr_code_b = row.get("mixture_ingr_code")
            dur_a = row.get("dur_seq")
            dur_b = row.get("mixture_dur_seq")
        else:
            ingr_a = row.get("mixture_ingr_name")
            ingr_b = row.get("ingr_name")
            ingr_code_a = row.get("mixture_ingr_code")
            ingr_code_b = row.get("ingr_code")
            dur_a = row.get("mixture_dur_seq")
            dur_b = row.get("dur_seq")

        medicine_a = medicine_by_code[code_a]
        medicine_b = medicine_by_code[code_b]

        return {
            "medicine_a": dict(medicine_a),
            "medicine_b": dict(medicine_b),
            "ingredient_a": ingr_a,
            "ingredient_b": ingr_b,
            "ingredient_code_a": ingr_code_a,
            "ingredient_code_b": ingr_code_b,
            "dur_seq_a": dur_a,
            "dur_seq_b": dur_b,
            "prohbt_content": row.get("prohbt_content"),
            "remark": row.get("remark"),
            "source_api": row.get("source_api"),
        }

    @staticmethod
    def _combination_dedup_key(
        rule: Mapping[str, Any],
        code_a: str,
        code_b: str,
    ) -> tuple[str, ...]:
        """Group identical warnings while retaining every source DUR ID pair.

        Different DUR_SEQ pairs can resolve to the same product pair,
        ingredients, contraindication text, and condition note. They should
        remain traceable in source_rule_ids, but need not create identical
        repeated warnings in the user-facing result.
        """
        return (
            code_a,
            code_b,
            _clean(rule.get("ingredient_code_a")),
            _clean(rule.get("ingredient_code_b")),
            _clean(rule.get("ingredient_a")).casefold(),
            _clean(rule.get("ingredient_b")).casefold(),
            _clean(rule.get("prohbt_content")),
            _clean(rule.get("remark")),
        )

    def check_new_medicines_against_current(
        self,
        new_medicines: Sequence[Mapping[str, Any]],
        current_medicines: Sequence[Mapping[str, Any]],
    ) -> dict[str, Any]:
        """Compare newly prescribed medicines with Firestore medication schedules.

        New items accept the OCR response keys (약품코드/약품명/복용시작일/
        복용종료일). Existing Firestore documents accept medicineCode/title/
        startDate/endDate. ISO date intervals are inclusive.

        Pairwise DUR checks run only when the two treatment periods overlap.
        If a period is missing or malformed, the pair is conservatively checked
        and a date warning is returned instead of silently ignoring a drug.
        """

        def validate_group(value: Any, label: str) -> Sequence[Mapping[str, Any]]:
            if isinstance(value, (str, bytes)) or not isinstance(value, Sequence):
                raise ValueError(f"{label}는 약품 정보 딕셔너리의 목록이어야 합니다.")
            return value

        def parse_iso_date(value: Any) -> date | None:
            text = _clean(value)
            if not text:
                return None
            try:
                return date.fromisoformat(text)
            except ValueError:
                return None

        def periods_overlap(
            new_item: Mapping[str, str],
            current_item: Mapping[str, str],
        ) -> tuple[bool, bool]:
            new_start = parse_iso_date(new_item.get("start_date"))
            new_end = parse_iso_date(new_item.get("end_date"))
            current_start = parse_iso_date(current_item.get("start_date"))
            current_end = parse_iso_date(current_item.get("end_date"))

            if None in (new_start, new_end, current_start, current_end):
                return True, False

            if new_start > new_end or current_start > current_end:
                return True, False

            return (
                new_start <= current_end and current_start <= new_end,
                True,
            )

        new_input = validate_group(new_medicines, "new_medicines")
        current_input = validate_group(current_medicines, "current_medicines")

        def make_group(
            items: Sequence[Mapping[str, Any]],
            label: str,
        ) -> tuple[
            dict[str, dict[str, str]],
            dict[str, list[dict[str, str]]],
            list[dict[str, Any]],
        ]:
            by_code: dict[str, dict[str, str]] = {}
            periods_by_code: dict[str, list[dict[str, str]]] = {}
            errors: list[dict[str, Any]] = []

            for index, item in enumerate(items):
                if not isinstance(item, Mapping):
                    errors.append({
                        "group": label,
                        "index": index,
                        "reason": "약품 정보가 딕셔너리 형식이 아닙니다.",
                    })
                    continue

                code = _clean(
                    item.get("약품코드")
                    or item.get("item_seq")
                    or item.get("medicineCode")
                )
                name = _clean(
                    item.get("약품명")
                    or item.get("item_name")
                    or item.get("title")
                )
                start_date = _clean(
                    item.get("복용시작일")
                    or item.get("startDate")
                    or item.get("start_date")
                )
                end_date = _clean(
                    item.get("복용종료일")
                    or item.get("endDate")
                    or item.get("end_date")
                )

                if not code:
                    errors.append({
                        "group": label,
                        "index": index,
                        "reason": "약품코드(ITEM_SEQ)가 없어 DUR 조회에서 제외했습니다.",
                        "item_name": name,
                    })
                    continue

                if code not in by_code:
                    by_code[code] = self._resolve_medicine(code, name)
                    periods_by_code[code] = []

                # A user may have multiple Firestore schedule documents for
                # the same product code. Preserve every interval instead of
                # silently using only the first one.
                periods_by_code[code].append({
                    "start_date": start_date,
                    "end_date": end_date,
                })

            return by_code, periods_by_code, errors

        new_by_code, new_periods_by_code, new_errors = make_group(
            new_input,
            "new",
        )
        current_by_code, current_periods_by_code, current_errors = make_group(
            current_input,
            "current",
        )
        input_errors = new_errors + current_errors

        single_item_rules: list[dict[str, Any]] = []
        for item_seq in new_by_code:
            rows = self.repository.get_rules_for_items(
                [item_seq],
                include_combination_counterparts=False,
                rule_types=SINGLE_ITEM_RULE_TYPES,
                limit=RESULT_LIMIT_PER_MEDICINE,
            )
            single_item_rules.extend(
                self._single_rule_view(row) for row in rows
            )

        combination_rules_by_key: dict[
            tuple[str, ...], dict[str, Any]
        ] = {}
        same_product_by_code: dict[str, dict[str, Any]] = {}
        overlapping_current_codes: set[str] = set()
        non_overlapping_pair_count = 0
        unknown_date_pair_count = 0
        date_check_warnings: list[dict[str, str]] = []

        for new_code, new_item in new_by_code.items():
            for current_code, current_item in current_by_code.items():
                period_results = [
                    periods_overlap(new_period, current_period)
                    for new_period in new_periods_by_code[new_code]
                    for current_period in current_periods_by_code[current_code]
                ]
                has_known_overlap = any(
                    overlap and dates_known
                    for overlap, dates_known in period_results
                )
                has_unknown_period = any(
                    not dates_known
                    for _, dates_known in period_results
                )
                overlap = has_known_overlap or has_unknown_period
                dates_known = has_known_overlap

                if not overlap:
                    non_overlapping_pair_count += 1
                    continue

                overlapping_current_codes.add(current_code)
                if not dates_known:
                    unknown_date_pair_count += 1
                    date_check_warnings.append({
                        "new_item": new_item["item_name"],
                        "current_item": current_item["item_name"],
                        "reason": "복용 시작일 또는 종료일이 없거나 날짜 형식이 올바르지 않아 기간 중첩 여부를 확정하지 못했습니다. 누락을 피하기 위해 DUR 조합 조회에는 포함했습니다.",
                    })

                if new_code == current_code:
                    same_product_by_code[new_code] = {
                        "new_medicine": new_item,
                        "current_medicine": current_item,
                        "notice": (
                            "새 처방과 기존 복용 일정에 같은 품목코드가 있고 "
                            "복용 기간도 겹칩니다. 처방 연장·중복 등록 여부를 확인하세요."
                        ),
                    }
                    continue

                rows = self.repository.get_combination_prohibitions(
                    new_code,
                    current_code,
                    limit=RESULT_LIMIT_PER_PAIR,
                )
                for row in rows:
                    rule_view = self._combination_rule_view(
                        row,
                        new_code,
                        current_code,
                        {
                            new_code: new_item,
                            current_code: current_item,
                        },
                    )
                    key = self._combination_dedup_key(
                        rule_view,
                        new_code,
                        current_code,
                    )
                    source_id_pair = {
                        "dur_seq_a": _clean(rule_view.get("dur_seq_a")),
                        "dur_seq_b": _clean(rule_view.get("dur_seq_b")),
                    }

                    existing = combination_rules_by_key.get(key)
                    if existing is None:
                        rule_view["source_rule_ids"] = [source_id_pair]
                        rule_view["source_record_count"] = 1
                        combination_rules_by_key[key] = rule_view
                    elif source_id_pair not in existing["source_rule_ids"]:
                        existing["source_rule_ids"].append(source_id_pair)
                        existing["source_record_count"] += 1

        combination_rules = list(combination_rules_by_key.values())
        same_product_entries = list(same_product_by_code.values())
        relevant_current_medicines = [
            current_by_code[code]
            for code in current_by_code
            if code in overlapping_current_codes
        ]
        has_rules = bool(
            single_item_rules
            or combination_rules
            or same_product_entries
        )

        return {
            "status": "rules_found" if has_rules else "no_matching_rule_found",
            "new_medicines": list(new_by_code.values()),
            "current_relevant_medicines": relevant_current_medicines,
            "single_item_rules": single_item_rules,
            "combination_rules": combination_rules,
            "same_product_entries": same_product_entries,
            "input_errors": input_errors,
            "date_check_warnings": date_check_warnings,
            "summary": {
                "new_medicine_count": len(new_by_code),
                "firestore_medicine_document_count": len(current_by_code),
                "current_medicine_with_overlapping_period_count": len(overlapping_current_codes),
                "non_overlapping_medicine_pair_count": non_overlapping_pair_count,
                "date_overlap_unknown_pair_count": unknown_date_pair_count,
                "single_item_rule_count": len(single_item_rules),
                "new_vs_current_combination_rule_count": len(combination_rules),
                "same_product_overlap_count": len(same_product_entries),
                "input_error_count": len(input_errors),
            },
            "comparison_scope": "new_medicines_vs_current_medicines",
            "automatic_safety_judgment": False,
            "notice": (
                "기존 복용약은 Firestore의 type이 medicine인 일정 문서를 전달해야 합니다. "
                "시작일·종료일이 새 처방 기간과 겹치는 경우만 비교하며, 기간 정보가 불완전하면 "
                "누락 방지를 위해 비교에 포함하고 날짜 확인 경고를 표시합니다. "
                "이 결과는 DUR 원문 규칙 조회이며 환자 조건 및 실제 복용량·기간에 따른 "
                "최종 안전 판정은 아닙니다. 조회 결과가 없더라도 안전하다는 뜻은 아닙니다."
            ),
        }

    def check_medicines(
        self,
        medicines: Sequence[Mapping[str, Any]],
    ) -> dict[str, Any]:
        """Retrieve per-item rules and exact pairwise contraindications.

        Each medicine must contain 약품코드 or item_seq. 약품명 or item_name
        is optional because a name can be resolved from the DUR product
        information table.
        """
        if isinstance(medicines, (str, bytes)) or not isinstance(medicines, Sequence):
            raise ValueError("medicines는 약품 정보 딕셔너리의 목록이어야 합니다.")

        medicine_by_code: dict[str, dict[str, str]] = {}
        input_errors: list[dict[str, Any]] = []

        for index, item in enumerate(medicines):
            if not isinstance(item, Mapping):
                input_errors.append({
                    "index": index,
                    "reason": "약품 정보가 딕셔너리 형식이 아닙니다.",
                })
                continue

            item_seq = _clean(item.get("약품코드") or item.get("item_seq"))
            item_name = _clean(item.get("약품명") or item.get("item_name"))

            if not item_seq:
                input_errors.append({
                    "index": index,
                    "reason": "약품코드(ITEM_SEQ)가 없어 DUR 조회에서 제외했습니다.",
                    "item_name": item_name,
                })
                continue

            if item_seq not in medicine_by_code:
                medicine_by_code[item_seq] = self._resolve_medicine(
                    item_seq,
                    item_name,
                )

        medicine_codes = list(medicine_by_code)
        single_item_rules: list[dict[str, Any]] = []

        # Query only rules attached to each exact ITEM_SEQ. Combination rules
        # are checked separately against pairs actually present in the list.
        for item_seq in medicine_codes:
            rows = self.repository.get_rules_for_items(
                [item_seq],
                include_combination_counterparts=False,
                rule_types=SINGLE_ITEM_RULE_TYPES,
                limit=RESULT_LIMIT_PER_MEDICINE,
            )
            for row in rows:
                single_item_rules.append(self._single_rule_view(row))

        combination_rules_by_key: dict[tuple[str, ...], dict[str, Any]] = {}

        for code_a, code_b in combinations(medicine_codes, 2):
            rows = self.repository.get_combination_prohibitions(
                code_a,
                code_b,
                limit=RESULT_LIMIT_PER_PAIR,
            )
            for row in rows:
                rule_view = self._combination_rule_view(
                    row,
                    code_a,
                    code_b,
                    medicine_by_code,
                )
                key = self._combination_dedup_key(rule_view, code_a, code_b)

                source_id_pair = {
                    "dur_seq_a": _clean(rule_view.get("dur_seq_a")),
                    "dur_seq_b": _clean(rule_view.get("dur_seq_b")),
                }

                existing = combination_rules_by_key.get(key)
                if existing is None:
                    rule_view["source_rule_ids"] = [source_id_pair]
                    rule_view["source_record_count"] = 1
                    combination_rules_by_key[key] = rule_view
                elif source_id_pair not in existing["source_rule_ids"]:
                    existing["source_rule_ids"].append(source_id_pair)
                    existing["source_record_count"] += 1

        combination_rules = list(combination_rules_by_key.values())

        has_rules = bool(single_item_rules or combination_rules)
        return {
            "status": "rules_found" if has_rules else "no_matching_rule_found",
            "checked_medicines": [
                medicine_by_code[code] for code in medicine_codes
            ],
            "single_item_rules": single_item_rules,
            "combination_rules": combination_rules,
            "input_errors": input_errors,
            "summary": {
                "input_medicine_count": len(medicines),
                "unique_medicine_count": len(medicine_codes),
                "single_item_rule_count": len(single_item_rules),
                "combination_rule_count": len(combination_rules),
                "input_error_count": len(input_errors),
            },
            "automatic_safety_judgment": False,
            "notice": (
                "이 결과는 품목코드로 조회한 DUR 원문 규칙입니다. "
                "환자 나이·임신 여부·치료 목적 및 처방 용량/기간에 따른 "
                "적용 여부를 모두 판정한 결과가 아닙니다. "
                "조회 결과가 없더라도 안전하다는 뜻은 아닙니다."
            ),
        }