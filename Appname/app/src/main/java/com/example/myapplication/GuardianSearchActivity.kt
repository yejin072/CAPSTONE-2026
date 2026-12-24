package com.example.myapplication

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import android.graphics.drawable.ColorDrawable
import com.google.firebase.firestore.SetOptions
class GuardianSearchActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "GuardianSearch"
    }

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
    private var selectedGuardianName: String? = null

    private var searchInProgress = false
    private var requestInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guardian_search)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()

        bindViews()
        setupListeners()
        hideResult()
    }

    // =====================================================
    // 화면 연결
    // =====================================================

    private fun bindViews() {
        etGuardianSearchId = findViewById(R.id.etGuardianSearchId)
        btnGuardianSearch = findViewById(R.id.btnGuardianSearch)

        layoutGuardianResult = findViewById(R.id.layoutGuardianResult)
        tvGuardianName = findViewById(R.id.tvGuardianName)
        tvGuardianId = findViewById(R.id.tvGuardianId)

        btnSendInvite = findViewById(R.id.btnSendInvite)
        tvGuardianSearchMessage = findViewById(R.id.tvGuardianSearchMessage)
    }

    // =====================================================
    // 클릭 이벤트
    // =====================================================

    private fun setupListeners() {

        val tvBack = findViewById<TextView>(R.id.tvBack)

        tvBack.setOnClickListener {
            finish()
        }

        btnGuardianSearch.setOnClickListener {
            searchGuardian()
        }

        etGuardianSearchId.setOnEditorActionListener { _, actionId, _ ->

            if (
                actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE
            ) {
                searchGuardian()
                true
            } else {
                false
            }
        }

        btnSendInvite.setOnClickListener {
            showSharingConsentDialog()
        }
    }

    // =====================================================
    // 보호자 아이디 검색
    // =====================================================

    private fun searchGuardian() {

        if (searchInProgress || requestInProgress) return

        val currentUid = auth.currentUser?.uid

        if (currentUid.isNullOrBlank()) {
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

        if (guardianId.isBlank()) {
            showMessage("보호자 아이디를 입력해 주세요.")
            return
        }

        if (!guardianId.matches(Regex("^[a-z0-9_]{4,16}$"))) {
            showMessage(
                "아이디는 영문 소문자, 숫자, 밑줄을 사용해 4~16자로 입력해 주세요."
            )
            return
        }

        searchInProgress = true

        setSearchEnabled(false)
        showMessage("보호자 정보를 검색하고 있습니다.")

        Log.d(TAG, "보호자 아이디 검색 시작: $guardianId")

        // 1단계: guardianIds에서 UID 조회
        db.collection("guardianIds")
            .document(guardianId)
            .get()
            .addOnSuccessListener { idSnapshot ->

                if (!isActivityAvailable()) return@addOnSuccessListener

                if (!isSameAccount(currentUid)) {
                    finishGuardianSearch(
                        "계정이 변경되었습니다. 다시 로그인해 주세요."
                    )
                    return@addOnSuccessListener
                }

                if (!idSnapshot.exists()) {
                    finishGuardianSearch("검색 결과가 없습니다.")
                    return@addOnSuccessListener
                }

                // guardianIds 문서 구조:
                // uid, guardianId
                val guardianUid = idSnapshot.getString("uid")
                    ?.trim()

                val savedGuardianId = idSnapshot.getString("guardianId")
                    ?.trim()
                    ?.lowercase()

                if (guardianUid.isNullOrBlank()) {
                    Log.e(TAG, "guardianIds 문서에 uid가 없습니다.")

                    finishGuardianSearch(
                        "보호자 계정 정보를 확인할 수 없습니다."
                    )
                    return@addOnSuccessListener
                }

                if (savedGuardianId != guardianId) {
                    Log.e(TAG, "guardianIds의 아이디가 일치하지 않습니다.")

                    finishGuardianSearch(
                        "보호자 아이디 정보가 일치하지 않습니다."
                    )
                    return@addOnSuccessListener
                }

                if (guardianUid == currentUid) {
                    finishGuardianSearch(
                        "본인 계정은 보호자로 추가할 수 없습니다."
                    )
                    return@addOnSuccessListener
                }

                Log.d(TAG, "guardianIds 확인 완료: uid=$guardianUid")

                // 2단계: 공개 프로필에서 보호자 정보 확인
                loadGuardianProfile(
                    guardianUid = guardianUid,
                    guardianId = guardianId,
                    patientUid = currentUid
                )
            }
            .addOnFailureListener { error ->

                if (!isActivityAvailable()) return@addOnFailureListener

                if (!isSameAccount(currentUid)) {
                    finishGuardianSearch(
                        "계정이 변경되었습니다. 다시 로그인해 주세요."
                    )
                    return@addOnFailureListener
                }

                Log.e(TAG, "guardianIds 조회 실패", error)

                finishGuardianSearch(
                    getFirestoreErrorMessage(
                        error,
                        "보호자 아이디를 조회하지 못했습니다."
                    )
                )
            }
    }

    // =====================================================
    // 보호자 프로필 조회
    //
    // guardians 컬렉션은 조회하지 않음.
    // guardianProfiles의 uid, guardianId, name으로 확인.
    // =====================================================

    private fun loadGuardianProfile(
        guardianUid: String,
        guardianId: String,
        patientUid: String
    ) {

        if (!isSameAccount(patientUid)) {
            finishGuardianSearch(
                "계정이 변경되었습니다. 다시 로그인해 주세요."
            )
            return
        }

        showMessage("보호자 프로필을 확인하고 있습니다.")

        Log.d(
            TAG,
            "guardianProfiles 조회 시작: uid=$guardianUid"
        )

        db.collection("guardianProfiles")
            .document(guardianUid)
            .get()
            .addOnSuccessListener { profileSnapshot ->

                if (!isActivityAvailable()) return@addOnSuccessListener

                if (!isSameAccount(patientUid)) {
                    finishGuardianSearch(
                        "계정이 변경되었습니다. 다시 로그인해 주세요."
                    )
                    return@addOnSuccessListener
                }

                if (!profileSnapshot.exists()) {
                    Log.e(TAG, "guardianProfiles 문서가 존재하지 않습니다.")

                    finishGuardianSearch(
                        "보호자 프로필을 찾을 수 없습니다."
                    )
                    return@addOnSuccessListener
                }

                // guardianProfiles 문서 구조:
                // guardianId, name, uid
                val savedUid = profileSnapshot.getString("uid")
                    ?.trim()

                val savedGuardianId = profileSnapshot.getString("guardianId")
                    ?.trim()
                    ?.lowercase()

                val guardianName = profileSnapshot.getString("name")
                    ?.trim()
                    .orEmpty()

                Log.d(
                    TAG,
                    """
                    보호자 프로필 조회 결과
                    documentId=${profileSnapshot.id}
                    uidMatches=${savedUid == guardianUid}
                    guardianIdMatches=${savedGuardianId == guardianId}
                    nameExists=${guardianName.isNotBlank()}
                    """.trimIndent()
                )

                if (savedUid != guardianUid) {
                    finishGuardianSearch(
                        "보호자 UID 정보가 일치하지 않습니다."
                    )
                    return@addOnSuccessListener
                }

                if (savedGuardianId != guardianId) {
                    finishGuardianSearch(
                        "보호자 아이디 정보가 일치하지 않습니다."
                    )
                    return@addOnSuccessListener
                }

                if (guardianName.isBlank()) {
                    finishGuardianSearch(
                        "보호자 이름 정보가 없습니다."
                    )
                    return@addOnSuccessListener
                }

                finishGuardianSearchSuccess(
                    guardianUid = guardianUid,
                    guardianId = guardianId,
                    guardianName = guardianName
                )
            }
            .addOnFailureListener { error ->

                if (!isActivityAvailable()) return@addOnFailureListener

                if (!isSameAccount(patientUid)) {
                    finishGuardianSearch(
                        "계정이 변경되었습니다. 다시 로그인해 주세요."
                    )
                    return@addOnFailureListener
                }

                Log.e(TAG, "guardianProfiles 조회 실패", error)

                finishGuardianSearch(
                    getFirestoreErrorMessage(
                        error,
                        "보호자 프로필을 불러오지 못했습니다."
                    )
                )
            }
    }

    // =====================================================
    // 검색 성공
    // =====================================================

    private fun finishGuardianSearchSuccess(
        guardianUid: String,
        guardianId: String,
        guardianName: String
    ) {

        searchInProgress = false

        if (!isActivityAvailable()) return

        setSearchEnabled(true)

        selectedGuardianUid = guardianUid
        selectedGuardianId = guardianId
        selectedGuardianName = guardianName

        tvGuardianName.text = guardianName
        tvGuardianId.text = "아이디: $guardianId"

        layoutGuardianResult.visibility = View.VISIBLE

        btnSendInvite.isEnabled = true
        btnSendInvite.text = "초대하기"

        showMessage(
            "보호자를 찾았습니다. 연결 요청을 보낼 수 있습니다."
        )

        Log.d(
            TAG,
            "보호자 검색 성공: $guardianName / $guardianId"
        )
    }

    // =====================================================
    // 검색 실패 및 상태 초기화
    // =====================================================

    private fun finishGuardianSearch(message: String) {

        searchInProgress = false

        if (!isActivityAvailable()) return

        setSearchEnabled(true)
        hideResult()
        showMessage(message)

        Log.d(TAG, "검색 종료: $message")
    }

    private fun setSearchEnabled(enabled: Boolean) {
        btnGuardianSearch.isEnabled = enabled
        etGuardianSearchId.isEnabled = enabled
    }

    // =====================================================
    // 정보 공유 동의 팝업
    // =====================================================

    private fun showSharingConsentDialog() {

        if (requestInProgress) return

        if (selectedGuardianUid.isNullOrBlank()) {
            showToast("먼저 보호자 아이디를 검색해 주세요.")
            return
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL

            setPadding(
                dpToPx(22),
                dpToPx(12),
                dpToPx(22),
                dpToPx(8)
            )
        }

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_shield_consent)
            scaleType = ImageView.ScaleType.FIT_CENTER

            layoutParams = LinearLayout.LayoutParams(
                dpToPx(54),
                dpToPx(54)
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dpToPx(12)
            }
        }

        val title = TextView(this).apply {
            text = "건강 정보 공유 안내"
            textSize = 18f
            setTextColor(Color.rgb(38, 52, 94))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        val description = TextView(this).apply {
            text = """
                보호자 연결이 완료되면 다음 정보를 공유합니다.

                • 복약 일정 및 복용 상태
                • 복약 이행률 및 통계
                • 병원 내원 일정

                상담 녹음 파일과 상담 기록은 공유되지 않습니다.

                연결은 상대방이 요청을 승인한 후에 완료됩니다.
            """.trimIndent()

            textSize = 14f
            setTextColor(Color.rgb(55, 65, 81))

            setLineSpacing(
                dpToPx(5).toFloat(),
                1f
            )

            setPadding(
                0,
                dpToPx(14),
                0,
                dpToPx(14)
            )
        }

        val checkBox = CheckBox(this).apply {
            text = "위 정보 공유 내용에 동의합니다."
            textSize = 14f
            setTextColor(Color.rgb(38, 52, 94))
            isChecked = false

            buttonTintList = ColorStateList.valueOf(
                Color.rgb(52, 82, 181)
            )
        }

        content.addView(icon)
        content.addView(title)
        content.addView(description)
        content.addView(checkBox)

        val dialog = AlertDialog.Builder(this)
            .setView(content)
            .setNegativeButton("취소", null)
            .setPositiveButton("동의하고 요청하기", null)
            .create()

        dialog.setOnShowListener {

            // 다크 모드에서도 팝업 배경은 항상 흰색
            dialog.window?.setBackgroundDrawable(
                ColorDrawable(Color.WHITE)
            )

            dialog.window?.decorView?.setBackgroundColor(
                Color.WHITE
            )

            val positiveButton =
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)

            positiveButton.isEnabled = false
            positiveButton.setTextColor(Color.rgb(52, 82, 181))

            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                .setTextColor(Color.DKGRAY)

            checkBox.setOnCheckedChangeListener { _, checked ->
                positiveButton.isEnabled = checked
            }

            positiveButton.setOnClickListener {

                if (!checkBox.isChecked) return@setOnClickListener

                dialog.dismiss()
                sendConnectionRequest()
            }
        }

        dialog.show()
    }

    // =====================================================
    // 연결 요청 전송
    // =====================================================

    private fun sendConnectionRequest() {

        if (requestInProgress) return

        val currentUid = auth.currentUser?.uid

        if (currentUid.isNullOrBlank()) {
            showToast("로그인 정보를 확인할 수 없습니다.")
            finish()
            return
        }

        val guardianUid = selectedGuardianUid
        val guardianId = selectedGuardianId
        val guardianName = selectedGuardianName

        if (
            guardianUid.isNullOrBlank() ||
            guardianId.isNullOrBlank() ||
            guardianName.isNullOrBlank()
        ) {
            showToast("보호자 정보를 다시 검색해 주세요.")
            return
        }

        if (currentUid == guardianUid) {
            showToast("본인 계정에는 연결 요청을 보낼 수 없습니다.")
            return
        }

        requestInProgress = true

        btnSendInvite.isEnabled = false
        btnSendInvite.text = "요청 전송 중..."

        showMessage("보호자에게 연결 요청을 보내고 있습니다.")

        val requestId = "${currentUid}_${guardianUid}"

        val requestRef = db.collection("connectionRequests")
            .document(requestId)

        val connectionRef = db.collection("idconnections")
            .document(requestId)

        val userRef = db.collection("users")
            .document(currentUid)

        // 사용자 본인의 기존 연결 여부만 확인
        val userLockRef = db.collection("qrActiveLinks")
            .document(currentUid)


        db.runTransaction { transaction ->

            // 트랜잭션에서 먼저 필요한 문서를 모두 읽음
            val userSnapshot = transaction.get(userRef)
            val requestSnapshot = transaction.get(requestRef)
            val connectionSnapshot = transaction.get(connectionRef)
            val userLockSnapshot = transaction.get(userLockRef)

            val userName = userSnapshot.getString("name")
                ?.trim()
                .orEmpty()

            if (!userSnapshot.exists() || userName.isBlank()) {
                throw FirebaseFirestoreException(
                    "사용자 정보를 확인할 수 없습니다.",
                    FirebaseFirestoreException.Code.FAILED_PRECONDITION
                )
            }

            // 다른 보호자와 실제 연결 중인지 확인
            if (userLockSnapshot.exists()) {
                throw FirebaseFirestoreException(
                    "이미 다른 보호자와 연결되어 있습니다. 기존 연결을 해제한 후 다시 시도해 주세요.",
                    FirebaseFirestoreException.Code.FAILED_PRECONDITION
                )
            }

            val existingStatus = requestSnapshot.getString("status")
            val connectionStatus = connectionSnapshot.getString("status")

            val connectionSource = connectionSnapshot.getString("source")
            val connectionUserUid = connectionSnapshot.getString("userUid")
            val connectionGuardianUid = connectionSnapshot.getString("guardianUid")

            // 실제 연결 문서가 아직 연결 상태라면 재요청 차단
            when (connectionStatus) {
                "accepted" -> {
                    throw FirebaseFirestoreException(
                        "이미 연결된 보호자입니다.",
                        FirebaseFirestoreException.Code.ALREADY_EXISTS
                    )
                }

                "disconnect_pending" -> {
                    throw FirebaseFirestoreException(
                        "현재 연결 해제 처리가 진행 중입니다.",
                        FirebaseFirestoreException.Code.ALREADY_EXISTS
                    )
                }

                "disconnected", null -> {
                    // 연결 해제 상태 또는 기존 연결 문서가 없는 경우
                }

                else -> {
                    throw FirebaseFirestoreException(
                        "기존 연결 상태를 확인할 수 없습니다.",
                        FirebaseFirestoreException.Code.FAILED_PRECONDITION
                    )
                }
            }

            // 연결 요청 문서 상태 확인
            when (existingStatus) {

                "pending" -> {
                    throw FirebaseFirestoreException(
                        "이미 보호자에게 연결 요청을 보냈습니다.",
                        FirebaseFirestoreException.Code.ALREADY_EXISTS
                    )
                }

                "accepted" -> {
                    // 요청은 accepted로 남아 있지만
                    // 실제 연결 문서는 disconnected인 경우에만 재요청 허용
                    if (
                        connectionStatus != "disconnected" ||
                        connectionSource != "id" ||
                        connectionUserUid != currentUid ||
                        connectionGuardianUid != guardianUid
                    ) {
                        throw FirebaseFirestoreException(
                            "기존 연결 정보가 일치하지 않습니다. 연결 상태를 확인해 주세요.",
                            FirebaseFirestoreException.Code.FAILED_PRECONDITION
                        )
                    }
                }

                "disconnect_pending" -> {
                    throw FirebaseFirestoreException(
                        "현재 연결 해제 처리가 진행 중입니다.",
                        FirebaseFirestoreException.Code.ALREADY_EXISTS
                    )
                }

                null, "rejected", "disconnected", "cancelled", "expired" -> {
                    // 새 요청 또는 재요청 허용
                }

                else -> {
                    throw FirebaseFirestoreException(
                        "기존 연결 요청의 상태를 확인할 수 없습니다.",
                        FirebaseFirestoreException.Code.FAILED_PRECONDITION
                    )
                }
            }

            val requestData = hashMapOf<String, Any>(
                "userId" to currentUid,
                "userName" to userName,
                "guardianUid" to guardianUid,
                "guardianId" to guardianId,
                "guardianName" to guardianName,
                "status" to "pending",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            transaction.set(
                requestRef,
                requestData,
                SetOptions.merge()
            )

            "pending"

        }.addOnSuccessListener { status ->

            requestInProgress = false

            if (!isActivityAvailable()) return@addOnSuccessListener

            if (!isSameAccount(currentUid)) {
                showToast("계정이 변경되었습니다. 다시 로그인해 주세요.")
                return@addOnSuccessListener
            }

            if (status == "pending") {
                showRequestComplete()
            } else {
                btnSendInvite.isEnabled = true
                btnSendInvite.text = "초대하기"
                showMessage("요청 결과를 확인해 주세요.")
            }

        }.addOnFailureListener { error ->

            requestInProgress = false

            if (!isActivityAvailable()) return@addOnFailureListener

            if (!isSameAccount(currentUid)) {
                showToast("계정이 변경되었습니다. 다시 로그인해 주세요.")
                return@addOnFailureListener
            }

            btnSendInvite.isEnabled = true
            btnSendInvite.text = "초대하기"

            Log.e(TAG, "아이디 연결 요청 실패", error)

            showMessage(
                getFirestoreErrorMessage(
                    error,
                    "연결 요청에 실패했습니다."
                )
            )
        }
    }

    // =====================================================
    // 요청 완료 표시
    // =====================================================

    private fun showRequestComplete() {

        btnSendInvite.isEnabled = false
        btnSendInvite.text = "요청 완료"

        showMessage(
            "연결 요청을 보냈습니다. 보호자가 승인하면 연결이 완료됩니다."
        )

        showToast("보호자에게 연결 요청을 보냈습니다.")
    }

    // =====================================================
    // Firestore 오류 메시지
    // =====================================================

    private fun getFirestoreErrorMessage(
        error: Exception,
        defaultMessage: String
    ): String {

        if (error !is FirebaseFirestoreException) {
            return defaultMessage
        }

        Log.e(TAG, "Firestore 오류 코드: ${error.code}")

        return when (error.code) {

            FirebaseFirestoreException.Code.PERMISSION_DENIED -> {
                "Firestore 접근 권한이 없습니다. 연결 및 조회 권한을 확인해 주세요."
            }

            FirebaseFirestoreException.Code.UNAVAILABLE -> {
                "서버에 연결할 수 없습니다. 인터넷 연결을 확인해 주세요."
            }

            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> {
                "서버 응답 시간이 초과되었습니다. 다시 시도해 주세요."
            }

            FirebaseFirestoreException.Code.ALREADY_EXISTS -> {
                error.message ?: "이미 처리된 요청입니다."
            }

            FirebaseFirestoreException.Code.FAILED_PRECONDITION -> {
                error.message ?: "요청을 처리할 수 없는 상태입니다."
            }

            else -> {
                error.message ?: defaultMessage
            }
        }
    }

    // =====================================================
    // 검색 결과 초기화
    // =====================================================

    private fun hideResult() {

        selectedGuardianUid = null
        selectedGuardianId = null
        selectedGuardianName = null

        layoutGuardianResult.visibility = View.GONE

        btnSendInvite.isEnabled = false
        btnSendInvite.text = "초대하기"
    }

    // =====================================================
    // 메시지 표시
    // =====================================================

    private fun showMessage(message: String) {

        tvGuardianSearchMessage.visibility = View.VISIBLE
        tvGuardianSearchMessage.text = message
    }

    // =====================================================
    // Toast
    // =====================================================

    private fun showToast(message: String) {

        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }

    // =====================================================
    // 키보드 숨김
    // =====================================================

    private fun hideKeyboard() {

        val inputMethodManager =
            getSystemService(Context.INPUT_METHOD_SERVICE)
                    as InputMethodManager

        inputMethodManager.hideSoftInputFromWindow(
            etGuardianSearchId.windowToken,
            0
        )

        etGuardianSearchId.clearFocus()
    }

    // =====================================================
    // 계정 변경 확인
    // =====================================================

    private fun isSameAccount(uid: String): Boolean {
        return auth.currentUser?.uid == uid
    }

    // =====================================================
    // Activity 상태 확인
    // =====================================================

    private fun isActivityAvailable(): Boolean {
        return !isFinishing && !isDestroyed
    }

    // =====================================================
    // DP 변환
    // =====================================================

    private fun dpToPx(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
