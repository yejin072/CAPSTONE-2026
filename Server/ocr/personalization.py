"""Server-side personalized medicine cautions based only on official MFDS evidence.

The user's health profile stays in Flask/Firestore. This module never sends the
profile to the external language-model service; it matches profile flags against
already-retrieved DUR and e약은요 records and returns a deterministic addendum.
"""
from __future__ import annotations

import re
from datetime import datetime, timedelta, timezone
from typing import Any, Mapping


MFDS_ELDERLY_AGE = 65
KOREA_TZ = timezone(timedelta(hours=9))

CONDITION_TERMS: dict[str, tuple[str, ...]] = {
    "diabetes": ("당뇨병", "당뇨", "혈당", "인슐린", "혈당강하제", "diabetes"),
    "hypertension": ("고혈압", "혈압", "항고혈압제", "hypertension"),
    "dyslipidemia": ("고지혈증", "이상지질혈증", "콜레스테롤", "중성지방", "dyslipidemia"),
    "kidney_disease": ("신장질환", "신장애", "신부전", "신기능", "콩팥", "renal", "kidney"),
    "liver_disease": ("간질환", "간장애", "간부전", "간기능", "간독성", "liver", "hepatic"),
    "heart_disease": ("심장질환", "심부전", "심장", "부정맥", "heart failure", "cardiac"),
    "respiratory_disease": ("천식", "호흡기질환", "기관지", "만성폐쇄성폐질환", "asthma"),
    "thyroid_disease": ("갑상선", "thyroid"),
    "epilepsy": ("뇌전증", "간질", "발작", "epilepsy", "seizure"),
    "glaucoma": ("녹내장", "안압", "glaucoma"),
}

CONDITION_LABELS = {
    "diabetes": "당뇨병",
    "hypertension": "고혈압",
    "dyslipidemia": "이상지질혈증",
    "kidney_disease": "신장질환",
    "liver_disease": "간질환",
    "heart_disease": "심장질환",
    "respiratory_disease": "호흡기질환",
    "thyroid_disease": "갑상선질환",
    "epilepsy": "뇌전증",
    "glaucoma": "녹내장",
}

PROFILE_NOT_CONSENTED = "not_consented"


def estimate_mfds_age(birth_year: Any, current_year: int | None = None) -> int | None:
    """Estimate age using the app's agreed birth-year-only convention."""
    try:
        year = int(birth_year)
    except (TypeError, ValueError):
        return None

    year_now = current_year or datetime.now(KOREA_TZ).year
    if year < 1900 or year > year_now:
        return None
    return year_now - year - 1


def _clean(value: Any) -> str:
    return re.sub(r"\s+", " ", str(value or "")).strip()


def _rule_type(rule: Mapping[str, Any]) -> str:
    return _clean(rule.get("rule_type")).lower()


def _rule_text(rule: Mapping[str, Any]) -> str:
    return _clean(rule.get("prohbt_content") or rule.get("remark") or rule.get("type_name"))


def _matches_any(text: str, terms: tuple[str, ...]) -> bool:
    lowered = text.casefold()
    return any(term.casefold() in lowered for term in terms)


def _relevant_sentences(text: str, terms: tuple[str, ...], limit: int = 2) -> list[str]:
    """Extract short source fragments without paraphrasing the official wording."""
    source = str(text or "").strip()
    if not source:
        return []

    pieces = [
        item.strip(" \t-•·")
        for item in re.split(r"(?<=[.!?。])\s+|[\r\n]+|(?<=;)\s*", source)
        if item.strip(" \t-•·")
    ]
    matched = [item for item in pieces if _matches_any(item, terms)]
    if not matched and _matches_any(source, terms):
        matched = [source]

    output: list[str] = []
    for item in matched:
        item = _clean(item)
        if len(item) > 280:
            hit_index = next(
                (item.casefold().find(term.casefold()) for term in terms
                 if item.casefold().find(term.casefold()) >= 0),
                0,
            )
            start = max(0, hit_index - 90)
            end = min(len(item), start + 280)
            item = ("…" if start else "") + item[start:end] + ("…" if end < len(item) else "")
        if item and item not in output:
            output.append(item)
        if len(output) >= limit:
            break
    return output


def build_personalized_guidance(
    profile: Mapping[str, Any] | None,
    dur_result: Mapping[str, Any],
    easy_drug_info: Mapping[str, Any],
    *,
    current_year: int | None = None,
) -> dict[str, str]:
    """Create a deterministic, source-grounded personal caution addendum."""
    if not isinstance(profile, Mapping) or profile.get("status") != "available":
        status = profile.get("status") if isinstance(profile, Mapping) else None
        return {"status": str(status or PROFILE_NOT_CONSENTED), "text": ""}

    messages: list[str] = []
    rules = [
        item for item in dur_result.get("single_item_rules", [])
        if isinstance(item, Mapping)
    ]
    easy_records = [
        item for item in easy_drug_info.get("results", [])
        if isinstance(item, Mapping) and item.get("status") == "found"
    ]

    age = estimate_mfds_age(profile.get("birth_year"), current_year)
    if age is not None and age >= MFDS_ELDERLY_AGE:
        elderly_rules = [
            rule for rule in rules
            if _rule_type(rule) == "elderly_caution"
            or _clean(rule.get("rule_type_label")) == "노인주의"
        ]
        for rule in elderly_rules[:4]:
            medicine = _clean(rule.get("item_name")) or "등록한 의약품"
            detail = _rule_text(rule)
            message = f"{medicine}: 식약처 DUR 노인주의 의약품으로 확인됐어요."
            if detail:
                message += f" 공식 주의 내용은 다음과 같아요: {detail}"
            message += " 처방한 의사나 약사에게 고령자 관련 주의사항을 확인해 주세요."
            messages.append(message)

    conditions = {
        _clean(code)
        for code in (profile.get("conditions") or [])
        if isinstance(code, str) and _clean(code) in CONDITION_TERMS
    }
    for condition_code in sorted(conditions):
        terms = CONDITION_TERMS[condition_code]
        label = CONDITION_LABELS[condition_code]
        for record in easy_records:
            data = record.get("data")
            if not isinstance(data, Mapping):
                continue
            medicine = _clean(data.get("item_name") or record.get("requested_item_name")) or "등록한 의약품"
            for field in ("warning", "caution", "interaction"):
                for fragment in _relevant_sentences(data.get(field, ""), terms):
                    messages.append(
                        f"{medicine}: 등록된 {label}과 관련된 공식 안내 문구가 있어요. "
                        f"{fragment} 복용 전 처방한 의사나 약사에게 해당 질환을 알리고 확인해 주세요."
                    )

        for rule in rules:
            detail = _rule_text(rule)
            if detail and _matches_any(detail, terms):
                medicine = _clean(rule.get("item_name")) or "등록한 의약품"
                messages.append(
                    f"{medicine}: {label}과 관련된 식약처 DUR 주의 문구가 확인됐어요. "
                    f"{detail} 처방한 의사나 약사에게 확인해 주세요."
                )

    pregnancy_status = _clean(profile.get("pregnancy_status"))
    if pregnancy_status in {"pregnant", "possibly_pregnant"}:
        pregnancy_rules = [
            rule for rule in rules if _rule_type(rule) == "pregnancy_prohibition"
        ]
        for rule in pregnancy_rules[:4]:
            medicine = _clean(rule.get("item_name")) or "등록한 의약품"
            detail = _rule_text(rule)
            message = f"{medicine}: 등록된 임신 상태를 고려할 때 식약처 DUR 임부금기 규칙을 확인해야 해요."
            if detail:
                message += f" 공식 내용: {detail}"
            message += " 복용 전에 처방한 의사나 약사에게 반드시 확인해 주세요."
            messages.append(message)

        pregnancy_terms = ("임부", "임신", "임신부", "태아", "pregnan")
        for record in easy_records:
            data = record.get("data")
            if not isinstance(data, Mapping):
                continue
            medicine = _clean(data.get("item_name") or record.get("requested_item_name")) or "등록한 의약품"
            for field in ("warning", "caution", "interaction"):
                for fragment in _relevant_sentences(data.get(field, ""), pregnancy_terms):
                    messages.append(
                        f"{medicine}: 임신 관련 공식 안내를 확인해 주세요. {fragment} "
                        "복용 전 처방한 의사나 약사와 상담해 주세요."
                    )

    breastfeeding_status = _clean(profile.get("breastfeeding_status"))
    if breastfeeding_status == "breastfeeding":
        lactation_rules = [
            rule for rule in rules
            if _rule_type(rule) in {"breastfeeding_caution", "lactation_caution"}
            or _clean(rule.get("rule_type_label")) == "수유부주의"
        ]
        for rule in lactation_rules[:4]:
            medicine = _clean(rule.get("item_name")) or "등록한 의약품"
            detail = _rule_text(rule)
            message = f"{medicine}: 식약처 DUR 수유부주의 정보가 확인됐어요."
            if detail:
                message += f" 공식 주의 내용: {detail}"
            message += " 수유 중 복용에 관해 처방한 의사나 약사에게 확인해 주세요."
            messages.append(message)

        lactation_terms = ("수유부", "수유 중", "수유시", "모유", "모유수유", "lactat", "breastfeed")
        for record in easy_records:
            data = record.get("data")
            if not isinstance(data, Mapping):
                continue
            medicine = _clean(data.get("item_name") or record.get("requested_item_name")) or "등록한 의약품"
            for field in ("warning", "caution", "interaction"):
                for fragment in _relevant_sentences(data.get(field, ""), lactation_terms):
                    messages.append(
                        f"{medicine}: 수유 관련 공식 안내를 확인해 주세요. {fragment} "
                        "수유 중이라면 복용 전 처방한 의사나 약사와 확인해 주세요."
                    )

    unique_messages: list[str] = []
    for message in messages:
        message = _clean(message)
        if message and message not in unique_messages:
            unique_messages.append(message)
        if len(unique_messages) >= 8:
            break

    if not unique_messages:
        return {"status": "no_matching_caution", "text": ""}

    text = "건강정보와 관련된 공식 주의사항을 확인했어요.\n" + "\n".join(
        f"• {message}" for message in unique_messages
    )
    return {"status": "generated", "text": text}