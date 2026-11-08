
package com.example.myapplication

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
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Calendar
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

    // 로그인한 사용자의 이번 달 복용률 계산
    private fun calculateRateFromSchedules() {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        // 데이터 로딩 전 기본값 0%
        val initialWeeks = generateDynamicMonthWeeks()
        val initialWeeklyList = createEmptyWeeklyRateList(initialWeeks)
        displayRate(0.0, initialWeeklyList)

        Log.d("RateDebug", "복용률 계산 UID: $userId")

        // 현재 로그인한 사용자의 일정만 조회
        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                // 조회 중 계정이 바뀌었는지 확인
                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                val monthWeeks = generateDynamicMonthWeeks()

                var monthlyScheduled = 0.0
                var monthlyTaken = 0.0

                val weeklyStats = ArrayList<HashMap<String, Any>>()

                // 주차별 집계 데이터 초기화
                for (week in monthWeeks) {
                    val statsMap = HashMap<String, Any>()

                    statsMap["startdate"] = week["startdate"]!!
                    statsMap["enddate"] = week["enddate"]!!
                    statsMap["scheduled"] = 0.0
                    statsMap["taken"] = 0.0

                    weeklyStats.add(statsMap)
                }

                val dateFormat =
                    SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).apply {
                        isLenient = false
                    }

                // 이번 달 시작일과 종료일
                val calendar = Calendar.getInstance()

                calendar.set(Calendar.DAY_OF_MONTH, 1)
                calendar.set(Calendar.HOUR_OF_DAY, 0)
                calendar.set(Calendar.MINUTE, 0)
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)

                val monthStart = calendar.time

                calendar.set(
                    Calendar.DAY_OF_MONTH,
                    calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
                )

                calendar.set(Calendar.HOUR_OF_DAY, 23)
                calendar.set(Calendar.MINUTE, 59)
                calendar.set(Calendar.SECOND, 59)
                calendar.set(Calendar.MILLISECOND, 999)

                val monthEnd = calendar.time

                Log.d(
                    "RateDebug",
                    "현재 계정 일정 개수: ${documents.size()}"
                )

                for (doc in documents) {

                    // 문서 소유자 재확인
                    if (doc.getString("userId") != userId) {
                        continue
                    }

                    // 병원 일정은 복용률에서 제외
                    val type = doc.getString("type") ?: ""

                    if (
                        type.equals("hospital", true) ||
                        type.equals("병원", true)
                    ) {
                        continue
                    }

                    // 일정 날짜 가져오기
                    val scheduleDateStr =
                        doc.getString("startDate")
                            ?: doc.getString("scheduleDate")
                            ?: ""

                    if (scheduleDateStr.isBlank()) {
                        Log.d(
                            "RateDebug",
                            "날짜가 없어 집계에서 제외: ${doc.id}"
                        )
                        continue
                    }

                    val scheduleDate = try {
                        dateFormat.parse(scheduleDateStr)
                    } catch (e: Exception) {
                        Log.e(
                            "RateDebug",
                            "날짜 파싱 실패: $scheduleDateStr",
                            e
                        )
                        null
                    } ?: continue

                    // 이번 달 일정만 집계
                    if (
                        scheduleDate.before(monthStart) ||
                        scheduleDate.after(monthEnd)
                    ) {
                        continue
                    }

                    val alarmsList = doc.get("alarms") as? List<*>

                    if (!alarmsList.isNullOrEmpty()) {

                        // 알람 시간마다 예정 횟수 1회로 계산
                        for (alarmTime in alarmsList) {

                            monthlyScheduled += 1.0

                            val timeStr = alarmTime.toString().trim()

                            val statusKey =
                                "status_${timeStr.replace(":", "_").replace(" ", "_")}"

                            val statusValue =
                                doc.get(statusKey)?.toString() ?: ""

                            var isCompleted =
                                isTakenStatus(statusValue)

                            // 개별 알람 상태가 완료가 아니면 일반 상태 확인
                            if (!isCompleted) {
                                val generalStatus =
                                    doc.getString("status") ?: ""

                                isCompleted =
                                    isTakenStatus(generalStatus)
                            }

                            if (isCompleted) {
                                monthlyTaken += 1.0
                            }

                            // 해당 날짜가 속한 주차에 반영
                            addToWeeklyStats(
                                scheduleDate = scheduleDate,
                                isCompleted = isCompleted,
                                weeklyStats = weeklyStats,
                                dateFormat = dateFormat
                            )
                        }

                    } else {

                        // 알람이 없는 복용 일정은 일정 하나를 기준으로 계산
                        monthlyScheduled += 1.0

                        val status =
                            doc.getString("status") ?: ""

                        val isCompleted =
                            isTakenStatus(status)

                        if (isCompleted) {
                            monthlyTaken += 1.0
                        }

                        addToWeeklyStats(
                            scheduleDate = scheduleDate,
                            isCompleted = isCompleted,
                            weeklyStats = weeklyStats,
                            dateFormat = dateFormat
                        )
                    }
                }

                // 월간 복용이행률
                val monthlyRate =
                    if (monthlyScheduled > 0.0) {
                        (monthlyTaken / monthlyScheduled) * 100.0
                    } else {
                        0.0
                    }

                // 주차별 복용이행률
                val finalWeeklyList =
                    ArrayList<HashMap<String, Any>>()

                for (weekMap in weeklyStats) {

                    val scheduled =
                        weekMap["scheduled"] as Double

                    val taken =
                        weekMap["taken"] as Double

                    val weeklyRate =
                        if (scheduled > 0.0) {
                            (taken / scheduled) * 100.0
                        } else {
                            0.0
                        }

                    val resultMap = HashMap<String, Any>()

                    resultMap["startdate"] =
                        weekMap["startdate"]!!

                    resultMap["enddate"] =
                        weekMap["enddate"]!!

                    resultMap["rate"] = weeklyRate

                    finalWeeklyList.add(resultMap)
                }

                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                Log.d(
                    "RateDebug",
                    "UID: $userId / " +
                            "이번 달 예정 횟수: $monthlyScheduled / " +
                            "완료 횟수: $monthlyTaken / " +
                            "월간 복용률: $monthlyRate%"
                )

                for ((index, week) in finalWeeklyList.withIndex()) {
                    Log.d(
                        "RateDebug",
                        "${index + 1}주차 복용률: ${week["rate"]}%"
                    )
                }

                displayRate(monthlyRate, finalWeeklyList)
            }
            .addOnFailureListener { e ->

                Log.e(
                    "RateDebug",
                    "Firestore 복용률 조회 실패: ${e.message}",
                    e
                )

                if (!isSameUser(userId)) {
                    return@addOnFailureListener
                }

                displayRate(
                    0.0,
                    createEmptyWeeklyRateList(generateDynamicMonthWeeks())
                )
            }
    }

    // 주차별 예정 횟수와 완료 횟수 누적
    private fun addToWeeklyStats(
        scheduleDate: java.util.Date,
        isCompleted: Boolean,
        weeklyStats: ArrayList<HashMap<String, Any>>,
        dateFormat: SimpleDateFormat
    ) {

        for (weekMap in weeklyStats) {

            val startDate = dateFormat.parse(
                weekMap["startdate"] as String
            )

            val endDate = dateFormat.parse(
                weekMap["enddate"] as String
            )

            if (startDate != null && endDate != null) {

                if (
                    !scheduleDate.before(startDate) &&
                    !scheduleDate.after(endDate)
                ) {

                    val currentScheduled =
                        weekMap["scheduled"] as Double

                    val currentTaken =
                        weekMap["taken"] as Double

                    weekMap["scheduled"] =
                        currentScheduled + 1.0

                    if (isCompleted) {
                        weekMap["taken"] =
                            currentTaken + 1.0
                    }

                    break
                }
            }
        }
    }

    // 주차별 기본 복용률 0% 데이터 생성
    private fun createEmptyWeeklyRateList(
        monthWeeks: ArrayList<HashMap<String, Any>>
    ): ArrayList<HashMap<String, Any>> {

        val result = ArrayList<HashMap<String, Any>>()

        for (week in monthWeeks) {
            val map = HashMap<String, Any>()

            map["startdate"] = week["startdate"]!!
            map["enddate"] = week["enddate"]!!
            map["rate"] = 0.0

            result.add(map)
        }

        return result
    }

    // 현재 로그인 계정이 작업 시작 시점과 같은지 확인
    private fun isSameUser(userId: String): Boolean {
        return auth.currentUser?.uid == userId
    }

    // 로그인 화면으로 이동
    private fun moveToLogin() {
        val intent = android.content.Intent(
            this,
            LoginActivity::class.java
        ).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                    android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    // 복용 완료 상태인지 확인
    private fun isTakenStatus(status: String): Boolean {

        if (status.isBlank()) {
            return false
        }

        val lowerStatus = status.trim().lowercase()

        return lowerStatus == "taken" ||
                lowerStatus == "completed" ||
                lowerStatus == "complete" ||
                lowerStatus == "done" ||
                lowerStatus == "true" ||
                status.contains("완료", true) ||
                status.contains("성공", true)
    }

    // 이번 달을 월요일~일요일 기준 주차로 나누기
    // 월초와 월말의 일부 날짜도 누락하지 않음

    private fun generateDynamicMonthWeeks(): ArrayList<HashMap<String, Any>> {

        val resultList = ArrayList<HashMap<String, Any>>()

        val dateFormat =
            SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)

        val calendar = Calendar.getInstance()

        // 이번 달 1일
        calendar.set(Calendar.DAY_OF_MONTH, 1)
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)

        // 이번 달 마지막 날
        val monthEndCalendar = calendar.clone() as Calendar

        monthEndCalendar.set(
            Calendar.DAY_OF_MONTH,
            monthEndCalendar.getActualMaximum(Calendar.DAY_OF_MONTH)
        )

        monthEndCalendar.set(Calendar.HOUR_OF_DAY, 23)
        monthEndCalendar.set(Calendar.MINUTE, 59)
        monthEndCalendar.set(Calendar.SECOND, 59)
        monthEndCalendar.set(Calendar.MILLISECOND, 999)

        // 이번 달 첫 번째 월요일 찾기
        while (calendar.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
            calendar.add(Calendar.DAY_OF_MONTH, 1)
        }

        // 월요일부터 일요일까지 주차 생성
        while (!calendar.time.after(monthEndCalendar.time)) {

            val weekStart = calendar.clone() as Calendar

            val weekEnd = calendar.clone() as Calendar
            weekEnd.add(Calendar.DAY_OF_MONTH, 6)

            // 이번 달 마지막 날을 넘어가면 월말까지만 표시
            if (weekEnd.time.after(monthEndCalendar.time)) {
                weekEnd.time = monthEndCalendar.time
            }

            val item = HashMap<String, Any>()

            item["startdate"] =
                dateFormat.format(weekStart.time)

            item["enddate"] =
                dateFormat.format(weekEnd.time)

            resultList.add(item)

            // 다음 주 월요일
            calendar.add(Calendar.DAY_OF_MONTH, 7)
        }

        return resultList
    }


    // 월간 복용률과 주차별 복용률 화면 표시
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

    // 주차별 막대그래프 생성
    private fun buildWeeklyBarCharts(
        weeklyList: ArrayList<HashMap<String, Any>>
    ) {

        weeklyBarContainer.removeAllViews()

        for (i in weeklyList.indices) {

            val item = weeklyList[i]

            val start =
                item["startdate"] as? String ?: ""

            val end =
                item["enddate"] as? String ?: ""

            val weekTitle =
                "${i + 1}주차 ($start ~ $end)"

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
