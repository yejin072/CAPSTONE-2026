package com.example.myapplication

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class GuardianHomeActivity : Activity() {

    companion object {
        private const val TAG = "GuardianHome"

        private const val NOTIFICATION_TYPE = "notification_type"

        private const val TYPE_QR_DISCONNECT_REQUEST =
            "qr_disconnect_request"

        private const val TYPE_ID_DISCONNECT_REQUEST =
            "id_disconnect_request"

        private const val CONNECTION_SOURCE_QR = "qr"
        private const val CONNECTION_SOURCE_ID = "id"

        private val COMPLETED_STATUSES = setOf(
            "COMPLETED",
            "COMPLETE",
            "TAKEN",
            "DONE"
        )
    }

    private val auth: FirebaseAuth by lazy {
        FirebaseAuth.getInstance()
    }

    private val db: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance()
    }

    private var patientUid: String? = null
    private var guardianUid: String? = null

    private var scheduleDataListener: ListenerRegistration? = null

    private val mainHandler =
        android.os.Handler(android.os.Looper.getMainLooper())

    private var connectionPollRunnable: Runnable? = null

    private var connectionRequestInProgress = false
    private var idRequestLoadInProgress = false

    private var activeConnectionSource: String? = null

    private val displayedDisconnectRequestIds =
        mutableSetOf<String>()

    private val handledDisconnectRequestIds =
        mutableSetOf<String>()

    private val displayedIdDisconnectRequestIds =
        mutableSetOf<String>()

    private val handledIdDisconnectRequestIds =
        mutableSetOf<String>()

    private val displayedIdConnectionRequestIds =
        mutableSetOf<String>()

    private val handledIdConnectionRequestIds =
        mutableSetOf<String>()

    private var observedConnectionId: String? = null
    private var activeDisconnectDialogKey: String? = null

    private var activeIdRequestDialog: AlertDialog? = null

    private val dateFormat = SimpleDateFormat(
        "yyyy-MM-dd",
        Locale.KOREA
    )

    private val hospitalDateFormat = SimpleDateFormat(
        "M월 d일 (E)",
        Locale.KOREA
    )

    data class Medicine(
        val name: String,
        val time: String,
        val status: String
    )

    data class HospitalVisit(
        val name: String,
        val date: String,
        val time: String
    )

    data class AdherenceResult(
        val taken: Int,
        val scheduled: Int
    ) {
        val rate: Int
            get() = if (scheduled == 0) 0
            else taken * 100 / scheduled
    }

    // ---------------------------------------------------------
    // Activity 시작 및 종료
    // ---------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.clearFlags(
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
        )

        window.statusBarColor = Color.rgb(243, 241, 234)
        window.navigationBarColor = Color.rgb(243, 241, 234)

        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                    View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        setContentView(R.layout.activity_guardian_home)

        setupHealthScheduleNavigation()
        setupNestedScheduleScrolling()

        setupGuardianQrButton()
        setupLogoutButton()

        showTodayDate()

        // 여기서는 알림 정보만 보관합니다.
        // 실제 팝업은 onResume 이후 최신 연결 상태를 확인한 뒤 표시합니다.
    }

    override fun onResume() {
        super.onResume()

        checkGuardianLogin()

        // 로그인 확인 이후 알림을 처리합니다.
        handleDisconnectNotification(intent)

        startConnectionPolling()
    }

    override fun onPause() {
        stopConnectionPolling()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        setIntent(intent)

        // onNewIntent에서 바로 팝업을 띄우지 않습니다.
        // onResume에서 로그인 및 연결 상태 확인 후 처리합니다.
    }

    override fun onDestroy() {
        stopConnectionPolling()
        removeConnectionListeners()

        activeIdRequestDialog?.dismiss()
        activeIdRequestDialog = null

        super.onDestroy()
    }

    // ---------------------------------------------------------
    // 날짜 표시
    // ---------------------------------------------------------

    private fun showTodayDate() {
        findViewById<TextView>(R.id.dateText)?.text =
            SimpleDateFormat(
                "M월 d일 EEEE",
                Locale.KOREA
            ).format(Date())
    }

    // ---------------------------------------------------------
    // QR 인증 화면 이동
    // ---------------------------------------------------------

    private fun setupGuardianQrButton() {
        findViewById<View>(R.id.btnShowGuardianQr)
            ?.setOnClickListener {
                startActivity(
                    Intent(
                        this,
                        GuardianQrDisplayActivity::class.java
                    )
                )
            }
    }

    // ---------------------------------------------------------
    // 로그아웃
    // ---------------------------------------------------------

    private fun setupLogoutButton() {
        findViewById<Button>(R.id.btnLogout)?.setOnClickListener {
            showLogoutDialog()
        }
    }

    private fun showLogoutDialog() {
        AlertDialog.Builder(this)
            .setTitle("로그아웃")
            .setMessage("로그아웃하시겠습니까?")
            .setNegativeButton("취소", null)
            .setPositiveButton("로그아웃") { _, _ ->

                stopConnectionPolling()
                removeConnectionListeners()

                guardianUid = null
                activeConnectionSource = null

                auth.signOut()

                val loginIntent = Intent(
                    this,
                    GuardianLoginActivity::class.java
                ).apply {
                    flags =
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TASK
                }

                startActivity(loginIntent)
                finish()
            }
            .show()
    }

    // ---------------------------------------------------------
    // 건강 일정 버튼 전환
    // ---------------------------------------------------------

    private fun setupHealthScheduleNavigation() {

        val medicineButton =
            findViewById<Button>(R.id.btnMedicineSchedule)

        val hospitalButton =
            findViewById<Button>(R.id.btnHospitalSchedule)

        val medicineCard =
            findViewById<LinearLayout>(R.id.healthMedicineCard)

        val hospitalCard =
            findViewById<LinearLayout>(R.id.healthHospitalCard)

        val selectedColor = Color.parseColor("#3452B5")
        val unselectedColor = Color.parseColor("#E1E7FA")

        // 복약 일정 선택
        medicineButton.setOnClickListener {

            medicineCard.visibility = View.VISIBLE
            hospitalCard.visibility = View.GONE

            medicineButton.backgroundTintList =
                ColorStateList.valueOf(selectedColor)

            medicineButton.setTextColor(Color.WHITE)

            hospitalButton.backgroundTintList =
                ColorStateList.valueOf(unselectedColor)

            hospitalButton.setTextColor(selectedColor)
        }

        // 내원 일정 선택
        hospitalButton.setOnClickListener {

            medicineCard.visibility = View.GONE
            hospitalCard.visibility = View.VISIBLE

            hospitalButton.backgroundTintList =
                ColorStateList.valueOf(selectedColor)

            hospitalButton.setTextColor(Color.WHITE)

            medicineButton.backgroundTintList =
                ColorStateList.valueOf(unselectedColor)

            medicineButton.setTextColor(selectedColor)
        }

        // 처음 화면은 복약 일정으로 표시
        medicineCard.visibility = View.VISIBLE
        hospitalCard.visibility = View.GONE

        medicineButton.backgroundTintList =
            ColorStateList.valueOf(selectedColor)

        medicineButton.setTextColor(Color.WHITE)

        hospitalButton.backgroundTintList =
            ColorStateList.valueOf(unselectedColor)

        hospitalButton.setTextColor(selectedColor)
    }

    private fun setupNestedScheduleScrolling() {

        val medicineScrollView =
            findViewById<ScrollView>(R.id.medicineScrollView)

        val hospitalScrollView =
            findViewById<ScrollView>(R.id.hospitalScrollView)

        val scheduleScrollViews = listOf(
            medicineScrollView,
            hospitalScrollView
        )

        scheduleScrollViews.forEach { scrollView ->

            scrollView.setOnTouchListener { view, event ->

                when (event.action) {

                    MotionEvent.ACTION_DOWN,
                    MotionEvent.ACTION_MOVE -> {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }

                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL -> {
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }

                false
            }
        }
    }

    // ---------------------------------------------------------
    // 리스너 정리
    // ---------------------------------------------------------

    private fun removeConnectionListeners() {
        scheduleDataListener?.remove()
        scheduleDataListener = null

        observedConnectionId = null
        patientUid = null
        activeConnectionSource = null
    }

    // ---------------------------------------------------------
    // 보호자 로그인 및 연결 조회 시작
    // ---------------------------------------------------------

    private fun checkGuardianLogin() {

        val guardian = auth.currentUser

        if (guardian == null) {
            stopConnectionPolling()
            moveToLogin()
            return
        }

        val currentUid = guardian.uid
        val guardianChanged = guardianUid != currentUid

        if (guardianChanged) {
            removeConnectionListeners()

            displayedDisconnectRequestIds.clear()
            handledDisconnectRequestIds.clear()
            displayedIdDisconnectRequestIds.clear()
            handledIdDisconnectRequestIds.clear()
            displayedIdConnectionRequestIds.clear()
            handledIdConnectionRequestIds.clear()

            activeDisconnectDialogKey = null

            activeIdRequestDialog?.dismiss()
            activeIdRequestDialog = null

            // 계정이 바뀐 경우에만 화면을 초기화합니다.
            clearScheduleUI()

            findViewById<TextView>(R.id.userName)?.text =
                "연결 정보를 확인하고 있습니다."

            findViewById<TextView>(R.id.connectionStatusText)?.text =
                "연결 정보 확인 중..."

            findViewById<TextView>(R.id.connectionDetailText)?.text =
                "보호자 계정을 확인하고 있습니다."
        }

        guardianUid = currentUid

        connectionRequestInProgress = false
        idRequestLoadInProgress = false

        Log.d(TAG, "보호자 연결 조회 시작")
        Log.d(TAG, "보호자 UID: $currentUid")

        loadIdConnectionRequests(currentUid)

        requestMyIdConnection(
            currentGuardianUid = currentUid,
            showErrorOnFailure = true
        )
    }

    // ---------------------------------------------------------
    // 아이디 연결 상태 조회
    // ---------------------------------------------------------

    private fun requestMyIdConnection(
        currentGuardianUid: String,
        showErrorOnFailure: Boolean
    ) {
        if (!isCurrentGuardian(currentGuardianUid)) return

        if (connectionRequestInProgress) {
            Log.d(TAG, "다른 연결 조회가 진행 중입니다.")
            return
        }

        connectionRequestInProgress = true

        db.collection("idconnections")
            .whereEqualTo("guardianUid", currentGuardianUid)
            .get()
            .addOnSuccessListener { snapshot ->

                connectionRequestInProgress = false

                if (isFinishing || isDestroyed) return@addOnSuccessListener
                if (!isCurrentGuardian(currentGuardianUid)) return@addOnSuccessListener

                val activeConnections = snapshot.documents.filter { document ->

                    val source = document.getString("source")
                        ?.lowercase(Locale.ROOT)

                    val status = document.getString("status")
                        ?.lowercase(Locale.ROOT)

                    source == CONNECTION_SOURCE_ID &&
                            status in setOf(
                        "accepted",
                        "disconnect_pending"
                    )
                }

                if (activeConnections.size > 1) {
                    Log.e(TAG, "활성 아이디 연결이 여러 개 발견되었습니다.")

                    if (showErrorOnFailure) {
                        showConnectionError(
                            "여러 개의 아이디 연결 정보가 확인됩니다. 연결 상태를 확인해 주세요."
                        )
                    }
                    return@addOnSuccessListener
                }

                val idConnection = activeConnections.firstOrNull()

                if (idConnection == null) {
                    Log.d(TAG, "활성 아이디 연결이 없습니다. QR 연결을 확인합니다.")

                    activeConnectionSource = null

                    requestMyQrConnection(
                        currentGuardianUid,
                        showErrorOnFailure
                    )
                    return@addOnSuccessListener
                }

                val connectionId =
                    idConnection.getString("connectionId")
                        ?: idConnection.id

                val connectedUserUid =
                    idConnection.getString("userUid")

                val connectedUserName =
                    idConnection.getString("userName") ?: "사용자"

                val status =
                    idConnection.getString("status")
                        ?.lowercase(Locale.ROOT)
                        ?: ""

                if (connectedUserUid.isNullOrBlank()) {
                    Log.e(TAG, "아이디 연결 문서에 userUid가 없습니다.")

                    if (showErrorOnFailure) {
                        showConnectionError(
                            "아이디 연결 정보를 확인할 수 없습니다."
                        )
                    }
                    return@addOnSuccessListener
                }

                activeConnectionSource = CONNECTION_SOURCE_ID
                observedConnectionId = connectionId

                val response = JSONObject().apply {
                    put("connectionId", connectionId)
                    put("userUid", connectedUserUid)
                    put("userName", connectedUserName)
                    put("guardianUid", currentGuardianUid)
                    put("status", status)

                    put(
                        "disconnectRequestedByRole",
                        idConnection.getString("disconnectRequestedByRole")
                    )

                    put(
                        "disconnectRequestedBy",
                        idConnection.getString("disconnectRequestedBy")
                    )

                    put(
                        "disconnectRequestId",
                        idConnection.getString("disconnectRequestId")
                    )
                }

                handleIdConnection(
                    response = response,
                    connectionId = connectionId,
                    connectedUserUid = connectedUserUid,
                    connectedUserName = connectedUserName,
                    currentGuardianUid = currentGuardianUid,
                    status = status
                )
            }
            .addOnFailureListener { exception ->

                connectionRequestInProgress = false

                if (isFinishing || isDestroyed) return@addOnFailureListener
                if (!isCurrentGuardian(currentGuardianUid)) return@addOnFailureListener

                Log.e(TAG, "아이디 연결 Firestore 조회 실패", exception)

                if (showErrorOnFailure) {
                    showConnectionError(
                        "아이디 연결 정보를 불러오지 못했습니다.\n" +
                                (exception.localizedMessage ?: "Firestore 오류")
                    )
                }
            }
    }

    // ---------------------------------------------------------
    // 아이디 연결 상태 처리
    // ---------------------------------------------------------

    private fun handleIdConnection(
        response: JSONObject,
        connectionId: String,
        connectedUserUid: String,
        connectedUserName: String,
        currentGuardianUid: String,
        status: String
    ) {

        if (!isCurrentGuardian(currentGuardianUid)) return
        if (observedConnectionId != connectionId) return

        when (status) {

            "accepted",
            "connected" -> {

                activeConnectionSource = CONNECTION_SOURCE_ID

                showConnectedPatient(
                    connectedUserUid,
                    connectedUserName
                )
            }

            "disconnect_pending" -> {

                activeConnectionSource = CONNECTION_SOURCE_ID

                showConnectedPatient(
                    connectedUserUid,
                    connectedUserName
                )

                val requestedByRole =
                    response.optString("disconnectRequestedByRole")

                val requestedBy =
                    response.optString("disconnectRequestedBy")

                val requestId =
                    response.optString("disconnectRequestId")

                // 사용자가 실제 요청한 경우에만 팝업을 표시합니다.
                if (
                    requestedByRole.equals("user", true) &&
                    requestedBy == connectedUserUid &&
                    requestId.isNotBlank() &&
                    requestId != "null" &&
                    !handledIdDisconnectRequestIds.contains(requestId)
                ) {
                    showDisconnectRequestDialog(
                        connectionId = connectionId,
                        requestId = requestId,
                        source = CONNECTION_SOURCE_ID
                    )
                }
            }

            "disconnected" -> {

                activeConnectionSource = null

                showNoPatient(
                    "사용자와의 아이디 연결이 해제되었습니다."
                )
            }

            else -> {

                Log.w(TAG, "알 수 없는 아이디 연결 상태: $status")

                activeConnectionSource = null

                requestMyQrConnection(
                    currentGuardianUid,
                    false
                )
            }
        }
    }

    // ---------------------------------------------------------
    // QR 연결 상태 조회
    // ---------------------------------------------------------

    private fun requestMyQrConnection(
        currentGuardianUid: String,
        showErrorOnFailure: Boolean
    ) {

        if (!isCurrentGuardian(currentGuardianUid)) {
            Log.w(TAG, "현재 보호자 계정이 아니므로 QR 조회를 중단합니다.")
            return
        }

        if (connectionRequestInProgress) {
            Log.d(TAG, "이전 연결 조회 요청이 진행 중입니다.")
            return
        }

        connectionRequestInProgress = true

        CareMateWorkerApi.getMyQrConnection(
            object : CareMateWorkerApi.ApiCallback {

                override fun onSuccess(response: JSONObject) {

                    runOnUiThread {

                        connectionRequestInProgress = false

                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (!isCurrentGuardian(currentGuardianUid)) return@runOnUiThread

                        Log.d(TAG, "QR Worker 연결 조회 응답: $response")

                        val responseGuardianUid =
                            response.optString("guardianUid")
                                .takeIf {
                                    it.isNotBlank() && it != "null"
                                }

                        if (
                            !responseGuardianUid.isNullOrBlank() &&
                            responseGuardianUid != currentGuardianUid
                        ) {
                            Log.e(TAG, "QR 응답의 guardianUid가 일치하지 않습니다.")

                            if (showErrorOnFailure) {
                                showConnectionError(
                                    "보호자 연결 정보가 일치하지 않습니다."
                                )
                            }
                            return@runOnUiThread
                        }

                        if (!response.optBoolean("connected", false)) {

                            activeConnectionSource = null

                            val detail =
                                response.optString("message")
                                    .takeIf {
                                        it.isNotBlank() && it != "null"
                                    } ?: "현재 연결된 사용자가 없습니다."

                            showNoPatient(detail)
                            return@runOnUiThread
                        }

                        val connectedPatientUid =
                            response.optString("userUid")
                                .takeIf {
                                    it.isNotBlank() && it != "null"
                                }

                        val connectionId =
                            response.optString("connectionId")
                                .takeIf {
                                    it.isNotBlank() && it != "null"
                                }

                        val connectedPatientName =
                            response.optString("userName")
                                .takeIf {
                                    it.isNotBlank() && it != "null"
                                } ?: "사용자"

                        val status =
                            response.optString("status")
                                .trim()
                                .lowercase(Locale.ROOT)

                        if (
                            connectedPatientUid.isNullOrBlank() ||
                            connectionId.isNullOrBlank()
                        ) {
                            Log.e(TAG, "QR Worker 응답에 필수 정보가 없습니다.")

                            if (showErrorOnFailure) {
                                showConnectionError(
                                    "연결된 사용자 정보를 확인할 수 없습니다."
                                )
                            }
                            return@runOnUiThread
                        }

                        // QR 연결에서만 connectionId == userUid를 검사합니다.
                        if (connectionId != connectedPatientUid) {

                            Log.e(
                                TAG,
                                "QR connectionId와 userUid가 일치하지 않습니다."
                            )

                            if (showErrorOnFailure) {
                                showConnectionError(
                                    "QR 연결 문서의 사용자 정보가 올바르지 않습니다."
                                )
                            }
                            return@runOnUiThread
                        }

                        activeConnectionSource = CONNECTION_SOURCE_QR
                        observedConnectionId = connectionId

                        handleWorkerConnection(
                            response = response,
                            connectionId = connectionId,
                            connectedPatientUid = connectedPatientUid,
                            connectedPatientName = connectedPatientName,
                            currentGuardianUid = currentGuardianUid,
                            status = status
                        )
                    }
                }

                override fun onError(message: String) {

                    runOnUiThread {

                        connectionRequestInProgress = false

                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (!isCurrentGuardian(currentGuardianUid)) return@runOnUiThread

                        Log.e(TAG, "QR Worker 연결 조회 실패: $message")

                        if (showErrorOnFailure) {
                            showConnectionError(message)
                        } else {
                            Log.w(
                                TAG,
                                "주기적 QR 연결 확인 실패. 다음 주기에 다시 시도합니다."
                            )
                        }
                    }
                }
            }
        )
    }

    // ---------------------------------------------------------
    // QR 연결 상태 및 연결 해제 요청 처리
    // ---------------------------------------------------------

    private fun handleWorkerConnection(
        response: JSONObject,
        connectionId: String,
        connectedPatientUid: String,
        connectedPatientName: String,
        currentGuardianUid: String,
        status: String
    ) {

        if (!isCurrentGuardian(currentGuardianUid)) return
        if (observedConnectionId != connectionId) return

        when (status) {

            "accepted" -> {

                activeConnectionSource = CONNECTION_SOURCE_QR

                showConnectedPatient(
                    connectedPatientUid,
                    connectedPatientName
                )
            }

            "disconnect_pending" -> {

                activeConnectionSource = CONNECTION_SOURCE_QR

                showConnectedPatient(
                    connectedPatientUid,
                    connectedPatientName
                )

                val requestedByRole =
                    response.optString("disconnectRequestedByRole")

                val requestedBy =
                    response.optString("disconnectRequestedBy")

                val requestId =
                    response.optString("disconnectRequestId")

                // QR 연결도 사용자가 요청한 경우에만 표시합니다.
                if (
                    requestedByRole.equals("user", true) &&
                    requestedBy == connectedPatientUid &&
                    requestId.isNotBlank() &&
                    requestId != "null" &&
                    !handledDisconnectRequestIds.contains(requestId)
                ) {
                    showDisconnectRequestDialog(
                        connectionId = connectionId,
                        requestId = requestId,
                        source = CONNECTION_SOURCE_QR
                    )
                }
            }

            "disconnected" -> {

                activeConnectionSource = null

                showNoPatient(
                    "사용자와의 QR 연결이 해제되었습니다."
                )
            }

            else -> {

                Log.w(TAG, "알 수 없는 QR 연결 상태: $status")

                showNoPatient(
                    "현재 승인된 QR 연결이 없습니다."
                )
            }
        }
    }

    // ---------------------------------------------------------
    // 아이디 연결 요청 목록 조회
    // ---------------------------------------------------------

    private fun loadIdConnectionRequests(
        currentGuardianUid: String
    ) {
        if (!isCurrentGuardian(currentGuardianUid)) return
        if (idRequestLoadInProgress) return

        idRequestLoadInProgress = true

        db.collection("connectionRequests")
            .whereEqualTo("guardianUid", currentGuardianUid)
            .get()
            .addOnSuccessListener { snapshot ->

                idRequestLoadInProgress = false

                if (isFinishing || isDestroyed) return@addOnSuccessListener
                if (!isCurrentGuardian(currentGuardianUid)) return@addOnSuccessListener

                Log.d(
                    TAG,
                    "아이디 연결 요청 조회: ${snapshot.documents.size}개"
                )

                snapshot.documents.forEach { document ->

                    val requestId = document.id

                    val userUid = document.getString("userId")
                        ?: return@forEach

                    val userName = document.getString("userName")
                        ?: "사용자"

                    val status = document.getString("status")
                        ?.lowercase(Locale.ROOT)

                    if (status != "pending") return@forEach

                    if (
                        handledIdConnectionRequestIds.contains(requestId) ||
                        displayedIdConnectionRequestIds.contains(requestId)
                    ) {
                        return@forEach
                    }

                    showIdConnectionRequestDialog(
                        requestId = requestId,
                        userUid = userUid,
                        userName = userName,
                        currentGuardianUid = currentGuardianUid
                    )
                }
            }
            .addOnFailureListener { exception ->

                idRequestLoadInProgress = false

                if (isFinishing || isDestroyed) return@addOnFailureListener
                if (!isCurrentGuardian(currentGuardianUid)) return@addOnFailureListener

                Log.e(TAG, "아이디 연결 요청 조회 실패", exception)
            }
    }

    // ---------------------------------------------------------
    // 아이디 연결 요청 팝업
    // ---------------------------------------------------------

    private fun showIdConnectionRequestDialog(
        requestId: String,
        userUid: String,
        userName: String,
        currentGuardianUid: String
    ) {
        if (isFinishing || isDestroyed) return
        if (!isCurrentGuardian(currentGuardianUid)) return
        if (!displayedIdConnectionRequestIds.add(requestId)) return

        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        // 전체 팝업 영역
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(22))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(22).toFloat()
            }
        }

        // 상단 아이콘과 제목
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val icon = TextView(this).apply {
            text = "＋"
            textSize = 30f
            setTextColor(Color.rgb(52, 82, 181))
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(232, 238, 255))
            }
            layoutParams = LinearLayout.LayoutParams(
                dp(52),
                dp(52)
            )
        }

        val titleArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }

        val title = TextView(this).apply {
            text = "새로운 연결 요청"
            textSize = 21f
            setTextColor(Color.rgb(38, 59, 120))
            setTypeface(null, Typeface.BOLD)
        }

        val subtitle = TextView(this).apply {
            text = "새로운 보호자 연결 요청이 도착했어요."
            textSize = 13f
            setTextColor(Color.rgb(115, 125, 145))
            setPadding(0, dp(5), 0, 0)
        }

        titleArea.addView(title)
        titleArea.addView(subtitle)

        header.addView(icon)
        header.addView(
            titleArea,
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        container.addView(header)

        // 요청 메시지
        val requestText = TextView(this).apply {
            text = "${userName}님이 보호자 연결을 요청했습니다."
            textSize = 17f
            setTextColor(Color.rgb(35, 43, 65)) // 진한 네이비
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(25), 0, dp(16))
        }

        container.addView(requestText)

        // 연결 후 이용 가능한 정보 카드
        val infoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = GradientDrawable().apply {
                setColor(Color.rgb(240, 244, 255))
                cornerRadius = dp(13).toFloat()
            }
        }

        val infoTitle = TextView(this).apply {
            text = "연결 후 이용할 수 있는 정보"
            textSize = 14f
            setTextColor(Color.rgb(52, 82, 181))
            setTypeface(null, Typeface.BOLD)
        }

        val medicineText = TextView(this).apply {
            text = "복약 일정 확인"
            textSize = 14f
            setTextColor(Color.rgb(48, 59, 84))
            setPadding(0, dp(11), 0, 0)
        }

        val hospitalText = TextView(this).apply {
            text = "병원 및 내원 일정 확인"
            textSize = 14f
            setTextColor(Color.rgb(48, 59, 84))
            setPadding(0, dp(8), 0, 0)
        }

        infoCard.addView(infoTitle)
        infoCard.addView(medicineText)
        infoCard.addView(hospitalText)

        container.addView(
            infoCard,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // 하단 안내
        val notice = TextView(this).apply {
            text = "요청을 수락해야 해당 사용자의 정보를 확인할 수 있습니다."
            textSize = 13f
            setTextColor(Color.rgb(115, 125, 145))
            setPadding(0, dp(17), 0, 0)
        }

        container.addView(notice)

        val dialog = AlertDialog.Builder(this)
            .setView(container)
            .setNegativeButton("거절", null)
            .setPositiveButton("수락", null)
            .create()

        dialog.setOnDismissListener {
            if (!handledIdConnectionRequestIds.contains(requestId)) {
                displayedIdConnectionRequestIds.remove(requestId)
            }

            if (activeIdRequestDialog === dialog) {
                activeIdRequestDialog = null
            }
        }

        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawableResource(
                android.R.color.transparent
            )

            // 수락 버튼
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                setTextColor(Color.rgb(52, 82, 181))
                textSize = 15f
                setTypeface(null, Typeface.BOLD)

                setOnClickListener {
                    respondToIdConnectionRequest(
                        requestId = requestId,
                        decision = "accept",
                        dialog = dialog,
                        currentGuardianUid = currentGuardianUid
                    )
                }
            }

            // 거절 버튼
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
                setTextColor(Color.rgb(48, 59, 84)) // 진한 네이비
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setOnClickListener {
                    respondToIdConnectionRequest(
                        requestId = requestId,
                        decision = "reject",
                        dialog = dialog,
                        currentGuardianUid = currentGuardianUid
                    )
                }
            }
        }

        activeIdRequestDialog = dialog
        dialog.show()
    }

    // ---------------------------------------------------------
    // 아이디 연결 요청 수락 및 거절
    // ---------------------------------------------------------


    private fun respondToIdConnectionRequest(
        requestId: String,
        decision: String,
        dialog: AlertDialog,
        currentGuardianUid: String
    ) {
        if (!isCurrentGuardian(currentGuardianUid)) {
            Toast.makeText(
                this,
                "로그인 정보를 확인할 수 없습니다.",
                Toast.LENGTH_SHORT
            ).show()

            dialog.dismiss()
            return
        }

        val acceptButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val rejectButton = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)

        acceptButton?.isEnabled = false
        rejectButton?.isEnabled = false

        val requestRef =
            db.collection("connectionRequests").document(requestId)

        db.runTransaction { transaction ->

            // 1. 연결 요청 읽기
            val requestSnapshot = transaction.get(requestRef)

            if (!requestSnapshot.exists()) {
                throw IllegalStateException("연결 요청을 찾을 수 없습니다.")
            }

            val requestGuardianUid =
                requestSnapshot.getString("guardianUid")

            if (requestGuardianUid != currentGuardianUid) {
                throw IllegalStateException("본인에게 온 요청이 아닙니다.")
            }

            val currentStatus =
                requestSnapshot.getString("status")
                    ?.lowercase(Locale.ROOT)

            if (currentStatus != "pending") {
                throw IllegalStateException("이미 처리된 요청입니다.")
            }

            val userUid =
                requestSnapshot.getString("userId")
                    ?: throw IllegalStateException("사용자 UID가 없습니다.")

            val userName =
                requestSnapshot.getString("userName") ?: "사용자"

            val guardianId =
                requestSnapshot.getString("guardianId") ?: ""

            val guardianName =
                requestSnapshot.getString("guardianName") ?: "보호자"

            // 2. 거절 처리
            if (decision == "reject") {
                transaction.update(
                    requestRef,
                    mapOf(
                        "status" to "rejected",
                        "decision" to "reject",
                        "respondedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )

                return@runTransaction "rejected"
            }

            if (decision != "accept") {
                throw IllegalArgumentException("잘못된 요청 처리 방식입니다.")
            }

            // 3. 관련 문서 참조
            val connectionRef =
                db.collection("idconnections").document(requestId)

            val userLockRef =
                db.collection("qrActiveLinks").document(userUid)

            val guardianLockRef =
                db.collection("qrActiveLinks").document(currentGuardianUid)

            // 4. 모든 문서를 먼저 읽기
            val connectionSnapshot =
                transaction.get(connectionRef)

            val userLockSnapshot =
                transaction.get(userLockRef)

            val guardianLockSnapshot =
                transaction.get(guardianLockRef)

            // 5. 기존 연결 상태 확인
            if (connectionSnapshot.exists()) {
                val existingStatus =
                    connectionSnapshot.getString("status")
                        ?.lowercase(Locale.ROOT)

                if (
                    existingStatus == "accepted" ||
                    existingStatus == "disconnect_pending"
                ) {
                    throw IllegalStateException("이미 연결된 사용자입니다.")
                }

                if (
                    existingStatus != "disconnected"
                ) {
                    throw IllegalStateException(
                        "기존 연결 상태를 확인할 수 없습니다."
                    )
                }
            }

            // 6. 다른 활성 연결이 있는지 확인
            fun hasOtherActiveConnection(
                snapshot: DocumentSnapshot
            ): Boolean {
                return snapshot.exists() &&
                        snapshot.getString("connectionId") != requestId
            }

            if (hasOtherActiveConnection(userLockSnapshot)) {
                throw IllegalStateException(
                    "사용자가 이미 다른 보호자와 연결되어 있습니다."
                )
            }

            if (hasOtherActiveConnection(guardianLockSnapshot)) {
                throw IllegalStateException(
                    "보호자 계정이 이미 다른 사용자와 연결되어 있습니다."
                )
            }

            // 7. 기존 연결 문서 갱신 또는 신규 생성
            val connectionData = mapOf(
                "connectionId" to requestId,
                "userUid" to userUid,
                "guardianUid" to currentGuardianUid,
                "userName" to userName,
                "guardianName" to guardianName,
                "guardianId" to guardianId,
                "source" to CONNECTION_SOURCE_ID,
                "status" to "accepted",
                "updatedAt" to FieldValue.serverTimestamp()
            )

            if (connectionSnapshot.exists()) {
                // 이전 연결 기록이 있으면 필요한 필드만 갱신
                transaction.update(
                    connectionRef,
                    connectionData
                )
            } else {
                // 처음 연결하는 경우에만 새 문서 생성
                transaction.set(
                    connectionRef,
                    connectionData + mapOf(
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            // 8. 사용자 측 활성 연결 잠금 저장
            transaction.set(
                userLockRef,
                mapOf(
                    "uid" to userUid,
                    "role" to "user",
                    "connectionId" to requestId,
                    "userUid" to userUid,
                    "guardianUid" to currentGuardianUid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )

            // 9. 보호자 측 활성 연결 잠금 저장
            transaction.set(
                guardianLockRef,
                mapOf(
                    "uid" to currentGuardianUid,
                    "role" to "guardian",
                    "connectionId" to requestId,
                    "userUid" to userUid,
                    "guardianUid" to currentGuardianUid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )

            // 10. 연결 요청 최종 승인
            transaction.update(
                requestRef,
                mapOf(
                    "status" to "accepted",
                    "decision" to "accept",
                    "respondedAt" to FieldValue.serverTimestamp(),
                    "connectionId" to requestId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            "accepted"

        }.addOnSuccessListener { result ->

            if (isFinishing || isDestroyed) {
                dialog.dismiss()
                return@addOnSuccessListener
            }

            if (!isCurrentGuardian(currentGuardianUid)) {
                dialog.dismiss()
                return@addOnSuccessListener
            }

            handledIdConnectionRequestIds.add(requestId)
            displayedIdConnectionRequestIds.remove(requestId)

            dialog.dismiss()

            if (result == "accepted") {
                Toast.makeText(
                    this,
                    "연결 요청을 수락했습니다.",
                    Toast.LENGTH_LONG
                ).show()

                requestMyIdConnection(
                    currentGuardianUid,
                    true
                )
            } else {
                Toast.makeText(
                    this,
                    "연결 요청을 거절했습니다.",
                    Toast.LENGTH_LONG
                ).show()
            }

            loadIdConnectionRequests(currentGuardianUid)

        }.addOnFailureListener { exception ->

            if (!isCurrentGuardian(currentGuardianUid)) {
                dialog.dismiss()
                return@addOnFailureListener
            }

            acceptButton?.isEnabled = true
            rejectButton?.isEnabled = true

            Log.e(
                TAG,
                "아이디 연결 요청 처리 실패",
                exception
            )

            Toast.makeText(
                this,
                "연결 요청 처리에 실패했습니다.\n${exception.localizedMessage}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // ---------------------------------------------------------
    // 연결 상태 주기적 확인
    // ---------------------------------------------------------

    private fun startConnectionPolling() {

        stopConnectionPolling()

        val runnable = object : Runnable {

            override fun run() {

                val currentUid = auth.currentUser?.uid

                if (currentUid.isNullOrBlank()) {
                    stopConnectionPolling()
                    moveToLogin()
                    return
                }

                if (guardianUid != currentUid) {
                    checkGuardianLogin()
                } else {

                    requestMyIdConnection(
                        currentGuardianUid = currentUid,
                        showErrorOnFailure = false
                    )

                    loadIdConnectionRequests(currentUid)
                }

                mainHandler.postDelayed(this, 8_000L)
            }
        }

        connectionPollRunnable = runnable
        mainHandler.postDelayed(runnable, 8_000L)
    }

    private fun stopConnectionPolling() {
        connectionPollRunnable?.let {
            mainHandler.removeCallbacks(it)
        }

        connectionPollRunnable = null
    }

    // ---------------------------------------------------------
    // 현재 보호자 계정 확인
    // ---------------------------------------------------------

    private fun isCurrentGuardian(uid: String): Boolean {
        return auth.currentUser?.uid == uid &&
                guardianUid == uid
    }

    // ---------------------------------------------------------
    // 현재 사용자 확인
    // ---------------------------------------------------------

    private fun isCurrentPatient(uid: String): Boolean {
        return patientUid == uid &&
                guardianUid == auth.currentUser?.uid
    }

    // ---------------------------------------------------------
    // 연결된 사용자 화면 표시
    // ---------------------------------------------------------

    private fun showConnectedPatient(
        uid: String,
        patientName: String
    ) {

        val currentGuardianUid = guardianUid ?: return

        if (!isCurrentGuardian(currentGuardianUid)) return

        if (uid.isBlank()) {
            Log.e(TAG, "연결된 사용자 UID가 비어 있습니다.")
            showNoPatient("사용자 UID를 확인할 수 없습니다.")
            return
        }

        val isDifferentPatient = patientUid != uid

        patientUid = uid

        findViewById<TextView>(
            R.id.connectionStatusText
        )?.text = "사용자와 연결되었습니다."

        findViewById<TextView>(
            R.id.connectionDetailText
        )?.text = "사용자 정보를 불러왔습니다."

        findViewById<TextView>(
            R.id.userName
        )?.text = "${patientName}님"

        Log.d(TAG, "연결된 사용자 UID: $uid")
        Log.d(TAG, "연결된 사용자 이름: $patientName")
        Log.d(TAG, "연결 방식: $activeConnectionSource")

        if (isDifferentPatient || scheduleDataListener == null) {

            scheduleDataListener?.remove()
            scheduleDataListener = null

            clearScheduleUI()
            listenPatientSchedules(uid)
        }
    }

    // ---------------------------------------------------------
    // 사용자 복약 및 병원 일정 실시간 조회
    // ---------------------------------------------------------

    private fun listenPatientSchedules(uid: String) {

        scheduleDataListener?.remove()
        scheduleDataListener = null

        if (uid.isBlank()) {
            Log.e(TAG, "일정 조회에 필요한 사용자 UID가 없습니다.")
            return
        }

        val currentGuardianUid = guardianUid ?: return

        if (!isCurrentGuardian(currentGuardianUid)) return

        Log.d(TAG, "사용자 일정 조회 시작")
        Log.d(TAG, "컬렉션: medicationsSchedules")
        Log.d(TAG, "조건: userId == $uid")

        scheduleDataListener =
            db.collection("medicationsSchedules")
                .whereEqualTo("userId", uid)
                .addSnapshotListener { snapshot, exception ->

                    if (
                        !isCurrentGuardian(currentGuardianUid) ||
                        !isCurrentPatient(uid)
                    ) {
                        Log.w(TAG, "계정 또는 사용자가 변경되어 일정 결과를 무시합니다.")
                        return@addSnapshotListener
                    }

                    if (exception != null) {

                        Log.e(TAG, "사용자 일정 조회 실패", exception)

                        findViewById<TextView>(
                            R.id.connectionStatusText
                        )?.text = "사용자 연결 완료"

                        findViewById<TextView>(
                            R.id.connectionDetailText
                        )?.text =
                            "일정 조회 실패: ${exception.localizedMessage}"

                        showRateLoadError()

                        Toast.makeText(
                            this@GuardianHomeActivity,
                            "사용자 일정을 불러오지 못했습니다.",
                            Toast.LENGTH_LONG
                        ).show()

                        return@addSnapshotListener
                    }

                    if (snapshot == null) {
                        Log.e(TAG, "일정 조회 snapshot이 null입니다.")
                        return@addSnapshotListener
                    }

                    Log.d(
                        TAG,
                        "조회된 사용자 일정 문서 수: ${snapshot.documents.size}"
                    )

                    snapshot.documents.forEach { document ->
                        Log.d(TAG, "일정 문서 ID: ${document.id}")
                        Log.d(TAG, "일정 데이터: ${document.data}")
                    }

                    findViewById<TextView>(
                        R.id.connectionDetailText
                    )?.text =
                        if (snapshot.documents.isEmpty()) {
                            "연결된 사용자의 등록 일정이 없습니다."
                        } else {
                            "사용자 일정 ${snapshot.documents.size}개 조회 완료"
                        }

                    renderScheduleData(snapshot.documents)
                }
    }

    // ---------------------------------------------------------
// 일정 데이터로 화면 갱신
// ---------------------------------------------------------

    private fun renderScheduleData(
        documents: List<DocumentSnapshot>
    ) {

        val today = dateFormat.format(Date())

        val todayMedicines = buildTodayMedicines(
            documents,
            today
        )

        showMedicineList(todayMedicines)
        updateTodayStatus(todayMedicines)

        val hospitalVisits = buildHospitalVisits(
            documents,
            today
        )

        showHospitalList(hospitalVisits)

        // 기존 달력 월 기준 대신 현재 28일 기간 사용
        val (periodStart, periodEnd) = getCurrentFourWeekRange()

        // 주간 화면은 현재 28일 기간 중 오늘이 속한 7일 구간으로 계산
        val todayDate = LocalDate.now()
        val startDate = LocalDate.parse(periodStart)

        val weekIndex = (
                ChronoUnit.DAYS.between(startDate, todayDate) / 7L
                ).toInt().coerceIn(0, 3)

        val weeklyStart = startDate.plusDays(weekIndex * 7L)
        val weeklyEnd = weeklyStart.plusDays(6)

        val weeklyResult = calculateAdherence(
            documents,
            weeklyStart.toString(),
            weeklyEnd.toString()
        )

        updateWeeklyRateUI(weeklyResult)

        // 월간 화면은 현재 28일 전체 기간으로 계산
        val monthlyResult = calculateAdherence(
            documents,
            periodStart,
            periodEnd
        )

        updateMonthlyRateUI(
            rate = monthlyResult.rate,
            taken = monthlyResult.taken,
            scheduled = monthlyResult.scheduled
        )
    }

    // ---------------------------------------------------------
    // 오늘 복약 목록 생성
    // ---------------------------------------------------------

    private fun buildTodayMedicines(
        documents: List<DocumentSnapshot>,
        today: String
    ): List<Medicine> {

        val result = mutableListOf<Medicine>()

        for (document in documents) {

            if (!isMedicineDocument(document)) continue
            if (!isScheduledOnDate(document, today)) continue

            val alarms = getAlarmTimes(document)

            val dailyStatus =
                document.get("dailyStatus") as? Map<*, *>

            val todayStatus =
                dailyStatus?.get(today) as? Map<*, *>

            val overrides =
                document.get("dailyAlarmOverrides") as? Map<*, *>

            val todayOverrides =
                overrides?.get(today) as? Map<*, *>

            val deletedAlarms =
                document.get("deletedAlarms") as? Map<*, *>

            val todayDeleted =
                (deletedAlarms?.get(today) as? List<*>)
                    ?.mapNotNull { it?.toString() }
                    ?.toSet()
                    ?: emptySet()

            val medicineName =
                document.getString("title") ?: "이름 없는 약"

            for (alarmTime in alarms) {

                val changedTime =
                    todayOverrides?.get(alarmTime)?.toString()
                        ?: alarmTime

                if (
                    alarmTime in todayDeleted ||
                    changedTime in todayDeleted
                ) {
                    continue
                }

                val status = (
                        todayStatus?.get(alarmTime)?.toString()
                            ?: "EXPECTED"
                        ).uppercase(Locale.ROOT)

                val displayStatus = convertStatus(status)

                if (displayStatus == "삭제") continue

                result.add(
                    Medicine(
                        name = medicineName,
                        time = changedTime,
                        status = displayStatus
                    )
                )
            }
        }

        return result.sortedBy {
            parseTimeForSort(it.time)
        }
    }

    // ---------------------------------------------------------
    // 병원 방문 일정 생성
    // ---------------------------------------------------------

    private fun buildHospitalVisits(
        documents: List<DocumentSnapshot>,
        today: String
    ): List<HospitalVisit> {

        val visits = mutableListOf<HospitalVisit>()

        for (document in documents) {

            if (!isHospitalDocument(document)) continue

            val scheduleDates =
                document.get("scheduleDates") as? List<*>

            val visitDates = if (!scheduleDates.isNullOrEmpty()) {

                scheduleDates.mapNotNull {
                    normalizeDate(it)
                }

            } else {

                listOfNotNull(
                    normalizeDate(document.get("scheduleDate")),
                    normalizeDate(document.get("startDate")),
                    normalizeDate(document.get("visitDate")),
                    normalizeDate(document.get("date"))
                )
            }

            val futureDates = visitDates
                .filter { it >= today }
                .distinct()
                .sorted()

            if (futureDates.isEmpty()) continue

            val visitName =
                document.getString("title")
                    ?: document.getString("name")
                    ?: "병원 방문"

            val visitTime =
                document.getString("scheduleTime")
                    ?: document.getString("visitTime")
                    ?: "시간 미등록"

            futureDates.forEach { visitDate ->

                visits.add(
                    HospitalVisit(
                        name = visitName,
                        date = visitDate,
                        time = visitTime
                    )
                )
            }

            Log.d(
                TAG,
                "내원 일정 확인: ${document.id}, 날짜=$futureDates, 유형=${document.get("type")}"
            )
        }

        return visits.sortedWith(
            compareBy<HospitalVisit> { it.date }
                .thenBy { parseTimeForSort(it.time) }
        )
    }

    // ---------------------------------------------------------
    // 일정 유형 확인
    // ---------------------------------------------------------

    private fun isMedicineDocument(
        document: DocumentSnapshot
    ): Boolean {

        val type = document.getString("type")
            ?.trim()
            ?.lowercase(Locale.ROOT)

        return type == "medicine" || type == "약"
    }

    private fun isHospitalDocument(
        document: DocumentSnapshot
    ): Boolean {

        val type = document.getString("type")
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.replace(" ", "")

        return type in setOf(
            "hospital",
            "병원",
            "hospitalvisit",
            "hospital_visit",
            "내원",
            "내원일정",
            "병원일정"
        )
    }

    // ---------------------------------------------------------
    // 복약 알람 시간 가져오기
    // ---------------------------------------------------------

    private fun getAlarmTimes(
        document: DocumentSnapshot
    ): List<String> {

        val alarms = document.get("alarms") as? List<*>

        if (!alarms.isNullOrEmpty()) {

            val validAlarms = alarms
                .mapNotNull { it?.toString()?.trim() }
                .filter {
                    it.isNotBlank() && it != "시간 미정"
                }
                .distinct()

            if (validAlarms.isNotEmpty()) {
                return validAlarms
            }
        }

        val scheduleTime = document.getString("scheduleTime")
            ?.trim()

        return if (
            !scheduleTime.isNullOrBlank() &&
            scheduleTime != "시간 미정"
        ) {
            listOf(scheduleTime)
        } else {
            emptyList()
        }
    }

    // ---------------------------------------------------------
    // 복약 상태 변환
    // ---------------------------------------------------------

    private fun convertStatus(status: String): String {

        return when (status.trim().uppercase(Locale.ROOT)) {

            "COMPLETED",
            "COMPLETE",
            "TAKEN",
            "DONE" -> "완료"

            "SKIPPED",
            "SKIP",
            "MISSED",
            "NOT_TAKEN" -> "미복용"

            "DELAYED" -> "복용 지연"

            "DELETED" -> "삭제"

            "EXPECTED",
            "PENDING",
            "BEFORE" -> "예정"

            else -> "예정"
        }
    }

    // ---------------------------------------------------------
    // 날짜 처리
    // ---------------------------------------------------------

    private fun normalizeDate(value: Any?): String? {

        if (value == null) return null

        val date: Date? = when (value) {

            is Date -> value

            is com.google.firebase.Timestamp -> value.toDate()

            else -> {
                val text = value.toString().trim()

                if (text.isBlank()) return null

                val normalized = text.take(10)
                    .replace(".", "-")
                    .replace("/", "-")

                val patterns = listOf(
                    "yyyy-MM-dd",
                    "yyyy-M-d"
                )

                patterns.firstNotNullOfOrNull { pattern ->

                    try {
                        SimpleDateFormat(
                            pattern,
                            Locale.KOREA
                        ).apply {
                            isLenient = false
                        }.parse(normalized)

                    } catch (e: Exception) {
                        null
                    }
                }
            }
        }

        return date?.let { dateFormat.format(it) }
    }

    private fun isDateInRange(
        startDate: String?,
        endDate: String?,
        targetDate: String
    ): Boolean {

        val start = normalizeDate(startDate) ?: return false
        val end = normalizeDate(endDate) ?: start

        return targetDate >= start && targetDate <= end
    }

    private fun isScheduledOnDate(
        document: DocumentSnapshot,
        targetDate: String
    ): Boolean {

        val scheduleDates =
            document.get("scheduleDates") as? List<*>

        if (!scheduleDates.isNullOrEmpty()) {

            return scheduleDates.any {
                normalizeDate(it) == targetDate
            }
        }

        val startDate = normalizeDate(
            document.get("startDate")
                ?: document.get("scheduleDate")
        ) ?: return false

        val endDate = normalizeDate(
            document.get("endDate")
        ) ?: startDate

        return targetDate >= startDate &&
                targetDate <= endDate
    }

    // ---------------------------------------------------------
    // 현재 28일 통계 기간
    // ---------------------------------------------------------

    private fun getCurrentFourWeekRange(): Pair<String, String> {

        val anchorDate = LocalDate.of(2026, 11, 30)
        val today = LocalDate.now()

        val daysFromAnchor = ChronoUnit.DAYS.between(
            anchorDate,
            today
        )

        val periodIndex = Math.floorDiv(daysFromAnchor, 28L)

        val periodStart = anchorDate.plusDays(periodIndex * 28L)
        val periodEnd = periodStart.plusDays(27)

        return Pair(
            periodStart.toString(),
            periodEnd.toString()
        )
    }

    // ---------------------------------------------------------
// 주간 / 28일 복약 이행률 계산
// ---------------------------------------------------------

    private fun calculateAdherence(
        documents: List<DocumentSnapshot>,
        startDate: String,
        endDate: String
    ): AdherenceResult {

        var totalScheduled = 0
        var totalTaken = 0

        val calendar = Calendar.getInstance()

        try {
            calendar.time = dateFormat.parse(startDate)
                ?: return AdherenceResult(0, 0)
        } catch (e: Exception) {
            Log.e(TAG, "이행률 시작 날짜 파싱 실패: $startDate", e)
            return AdherenceResult(0, 0)
        }

        val today = dateFormat.format(Date())

        while (dateFormat.format(calendar.time) <= endDate) {

            val targetDate = dateFormat.format(calendar.time)

            for (document in documents) {

                if (!isMedicineDocument(document)) continue
                if (!isScheduledOnDate(document, targetDate)) continue

                val alarms = getAlarmTimes(document)

                val dailyStatus =
                    document.get("dailyStatus") as? Map<*, *>

                val dayStatus =
                    dailyStatus?.get(targetDate) as? Map<*, *>

                val overrides =
                    document.get("dailyAlarmOverrides") as? Map<*, *>

                val dayOverrides =
                    overrides?.get(targetDate) as? Map<*, *>

                val deletedAlarms =
                    document.get("deletedAlarms") as? Map<*, *>

                val dayDeleted =
                    (deletedAlarms?.get(targetDate) as? List<*>)
                        ?.mapNotNull { it?.toString() }
                        ?.toSet()
                        ?: emptySet()

                for (alarmTime in alarms) {

                    val changedTime =
                        dayOverrides?.get(alarmTime)?.toString()
                            ?: alarmTime

                    // 삭제된 원래 알람 또는 변경된 알람 제외
                    if (
                        alarmTime in dayDeleted ||
                        changedTime in dayDeleted
                    ) {
                        continue
                    }

                    val status = (
                            dayStatus?.get(alarmTime)?.toString()
                                ?: "EXPECTED"
                            ).trim().uppercase(Locale.ROOT)

                    // 삭제된 알람만 제외
                    // DELAYED는 예정 횟수에 포함
                    if (status == "DELETED") {
                        continue
                    }

                    // 예정 횟수
                    totalScheduled++

                    // 오늘까지의 COMPLETED 기록만 완료 횟수에 포함
                    if (
                        targetDate <= today &&
                        status in COMPLETED_STATUSES
                    ) {
                        totalTaken++
                    }
                }
            }

            calendar.add(Calendar.DAY_OF_MONTH, 1)
        }

        return AdherenceResult(
            taken = totalTaken,
            scheduled = totalScheduled
        )
    }

    // ---------------------------------------------------------
    // 이행률 색상
    // ---------------------------------------------------------

    private fun getAdherenceColor(rate: Int): Int {
        return when {
            rate >= 90 -> Color.parseColor("#219653")
            rate >= 70 -> Color.parseColor("#E0A126")
            rate >= 50 -> Color.parseColor("#E67E22")
            else -> Color.parseColor("#D64545")
        }
    }

    private fun applyAdherenceColor(
        rateText: TextView?,
        rateBar: ProgressBar?,
        rate: Int
    ) {

        val color = getAdherenceColor(rate)

        rateText?.setTextColor(color)
        rateBar?.progressTintList = ColorStateList.valueOf(color)
    }

    // ---------------------------------------------------------
    // 주간 이행률 표시
    // ---------------------------------------------------------

    private fun updateWeeklyRateUI(result: AdherenceResult) {

        val rateText = findViewById<TextView>(R.id.weeklyRateText)
        val rateBar = findViewById<ProgressBar>(R.id.weeklyRateBar)
        val detailText = findViewById<TextView>(R.id.weeklyDetailText)

        rateText?.text = "${result.rate}%"

        rateBar?.progress = result.rate

        applyAdherenceColor(
            rateText,
            rateBar,
            result.rate
        )

        detailText?.text =
            "${result.taken} / ${result.scheduled}회 복용 완료"
    }

    // ---------------------------------------------------------
    // 월간 이행률 표시
    // ---------------------------------------------------------

    private fun updateMonthlyRateUI(
        rate: Int,
        taken: Int,
        scheduled: Int
    ) {

        val rateText = findViewById<TextView>(R.id.monthlyRateText)
        val rateBar = findViewById<ProgressBar>(R.id.monthlyRateBar)
        val detailText = findViewById<TextView>(R.id.monthlyDetailText)

        val safeRate = rate.coerceIn(0, 100)

        rateText?.text = "${safeRate}%"
        rateBar?.progress = safeRate

        applyAdherenceColor(
            rateText,
            rateBar,
            safeRate
        )

        detailText?.text =
            "$taken / ${scheduled}회 복용 완료"
    }

    // ---------------------------------------------------------
    // 이행률 조회 오류 표시
    // ---------------------------------------------------------

    private fun showRateLoadError() {

        findViewById<TextView>(
            R.id.weeklyRateText
        )?.text = "조회 실패"

        findViewById<ProgressBar>(
            R.id.weeklyRateBar
        )?.apply {
            progress = 0
            progressTintList = ColorStateList.valueOf(Color.LTGRAY)
        }

        findViewById<TextView>(
            R.id.weeklyDetailText
        )?.text = "주간 복약 정보를 불러오지 못했습니다."

        findViewById<TextView>(
            R.id.monthlyRateText
        )?.text = "조회 실패"

        findViewById<ProgressBar>(
            R.id.monthlyRateBar
        )?.apply {
            progress = 0
            progressTintList = ColorStateList.valueOf(Color.LTGRAY)
        }

        findViewById<TextView>(
            R.id.monthlyDetailText
        )?.text = "월간 복약 정보를 불러오지 못했습니다."
    }

    // ---------------------------------------------------------
    // 시간 정렬
    // ---------------------------------------------------------

    private fun parseTimeForSort(time: String): Int {

        val value = time.trim()

        try {

            val twentyFourHour =
                Regex("""^(\d{1,2}):(\d{2})$""")
                    .matchEntire(value)

            if (twentyFourHour != null) {

                val hour = twentyFourHour.groupValues[1].toInt()
                val minute = twentyFourHour.groupValues[2].toInt()

                if (hour in 0..23 && minute in 0..59) {
                    return hour * 60 + minute
                }
            }

            val koreanTime =
                Regex("""^(오전|오후)\s*(\d{1,2}):(\d{2})$""")
                    .matchEntire(value)

            if (koreanTime != null) {

                val period = koreanTime.groupValues[1]
                var hour = koreanTime.groupValues[2].toInt()
                val minute = koreanTime.groupValues[3].toInt()

                if (hour !in 1..12 || minute !in 0..59) {
                    return Int.MAX_VALUE
                }

                if (period == "오전" && hour == 12) {
                    hour = 0
                } else if (period == "오후" && hour != 12) {
                    hour += 12
                }

                return hour * 60 + minute
            }

            val englishTime = SimpleDateFormat(
                "a h:mm",
                Locale.US
            )

            val parsed = englishTime.parse(
                value.replace("오전", "AM")
                    .replace("오후", "PM")
            ) ?: return Int.MAX_VALUE

            val calendar = Calendar.getInstance()
            calendar.time = parsed

            return calendar.get(Calendar.HOUR_OF_DAY) * 60 +
                    calendar.get(Calendar.MINUTE)

        } catch (e: Exception) {
            return Int.MAX_VALUE
        }
    }

    // ---------------------------------------------------------
    // 복약 목록 표시
    // ---------------------------------------------------------

    private fun showMedicineList(list: List<Medicine>) {

        val container =
            findViewById<LinearLayout>(R.id.medicineList)
                ?: return

        container.removeAllViews()

        if (list.isEmpty()) {

            val emptyText = TextView(this).apply {
                text = "오늘 등록된 복약 일정이 없습니다."
                textSize = 13f
                setTextColor(Color.GRAY)
                setPadding(dp(8), dp(14), dp(8), dp(14))
            }

            container.addView(emptyText)
            return
        }

        list.forEach { medicine ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = roundedBackground(Color.WHITE, 14)
            }

            val name = TextView(this).apply {
                text = medicine.name
                textSize = 15f
                setTextColor(Color.rgb(52, 82, 181))
                setTypeface(null, Typeface.BOLD)
            }

            val time = TextView(this).apply {
                text = medicine.time
                textSize = 13f
                setTextColor(Color.rgb(96, 125, 139))
                setPadding(0, dp(4), 0, dp(8))
            }

            val statusColor = when (medicine.status) {
                "완료" -> Color.rgb(94, 195, 125)
                "미복용" -> Color.rgb(255, 160, 160)
                "복용 지연" -> Color.rgb(255, 180, 90)
                else -> Color.rgb(165, 190, 220)
            }

            val statusText = TextView(this).apply {
                text = medicine.status
                textSize = 12f
                setTextColor(Color.WHITE)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = roundedBackground(statusColor, 20)
            }

            row.addView(name)
            row.addView(time)
            row.addView(statusText)

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }

            container.addView(row, params)
        }
    }

    // ---------------------------------------------------------
    // 병원 방문 일정 표시
    // ---------------------------------------------------------

    private fun showHospitalList(list: List<HospitalVisit>) {

        val container =
            findViewById<LinearLayout>(R.id.hospitalList)
                ?: return

        container.removeAllViews()

        if (list.isEmpty()) {

            val emptyText = TextView(this).apply {
                text = "등록된 병원 방문 일정이 없습니다."
                textSize = 13f
                setTextColor(Color.GRAY)
                setPadding(dp(8), dp(14), dp(8), dp(14))
            }

            container.addView(emptyText)
            return
        }

        list.forEach { visit ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = roundedBackground(Color.WHITE, 14)
            }

            val name = TextView(this).apply {
                text = visit.name
                textSize = 15f
                setTextColor(Color.rgb(52, 82, 181))
                setTypeface(null, Typeface.BOLD)
            }

            val dateTimeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, 0)
            }

            val calendarIcon = ImageView(this).apply {
                setImageResource(R.drawable.ic_calendar)

                imageTintList = ColorStateList.valueOf(
                    Color.rgb(52, 82, 181)
                )

                contentDescription = "내원 날짜"
                scaleType = ImageView.ScaleType.FIT_CENTER
            }

            val dateTimeText = TextView(this).apply {
                text = "${formatHospitalDate(visit.date)} ${visit.time}"
                textSize = 12f
                setTextColor(Color.rgb(96, 125, 139))
                setPadding(dp(6), 0, 0, 0)
                maxLines = 1
            }

            dateTimeRow.addView(
                calendarIcon,
                LinearLayout.LayoutParams(dp(16), dp(16))
            )

            dateTimeRow.addView(
                dateTimeText,
                LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            )

            row.addView(name)
            row.addView(dateTimeRow)

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }

            container.addView(row, params)
        }
    }

    // ---------------------------------------------------------
    // 병원 방문 날짜 표시
    // ---------------------------------------------------------

    private fun formatHospitalDate(value: String): String {

        return try {

            val date = dateFormat.parse(value)

            if (date != null) {
                hospitalDateFormat.format(date)
            } else {
                value
            }

        } catch (e: Exception) {
            value
        }
    }

    // ---------------------------------------------------------
    // 오늘 복약 진행 상태 표시
    // ---------------------------------------------------------

    private fun updateTodayStatus(list: List<Medicine>) {

        val before = findViewById<View>(R.id.beforeCard)
        val progress = findViewById<View>(R.id.progressCard)
        val missed = findViewById<View>(R.id.missedCard)
        val completed = findViewById<View>(R.id.completedCard)
        val emergency = findViewById<View>(R.id.emergencyText)

        before?.visibility = View.GONE
        progress?.visibility = View.GONE
        missed?.visibility = View.GONE
        completed?.visibility = View.GONE
        emergency?.visibility = View.GONE

        val total = list.size

        val taken = list.count {
            it.status == "완료"
        }

        val skipped = list.filter {
            it.status == "미복용"
        }

        if (total == 0) {

            before?.visibility = View.VISIBLE

            findViewById<TextView>(
                R.id.progressText
            )?.text = "0 / 0 완료"

            findViewById<ProgressBar>(
                R.id.progressBar
            )?.progress = 0

            return
        }

        findViewById<TextView>(
            R.id.progressText
        )?.text = "$taken / $total 완료"

        findViewById<ProgressBar>(
            R.id.progressBar
        )?.progress = taken * 100 / total

        when {

            taken == total -> {

                completed?.visibility = View.VISIBLE

                val lastTime = list
                    .filter { it.status == "완료" }
                    .lastOrNull()
                    ?.time

                findViewById<TextView>(
                    R.id.completedTimeText
                )?.text = "마지막 복용 시간 ${lastTime ?: "-"}"
            }

            skipped.isNotEmpty() -> {

                missed?.visibility = View.VISIBLE
                emergency?.visibility = View.VISIBLE

                findViewById<TextView>(
                    R.id.missedMedicineText
                )?.text = skipped.first().name

                findViewById<TextView>(
                    R.id.missedTimeText
                )?.text = "${skipped.first().time} · 미복용"

                if (taken > 0) {

                    progress?.visibility = View.VISIBLE

                    val lastTime = list
                        .filter { it.status == "완료" }
                        .lastOrNull()
                        ?.time

                    findViewById<TextView>(
                        R.id.lastTimeText
                    )?.text = "마지막 복용 $lastTime"
                }
            }

            taken > 0 -> {

                progress?.visibility = View.VISIBLE

                val lastTime = list
                    .filter { it.status == "완료" }
                    .lastOrNull()
                    ?.time

                findViewById<TextView>(
                    R.id.lastTimeText
                )?.text = "마지막 복용 $lastTime"
            }

            else -> {
                before?.visibility = View.VISIBLE
            }
        }
    }

    // ---------------------------------------------------------
    // 일정 화면 초기화
    // ---------------------------------------------------------

    private fun clearScheduleUI() {

        showMedicineList(emptyList())
        showHospitalList(emptyList())
        updateTodayStatus(emptyList())

        updateWeeklyRateUI(
            AdherenceResult(0, 0)
        )

        updateMonthlyRateUI(
            rate = 0,
            taken = 0,
            scheduled = 0
        )
    }

    // ---------------------------------------------------------
    // 연결된 사용자가 없을 때
    // ---------------------------------------------------------

    private fun showNoPatient(
        detailMessage: String = "미연결"
    ) {

        scheduleDataListener?.remove()
        scheduleDataListener = null

        patientUid = null
        observedConnectionId = null
        activeConnectionSource = null

        findViewById<TextView>(
            R.id.userName
        )?.text = "연결된 사용자가 없습니다."

        findViewById<TextView>(
            R.id.connectionStatusText
        )?.text = "연결된 사용자 0명"

        findViewById<TextView>(
            R.id.connectionDetailText
        )?.text = detailMessage

        clearScheduleUI()

        findViewById<TextView>(
            R.id.weeklyRateText
        )?.text = "연결된 사용자 없음"

        findViewById<TextView>(
            R.id.monthlyRateText
        )?.text = "연결된 사용자 없음"

        findViewById<TextView>(
            R.id.weeklyDetailText
        )?.text = "주간 복약 정보가 없습니다."

        findViewById<TextView>(
            R.id.monthlyDetailText
        )?.text = "월간 복약 정보가 없습니다."

        findViewById<ProgressBar>(
            R.id.weeklyRateBar
        )?.apply {
            progress = 0
            progressTintList = ColorStateList.valueOf(Color.LTGRAY)
        }

        findViewById<ProgressBar>(
            R.id.monthlyRateBar
        )?.apply {
            progress = 0
            progressTintList = ColorStateList.valueOf(Color.LTGRAY)
        }

        findViewById<View>(
            R.id.beforeCard
        )?.visibility = View.VISIBLE

        findViewById<View>(
            R.id.progressCard
        )?.visibility = View.GONE

        findViewById<View>(
            R.id.missedCard
        )?.visibility = View.GONE

        findViewById<View>(
            R.id.completedCard
        )?.visibility = View.GONE

        findViewById<View>(
            R.id.emergencyText
        )?.visibility = View.GONE

        findViewById<TextView>(
            R.id.progressText
        )?.text = "0 / 0 완료"

        findViewById<ProgressBar>(
            R.id.progressBar
        )?.progress = 0
    }

    // ---------------------------------------------------------
    // 연결 정보 조회 오류
    // ---------------------------------------------------------

    private fun showConnectionError(message: String) {

        scheduleDataListener?.remove()
        scheduleDataListener = null

        patientUid = null
        observedConnectionId = null

        clearScheduleUI()

        findViewById<TextView>(
            R.id.userName
        )?.text = "연결 상태 확인 필요"

        findViewById<TextView>(
            R.id.connectionStatusText
        )?.text = "연결 정보 조회 실패"

        findViewById<TextView>(
            R.id.connectionDetailText
        )?.text = message

        showRateLoadError()

        findViewById<View>(
            R.id.beforeCard
        )?.visibility = View.GONE

        findViewById<View>(
            R.id.progressCard
        )?.visibility = View.GONE

        findViewById<View>(
            R.id.missedCard
        )?.visibility = View.GONE

        findViewById<View>(
            R.id.completedCard
        )?.visibility = View.GONE

        findViewById<View>(
            R.id.emergencyText
        )?.visibility = View.GONE
    }

    // ---------------------------------------------------------
    // 연결 해제 요청 알림 처리
    // ---------------------------------------------------------

    private fun handleDisconnectNotification(intent: Intent?) {

        if (intent == null) return

        val type = intent.getStringExtra(NOTIFICATION_TYPE)

        val source = when (type) {
            TYPE_QR_DISCONNECT_REQUEST -> CONNECTION_SOURCE_QR
            TYPE_ID_DISCONNECT_REQUEST -> CONNECTION_SOURCE_ID
            else -> return
        }

        val connectionId =
            intent.getStringExtra("connectionId")

        val requestId =
            intent.getStringExtra("requestId")

        // 알림은 실제 요청을 확인하기 위한 진입 신호일 뿐입니다.
        // 알림에 담긴 값만으로 팝업을 띄우지 않습니다.
        clearDisconnectNotificationExtras(intent)

        if (
            connectionId.isNullOrBlank() ||
            requestId.isNullOrBlank()
        ) {
            Log.w(TAG, "알림에 유효한 연결 해제 요청 정보가 없습니다.")
            return
        }

        val currentGuardianUid = auth.currentUser?.uid

        if (
            currentGuardianUid.isNullOrBlank() ||
            !isCurrentGuardian(currentGuardianUid)
        ) {
            Log.d(TAG, "보호자 로그인 확인 전이므로 알림 요청 확인을 보류합니다.")
            return
        }

        Log.d(
            TAG,
            "연결 해제 알림 수신. 최신 연결 상태를 확인합니다. source=$source"
        )

        // 실제 팝업은 아래 연결 상태 조회 결과에서만 표시됩니다.
        requestMyIdConnection(
            currentGuardianUid = currentGuardianUid,
            showErrorOnFailure = false
        )
    }

    private fun clearDisconnectNotificationExtras(intent: Intent) {

        intent.removeExtra(NOTIFICATION_TYPE)
        intent.removeExtra("connectionId")
        intent.removeExtra("requestId")
        intent.removeExtra("connection_source")
    }

    // ---------------------------------------------------------
    // 연결 해제 요청 팝업
    // ---------------------------------------------------------

    private fun showDisconnectRequestDialog(
        connectionId: String,
        requestId: String,
        source: String
    ) {

        if (isFinishing || isDestroyed) return

        if (
            source != CONNECTION_SOURCE_ID &&
            source != CONNECTION_SOURCE_QR
        ) {
            Log.e(TAG, "알 수 없는 연결 방식: $source")
            return
        }

        val handledSet =
            if (source == CONNECTION_SOURCE_ID) {
                handledIdDisconnectRequestIds
            } else {
                handledDisconnectRequestIds
            }

        val displayedSet =
            if (source == CONNECTION_SOURCE_ID) {
                displayedIdDisconnectRequestIds
            } else {
                displayedDisconnectRequestIds
            }

        if (handledSet.contains(requestId)) return

        val dialogKey = "$source|$connectionId|$requestId"

        if (activeDisconnectDialogKey == dialogKey) return
        if (!displayedSet.add(requestId)) return

        activeDisconnectDialogKey = dialogKey

        val sourceName =
            if (source == CONNECTION_SOURCE_ID) {
                "아이디 검색"
            } else {
                "QR 인증"
            }

        val dialog = AlertDialog.Builder(this)
            .setTitle("연결 해제 요청")
            .setMessage(
                "사용자가 ${sourceName} 연결 해제를 요청했습니다.\n\n" +
                        "요청을 수락하면 사용자와의 연결이 해제됩니다."
            )
            .setNegativeButton("거절", null)
            .setPositiveButton("연결 해제 수락", null)
            .create()

        dialog.setOnDismissListener {

            if (!handledSet.contains(requestId)) {
                displayedSet.remove(requestId)
            }

            if (activeDisconnectDialogKey == dialogKey) {
                activeDisconnectDialogKey = null
            }
        }

        dialog.setOnShowListener {

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                ?.apply {
                    setTextColor(Color.rgb(52, 82, 181))
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                }

            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                ?.apply {
                    setTextColor(Color.DKGRAY)
                    textSize = 15f
                }

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                ?.setOnClickListener {

                    respondToDisconnectRequest(
                        connectionId = connectionId,
                        requestId = requestId,
                        decision = "accept",
                        source = source,
                        dialog = dialog
                    )
                }

            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                ?.setOnClickListener {

                    respondToDisconnectRequest(
                        connectionId = connectionId,
                        requestId = requestId,
                        decision = "reject",
                        source = source,
                        dialog = dialog
                    )
                }
        }

        dialog.show()
    }

    // ---------------------------------------------------------
    // 아이디 연결 해제 처리 - Firestore 직접 처리
    // ---------------------------------------------------------


    private fun respondToIdDisconnectRequest(
        connectionId: String,
        requestId: String,
        decision: String,
        currentGuardianUid: String,
        dialog: AlertDialog,
        acceptButton: Button,
        rejectButton: Button
    ) {

        val connectionRef =
            db.collection("idconnections").document(connectionId)

        val connectionRequestRef =
            db.collection("connectionRequests").document(connectionId)

        db.runTransaction { transaction ->

            // 1. 기존 아이디 연결 정보 확인
            val connectionSnapshot =
                transaction.get(connectionRef)

            if (!connectionSnapshot.exists()) {
                throw IllegalStateException("아이디 연결 정보를 찾을 수 없습니다.")
            }

            if (
                connectionSnapshot.getString("source")
                    ?.lowercase(Locale.ROOT) != CONNECTION_SOURCE_ID
            ) {
                throw IllegalStateException("아이디 연결 정보가 아닙니다.")
            }

            val storedGuardianUid =
                connectionSnapshot.getString("guardianUid")

            if (storedGuardianUid != currentGuardianUid) {
                throw IllegalStateException("본인의 연결 정보가 아닙니다.")
            }

            val status =
                connectionSnapshot.getString("status")
                    ?.lowercase(Locale.ROOT)

            if (status != "disconnect_pending") {
                throw IllegalStateException("이미 처리되었거나 유효하지 않은 요청입니다.")
            }

            val storedRequestId =
                connectionSnapshot.getString("disconnectRequestId")

            if (storedRequestId != requestId) {
                throw IllegalStateException("연결 해제 요청 ID가 일치하지 않습니다.")
            }

            val requestedBy =
                connectionSnapshot.getString("disconnectRequestedBy")

            val requestedByRole =
                connectionSnapshot.getString("disconnectRequestedByRole")

            val userUid =
                connectionSnapshot.getString("userUid")
                    ?: throw IllegalStateException("사용자 UID가 없습니다.")

            if (
                requestedByRole?.equals("user", true) != true ||
                requestedBy != userUid
            ) {
                throw IllegalStateException(
                    "사용자가 요청한 연결 해제가 아닙니다."
                )
            }

            // 2. 연결 요청 문서 확인
            val connectionRequestSnapshot =
                transaction.get(connectionRequestRef)

            if (!connectionRequestSnapshot.exists()) {
                throw IllegalStateException("기존 연결 요청 정보를 찾을 수 없습니다.")
            }

            val requestUserUid =
                connectionRequestSnapshot.getString("userId")

            val requestGuardianUid =
                connectionRequestSnapshot.getString("guardianUid")

            val requestStatus =
                connectionRequestSnapshot.getString("status")
                    ?.lowercase(Locale.ROOT)

            if (
                requestUserUid != userUid ||
                requestGuardianUid != currentGuardianUid
            ) {
                throw IllegalStateException(
                    "연결 요청 정보가 현재 연결과 일치하지 않습니다."
                )
            }

            if (requestStatus != "accepted") {
                throw IllegalStateException(
                    "기존 연결 요청의 상태가 accepted가 아닙니다."
                )
            }

            // 3. QR 연결 잠금 정보 확인
            val userLockRef =
                db.collection("qrActiveLinks").document(userUid)

            val guardianLockRef =
                db.collection("qrActiveLinks").document(currentGuardianUid)

            // 모든 읽기를 쓰기 전에 수행합니다.
            val userLockSnapshot =
                transaction.get(userLockRef)

            val guardianLockSnapshot =
                transaction.get(guardianLockRef)

            // 4. 보호자가 연결 해제를 거절한 경우
            if (decision == "reject") {

                transaction.update(
                    connectionRef,
                    mapOf(
                        "status" to "accepted",
                        "disconnectRequestId" to FieldValue.delete(),
                        "disconnectRequestedBy" to FieldValue.delete(),
                        "disconnectRequestedByRole" to FieldValue.delete(),
                        "disconnectRequestedAt" to FieldValue.delete(),
                        "disconnectRespondedAt" to FieldValue.serverTimestamp(),
                        "disconnectDecision" to "reject",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )

                // 연결 요청은 계속 accepted 상태로 유지합니다.
                return@runTransaction "rejected"
            }

            if (decision != "accept") {
                throw IllegalArgumentException("잘못된 요청 처리 방식입니다.")
            }

            // 5. 연결 잠금 정보가 현재 연결과 일치하는지 확인
            if (
                userLockSnapshot.exists() &&
                userLockSnapshot.getString("connectionId") != connectionId
            ) {
                throw IllegalStateException(
                    "사용자의 연결 잠금 정보가 현재 연결과 일치하지 않습니다."
                )
            }

            if (
                guardianLockSnapshot.exists() &&
                guardianLockSnapshot.getString("connectionId") != connectionId
            ) {
                throw IllegalStateException(
                    "보호자의 연결 잠금 정보가 현재 연결과 일치하지 않습니다."
                )
            }

            // 6. idconnections 연결 해제 처리
            transaction.update(
                connectionRef,
                mapOf(
                    "status" to "disconnected",
                    "disconnectRespondedAt" to FieldValue.serverTimestamp(),
                    "disconnectDecision" to "accept",
                    "disconnectedBy" to currentGuardianUid,
                    "disconnectedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            // 7. 핵심 수정: connectionRequests 상태도 변경
            transaction.update(
                connectionRequestRef,
                mapOf(
                    "status" to "disconnected",
                    "disconnectRespondedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            // 8. 현재 연결에 해당하는 잠금 정보만 삭제
            if (userLockSnapshot.exists()) {
                transaction.delete(userLockRef)
            }

            if (guardianLockSnapshot.exists()) {
                transaction.delete(guardianLockRef)
            }

            "accepted"

        }.addOnSuccessListener { result ->

            if (
                isFinishing ||
                isDestroyed ||
                !isCurrentGuardian(currentGuardianUid)
            ) {
                dialog.dismiss()
                return@addOnSuccessListener
            }

            handledIdDisconnectRequestIds.add(requestId)
            displayedIdDisconnectRequestIds.remove(requestId)

            dialog.dismiss()

            if (result == "accepted") {

                Toast.makeText(
                    this,
                    "사용자와의 아이디 연결이 해제되었습니다.",
                    Toast.LENGTH_LONG
                ).show()

                showNoPatient(
                    "사용자와의 아이디 연결이 해제되었습니다."
                )

                mainHandler.postDelayed({

                    if (
                        !isFinishing &&
                        !isDestroyed &&
                        isCurrentGuardian(currentGuardianUid)
                    ) {
                        requestMyIdConnection(
                            currentGuardianUid,
                            false
                        )
                    }

                }, 500L)

            } else {

                Toast.makeText(
                    this,
                    "연결 해제 요청을 거절했습니다.",
                    Toast.LENGTH_LONG
                ).show()
            }

        }.addOnFailureListener { exception ->

            if (
                isFinishing ||
                isDestroyed ||
                !isCurrentGuardian(currentGuardianUid)
            ) {
                dialog.dismiss()
                return@addOnFailureListener
            }

            acceptButton.isEnabled = true
            rejectButton.isEnabled = true

            Log.e(TAG, "아이디 연결 해제 처리 실패", exception)

            Toast.makeText(
                this,
                "아이디 연결 해제 처리에 실패했습니다.\n" +
                        (exception.localizedMessage ?: ""),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // ---------------------------------------------------------
    // 연결 해제 요청 수락 및 거절
    // ---------------------------------------------------------

    private fun respondToDisconnectRequest(
        connectionId: String,
        requestId: String,
        decision: String,
        source: String,
        dialog: AlertDialog
    ) {

        val currentGuardianUid = auth.currentUser?.uid

        if (
            currentGuardianUid.isNullOrBlank() ||
            currentGuardianUid != guardianUid
        ) {
            Toast.makeText(
                this,
                "로그인 정보를 확인할 수 없습니다.",
                Toast.LENGTH_SHORT
            ).show()

            dialog.dismiss()
            return
        }

        val acceptButton =
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)

        val rejectButton =
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)

        acceptButton.isEnabled = false
        rejectButton.isEnabled = false

        if (source == CONNECTION_SOURCE_ID) {

            respondToIdDisconnectRequest(
                connectionId = connectionId,
                requestId = requestId,
                decision = decision,
                currentGuardianUid = currentGuardianUid,
                dialog = dialog,
                acceptButton = acceptButton,
                rejectButton = rejectButton
            )

            return
        }

        if (source != CONNECTION_SOURCE_QR) {

            acceptButton.isEnabled = true
            rejectButton.isEnabled = true

            Toast.makeText(
                this,
                "알 수 없는 연결 방식입니다.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        // QR 연결 해제는 기존 Worker에서 처리합니다.
        CareMateWorkerApi.respondConnectionDisconnect(
            connectionId,
            requestId,
            decision,
            object : CareMateWorkerApi.ApiCallback {

                override fun onSuccess(response: JSONObject) {

                    runOnUiThread {

                        if (
                            isFinishing ||
                            isDestroyed ||
                            auth.currentUser?.uid != currentGuardianUid
                        ) {
                            dialog.dismiss()
                            return@runOnUiThread
                        }

                        handledDisconnectRequestIds.add(requestId)
                        displayedDisconnectRequestIds.remove(requestId)

                        dialog.dismiss()

                        if (decision == "accept") {

                            Toast.makeText(
                                this@GuardianHomeActivity,
                                "사용자와의 QR 연결이 해제되었습니다.",
                                Toast.LENGTH_LONG
                            ).show()

                            showNoPatient(
                                "사용자와의 QR 연결이 해제되었습니다."
                            )

                            mainHandler.postDelayed({

                                if (
                                    !isFinishing &&
                                    !isDestroyed &&
                                    isCurrentGuardian(currentGuardianUid)
                                ) {
                                    requestMyIdConnection(
                                        currentGuardianUid,
                                        false
                                    )
                                }

                            }, 500L)

                        } else {

                            Toast.makeText(
                                this@GuardianHomeActivity,
                                "연결 해제 요청을 거절했습니다.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }

                override fun onError(message: String) {

                    runOnUiThread {

                        if (
                            isFinishing ||
                            isDestroyed ||
                            !isCurrentGuardian(currentGuardianUid)
                        ) {
                            dialog.dismiss()
                            return@runOnUiThread
                        }

                        acceptButton.isEnabled = true
                        rejectButton.isEnabled = true

                        Toast.makeText(
                            this@GuardianHomeActivity,
                            "QR 연결 해제 처리에 실패했습니다.\n$message",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        )
    }

    // ---------------------------------------------------------
    // 로그인 화면 이동
    // ---------------------------------------------------------

    private fun moveToLogin() {

        val loginIntent = Intent(
            this,
            GuardianLoginActivity::class.java
        ).apply {
            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(loginIntent)
        finish()
    }

    // ---------------------------------------------------------
    // 둥근 배경
    // ---------------------------------------------------------

    private fun roundedBackground(
        color: Int,
        radius: Int
    ): GradientDrawable {

        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }
    }

    // ---------------------------------------------------------
    // dp 변환
    // ---------------------------------------------------------

    private fun dp(value: Int): Int {
        return (
                value * resources.displayMetrics.density
                ).toInt()
    }
}
