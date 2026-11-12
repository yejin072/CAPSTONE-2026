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

        displayRate(0.0, createEmptyWeeklyList(generateMonthlyWeeks()))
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

    // 이번 달의 완전한 월요일~일요일 주차를 생성한다.
    private fun generateMonthlyWeeks(): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()

        val now = Calendar.getInstance()
        val month = now.get(Calendar.MONTH)
        val year = now.get(Calendar.YEAR)

        val calendar = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
        }

        while (calendar.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
            calendar.add(Calendar.DAY_OF_MONTH, 1)
        }

        while (
            calendar.get(Calendar.MONTH) == month &&
            calendar.get(Calendar.YEAR) == year
        ) {
            val start = calendar.clone() as Calendar
            val end = calendar.clone() as Calendar
            end.add(Calendar.DAY_OF_MONTH, 6)

            if (
                end.get(Calendar.MONTH) != month ||
                end.get(Calendar.YEAR) != year
            ) {
                break
            }

            result.add(
                Pair(
                    formatDate(start.time),
                    formatDate(end.time)
                )
            )

            calendar.add(Calendar.DAY_OF_MONTH, 7)
        }

        return result
    }

    // 월간 통계는 해당 월 1일~말일 전체를 사용한다.
    private fun getCurrentMonthRange(): Pair<String, String> {
        val startCalendar = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
        }

        val endCalendar = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
        }

        return Pair(
            formatDate(startCalendar.time),
            formatDate(endCalendar.time)
        )
    }

    // 저장된 scheduleDates 또는 startDate~endDate에서
    // 통계 기간에 해당하는 날짜를 가져온다.
    // 미래 날짜도 분모 집계를 위해 포함한다.
    private fun getScheduleDates(
        doc: DocumentSnapshot,
        reportStart: String,
        reportEnd: String
    ): List<String> {

        if (reportStart > reportEnd) return emptyList()

        val savedDates = (doc.get("scheduleDates") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.filter { it.isNotBlank() && parseDate(it) != null }
            ?.distinct()

        if (!savedDates.isNullOrEmpty()) {
            return savedDates
                .filter { it >= reportStart && it <= reportEnd }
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
            time = if (startDate.before(rangeStart)) rangeStart else startDate
        }

        val end = Calendar.getInstance().apply {
            time = if (endDate.after(rangeEnd)) rangeEnd else endDate
        }

        if (start.time.after(end.time)) return emptyList()

        val result = mutableListOf<String>()

        while (!start.time.after(end.time)) {
            result.add(formatDate(start.time))
            start.add(Calendar.DAY_OF_MONTH, 1)
        }

        return result
    }

    private fun getMedicineAlarmTimes(doc: DocumentSnapshot): List<String> {
        val alarms = (doc.get("alarms") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() && it != "시간 미정" }
            ?.distinct()
            ?: emptyList()

        if (alarms.isNotEmpty()) return alarms

        val scheduleTime = doc.getString("scheduleTime")?.trim()

        return if (!scheduleTime.isNullOrBlank() && scheduleTime != "시간 미정") {
            listOf(scheduleTime)
        } else {
            emptyList()
        }
    }

    // dailyStatus[날짜][원래 알람 시간]을 확인한다.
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
            ?.uppercase(Locale.KOREA)
            ?: ""
    }

    // 삭제된 원래 알람 또는 변경된 알람은 집계에서 제외한다.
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
                (!changedTime.isNullOrBlank() && changedTime in deletedTimes)
    }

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

    private fun calculateRateFromSchedules() {
        val userId = auth.currentUser?.uid ?: run {
            moveToLogin()
            return
        }

        val weeks = generateMonthlyWeeks()
        val today = todayString()

        // 월간 통계 범위: 해당 월 1일~말일 전체
        val (monthStart, monthEnd) = getCurrentMonthRange()

        // 주간 통계는 각 주차별로 별도 집계한다.
        val weeklyScheduled = MutableList(weeks.size) { 0 }
        val weeklyTaken = MutableList(weeks.size) { 0 }

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->
                if (!isSameUser(userId)) return@addOnSuccessListener

                var monthlyScheduled = 0
                var monthlyTaken = 0

                Log.d(
                    "RateDebug",
                    "조회된 일정 수=${documents.size()}, " +
                            "월간 기간=$monthStart~$monthEnd, 오늘=$today"
                )

                for (doc in documents) {
                    if (doc.getString("userId") != userId) continue

                    val type = doc.getString("type") ?: ""
                    if (!type.equals("medicine", ignoreCase = true)) {
                        continue
                    }

                    val alarms = getMedicineAlarmTimes(doc)
                    if (alarms.isEmpty()) continue

                    // 월 전체 날짜를 가져오므로 미래 일정도 포함된다.
                    val dates = getScheduleDates(
                        doc = doc,
                        reportStart = monthStart,
                        reportEnd = monthEnd
                    )

                    for (date in dates) {
                        val weekIndex = weeks.indexOfFirst {
                            date >= it.first && date <= it.second
                        }

                        for (originalTime in alarms) {

                            if (isDeletedAlarm(doc, date, originalTime)) {
                                continue
                            }

                            val status = getDailyStatus(
                                doc,
                                date,
                                originalTime
                            )

                            if (status == "DELETED") {
                                continue
                            }

                            // 1. 월간 분모: 해당 월에 예정된 모든 유효 알람
                            // 미래 날짜도 포함한다.
                            monthlyScheduled++

                            // 2. 월간 분자: 오늘까지 실제 완료된 알람만 포함
                            if (date <= today && status == "COMPLETED") {
                                monthlyTaken++
                            }

                            // 3. 주간 분모와 분자도 별도로 집계한다.
                            // 기존 주간 차트에 해당하는 날짜만 반영한다.
                            if (weekIndex != -1) {
                                weeklyScheduled[weekIndex]++

                                if (date <= today && status == "COMPLETED") {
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

                // 월간 달성률 = 월간 완료 횟수 / 월간 예정 횟수 * 100
                val monthlyRate = if (monthlyScheduled > 0) {
                    monthlyTaken.toDouble() / monthlyScheduled.toDouble() * 100.0
                } else {
                    0.0
                }

                val finalWeeklyList = ArrayList<HashMap<String, Any>>()
                val firestoreWeeklyStats = hashMapOf<String, Any>()

                for (index in weeks.indices) {
                    val weekScheduled = weeklyScheduled[index]
                    val weekTaken = weeklyTaken[index]

                    val weekRate = if (weekScheduled > 0) {
                        weekTaken.toDouble() / weekScheduled.toDouble() * 100.0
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
                    firestoreWeeklyStats["week${index + 1}"] = weeklyData

                    Log.d(
                        "RateDebug",
                        "${index + 1}주차: 예정=$weekScheduled, 완료=$weekTaken, " +
                                "달성률=${weekRate.roundToInt()}%"
                    )
                }

                if (!isSameUser(userId)) return@addOnSuccessListener

                displayRate(monthlyRate, finalWeeklyList)

                val monthlyRateInt = monthlyRate
                    .roundToInt()
                    .coerceIn(0, 100)

                Log.d(
                    "RateDebug",
                    "월간 결과: 기간=$monthStart~$monthEnd, " +
                            "예정=$monthlyScheduled, 완료=$monthlyTaken, " +
                            "달성률=$monthlyRateInt%"
                )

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
                        Log.d("RateDebug", "달성률 Firestore 저장 성공")
                    }
                    .addOnFailureListener { e ->
                        Log.e("RateDebug", "달성률 Firestore 저장 실패", e)
                    }
            }
            .addOnFailureListener { e ->
                Log.e("RateDebug", "복약 일정 조회 실패", e)
            }
    }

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

    private fun buildWeeklyBarCharts(
        weeklyList: ArrayList<HashMap<String, Any>>
    ) {
        weeklyBarContainer.removeAllViews()

        for (index in weeklyList.indices) {
            val item = weeklyList[index]

            val start = item["startdate"] as? String ?: ""
            val end = item["enddate"] as? String ?: ""

            val rate = ((item["rate"] as? Number)?.toDouble() ?: 0.0)
                .coerceIn(0.0, 100.0)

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
                setTypeface(null, android.graphics.Typeface.BOLD)

                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }

            val rateLabel = TextView(this).apply {
                text = "${rate.roundToInt()}%"
                textSize = 18f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.parseColor("#2B3E88"))
            }

            header.addView(weekLabel)
            header.addView(rateLabel)
            weekLayout.addView(header)

            // 주차 제목, 퍼센트, 막대만 표시한다.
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
