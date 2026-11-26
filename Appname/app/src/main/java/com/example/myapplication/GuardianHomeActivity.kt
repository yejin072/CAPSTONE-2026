package com.example.myapplication

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import android.content.res.ColorStateList
import android.view.MotionEvent
import android.widget.ScrollView
import android.widget.ImageView

class GuardianHomeActivity : Activity() {

    private val auth: FirebaseAuth by lazy {
        FirebaseAuth.getInstance()
    }

    private val db: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance()
    }

    private var patientUid: String? = null
    private var guardianUid: String? = null

    private var connectionRequestListener: ListenerRegistration? = null
    private var activeRequestDialogId: String? = null

    private val handledRequestIds = mutableSetOf<String>()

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
            else (taken * 100 / scheduled)
    }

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

        setupScheduleScrolling()

        showTodayDate()
        setupLogoutButton()
        checkGuardianLogin()
    }

    private fun showTodayDate() {
        findViewById<TextView>(R.id.dateText)?.text =
            SimpleDateFormat(
                "M월 d일 EEEE",
                Locale.KOREA
            ).format(Date())
    }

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

                connectionRequestListener?.remove()
                connectionRequestListener = null

                auth.signOut()

                val intent = Intent(
                    this,
                    GuardianLoginActivity::class.java
                ).apply {
                    flags =
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TASK
                }

                startActivity(intent)
                finish()
            }
            .show()
    }

    // 보호자 로그인 및 연결 요청 감지
    private fun checkGuardianLogin() {

        val guardian = auth.currentUser

        if (guardian == null) {
            moveToLogin()
            return
        }

        guardianUid = guardian.uid

        connectionRequestListener?.remove()

        connectionRequestListener =
            db.collection("connectionRequests")
                .whereEqualTo("guardianUid", guardian.uid)
                .addSnapshotListener { snapshots, exception ->

                    if (
                        auth.currentUser?.uid != guardian.uid ||
                        guardianUid != guardian.uid
                    ) {
                        return@addSnapshotListener
                    }

                    if (exception != null) {
                        Log.e(
                            "GuardianHome",
                            "연결 요청 실시간 조회 실패",
                            exception
                        )

                        Toast.makeText(
                            this,
                            "연결 정보를 불러오지 못했습니다.",
                            Toast.LENGTH_SHORT
                        ).show()

                        return@addSnapshotListener
                    }

                    if (snapshots == null) return@addSnapshotListener

                    val requests = snapshots.documents

                    val acceptedRequest = requests.firstOrNull {
                        it.getString("status") == "accepted"
                    }

                    if (acceptedRequest != null) {

                        val connectedPatientUid =
                            acceptedRequest.getString("userId")

                        if (!connectedPatientUid.isNullOrBlank()) {

                            if (patientUid != connectedPatientUid) {

                                patientUid = connectedPatientUid

                                findViewById<TextView>(
                                    R.id.connectionStatusText
                                )?.text = "사용자와 연결되었습니다."

                                findViewById<TextView>(
                                    R.id.connectionDetailText
                                )?.text = "연동 중"

                                val connectedPatientName =
                                    acceptedRequest.getString("userName")
                                        ?.takeIf { it.isNotBlank() }
                                        ?: "사용자"

                                loadPatientInfo(
                                    connectedPatientUid,
                                    connectedPatientName
                                )

                                loadTodayMedicines(connectedPatientUid)
                                loadHospitalVisits(connectedPatientUid)
                                loadMonthlyRate(connectedPatientUid)
                                loadWeeklyRate(connectedPatientUid)
                            }

                        } else {
                            showNoPatient()
                        }

                    } else {
                        showNoPatient()
                    }

                    val pendingRequest = requests.firstOrNull {
                        it.getString("status") == "pending" &&
                                !handledRequestIds.contains(it.id)
                    }

                    if (pendingRequest != null) {
                        showConnectionRequestDialog(pendingRequest)
                    }
                }
    }

    // 새 연결 요청 팝업
    private fun showConnectionRequestDialog(
        request: DocumentSnapshot
    ) {
        val requestId = request.id

        if (activeRequestDialogId == requestId) return
        if (isFinishing || isDestroyed) return

        val patientName = request.getString("userName") ?: "사용자"

        activeRequestDialogId = requestId

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(20))
            setBackgroundColor(Color.WHITE)
        }

        val iconView = TextView(this).apply {
            text = "＋"
            textSize = 34f
            setTextColor(Color.rgb(52, 82, 181))
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)

            background = GradientDrawable().apply {
                setColor(Color.rgb(238, 241, 252))
                shape = GradientDrawable.OVAL
            }
        }

        val iconParams = LinearLayout.LayoutParams(
            dp(64),
            dp(64)
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(14)
        }

        root.addView(iconView, iconParams)

        val title = TextView(this).apply {
            text = "새로운 연결 요청"
            textSize = 21f
            setTextColor(Color.rgb(34, 34, 34))
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        }

        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "CARE MATE · 보호자 연결"
            textSize = 12f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(20))
        }

        root.addView(subtitle)

        val divider = View(this).apply {
            setBackgroundColor(Color.rgb(232, 232, 232))
        }

        root.addView(
            divider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1)
            )
        )

        val nameText = TextView(this).apply {
            text = "${patientName}님"
            textSize = 20f
            setTextColor(Color.rgb(34, 34, 34))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(6))
        }

        root.addView(nameText)

        val description = TextView(this).apply {
            text = "사용자 계정에서 보호자 연결을 요청했어요."
            textSize = 14f
            setTextColor(Color.rgb(100, 100, 100))
        }

        root.addView(description)

        val infoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))

            background = GradientDrawable().apply {
                setColor(Color.rgb(247, 248, 252))
                cornerRadius = dp(14).toFloat()
            }
        }

        val infoItems = listOf(
            "💊" to "복약 일정 및 복약 현황",
            "📊" to "복약 이행률 및 통계",
            "🏥" to "병원 방문 일정"
        )

        infoItems.forEach { (emoji, message) ->

            val item = TextView(this).apply {
                text = "$emoji   $message"
                textSize = 14f
                setTextColor(Color.rgb(51, 51, 51))
                setPadding(0, dp(7), 0, dp(7))
            }

            infoCard.addView(item)
        }

        val cardParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(18)
            bottomMargin = dp(14)
        }

        root.addView(infoCard, cardParams)

        val dialog = AlertDialog.Builder(this)
            .setView(root)
            .setNegativeButton("거절", null)
            .setPositiveButton("수락하기", null)
            .create()

        dialog.setOnCancelListener {
            activeRequestDialogId = null
        }

        dialog.setOnDismissListener {
            activeRequestDialogId = null
        }

        dialog.setOnShowListener {

            dialog.window?.setBackgroundDrawable(
                GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(24).toFloat()
                }
            )

            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
                setTextColor(Color.rgb(90, 90, 90))
                textSize = 15f
            }

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                setTextColor(Color.rgb(52, 82, 181))
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            }

            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                ?.setOnClickListener {
                    respondToConnectionRequest(
                        request,
                        false,
                        dialog
                    )
                }

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                ?.setOnClickListener {
                    respondToConnectionRequest(
                        request,
                        true,
                        dialog
                    )
                }
        }

        dialog.show()

        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.88).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT
        )
    }

    // 연결 요청 수락 또는 거절
    private fun respondToConnectionRequest(
        request: DocumentSnapshot,
        accepted: Boolean,
        dialog: AlertDialog
    ) {

        val currentGuardianUid = auth.currentUser?.uid

        if (
            currentGuardianUid == null ||
            currentGuardianUid != guardianUid
        ) {
            Toast.makeText(
                this,
                "로그인 정보를 확인할 수 없습니다.",
                Toast.LENGTH_SHORT
            ).show()

            dialog.dismiss()
            activeRequestDialogId = null
            return
        }

        val requestId = request.id
        val newStatus = if (accepted) "accepted" else "rejected"

        val acceptButton =
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)

        val rejectButton =
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)

        acceptButton.isEnabled = false
        rejectButton.isEnabled = false

        request.reference
            .update("status", newStatus)
            .addOnSuccessListener {

                if (auth.currentUser?.uid != currentGuardianUid) {
                    dialog.dismiss()
                    activeRequestDialogId = null
                    return@addOnSuccessListener
                }

                handledRequestIds.add(requestId)

                dialog.dismiss()
                activeRequestDialogId = null

                if (accepted) {
                    Toast.makeText(
                        this,
                        "사용자 연결 요청을 수락했습니다.",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this,
                        "연결 요청을 거절했습니다.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .addOnFailureListener { exception ->

                Log.e(
                    "GuardianHome",
                    "연결 요청 처리 실패",
                    exception
                )

                acceptButton.isEnabled = true
                rejectButton.isEnabled = true

                Toast.makeText(
                    this,
                    "요청 처리에 실패했습니다. 다시 시도해 주세요.",
                    Toast.LENGTH_SHORT
                ).show()
            }
    }

    override fun onDestroy() {
        connectionRequestListener?.remove()
        connectionRequestListener = null
        super.onDestroy()
    }

    private fun isCurrentPatient(uid: String): Boolean {
        return patientUid == uid &&
                guardianUid == auth.currentUser?.uid
    }

    // 연결된 사용자 정보
    private fun loadPatientInfo(
        uid: String,
        patientName: String
    ) {
        if (!isCurrentPatient(uid)) return

        findViewById<TextView>(R.id.userName)?.text =
            "${patientName}님 보호자"
    }

    // 오늘의 복약 데이터
    private fun loadTodayMedicines(uid: String) {
        val today = dateFormat.format(Date())

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", uid)
            .get()
            .addOnSuccessListener { documents ->

                if (!isCurrentPatient(uid)) return@addOnSuccessListener

                val medicineList = mutableListOf<Medicine>()

                for (document in documents) {

                    val type = document.getString("type")
                        ?.trim()
                        ?.lowercase(Locale.ROOT)

                    if (type != "medicine" && type != "약") {
                        continue
                    }

                    val scheduleDates =
                        document.get("scheduleDates") as? List<*>

                    val isScheduledToday =
                        if (!scheduleDates.isNullOrEmpty()) {
                            scheduleDates.any {
                                normalizeDate(it?.toString()) == today
                            }
                        } else {
                            isDateInRange(
                                document.getString("startDate")
                                    ?: document.getString("scheduleDate"),
                                document.getString("endDate"),
                                today
                            )
                        }

                    if (!isScheduledToday) continue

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

                        medicineList.add(
                            Medicine(
                                name = medicineName,
                                time = changedTime,
                                status = displayStatus
                            )
                        )
                    }
                }

                medicineList.sortBy {
                    parseTimeForSort(it.time)
                }

                showMedicineList(medicineList)
                updateTodayStatus(medicineList)
            }
            .addOnFailureListener {

                if (!isCurrentPatient(uid)) return@addOnFailureListener

                Toast.makeText(
                    this,
                    "복약 정보를 불러오지 못했습니다.",
                    Toast.LENGTH_SHORT
                ).show()

                showMedicineList(emptyList())
                updateTodayStatus(emptyList())
            }
    }

    // 병원 방문 일정 조회
    private fun loadHospitalVisits(uid: String) {
        val today = dateFormat.format(Date())

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", uid)
            .get()
            .addOnSuccessListener { documents ->

                if (!isCurrentPatient(uid)) return@addOnSuccessListener

                val visits = mutableListOf<HospitalVisit>()

                for (document in documents) {

                    val type = document.getString("type")
                        ?.trim()
                        ?.lowercase(Locale.ROOT)

                    if (
                        type != "hospital" &&
                        type != "병원" &&
                        type != "hospitalvisit"
                    ) {
                        continue
                    }

                    val scheduleDates =
                        document.get("scheduleDates") as? List<*>

                    val visitDates = if (!scheduleDates.isNullOrEmpty()) {
                        scheduleDates.mapNotNull {
                            normalizeDate(it?.toString())
                        }
                    } else {
                        listOfNotNull(
                            normalizeDate(
                                document.getString("scheduleDate")
                                    ?: document.getString("startDate")
                            )
                        )
                    }

                    val futureDates = visitDates
                        .filter { it >= today }
                        .distinct()

                    if (futureDates.isEmpty()) continue

                    val visitName =
                        document.getString("title") ?: "병원 방문"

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
                }

                val sortedVisits = visits.sortedWith(
                    compareBy<HospitalVisit> { it.date }
                        .thenBy { parseTimeForSort(it.time) }
                )

                showHospitalList(sortedVisits)
            }
            .addOnFailureListener {

                if (!isCurrentPatient(uid)) return@addOnFailureListener

                Toast.makeText(
                    this,
                    "병원 방문 일정을 불러오지 못했습니다.",
                    Toast.LENGTH_SHORT
                ).show()

                showHospitalList(emptyList())
            }
    }

    // 복약 일정의 알람 시간 가져오기
    private fun getAlarmTimes(
        document: DocumentSnapshot
    ): List<String> {

        return (
                document.get("alarms") as? List<*>
                )
            ?.mapNotNull { it?.toString() }
            ?.filter { it.isNotBlank() }
            ?: listOfNotNull(
                document.getString("scheduleTime")
                    ?.takeIf { it.isNotBlank() }
            )
    }

    // 복약 상태 문자열 변환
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

    // 복약 및 내원 일정 내부 스크롤 설정
    private fun setupScheduleScrolling() {

        val scrollViews = listOf(
            findViewById<ScrollView>(R.id.medicineScrollView),
            findViewById<ScrollView>(R.id.hospitalScrollView)
        )

        scrollViews.forEach { scrollView ->

            scrollView?.setOnTouchListener { view, event ->

                when (event.action) {

                    MotionEvent.ACTION_DOWN,
                    MotionEvent.ACTION_MOVE -> {
                        // 바깥쪽 ScrollView가 터치 이벤트를 가져가지 않도록 설정
                        view.parent.requestDisallowInterceptTouchEvent(true)
                    }

                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL -> {
                        // 터치가 끝나면 부모 스크롤 허용
                        view.parent.requestDisallowInterceptTouchEvent(false)
                    }
                }

                // ScrollView 자체의 스크롤 동작은 유지
                false
            }
        }
    }

    private fun normalizeDate(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return value.trim().take(10)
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

    // 날짜별 일정 존재 여부
    private fun isScheduledOnDate(
        document: DocumentSnapshot,
        targetDate: String
    ): Boolean {

        val scheduleDates =
            document.get("scheduleDates") as? List<*>

        if (!scheduleDates.isNullOrEmpty()) {
            return scheduleDates.any {
                normalizeDate(it?.toString()) == targetDate
            }
        }

        return isDateInRange(
            document.getString("startDate")
                ?: document.getString("scheduleDate"),
            document.getString("endDate"),
            targetDate
        )
    }

    // 이번 주 월요일 날짜 구하기
    private fun getMondayOfThisWeek(): String {
        val calendar = Calendar.getInstance()

        val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)
        val diff = (dayOfWeek + 5) % 7

        calendar.add(Calendar.DAY_OF_MONTH, -diff)

        return dateFormat.format(calendar.time)
    }

    // 이번 주 복약 이행률 계산
    private fun loadWeeklyRate(uid: String) {

        val monday = getMondayOfThisWeek()
        val today = dateFormat.format(Date())

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", uid)
            .get()
            .addOnSuccessListener { documents ->

                if (!isCurrentPatient(uid)) return@addOnSuccessListener

                var totalScheduled = 0
                var totalTaken = 0

                val calendar = Calendar.getInstance()
                calendar.time = dateFormat.parse(monday) ?: Date()

                while (dateFormat.format(calendar.time) <= today) {

                    val targetDate = dateFormat.format(calendar.time)

                    for (document in documents) {

                        val type = document.getString("type")
                            ?.trim()
                            ?.lowercase(Locale.ROOT)

                        if (type != "medicine" && type != "약") {
                            continue
                        }

                        if (!isScheduledOnDate(document, targetDate)) {
                            continue
                        }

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

                            if (
                                alarmTime in dayDeleted ||
                                changedTime in dayDeleted
                            ) {
                                continue
                            }

                            val status = (
                                    dayStatus?.get(alarmTime)?.toString()
                                        ?: "EXPECTED"
                                    ).uppercase(Locale.ROOT)

                            // 삭제 및 지연 상태는 이행률 계산에서 제외
                            if (
                                status == "DELETED" ||
                                status == "DELAYED"
                            ) {
                                continue
                            }

                            totalScheduled++

                            if (
                                status == "COMPLETED" ||
                                status == "COMPLETE" ||
                                status == "TAKEN" ||
                                status == "DONE"
                            ) {
                                totalTaken++
                            }
                        }
                    }

                    calendar.add(Calendar.DAY_OF_MONTH, 1)
                }

                val result = AdherenceResult(
                    taken = totalTaken,
                    scheduled = totalScheduled
                )

                updateWeeklyRateUI(result)
            }
            .addOnFailureListener {

                if (!isCurrentPatient(uid)) return@addOnFailureListener

                findViewById<TextView>(
                    R.id.weeklyRateText
                )?.text = "조회 실패"

                findViewById<ProgressBar>(
                    R.id.weeklyRateBar
                )?.progress = 0
            }
    }


    // 이번 달 복약 이행률 및 복용 횟수 조회
    private fun loadMonthlyRate(uid: String) {

        db.collection("medicationrates")
            .document(uid)
            .get()
            .addOnSuccessListener { document ->

                if (!isCurrentPatient(uid)) return@addOnSuccessListener

                if (!document.exists()) {
                    updateMonthlyRateUI(0, 0, 0)
                    return@addOnSuccessListener
                }

                // 이번 달 복용 완료 횟수
                val taken = (document.get("monthlyTaken") as? Number)
                    ?.toInt() ?: 0

                // 이번 달 복약 예정 횟수
                val scheduled = (document.get("monthlyScheduled") as? Number)
                    ?.toInt() ?: 0

                // 저장된 월간 이행률
                val savedRate = document.get("monthlyRate")

                val rate = when (savedRate) {
                    is Number -> savedRate.toDouble()

                    is String -> savedRate
                        .replace("%", "")
                        .trim()
                        .toDoubleOrNull()

                    else -> null
                }

                // 저장된 이행률이 없으면 복용 횟수로 직접 계산
                val rateValue = if (rate != null) {
                    rate.toInt().coerceIn(0, 100)
                } else if (scheduled > 0) {
                    (taken * 100.0 / scheduled)
                        .toInt()
                        .coerceIn(0, 100)
                } else {
                    0
                }

                updateMonthlyRateUI(
                    rate = rateValue,
                    taken = taken,
                    scheduled = scheduled
                )
            }
            .addOnFailureListener { exception ->

                if (!isCurrentPatient(uid)) return@addOnFailureListener

                Log.e(
                    "GuardianHome",
                    "월간 복약 이행률 조회 실패",
                    exception
                )

                findViewById<TextView>(
                    R.id.monthlyRateText
                )?.text = "조회 실패"

                findViewById<ProgressBar>(
                    R.id.monthlyRateBar
                )?.progress = 0

                findViewById<TextView>(
                    R.id.monthlyDetailText
                )?.text = "월간 복약 정보를 불러오지 못했습니다."
            }
    }

    // 이행률에 따른 색상 결정
    private fun getAdherenceColor(rate: Int): Int {
        return when {
            rate >= 90 -> Color.parseColor("#219653") // 초록
            rate >= 70 -> Color.parseColor("#E0A126") // 노랑
            rate >= 50 -> Color.parseColor("#E67E22") // 주황
            else -> Color.parseColor("#D64545")       // 빨강
        }
    }

    // 그래프와 퍼센트 글자에 동일한 색상 적용
    private fun applyAdherenceColor(
        rateText: TextView?,
        rateBar: ProgressBar?,
        rate: Int
    ) {
        val color = getAdherenceColor(rate)

        rateText?.setTextColor(color)
        rateBar?.progressTintList = ColorStateList.valueOf(color)
    }

    // 주간 그래프 표시
    private fun updateWeeklyRateUI(result: AdherenceResult) {

        val rateText = findViewById<TextView>(
            R.id.weeklyRateText
        )

        val rateBar = findViewById<ProgressBar>(
            R.id.weeklyRateBar
        )

        val detailText = findViewById<TextView>(
            R.id.weeklyDetailText
        )

        if (result.scheduled == 0) {
            rateText?.text = "기록 없음"
            rateText?.setTextColor(Color.GRAY)

            rateBar?.progress = 0
            rateBar?.progressTintList =
                ColorStateList.valueOf(Color.LTGRAY)

            detailText?.text = "이번 주 복약 기록이 없습니다."
            return
        }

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


    // 월간 복약 이행률 및 복용 횟수 표시
    private fun updateMonthlyRateUI(
        rate: Int,
        taken: Int,
        scheduled: Int
    ) {
        val rateText = findViewById<TextView>(
            R.id.monthlyRateText
        )

        val rateBar = findViewById<ProgressBar>(
            R.id.monthlyRateBar
        )

        val detailText = findViewById<TextView>(
            R.id.monthlyDetailText
        )

        // 복약 기록이 없는 경우
        if (scheduled <= 0) {
            rateText?.text = "기록 없음"
            rateText?.setTextColor(Color.GRAY)

            rateBar?.progress = 0
            rateBar?.progressTintList =
                ColorStateList.valueOf(Color.LTGRAY)

            detailText?.text = "이번 달 복약 기록이 없습니다."
            return
        }

        // 이행률 표시
        val safeRate = rate.coerceIn(0, 100)

        rateText?.text = "${safeRate}%"
        rateBar?.progress = safeRate

        applyAdherenceColor(
            rateText,
            rateBar,
            safeRate
        )

        // 이번 달 복용 횟수 표시
        detailText?.text =
            "${taken} / ${scheduled}회 복용 완료"
    }

    // 시간 정렬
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

    // 복약 목록 표시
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

    // 병원 방문 일정 표시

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

        list.forEachIndexed { index, visit ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = roundedBackground(Color.WHITE, 14)
            }

            // 병원명
            val name = TextView(this).apply {
                text = visit.name
                textSize = 15f
                setTextColor(Color.rgb(52, 82, 181))
                setTypeface(null, Typeface.BOLD)
            }

            // 날짜 + 시간 한 줄
            val dateTimeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, 0)
            }

            // 달력 아이콘
            val calendarIcon = ImageView(this).apply {
                setImageResource(R.drawable.ic_calendar)
                imageTintList = ColorStateList.valueOf(
                    Color.rgb(52, 82, 181)
                )
                contentDescription = "내원 날짜"
                scaleType = ImageView.ScaleType.FIT_CENTER
            }

            // 날짜와 시간
            val dateTimeText = TextView(this).apply {
                text = "${formatHospitalDate(visit.date)} ${visit.time}"
                textSize = 12f
                setTextColor(Color.rgb(96, 125, 139))
                setPadding(dp(6), 0, 0, 0)
                maxLines = 1
            }

            dateTimeRow.addView(
                calendarIcon,
                LinearLayout.LayoutParams(
                    dp(16),
                    dp(16)
                )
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

    // 병원 방문 날짜 표시용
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

    // 오늘 복약 진행 상태
    private fun updateTodayStatus(list: List<Medicine>) {

        val before = findViewById<View>(R.id.beforeCard)
        val progress = findViewById<View>(R.id.progressCard)
        val missed = findViewById<View>(R.id.missedCard)
        val completed = findViewById<View>(R.id.completedCard)
        val emergency = findViewById<View>(R.id.emergencyText)

        before.visibility = View.GONE
        progress.visibility = View.GONE
        missed.visibility = View.GONE
        completed.visibility = View.GONE
        emergency.visibility = View.GONE

        val total = list.size
        val taken = list.count { it.status == "완료" }
        val skipped = list.filter { it.status == "미복용" }

        if (total == 0) {
            before.visibility = View.VISIBLE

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
                completed.visibility = View.VISIBLE

                val lastTime = list
                    .filter { it.status == "완료" }
                    .lastOrNull()
                    ?.time

                findViewById<TextView>(
                    R.id.completedTimeText
                )?.text = "마지막 복용 시간 ${lastTime ?: "-"}"
            }

            skipped.isNotEmpty() -> {
                missed.visibility = View.VISIBLE
                emergency.visibility = View.VISIBLE

                findViewById<TextView>(
                    R.id.missedMedicineText
                )?.text = skipped.first().name

                findViewById<TextView>(
                    R.id.missedTimeText
                )?.text = "${skipped.first().time} · 미복용"

                if (taken > 0) {
                    progress.visibility = View.VISIBLE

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
                progress.visibility = View.VISIBLE

                val lastTime = list
                    .filter { it.status == "완료" }
                    .lastOrNull()
                    ?.time

                findViewById<TextView>(
                    R.id.lastTimeText
                )?.text = "마지막 복용 $lastTime"
            }

            else -> {
                before.visibility = View.VISIBLE
            }
        }
    }

    // 연결된 사용자가 없을 때
    private fun showNoPatient() {

        patientUid = null

        findViewById<TextView>(
            R.id.userName
        )?.text = "연결된 사용자가 없습니다."

        findViewById<TextView>(
            R.id.connectionStatusText
        )?.text = "연결된 사용자 0명"

        findViewById<TextView>(
            R.id.connectionDetailText
        )?.text = "미연결"

        findViewById<LinearLayout>(
            R.id.medicineList
        )?.removeAllViews()

        findViewById<LinearLayout>(
            R.id.hospitalList
        )?.removeAllViews()

        findViewById<TextView>(
            R.id.weeklyRateText
        )?.text = "연결된 사용자 없음"

        findViewById<TextView>(
            R.id.monthlyRateText
        )?.text = "연결된 사용자 없음"

        findViewById<TextView>(
            R.id.weeklyDetailText
        )?.text = ""

        findViewById<TextView>(
            R.id.monthlyDetailText
        )?.text = ""

        findViewById<ProgressBar>(
            R.id.weeklyRateBar
        )?.apply {
            progress = 0
            progressTintList = ColorStateList.valueOf(Color.LTGRAY)
        }

        findViewById<TextView>(
            R.id.weeklyDetailText
        )?.text = "주간 복약 정보를 불러오지 못했습니다."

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

    private fun moveToLogin() {
        val intent = Intent(
            this,
            GuardianLoginActivity::class.java
        ).apply {
            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    private fun roundedBackground(
        color: Int,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
