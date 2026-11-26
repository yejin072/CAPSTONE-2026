package com.example.myapplication

import android.content.Context
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import android.widget.ImageView

class GuardianSearchActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore

    private lateinit var etGuardianSearchId: EditText
    private lateinit var btnGuardianSearch: ImageButton
    private lateinit var layoutGuardianResult: LinearLayout
    private lateinit var tvGuardianName: TextView
    private lateinit var tvGuardianId: TextView
    private lateinit var btnSendInvite: Button
    private lateinit var tvGuardianSearchMessage: TextView

    private var selectedGuardianUid: String? = null
    private var selectedGuardianId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guardian_search)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()

        initViews()
        setListeners()
    }

    private fun initViews() {
        etGuardianSearchId = findViewById(R.id.etGuardianSearchId)
        btnGuardianSearch = findViewById(R.id.btnGuardianSearch)

        layoutGuardianResult = findViewById(R.id.layoutGuardianResult)
        tvGuardianName = findViewById(R.id.tvGuardianName)
        tvGuardianId = findViewById(R.id.tvGuardianId)

        btnSendInvite = findViewById(R.id.btnSendInvite)
        tvGuardianSearchMessage =
            findViewById(R.id.tvGuardianSearchMessage)
    }

    private fun setListeners() {

        findViewById<TextView>(R.id.tvBack).setOnClickListener {
            finish()
        }

        // 돋보기 버튼 검색
        btnGuardianSearch.setOnClickListener {
            searchGuardian()
        }

        // 키보드 검색 버튼 검색
        etGuardianSearchId.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchGuardian()
                true
            } else {
                false
            }
        }

        // 초대 버튼: 동의 팝업 먼저 표시
        btnSendInvite.setOnClickListener {
            showSharingConsentDialog()
        }
    }


    // 정보 공유 동의 팝업
    private fun showSharingConsentDialog() {

        val contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL

            val padding = dpToPx(20)
            setPadding(padding, dpToPx(12), padding, dpToPx(8))
        }


        // 상단 아이콘
        val iconView = ImageView(this).apply {
            setImageResource(R.drawable.ic_shield_consent)

            scaleType = ImageView.ScaleType.FIT_CENTER

            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(android.graphics.Color.rgb(225, 239, 255))
            }

            setPadding(
                dpToPx(12),
                dpToPx(12),
                dpToPx(12),
                dpToPx(12)
            )

            layoutParams = LinearLayout.LayoutParams(
                dpToPx(72),
                dpToPx(72)
            ).apply {
                gravity = android.view.Gravity.CENTER
                bottomMargin = dpToPx(8)
            }
        }


        // 안내 문구
        val description = TextView(this).apply {
            text = "보호자와 계정을 연결하면\n다음 정보를 확인할 수 있습니다."
            textSize = 17f
            setTextColor(android.graphics.Color.BLACK)
            gravity = android.view.Gravity.CENTER
            setPadding(0, dpToPx(16), 0, dpToPx(20))
            setLineSpacing(dpToPx(5).toFloat(), 1f)
        }

        // 공유 정보 영역
        val sharingInfo = TextView(this).apply {
            text = """
        💊  복약 일정 및 복약 현황

        📊  복약 이행률 및 통계

        🏥  병원 내원 일정
       """.trimIndent()

            textSize = 15f
            setTextColor(android.graphics.Color.rgb(52, 82, 181))
            setPadding(
                dpToPx(16),
                dpToPx(18),
                dpToPx(16),
                dpToPx(18)
            )
            setLineSpacing(dpToPx(8).toFloat(), 1f)

            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.rgb(242, 244, 250))
                cornerRadius = dpToPx(14).toFloat()
            }
        }

        // 연결 수락 이후 공유 안내
        val notice = TextView(this).apply {
            text = "보호자가 연결 요청을 수락한 이후부터 복약 정보와 병원 내원 일정을 확인할 수 있습니다.\n\n진료 녹음 파일 및 상담 기록은 공유되지 않습니다."
            textSize = 13f
            setTextColor(android.graphics.Color.DKGRAY)
            gravity = android.view.Gravity.CENTER
            setPadding(0, dpToPx(16), 0, dpToPx(16))
            setLineSpacing(dpToPx(4).toFloat(), 1f)
        }

        // 동의 체크박스
        val consentCheckBox = CheckBox(this).apply {
            text = "정보 공유 범위를 확인했으며, 연결 요청에 동의합니다."
            textSize = 13f
            setTextColor(android.graphics.Color.BLACK)

            buttonTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(52, 82, 181)
            )

            setPadding(0, dpToPx(8), 0, dpToPx(8))
        }

        contentLayout.addView(iconView)
        contentLayout.addView(description)
        contentLayout.addView(sharingInfo)
        contentLayout.addView(notice)
        contentLayout.addView(consentCheckBox)

        val dialog = AlertDialog.Builder(
            this,
            androidx.appcompat.R.style.Theme_AppCompat_Light_Dialog_Alert
        )
            .setTitle("보호자 연결 안내")
            .setView(contentLayout)
            .setNegativeButton("취소", null)
            .setPositiveButton("동의하고 요청 보내기", null)
            .create()

        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(
                android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.WHITE)
                    cornerRadius = dpToPx(22).toFloat()
                }
            )

            // 제목 글씨 검정색
            dialog.findViewById<TextView>(
                androidx.appcompat.R.id.alertTitle
            )?.setTextColor(android.graphics.Color.BLACK)

            val positiveButton =
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)

            val negativeButton =
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)

            positiveButton.setTextColor(
                android.graphics.Color.rgb(52, 82, 181)
            )

            negativeButton.setTextColor(
                android.graphics.Color.DKGRAY
            )

            positiveButton.isEnabled = false

            consentCheckBox.setOnCheckedChangeListener { _, isChecked ->
                positiveButton.isEnabled = isChecked
            }

            positiveButton.setOnClickListener {
                if (!consentCheckBox.isChecked) return@setOnClickListener

                dialog.dismiss()
                sendConnectionRequest()
            }
        }

        dialog.show()
    }

    // dp를 px로 변환
    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    // 키보드 숨기기
    private fun hideKeyboard() {
        val inputMethodManager =
            getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

        inputMethodManager.hideSoftInputFromWindow(
            etGuardianSearchId.windowToken,
            0
        )

        etGuardianSearchId.clearFocus()
    }

    // 보호자 아이디 검색
    private fun searchGuardian() {

        val currentUid = auth.currentUser?.uid

        if (currentUid == null) {
            showToast("로그인이 필요합니다.")
            finish()
            return
        }

        val guardianId = etGuardianSearchId.text
            .toString()
            .trim()
            .lowercase()

        hideKeyboard()
        hideResult()

        if (guardianId.isEmpty()) {
            showMessage("보호자 아이디를 입력해 주세요.")
            return
        }

        if (!guardianId.matches(Regex("^[a-z0-9_]{4,16}$"))) {
            showMessage(
                "아이디는 영문 소문자, 숫자, 밑줄을 사용해 4~16자로 입력해 주세요."
            )
            return
        }

        btnGuardianSearch.isEnabled = false
        showMessage("보호자를 검색하고 있습니다.")

        Log.d("GuardianSearch", "1단계: guardianIds 조회 시작")

        db.collection("guardianIds")
            .document(guardianId)
            .get()
            .addOnSuccessListener { idDocument ->

                btnGuardianSearch.isEnabled = true

                Log.d(
                    "GuardianSearch",
                    "guardianIds 조회 성공: exists=${idDocument.exists()}"
                )

                if (auth.currentUser?.uid != currentUid) {
                    showMessage("계정이 변경되었습니다. 다시 로그인해 주세요.")
                    return@addOnSuccessListener
                }

                if (!idDocument.exists()) {
                    showMessage("검색 결과가 없습니다.")
                    return@addOnSuccessListener
                }

                val guardianUid = idDocument.getString("uid")
                val savedId = idDocument.getString("guardianId")
                    ?.trim()
                    ?.lowercase()

                Log.d(
                    "GuardianSearch",
                    "guardianIds 데이터: uid=$guardianUid, guardianId=$savedId"
                )

                if (guardianUid.isNullOrBlank()) {
                    showMessage("보호자 UID를 확인할 수 없습니다.")
                    return@addOnSuccessListener
                }

                if (savedId != guardianId) {
                    showMessage("보호자 아이디 정보가 일치하지 않습니다.")
                    return@addOnSuccessListener
                }

                if (guardianUid == currentUid) {
                    showMessage("본인 계정은 보호자로 추가할 수 없습니다.")
                    return@addOnSuccessListener
                }

                showMessage("보호자 계정 정보를 확인하고 있습니다.")

                Log.d("GuardianSearch", "2단계: guardianProfiles 조회 시작")

                loadGuardianProfile(
                    guardianUid,
                    guardianId,
                    currentUid
                )
            }
            .addOnFailureListener { exception ->

                btnGuardianSearch.isEnabled = true

                Log.e(
                    "GuardianSearch",
                    "guardianIds 조회 실패",
                    exception
                )

                showMessage(
                    "보호자 검색 중 오류가 발생했습니다: " +
                            (exception.localizedMessage ?: "알 수 없는 오류")
                )
            }
    }

    // 보호자 정보 조회
    private fun loadGuardianProfile(
        guardianUid: String,
        guardianId: String,
        patientUid: String
    ) {

        Log.d(
            "GuardianSearch",
            "loadGuardianProfile 실행: guardianUid=$guardianUid"
        )

        showMessage("보호자 프로필을 불러오고 있습니다.")

        db.collection("guardianProfiles")
            .document(guardianUid)
            .get()
            .addOnSuccessListener { guardianDocument ->

                Log.d(
                    "GuardianSearch",
                    "guardianProfiles 조회 성공: exists=${guardianDocument.exists()}"
                )

                if (auth.currentUser?.uid != patientUid) {
                    showMessage("계정이 변경되었습니다. 다시 로그인해 주세요.")
                    return@addOnSuccessListener
                }

                if (!guardianDocument.exists()) {
                    showMessage(
                        "보호자 프로필이 아직 등록되지 않았습니다. \n 보호자 계정 정보를 확인해 주세요."
                    )
                    return@addOnSuccessListener
                }

                val savedGuardianId = guardianDocument
                    .getString("guardianId")
                    ?.trim()
                    ?.lowercase()

                val savedUid = guardianDocument.getString("uid")

                Log.d(
                    "GuardianSearch",
                    "프로필 확인: " +
                            "savedGuardianId=$savedGuardianId, " +
                            "searchGuardianId=$guardianId, " +
                            "savedUid=$savedUid, " +
                            "documentUid=$guardianUid"
                )

                if (savedGuardianId != guardianId) {
                    showMessage(
                        "보호자 아이디가 일치하지 않습니다."
                    )
                    return@addOnSuccessListener
                }

                if (savedUid != guardianUid) {
                    showMessage(
                        "보호자 UID가 일치하지 않습니다."
                    )
                    return@addOnSuccessListener
                }

                val name = guardianDocument.getString("name")
                    ?: "이름 정보 없음"

                selectedGuardianUid = guardianUid
                selectedGuardianId = guardianId

                tvGuardianName.text = name
                tvGuardianId.text = "@$guardianId"

                layoutGuardianResult.visibility = View.VISIBLE
                tvGuardianSearchMessage.visibility = View.GONE

                btnSendInvite.isEnabled = true
                btnSendInvite.text = "초대"

                Log.d(
                    "GuardianSearch",
                    "3단계: 보호자 검색 결과 표시 완료"
                )

                showToast("보호자를 찾았습니다.")
            }
            .addOnFailureListener { exception ->

                Log.e(
                    "GuardianSearch",
                    "guardianProfiles 조회 실패",
                    exception
                )

                showMessage(
                    "보호자 정보를 불러오지 못했습니다: " +
                            (exception.localizedMessage ?: "알 수 없는 오류")
                )
            }
    }

    // 연결 요청 전송
    private fun sendConnectionRequest() {

        val patientUid = auth.currentUser?.uid

        if (patientUid == null) {
            showToast("로그인이 필요합니다.")
            finish()
            return
        }

        val guardianUid = selectedGuardianUid
        val guardianId = selectedGuardianId

        if (guardianUid.isNullOrBlank() || guardianId.isNullOrBlank()) {
            showToast("먼저 보호자를 검색해 주세요.")
            return
        }

        if (patientUid == guardianUid) {
            showToast("본인에게 요청할 수 없습니다.")
            return
        }

        btnSendInvite.isEnabled = false
        btnSendInvite.text = "처리 중"

        db.collection("users")
            .document(patientUid)
            .get()
            .addOnSuccessListener { userDocument ->

                if (auth.currentUser?.uid != patientUid) {
                    btnSendInvite.isEnabled = true
                    btnSendInvite.text = "초대"

                    showToast("계정이 변경되었습니다. 다시 로그인해 주세요.")
                    return@addOnSuccessListener
                }

                val patientName = userDocument.getString("name")
                    ?: auth.currentUser?.displayName
                    ?: "사용자"

                createOrUpdateRequest(
                    patientUid = patientUid,
                    patientName = patientName,
                    guardianUid = guardianUid,
                    guardianId = guardianId
                )
            }
            .addOnFailureListener { exception ->

                btnSendInvite.isEnabled = true
                btnSendInvite.text = "초대"

                showToast("사용자 정보를 불러오지 못했습니다.")

                Log.e(
                    "GuardianSearch",
                    "사용자 정보 조회 실패",
                    exception
                )
            }
    }

    // 연결 요청 생성 또는 재요청
    private fun createOrUpdateRequest(
        patientUid: String,
        patientName: String,
        guardianUid: String,
        guardianId: String
    ) {

        val requestId = "${patientUid}_${guardianUid}"

        val requestRef = db.collection("connectionRequests")
            .document(requestId)

        requestRef.get()
            .addOnSuccessListener { requestDocument ->

                if (auth.currentUser?.uid != patientUid) {
                    btnSendInvite.isEnabled = true
                    btnSendInvite.text = "초대"

                    showToast("계정이 변경되었습니다. 다시 로그인해 주세요.")
                    return@addOnSuccessListener
                }

                if (requestDocument.exists()) {

                    when (requestDocument.getString("status")) {

                        "pending" -> {
                            showRequestComplete("요청 대기 중")
                            return@addOnSuccessListener
                        }

                        "accepted" -> {
                            showRequestComplete("이미 연결됨")
                            return@addOnSuccessListener
                        }

                        "rejected" -> {
                            updateRejectedRequest(
                                requestRef,
                                patientUid,
                                patientName,
                                guardianUid,
                                guardianId
                            )
                            return@addOnSuccessListener
                        }

                        else -> {
                            btnSendInvite.isEnabled = true
                            btnSendInvite.text = "초대"

                            showToast("연결 상태를 확인할 수 없습니다.")
                            return@addOnSuccessListener
                        }
                    }
                }

                val requestData = hashMapOf(
                    "userId" to patientUid,
                    "userName" to patientName,
                    "guardianUid" to guardianUid,
                    "guardianId" to guardianId,
                    "status" to "pending",
                    "createdAt" to FieldValue.serverTimestamp()
                )

                requestRef.set(requestData)
                    .addOnSuccessListener {
                        showRequestComplete("요청 완료")
                    }
                    .addOnFailureListener { exception ->

                        btnSendInvite.isEnabled = true
                        btnSendInvite.text = "초대"

                        showToast("연결 요청 전송에 실패했습니다.")

                        Log.e(
                            "GuardianSearch",
                            "연결 요청 저장 실패",
                            exception
                        )
                    }
            }
            .addOnFailureListener { exception ->

                btnSendInvite.isEnabled = true
                btnSendInvite.text = "초대"

                showToast("연결 상태를 확인하지 못했습니다.")

                Log.e(
                    "GuardianSearch",
                    "기존 요청 확인 실패",
                    exception
                )
            }
    }

    // 거절된 요청 다시 보내기
    private fun updateRejectedRequest(
        requestRef: DocumentReference,
        patientUid: String,
        patientName: String,
        guardianUid: String,
        guardianId: String
    ) {

        val updateData = hashMapOf<String, Any>(
            "userId" to patientUid,
            "userName" to patientName,
            "guardianUid" to guardianUid,
            "guardianId" to guardianId,
            "status" to "pending",
            "createdAt" to FieldValue.serverTimestamp()
        )

        requestRef.update(updateData)
            .addOnSuccessListener {
                showRequestComplete("다시 요청 완료")
            }
            .addOnFailureListener { exception ->

                btnSendInvite.isEnabled = true
                btnSendInvite.text = "초대"

                showToast("연결 요청 전송에 실패했습니다.")

                Log.e(
                    "GuardianSearch",
                    "연결 재요청 실패",
                    exception
                )
            }
    }

    // 요청 완료 처리
    private fun showRequestComplete(message: String) {

        btnSendInvite.isEnabled = false
        btnSendInvite.text = message

        // 메시지 길이에 맞게 버튼 너비 조정
        btnSendInvite.minWidth = dpToPx(76)

        btnSendInvite.layoutParams =
            btnSendInvite.layoutParams.apply {
                width = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            }

        btnSendInvite.isSingleLine = true
        btnSendInvite.textSize = 12f

        val statusMessage = when (message) {
            "요청 대기 중" -> "이미 연결 요청을 보낸 상태입니다."
            "이미 연결됨" -> "이미 연결된 보호자입니다."
            "다시 요청 완료" -> "보호자에게 다시 연결 요청을 보냈습니다."
            else -> "보호자에게 연결 요청을 보냈습니다."
        }

        showMessage(statusMessage)
    }

    // 검색 결과 초기화
    private fun hideResult() {

        selectedGuardianUid = null
        selectedGuardianId = null

        layoutGuardianResult.visibility = View.GONE
        btnSendInvite.isEnabled = true
        btnSendInvite.text = "초대"
    }

    // 안내 메시지
    private fun showMessage(message: String) {
        tvGuardianSearchMessage.text = message
        tvGuardianSearchMessage.visibility = View.VISIBLE
    }

    // 토스트 메시지
    private fun showToast(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()
    }
}
