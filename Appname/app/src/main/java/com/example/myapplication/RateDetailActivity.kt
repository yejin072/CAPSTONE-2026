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
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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

        displayRate(
            0.0,
            createEmptyWeeklyList(generateMonthlyWeeks())
        )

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

    private fun parseDate(value: String): Date? {
        return try {
            dateFormat().parse(value)
        } catch (e: Exception) {
            Log.e("RateDebug", "날짜 파싱 실패: $value", e)
            null
        }
    }

    private fun formatDate(date: Date): String {
        return dateFormat().format(date)
    }

    private fun todayString(): String {
        return formatDate(Date())
    }

    // ---------------------------------------------------------
    // 현재 28일 통계 기간
    // 최초 기준일은 2026-11-30
    // 기준일부터 28일씩 기간을 구분한다.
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
    // 현재 28일 기간을 7일씩 4개 주차로 구분
    // ---------------------------------------------------------

    private fun generateMonthlyWeeks(): List<Pair<String, String>> {

        val (periodStart, _) = getCurrentFourWeekRange()
        val startDate = LocalDate.parse(periodStart)

        return (0 until 4).map { index ->

            val weekStart = startDate.plusDays(index * 7L)
            val weekEnd = weekStart.plusDays(6)

            Pair(
                weekStart.toString(),
                weekEnd.toString()
            )
        }
    }

    // ---------------------------------------------------------
    // 통계 기간에 해당하는 복약 날짜 가져오기
    // scheduleDates가 없으면 startDate~endDate 사용
    // 미래 날짜도 예정 횟수 집계를 위해 포함
    // ---------------------------------------------------------

    private fun getScheduleDates(
        doc: DocumentSnapshot,
        reportStart: String,
        reportEnd: String
    ): List<String> {

        if (reportStart > reportEnd) {
            return emptyList()
        }

        val savedDates = (doc.get("scheduleDates") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.filter {
                it.isNotBlank() && parseDate(it) != null
            }
            ?.distinct()

        if (!savedDates.isNullOrEmpty()) {
            return savedDates
                .filter {
                    it >= reportStart && it <= reportEnd
                }
                .sorted()
        }

        val startString = doc.getString("startDate")
            ?: doc.getString("scheduleDate")
            ?: return emptyList()

        val endString = doc.getString("endDate") ?: startString

        val startDate = parseDate(startString) ?: return emptyList()
        val endDate = parseDate(endString) ?: return emptyList()
        val rangeStart = parseDate(reportStart) ?: return emptyList()
        val rangeEnd = parseDate(reportEnd) ?: return emptyList()

        val start = Calendar.getInstance().apply {
            time = if (startDate.before(rangeStart)) {
                rangeStart
            } else {
                startDate
            }
        }

        val end = Calendar.getInstance().apply {
            time = if (endDate.after(rangeEnd)) {
                rangeEnd
            } else {
                endDate
            }
        }

        if (start.time.after(end.time)) {
            return emptyList()
        }

        val result = mutableListOf<String>()

        while (!start.time.after(end.time)) {
            result.add(formatDate(start.time))
            start.add(Calendar.DAY_OF_MONTH, 1)
        }

        return result
    }

    // ---------------------------------------------------------
    // 복약 알람 시간 가져오기
    // 빈 값, 시간 미정 제외 및 중복 제거
    // ---------------------------------------------------------

    private fun getMedicineAlarmTimes(
        doc: DocumentSnapshot
    ): List<String> {

        val alarms = (doc.get("alarms") as? List<*>)
            ?.mapNotNull { it?.toString()?.trim() }
            ?.filter {
                it.isNotBlank() && it != "시간 미정"
            }
            ?.distinct()
            ?: emptyList()

        if (alarms.isNotEmpty()) {
            return alarms
        }

        val scheduleTime = doc.getString("scheduleTime")?.trim()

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
    // dailyStatus[날짜][원래 알람 시간] 확인
    // ---------------------------------------------------------

    private fun getDailyStatus(
        doc: DocumentSnapshot,
        date: String,
        originalTime: String
    ): String {

        val dailyStatus = doc.get("dailyStatus") as? Map<*, *>
            ?: return ""

        val dateStatus = dailyStatus[date] as? Map<*, *>
            ?: return ""

        return dateStatus[originalTime]
            ?.toString()
            ?.trim()
            ?.uppercase(Locale.ROOT)
            ?: ""
    }

    // ---------------------------------------------------------
    // 삭제된 원래 알람 또는 변경된 알람 확인
    // ---------------------------------------------------------

    private fun isDeletedAlarm(
        doc: DocumentSnapshot,
        date: String,
        originalTime: String
    ): Boolean {

        val deletedAlarms = doc.get("deletedAlarms") as? Map<*, *>

        val deletedTimes = (deletedAlarms?.get(date) as? List<*>)
            ?.mapNotNull { it?.toString() }
            ?: emptyList()

        val overrides = doc.get("dailyAlarmOverrides") as? Map<*, *>
        val dateOverrides = overrides?.get(date) as? Map<*, *>
        val changedTime = dateOverrides?.get(originalTime)?.toString()

        return originalTime in deletedTimes ||
                (
                        !changedTime.isNullOrBlank() &&
                                changedTime in deletedTimes
                        )
    }

    // ---------------------------------------------------------
    // 초기 주간 통계 목록 생성
    // ---------------------------------------------------------

    private fun createEmptyWeeklyList(
        weeks: List<Pair<String, String>>
    ): ArrayList<HashMap<String, Any>> {

        val result = ArrayList<HashMap<String, Any>>()

        for (week in weeks) {
            result.add(
                hashMapOf(
                    "startdate" to week.first,
                    "enddate" to week.second,
                    "scheduled" to 0,
                    "taken" to 0,
                    "rate" to 0.0
                )
            )
        }

        return result
    }

    // ---------------------------------------------------------
    // 복약률 계산
    // ---------------------------------------------------------

    private fun calculateRateFromSchedules() {

        val userId = auth.currentUser?.uid ?: run {
            moveToLogin()
            return
        }

        val weeks = generateMonthlyWeeks()
        val today = todayString()

        // 현재 28일 전체 기간
        val (periodStart, periodEnd) = getCurrentFourWeekRange()

        val weeklyScheduled = MutableList(4) { 0 }
        val weeklyTaken = MutableList(4) { 0 }

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                var monthlyScheduled = 0
                var monthlyTaken = 0

                for (doc in documents) {

                    if (doc.getString("userId") != userId) {
                        continue
                    }

                    // medicine과 약 유형 모두 허용
                    val type = doc.getString("type")
                        ?.trim()
                        ?.lowercase(Locale.ROOT)

                    if (type != "medicine" && type != "약") {
                        continue
                    }

                    val alarms = getMedicineAlarmTimes(doc)

                    if (alarms.isEmpty()) {
                        continue
                    }

                    // 현재 28일 기간의 복약 날짜
                    val dates = getScheduleDates(
                        doc = doc,
                        reportStart = periodStart,
                        reportEnd = periodEnd
                    )

                    for (date in dates) {

                        val weekIndex = weeks.indexOfFirst {
                            date >= it.first && date <= it.second
                        }

                        for (originalTime in alarms) {

                            // 삭제된 알람은 집계하지 않음
                            if (isDeletedAlarm(doc, date, originalTime)) {
                                continue
                            }

                            val status = getDailyStatus(
                                doc,
                                date,
                                originalTime
                            )

                            // DELETED만 제외
                            // DELAYED는 예정 횟수에 포함하고 완료에는 포함하지 않음
                            if (status == "DELETED") {
                                continue
                            }

                            // 전체 28일 예정 횟수
                            monthlyScheduled++

                            // 오늘까지 실제 완료된 알람만 완료 횟수에 포함
                            if (
                                date <= today &&
                                status == "COMPLETED"
                            ) {
                                monthlyTaken++
                            }

                            // 주차별 통계
                            if (weekIndex != -1) {

                                weeklyScheduled[weekIndex]++

                                if (
                                    date <= today &&
                                    status == "COMPLETED"
                                ) {
                                    weeklyTaken[weekIndex]++
                                }
                            }

                            Log.d(
                                "RateDebug",
                                "집계: 날짜=$date, 시간=$originalTime, " +
                                        "상태=$status, 주차=${weekIndex + 1}, " +
                                        "오늘=$today"
                            )
                        }
                    }
                }

                // -------------------------------------------------
                // 전체 28일 복약률
                // -------------------------------------------------

                val monthlyRate = if (monthlyScheduled > 0) {
                    monthlyTaken.toDouble() /
                            monthlyScheduled.toDouble() * 100.0
                } else {
                    0.0
                }

                val finalWeeklyList =
                    ArrayList<HashMap<String, Any>>()

                val firestoreWeeklyStats = hashMapOf<String, Any>()

                // -------------------------------------------------
                // 주차별 복약률
                // -------------------------------------------------

                for (index in weeks.indices) {

                    val weekScheduled = weeklyScheduled[index]
                    val weekTaken = weeklyTaken[index]

                    val weekRate = if (weekScheduled > 0) {
                        weekTaken.toDouble() /
                                weekScheduled.toDouble() * 100.0
                    } else {
                        0.0
                    }

                    val start = weeks[index].first
                    val end = weeks[index].second

                    val weeklyData = hashMapOf<String, Any>(
                        "startdate" to start,
                        "enddate" to end,
                        "scheduled" to weekScheduled,
                        "taken" to weekTaken,
                        "rate" to weekRate
                    )

                    finalWeeklyList.add(weeklyData)

                    firestoreWeeklyStats["week${index + 1}"] =
                        weeklyData

                    Log.d(
                        "RateDebug",
                        "${index + 1}주차: 예정=$weekScheduled, " +
                                "완료=$weekTaken, " +
                                "달성률=${weekRate.roundToInt()}%"
                    )
                }

                // 계정 변경 여부 재확인
                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                // -------------------------------------------------
                // 화면에 복약률 표시
                // -------------------------------------------------

                displayRate(monthlyRate, finalWeeklyList)

                val monthlyRateInt = monthlyRate
                    .roundToInt()
                    .coerceIn(0, 100)

                Log.d(
                    "RateDebug",
                    "4주 전체 결과: 기간=$periodStart~$periodEnd, " +
                            "예정=$monthlyScheduled, 완료=$monthlyTaken, " +
                            "달성률=$monthlyRateInt%"
                )

                // -------------------------------------------------
                // Firestore 저장
                // -------------------------------------------------

                val rateData = hashMapOf<String, Any>(
                    "userId" to userId,
                    "monthlyScheduled" to monthlyScheduled,
                    "monthlyTaken" to monthlyTaken,
                    "monthlyRate" to monthlyRateInt,
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "weeklyStats" to firestoreWeeklyStats
                )

                db.collection("medicationrates")
                    .document(userId)
                    .set(rateData, SetOptions.merge())
                    .addOnSuccessListener {
                        Log.d(
                            "RateDebug",
                            "달성률 Firestore 저장 성공"
                        )
                    }
                    .addOnFailureListener { e ->
                        Log.e(
                            "RateDebug",
                            "달성률 Firestore 저장 실패",
                            e
                        )
                    }
            }
            .addOnFailureListener { e ->
                Log.e(
                    "RateDebug",
                    "복약 일정 조회 실패",
                    e
                )
            }
    }

    // ---------------------------------------------------------
    // 전체 복약률 표시
    // ---------------------------------------------------------

    private fun displayRate(
        monthlyRate: Double,
        weeklyList: ArrayList<HashMap<String, Any>>
    ) {

        val safeRate = monthlyRate.coerceIn(0.0, 100.0)
        val rateInt = safeRate.roundToInt()
        val formattedRate = "$rateInt%"

        tvMonthlyRateCenter.text = formattedRate
        tvMonthlyRateText.text = formattedRate

        donutView.setPercentage(safeRate.toFloat())

        tvMonthlyMessage.text = when {
            safeRate >= 90.0 -> "아주 훌륭해요!"
            safeRate >= 70.0 -> "잘하고 있어요!"
            safeRate > 0.0 -> "조금 더 분발해봐요!"
            else -> "복약 기록을 시작해보세요!"
        }

        buildWeeklyBarCharts(weeklyList)
    }

    // ---------------------------------------------------------
    // 주간 복약률 막대 차트 생성
    // ---------------------------------------------------------

    private fun buildWeeklyBarCharts(
        weeklyList: ArrayList<HashMap<String, Any>>
    ) {

        weeklyBarContainer.removeAllViews()

        for (index in weeklyList.indices) {

            val item = weeklyList[index]

            val start = item["startdate"] as? String ?: ""
            val end = item["enddate"] as? String ?: ""

            val rate = (
                    (item["rate"] as? Number)?.toDouble() ?: 0.0
                    ).coerceIn(0.0, 100.0)

            val weekLayout = LinearLayout(this).apply {

                orientation = LinearLayout.VERTICAL

                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 0, 0, 85)
                }
            }

            val header = LinearLayout(this).apply {

                orientation = LinearLayout.HORIZONTAL

                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 0, 0, 14)
                }
            }

            val weekLabel = TextView(this).apply {

                text = "${index + 1}주차 ($start ~ $end)"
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

            val rateLabel = TextView(this).apply {

                text = "${rate.roundToInt()}%"
                textSize = 18f

                setTypeface(
                    null,
                    android.graphics.Typeface.BOLD
                )

                setTextColor(Color.parseColor("#2B3E88"))
            }

            header.addView(weekLabel)
            header.addView(rateLabel)

            weekLayout.addView(header)

            // 주간 복약률 막대 배경
            val track = LinearLayout(this).apply {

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

            val fillRatio = (rate / 100.0).toFloat()
            val emptyRatio = 1f - fillRatio

            // 달성률에 해당하는 막대
            if (fillRatio > 0f) {

                val fill = LinearLayout(this).apply {

                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        fillRatio
                    )

                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 13f
                        setColor(Color.parseColor("#2B3E88"))
                    }
                }

                track.addView(fill)
            }

            // 남은 영역
            if (emptyRatio > 0f) {

                val empty = LinearLayout(this).apply {

                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        emptyRatio
                    )
                }

                track.addView(empty)
            }

            weekLayout.addView(track)
            weeklyBarContainer.addView(weekLayout)
        }
    }
}
