package com.example.myapplication

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class CareMateFirebaseMessagingService : FirebaseMessagingService() {

    companion object {

        private const val CHANNEL_ID =
            "caremate_guardian_connection"

        private const val CHANNEL_NAME =
            "보호자 연결 알림"

        private const val CHANNEL_DESCRIPTION =
            "보호자 연결 요청 및 연결 해제 요청을 알려드립니다."

        private const val PREFS_NAME = "caremate_fcm"
        private const val KEY_FCM_TOKEN = "fcm_token"

        // =================================================
        // QR 연결 알림
        // =================================================

        private const val TYPE_QR_CONNECTION_RESULT =
            "qr_connection_result"

        private const val TYPE_QR_GUARDIAN_CLAIMED =
            "qr_guardian_claimed"

        private const val TYPE_QR_GUARDIAN_RESPONSE =
            "qr_guardian_response"

        private const val TYPE_QR_USER_RESPONSE =
            "qr_user_response"

        private const val TYPE_QR_DISCONNECT_REQUEST =
            "qr_disconnect_request"

        private const val TYPE_QR_DISCONNECT_REJECTED =
            "qr_disconnect_rejected"

        private const val TYPE_QR_DISCONNECTED =
            "qr_disconnected"

        private const val TYPE_QR_DISCONNECT_ACCEPTED =
            "qr_disconnect_accepted"

        // =================================================
        // 아이디 검색 연결 알림
        // =================================================

        private const val TYPE_ID_CONNECTION_REQUEST =
            "id_connection_request"

        private const val TYPE_ID_CONNECTION_RESULT =
            "id_connection_result"

        private const val TYPE_ID_DISCONNECT_REQUEST =
            "id_disconnect_request"

        private const val TYPE_ID_DISCONNECT_RESULT =
            "id_disconnect_result"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    // =====================================================
    // FCM 토큰 갱신
    // =====================================================

    override fun onNewToken(token: String) {
        super.onNewToken(token)

        getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )
            .edit()
            .putString(KEY_FCM_TOKEN, token)
            .apply()

        registerTokenWhenSignedIn(token)
    }

    private fun registerTokenWhenSignedIn(token: String) {

        val currentUser =
            FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {
            return
        }

        // QR Worker의 /push/register를 사용합니다.
        // 사용자와 보호자 계정 모두 동일한 방식으로 등록합니다.
        CareMateWorkerApi.registerPushToken(token)
    }

    // =====================================================
    // FCM 메시지 수신
    // =====================================================

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        val data = message.data

        val title = message.notification?.title
            ?: data["title"]
            ?: "CareMate 알림"

        val body = message.notification?.body
            ?: data["body"]
            ?: "새로운 알림이 도착했습니다."

        when (data["type"]) {

            // ---------------------------------------------
            // 기존 QR 연결 알림
            // ---------------------------------------------

            TYPE_QR_CONNECTION_RESULT,
            TYPE_QR_GUARDIAN_CLAIMED,
            TYPE_QR_GUARDIAN_RESPONSE,
            TYPE_QR_USER_RESPONSE,
            TYPE_QR_DISCONNECT_REJECTED,
            TYPE_QR_DISCONNECTED,
            TYPE_QR_DISCONNECT_ACCEPTED -> {

                showNotification(
                    title = title,
                    body = body,
                    notificationType =
                        data["type"] ?: TYPE_QR_CONNECTION_RESULT
                )
            }

            // ---------------------------------------------
            // QR 연결 해제 요청
            // ---------------------------------------------

            TYPE_QR_DISCONNECT_REQUEST -> {

                val connectionId = data["connectionId"]
                val requestId = data["requestId"]

                if (
                    connectionId.isNullOrBlank() ||
                    requestId.isNullOrBlank()
                ) {
                    return
                }

                showNotification(
                    title = title,
                    body = body,
                    notificationType =
                        TYPE_QR_DISCONNECT_REQUEST,
                    connectionId = connectionId,
                    requestId = requestId,
                    source = "qr"
                )
            }

            // ---------------------------------------------
            // 아이디 검색 연결 요청 도착
            // ---------------------------------------------

            TYPE_ID_CONNECTION_REQUEST -> {

                val requestId = data["requestId"]

                if (requestId.isNullOrBlank()) {
                    return
                }

                showNotification(
                    title = title,
                    body = body,
                    notificationType =
                        TYPE_ID_CONNECTION_REQUEST,
                    requestId = requestId,
                    source = "id"
                )
            }

            // ---------------------------------------------
            // 아이디 검색 연결 승인 / 거절 결과
            // ---------------------------------------------

            TYPE_ID_CONNECTION_RESULT -> {

                showNotification(
                    title = title,
                    body = body,
                    notificationType =
                        TYPE_ID_CONNECTION_RESULT,
                    requestId = data["requestId"],
                    source = "id"
                )
            }

            // ---------------------------------------------
            // 아이디 방식 연결 해제 요청
            // ---------------------------------------------

            TYPE_ID_DISCONNECT_REQUEST -> {

                val connectionId = data["connectionId"]
                val requestId = data["requestId"]

                if (
                    connectionId.isNullOrBlank() ||
                    requestId.isNullOrBlank()
                ) {
                    return
                }

                showNotification(
                    title = title,
                    body = body,
                    notificationType =
                        TYPE_ID_DISCONNECT_REQUEST,
                    connectionId = connectionId,
                    requestId = requestId,
                    source = "id"
                )
            }

            // ---------------------------------------------
            // 아이디 방식 연결 해제 결과
            // ---------------------------------------------

            TYPE_ID_DISCONNECT_RESULT -> {

                showNotification(
                    title = title,
                    body = body,
                    notificationType =
                        TYPE_ID_DISCONNECT_RESULT,
                    connectionId = data["connectionId"],
                    source = "id"
                )
            }
        }
    }

    // =====================================================
    // 알림 채널
    // =====================================================

    private fun createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = CHANNEL_DESCRIPTION
            }

            val manager =
                getSystemService(
                    Context.NOTIFICATION_SERVICE
                ) as NotificationManager

            manager.createNotificationChannel(channel)
        }
    }

    // =====================================================
    // 알림 표시 및 화면 이동
    // =====================================================

    private fun showNotification(
        title: String,
        body: String,
        notificationType: String,
        connectionId: String? = null,
        requestId: String? = null,
        source: String? = null
    ) {

        val isDisconnectRequest =
            notificationType == TYPE_QR_DISCONNECT_REQUEST ||
                    notificationType == TYPE_ID_DISCONNECT_REQUEST

        val isGuardianRequest =
            notificationType == TYPE_ID_CONNECTION_REQUEST

        val notificationIntent: Intent =
            if (isDisconnectRequest || isGuardianRequest) {

                Intent(
                    this,
                    GuardianHomeActivity::class.java
                ).apply {

                    flags =
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP

                    putExtra(
                        "notification_type",
                        notificationType
                    )

                    connectionId?.let {
                        putExtra("connectionId", it)
                    }

                    requestId?.let {
                        putExtra("requestId", it)
                    }

                    source?.let {
                        putExtra("connection_source", it)
                    }
                }

            } else {

                packageManager.getLaunchIntentForPackage(
                    packageName
                ) ?: Intent(
                    this,
                    LoginActivity::class.java
                )
            }

        val notificationId =
            (System.currentTimeMillis() and 0x7FFFFFFF).toInt()

        val pendingIntent = PendingIntent.getActivity(
            this,
            notificationId,
            notificationIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val notification =
            NotificationCompat.Builder(
                this,
                CHANNEL_ID
            )
                .setSmallIcon(
                    R.drawable.ic_launcher_foreground
                )
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(body)
                )
                .setPriority(
                    NotificationCompat.PRIORITY_HIGH
                )
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

        val manager =
            getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager

        manager.notify(
            notificationId,
            notification
        )
    }
}
