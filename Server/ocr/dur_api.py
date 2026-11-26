"""HTTP endpoint for exact, date-overlap-based DUR rule lookup.

This endpoint returns the official DUR lookup result only. It does not use a
patient profile or generate an AI explanation; those belong in later,
separate processing built on verified source data.
"""
from __future__ import annotations

from typing import Callable

from flask import Flask, jsonify, request

from .dur_checker import DurChecker
from .dur_repository import DurDatabaseError, DurRepository


MAX_NEW_MEDICINES = 50
MAX_CURRENT_MEDICINES = 500
MAX_REQUEST_BYTES = 1_048_576


def _default_checker_factory() -> DurChecker:
    return DurChecker(DurRepository())


def register_dur_routes(
    app: Flask,
    checker_factory: Callable[[], DurChecker] | None = None,
) -> None:
    """Register DUR routes on the existing Flask app.

    checker_factory is injectable so the HTTP contract can be tested without
    loading the large SQLite database.
    """
    make_checker = checker_factory or _default_checker_factory

    @app.route("/dur-check", methods=["POST"])
    def dur_check():
        if request.content_length is not None and request.content_length > MAX_REQUEST_BYTES:
            return jsonify({
                "error": "요청 데이터가 너무 큽니다.",
                "max_bytes": MAX_REQUEST_BYTES,
            }), 413

        if not request.is_json:
            return jsonify({
                "error": "Content-Type은 application/json이어야 합니다."
            }), 415

        payload = request.get_json(silent=True)
        if not isinstance(payload, dict):
            return jsonify({"error": "JSON 객체 형식의 요청이 필요합니다."}), 400

        if "new_medicines" not in payload or "current_medicines" not in payload:
            return jsonify({
                "error": "new_medicines와 current_medicines 항목이 모두 필요합니다."
            }), 400

        new_medicines = payload["new_medicines"]
        current_medicines = payload["current_medicines"]

        if not isinstance(new_medicines, list) or not new_medicines:
            return jsonify({
                "error": "new_medicines는 비어 있지 않은 약품 목록이어야 합니다."
            }), 400

        if not isinstance(current_medicines, list):
            return jsonify({
                "error": "current_medicines는 약품 목록이어야 합니다."
            }), 400

        if len(new_medicines) > MAX_NEW_MEDICINES:
            return jsonify({
                "error": f"새 약은 한 번에 최대 {MAX_NEW_MEDICINES}개까지 검사할 수 있습니다."
            }), 413

        if len(current_medicines) > MAX_CURRENT_MEDICINES:
            return jsonify({
                "error": f"기존 일정은 한 번에 최대 {MAX_CURRENT_MEDICINES}개까지 전달할 수 있습니다."
            }), 413

        if any(not isinstance(item, dict) for item in new_medicines):
            return jsonify({
                "error": "new_medicines의 각 항목은 JSON 객체여야 합니다."
            }), 400

        if any(not isinstance(item, dict) for item in current_medicines):
            return jsonify({
                "error": "current_medicines의 각 항목은 JSON 객체여야 합니다."
            }), 400

        try:
            result = make_checker().check_new_medicines_against_current(
                new_medicines,
                current_medicines,
            )
        except ValueError as error:
            return jsonify({"error": str(error)}), 400
        except (DurDatabaseError, OSError):
            app.logger.exception("DUR database is unavailable")
            return jsonify({
                "error": "DUR 데이터베이스를 사용할 수 없습니다. 서버의 DUR 데이터 파일 설정을 확인해 주세요."
            }), 503
        except Exception:
            app.logger.exception("DUR lookup failed")
            return jsonify({
                "error": "DUR 조회 중 서버 오류가 발생했습니다."
            }), 500

        return jsonify({
            "api_version": 1,
            "result_type": "official_dur_lookup",
            "data_source": "MFDS_DUR",
            "dur_result": result,
        }), 200
