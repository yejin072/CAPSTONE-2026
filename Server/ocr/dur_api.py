"""Authenticated endpoint for DUR, e약은요, and personalized explanation.

The endpoint reads the verified user's consented health profile from Firestore
for server-side rule matching. The profile is neither persisted here nor sent
to the external language-model service.
"""
from __future__ import annotations

import os
import time
from typing import Callable

from flask import Flask, g, jsonify, request

from .dur_checker import DurChecker
from .dur_repository import DurDatabaseError, DurRepository
from .easy_drug_info import EasyDrugInfoClient
from .dur_explainer import DurExplainer
from .personalization import build_personalized_guidance


MAX_NEW_MEDICINES = 50
MAX_CURRENT_MEDICINES = 500
MAX_REQUEST_BYTES = 1_048_576


class InvalidFirebaseToken(Exception):
    """Raised when the supplied Firebase ID token is invalid or expired."""


def _get_firebase_app():
    """Initialize Firebase Admin with Cloud Run Application Default Credentials."""
    import firebase_admin

    try:
        return firebase_admin.get_app()
    except ValueError:
        pass

    project_id = (
        os.getenv("FIREBASE_PROJECT_ID")
        or os.getenv("GOOGLE_CLOUD_PROJECT")
        or os.getenv("GCLOUD_PROJECT")
    )

    if not project_id:
        import google.auth

        _, project_id = google.auth.default()

    if not project_id:
        raise RuntimeError(
            "Firebase project ID를 확인할 수 없습니다. FIREBASE_PROJECT_ID를 설정해 주세요."
        )

    # Cloud Run's attached service account is used through ADC.
    # No service-account key file is stored in the source repository.
    return firebase_admin.initialize_app(options={"projectId": project_id})


def _verify_firebase_token(token: str) -> dict:
    """Verify the Firebase ID token signature, issuer, audience, and expiry."""
    from firebase_admin import auth

    firebase_app = _get_firebase_app()

    try:
        decoded_token = auth.verify_id_token(token, app=firebase_app)
    except auth.InvalidIdTokenError as error:
        raise InvalidFirebaseToken("Firebase ID token이 유효하지 않습니다.") from error

    uid = decoded_token.get("uid")
    if not isinstance(uid, str) or not uid:
        raise InvalidFirebaseToken("Firebase ID token에 UID가 없습니다.")

    return decoded_token


def _default_checker_factory() -> DurChecker:
    return DurChecker(DurRepository())


def _default_profile_provider(uid: str) -> dict:
    """Read only the signed-in user's own profile after Firebase token verification."""
    from firebase_admin import firestore

    db = firestore.client(app=_get_firebase_app())
    health_snapshot = db.collection("userHealthProfiles").document(uid).get()
    if not health_snapshot.exists:
        return {"status": "not_found"}

    health = health_snapshot.to_dict() or {}
    if health.get("healthInfoConsent") is not True:
        return {"status": "not_consented"}

    user_snapshot = db.collection("users").document(uid).get()
    user = user_snapshot.to_dict() if user_snapshot.exists else {}
    user = user or {}

    conditions = health.get("conditions")
    return {
        "status": "available",
        "birth_year": user.get("birthYear"),
        "conditions": conditions if isinstance(conditions, list) else [],
        "condition_status": health.get("conditionStatus", "not_answered"),
        "pregnancy_status": health.get("pregnancyStatus", "not_answered"),
        "breastfeeding_status": health.get("breastfeedingStatus", "not_answered"),
    }


def register_dur_routes(
    app: Flask,
    checker_factory: Callable[[], DurChecker] | None = None,
    token_verifier: Callable[[str], dict] | None = None,
    easy_drug_client_factory: Callable[[], EasyDrugInfoClient] | None = None,
    explainer_factory: Callable[[], DurExplainer] | None = None,
    profile_provider: Callable[[str], dict] | None = None,
) -> None:
    """Register the authenticated DUR route and its evidence/explanation steps.

    Factories are injectable so the HTTP contract can be tested without
    Firebase credentials, public API keys, Mindlogic calls, or the large DB.
    """
    make_checker = checker_factory or _default_checker_factory
    verify_token = token_verifier or _verify_firebase_token
    make_easy_drug_client = easy_drug_client_factory or EasyDrugInfoClient
    make_explainer = explainer_factory or DurExplainer
    get_profile = profile_provider or _default_profile_provider

    @app.route("/dur-check", methods=["POST"])
    def dur_check():
        request_started = time.perf_counter()
        authorization = request.headers.get("Authorization", "")
        scheme, separator, token = authorization.partition(" ")

        if (
            scheme.lower() != "bearer"
            or not separator
            or not token
            or token != token.strip()
        ):
            return jsonify({
                "error": "로그인이 필요합니다. Firebase ID 토큰을 전달해 주세요."
            }), 401

        try:
            claims = verify_token(token)
        except InvalidFirebaseToken:
            return jsonify({
                "error": "로그인 인증이 만료되었거나 유효하지 않습니다. 다시 로그인해 주세요."
            }), 401
        except Exception:
            app.logger.exception("Firebase ID token verification is unavailable")
            return jsonify({
                "error": "로그인 인증 서버를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요."
            }), 503

        uid = claims.get("uid") if isinstance(claims, dict) else None
        if not isinstance(uid, str) or not uid:
            return jsonify({"error": "로그인 사용자 정보를 확인할 수 없습니다."}), 401

        # Keep the verified identity available for future user-scoped server work.
        # The UID is not accepted from the request body.
        g.firebase_uid = uid
        auth_elapsed_ms = (time.perf_counter() - request_started) * 1000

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

        # The profile is fetched server-side using the UID from the verified
        # Firebase token. Health information is never accepted from the request
        # body and is never passed to DurExplainer / the external AI service.
        try:
            user_profile = get_profile(uid)
            if not isinstance(user_profile, dict):
                user_profile = {"status": "unavailable"}
        except Exception:
            app.logger.exception("User health profile lookup failed")
            user_profile = {"status": "unavailable"}

        dur_started = time.perf_counter()
        try:
            result = make_checker().check_new_medicines_against_current(
                new_medicines,
                current_medicines,
            )
            dur_elapsed_ms = (time.perf_counter() - dur_started) * 1000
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

        # e약은요 is supplementary public medicine information. Its API key or
        # availability must not prevent the official DUR result from being returned.
        # e약은요 is used to explain the newly prescribed medicines.
        # Existing medicines are used only in exact DUR pair checks; fetching
        # their general drug leaflets is unnecessary for this comparison.
        easy_started = time.perf_counter()
        try:
            easy_drug_result = make_easy_drug_client().lookup_medicines(
                new_medicines
            )
        except Exception:
            app.logger.exception("e약은요 lookup failed")
            easy_drug_result = {
                "data_source": "MFDS_EASY_DRUG",
                "source_name": "식품의약품안전처 e약은요",
                "status": "unavailable",
                "summary": {
                    "requested_count": 0,
                    "found_count": 0,
                    "not_found_count": 0,
                    "unavailable_count": 0,
                },
                "results": [],
                "notice": "e약은요 조회를 완료하지 못했습니다. DUR 조회 결과와 별도로 확인해 주세요.",
            }
        easy_elapsed_ms = (time.perf_counter() - easy_started) * 1000

        ai_started = time.perf_counter()
        try:
            ai_explanation = make_explainer().explain(
                result,
                easy_drug_result,
            )
        except Exception:
            app.logger.exception("DUR explanation generation failed")
            ai_explanation = {
                "status": "unavailable",
                "text": "",
                "message": "AI 설명을 생성하지 못했습니다. 공식 조회 결과를 별도로 확인해 주세요.",
            }
        ai_elapsed_ms = (time.perf_counter() - ai_started) * 1000

        try:
            personalized_guidance = build_personalized_guidance(
                user_profile,
                result,
                easy_drug_result,
            )
        except Exception:
            app.logger.exception("Personalized medicine guidance failed")
            personalized_guidance = {"status": "unavailable", "text": ""}

        response = jsonify({
            "api_version": 1,
            "result_type": "official_dur_lookup",
            "data_source": "MFDS_DUR",
            "dur_result": result,
            "easy_drug_info": easy_drug_result,
            "ai_explanation": ai_explanation,
            "personalized_guidance": personalized_guidance,
        })
        total_elapsed_ms = (time.perf_counter() - request_started) * 1000
        response.headers["Server-Timing"] = (
            f"auth;dur={auth_elapsed_ms:.1f}, "
            f"dur;dur={dur_elapsed_ms:.1f}, "
            f"easy-drug;dur={easy_elapsed_ms:.1f}, "
            f"ai;dur={ai_elapsed_ms:.1f}, "
            f"total;dur={total_elapsed_ms:.1f}"
        )
        app.logger.info(
            "DUR_CHECK_TIMING auth_ms=%.1f dur_ms=%.1f easy_drug_ms=%.1f "
            "ai_ms=%.1f total_ms=%.1f",
            auth_elapsed_ms,
            dur_elapsed_ms,
            easy_elapsed_ms,
            ai_elapsed_ms,
            total_elapsed_ms,
        )
        return response, 200