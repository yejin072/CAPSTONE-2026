
package com.example.myapplication

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Calendar
import java.util.Date
import java.util.HashMap
import java.util.Locale

class RateDetailActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore

    private lateinit var tvMonthlyRateCenter: TextView
    private lateinit var tvMonthlyRateText: TextView
    private lateinit var tvMonthlyMessage: TextView
    private lateinit var weeklyBarContainer: LinearLayout
    private lateinit var donutView: DonutView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_rate_detail)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = Color.parseColor("#3D4B8C")
        }

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            finish()
        }

        tvMonthlyRateCenter = findViewById(R.id.tvMonthlyRateCenter)
        tvMonthlyRateText = findViewById(R.id.tvMonthlyRateText)
        tvMonthlyMessage = findViewById(R.id.tvMonthlyMessage)
        weeklyBarContainer = findViewById(R.id.weeklyBarContainer)
        donutView = findViewById(R.id.donut)

        if (auth.currentUser == null) {
            moveToLogin()
            return
        }

        calculateRateFromSchedules()
    }

    private fun moveToLogin() {
        val intent = Intent(this, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    private fun isSameUser(userId: String): Boolean {
        return auth.currentUser?.uid == userId
    }

    private fun dateFormat(): SimpleDateFormat {
        return SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).apply {
            isLenient = false
        }
    }

    private fun parseDate(dateString: String): Date? {
        return try {
            dateFormat().parse(dateString)
        } catch (e: Exception) {
            Log.e("RateDebug", "날짜 파싱 실패: $dateString", e)
            null
        }
    }

    private fun formatDate(date: Date): String {
        return dateFormat().format(date)
    }

    private fun getTodayString(): String {
        return formatDate(Date())
    }

    private fun getMonthStartString(): String {
        val calendar = Calendar.getInstance()
        calendar.set(Calendar.DAY_OF_MONTH, 1)
        return formatDate(calendar.time)
    }

    private fun getMonthEndString(): String {
        val calendar = Calendar.getInstance()
        calendar.set(Calendar.DAY_OF_MONTH, calendar.getActualMaximum(Calendar.DAY_OF_MONTH))
        return formatDate(calendar.time)
    }

    // MyInfoActivity와 동일한 일정 날짜 계산
    private fun getScheduleDates(
        doc: DocumentSnapshot,
        monthStart: String,
        today: String
    ): List<String> {

        val savedDates = (doc.get("scheduleDates") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?: emptyList()

        val result = mutableListOf<String>()

        if (savedDates.isNotEmpty()) {

            for (dateString in savedDates) {
                if (parseDate(dateString) == null) continue

                if (dateString >= monthStart && dateString <= today) {
                    result.add(dateString)
                }
            }

        } else {

            val startString = doc.getString("startDate")
                ?: doc.getString("scheduleDate")
                ?: return emptyList()

            val endString = doc.getString("endDate")
                ?: startString

            val startDate = parseDate(startString) ?: return emptyList()
            val endDate = parseDate(endString) ?: return emptyList()

            val startCalendar = Calendar.getInstance().apply {
                time = startDate
            }

            val endCalendar = Calendar.getInstance().apply {
                time = endDate
            }

            val monthStartDate = parseDate(monthStart) ?: return emptyList()
            val todayDate = parseDate(today) ?: return emptyList()

            if (startCalendar.time.before(monthStartDate)) {
                startCalendar.time = monthStartDate
            }

            if (endCalendar.time.after(todayDate)) {
                endCalendar.time = todayDate
            }

            if (startCalendar.time.after(endCalendar.time)) {
                return emptyList()
            }

            while (!startCalendar.time.after(endCalendar.time)) {
                result.add(formatDate(startCalendar.time))
                startCalendar.add(Calendar.DAY_OF_MONTH, 1)
            }
        }

        return result.distinct().sorted()
    }

    private fun isTakenStatus(status: String): Boolean {
        if (status.isBlank()) return false

        val lowerStatus = status.trim().lowercase(Locale.KOREA)

        return lowerStatus == "taken" ||
                lowerStatus == "completed" ||
                lowerStatus == "complete" ||
                lowerStatus == "done" ||
                lowerStatus == "true" ||
                status.contains("완료", true) ||
                status.contains("성공", true)
    }

    private fun isAlarmTaken(
        doc: DocumentSnapshot,
        alarmTime: String
    ): Boolean {

        val statusKey = "status_" +
                alarmTime.trim()
                    .replace(":", "_")
                    .replace(" ", "_")

        val alarmStatus = doc.get(statusKey)?.toString() ?: ""

        if (isTakenStatus(alarmStatus)) {
            return true
        }

        val generalStatus = doc.getString("status") ?: ""
        return isTakenStatus(generalStatus)
    }

    // 월요일~일요일 기준으로 주차 생성
    // 첫 번째 월요일 이전 날짜는 주차 통계에서 제외
    // 주차의 날짜 범위는 일요일까지 표시
    private fun generateDynamicMonthWeeks(): ArrayList<HashMap<String, Any>> {

        val result = ArrayList<HashMap<String, Any>>()

        val monthStart = parseDate(getMonthStartString()) ?: return result
        val monthEnd = parseDate(getMonthEndString()) ?: return result

        val calendar = Calendar.getInstance().apply {
            time = monthStart
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        // 해당 월의 첫 번째 월요일 찾기
        while (calendar.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
            calendar.add(Calendar.DAY_OF_MONTH, 1)
        }

        // 월요일부터 일요일까지 완전한 주차만 생성
        while (true) {

            val weekStart = calendar.clone() as Calendar

            val weekEnd = calendar.clone() as Calendar
            weekEnd.add(Calendar.DAY_OF_MONTH, 6)

            // 해당 월 안에 일요일까지 포함되지 않으면 종료
            if (weekEnd.time.after(monthEnd)) {
                break
            }

            val item = HashMap<String, Any>()

            item["startdate"] = formatDate(weekStart.time)
            item["enddate"] = formatDate(weekEnd.time)
            item["scheduled"] = 0
            item["taken"] = 0

            result.add(item)

            // 다음 주 월요일
            calendar.add(Calendar.DAY_OF_MONTH, 7)
        }

        return result
    }

    private fun createEmptyWeeklyRateList(
        monthWeeks: ArrayList<HashMap<String, Any>>
    ): ArrayList<HashMap<String, Any>> {

        val result = ArrayList<HashMap<String, Any>>()

        for (week in monthWeeks) {
            val map = HashMap<String, Any>()

            map["startdate"] = week["startdate"]!!
            map["enddate"] = week["enddate"]!!
            map["rate"] = 0.0
            map["scheduled"] = 0
            map["taken"] = 0

            result.add(map)
        }

        return result
    }

    private fun addToWeeklyStats(
        dateString: String,
        isCompleted: Boolean,
        weeklyStats: ArrayList<HashMap<String, Any>>
    ) {

        val date = parseDate(dateString) ?: return

        for (weekMap in weeklyStats) {

            val startDate = parseDate(
                weekMap["startdate"] as String
            )

            val endDate = parseDate(
                weekMap["enddate"] as String
            )

            if (startDate != null && endDate != null) {

                if (!date.before(startDate) && !date.after(endDate)) {

                    val scheduled =
                        (weekMap["scheduled"] as? Number)?.toInt() ?: 0

                    val taken =
                        (weekMap["taken"] as? Number)?.toInt() ?: 0

                    weekMap["scheduled"] = scheduled + 1

                    if (isCompleted) {
                        weekMap["taken"] = taken + 1
                    }

                    break
                }
            }
        }
    }

    private fun calculateRateFromSchedules() {

        val currentUser = auth.currentUser ?: run {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        val initialWeeks = generateDynamicMonthWeeks()

        displayRate(
            0.0,
            createEmptyWeeklyRateList(initialWeeks)
        )

        val monthStart = getMonthStartString()
        val today = getTodayString()

        Log.d(
            "RateDebug",
            "복용률 계산 시작 / UID: $userId / 기간: $monthStart ~ $today"
        )

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                var monthlyScheduled = 0
                var monthlyTaken = 0

                val weeklyStats = generateDynamicMonthWeeks()

                Log.d(
                    "RateDebug",
                    "조회된 일정 개수: ${documents.size()}"
                )

                for (doc in documents) {

                    if (doc.getString("userId") != userId) continue

                    val type = doc.getString("type") ?: ""

                    // 병원 일정은 복용률에서 제외
                    if (
                        type.equals("hospital", true) ||
                        type.equals("병원", true)
                    ) {
                        continue
                    }

                    val alarms = (doc.get("alarms") as? List<*>)
                        ?.mapNotNull { it as? String }
                        ?.filter { it.isNotBlank() }
                        ?: emptyList()

                    val dates = getScheduleDates(
                        doc,
                        monthStart,
                        today
                    )

                    if (dates.isEmpty()) continue

                    for (dateString in dates) {

                        if (alarms.isNotEmpty()) {

                            for (alarmTime in alarms) {

                                monthlyScheduled++

                                val completed = isAlarmTaken(
                                    doc,
                                    alarmTime
                                )

                                if (completed) {
                                    monthlyTaken++
                                }

                                addToWeeklyStats(
                                    dateString = dateString,
                                    isCompleted = completed,
                                    weeklyStats = weeklyStats
                                )
                            }

                        } else {

                            monthlyScheduled++

                            val status = doc.getString("status") ?: ""
                            val completed = isTakenStatus(status)

                            if (completed) {
                                monthlyTaken++
                            }

                            addToWeeklyStats(
                                dateString = dateString,
                                isCompleted = completed,
                                weeklyStats = weeklyStats
                            )
                        }
                    }
                }

                val monthlyRate = if (monthlyScheduled > 0) {
                    monthlyTaken.toDouble() /
                            monthlyScheduled.toDouble() * 100.0
                } else {
                    0.0
                }

                val finalWeeklyList =
                    ArrayList<HashMap<String, Any>>()

                for (weekMap in weeklyStats) {

                    val scheduled =
                        (weekMap["scheduled"] as? Number)?.toInt() ?: 0

                    val taken =
                        (weekMap["taken"] as? Number)?.toInt() ?: 0

                    val weeklyRate = if (scheduled > 0) {
                        taken.toDouble() / scheduled.toDouble() * 100.0
                    } else {
                        0.0
                    }

                    val resultMap = HashMap<String, Any>()

                    resultMap["startdate"] = weekMap["startdate"]!!
                    resultMap["enddate"] = weekMap["enddate"]!!
                    resultMap["rate"] = weeklyRate
                    resultMap["scheduled"] = scheduled
                    resultMap["taken"] = taken

                    finalWeeklyList.add(resultMap)
                }

                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                Log.d(
                    "RateDebug",
                    "예정: $monthlyScheduled / " +
                            "완료: $monthlyTaken / " +
                            "월간 복용률: ${monthlyRate.toInt()}%"
                )

                for ((index, week) in finalWeeklyList.withIndex()) {
                    Log.d(
                        "RateDebug",
                        "${index + 1}주차 " +
                                "(${week["startdate"]} ~ ${week["enddate"]}) " +
                                "예정: ${week["scheduled"]} / " +
                                "완료: ${week["taken"]} / " +
                                "복용률: ${week["rate"]}%"
                    )
                }

                displayRate(monthlyRate, finalWeeklyList)
            }
            .addOnFailureListener { e ->

                Log.e(
                    "RateDebug",
                    "Firestore 복용률 조회 실패",
                    e
                )

                if (!isSameUser(userId)) {
                    return@addOnFailureListener
                }

                displayRate(
                    0.0,
                    createEmptyWeeklyRateList(
                        generateDynamicMonthWeeks()
                    )
                )
            }
    }

    private fun displayRate(
        monthlyRate: Double,
        weeklyList: ArrayList<HashMap<String, Any>>
    ) {

        val safeRate = monthlyRate.coerceIn(0.0, 100.0)
        val rateInt = Math.round(safeRate).toInt()
        val formattedMonthly = "$rateInt%"

        tvMonthlyRateCenter.text = formattedMonthly
        tvMonthlyRateText.text = formattedMonthly

        donutView.setPercentage(safeRate.toFloat())

        tvMonthlyMessage.text = when {
            safeRate >= 90.0 -> "아주 훌륭해요!"
            safeRate >= 70.0 -> "잘하고 있어요!"
            safeRate > 0.0 -> "조금 더 분발해봐요!"
            else -> "복약 기록을 시작해보세요!"
        }

        buildWeeklyBarCharts(weeklyList)
    }

    private fun buildWeeklyBarCharts(
        weeklyList: ArrayList<HashMap<String, Any>>
    ) {

        weeklyBarContainer.removeAllViews()

        for (i in weeklyList.indices) {

            val item = weeklyList[i]

            val start = item["startdate"] as? String ?: ""
            val end = item["enddate"] as? String ?: ""

            val weekTitle = "${i + 1}주차 ($start ~ $end)"

            val rateObj = item["rate"]

            val rate = if (rateObj is Number) {
                rateObj.toDouble().coerceIn(0.0, 100.0)
            } else {
                0.0
            }

            val weekItemLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL

                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 0, 0, 85)
                }
            }

            val headerLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL

                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 0, 0, 14)
                }
            }

            val tvWeekLabel = TextView(this).apply {
                text = weekTitle
                textSize = 17f
                setTextColor(Color.parseColor("#222222"))

                setTypeface(
                    null,
                    android.graphics.Typeface.BOLD
                )

                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }

            val tvRateValue = TextView(this).apply {
                text = "${Math.round(rate).toInt()}%"
                textSize = 18f

                setTypeface(
                    null,
                    android.graphics.Typeface.BOLD
                )

                setTextColor(Color.parseColor("#2B3E88"))
            }

            headerLayout.addView(tvWeekLabel)
            headerLayout.addView(tvRateValue)

            weekItemLayout.addView(headerLayout)

            val barTrack = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL

                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    26
                )

                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 13f
                    setColor(Color.parseColor("#EAE5DC"))
                }
            }

            val fillPercent = rate / 100.0

            val barFill = LinearLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    fillPercent.toFloat()
                )

                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 13f
                    setColor(Color.parseColor("#2B3E88"))
                }
            }

            val barEmpty = LinearLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (1.0 - fillPercent).toFloat()
                )
            }

            barTrack.addView(barFill)
            barTrack.addView(barEmpty)

            weekItemLayout.addView(barTrack)
            weeklyBarContainer.addView(weekItemLayout)
        }
    }
}
