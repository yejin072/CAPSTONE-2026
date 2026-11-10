
package com.example.myapplication

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Calendar
import java.util.Locale

data class ScheduleItemWithId(
    val documentId: String,
    val year: Int,
    val month: Int,
    val day: Int,
    val title: String,
    val time: String,
    val type: String,
    val dateString: String,
    val dailyStatuses: Map<String, String> = emptyMap(),
    val legacyStatuses: Map<String, String> = emptyMap(),
    val deletedAlarmTimes: Set<String> = emptySet(),
    val dailyAlarmOverrides: Map<String, String> = emptyMap()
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

    // 화면에 표시할 일정 항목
    private data class DisplayScheduleEntry(
        val schedule: ScheduleItemWithId,
        val displayTime: String,
        val isMedicine: Boolean
    )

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
            scheduleListContainer =
                findViewById(R.id.scheduleListContainer)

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

            findViewById<TextView>(R.id.btnAddSchedule)
                .setOnClickListener {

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
                startActivity(
                    Intent(this, ConsultationRecordActivity::class.java)
                )
                overridePendingTransition(0, 0)
            }

            findViewById<LinearLayout>(R.id.tabMyInfo).setOnClickListener {
                startActivity(Intent(this, MyInfoActivity::class.java))
                overridePendingTransition(0, 0)
            }

            setupWeekdayHeader()

        } catch (e: Exception) {
            Log.e("ScheduleActivity", "화면 초기화 실패", e)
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

    private fun isSameUser(userId: String): Boolean {
        return auth.currentUser?.uid == userId
    }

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

    private fun makeStatusKey(time: String): String {
        return "status_" + time
            .trim()
            .replace(":", "_")
            .replace(" ", "_")
    }

    private fun isDelayedStatus(status: String?): Boolean {
        return when (status?.trim()?.uppercase(Locale.ROOT)) {
            "DELAYED",
            "DELAYED_10",
            "DELAYED_30" -> true
            else -> false
        }
    }

    private fun getDailyStatuses(
        documentData: Map<String, Any>,
        date: String
    ): Map<String, String> {

        val dailyStatus =
            documentData["dailyStatus"] as? Map<*, *>
                ?: return emptyMap()

        val dateStatus =
            dailyStatus[date] as? Map<*, *>
                ?: return emptyMap()

        val result = mutableMapOf<String, String>()

        dateStatus.forEach { (time, status) ->

            val timeString = time as? String
                ?: return@forEach

            val statusString = status as? String
                ?: return@forEach

            result[timeString.trim()] = statusString.trim()
        }

        return result
    }

    private fun getDeletedAlarmTimes(
        documentData: Map<String, Any>,
        date: String
    ): Set<String> {

        val deletedAlarms =
            documentData["deletedAlarms"] as? Map<*, *>
                ?: return emptySet()

        val deletedTimes =
            deletedAlarms[date] as? List<*>
                ?: return emptySet()

        return deletedTimes
            .mapNotNull { it as? String }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun getDailyAlarmOverrides(
        documentData: Map<String, Any>,
        date: String
    ): Map<String, String> {

        val overrides =
            documentData["dailyAlarmOverrides"] as? Map<*, *>
                ?: return emptyMap()

        val dateOverrides =
            overrides[date] as? Map<*, *>
                ?: return emptyMap()

        return dateOverrides.mapNotNull { (originalTime, changedTime) ->

            val original = originalTime as? String
            val changed = changedTime as? String

            if (
                original.isNullOrBlank() ||
                changed.isNullOrBlank()
            ) {
                null
            } else {
                original.trim() to changed.trim()
            }
        }.toMap()
    }

    private fun getLegacyStatuses(
        documentData: Map<String, Any>
    ): Map<String, String> {

        val result = mutableMapOf<String, String>()

        documentData.forEach { (key, value) ->

            if (key.startsWith("status_") && value is String) {
                result[key] = value.trim()
            }
        }

        return result
    }

    private fun getScheduleAlarmStatus(
        schedule: ScheduleItemWithId,
        alarmTime: String
    ): String {

        val normalizedTime = alarmTime.trim()

        val dailyStatus = schedule.dailyStatuses.entries
            .firstOrNull {
                it.key.trim() == normalizedTime
            }
            ?.value

        return dailyStatus
            ?.trim()
            ?.uppercase(Locale.ROOT)
            ?: schedule.legacyStatuses[makeStatusKey(normalizedTime)]
                ?.trim()
                ?.uppercase(Locale.ROOT)
            ?: "EXPECTED"
    }

    private fun getEffectiveAlarmTime(
        schedule: ScheduleItemWithId,
        originalTime: String
    ): String {

        return schedule.dailyAlarmOverrides.entries
            .firstOrNull {
                it.key.trim() == originalTime.trim()
            }
            ?.value
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: originalTime.trim()
    }

    private fun parseAlarmTimeToMinutes(
        timeString: String
    ): Int {

        return try {
            val regex = Regex(
                "(오전|오후)\\s*(\\d{1,2}):(\\d{2})"
            )

            val match = regex.find(timeString.trim())
                ?: return Int.MAX_VALUE

            val period = match.groupValues[1]
            val hour = match.groupValues[2].toInt()
            val minute = match.groupValues[3].toInt()

            if (hour !in 1..12 || minute !in 0..59) {
                return Int.MAX_VALUE
            }

            val hour24 = when {
                period == "오전" && hour == 12 -> 0
                period == "오후" && hour != 12 -> hour + 12
                else -> hour
            }

            hour24 * 60 + minute

        } catch (e: Exception) {
            Int.MAX_VALUE
        }
    }

    private fun loadSchedulesFromFirestore() {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid
        val db = FirebaseFirestore.getInstance()

        Log.d(
            "FIREBASE_CHECK",
            "Project ID: ${com.google.firebase.FirebaseApp.getInstance().options.projectId}"
        )

        Log.d("FIREBASE_CHECK", "Current UID: $userId")

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@addOnSuccessListener
                }

                Log.d(
                    "FIREBASE_CHECK",
                    "현재 사용자 일정 개수: ${documents.size()}"
                )

                allSchedules.clear()

                for (document in documents) {

                    try {
                        val documentData = document.data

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
                                ?.map { it.trim() }
                                ?.filter { it.isNotBlank() }
                                ?.distinct()
                                ?: emptyList()

                        val activeAlarms =
                            if (alarms.isNotEmpty()) {
                                alarms
                            } else {
                                listOfNotNull(
                                    document.getString("scheduleTime")
                                        ?.takeIf { it.isNotBlank() }
                                )
                            }

                        val time =
                            if (activeAlarms.isNotEmpty()) {
                                activeAlarms.joinToString(", ")
                            } else {
                                "시간 미정"
                            }

                        val scheduleDates =
                            (document.get("scheduleDates") as? List<*>)
                                ?.filterIsInstance<String>()
                                ?.distinct()

                        Log.d(
                            "FIREBASE_CHECK",
                            """
                            문서 ID: ${document.id}
                            제목: $title
                            시작일: $startDate
                            종료일: $endDate
                            유형: $type
                            기존 알람: $time
                            """.trimIndent()
                        )

                        if (scheduleDates.isNullOrEmpty()) {

                            if (startDate.isNotEmpty()) {
                                addScheduleRange(
                                    document.id,
                                    startDate,
                                    endDate,
                                    title,
                                    time,
                                    type,
                                    documentData
                                )
                            }

                        } else {

                            for (date in scheduleDates) {
                                addSingleScheduleDate(
                                    document.id,
                                    date,
                                    title,
                                    time,
                                    type,
                                    documentData
                                )
                            }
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
            .addOnFailureListener { e ->
                Log.e(
                    "FIREBASE_CHECK",
                    "Firestore 일정 조회 실패",
                    e
                )

                Toast.makeText(
                    this,
                    "일정을 불러오지 못했습니다: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private fun addSingleScheduleDate(
        docId: String,
        dateStr: String,
        title: String,
        time: String,
        type: String,
        documentData: Map<String, Any>
    ) {

        try {
            val parts = dateStr.split("-")
            if (parts.size != 3) return

            val year = parts[0].toInt()
            val month = parts[1].toInt()
            val day = parts[2].toInt()

            allSchedules.add(
                ScheduleItemWithId(
                    documentId = docId,
                    year = year,
                    month = month,
                    day = day,
                    title = title,
                    time = time,
                    type = type,
                    dateString = dateStr,
                    dailyStatuses = getDailyStatuses(
                        documentData,
                        dateStr
                    ),
                    legacyStatuses = getLegacyStatuses(documentData),
                    deletedAlarmTimes = getDeletedAlarmTimes(
                        documentData,
                        dateStr
                    ),
                    dailyAlarmOverrides = getDailyAlarmOverrides(
                        documentData,
                        dateStr
                    )
                )
            )

        } catch (e: Exception) {
            Log.e(
                "ScheduleActivity",
                "일정 날짜 변환 실패: $dateStr",
                e
            )
        }
    }

    private fun addScheduleRange(
        docId: String,
        startDateStr: String,
        endDateStr: String,
        title: String,
        time: String,
        type: String,
        documentData: Map<String, Any>
    ) {

        try {
            val startParts = startDateStr.split("-")
            val endParts = endDateStr.split("-")

            if (startParts.size != 3 || endParts.size != 3) {
                Log.e(
                    "ScheduleActivity",
                    "날짜 형식 오류: $startDateStr"
                )
                return
            }

            val startCal = Calendar.getInstance().apply {
                set(
                    startParts[0].toInt(),
                    startParts[1].toInt() - 1,
                    startParts[2].toInt(),
                    0,
                    0,
                    0
                )
                set(Calendar.MILLISECOND, 0)
            }

            val endCal = Calendar.getInstance().apply {
                set(
                    endParts[0].toInt(),
                    endParts[1].toInt() - 1,
                    endParts[2].toInt(),
                    0,
                    0,
                    0
                )
                set(Calendar.MILLISECOND, 0)
            }

            if (startCal.after(endCal)) {
                Log.e(
                    "ScheduleActivity",
                    "시작일이 종료일보다 늦습니다: $startDateStr ~ $endDateStr"
                )
                return
            }

            while (!startCal.after(endCal)) {

                val year = startCal.get(Calendar.YEAR)
                val month = startCal.get(Calendar.MONTH) + 1
                val day = startCal.get(Calendar.DAY_OF_MONTH)

                val dateString = String.format(
                    Locale.KOREA,
                    "%04d-%02d-%02d",
                    year,
                    month,
                    day
                )

                allSchedules.add(
                    ScheduleItemWithId(
                        documentId = docId,
                        year = year,
                        month = month,
                        day = day,
                        title = title,
                        time = time,
                        type = type,
                        dateString = dateString,
                        dailyStatuses = getDailyStatuses(
                            documentData,
                            dateString
                        ),
                        legacyStatuses = getLegacyStatuses(documentData),
                        deletedAlarmTimes = getDeletedAlarmTimes(
                            documentData,
                            dateString
                        ),
                        dailyAlarmOverrides = getDailyAlarmOverrides(
                            documentData,
                            dateString
                        )
                    )
                )

                startCal.add(Calendar.DATE, 1)
            }

        } catch (e: Exception) {
            Log.e(
                "ScheduleActivity",
                "일정 날짜 변환 실패",
                e
            )
        }
    }

    private fun setupWeekdayHeader() {

        val weekdays = listOf(
            "일", "월", "화", "수", "목", "금", "토"
        )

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

    private fun renderCalendar() {

        calendarGrid.removeAllViews()

        monthYearText.text =
            String.format("%d.%02d", currentYear, currentMonth)

        val calendar = Calendar.getInstance()

        calendar.set(
            currentYear,
            currentMonth - 1,
            1
        )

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

                        val isMedicine =
                            schedule.type == "medicine" ||
                                    schedule.type == "복약"

                        val hasVisibleSchedule =
                            if (isMedicine) {
                                getVisibleAlarmTimes(schedule).isNotEmpty()
                            } else {
                                true
                            }

                        if (!hasVisibleSchedule) continue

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
                            if (
                                schedule.type == "hospital" ||
                                schedule.type == "병원"
                            ) {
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

    private fun getVisibleAlarmTimes(
        schedule: ScheduleItemWithId
    ): List<String> {

        if (
            schedule.type != "medicine" &&
            schedule.type != "복약"
        ) {
            return emptyList()
        }

        val deletedTimes = schedule.deletedAlarmTimes
            .map { it.trim() }
            .toSet()

        val originalAlarmTimes =
            if (schedule.time == "시간 미정") {
                emptyList()
            } else {
                schedule.time
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
            }

        val visibleTimes = mutableSetOf<String>()

        val overriddenOriginalTimes = schedule.dailyAlarmOverrides.keys
            .map { it.trim() }
            .toSet()

        originalAlarmTimes.forEach { originalTime ->

            val effectiveTime = getEffectiveAlarmTime(
                schedule,
                originalTime
            )

            if (
                originalTime in deletedTimes ||
                effectiveTime in deletedTimes
            ) {
                return@forEach
            }

            val effectiveStatus = getScheduleAlarmStatus(
                schedule,
                effectiveTime
            )

            val originalStatus =
                if (effectiveTime != originalTime) {
                    getScheduleAlarmStatus(
                        schedule,
                        originalTime
                    )
                } else {
                    effectiveStatus
                }

            val status = when {
                effectiveStatus != "EXPECTED" -> effectiveStatus
                originalStatus != "EXPECTED" -> originalStatus
                else -> effectiveStatus
            }

            if (
                !isDelayedStatus(status) &&
                status != "DELETED"
            ) {
                visibleTimes.add(effectiveTime)
            }

            Log.d(
                "SCHEDULE_ALARM",
                "${schedule.dateString} / 원래=$originalTime / 변경=$effectiveTime / 상태=$status"
            )
        }

        schedule.dailyStatuses.forEach { (alarmTime, statusValue) ->

            val normalizedTime = alarmTime.trim()

            if (normalizedTime in overriddenOriginalTimes) {
                return@forEach
            }

            if (normalizedTime in deletedTimes) {
                visibleTimes.remove(normalizedTime)
                return@forEach
            }

            val status = statusValue
                .trim()
                .uppercase(Locale.ROOT)

            when (status) {

                "EXPECTED",
                "COMPLETED",
                "SKIPPED" -> {
                    visibleTimes.add(normalizedTime)
                }

                "DELAYED",
                "DELAYED_10",
                "DELAYED_30",
                "DELETED" -> {
                    visibleTimes.remove(normalizedTime)
                }
            }
        }

        visibleTimes.removeAll { it.trim() in deletedTimes }

        return visibleTimes.sortedWith(
            compareBy<String> {
                parseAlarmTimeToMinutes(it)
            }.thenBy {
                it
            }
        )
    }

    // 선택한 날짜의 모든 일정을 하나로 모아 전체 시간순으로 표시
    private fun renderScheduleList() {

        scheduleListContainer.removeAllViews()

        val schedulesForSelectedDay = allSchedules.filter {
            it.year == selectedYear &&
                    it.month == selectedMonth &&
                    it.day == selectedDay
        }

        val displayEntries = mutableListOf<DisplayScheduleEntry>()

        for (schedule in schedulesForSelectedDay) {

            val isMedicine =
                schedule.type == "medicine" ||
                        schedule.type == "복약"

            if (isMedicine) {

                val visibleAlarmTimes = getVisibleAlarmTimes(schedule)

                visibleAlarmTimes.forEach { alarmTime ->

                    displayEntries.add(
                        DisplayScheduleEntry(
                            schedule = schedule,
                            displayTime = alarmTime,
                            isMedicine = true
                        )
                    )
                }

            } else {

                displayEntries.add(
                    DisplayScheduleEntry(
                        schedule = schedule,
                        displayTime = schedule.time,
                        isMedicine = false
                    )
                )
            }
        }

        // 약별로 따로 정렬하는 것이 아니라 모든 일정의 시간을 비교
        val sortedEntries = displayEntries.sortedWith(
            compareBy<DisplayScheduleEntry> {
                parseAlarmTimeToMinutes(it.displayTime)
            }.thenBy {
                it.schedule.title
            }
        )

        for (entry in sortedEntries) {

            val schedule = entry.schedule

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
            ).text = entry.displayTime

            cardView.findViewById<View>(
                R.id.scheduleDot
            ).background = ContextCompat.getDrawable(
                this,
                if (entry.isMedicine) {
                    R.drawable.circle_mic_done_bg
                } else {
                    R.drawable.circle_number_bg
                }
            )

            cardView.setOnClickListener {

                showScheduleManageDialog(
                    schedule.documentId,
                    entry.displayTime,
                    schedule.title,
                    schedule.dateString
                )
            }

            scheduleListContainer.addView(cardView)
        }
    }

    private fun showScheduleManageDialog(
        documentId: String,
        targetTime: String,
        medicationTitle: String,
        targetDate: String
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

                // 수정 화면에서 선택한 날짜의 변경 알람을 불러오기 위해 전달
                putExtra("targetDate", targetDate)
            }

            startActivity(intent)
        }

        btnDeleteSpecificAlarm.setOnClickListener {

            dialog.dismiss()

            deleteSpecificAlarm(
                documentId,
                targetTime,
                targetDate
            )
        }

        btnDeleteEntireSchedule.setOnClickListener {

            dialog.dismiss()
            deleteEntireSchedule(documentId)
        }

        dialog.show()
    }

    private fun removeAlarmFromDateMap(
        existingData: Any?,
        date: String,
        time: String
    ): MutableMap<String, Any> {

        val result = mutableMapOf<String, Any>()

        val existingDates = existingData as? Map<*, *>
            ?: return result

        existingDates.forEach { (dateKey, dateValue) ->

            val dateString = dateKey as? String
                ?: return@forEach

            val existingTimes = dateValue as? Map<*, *>
                ?: return@forEach

            val copiedTimes = mutableMapOf<String, Any>()

            existingTimes.forEach inner@{ (timeKey, value) ->

                val timeString = timeKey as? String
                    ?: return@inner

                if (
                    dateString == date &&
                    timeString.trim() == time.trim()
                ) {
                    return@inner
                }

                if (value != null) {
                    copiedTimes[timeString] = value
                }
            }

            if (copiedTimes.isNotEmpty()) {
                result[dateString] = copiedTimes
            }
        }

        return result
    }

    private fun removeAlarmOverrides(
        existingData: Any?,
        date: String,
        targetTime: String
    ): MutableMap<String, Any> {

        val result = mutableMapOf<String, Any>()

        val existingDates = existingData as? Map<*, *>
            ?: return result

        existingDates.forEach { (dateKey, dateValue) ->

            val dateString = dateKey as? String
                ?: return@forEach

            val existingTimes = dateValue as? Map<*, *>
                ?: return@forEach

            val copiedTimes = mutableMapOf<String, Any>()

            existingTimes.forEach inner@{ (key, value) ->

                val originalTime = key as? String
                    ?: return@inner

                val changedTime = value as? String
                    ?: return@inner

                if (
                    dateString == date &&
                    (
                            originalTime.trim() == targetTime.trim() ||
                                    changedTime.trim() == targetTime.trim()
                            )
                ) {
                    return@inner
                }

                copiedTimes[originalTime] = changedTime
            }

            if (copiedTimes.isNotEmpty()) {
                result[dateString] = copiedTimes
            }
        }

        return result
    }

    private fun buildDeletedAlarmsMap(
        existingData: Any?,
        date: String,
        times: Collection<String>
    ): MutableMap<String, Any> {

        val result = mutableMapOf<String, Any>()

        val existingDates = existingData as? Map<*, *>

        existingDates?.forEach { (dateKey, dateValue) ->

            val dateString = dateKey as? String
                ?: return@forEach

            val existingTimes = dateValue as? List<*>
                ?: return@forEach

            val copiedTimes = existingTimes
                .mapNotNull { it as? String }
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .toMutableList()

            result[dateString] = copiedTimes
        }

        val deletedTimes =
            (result[date] as? List<*>)
                ?.mapNotNull { it as? String }
                ?.toMutableList()
                ?: mutableListOf()

        times.map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { time ->

                if (deletedTimes.none { it.trim() == time }) {
                    deletedTimes.add(time)
                }
            }

        result[date] = deletedTimes.distinct()

        return result
    }

    private fun deleteSpecificAlarm(
        documentId: String,
        targetAlarmTime: String,
        targetDate: String
    ) {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        val docRef = FirebaseFirestore.getInstance()
            .collection("medicationsSchedules")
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

                val type =
                    document.getString("type") ?: "hospital"

                if (type != "medicine" && type != "복약") {

                    Toast.makeText(
                        this,
                        "복약 알람만 개별 삭제할 수 있습니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@ownerCheck
                }

                val documentData = document.data ?: emptyMap()

                val dateOverrides = getDailyAlarmOverrides(
                    documentData,
                    targetDate
                )

                val originalTime = dateOverrides.entries
                    .firstOrNull {
                        it.key.trim() == targetAlarmTime.trim() ||
                                it.value.trim() == targetAlarmTime.trim()
                    }
                    ?.key
                    ?.trim()

                val timesToDelete = mutableSetOf(targetAlarmTime.trim())

                if (!originalTime.isNullOrBlank()) {
                    timesToDelete.add(originalTime)
                }

                var updatedDailyStatus: Any =
                    removeAlarmFromDateMap(
                        existingData = documentData["dailyStatus"],
                        date = targetDate,
                        time = targetAlarmTime
                    )

                if (!originalTime.isNullOrBlank()) {
                    updatedDailyStatus = removeAlarmFromDateMap(
                        existingData = updatedDailyStatus,
                        date = targetDate,
                        time = originalTime
                    )
                }

                val updatedOverrides = removeAlarmOverrides(
                    existingData = documentData["dailyAlarmOverrides"],
                    date = targetDate,
                    targetTime = targetAlarmTime
                )

                val updatedDeletedAlarms = buildDeletedAlarmsMap(
                    existingData = documentData["deletedAlarms"],
                    date = targetDate,
                    times = timesToDelete
                )

                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@ownerCheck
                }

                val updates = hashMapOf<String, Any>(
                    "dailyStatus" to updatedDailyStatus,
                    "dailyAlarmOverrides" to updatedOverrides,
                    "deletedAlarms" to updatedDeletedAlarms
                )

                docRef.update(updates)
                    .addOnSuccessListener {

                        if (!isSameUser(userId)) {
                            handleAccountChanged()
                            return@addOnSuccessListener
                        }

                        ScheduleAddActivity.cancelMedicationAlarms(
                            this,
                            documentId,
                            targetDate,
                            targetDate,
                            timesToDelete.toList()
                        )

                        Toast.makeText(
                            this,
                            "$targetAlarmTime 알람이 삭제되었습니다.",
                            Toast.LENGTH_SHORT
                        ).show()

                        loadSchedulesFromFirestore()
                    }
                    .addOnFailureListener { e ->

                        Log.e(
                            "ScheduleActivity",
                            "개별 알람 삭제 실패",
                            e
                        )

                        Toast.makeText(
                            this,
                            "알람 삭제에 실패했습니다: ${e.message}",
                            Toast.LENGTH_LONG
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

    private fun deleteEntireSchedule(documentId: String) {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        val docRef = FirebaseFirestore.getInstance()
            .collection("medicationsSchedules")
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

                val alarms =
                    if (storedAlarms.isNotEmpty()) {
                        storedAlarms
                    } else if (
                        type == "medicine" ||
                        type == "복약"
                    ) {
                        listOfNotNull(
                            document.getString("scheduleTime")
                                ?.takeIf { it.isNotBlank() }
                        )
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

                        if (
                            type == "medicine" ||
                            type == "복약"
                        ) {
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

                        Log.e(
                            "ScheduleActivity",
                            "전체 일정 삭제 실패",
                            e
                        )

                        Toast.makeText(
                            this,
                            "일정 삭제에 실패했습니다.",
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

    private fun Int.dpToPx(): Int {
        return (this * resources.displayMetrics.density).toInt()
    }
}
