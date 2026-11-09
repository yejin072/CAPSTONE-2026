package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.Calendar
import com.google.firebase.firestore.FirebaseFirestore

// 문서 ID를 함께 보관하는 데이터 클래스 선언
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

    private lateinit var monthYearText: TextView
    private lateinit var calendarGrid: LinearLayout
    private lateinit var weekdayHeader: LinearLayout
    private lateinit var scheduleListContainer: LinearLayout

    private var currentYear = 0
    private var currentMonth = 0
    private var selectedYear = 0
    private var selectedMonth = 0
    private var selectedDay = 0

    // 올바른 데이터 타입(ScheduleItemWithId)으로 리스트 선언
    private val allSchedules = mutableListOf<ScheduleItemWithId>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_schedule)
        enableDoubleBackToExit()

        try {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content)) { v, insets ->
                val systemBars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                v.setPadding(0, systemBars.top, 0, 0)
                insets
            }
            window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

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

            findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

            findViewById<TextView>(R.id.btnPrevMonth).setOnClickListener {
                moveMonth(-1)
            }
            findViewById<TextView>(R.id.btnNextMonth).setOnClickListener {
                moveMonth(1)
            }
            findViewById<TextView>(R.id.btnAddSchedule).setOnClickListener {
                startActivity(Intent(this, ScheduleAddActivity::class.java))
            }

            findViewById<LinearLayout>(R.id.tabHome).setOnClickListener {
                startActivity(Intent(this, HomeActivity::class.java))
                overridePendingTransition(R.anim.tab_enter, R.anim.tab_exit)
                finish()
            }
            findViewById<LinearLayout>(R.id.tabRecord).setOnClickListener {
                startActivity(Intent(this, ConsultationRecordActivity::class.java))
                overridePendingTransition(R.anim.tab_enter, R.anim.tab_exit)
            }
            findViewById<LinearLayout>(R.id.tabMyInfo).setOnClickListener {
                startActivity(Intent(this, MyInfoActivity::class.java))
                overridePendingTransition(R.anim.tab_enter, R.anim.tab_exit)
            }

            setupWeekdayHeader()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onResume() {
        super.onResume()
        loadSchedulesFromFirestore()
    }

    private fun loadSchedulesFromFirestore() {
        val db = FirebaseFirestore.getInstance()
        db.collection("medicationsSchedules")
            .get()
            .addOnSuccessListener { documents ->
                allSchedules.clear()
                for (document in documents) {
                    try {
                        val docId = document.id
                        val title = document.getString("title") ?: "제목 없음"
                        val type = document.getString("type") ?: "hospital"

                        val startDateStr = document.getString("startDate") ?: ""
                        val endDateStr = document.getString("endDate")?.takeIf { it.isNotEmpty() } ?: startDateStr

                        val alarmsList = document.get("alarms") as? List<String>
                        val time = if (!alarmsList.isNullOrEmpty()) {
                            alarmsList.joinToString(", ")
                        } else {
                            document.getString("scheduleTime") ?: "시간 미정"
                        }

                        if (startDateStr.isNotEmpty()) {
                            addScheduleRange(docId, startDateStr, endDateStr, title, time, type)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                renderCalendar()
                renderScheduleList()
            }
            .addOnFailureListener { e ->
                e.printStackTrace()
            }
    }

    private fun addScheduleRange(docId: String, startDateStr: String, endDateStr: String, title: String, time: String, type: String) {
        try {
            val startParts = startDateStr.split("-")
            val endParts = endDateStr.split("-")

            if (startParts.size >= 3 && endParts.size >= 3) {
                val startCal = Calendar.getInstance().apply {
                    set(startParts[0].toInt(), startParts[1].toInt() - 1, startParts[2].toInt())
                }
                val endCal = Calendar.getInstance().apply {
                    set(endParts[0].toInt(), endParts[1].toInt() - 1, endParts[2].toInt())
                }

                while (!startCal.after(endCal)) {
                    val y = startCal.get(Calendar.YEAR)
                    val m = startCal.get(Calendar.MONTH) + 1
                    val d = startCal.get(Calendar.DAY_OF_MONTH)

                    allSchedules.add(ScheduleItemWithId(docId, y, m, d, title, time, type))
                    startCal.add(Calendar.DATE, 1)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun setupWeekdayHeader() {
        val weekdays = listOf("일", "월", "화", "수", "목", "금", "토")
        for (day in weekdays) {
            val textView = TextView(this)
            textView.text = day
            textView.textSize = 13f
            textView.setTextColor(
                if (day == "일") android.graphics.Color.parseColor("#E53935")
                else android.graphics.Color.parseColor("#888888")
            )
            textView.gravity = android.view.Gravity.CENTER
            textView.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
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
        monthYearText.text = String.format("%d.%02d", currentYear, currentMonth)

        val calendar = Calendar.getInstance()
        calendar.set(currentYear, currentMonth - 1, 1)

        val firstDayOfWeek = calendar.get(Calendar.DAY_OF_WEEK) - 1
        val daysInMonth = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)

        var dayCounter = 1
        var isFirstWeek = true

        for (week in 0 until 6) {
            if (dayCounter > daysInMonth) break

            val weekRow = LinearLayout(this)
            weekRow.orientation = LinearLayout.HORIZONTAL
            weekRow.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )

            for (weekday in 0 until 7) {
                if (isFirstWeek && weekday < firstDayOfWeek) {
                    val emptyView = View(this)
                    emptyView.layoutParams = LinearLayout.LayoutParams(0, 52.dpToPx(), 1f)
                    weekRow.addView(emptyView)
                } else if (dayCounter <= daysInMonth) {
                    val dayView = LayoutInflater.from(this)
                        .inflate(R.layout.item_calendar_day, weekRow, false)

                    val dayNumberText = dayView.findViewById<TextView>(R.id.dayNumberText)
                    val dotContainer = dayView.findViewById<LinearLayout>(R.id.dotContainer)
                    val thisDay = dayCounter

                    dayNumberText.text = thisDay.toString()

                    val isSelected = (currentYear == selectedYear && currentMonth == selectedMonth && thisDay == selectedDay)
                    if (isSelected) {
                        dayNumberText.background = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.circle_number_bg)
                        dayNumberText.setTextColor(android.graphics.Color.WHITE)
                    } else {
                        dayNumberText.background = null
                        dayNumberText.setTextColor(android.graphics.Color.parseColor("#1A1A1A"))
                    }

                    val schedulesForDay = allSchedules.filter {
                        it.year == currentYear && it.month == currentMonth && it.day == thisDay
                    }

                    dotContainer.removeAllViews()
                    for (schedule in schedulesForDay) {
                        val dot = View(this)
                        val dotSize = 6.dpToPx()
                        val params = LinearLayout.LayoutParams(dotSize, dotSize)
                        params.marginEnd = 2.dpToPx()
                        dot.layoutParams = params
                        dot.background = androidx.core.content.ContextCompat.getDrawable(
                            this,
                            if (schedule.type == "hospital") R.drawable.circle_number_bg else R.drawable.circle_mic_done_bg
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
                    emptyView.layoutParams = LinearLayout.LayoutParams(0, 52.dpToPx(), 1f)
                    weekRow.addView(emptyView)
                }
            }

            calendarGrid.addView(weekRow)
            isFirstWeek = false
        }
    }

    private fun renderScheduleList() {
        scheduleListContainer.removeAllViews()

        val schedulesForSelectedDay = allSchedules.filter {
            it.year == selectedYear && it.month == selectedMonth && it.day == selectedDay
        }

        for (schedule in schedulesForSelectedDay) {
            if (schedule.type == "medicine" && schedule.time.contains(",")) {
                val alarmTimes = schedule.time.split(",").map { it.trim() }
                for (alarmTime in alarmTimes) {
                    val cardView = LayoutInflater.from(this)
                        .inflate(R.layout.item_schedule_card, scheduleListContainer, false)

                    cardView.findViewById<TextView>(R.id.scheduleTitleText).text = schedule.title
                    cardView.findViewById<TextView>(R.id.scheduleTimeText).text = alarmTime
                    cardView.findViewById<View>(R.id.scheduleDot).background =
                        androidx.core.content.ContextCompat.getDrawable(this, R.drawable.circle_mic_done_bg)

                    // 카드 터치 시 약 이름(schedule.title)을 함께 전달하도록 수정
                    cardView.setOnClickListener {
                        showScheduleManageDialog(schedule.documentId, alarmTime, schedule.title)
                    }

                    scheduleListContainer.addView(cardView)
                }
            } else {
                val cardView = LayoutInflater.from(this)
                    .inflate(R.layout.item_schedule_card, scheduleListContainer, false)

                cardView.findViewById<TextView>(R.id.scheduleTitleText).text = schedule.title
                cardView.findViewById<TextView>(R.id.scheduleTimeText).text = schedule.time
                cardView.findViewById<View>(R.id.scheduleDot).background =
                    androidx.core.content.ContextCompat.getDrawable(
                        this,
                        if (schedule.type == "hospital") R.drawable.circle_number_bg else R.drawable.circle_mic_done_bg
                    )

                // 카드 터치 시 약 이름(schedule.title)을 함께 전달하도록 수정
                cardView.setOnClickListener {
                    showScheduleManageDialog(schedule.documentId, schedule.time, schedule.title)
                }

                scheduleListContainer.addView(cardView)
            }
        }
    }

    // 🎯 [핵심 수정] 약 이름(medicationTitle)을 파라미터로 받아 다이얼로그 버튼 문구를 동적으로 변경
    private fun showScheduleManageDialog(documentId: String, targetTime: String, medicationTitle: String) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_schedule_manage, null)

        val btnDeleteEntireSchedule = dialogView.findViewById<TextView>(R.id.btnDeleteEntireSchedule)
        val btnDeleteSpecificAlarm = dialogView.findViewById<TextView>(R.id.btnDeleteSpecificAlarm)
        val btnEditSchedule = dialogView.findViewById<TextView>(R.id.btnEditSchedule)

        // 🎯 순수 약 이름 추출 후 "약 이름 + 전체 일정 삭제"로 동적 세팅 (예: "클로드페니라민 전체 일정 삭제")
        val cleanName = medicationTitle.substringBefore("(").trim()
        btnDeleteEntireSchedule.text = if (cleanName.isNotBlank()) {
            "$cleanName 전체 일정 삭제"
        } else {
            "전체 일정 삭제"
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))

        // 1. 일정 수정하기 버튼
        btnEditSchedule.setOnClickListener {
            dialog.dismiss()
            val intent = Intent(this, ScheduleAddActivity::class.java).apply {
                putExtra("documentId", documentId)
            }
            startActivity(intent)
        }

        // 2. 현재 시간 일정만 삭제 버튼
        btnDeleteSpecificAlarm.setOnClickListener {
            dialog.dismiss()
            deleteSpecificAlarm(documentId, targetTime)
        }

        // 3. 전체 일정 삭제 버튼
        btnDeleteEntireSchedule.setOnClickListener {
            dialog.dismiss()
            deleteEntireSchedule(documentId)
        }

        dialog.show()
    }

    private fun deleteSpecificAlarm(documentId: String, targetAlarmTime: String) {
        val db = FirebaseFirestore.getInstance()
        val docRef = db.collection("medicationsSchedules").document(documentId)

        docRef.get().addOnSuccessListener { document ->
            val alarmsList = document.get("alarms") as? MutableList<String> ?: mutableListOf()
            alarmsList.remove(targetAlarmTime)

            if (alarmsList.isEmpty()) {
                docRef.delete().addOnSuccessListener { loadSchedulesFromFirestore() }
            } else {
                docRef.update("alarms", alarmsList).addOnSuccessListener { loadSchedulesFromFirestore() }
            }
        }
    }

    private fun deleteEntireSchedule(documentId: String) {
        val db = FirebaseFirestore.getInstance()
        db.collection("medicationsSchedules").document(documentId)
            .delete()
            .addOnSuccessListener {
                loadSchedulesFromFirestore()
            }
    }

    private fun Int.dpToPx(): Int {
        return (this * resources.displayMetrics.density).toInt()
    }
}
