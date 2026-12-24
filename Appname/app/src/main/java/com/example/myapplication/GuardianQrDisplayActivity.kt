package com.example.myapplication

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import org.json.JSONObject

class GuardianQrDisplayActivity : AppCompatActivity() {

    private lateinit var btnScanGuardianQr: Button
    private lateinit var etGuardianQrCode: EditText
    private lateinit var btnSubmitGuardianCode: Button
    private lateinit var tvQrStatus: TextView

    private var isRequesting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guardian_qr_display)

        initializeViews()
        setClickListeners()
    }

    private fun initializeViews() {
        btnScanGuardianQr = findViewById(R.id.btnScanGuardianQr)
        etGuardianQrCode = findViewById(R.id.etGuardianQrCode)
        btnSubmitGuardianCode = findViewById(R.id.btnSubmitGuardianCode)
        tvQrStatus = findViewById(R.id.tvQrStatus)
    }

    private fun setClickListeners() {

        // 뒤로 가기
        findViewById<TextView?>(R.id.btnBack)?.setOnClickListener {
            finish()
        }

        // QR 코드 스캔
        btnScanGuardianQr.setOnClickListener {
            startQrScanner()
        }

        // 6자리 인증번호 입력
        btnSubmitGuardianCode.setOnClickListener {
            submitGuardianCode()
        }
    }

    /**
     * Google Code Scanner 실행
     */
    private fun startQrScanner() {

        if (isRequesting) return

        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()

        val scanner = GmsBarcodeScanning.getClient(this, options)

        tvQrStatus.text = "QR 코드를 스캔해 주세요."

        scanner.startScan()
            .addOnSuccessListener { barcode ->

                val qrValue = barcode.rawValue

                if (qrValue.isNullOrBlank()) {
                    showStatus("QR 코드 내용을 읽을 수 없습니다.")
                    return@addOnSuccessListener
                }

                processQrCode(qrValue)
            }
            .addOnCanceledListener {
                showStatus("QR 코드 스캔이 취소되었습니다.")
            }
            .addOnFailureListener { exception ->
                showStatus(
                    "QR 스캔에 실패했습니다.\n${exception.localizedMessage ?: ""}"
                )
            }
    }

    /**
     * QR payload 분석
     *
     * 사용자 휴대폰에서 생성한 QR 형식:
     * {
     *   "type": "caremate_qr_invite",
     *   "version": 2,
     *   "inviteId": "...",
     *   "qrToken": "..."
     * }
     */
    private fun processQrCode(qrValue: String) {

        try {
            val qrJson = JSONObject(qrValue)

            val type = qrJson.optString("type")
            val version = qrJson.optInt("version", -1)
            val inviteId = qrJson.optString("inviteId")
            val qrToken = qrJson.optString("qrToken")

            if (type != "caremate_qr_invite" ||
                version != 2 ||
                inviteId.isBlank() ||
                qrToken.isBlank()
            ) {
                showStatus("올바른 CareMate QR 코드가 아닙니다.")
                return
            }

            claimInvitationByQr(inviteId, qrToken)

        } catch (e: Exception) {
            showStatus("QR 코드 형식이 올바르지 않습니다.")
        }
    }

    /**
     * QR 코드 인증 요청
     */
    private fun claimInvitationByQr(
        inviteId: String,
        qrToken: String
    ) {

        setLoading(true)
        tvQrStatus.text = "QR 코드 인증을 확인하고 있습니다."

        CareMateWorkerApi.claimInvitationByQr(
            inviteId = inviteId,
            qrToken = qrToken,
            callback = object : CareMateWorkerApi.ApiCallback {

                override fun onSuccess(response: JSONObject) {
                    runOnUiThread {

                        setLoading(false)

                        showGuardianApprovalDialog(response)
                    }
                }

                override fun onError(message: String) {
                    runOnUiThread {

                        setLoading(false)

                        showStatus(message)
                    }
                }
            }
        )
    }

    /**
     * 6자리 인증번호 제출
     */
    private fun submitGuardianCode() {

        if (isRequesting) return

        val code = etGuardianQrCode.text.toString().trim()

        if (code.length != 6 || !code.all { it.isDigit() }) {
            etGuardianQrCode.error = "6자리 숫자를 입력해 주세요."
            return
        }

        setLoading(true)
        tvQrStatus.text = "인증번호를 확인하고 있습니다."

        CareMateWorkerApi.claimInvitation(
            code = code,
            callback = object : CareMateWorkerApi.ApiCallback {

                override fun onSuccess(response: JSONObject) {
                    runOnUiThread {

                        setLoading(false)

                        etGuardianQrCode.text.clear()

                        showGuardianApprovalDialog(response)
                    }
                }

                override fun onError(message: String) {
                    runOnUiThread {

                        setLoading(false)

                        showStatus(message)
                    }
                }
            }
        )
    }

    /**
     * 보호자에게 연결 요청을 보여주고 수락 또는 거절을 선택하게 함
     */

    private fun showGuardianApprovalDialog(response: JSONObject) {

        val inviteId = response.optString("inviteId")
            .ifBlank {
                response.optString("invitationId")
            }

        val userName = response.optString("userName")
            .ifBlank {
                "사용자"
            }

        if (inviteId.isBlank()) {
            showStatus("연결 요청 정보를 확인할 수 없습니다.")
            return
        }

        CareMateDialog.show(
            context = this,
            title = "계정 연결 요청",
            message = "${userName}님이 보호자 계정 연결을 요청했습니다.\n\n" +
                    "연결을 수락하시겠습니까?\n\n" +
                    "수락 후에도 사용자의 최종 승인이 필요합니다.",
            iconText = "🤝",
            positiveText = "수락",
            negativeText = "거절",
            cancelable = false,
            onPositive = {
                respondToInvitation(inviteId, "accept")
            },
            onNegative = {
                respondToInvitation(inviteId, "reject")
            }
        )
    }

    /**
     * 보호자의 연결 요청 응답
     */
    private fun respondToInvitation(
        inviteId: String,
        decision: String
    ) {

        setLoading(true)

        tvQrStatus.text = if (decision == "accept") {
            "연결 요청을 수락하고 있습니다."
        } else {
            "연결 요청을 거절하고 있습니다."
        }

        CareMateWorkerApi.respondInvitation(
            inviteId = inviteId,
            decision = decision,
            callback = object : CareMateWorkerApi.ApiCallback {

                override fun onSuccess(response: JSONObject) {
                    runOnUiThread {

                        setLoading(false)

                        val status = response.optString("status")

                        if (decision == "accept") {

                            if (status == "guardian_approved") {
                                showStatus(
                                    "보호자 승인이 완료되었습니다.\n" +
                                            "사용자의 최종 승인을 기다리고 있습니다."
                                )
                            } else {
                                showStatus(
                                    "승인 결과를 확인할 수 없습니다.\n" +
                                            "현재 상태: $status"
                                )
                            }

                        } else {

                            if (status == "rejected") {
                                showStatus(
                                    "연결 요청을 거절했습니다.\n" +
                                            "복약 정보에 접근할 수 없습니다."
                                )
                            } else {
                                showStatus(
                                    "거절 결과를 확인할 수 없습니다.\n" +
                                            "현재 상태: $status"
                                )
                            }
                        }
                    }
                }

                override fun onError(message: String) {
                    runOnUiThread {

                        setLoading(false)

                        showStatus(message)
                    }
                }
            }
        )
    }

    /**
     * 로딩 상태 관리
     */
    private fun setLoading(loading: Boolean) {

        isRequesting = loading

        btnScanGuardianQr.isEnabled = !loading
        btnSubmitGuardianCode.isEnabled = !loading
        etGuardianQrCode.isEnabled = !loading

        btnScanGuardianQr.alpha = if (loading) 0.5f else 1f
        btnSubmitGuardianCode.alpha = if (loading) 0.5f else 1f
    }

    /**
     * 상태 메시지 표시
     */
    private fun showStatus(message: String) {

        tvQrStatus.text = message

        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()
    }
}
