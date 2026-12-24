"""Exact ITEM_SEQ lookup for MFDS e약은요 (easy medicine information).

The service mainly covers OTC products. Missing records are represented
explicitly and are never replaced with fuzzy name matches.
"""
from __future__ import annotations

from concurrent.futures import ThreadPoolExecutor
import html
import os
import re
import threading
import time
from typing import Any, Callable, Mapping, Sequence
from urllib.parse import unquote

import requests


API_URL = (
    "https://apis.data.go.kr/1471000/DrbEasyDrugInfoService/"
    "getDrbEasyDrugList"
)
MAX_LOOKUPS_PER_REQUEST = 20
MAX_PARALLEL_LOOKUPS = 5
CACHE_TTL_SECONDS = 6 * 60 * 60

_FIELD_MAP = {
    "entp_name": "entpName",
    "item_name": "itemName",
    "item_seq": "itemSeq",
    "efficacy": "efcyQesitm",
    "use_method": "useMethodQesitm",
    "warning": "atpnWarnQesitm",
    "caution": "atpnQesitm",
    "interaction": "intrcQesitm",
    "side_effect": "seQesitm",
    "storage": "depositMethodQesitm",
    "open_date": "openDe",
    "update_date": "updateDe",
    "item_image": "itemImage",
}

_CACHE: dict[str, tuple[float, dict[str, Any] | None]] = {}
_CACHE_LOCK = threading.Lock()


class EasyDrugApiError(RuntimeError):
    """Raised when the MFDS e약은요 API cannot provide a valid response."""


def _clean_text(value: Any) -> str:
    if value is None:
        return ""

    text = html.unescape(str(value)).strip()
    if not text:
        return ""

    text = re.sub(r"(?i)<br\s*/?>", "\n", text)
    text = re.sub(r"(?i)</(?:p|div|li|tr|h[1-6])\s*>", "\n", text)
    text = re.sub(r"<[^>]*>", "", text)
    text = re.sub(r"[ \t\xa0]+", " ", text)
    text = re.sub(r"\n[ \t]*", "\n", text)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()


def _extract_items(payload: Any) -> tuple[dict[str, Any], list[dict[str, Any]]]:
    """Accept the common data.go.kr JSON response shapes."""
    if not isinstance(payload, dict):
        raise EasyDrugApiError("e약은요 API 응답이 JSON 객체가 아닙니다.")

    root = payload.get("response", payload)
    if not isinstance(root, dict):
        raise EasyDrugApiError("e약은요 API 응답 구조를 확인할 수 없습니다.")

    gateway_error = root.get("cmmMsgHeader") or payload.get("cmmMsgHeader")
    if isinstance(gateway_error, dict):
        gateway_message = (
            gateway_error.get("errMsg")
            or gateway_error.get("returnAuthMsg")
            or gateway_error.get("returnReasonCode")
        )
        if gateway_message:
            raise EasyDrugApiError(
                f"e약은요 API 인증/요청 오류: {str(gateway_message)[:160]}"
            )

    header = root.get("header") or {}
    body = root.get("body") or {}
    if not isinstance(header, dict) or not isinstance(body, dict):
        raise EasyDrugApiError("e약은요 API 응답 구조가 올바르지 않습니다.")
    if not header and not body:
        raise EasyDrugApiError("e약은요 API에서 정상 응답 구조를 받지 못했습니다.")

    result_code = str(header.get("resultCode") or "").strip()
    result_message = str(header.get("resultMsg") or "").strip()
    if result_code and result_code not in {"00", "0000", "INFO-000"}:
        raise EasyDrugApiError(
            f"e약은요 API 오류({result_code}): {result_message or '응답 오류'}"
        )

    item_container = body.get("items")
    raw_items: Any = []
    if isinstance(item_container, dict):
        raw_items = item_container.get("item", [])
    elif isinstance(item_container, list):
        raw_items = item_container

    if raw_items in (None, ""):
        raw_items = []
    elif isinstance(raw_items, dict):
        raw_items = [raw_items]

    if not isinstance(raw_items, list):
        raise EasyDrugApiError("e약은요 API의 items 형식을 확인할 수 없습니다.")

    items = [item for item in raw_items if isinstance(item, dict)]
    return body, items


def normalize_easy_drug_item(raw_item: Mapping[str, Any]) -> dict[str, str]:
    """Convert official camelCase fields to stable app-facing snake_case fields."""
    normalized: dict[str, str] = {}
    for output_name, source_name in _FIELD_MAP.items():
        normalized[output_name] = _clean_text(raw_item.get(source_name))
    return normalized


class EasyDrugInfoClient:
    def __init__(
        self,
        api_key: str | None = None,
        timeout: tuple[float, float] = (3.0, 8.0),
        request_get: Callable[..., Any] | None = None,
        max_lookups: int = MAX_LOOKUPS_PER_REQUEST,
    ) -> None:
        configured_key = (
            api_key
            if api_key is not None
            else os.getenv("EASY_DRUG_API_KEY", "")
        )
        # Accept either the decoded data.go.kr key or a URL-encoded key.
        self.api_key = unquote(configured_key.strip())
        self.timeout = timeout
        self.request_get = request_get or requests.get
        self.max_lookups = max(1, int(max_lookups))

    @staticmethod
    def _medicine_code(item: Mapping[str, Any]) -> str:
        return str(
            item.get("약품코드")
            or item.get("medicineCode")
            or item.get("item_seq")
            or item.get("itemSeq")
            or ""
        ).strip()

    @staticmethod
    def _medicine_name(item: Mapping[str, Any]) -> str:
        return str(
            item.get("약품명")
            or item.get("title")
            or item.get("item_name")
            or item.get("itemName")
            or ""
        ).strip()

    def _fetch_one(self, item_seq: str) -> dict[str, Any] | None:
        now = time.monotonic()
        with _CACHE_LOCK:
            cached = _CACHE.get(item_seq)
            if cached and now - cached[0] < CACHE_TTL_SECONDS:
                return cached[1]
            if cached:
                _CACHE.pop(item_seq, None)

        response = self.request_get(
            API_URL,
            params={
                "ServiceKey": self.api_key,
                "itemSeq": item_seq,
                "pageNo": 1,
                "numOfRows": 1,
                "type": "json",
            },
            timeout=self.timeout,
        )
        response.raise_for_status()

        try:
            payload = response.json()
        except (TypeError, ValueError) as error:
            raise EasyDrugApiError("e약은요 API JSON 응답을 해석하지 못했습니다.") from error

        _, raw_items = _extract_items(payload)
        matching_item = next(
            (
                item for item in raw_items
                if str(item.get("itemSeq") or "").strip() == item_seq
            ),
            None,
        )
        normalized = normalize_easy_drug_item(matching_item) if matching_item else None

        with _CACHE_LOCK:
            _CACHE[item_seq] = (time.monotonic(), normalized)

        return normalized

    def _lookup_result(
        self,
        item_seq: str,
        item_name: str,
    ) -> dict[str, Any]:
        """Fetch one item and convert failures into an explicit result."""
        try:
            data = self._fetch_one(item_seq)
            if data is None:
                return {
                    "item_seq": item_seq,
                    "requested_item_name": item_name,
                    "status": "not_found",
                    "data": None,
                    "message": (
                        "e약은요에서 동일한 품목기준코드의 자료를 찾지 못했습니다. "
                        "일반의약품 중심 자료이므로 모든 처방약이 제공되지는 않습니다."
                    ),
                }
            return {
                "item_seq": item_seq,
                "requested_item_name": item_name,
                "status": "found",
                "data": data,
                "message": "",
            }
        except requests.RequestException:
            return {
                "item_seq": item_seq,
                "requested_item_name": item_name,
                "status": "api_error",
                "data": None,
                "message": "e약은요 API 통신에 실패했습니다.",
            }
        except EasyDrugApiError as error:
            return {
                "item_seq": item_seq,
                "requested_item_name": item_name,
                "status": "api_error",
                "data": None,
                "message": str(error),
            }

    def lookup_medicines(
        self,
        medicines: Sequence[Mapping[str, Any]],
    ) -> dict[str, Any]:
        """Retrieve exact e약은요 matches for unique medicine codes."""
        unique: dict[str, str] = {}
        invalid_items: list[dict[str, str]] = []

        for item in medicines:
            if not isinstance(item, Mapping):
                continue
            item_seq = self._medicine_code(item)
            item_name = self._medicine_name(item)
            if not item_seq:
                invalid_items.append({
                    "item_name": item_name,
                    "status": "invalid_item_code",
                    "message": "품목기준코드가 없어 e약은요 자료를 조회하지 못했습니다.",
                })
                continue
            unique.setdefault(item_seq, item_name)

        requested = list(unique.items())
        results: list[dict[str, Any]] = []

        if not self.api_key:
            results = [
                {
                    "item_seq": item_seq,
                    "requested_item_name": item_name,
                    "status": "not_configured",
                    "data": None,
                    "message": "서버에 EASY_DRUG_API_KEY가 설정되지 않았습니다.",
                }
                for item_seq, item_name in requested
            ]
        else:
            # Independent product lookups run concurrently. executor.map keeps
            # the original medicine order in the returned results.
            allowed_items = requested[:self.max_lookups]
            if allowed_items:
                worker_count = min(MAX_PARALLEL_LOOKUPS, len(allowed_items))
                with ThreadPoolExecutor(max_workers=worker_count) as executor:
                    results.extend(
                        executor.map(
                            lambda pair: self._lookup_result(*pair),
                            allowed_items,
                        )
                    )

            for item_seq, item_name in requested[self.max_lookups:]:
                results.append({
                    "item_seq": item_seq,
                    "requested_item_name": item_name,
                    "status": "request_limit",
                    "data": None,
                    "message": (
                        f"한 요청에서 조회할 수 있는 최대 품목 수 "
                        f"({self.max_lookups}개)를 초과했습니다."
                    ),
                })

        results.extend(invalid_items)
        found_count = sum(result["status"] == "found" for result in results)
        not_found_count = sum(result["status"] == "not_found" for result in results)
        error_count = sum(
            result["status"] in {
                "api_error", "not_configured", "request_limit", "invalid_item_code"
            }
            for result in results
        )

        if not requested:
            status = "no_valid_item_codes"
        elif not self.api_key:
            status = "not_configured"
        elif found_count and (error_count or not_found_count):
            status = "partial"
        elif error_count:
            status = "unavailable"
        elif found_count:
            status = "found"
        else:
            status = "no_matching_information"

        return {
            "data_source": "MFDS_EASY_DRUG",
            "source_name": "식품의약품안전처 e약은요",
            "status": status,
            "summary": {
                "requested_count": len(requested),
                "found_count": found_count,
                "not_found_count": not_found_count,
                "unavailable_count": error_count,
            },
            "results": results,
            "notice": (
                "e약은요는 일반의약품 중심의 설명 자료입니다. "
                "자료가 없다는 사실은 해당 약에 주의사항이나 부작용이 없다는 뜻이 아닙니다. "
                "품목기준코드가 정확히 일치하는 자료만 연결했습니다."
            ),
        }


def clear_easy_drug_cache() -> None:
    """Clear the process-local cache; exposed for deterministic tests."""
    with _CACHE_LOCK:
        _CACHE.clear()