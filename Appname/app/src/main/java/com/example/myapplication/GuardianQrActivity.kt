package com.example.myapplication

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale

class GuardianQrActivity : AppCompatActivity() {

    private lateinit var qrImage: ImageView
    private lateinit var codeText: TextView
    private lateinit var statusText: TextView
    private lateinit var countdownText: TextView
    private lateinit var createButton: Button

    private lateinit var qrContentLayout: View
    private lateinit var completedLayout: View
    private lateinit var backButton: TextView

    private val handler = Handler(Looper.getMainLooper())

    private val statusCheckInterval = 3000L

    private var expiresAtMillis = 0L

    // 서버 시간과 휴대폰 시간의 차이
    private var serverTimeOffsetMillis = 0L
    private var hasServerTimeOffset = false

    private var isCreatingRequest = false
    private var isCheckingStatus = false
    private var isResponding = false
    private var isApprovalDialogShowing = false
    private var isCompleted = false

    private var currentInviteId: String? = null

    private val preferences by lazy {
        getSharedPreferences(
            "caremate_qr_preferences",
            MODE_PRIVATE
        )
    }

    private val userUid: String?
        get() = FirebaseAuth.getInstance().currentUser?.uid

    private fun inviteIdKey() =
        "qr_invite_id_${userUid ?: "unknown"}"

    private fun qrPayloadKey() =
        "qr_payload_${userUid ?: "unknown"}"

    private fun qrCodeKey() =
        "qr_code_${userUid ?: "unknown"}"

    private fun expiresAtKey() =
        "qr_expires_at_${userUid ?: "unknown"}"

    private fun completedKey() =
        "qr_completed_${userUid ?: "unknown"}"

    private fun serverTimeOffsetKey() =
        "qr_server_time_offset_${userUid ?: "unknown"}"

    // ----------------------------------------------------
    // 저장된 QR 정보 삭제
    // ----------------------------------------------------

    private fun clearSavedQrInfo() {
        preferences.edit()
            .remove(inviteIdKey())
            .remove(qrPayloadKey())
            .remove(qrCodeKey())
            .remove(expiresAtKey())
            .apply()
    }

    // ----------------------------------------------------
    // 서버 만료 시간 변환
    // ----------------------------------------------------

    private fun parseServerExpiry(value: String): Long {

        val normalizedValue = value.trim()

        if (
            normalizedValue.isBlank() ||
            normalizedValue == "null"
        ) {
            return 0L
        }

        try {
            return Instant.parse(normalizedValue).toEpochMilli()
        } catch (_: Exception) {
        }

        try {
            return OffsetDateTime.parse(normalizedValue)
                .toInstant()
                .toEpochMilli()
        } catch (_: Exception) {
        }

        val numericValue = normalizedValue.toLongOrNull()

        if (numericValue != null && numericValue > 0L) {
            return if (numericValue < 10_000_000_000L) {
                numericValue * 1000L
            } else {
                numericValue
            }
        }

        return 0L
    }

    // ----------------------------------------------------
    // 서버 시간 동기화
    // ----------------------------------------------------

    /**
     * Worker에서 반환한 serverNow를 기준으로
     * 휴대폰 시간과 서버 시간의 차이를 계산한다.
     *
     * 계산한 차이는 같은 사용자 계정에 한해 저장한다.
     */
    private fun updateServerClock(response: JSONObject) {

        val serverNow = parseServerExpiry(
            response.optString("serverNow", "")
        )

        if (serverNow <= 0L) {
            return
        }

        serverTimeOffsetMillis =
            serverNow - System.currentTimeMillis()

        hasServerTimeOffset = true

        preferences.edit()
            .putLong(
                serverTimeOffsetKey(),
                serverTimeOffsetMillis
            )
            .apply()
    }

    /**
     * 휴대폰 현재 시간에 서버 시간 차이를 더해
     * 서버 기준 현재 시간을 계산한다.
     */
    private fun getCurrentServerTimeMillis(): Long {
        return System.currentTimeMillis() + serverTimeOffsetMillis
    }

    // ----------------------------------------------------
    // 서버 응답의 만료 시간 반영
    // ----------------------------------------------------

    /**
     * 서버 응답에 유효한 만료 시간이 있으면 반영한다.
     * 만료 시간이 없으면 기존에 저장된 값을 유지한다.
     */
    private fun updateExpiryFromResponse(response: JSONObject): Long {

        val serverExpiry = parseServerExpiry(
            response.optString("expiresAt", "")
        )

        if (serverExpiry > 0L) {

            expiresAtMillis = serverExpiry

            preferences.edit()
                .putLong(expiresAtKey(), serverExpiry)
                .apply()

            return serverExpiry
        }

        if (expiresAtMillis <= 0L) {
            expiresAtMillis = preferences.getLong(
                expiresAtKey(),
                0L
            )
        }

        return expiresAtMillis
    }

    // ----------------------------------------------------
    // 화면에 남은 시간 표시
    // ----------------------------------------------------

    private fun updateCountdown() {

        if (isFinishing || isDestroyed || isCompleted) {
            return
        }

        countdownText.visibility = View.VISIBLE

        // 서버 시간 동기화 전에는 잘못된 만료 시간을 표시하지 않는다.
        if (!hasServerTimeOffset) {
            countdownText.text = "남은 시간 확인 중..."
            return
        }

        val remaining =
            expiresAtMillis - getCurrentServerTimeMillis()

        if (expiresAtMillis <= 0L || remaining <= 0L) {
            countdownText.text = "남은 시간 00:00"
            handler.removeCallbacks(countdownRunnable)
            return
        }

        val totalSeconds = (remaining + 999L) / 1000L

        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60

        countdownText.text = String.format(
            Locale.getDefault(),
            "남은 시간 %02d:%02d",
            minutes,
            seconds
        )
    }

    private val countdownRunnable: Runnable = object : Runnable {

        override fun run() {

            if (isCompleted || isFinishing || isDestroyed) {
                return
            }

            updateCountdown()

            if (!hasServerTimeOffset) {
                handler.postDelayed(this, 1000L)
                return
            }

            if (
                expiresAtMillis > getCurrentServerTimeMillis()
            ) {
                handler.postDelayed(this, 1000L)
            } else {

                statusText.text =
                    "인증번호 유효시간이 만료되었습니다.\n" +
                            "서버에서 만료 상태를 확인하고 있습니다."

                scheduleStatusCheck()
            }
        }
    }

    // ----------------------------------------------------
    // 카운트다운 시작
    // ----------------------------------------------------

    private fun startCountdown() {

        handler.removeCallbacks(countdownRunnable)

        countdownText.visibility = View.VISIBLE

        if (
            expiresAtMillis <= 0L ||
            !hasServerTimeOffset
        ) {
            countdownText.text = "남은 시간 확인 중..."
            return
        }

        updateCountdown()

        if (
            expiresAtMillis > getCurrentServerTimeMillis()
        ) {
            handler.postDelayed(countdownRunnable, 1000L)
        } else {
            scheduleStatusCheck()
        }
    }

    // ----------------------------------------------------
    // 상태 확인 실패 화면
    // ----------------------------------------------------

    private fun showStatusRetryButton(message: String? = null) {

        val errorMessage = message
            ?.takeIf { it.isNotBlank() }
            ?: "알 수 없는 오류"

        statusText.text =
            "이전 연결 상태를 확인하지 못했습니다.\n\n" +
                    "오류 내용: $errorMessage\n\n" +
                    "잠시 후 다시 확인하거나 아래 버튼을 눌러 주세요."

        createButton.text = "연결 상태 다시 확인하기"
        createButton.isEnabled = true
        createButton.visibility = View.VISIBLE
    }

    // ----------------------------------------------------
    // 서버에서 이전 QR 초대 정보를 찾지 못한 경우
    // ----------------------------------------------------

    private fun handleMissingInvitation() {

        handler.removeCallbacks(statusCheckRunnable)
        handler.removeCallbacks(countdownRunnable)

        currentInviteId = null
        expiresAtMillis = 0L

        isCheckingStatus = false
        isCreatingRequest = false
        isResponding = false
        isApprovalDialogShowing = false

        clearSavedQrInfo()

        preferences.edit()
            .putBoolean(completedKey(), false)
            .apply()

        qrImage.setImageBitmap(null)
        qrImage.visibility = View.VISIBLE

        codeText.text = "------"
        countdownText.text = ""

        qrContentLayout.visibility = View.VISIBLE
        completedLayout.visibility = View.GONE

        statusText.text =
            "이전 인증번호 정보를 찾을 수 없습니다.\n" +
                    "새 인증번호를 생성해 주세요."

        createButton.visibility = View.VISIBLE
        createButton.text = "인증번호 생성하기"
        createButton.isEnabled = true
    }

    // ----------------------------------------------------
    // 서버 상태 주기적 확인
    // ----------------------------------------------------

    private val statusCheckRunnable: Runnable = object : Runnable {

        override fun run() {

            val inviteId = currentInviteId ?: return

            if (isFinishing || isDestroyed || isCompleted) {
                return
            }

            if (isCheckingStatus || isResponding) {
                handler.postDelayed(this, statusCheckInterval)
                return
            }

            isCheckingStatus = true

            CareMateWorkerApi.getInvitationStatus(
                inviteId = inviteId,
                callback = object : CareMateWorkerApi.ApiCallback {

                    override fun onSuccess(response: JSONObject) {

                        runOnUiThread {

                            isCheckingStatus = false

                            if (isFinishing || isDestroyed) {
                                return@runOnUiThread
                            }

                            if (currentInviteId != inviteId) {
                                return@runOnUiThread
                            }

                            handleInvitationStatus(response)
                        }
                    }

                    override fun onError(message: String) {

                        runOnUiThread {

                            isCheckingStatus = false

                            if (isFinishing || isDestroyed) {
                                return@runOnUiThread
                            }

                            if (currentInviteId != inviteId) {
                                return@runOnUiThread
                            }

                            if (message.contains("QR 초대 정보를 찾을 수 없습니다.")) {
                                handleMissingInvitation()
                            } else {
                                showStatusRetryButton(message)
                                scheduleStatusCheck()
                            }
                        }
                    }
                }
            )
        }
    }

    // ----------------------------------------------------
    // 화면 초기화
    // ----------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_guardian_qr)

        qrImage = findViewById(R.id.guardianQrImage)
        codeText = findViewById(R.id.tvQrCode)
        statusText = findViewById(R.id.tvQrStatus)
        countdownText = findViewById(R.id.tvQrCountdown)

        createButton = findViewById(R.id.btnCreateQrRequest)

        qrContentLayout = findViewById(R.id.layoutQrContent)
        completedLayout = findViewById(R.id.layoutQrCompleted)

        backButton = findViewById(R.id.btnBack)

        countdownText.visibility = View.VISIBLE

        backButton.apply {
            visibility = View.VISIBLE
            isClickable = true
            isFocusable = true

            setOnClickListener {
                finish()
            }
        }

        createButton.setOnClickListener {

            if (
                isCreatingRequest ||
                isCheckingStatus ||
                isResponding ||
                isCompleted
            ) {
                return@setOnClickListener
            }

            val savedInviteId = currentInviteId

            if (!savedInviteId.isNullOrBlank()) {
                checkSavedInvitation(savedInviteId)
                return@setOnClickListener
            }

            createQrRequest()
        }

        restorePreviousState()
    }

    // ----------------------------------------------------
    // 이전 QR 인증 상태 복원
    // ----------------------------------------------------

    private fun restorePreviousState() {

        val uid = userUid

        if (uid.isNullOrBlank()) {
            statusText.text = "로그인 정보를 확인할 수 없습니다."
            createButton.isEnabled = false
            return
        }

        // 이전에 저장한 서버 시간 차이를 먼저 복원한다.
        hasServerTimeOffset =
            preferences.contains(serverTimeOffsetKey())

        if (hasServerTimeOffset) {
            serverTimeOffsetMillis = preferences.getLong(
                serverTimeOffsetKey(),
                0L
            )
        }

        val wasCompleted = preferences.getBoolean(
            completedKey(),
            false
        )

        if (wasCompleted) {
            checkCompletedConnectionStatus()
            return
        }

        val savedInviteId = preferences.getString(
            inviteIdKey(),
            null
        )

        if (savedInviteId.isNullOrBlank()) {

            clearSavedQrInfo()

            preferences.edit()
                .putBoolean(completedKey(), false)
                .apply()

            createButton.isEnabled = true
            createButton.text = "인증번호 생성하기"

            countdownText.text = ""
            return
        }

        currentInviteId = savedInviteId

        expiresAtMillis = preferences.getLong(
            expiresAtKey(),
            0L
        )

        if (
            expiresAtMillis > 0L &&
            hasServerTimeOffset
        ) {
            startCountdown()
        } else {
            countdownText.text = "남은 시간 확인 중..."
        }

        statusText.text =
            "이전 연결 요청 상태를 확인하고 있습니다."

        createButton.isEnabled = false

        checkSavedInvitation(savedInviteId)
    }

    // ----------------------------------------------------
// 기존 QR 연결 완료 상태 확인
// ----------------------------------------------------

    private fun checkCompletedConnectionStatus() {

        statusText.text =
            "현재 보호자 연결 상태를 확인하고 있습니다."

        createButton.visibility = View.GONE

        CareMateWorkerApi.getMyQrConnection(
            object : CareMateWorkerApi.ApiCallback {

                override fun onSuccess(response: JSONObject) {

                    runOnUiThread {

                        if (isFinishing || isDestroyed) {
                            return@runOnUiThread
                        }

                        val connected = response.optBoolean(
                            "connected",
                            false
                        )

                        val status = response.optString("status")

                        // 아직 연결되어 있거나 해제 요청이 진행 중인 경우
                        if (
                            connected ||
                            status == "accepted" ||
                            status == "disconnect_pending"
                        ) {
                            preferences.edit()
                                .putBoolean(completedKey(), true)
                                .apply()

                            showCompletedScreen(showToast = false)

                        } else {

                            // 실제 연결이 해제된 경우
                            resetQrScreenAfterDisconnect()
                        }
                    }
                }

                override fun onError(message: String) {

                    runOnUiThread {

                        if (isFinishing || isDestroyed) {
                            return@runOnUiThread
                        }

                        // 서버 확인 실패를 연결 해제로 판단하지 않는다.
                        showCompletedScreen(showToast = false)

                        statusText.text =
                            "보호자 연결 상태를 확인하지 못했습니다.\n" +
                                    "인터넷 연결을 확인한 후 다시 화면에 들어와 주세요."
                    }
                }
            }
        )
    }

    // ----------------------------------------------------
// QR 연결 해제 후 새 인증 화면으로 전환
// ----------------------------------------------------

    private fun resetQrScreenAfterDisconnect() {

        isCompleted = false

        isCreatingRequest = false
        isCheckingStatus = false
        isResponding = false
        isApprovalDialogShowing = false

        handler.removeCallbacks(countdownRunnable)
        handler.removeCallbacks(statusCheckRunnable)

        currentInviteId = null
        expiresAtMillis = 0L

        clearSavedQrInfo()

        preferences.edit()
            .putBoolean(completedKey(), false)
            .apply()

        qrContentLayout.visibility = View.VISIBLE
        completedLayout.visibility = View.GONE

        qrImage.visibility = View.VISIBLE
        qrImage.setImageBitmap(null)

        codeText.visibility = View.VISIBLE
        codeText.text = "------"

        countdownText.visibility = View.VISIBLE
        countdownText.text = ""

        statusText.text =
            "보호자 연결이 해제되었습니다.\n" +
                    "새로운 보호자와 연결하려면 인증번호를 생성해 주세요."

        createButton.visibility = View.VISIBLE
        createButton.text = "인증번호 생성하기"
        createButton.isEnabled = true

        Toast.makeText(
            this,
            "새로운 보호자와 QR 인증을 진행할 수 있습니다.",
            Toast.LENGTH_LONG
        ).show()
    }

    // ----------------------------------------------------
    // 저장된 초대의 서버 상태 확인
    // ----------------------------------------------------

    private fun checkSavedInvitation(inviteId: String) {

        if (
            isCheckingStatus ||
            isFinishing ||
            isDestroyed ||
            isResponding
        ) {
            return
        }

        isCheckingStatus = true

        createButton.isEnabled = false
        createButton.text = "상태 확인 중..."

        statusText.text =
            "이전 연결 요청 상태를 확인하고 있습니다."

        CareMateWorkerApi.getInvitationStatus(
            inviteId = inviteId,
            callback = object : CareMateWorkerApi.ApiCallback {

                override fun onSuccess(response: JSONObject) {

                    runOnUiThread {

                        isCheckingStatus = false

                        if (isFinishing || isDestroyed) {
                            return@runOnUiThread
                        }

                        if (currentInviteId != inviteId) {
                            return@runOnUiThread
                        }

                        handleInvitationStatus(response)
                    }
                }

                override fun onError(message: String) {

                    runOnUiThread {

                        isCheckingStatus = false

                        if (isFinishing || isDestroyed) {
                            return@runOnUiThread
                        }

                        if (currentInviteId != inviteId) {
                            return@runOnUiThread
                        }

                        if (message.contains("QR 초대 정보를 찾을 수 없습니다.")) {
                            handleMissingInvitation()
                        } else {
                            showStatusRetryButton(message)
                        }
                    }
                }
            }
        )
    }

    // ----------------------------------------------------
    // 저장된 QR 화면 복원
    // ----------------------------------------------------

    private fun restoreQrDisplay(): Boolean {

        val savedPayload = preferences.getString(
            qrPayloadKey(),
            null
        )

        val savedCode = preferences.getString(
            qrCodeKey(),
            null
        )

        if (
            savedPayload.isNullOrBlank() ||
            savedCode.isNullOrBlank() ||
            !savedCode.matches(Regex("^\\d{6}$"))
        ) {
            return false
        }

        val bitmap = generateQrBitmap(savedPayload)
            ?: return false

        qrContentLayout.visibility = View.VISIBLE
        completedLayout.visibility = View.GONE

        qrImage.visibility = View.VISIBLE
        qrImage.setImageBitmap(bitmap)

        codeText.visibility = View.VISIBLE
        countdownText.visibility = View.VISIBLE

        codeText.text = savedCode

        createButton.text = "새 인증번호 생성하기"
        createButton.isEnabled = false

        return true
    }

    // ----------------------------------------------------
    // 서버 연결 상태에 따른 화면 처리
    // ----------------------------------------------------

    private fun handleInvitationStatus(response: JSONObject) {

        // 모든 상태 응답에서 서버 시간을 동기화한다.
        updateServerClock(response)

        val status = response.optString("status")

        when (status) {

            "open" -> {

                createButton.isEnabled = false

                updateExpiryFromResponse(response)

                val restored = restoreQrDisplay()

                if (restored) {

                    if (expiresAtMillis > 0L) {
                        startCountdown()
                    } else {
                        countdownText.text = "남은 시간 확인 중..."
                    }

                    statusText.text =
                        "인증번호를 보호자에게 전달해 주세요."

                } else {

                    countdownText.visibility = View.VISIBLE
                    countdownText.text = "남은 시간 확인 중..."

                    statusText.text =
                        "기존 인증번호가 생성되어 있습니다.\n" +
                                "현재 인증번호의 유효시간이 끝나면\n" +
                                "새 인증번호를 생성할 수 있습니다."
                }

                scheduleStatusCheck()
            }

            "guardian_pending" -> {

                createButton.isEnabled = false

                qrContentLayout.visibility = View.VISIBLE
                completedLayout.visibility = View.GONE

                qrImage.visibility = View.GONE
                codeText.visibility = View.GONE
                countdownText.visibility = View.VISIBLE

                statusText.text =
                    "보호자가 연결 요청을 확인하고 있습니다."

                updateExpiryFromResponse(response)

                if (expiresAtMillis > 0L) {
                    startCountdown()
                } else {
                    countdownText.text = "남은 시간 확인 중..."
                }

                scheduleStatusCheck()
            }

            "guardian_approved" -> {

                createButton.isEnabled = false

                qrContentLayout.visibility = View.GONE

                statusText.text =
                    "보호자가 승인했습니다.\n" +
                            "최종 연결 여부를 선택해 주세요."

                handler.removeCallbacks(statusCheckRunnable)

                showUserApprovalDialog()
            }

            "accepted" -> {

                preferences.edit()
                    .putBoolean(completedKey(), true)
                    .apply()

                clearSavedQrInfo()

                showCompletedScreen()
            }

            "rejected" -> {

                stopCurrentRequest()

                statusText.text =
                    "연결 요청이 거절되었습니다.\n" +
                            "새 인증번호를 생성할 수 있습니다."

                createButton.isEnabled = true
                createButton.text = "새 인증번호 생성하기"
            }

            "expired" -> {

                stopCurrentRequest()

                qrImage.setImageBitmap(null)
                qrImage.visibility = View.VISIBLE

                codeText.text = "------"

                qrContentLayout.visibility = View.VISIBLE
                countdownText.visibility = View.VISIBLE
                countdownText.text = "남은 시간 00:00"

                statusText.text =
                    "인증번호 유효시간이 만료되었습니다.\n" +
                            "새 인증번호를 생성할 수 있습니다."

                createButton.isEnabled = true
                createButton.text = "새 인증번호 생성하기"
            }

            else -> {

                createButton.isEnabled = true

                statusText.text =
                    "연결 상태를 확인할 수 없습니다.\n\n" +
                            "서버 응답 상태: ${status.ifBlank { "없음" }}"

                createButton.text = "연결 상태 다시 확인하기"

                scheduleStatusCheck()
            }
        }
    }

    // ----------------------------------------------------
    // 서버 상태 확인 예약
    // ----------------------------------------------------

    private fun scheduleStatusCheck() {

        if (
            currentInviteId != null &&
            !isCompleted &&
            !isFinishing &&
            !isDestroyed
        ) {

            handler.removeCallbacks(statusCheckRunnable)

            handler.postDelayed(
                statusCheckRunnable,
                statusCheckInterval
            )
        }
    }

    // ----------------------------------------------------
    // QR 및 6자리 인증번호 생성
    // ----------------------------------------------------

    private fun createQrRequest() {

        if (
            isCreatingRequest ||
            isCheckingStatus ||
            isResponding ||
            isCompleted
        ) {
            return
        }

        if (userUid.isNullOrBlank()) {

            Toast.makeText(
                this,
                "로그인 정보를 확인할 수 없습니다.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        isCreatingRequest = true

        createButton.isEnabled = false
        createButton.text = "인증번호 생성 중..."

        statusText.text =
            "QR 인증 정보를 생성하고 있습니다."

        countdownText.visibility = View.VISIBLE
        countdownText.text = "남은 시간 계산 중..."

        codeText.text = "------"
        qrImage.setImageBitmap(null)
        qrImage.visibility = View.VISIBLE

        handler.removeCallbacks(countdownRunnable)
        handler.removeCallbacks(statusCheckRunnable)

        expiresAtMillis = 0L

        CareMateWorkerApi.createInvitation(
            callback = object : CareMateWorkerApi.ApiCallback {

                override fun onSuccess(response: JSONObject) {

                    runOnUiThread {

                        if (isFinishing || isDestroyed) {
                            return@runOnUiThread
                        }

                        // QR 생성 응답으로 서버 시간 동기화
                        updateServerClock(response)

                        val qrPayload = response.optString("qrPayload")
                        val inviteId = response.optString("inviteId")
                        val code = response.optString("code")

                        if (
                            qrPayload.isBlank() ||
                            inviteId.isBlank() ||
                            !code.matches(Regex("^\\d{6}$"))
                        ) {

                            handleRequestFailure(
                                "서버에서 QR 인증 정보를 올바르게 받지 못했습니다."
                            )

                            return@runOnUiThread
                        }

                        // 서버가 반환한 절대 만료 시간만 사용한다.
                        val serverExpiry = parseServerExpiry(
                            response.optString("expiresAt", "")
                        )

                        // 서버 시간 동기화가 되지 않았거나
                        // 만료 시간이 이미 지난 경우 생성 실패 처리
                        if (
                            !hasServerTimeOffset ||
                            serverExpiry <= 0L ||
                            serverExpiry <= getCurrentServerTimeMillis()
                        ) {

                            handleRequestFailure(
                                "서버에서 유효한 인증번호 만료 시간을 받지 못했습니다.\n" +
                                        "잠시 후 다시 생성해 주세요."
                            )

                            return@runOnUiThread
                        }

                        val bitmap = generateQrBitmap(qrPayload)

                        if (bitmap == null) {

                            handleRequestFailure(
                                "QR 코드 이미지 생성에 실패했습니다."
                            )

                            return@runOnUiThread
                        }

                        currentInviteId = inviteId
                        expiresAtMillis = serverExpiry

                        preferences.edit()
                            .putString(inviteIdKey(), inviteId)
                            .putString(qrPayloadKey(), qrPayload)
                            .putString(qrCodeKey(), code)
                            .putLong(expiresAtKey(), serverExpiry)
                            .putBoolean(completedKey(), false)
                            .apply()

                        qrContentLayout.visibility = View.VISIBLE
                        completedLayout.visibility = View.GONE

                        qrImage.visibility = View.VISIBLE
                        codeText.visibility = View.VISIBLE
                        countdownText.visibility = View.VISIBLE

                        qrImage.setImageBitmap(bitmap)
                        codeText.text = code

                        statusText.text =
                            "6자리 인증번호를 보호자에게 전달해 주세요."

                        createButton.text = "새 인증번호 생성하기"
                        createButton.isEnabled = false

                        isCreatingRequest = false

                        startCountdown()
                        scheduleStatusCheck()
                    }
                }

                override fun onError(message: String) {

                    runOnUiThread {

                        if (isFinishing || isDestroyed) {
                            return@runOnUiThread
                        }

                        handleRequestFailure(message)
                    }
                }
            }
        )
    }

    // ----------------------------------------------------
    // 보호자 승인 후 사용자 최종 승인 팝업
    // ----------------------------------------------------

    private fun showUserApprovalDialog() {

        if (
            isApprovalDialogShowing ||
            isFinishing ||
            isDestroyed
        ) {
            return
        }

        isApprovalDialogShowing = true

        CareMateDialog.show(
            context = this,
            title = "보호자 연결 승인",
            message =
                "보호자가 연결 요청을 승인했습니다.\n\n" +
                        "해당 보호자와 계정을 연결하시겠습니까?",
            iconText = "🤝",
            positiveText = "승인",
            negativeText = "거절",
            onPositive = {
                isApprovalDialogShowing = false
                respondToInvitation("accept")
            },
            onNegative = {
                isApprovalDialogShowing = false
                respondToInvitation("reject")
            },
            onCancel = {
                isApprovalDialogShowing = false
                scheduleStatusCheck()
            }
        )
    }

    // ----------------------------------------------------
    // 사용자 최종 승인 또는 거절
    // ----------------------------------------------------

    private fun respondToInvitation(decision: String) {

        val inviteId = currentInviteId

        if (inviteId.isNullOrBlank() || isResponding) {
            return
        }

        isResponding = true

        statusText.text =
            if (decision == "accept") {
                "보호자 연결을 최종 승인하고 있습니다."
            } else {
                "보호자 연결 요청을 거절하고 있습니다."
            }

        CareMateWorkerApi.respondAsUser(
            inviteId = inviteId,
            decision = decision,
            callback = object : CareMateWorkerApi.ApiCallback {

                override fun onSuccess(response: JSONObject) {

                    runOnUiThread {

                        isResponding = false

                        if (isFinishing || isDestroyed) {
                            return@runOnUiThread
                        }

                        when (response.optString("status")) {

                            "accepted" -> {

                                preferences.edit()
                                    .putBoolean(completedKey(), true)
                                    .apply()

                                clearSavedQrInfo()

                                showCompletedScreen()
                            }

                            "rejected" -> {

                                stopCurrentRequest()

                                statusText.text =
                                    "보호자 연결 요청을 거절했습니다.\n" +
                                            "새 인증번호를 생성할 수 있습니다."

                                createButton.isEnabled = true
                                createButton.text = "새 인증번호 생성하기"
                            }

                            else -> {

                                statusText.text =
                                    "연결 상태를 다시 확인해 주세요."

                                scheduleStatusCheck()
                            }
                        }
                    }
                }

                override fun onError(message: String) {

                    runOnUiThread {

                        isResponding = false

                        if (isFinishing || isDestroyed) {
                            return@runOnUiThread
                        }

                        statusText.text =
                            "최종 승인 처리에 실패했습니다.\n\n$message"

                        Toast.makeText(
                            this@GuardianQrActivity,
                            message,
                            Toast.LENGTH_LONG
                        ).show()

                        scheduleStatusCheck()
                    }
                }
            }
        )
    }

    // ----------------------------------------------------
    // QR 인증 완료 화면
    // ----------------------------------------------------

    private fun showCompletedScreen(
        showToast: Boolean = true
    ) {

        isCompleted = true

        isCreatingRequest = false
        isCheckingStatus = false
        isResponding = false

        handler.removeCallbacks(countdownRunnable)
        handler.removeCallbacks(statusCheckRunnable)

        qrContentLayout.visibility = View.GONE
        completedLayout.visibility = View.VISIBLE

        codeText.visibility = View.GONE
        countdownText.visibility = View.GONE

        statusText.text =
            "보호자와 연결이 완료되었습니다."

        createButton.visibility = View.GONE
        backButton.visibility = View.VISIBLE

        currentInviteId = null

        if (showToast) {
            Toast.makeText(
                this,
                "보호자 연결이 완료되었습니다.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // ----------------------------------------------------
    // 현재 연결 요청 중단 및 초기화
    // ----------------------------------------------------

    private fun stopCurrentRequest() {

        handler.removeCallbacks(countdownRunnable)
        handler.removeCallbacks(statusCheckRunnable)

        currentInviteId = null
        expiresAtMillis = 0L

        isCheckingStatus = false
        isResponding = false
        isApprovalDialogShowing = false

        clearSavedQrInfo()

        preferences.edit()
            .putBoolean(completedKey(), false)
            .apply()

        countdownText.text = ""
    }

    // ----------------------------------------------------
    // QR Payload를 Bitmap으로 변환
    // ----------------------------------------------------

    private fun generateQrBitmap(payload: String): Bitmap? {

        return try {

            val size = 600

            val bitMatrix = QRCodeWriter().encode(
                payload,
                BarcodeFormat.QR_CODE,
                size,
                size
            )

            val pixels = IntArray(size * size)

            for (y in 0 until size) {
                for (x in 0 until size) {

                    pixels[y * size + x] =
                        if (bitMatrix[x, y]) {
                            Color.BLACK
                        } else {
                            Color.WHITE
                        }
                }
            }

            Bitmap.createBitmap(
                pixels,
                size,
                size,
                Bitmap.Config.ARGB_8888
            )

        } catch (_: Exception) {
            null
        }
    }

    // ----------------------------------------------------
    // 요청 실패 시 화면 복구
    // ----------------------------------------------------

    private fun handleRequestFailure(message: String) {

        isCreatingRequest = false
        isCheckingStatus = false
        isResponding = false

        handler.removeCallbacks(countdownRunnable)
        handler.removeCallbacks(statusCheckRunnable)

        createButton.isEnabled = true
        createButton.text = "인증번호 생성하기"

        statusText.text =
            "QR 인증 정보 생성에 실패했습니다.\n$message"

        countdownText.text = ""
        codeText.text = "------"

        qrImage.setImageBitmap(null)
        qrImage.visibility = View.VISIBLE

        currentInviteId = null
        expiresAtMillis = 0L

        clearSavedQrInfo()

        preferences.edit()
            .putBoolean(completedKey(), false)
            .apply()

        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()
    }

    // ----------------------------------------------------
    // 화면 종료
    // ----------------------------------------------------

    override fun onDestroy() {

        handler.removeCallbacks(countdownRunnable)
        handler.removeCallbacks(statusCheckRunnable)

        super.onDestroy()
    }
}
