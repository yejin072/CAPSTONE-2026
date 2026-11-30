package com.example.myapplication

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object CareMateWorkerApi {

    private const val TAG = "CareMateWorkerApi"

    // QR 연결 전용 Cloudflare Worker
    private const val QR_WORKER_BASE_URL =
        "https://caremate-qr-api.gkswlgp705.workers.dev"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType =
        "application/json; charset=utf-8".toMediaType()

    interface ApiCallback {
        fun onSuccess(response: JSONObject)
        fun onError(message: String)
    }

    // =====================================================
    // QR 초대 생성
    // 사용자 측 GuardianQrActivity
    // =====================================================

    fun createInvitation(
        callback: ApiCallback
    ) {
        postQr(
            path = "/qr/create",
            json = JSONObject(),
            callback = callback
        )
    }

    // =====================================================
    // QR 초대 상태 조회
    // 사용자 측 GuardianQrActivity
    // =====================================================

    fun getInvitationStatus(
        inviteId: String,
        callback: ApiCallback
    ) {
        if (inviteId.isBlank()) {
            callback.onError("QR 초대 정보를 확인할 수 없습니다.")
            return
        }

        postQr(
            path = "/qr/status",
            json = JSONObject()
                .put("inviteId", inviteId),
            callback = callback
        )
    }

    // =====================================================
    // QR 스캔으로 초대 인증
    // 보호자 측 GuardianQrDisplayActivity
    // =====================================================

    fun claimInvitationByQr(
        inviteId: String,
        qrToken: String,
        callback: ApiCallback
    ) {
        if (inviteId.isBlank() || qrToken.isBlank()) {
            callback.onError("QR 인증 정보를 확인할 수 없습니다.")
            return
        }

        postQr(
            path = "/qr/claim-scan",
            json = JSONObject()
                .put("inviteId", inviteId)
                .put("qrToken", qrToken),
            callback = callback
        )
    }

    // =====================================================
    // 6자리 인증번호로 초대 인증
    // 보호자 측 GuardianQrDisplayActivity
    // =====================================================

    fun claimInvitation(
        code: String,
        callback: ApiCallback
    ) {
        val normalizedCode = code.trim()

        if (!normalizedCode.matches(Regex("^[0-9]{6}$"))) {
            callback.onError("6자리 인증번호를 입력해 주세요.")
            return
        }

        postQr(
            path = "/qr/claim",
            json = JSONObject()
                .put("code", normalizedCode),
            callback = callback
        )
    }

    // =====================================================
    // 보호자 승인 / 거절
    // 보호자 측 GuardianQrDisplayActivity
    // =====================================================

    fun respondInvitation(
        inviteId: String,
        decision: String,
        callback: ApiCallback
    ) {
        val normalizedDecision = decision.trim().lowercase()

        if (inviteId.isBlank()) {
            callback.onError("QR 초대 정보를 확인할 수 없습니다.")
            return
        }

        if (normalizedDecision !in listOf("accept", "reject")) {
            callback.onError("잘못된 승인 요청입니다.")
            return
        }

        postQr(
            path = "/qr/respond",
            json = JSONObject()
                .put("inviteId", inviteId)
                .put("decision", normalizedDecision),
            callback = callback
        )
    }

    // =====================================================
    // 사용자 최종 승인 / 거절
    // 사용자 측 GuardianQrActivity
    // =====================================================

    fun respondAsUser(
        inviteId: String,
        decision: String,
        callback: ApiCallback
    ) {
        val normalizedDecision = decision.trim().lowercase()

        if (inviteId.isBlank()) {
            callback.onError("QR 초대 정보를 확인할 수 없습니다.")
            return
        }

        if (normalizedDecision !in listOf("accept", "reject")) {
            callback.onError("잘못된 승인 요청입니다.")
            return
        }

        postQr(
            path = "/qr/user-respond",
            json = JSONObject()
                .put("inviteId", inviteId)
                .put("decision", normalizedDecision),
            callback = callback
        )
    }

    // =====================================================
    // 현재 로그인 계정의 QR 연결 조회
    // =====================================================

    fun getMyQrConnection(
        callback: ApiCallback
    ) {
        postQr(
            path = "/qr/my-connection",
            json = JSONObject(),
            callback = callback
        )
    }

    // =====================================================
    // QR 연결 해제 요청
    // =====================================================

    fun requestQrDisconnect(
        callback: ApiCallback
    ) {
        postQr(
            path = "/qr/disconnect/request",
            json = JSONObject(),
            callback = callback
        )
    }

    // =====================================================
    // QR 연결 해제 승인 / 거절
    // =====================================================

    fun respondConnectionDisconnect(
        connectionId: String,
        requestId: String,
        decision: String,
        callback: ApiCallback
    ) {
        if (connectionId.isBlank() || requestId.isBlank()) {
            callback.onError("연결 해제 요청 정보를 확인할 수 없습니다.")
            return
        }

        val normalizedDecision = decision.trim().lowercase()

        if (normalizedDecision !in listOf("accept", "reject")) {
            callback.onError("잘못된 연결 해제 요청입니다.")
            return
        }

        postQr(
            path = "/qr/disconnect/respond",
            json = JSONObject()
                .put("connectionId", connectionId)
                .put("requestId", requestId)
                .put("decision", normalizedDecision),
            callback = callback
        )
    }

    // =====================================================
    // FCM 토큰 등록
    // 사용자와 보호자 계정 공통
    // =====================================================

    fun registerCurrentPushToken() {

        val currentUser =
            FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {
            Log.w(
                TAG,
                "FCM token registration skipped: no signed-in user"
            )
            return
        }

        val originalUid = currentUser.uid

        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { fcmToken ->

                if (fcmToken.isNullOrBlank()) {
                    Log.e(TAG, "FCM token is empty")
                    return@addOnSuccessListener
                }

                val latestUid =
                    FirebaseAuth.getInstance().currentUser?.uid

                if (latestUid != originalUid) {
                    Log.w(
                        TAG,
                        "FCM registration cancelled: account changed"
                    )
                    return@addOnSuccessListener
                }

                registerPushToken(fcmToken)
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Failed to get FCM token", error)
            }
    }

    // =====================================================
    // FCM 토큰을 QR Worker에 등록
    // =====================================================

    fun registerPushToken(
        fcmToken: String
    ) {
        if (fcmToken.isBlank()) {
            Log.w(TAG, "Cannot register an empty FCM token")
            return
        }

        val callback = object : ApiCallback {

            override fun onSuccess(response: JSONObject) {
                Log.d(TAG, "FCM token registered successfully")
            }

            override fun onError(message: String) {
                Log.e(TAG, "FCM token registration failed: $message")
            }
        }

        postQr(
            path = "/push/register",
            json = JSONObject()
                .put("fcmToken", fcmToken)
                .put("token", fcmToken)
                .put("platform", "android"),
            callback = callback
        )
    }

    // =====================================================
    // QR Worker 공통 POST
    // =====================================================

    private fun postQr(
        path: String,
        json: JSONObject,
        callback: ApiCallback
    ) {
        postToWorker(
            baseUrl = QR_WORKER_BASE_URL,
            path = path,
            json = json,
            callback = callback
        )
    }

    // =====================================================
    // Worker 공통 인증 및 POST 처리
    // =====================================================

    private fun postToWorker(
        baseUrl: String,
        path: String,
        json: JSONObject,
        callback: ApiCallback
    ) {

        val firebaseUser =
            FirebaseAuth.getInstance().currentUser

        if (firebaseUser == null) {
            callback.onError("로그인 정보를 확인할 수 없습니다.")
            return
        }

        val originalUid = firebaseUser.uid

        firebaseUser.getIdToken(false)
            .addOnSuccessListener { tokenResult ->

                val idToken = tokenResult.token

                if (idToken.isNullOrBlank()) {
                    callback.onError(
                        "인증 토큰을 가져오지 못했습니다."
                    )
                    return@addOnSuccessListener
                }

                val currentUid =
                    FirebaseAuth.getInstance().currentUser?.uid

                if (currentUid != originalUid) {
                    callback.onError(
                        "로그인 계정이 변경되었습니다. 다시 시도해 주세요."
                    )
                    return@addOnSuccessListener
                }

                val requestBody = json.toString()
                    .toRequestBody(jsonMediaType)

                val request = Request.Builder()
                    .url(baseUrl + path)
                    .post(requestBody)
                    .addHeader(
                        "Authorization",
                        "Bearer $idToken"
                    )
                    .addHeader(
                        "Content-Type",
                        "application/json"
                    )
                    .build()

                client.newCall(request).enqueue(
                    object : Callback {

                        override fun onFailure(
                            call: Call,
                            e: IOException
                        ) {
                            Log.e(
                                TAG,
                                "API network error: $path",
                                e
                            )

                            callback.onError(
                                "서버에 연결하지 못했습니다. 인터넷 연결을 확인해 주세요."
                            )
                        }

                        override fun onResponse(
                            call: Call,
                            response: Response
                        ) {
                            response.use { httpResponse ->

                                val responseText =
                                    httpResponse.body?.string().orEmpty()

                                val latestUid =
                                    FirebaseAuth.getInstance()
                                        .currentUser?.uid

                                if (latestUid != originalUid) {
                                    Log.w(
                                        TAG,
                                        "Response ignored: account changed ($path)"
                                    )

                                    callback.onError(
                                        "로그인 계정이 변경되어 응답을 처리하지 않았습니다."
                                    )
                                    return
                                }

                                val result = try {
                                    JSONObject(responseText)
                                } catch (e: Exception) {
                                    Log.e(
                                        TAG,
                                        "Invalid JSON response: $path",
                                        e
                                    )

                                    callback.onError(
                                        "서버 응답을 확인할 수 없습니다."
                                    )
                                    return
                                }

                                if (
                                    httpResponse.isSuccessful &&
                                    result.optBoolean("success", false)
                                ) {
                                    callback.onSuccess(result)
                                } else {
                                    val errorMessage =
                                        result.optString("error")
                                            .takeIf { message ->
                                                message.isNotBlank() &&
                                                        message != "null"
                                            }
                                            ?: "요청을 처리하지 못했습니다."

                                    Log.w(
                                        TAG,
                                        "API error: $path, $errorMessage"
                                    )

                                    callback.onError(errorMessage)
                                }
                            }
                        }
                    }
                )
            }
            .addOnFailureListener { error ->

                Log.e(
                    TAG,
                    "Firebase token error: $path",
                    error
                )

                callback.onError(
                    "로그인 인증을 확인하지 못했습니다."
                )
            }
    }
}
