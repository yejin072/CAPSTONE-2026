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
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Calendar
import java.util.HashMap
import java.util.Locale

class RateDetailActivity : AppCompatActivity() {

    private lateinit var tvMonthlyRateCenter: TextView
    private lateinit var tvMonthlyRateText: TextView
    private lateinit var tvMonthlyMessage: TextView
    private lateinit var weeklyBarContainer: LinearLayout
    private lateinit var donutView: DonutView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_rate_detail)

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

        calculateRateFromSchedules()
    }

    private fun calculateRateFromSchedules() {
        val db = FirebaseFirestore.getInstance()

        db.collection("medicationsSchedules")
            .get()
            .addOnSuccessListener { documents ->
                // 1. 이번 달 주차 목록 동적 생성 (1주차 ~ 4주차)
                val monthWeeks = generateDynamicMonthWeeks()

                // 월간(전체) 집계용 변수
                var monthlyScheduled = 0.0
                var monthlyTaken = 0.0

                // 주차별 집계를 위한 데이터 구조 초기화
                val weeklyStats = ArrayList<HashMap<String, Any>>()
                for (w in monthWeeks) {
                    val statsMap = HashMap<String, Any>()
                    statsMap["startdate"] = w["startdate"]!!
                    statsMap["enddate"] = w["enddate"]!!
                    statsMap["scheduled"] = 0.0
                    statsMap["taken"] = 0.0
                    weeklyStats.add(statsMap)
                }

                val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)

                if (!documents.isEmpty) {
                    for (doc in documents) {
                        val type = doc.getString("type") ?: ""
                        if (type.equals("hospital", true) || type.equals("병원", true)) {
                            continue
                        }

                        // 문서에 기록된 날짜 (startDate 또는 scheduleDate)
                        val scheduleDateStr = doc.getString("startDate")
                            ?: doc.getString("scheduleDate")
                            ?: ""

                        val alarmsList = doc.get("alarms") as? List<*>

                        if (alarmsList != null && alarmsList.isNotEmpty()) {
                            for (alarmTime in alarmsList) {
                                monthlyScheduled += 1.0

                                val timeStr = alarmTime.toString().trim()
                                var isCompleted = false

                                for ((key, value) in doc.data) {
                                    if (key.startsWith("status_") && key.contains(timeStr.replace(":", "_").replace(" ", "_"))) {
                                        val statusVal = value?.toString() ?: ""
                                        if (isTakenStatus(statusVal)) {
                                            isCompleted = true
                                            break
                                        }
                                    }
                                }

                                if (!isCompleted) {
                                    val generalStatus = doc.getString("status") ?: ""
                                    if (isTakenStatus(generalStatus)) {
                                        isCompleted = true
                                    }
                                }

                                if (isCompleted) {
                                    monthlyTaken += 1.0
                                }

                                // 🎯 주차별 날짜 범위(startdate ~ enddate)에 매칭하여 해당 주차 분모/분자 누적
                                if (scheduleDateStr.isNotEmpty()) {
                                    try {
                                        val targetDate = dateFormat.parse(scheduleDateStr)
                                        if (targetDate != null) {
                                            for (weekMap in weeklyStats) {
                                                val startDate = dateFormat.parse(weekMap["startdate"] as String)
                                                val endDate = dateFormat.parse(weekMap["enddate"] as String)

                                                if (startDate != null && endDate != null) {
                                                    if (!targetDate.before(startDate) && !targetDate.after(endDate)) {
                                                        val curSched = weekMap["scheduled"] as Double
                                                        val curTaken = weekMap["taken"] as Double
                                                        weekMap["scheduled"] = curSched + 1.0
                                                        if (isCompleted) {
                                                            weekMap["taken"] = curTaken + 1.0
                                                        }
                                                        break
                                                    }
                                                }
                                            }
                                        }
                                    } catch (e: Exception) {
                                        Log.e("RateDebug", "날짜 파싱 에러: ${e.message}")
                                    }
                                }
                            }
                        } else {
                            monthlyScheduled += 1.0
                            val status = doc.getString("status") ?: ""
                            val isCompleted = isTakenStatus(status)
                            if (isCompleted) {
                                monthlyTaken += 1.0
                            }

                            if (scheduleDateStr.isNotEmpty()) {
                                try {
                                    val targetDate = dateFormat.parse(scheduleDateStr)
                                    if (targetDate != null) {
                                        for (weekMap in weeklyStats) {
                                            val startDate = dateFormat.parse(weekMap["startdate"] as String)
                                            val endDate = dateFormat.parse(weekMap["enddate"] as String)
                                            if (startDate != null && endDate != null) {
                                                if (!targetDate.before(startDate) && !targetDate.after(endDate)) {
                                                    val curSched = weekMap["scheduled"] as Double
                                                    val curTaken = weekMap["taken"] as Double
                                                    weekMap["scheduled"] = curSched + 1.0
                                                    if (isCompleted) {
                                                        weekMap["taken"] = curTaken + 1.0
                                                    }
                                                    break
                                                }
                                            }
                                        }
                                    }
                                } catch (e: Exception) {
                                    // 예외 무시
                                }
                            }
                        }
                    }
                }

                // 🎯 1. 월간(이번 달) 통합 복용이행률 연산
                val monthlyRate = if (monthlyScheduled > 0.0) {
                    (monthlyTaken / monthlyScheduled) * 100.0
                } else {
                    0.0
                }

                // 🎯 2. 주차별 개별 복용이행률 연산 (각 주차별 taken / scheduled * 100)
                val finalWeeklyList = ArrayList<HashMap<String, Any>>()
                for (wMap in weeklyStats) {
                    val s = wMap["scheduled"] as Double
                    val t = wMap["taken"] as Double
                    val wRate = if (s > 0.0) (t / s) * 100.0 else 0.0

                    val map = HashMap<String, Any>()
                    map["startdate"] = wMap["startdate"]!!
                    map["enddate"] = wMap["enddate"]!!
                    map["rate"] = wRate
                    finalWeeklyList.add(map)
                }

                Log.d("RateDebug", "월간 복용률: $monthlyRate% | 주차별 연산 완료")
                displayRate(monthlyRate, finalWeeklyList)

            }.addOnFailureListener { e ->
                Log.e("RateDebug", "Firestore 쿼리 실패: ${e.message}")
                displayRate(0.0, arrayListOf())
            }
    }

    private fun isTakenStatus(status: String): Boolean {
        if (status.isEmpty()) return false
        val lowerStatus = status.trim().lowercase()
        return lowerStatus == "taken" ||
                lowerStatus == "completed" ||
                lowerStatus == "complete" ||
                lowerStatus == "done" ||
                lowerStatus == "true" ||
                status.contains("완료", true)
    }

    private fun displayRate(monthlyRate: Double, weeklyList: ArrayList<HashMap<String, Any>>) {
        val rateInt = Math.round(monthlyRate).toInt()
        val formattedMonthly = "$rateInt%"

        tvMonthlyRateCenter.text = formattedMonthly
        tvMonthlyRateText.text = formattedMonthly
        donutView.setPercentage(monthlyRate.toFloat())

        tvMonthlyMessage.text = when {
            monthlyRate >= 90.0 -> "아주 훌륭해요!"
            monthlyRate >= 70.0 -> "잘하고 있어요!"
            monthlyRate > 0.0 -> "조금 더 분발해봐요!"
            else -> "복약 기록을 시작해보세요!"
        }

        buildWeeklyBarCharts(weeklyList)
    }

    private fun generateDynamicMonthWeeks(): ArrayList<HashMap<String, Any>> {
        val resultList = ArrayList<HashMap<String, Any>>()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)

        val cal = Calendar.getInstance()
        cal.set(Calendar.DAY_OF_MONTH, 1)

        while (cal.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }

        for (i in 0 until 4) {
            val weekStartCal = cal.clone() as Calendar
            val startStr = dateFormat.format(weekStartCal.time)

            cal.add(Calendar.DAY_OF_MONTH, 6)
            val endStr = dateFormat.format(cal.time)

            val item = HashMap<String, Any>()
            item["startdate"] = startStr
            item["enddate"] = endStr
            resultList.add(item)

            cal.add(Calendar.DAY_OF_MONTH, 1)
        }

        return resultList
    }

    private fun buildWeeklyBarCharts(weeklyList: ArrayList<HashMap<String, Any>>) {
        weeklyBarContainer.removeAllViews()

        for (i in 0 until weeklyList.size) {
            val item = weeklyList[i]
            val start = item["startdate"] as? String ?: ""
            val end = item["enddate"] as? String ?: ""
            val weekTitle = "${i + 1}주차 ($start ~ $end)"

            val rateObj = item["rate"]
            val rate = if (rateObj is Number) rateObj.toDouble() else 0.0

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
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvRateValue = TextView(this).apply {
                text = "${Math.round(rate).toInt()}%"
                textSize = 18f
                setTypeface(null, android.graphics.Typeface.BOLD)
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

            val fillPercent = if (rate > 100.0) 1.0 else rate / 100.0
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