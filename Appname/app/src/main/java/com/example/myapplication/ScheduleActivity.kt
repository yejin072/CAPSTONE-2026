package com.example.myapplication

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.util.Calendar

// 문서 ID를 함께 보관하는 데이터 클래스
data class ScheduleItemWithId(
    val documentId: String,
    val year: Int,
    val month: Int,
    val day: Int,
    val title: String,
    val time: String,
    val type: String,
    val alarmMappings: List<Pair<String, String>> = emptyList()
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

    private var scheduleListener: ListenerRegistration? = null

    // =====================================
    // 알림 권한 관리
    // =====================================

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { isGranted ->

            if (isGranted) {
                Toast.makeText(
                    this,
                    "알림 권한이 허용되었습니다.",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    this,
                    "알림 권한이 허용되지 않았습니다.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    private fun checkNotificationPermission() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {

            val isGranted =
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED

            if (!isGranted) {
                notificationPermissionLauncher.launch(
                    Manifest.permission.POST_NOTIFICATIONS
                )
            }
        }
    }

    // =====================================
    // onCreate
    // =====================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_schedule)
        enableDoubleBackToExit()

        auth = FirebaseAuth.getInstance()

        if (auth.currentUser == null) {
            moveToLogin()
            return
        }

        try {

            ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(android.R.id.content)
            ) { view, insets ->

                val systemBars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
                )

                view.setPadding(0, systemBars.top, 0, 0)
                insets
            }

            window.statusBarColor = Color.parseColor("#3D4B8C")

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

            findViewById<TextView>(R.id.btnAddSchedule).setOnClickListener {

                if (auth.currentUser == null) {
                    moveToLogin()
                    return@setOnClickListener
                }

                startActivity(
                    Intent(this, ScheduleAddActivity::class.java)
                )
            }

            findViewById<LinearLayout>(R.id.tabHome).setOnClickListener {
                startActivity(Intent(this, HomeActivity::class.java))
                overridePendingTransition(0, 0)
                finish()
            }

            findViewById<LinearLayout>(R.id.tabRecord).setOnClickListener {
                startActivity(Intent(this, ConsultationRecordActivity::class.java))
                overridePendingTransition(0, 0)
            }

            findViewById<LinearLayout>(R.id.tabMyInfo).setOnClickListener {
                startActivity(Intent(this, MyInfoActivity::class.java))
                overridePendingTransition(0, 0)
            }

            setupWeekdayHeader()
            checkNotificationPermission()

        } catch (e: Exception) {

            Log.e(
                "ScheduleActivity",
                "화면 초기화 실패",
                e
            )
        }
    }

    // =====================================
    // 화면 복귀
    // =====================================

    override fun onResume() {
        super.onResume()

        if (!::auth.isInitialized || auth.currentUser == null) {
            moveToLogin()
            return
        }

        loadSchedulesFromFirestore()
    }

    override fun onPause() {
        super.onPause()

        scheduleListener?.remove()
        scheduleListener = null
    }

    // =====================================
    // 계정 확인
    // =====================================

    private fun isSameUser(userId: String): Boolean {
        return auth.currentUser?.uid == userId
    }

    // =====================================
    // 로그인 화면 이동
    // =====================================

    private fun moveToLogin() {

        val intent = Intent(this, LoginActivity::class.java).apply {
            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    private fun handleAccountChanged() {

        Toast.makeText(
            this,
            "로그인 계정이 변경되었습니다. 다시 로그인해 주세요.",
            Toast.LENGTH_SHORT
        ).show()

        moveToLogin()
    }

    // =====================================
    // 날짜 문자열 변환
    // =====================================

    private fun parseDateKey(dateKey: String): Calendar? {

        return try {

            val parts = dateKey.split("-")

            if (parts.size != 3) {
                return null
            }

            val year = parts[0].toInt()
            val month = parts[1].toInt()
            val day = parts[2].toInt()

            val calendar = Calendar.getInstance().apply {
                isLenient = false
                set(year, month - 1, day, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }

            calendar.timeInMillis
            calendar

        } catch (e: Exception) {

            Log.e(
                "ScheduleActivity",
                "날짜 변환 실패: $dateKey",
                e
            )

            null
        }
    }

    private fun formatDateKey(calendar: Calendar): String {

        return String.format(
            "%04d-%02d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH)
        )
    }

    // =====================================
    // Firestore 일정 불러오기
    // =====================================

    private fun loadSchedulesFromFirestore() {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid
        val db = FirebaseFirestore.getInstance()

        scheduleListener?.remove()
        scheduleListener = null

        Log.d(
            "FIREBASE_CHECK",
            "Project ID: ${com.google.firebase.FirebaseApp.getInstance().options.projectId}"
        )

        Log.d("FIREBASE_CHECK", "Current UID: $userId")

        scheduleListener = db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .addSnapshotListener { documents, error ->

                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@addSnapshotListener
                }

                if (error != null) {

                    Log.e(
                        "FIREBASE_CHECK",
                        "Firestore 실시간 일정 조회 실패",
                        error
                    )

                    Toast.makeText(
                        this,
                        "일정을 불러오지 못했습니다: ${error.message}",
                        Toast.LENGTH_LONG
                    ).show()

                    return@addSnapshotListener
                }

                if (documents == null) return@addSnapshotListener

                Log.d(
                    "FIREBASE_CHECK",
                    "현재 사용자 일정 개수: ${documents.size()}"
                )

                allSchedules.clear()

                for (document in documents) {

                    try {

                        val title =
                            document.getString("title") ?: "제목 없음"

                        val type =
                            document.getString("type") ?: "hospital"

                        val startDate =
                            document.getString("startDate") ?: ""

                        val endDate =
                            document.getString("endDate")
                                ?.takeIf { it.isNotEmpty() }
                                ?: startDate

                        val alarms =
                            (document.get("alarms") as? List<*>)
                                ?.filterIsInstance<String>()
                                ?: emptyList()

                        val scheduleTime =
                            document.getString("scheduleTime") ?: "시간 미정"

                        val baseAlarms = if (alarms.isNotEmpty()) {
                            alarms
                        } else if (
                            type == "medicine" &&
                            scheduleTime != "시간 미정"
                        ) {
                            listOf(scheduleTime)
                        } else {
                            emptyList()
                        }

                        // 날짜별 알람 변경 정보
                        val dailyAlarmOverrides =
                            mutableMapOf<String, Map<String, String>>()

                        val overrideData =
                            document.get("dailyAlarmOverrides") as? Map<*, *>

                        overrideData?.forEach { (dateKey, value) ->

                            val date = dateKey as? String
                                ?: return@forEach

                            val overrideMap = value as? Map<*, *>
                                ?: return@forEach

                            val parsedOverrides =
                                overrideMap.mapNotNull { (original, changed) ->

                                    val originalTime = original as? String
                                    val changedTime = changed as? String

                                    if (
                                        originalTime != null &&
                                        changedTime != null
                                    ) {
                                        originalTime to changedTime
                                    } else {
                                        null
                                    }
                                }.toMap()

                            dailyAlarmOverrides[date] = parsedOverrides
                        }

                        // 날짜별 삭제된 알람 정보
                        val deletedAlarms =
                            mutableMapOf<String, List<String>>()

                        val deletedData =
                            document.get("deletedAlarms") as? Map<*, *>

                        deletedData?.forEach { (dateKey, value) ->

                            val date = dateKey as? String
                                ?: return@forEach

                            val deletedTimes =
                                (value as? List<*>)
                                    ?.filterIsInstance<String>()
                                    ?: emptyList()

                            deletedAlarms[date] = deletedTimes
                        }

                        Log.d(
                            "FIREBASE_CHECK",
                            """
                            문서 ID: ${document.id}
                            제목: $title
                            시작일: $startDate
                            종료일: $endDate
                            유형: $type
                            기본 알람: $baseAlarms
                            날짜별 변경: $dailyAlarmOverrides
                            날짜별 삭제: $deletedAlarms
                            """.trimIndent()
                        )

                        if (
                            startDate.isNotEmpty() ||
                            (type == "medicine" && dailyAlarmOverrides.isNotEmpty())
                        ) {

                            addScheduleRange(
                                documentId = document.id,
                                startDateStr = startDate,
                                endDateStr = endDate,
                                title = title,
                                baseAlarms = baseAlarms,
                                fallbackTime = scheduleTime,
                                type = type,
                                dailyAlarmOverrides = dailyAlarmOverrides,
                                deletedAlarms = deletedAlarms
                            )
                        }

                    } catch (e: Exception) {

                        Log.e(
                            "ScheduleActivity",
                            "일정 데이터 처리 실패: ${document.id}",
                            e
                        )
                    }
                }

                renderCalendar()
                renderScheduleList()
            }
    }

    // =====================================
    // 일정 날짜 생성
    // =====================================

    private fun addScheduleRange(
        documentId: String,
        startDateStr: String,
        endDateStr: String,
        title: String,
        baseAlarms: List<String>,
        fallbackTime: String,
        type: String,
        dailyAlarmOverrides: Map<String, Map<String, String>>,
        deletedAlarms: Map<String, List<String>>
    ) {

        try {

            val dateKeys = mutableSetOf<String>()

            // 기존 일정 시작일 ~ 종료일
            if (startDateStr.isNotBlank()) {

                val startCal = parseDateKey(startDateStr)

                val endCal = parseDateKey(
                    endDateStr.ifBlank { startDateStr }
                )

                if (startCal == null || endCal == null) {

                    Log.e(
                        "ScheduleActivity",
                        "날짜 형식 오류: $startDateStr ~ $endDateStr"
                    )

                } else if (startCal.after(endCal)) {

                    Log.e(
                        "ScheduleActivity",
                        "시작일이 종료일보다 늦습니다: $startDateStr ~ $endDateStr"
                    )

                    return

                } else {

                    val currentCal = startCal.clone() as Calendar

                    while (!currentCal.after(endCal)) {

                        dateKeys.add(formatDateKey(currentCal))
                        currentCal.add(Calendar.DATE, 1)
                    }
                }
            }

            // 미룬 알람의 변경 날짜 추가
            if (type == "medicine") {

                dailyAlarmOverrides.keys.forEach { overrideDate ->

                    if (parseDateKey(overrideDate) != null) {
                        dateKeys.add(overrideDate)
                    }
                }
            }

            if (dateKeys.isEmpty()) return

            val sortedDateKeys = dateKeys.sorted()

            for (dateKey in sortedDateKeys) {

                val calendar = parseDateKey(dateKey) ?: continue

                val year = calendar.get(Calendar.YEAR)
                val month = calendar.get(Calendar.MONTH) + 1
                val day = calendar.get(Calendar.DAY_OF_MONTH)

                val scheduleTime: String
                val alarmMappings = mutableListOf<Pair<String, String>>()

                if (type == "medicine" && baseAlarms.isNotEmpty()) {

                    val overrides =
                        dailyAlarmOverrides[dateKey] ?: emptyMap()

                    val deletedTimes =
                        deletedAlarms[dateKey] ?: emptyList()

                    for (originalTime in baseAlarms) {

                        val changedTime =
                            overrides[originalTime] ?: originalTime

                        // 해당 날짜에 삭제된 알람은 표시하지 않는다.
                        if (
                            changedTime in deletedTimes ||
                            originalTime in deletedTimes
                        ) {
                            continue
                        }

                        alarmMappings.add(
                            changedTime to originalTime
                        )
                    }

                    if (alarmMappings.isEmpty()) {
                        continue
                    }

                    scheduleTime = alarmMappings.joinToString(", ") {
                        it.first
                    }

                } else {

                    scheduleTime = fallbackTime
                }

                allSchedules.add(
                    ScheduleItemWithId(
                        documentId = documentId,
                        year = year,
                        month = month,
                        day = day,
                        title = title,
                        time = scheduleTime,
                        type = type,
                        alarmMappings = alarmMappings
                    )
                )
            }

        } catch (e: Exception) {

            Log.e(
                "ScheduleActivity",
                "일정 날짜 변환 실패",
                e
            )
        }
    }

    // =====================================
    // 시간 정렬
    // =====================================

    private fun parseAlarmTimeToMinutes(time: String): Int {

        return try {

            val normalizedTime = time.trim()
                .replace(Regex("\\s+"), " ")

            val parts = normalizedTime.split(" ")

            if (
                parts.size == 2 &&
                (parts[0] == "오전" || parts[0] == "오후")
            ) {

                val timeParts = parts[1].split(":")

                if (timeParts.size != 2) {
                    return Int.MAX_VALUE
                }

                var hour = timeParts[0].toInt()
                val minute = timeParts[1].toInt()

                if (hour !in 1..12 || minute !in 0..59) {
                    return Int.MAX_VALUE
                }

                if (parts[0] == "오전") {
                    if (hour == 12) hour = 0
                } else {
                    if (hour != 12) hour += 12
                }

                hour * 60 + minute

            } else {

                val timeParts = normalizedTime.split(":")

                if (timeParts.size != 2) {
                    return Int.MAX_VALUE
                }

                val hour = timeParts[0].toInt()
                val minute = timeParts[1].toInt()

                if (hour !in 0..23 || minute !in 0..59) {
                    return Int.MAX_VALUE
                }

                hour * 60 + minute
            }

        } catch (e: Exception) {

            Log.e(
                "ScheduleActivity",
                "알람 시간 정렬 실패: $time",
                e
            )

            Int.MAX_VALUE
        }
    }

    // =====================================
    // 요일 표시
    // =====================================

    private fun setupWeekdayHeader() {

        val weekdays = listOf("일", "월", "화", "수", "목", "금", "토")

        for (day in weekdays) {

            val textView = TextView(this)

            textView.text = day
            textView.textSize = 13f

            textView.setTextColor(
                if (day == "일") {
                    Color.parseColor("#E53935")
                } else {
                    Color.parseColor("#888888")
                }
            )

            textView.gravity = Gravity.CENTER

            textView.layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )

            weekdayHeader.addView(textView)
        }
    }

    // =====================================
    // 이전 달 / 다음 달
    // =====================================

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

    // =====================================
    // 달력 표시
    // =====================================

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

                    emptyView.layoutParams = LinearLayout.LayoutParams(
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
                            ContextCompat.getDrawable(
                                this,
                                R.drawable.circle_number_bg
                            )

                        dayNumberText.setTextColor(Color.WHITE)

                    } else {

                        dayNumberText.background = null

                        dayNumberText.setTextColor(
                            Color.parseColor("#1A1A1A")
                        )
                    }

                    val schedulesForDay = allSchedules.filter {
                        it.year == currentYear &&
                                it.month == currentMonth &&
                                it.day == thisDay
                    }

                    dotContainer.removeAllViews()

                    for (schedule in schedulesForDay) {

                        val dot = View(this)

                        val dotSize = 6.dpToPx()

                        val params = LinearLayout.LayoutParams(
                            dotSize,
                            dotSize
                        )

                        params.marginEnd = 2.dpToPx()

                        dot.layoutParams = params

                        dot.background = ContextCompat.getDrawable(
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

                    emptyView.layoutParams = LinearLayout.LayoutParams(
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

    // =====================================
    // 선택한 날짜의 일정 목록
    // =====================================

    private fun renderScheduleList() {

        scheduleListContainer.removeAllViews()

        val schedulesForSelectedDay = allSchedules.filter {
            it.year == selectedYear &&
                    it.month == selectedMonth &&
                    it.day == selectedDay
        }

        data class DisplaySchedule(
            val documentId: String,
            val title: String,
            val displayTime: String,
            val originalTime: String,
            val type: String
        )

        val displaySchedules = mutableListOf<DisplaySchedule>()

        for (schedule in schedulesForSelectedDay) {

            if (
                schedule.type == "medicine" &&
                schedule.alarmMappings.isNotEmpty()
            ) {

                for ((displayTime, originalTime) in schedule.alarmMappings) {

                    displaySchedules.add(
                        DisplaySchedule(
                            documentId = schedule.documentId,
                            title = schedule.title,
                            displayTime = displayTime,
                            originalTime = originalTime,
                            type = schedule.type
                        )
                    )
                }

            } else {

                displaySchedules.add(
                    DisplaySchedule(
                        documentId = schedule.documentId,
                        title = schedule.title,
                        displayTime = schedule.time,
                        originalTime = schedule.time,
                        type = schedule.type
                    )
                )
            }
        }

        val sortedSchedules = displaySchedules.sortedBy {
            parseAlarmTimeToMinutes(it.displayTime)
        }

        for (schedule in sortedSchedules) {

            val cardView = LayoutInflater.from(this)
                .inflate(
                    R.layout.item_schedule_card,
                    scheduleListContainer,
                    false
                )

            cardView.findViewById<TextView>(
                R.id.scheduleTitleText
            ).text = schedule.title

            // 완료, 종료, 미룸 등의 상태 문구 없이 시간만 표시
            cardView.findViewById<TextView>(
                R.id.scheduleTimeText
            ).text = schedule.displayTime

            cardView.findViewById<View>(
                R.id.scheduleDot
            ).background = ContextCompat.getDrawable(
                this,
                if (schedule.type == "hospital") {
                    R.drawable.circle_number_bg
                } else {
                    R.drawable.circle_mic_done_bg
                }
            )

            val selectedDateKey = String.format(
                "%04d-%02d-%02d",
                selectedYear,
                selectedMonth,
                selectedDay
            )

            cardView.setOnClickListener {

                showScheduleManageDialog(
                    documentId = schedule.documentId,
                    targetOriginalTime = schedule.originalTime,
                    targetDisplayTime = schedule.displayTime,
                    medicationTitle = schedule.title,
                    targetDateKey = selectedDateKey,
                    scheduleType = schedule.type
                )
            }

            scheduleListContainer.addView(cardView)
        }
    }

    // =====================================
    // 일정 관리 다이얼로그
    // =====================================

    private fun showScheduleManageDialog(
        documentId: String,
        targetOriginalTime: String,
        targetDisplayTime: String,
        medicationTitle: String,
        targetDateKey: String,
        scheduleType: String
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
            ColorDrawable(Color.TRANSPARENT)
        )

        // 일정 수정
        btnEditSchedule.setOnClickListener {

            dialog.dismiss()

            if (auth.currentUser == null) {
                moveToLogin()
                return@setOnClickListener
            }

            val intent = Intent(
                this,
                ScheduleAddActivity::class.java
            ).apply {
                putExtra("documentId", documentId)

                // 현재 선택한 날짜 전달
                putExtra("targetDate", targetDateKey)
            }

            startActivity(intent)
        }

        // 특정 알람 삭제
        btnDeleteSpecificAlarm.setOnClickListener {

            dialog.dismiss()

            deleteSpecificAlarm(
                documentId = documentId,
                targetOriginalTime = targetOriginalTime,
                targetDisplayTime = targetDisplayTime,
                targetDateKey = targetDateKey,
                scheduleType = scheduleType
            )
        }

        // 전체 일정 삭제
        btnDeleteEntireSchedule.setOnClickListener {

            dialog.dismiss()

            deleteEntireSchedule(documentId)
        }

        dialog.show()
    }

    // =====================================
    // 특정 알람 삭제
    // 날짜별 삭제 방식
    // =====================================

    private fun deleteSpecificAlarm(
        documentId: String,
        targetOriginalTime: String,
        targetDisplayTime: String,
        targetDateKey: String,
        scheduleType: String
    ) {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        if (parseDateKey(targetDateKey) == null) {

            Toast.makeText(
                this,
                "올바르지 않은 날짜입니다.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val db = FirebaseFirestore.getInstance()

        val docRef = db.collection("medicationsSchedules")
            .document(documentId)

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

                // =====================================
                // 약 복용 일정: 날짜별 삭제
                // =====================================

                if (scheduleType == "medicine") {

                    // deletedAlarms[날짜] 경로 지정
                    val deletedAlarmsFieldPath =
                        "deletedAlarms.$targetDateKey"

                    docRef.update(
                        deletedAlarmsFieldPath,
                        FieldValue.arrayUnion(targetOriginalTime)
                    )
                        .addOnSuccessListener {

                            if (!isSameUser(userId)) {
                                handleAccountChanged()
                                return@addOnSuccessListener
                            }

                            // 원래 알람과 스누즈 변경 알람 모두 취소
                            val alarmTimesToCancel =
                                listOf(
                                    targetOriginalTime,
                                    targetDisplayTime
                                ).distinct()

                            ScheduleAddActivity.cancelMedicationAlarms(
                                this,
                                documentId,
                                targetDateKey,
                                targetDateKey,
                                alarmTimesToCancel
                            )

                            Toast.makeText(
                                this,
                                "선택한 날짜의 알람이 삭제되었습니다.",
                                Toast.LENGTH_SHORT
                            ).show()

                            Log.d(
                                "ScheduleActivity",
                                "날짜별 알람 삭제 성공: " +
                                        "date=$targetDateKey, " +
                                        "originalTime=$targetOriginalTime, " +
                                        "displayTime=$targetDisplayTime"
                            )
                        }
                        .addOnFailureListener { e ->

                            Log.e(
                                "ScheduleActivity",
                                "날짜별 알람 삭제 실패",
                                e
                            )

                            if (!isSameUser(userId)) {
                                handleAccountChanged()
                                return@addOnFailureListener
                            }

                            Toast.makeText(
                                this,
                                "알람 삭제에 실패했습니다.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }

                    return@ownerCheck
                }

                // =====================================
                // 병원 일정: 기존 삭제 방식 유지
                // =====================================

                val storedAlarms =
                    (document.get("alarms") as? List<*>)
                        ?.mapNotNull { it as? String }
                        ?: emptyList()

                val oldAlarms = if (storedAlarms.isNotEmpty()) {
                    storedAlarms
                } else {
                    listOfNotNull(
                        document.getString("scheduleTime")
                    )
                }

                val alarmsList = oldAlarms.toMutableList()

                alarmsList.remove(targetOriginalTime)

                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@ownerCheck
                }

                if (alarmsList.isEmpty()) {

                    docRef.delete()
                        .addOnSuccessListener {

                            if (!isSameUser(userId)) {
                                handleAccountChanged()
                                return@addOnSuccessListener
                            }

                            Toast.makeText(
                                this,
                                "일정이 삭제되었습니다.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        .addOnFailureListener { e ->

                            Log.e(
                                "ScheduleActivity",
                                "일정 삭제 실패",
                                e
                            )

                            Toast.makeText(
                                this,
                                "일정 삭제에 실패했습니다.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }

                } else {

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

                            Toast.makeText(
                                this,
                                "알람이 삭제되었습니다.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        .addOnFailureListener { e ->

                            Log.e(
                                "ScheduleActivity",
                                "알람 삭제 실패",
                                e
                            )

                            Toast.makeText(
                                this,
                                "알람 삭제에 실패했습니다.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                }
            }
            .addOnFailureListener { e ->

                Log.e(
                    "ScheduleActivity",
                    "일정 정보 확인 실패",
                    e
                )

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

    // =====================================
    // 전체 일정 삭제
    // =====================================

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

                val type =
                    document.getString("type") ?: "hospital"

                val startDate =
                    document.getString("startDate") ?: ""

                val endDate =
                    document.getString("endDate")
                        ?.takeIf { it.isNotEmpty() }
                        ?: startDate

                val storedAlarms =
                    (document.get("alarms") as? List<*>)
                        ?.mapNotNull { it as? String }
                        ?: emptyList()

                val alarms = if (storedAlarms.isNotEmpty()) {
                    storedAlarms
                } else if (type == "medicine") {
                    listOfNotNull(
                        document.getString("scheduleTime")
                    )
                } else {
                    emptyList()
                }

                // 스누즈로 변경된 날짜와 시간도 별도로 읽어 둔다.
                val snoozedAlarmMappings =
                    mutableMapOf<String, List<String>>()

                if (type == "medicine") {

                    val overrideData =
                        document.get("dailyAlarmOverrides") as? Map<*, *>

                    overrideData?.forEach { (dateKey, value) ->

                        val overrideDate = dateKey as? String
                            ?: return@forEach

                        if (parseDateKey(overrideDate) == null) {
                            return@forEach
                        }

                        val overrideMap = value as? Map<*, *>
                            ?: return@forEach

                        val timesToCancel = mutableListOf<String>()

                        overrideMap.forEach { (original, changed) ->

                            val originalTime = original as? String
                            val changedTime = changed as? String

                            if (!originalTime.isNullOrBlank()) {
                                timesToCancel.add(originalTime)
                            }

                            if (!changedTime.isNullOrBlank()) {
                                timesToCancel.add(changedTime)
                            }
                        }

                        if (timesToCancel.isNotEmpty()) {
                            snoozedAlarmMappings[overrideDate] =
                                timesToCancel.distinct()
                        }
                    }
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

                        if (type == "medicine") {

                            // 기존 일정 기간의 기본 알람 취소
                            if (
                                startDate.isNotBlank() &&
                                parseDateKey(startDate) != null &&
                                parseDateKey(endDate) != null
                            ) {

                                ScheduleAddActivity.cancelMedicationAlarms(
                                    this,
                                    documentId,
                                    startDate,
                                    endDate,
                                    alarms
                                )
                            }

                            // 스누즈로 변경된 알람 취소
                            // 원래 일정 종료일 다음 날도 포함한다.
                            snoozedAlarmMappings.forEach { (date, times) ->

                                ScheduleAddActivity.cancelMedicationAlarms(
                                    this,
                                    documentId,
                                    date,
                                    date,
                                    times
                                )

                                Log.d(
                                    "ScheduleActivity",
                                    "스누즈 알람 취소: date=$date, times=$times"
                                )
                            }
                        }

                        Toast.makeText(
                            this,
                            "전체 일정이 삭제되었습니다.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .addOnFailureListener { e ->

                        Log.e(
                            "ScheduleActivity",
                            "전체 일정 삭제 실패",
                            e
                        )

                        Toast.makeText(
                            this,
                            "전체 일정 삭제에 실패했습니다.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
            }
            .addOnFailureListener { e ->

                Log.e(
                    "ScheduleActivity",
                    "일정 정보 확인 실패",
                    e
                )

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

    // =====================================
    // dp를 px로 변환
    // =====================================

    private fun Int.dpToPx(): Int {
        return (this * resources.displayMetrics.density).toInt()
    }
}
