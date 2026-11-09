package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Calendar

// 문서 ID를 함께 보관하는 데이터 클래스
data class ScheduleItemWithId(
    val documentId: String,
    val year: Int,
    val month: Int,
    val day: Int,
    val title: String,
    val time: String,
    val type: String
)

class ScheduleActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth

    private lateinit var monthYearText: TextView
    private lateinit var calendarGrid: LinearLayout
    private lateinit var weekdayHeader: LinearLayout
    private lateinit var scheduleListContainer: LinearLayout

    private var currentYear = 0
    private var currentMonth = 0
    private var selectedYear = 0
    private var selectedMonth = 0
    private var selectedDay = 0

    private val allSchedules = mutableListOf<ScheduleItemWithId>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_schedule)

        auth = FirebaseAuth.getInstance()

        // 로그인 여부 확인
        if (auth.currentUser == null) {
            moveToLogin()
            return
        }

        try {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(android.R.id.content)
            ) { v, insets ->

                val systemBars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                )

                v.setPadding(0, systemBars.top, 0, 0)

                insets
            }

            window.statusBarColor =
                android.graphics.Color.parseColor("#3D4B8C")

            monthYearText = findViewById(R.id.monthYearText)
            calendarGrid = findViewById(R.id.calendarGrid)
            weekdayHeader = findViewById(R.id.weekdayHeader)
            scheduleListContainer = findViewById(R.id.scheduleListContainer)

            val today = Calendar.getInstance()

            currentYear = today.get(Calendar.YEAR)
            currentMonth = today.get(Calendar.MONTH) + 1

            selectedYear = currentYear
            selectedMonth = currentMonth
            selectedDay = today.get(Calendar.DAY_OF_MONTH)

            findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
                finish()
            }

            findViewById<TextView>(R.id.btnPrevMonth).setOnClickListener {
                moveMonth(-1)
            }

            findViewById<TextView>(R.id.btnNextMonth).setOnClickListener {
                moveMonth(1)
            }

            // 일정 추가
            findViewById<TextView>(R.id.btnAddSchedule).setOnClickListener {

                if (auth.currentUser == null) {
                    moveToLogin()
                    return@setOnClickListener
                }

                startActivity(
                    Intent(this, ScheduleAddActivity::class.java)
                )
            }

            // 홈 탭
            findViewById<LinearLayout>(R.id.tabHome).setOnClickListener {
                startActivity(Intent(this, HomeActivity::class.java))
                finish()
            }

            // 녹음 탭
            findViewById<LinearLayout>(R.id.tabRecord).setOnClickListener {
                startActivity(
                    Intent(this, ConsultationRecordActivity::class.java)
                )
            }

            // 내 정보 탭
            findViewById<LinearLayout>(R.id.tabMyInfo).setOnClickListener {
                startActivity(
                    Intent(this, MyInfoActivity::class.java)
                )
            }

            setupWeekdayHeader()

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onResume() {
        super.onResume()

        if (!::auth.isInitialized || auth.currentUser == null) {
            moveToLogin()
            return
        }

        loadSchedulesFromFirestore()
    }

    // 현재 계정과 작업 시작 당시 계정이 같은지 확인
    private fun isSameUser(userId: String): Boolean {
        return auth.currentUser?.uid == userId
    }

    // 로그인 화면으로 이동
    private fun moveToLogin() {

        val intent = Intent(this, LoginActivity::class.java).apply {
            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    // 계정이 변경되었을 경우 처리
    private fun handleAccountChanged() {

        Toast.makeText(
            this,
            "로그인 계정이 변경되었습니다. 다시 로그인해 주세요.",
            Toast.LENGTH_SHORT
        ).show()

        moveToLogin()
    }

    // Firestore에서 현재 로그인한 사용자의 일정만 불러오기
    private fun loadSchedulesFromFirestore() {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid
        val db = FirebaseFirestore.getInstance()

        // 현재 연결된 Firebase 프로젝트와 로그인 계정 확인
        android.util.Log.d(
            "FIREBASE_CHECK",
            "Project ID: ${com.google.firebase.FirebaseApp.getInstance().options.projectId}"
        )
        android.util.Log.d("FIREBASE_CHECK", "Current UID: $userId")

        db.collection("medicationsSchedules")
            .get()
            .addOnSuccessListener { documents ->

                android.util.Log.d(
                    "FIREBASE_CHECK",
                    "전체 문서 개수: ${documents.size()}"
                )

                for (document in documents) {

                    android.util.Log.d(
                        "FIREBASE_CHECK",
                        """
                        문서 ID: ${document.id}
                        문서 userId: ${document.getString("userId")}
                        제목: ${document.get("title")}
                        startDate: ${document.get("startDate")}
                        startDate 자료형: ${document.get("startDate")?.javaClass?.simpleName}
                        endDate: ${document.get("endDate")}
                        type: ${document.get("type")}
                        """.trimIndent()
                    )
                }

                // 현재 계정의 데이터만 필터링
                val myDocuments = documents.filter {
                    it.getString("userId") == userId
                }

                // 계정 변경 확인
                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@addOnSuccessListener
                }

                allSchedules.clear()

                for (document in myDocuments) {

                    val title = document.getString("title") ?: "제목 없음"
                    val type = document.getString("type") ?: "hospital"

                    val startDate = document.getString("startDate") ?: ""
                    val endDate = document.getString("endDate")
                        ?.takeIf { it.isNotEmpty() }
                        ?: startDate

                    val alarms = (document.get("alarms") as? List<*>)
                        ?.filterIsInstance<String>()

                    val time = if (!alarms.isNullOrEmpty()) {
                        alarms.joinToString(", ")
                    } else {
                        document.getString("scheduleTime") ?: "시간 미정"
                    }

                    if (startDate.isNotEmpty()) {
                        addScheduleRange(
                            document.id,
                            startDate,
                            endDate,
                            title,
                            time,
                            type
                        )
                    }
                }

                renderCalendar()
                renderScheduleList()
            }
            .addOnFailureListener { e ->
                android.util.Log.e(
                    "FIREBASE_CHECK",
                    "Firestore 조회 실패",
                    e
                )

                Toast.makeText(
                    this,
                    "Firestore 조회 실패: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    // 일정의 시작일부터 종료일까지 달력에 표시
    private fun addScheduleRange(
        docId: String,
        startDateStr: String,
        endDateStr: String,
        title: String,
        time: String,
        type: String
    ) {

        try {

            val startParts = startDateStr.split("-")
            val endParts = endDateStr.split("-")

            if (startParts.size >= 3 && endParts.size >= 3) {

                val startCal = Calendar.getInstance().apply {
                    set(
                        startParts[0].toInt(),
                        startParts[1].toInt() - 1,
                        startParts[2].toInt()
                    )
                }

                val endCal = Calendar.getInstance().apply {
                    set(
                        endParts[0].toInt(),
                        endParts[1].toInt() - 1,
                        endParts[2].toInt()
                    )
                }

                while (!startCal.after(endCal)) {

                    val y = startCal.get(Calendar.YEAR)
                    val m = startCal.get(Calendar.MONTH) + 1
                    val d = startCal.get(Calendar.DAY_OF_MONTH)

                    allSchedules.add(
                        ScheduleItemWithId(
                            docId,
                            y,
                            m,
                            d,
                            title,
                            time,
                            type
                        )
                    )

                    startCal.add(Calendar.DATE, 1)
                }
            }

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // 요일 표시
    private fun setupWeekdayHeader() {

        val weekdays = listOf("일", "월", "화", "수", "목", "금", "토")

        for (day in weekdays) {

            val textView = TextView(this)

            textView.text = day
            textView.textSize = 13f

            textView.setTextColor(
                if (day == "일") {
                    android.graphics.Color.parseColor("#E53935")
                } else {
                    android.graphics.Color.parseColor("#888888")
                }
            )

            textView.gravity = android.view.Gravity.CENTER

            textView.layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )

            weekdayHeader.addView(textView)
        }
    }

    // 이전 달 / 다음 달 이동
    private fun moveMonth(offset: Int) {

        currentMonth += offset

        if (currentMonth > 12) {

            currentMonth = 1
            currentYear++

        } else if (currentMonth < 1) {

            currentMonth = 12
            currentYear--
        }

        renderCalendar()
        renderScheduleList()
    }

    // 달력 표시
    private fun renderCalendar() {

        calendarGrid.removeAllViews()

        monthYearText.text =
            String.format("%d.%02d", currentYear, currentMonth)

        val calendar = Calendar.getInstance()

        calendar.set(currentYear, currentMonth - 1, 1)

        val firstDayOfWeek =
            calendar.get(Calendar.DAY_OF_WEEK) - 1

        val daysInMonth =
            calendar.getActualMaximum(Calendar.DAY_OF_MONTH)

        var dayCounter = 1
        var isFirstWeek = true

        for (week in 0 until 6) {

            if (dayCounter > daysInMonth) break

            val weekRow = LinearLayout(this)

            weekRow.orientation = LinearLayout.HORIZONTAL

            weekRow.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            for (weekday in 0 until 7) {

                if (isFirstWeek && weekday < firstDayOfWeek) {

                    val emptyView = View(this)

                    emptyView.layoutParams =
                        LinearLayout.LayoutParams(
                            0,
                            52.dpToPx(),
                            1f
                        )

                    weekRow.addView(emptyView)

                } else if (dayCounter <= daysInMonth) {

                    val dayView = LayoutInflater.from(this)
                        .inflate(
                            R.layout.item_calendar_day,
                            weekRow,
                            false
                        )

                    val dayNumberText =
                        dayView.findViewById<TextView>(
                            R.id.dayNumberText
                        )

                    val dotContainer =
                        dayView.findViewById<LinearLayout>(
                            R.id.dotContainer
                        )

                    val thisDay = dayCounter

                    dayNumberText.text = thisDay.toString()

                    val isSelected =
                        currentYear == selectedYear &&
                                currentMonth == selectedMonth &&
                                thisDay == selectedDay

                    if (isSelected) {

                        dayNumberText.background =
                            androidx.core.content.ContextCompat.getDrawable(
                                this,
                                R.drawable.circle_number_bg
                            )

                        dayNumberText.setTextColor(
                            android.graphics.Color.WHITE
                        )

                    } else {

                        dayNumberText.background = null

                        dayNumberText.setTextColor(
                            android.graphics.Color.parseColor("#1A1A1A")
                        )
                    }

                    // 선택한 날짜의 일정만 점으로 표시
                    val schedulesForDay = allSchedules.filter {

                        it.year == currentYear &&
                                it.month == currentMonth &&
                                it.day == thisDay
                    }

                    dotContainer.removeAllViews()

                    for (schedule in schedulesForDay) {

                        val dot = View(this)

                        val dotSize = 6.dpToPx()

                        val params =
                            LinearLayout.LayoutParams(
                                dotSize,
                                dotSize
                            )

                        params.marginEnd = 2.dpToPx()

                        dot.layoutParams = params

                        dot.background =
                            androidx.core.content.ContextCompat.getDrawable(
                                this,
                                if (schedule.type == "hospital") {
                                    R.drawable.circle_number_bg
                                } else {
                                    R.drawable.circle_mic_done_bg
                                }
                            )

                        dotContainer.addView(dot)
                    }

                    dayView.setOnClickListener {

                        selectedYear = currentYear
                        selectedMonth = currentMonth
                        selectedDay = thisDay

                        renderCalendar()
                        renderScheduleList()
                    }

                    weekRow.addView(dayView)

                    dayCounter++

                } else {

                    val emptyView = View(this)

                    emptyView.layoutParams =
                        LinearLayout.LayoutParams(
                            0,
                            52.dpToPx(),
                            1f
                        )

                    weekRow.addView(emptyView)
                }
            }

            calendarGrid.addView(weekRow)

            isFirstWeek = false
        }
    }

    // 선택한 날짜의 일정 목록 표시
    private fun renderScheduleList() {

        scheduleListContainer.removeAllViews()

        val schedulesForSelectedDay = allSchedules.filter {

            it.year == selectedYear &&
                    it.month == selectedMonth &&
                    it.day == selectedDay
        }

        for (schedule in schedulesForSelectedDay) {

            if (
                schedule.type == "medicine" &&
                schedule.time.contains(",")
            ) {

                val alarmTimes =
                    schedule.time.split(",").map { it.trim() }

                for (alarmTime in alarmTimes) {

                    val cardView = LayoutInflater.from(this)
                        .inflate(
                            R.layout.item_schedule_card,
                            scheduleListContainer,
                            false
                        )

                    cardView.findViewById<TextView>(
                        R.id.scheduleTitleText
                    ).text = schedule.title

                    cardView.findViewById<TextView>(
                        R.id.scheduleTimeText
                    ).text = alarmTime

                    cardView.findViewById<View>(
                        R.id.scheduleDot
                    ).background =
                        androidx.core.content.ContextCompat.getDrawable(
                            this,
                            R.drawable.circle_mic_done_bg
                        )

                    cardView.setOnClickListener {

                        showScheduleManageDialog(
                            schedule.documentId,
                            alarmTime,
                            schedule.title
                        )
                    }

                    scheduleListContainer.addView(cardView)
                }

            } else {

                val cardView = LayoutInflater.from(this)
                    .inflate(
                        R.layout.item_schedule_card,
                        scheduleListContainer,
                        false
                    )

                cardView.findViewById<TextView>(
                    R.id.scheduleTitleText
                ).text = schedule.title

                cardView.findViewById<TextView>(
                    R.id.scheduleTimeText
                ).text = schedule.time

                cardView.findViewById<View>(
                    R.id.scheduleDot
                ).background =
                    androidx.core.content.ContextCompat.getDrawable(
                        this,
                        if (schedule.type == "hospital") {
                            R.drawable.circle_number_bg
                        } else {
                            R.drawable.circle_mic_done_bg
                        }
                    )

                cardView.setOnClickListener {

                    showScheduleManageDialog(
                        schedule.documentId,
                        schedule.time,
                        schedule.title
                    )
                }

                scheduleListContainer.addView(cardView)
            }
        }
    }

    // 일정 관리 다이얼로그
    private fun showScheduleManageDialog(
        documentId: String,
        targetTime: String,
        medicationTitle: String
    ) {

        if (auth.currentUser == null) {
            moveToLogin()
            return
        }

        val dialogView = LayoutInflater.from(this)
            .inflate(
                R.layout.dialog_schedule_manage,
                null
            )

        val btnDeleteEntireSchedule =
            dialogView.findViewById<TextView>(
                R.id.btnDeleteEntireSchedule
            )

        val btnDeleteSpecificAlarm =
            dialogView.findViewById<TextView>(
                R.id.btnDeleteSpecificAlarm
            )

        val btnEditSchedule =
            dialogView.findViewById<TextView>(
                R.id.btnEditSchedule
            )

        val cleanName =
            medicationTitle.substringBefore("(").trim()

        btnDeleteEntireSchedule.text =
            if (cleanName.isNotBlank()) {
                "$cleanName 전체 일정 삭제"
            } else {
                "전체 일정 삭제"
            }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(
                android.graphics.Color.TRANSPARENT
            )
        )

        // 일정 수정
        btnEditSchedule.setOnClickListener {

            dialog.dismiss()

            val currentUser = auth.currentUser

            if (currentUser == null) {
                moveToLogin()
                return@setOnClickListener
            }

            val intent = Intent(
                this,
                ScheduleAddActivity::class.java
            ).apply {
                putExtra("documentId", documentId)
            }

            startActivity(intent)
        }

        // 특정 알람 삭제
        btnDeleteSpecificAlarm.setOnClickListener {

            dialog.dismiss()

            deleteSpecificAlarm(
                documentId,
                targetTime
            )
        }

        // 전체 일정 삭제
        btnDeleteEntireSchedule.setOnClickListener {

            dialog.dismiss()

            deleteEntireSchedule(documentId)
        }

        dialog.show()
    }

    // 특정 알람 삭제
    private fun deleteSpecificAlarm(
        documentId: String,
        targetAlarmTime: String
    ) {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        val db = FirebaseFirestore.getInstance()

        val docRef = db.collection("medicationsSchedules")
            .document(documentId)

        docRef.get()
            .addOnSuccessListener ownerCheck@{ document ->

                // 계정 변경 확인
                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@ownerCheck
                }

                if (!document.exists()) {

                    Toast.makeText(
                        this,
                        "삭제할 일정을 찾을 수 없습니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    loadSchedulesFromFirestore()
                    return@ownerCheck
                }

                // 문서 소유자 확인
                if (document.getString("userId") != userId) {

                    Toast.makeText(
                        this,
                        "해당 일정을 삭제할 권한이 없습니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@ownerCheck
                }

                // 기존 일정 정보 가져오기
                val type = document.getString("type") ?: "hospital"
                val startDate = document.getString("startDate") ?: ""
                val endDate = document.getString("endDate")
                    ?.takeIf { it.isNotEmpty() }
                    ?: startDate

                val oldAlarms =
                    (document.get("alarms") as? List<*>)
                        ?.mapNotNull { it as? String }
                        ?: emptyList()

                val alarmsList = oldAlarms.toMutableList()

                // 선택한 알람 제거
                alarmsList.remove(targetAlarmTime)

                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@ownerCheck
                }

                if (alarmsList.isEmpty()) {

                    // 남은 알람이 없으면 일정 문서 전체 삭제
                    docRef.delete()
                        .addOnSuccessListener {

                            if (!isSameUser(userId)) {
                                handleAccountChanged()
                                return@addOnSuccessListener
                            }

                            // 기존에 등록된 모든 알람 취소
                            if (type == "medicine") {
                                ScheduleAddActivity.cancelMedicationAlarms(
                                    this,
                                    documentId,
                                    startDate,
                                    endDate,
                                    oldAlarms
                                )
                            }

                            Toast.makeText(
                                this,
                                "일정이 삭제되었습니다.",
                                Toast.LENGTH_SHORT
                            ).show()

                            loadSchedulesFromFirestore()
                        }
                        .addOnFailureListener { e ->
                            e.printStackTrace()

                            Toast.makeText(
                                this,
                                "일정 삭제에 실패했습니다.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }

                } else {

                    // 해당 알람만 삭제하고 나머지 알람 유지
                    val updateData = hashMapOf<String, Any>(
                        "alarms" to alarmsList,
                        "scheduleTime" to alarmsList.first()
                    )

                    docRef.update(updateData)
                        .addOnSuccessListener {

                            if (!isSameUser(userId)) {
                                handleAccountChanged()
                                return@addOnSuccessListener
                            }

                            // 삭제한 알람만 AlarmManager에서 취소
                            if (type == "medicine") {
                                ScheduleAddActivity.cancelMedicationAlarms(
                                    this,
                                    documentId,
                                    startDate,
                                    endDate,
                                    listOf(targetAlarmTime)
                                )
                            }

                            Toast.makeText(
                                this,
                                "알람이 삭제되었습니다.",
                                Toast.LENGTH_SHORT
                            ).show()

                            loadSchedulesFromFirestore()
                        }
                        .addOnFailureListener { e ->
                            e.printStackTrace()

                            Toast.makeText(
                                this,
                                "알람 삭제에 실패했습니다.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                }
            }
            .addOnFailureListener { e ->

                e.printStackTrace()

                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@addOnFailureListener
                }

                Toast.makeText(
                    this,
                    "일정 정보를 확인하지 못했습니다.",
                    Toast.LENGTH_SHORT
                ).show()
            }
    }

    // 전체 일정 삭제
    private fun deleteEntireSchedule(documentId: String) {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        val db = FirebaseFirestore.getInstance()

        val docRef = db.collection("medicationsSchedules")
            .document(documentId)

        // 삭제하기 전에 문서 소유자 확인
        docRef.get()
            .addOnSuccessListener ownerCheck@{ document ->

                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@ownerCheck
                }

                if (!document.exists()) {

                    Toast.makeText(
                        this,
                        "삭제할 일정을 찾을 수 없습니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    loadSchedulesFromFirestore()
                    return@ownerCheck
                }

                if (document.getString("userId") != userId) {

                    Toast.makeText(
                        this,
                        "해당 일정을 삭제할 권한이 없습니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@ownerCheck
                }

                // 삭제 전에 알람 예약에 필요한 정보 보관
                val type = document.getString("type") ?: "hospital"
                val startDate = document.getString("startDate") ?: ""
                val endDate = document.getString("endDate")
                    ?.takeIf { it.isNotEmpty() }
                    ?: startDate

                val alarms =
                    (document.get("alarms") as? List<*>)
                        ?.mapNotNull { it as? String }
                        ?: if (type == "medicine") {
                            listOfNotNull(document.getString("scheduleTime"))
                        } else {
                            emptyList()
                        }

                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@ownerCheck
                }

                docRef.delete()
                    .addOnSuccessListener {

                        if (!isSameUser(userId)) {
                            handleAccountChanged()
                            return@addOnSuccessListener
                        }

                        // Firestore 삭제 성공 후 등록된 알람도 모두 취소
                        if (type == "medicine") {
                            ScheduleAddActivity.cancelMedicationAlarms(
                                this,
                                documentId,
                                startDate,
                                endDate,
                                alarms
                            )
                        }

                        Toast.makeText(
                            this,
                            "전체 일정이 삭제되었습니다.",
                            Toast.LENGTH_SHORT
                        ).show()

                        loadSchedulesFromFirestore()
                    }
                    .addOnFailureListener { e ->

                        e.printStackTrace()

                        Toast.makeText(
                            this,
                            "일정 삭제에 실패했습니다.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
            }
            .addOnFailureListener { e ->

                e.printStackTrace()

                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@addOnFailureListener
                }

                Toast.makeText(
                    this,
                    "일정 정보를 확인하지 못했습니다.",
                    Toast.LENGTH_SHORT
                ).show()
            }
    }

    // dp를 px로 변환
    private fun Int.dpToPx(): Int {
        return (this * resources.displayMetrics.density).toInt()
    }
}