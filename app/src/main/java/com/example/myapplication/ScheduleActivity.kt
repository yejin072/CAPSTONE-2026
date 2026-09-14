package com.example.myapplication

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.Calendar
import android.content.Intent

class ScheduleActivity : AppCompatActivity() {

    private lateinit var monthYearText: TextView
    private lateinit var calendarGrid: LinearLayout
    private lateinit var weekdayHeader: LinearLayout
    private lateinit var scheduleListContainer: LinearLayout

    // 지금 보고 있는 년/월
    private var currentYear = 0
    private var currentMonth = 0  // 1~12

    // 선택된 날짜 (처음엔 오늘)
    private var selectedYear = 0
    private var selectedMonth = 0
    private var selectedDay = 0

    // 임시 테스트 데이터 (나중에 실제 DB 데이터로 교체)
    private val allSchedules = listOf(
        ScheduleItem(2026, 1, 1, "정기 검진", "오전 9:00", "medicine"),
        ScheduleItem(2026, 1, 2, "내과 내원", "오후 1:00", "hospital"),
        ScheduleItem(2026, 1, 2, "혈압약", "오후 12:00", "medicine"),
        ScheduleItem(2026, 1, 8, "병원 내원", "오전 11:00", "hospital"),
        ScheduleItem(2026, 1, 9, "감기약", "오전 8:00", "medicine"),
        ScheduleItem(2026, 1, 11, "혈압약", "오전 8:00", "medicine"),
        ScheduleItem(2026, 1, 12, "혈압약", "오전 8:00", "medicine"),
        ScheduleItem(2026, 1, 13, "혈압약", "오전 8:00", "medicine")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_schedule)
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
            finish()
        }
        findViewById<LinearLayout>(R.id.tabRecord).setOnClickListener {
            startActivity(Intent(this, ConsultationRecordActivity::class.java))
        }
        findViewById<LinearLayout>(R.id.tabMyInfo).setOnClickListener {
            startActivity(Intent(this, MyInfoActivity::class.java))
        }

        setupWeekdayHeader()
        renderCalendar()
        renderScheduleList()
    }

    // 요일 헤더(일~토) 한 번만 그리기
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

    // 한 달 앞/뒤로 이동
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
    }

    // 달력 그리드를 계산해서 화면에 그리는 핵심 함수
    private fun renderCalendar() {
        calendarGrid.removeAllViews()
        monthYearText.text = String.format("%d.%02d", currentYear, currentMonth)

        val calendar = Calendar.getInstance()
        calendar.set(currentYear, currentMonth - 1, 1)

        // 이 달 1일이 무슨 요일인지 (0=일요일 ~ 6=토요일)
        val firstDayOfWeek = calendar.get(Calendar.DAY_OF_WEEK) - 1

        // 이 달이 며칠까지 있는지
        val daysInMonth = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)

        var dayCounter = 1
        var isFirstWeek = true

        // 최대 6주(줄)까지 반복
        for (week in 0 until 6) {
            if (dayCounter > daysInMonth) break

            val weekRow = LinearLayout(this)
            weekRow.orientation = LinearLayout.HORIZONTAL
            weekRow.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )

            for (weekday in 0 until 7) {
                if (isFirstWeek && weekday < firstDayOfWeek) {
                    // 1일 이전의 빈 칸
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

                    // 오늘/선택된 날짜 표시
                    val isSelected = (currentYear == selectedYear && currentMonth == selectedMonth && thisDay == selectedDay)
                    if (isSelected) {
                        dayNumberText.background = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.circle_number_bg)
                        dayNumberText.setTextColor(android.graphics.Color.WHITE)
                    } else {
                        dayNumberText.background = null
                        dayNumberText.setTextColor(android.graphics.Color.parseColor("#1A1A1A"))
                    }

                    // 이 날짜에 해당하는 일정들 찾기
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

    // 선택된 날짜의 일정 리스트를 아래에 그리기
    private fun renderScheduleList() {
        scheduleListContainer.removeAllViews()

        val schedulesForSelectedDay = allSchedules.filter {
            it.year == selectedYear && it.month == selectedMonth && it.day == selectedDay
        }

        for (schedule in schedulesForSelectedDay) {
            val cardView = LayoutInflater.from(this)
                .inflate(R.layout.item_schedule_card, scheduleListContainer, false)

            cardView.findViewById<TextView>(R.id.scheduleTitleText).text = schedule.title
            cardView.findViewById<TextView>(R.id.scheduleTimeText).text = schedule.time
            cardView.findViewById<View>(R.id.scheduleDot).background =
                androidx.core.content.ContextCompat.getDrawable(
                    this,
                    if (schedule.type == "hospital") R.drawable.circle_number_bg else R.drawable.circle_mic_done_bg
                )

            scheduleListContainer.addView(cardView)
        }
    }

    // dp를 px로 변환해주는 도우미 함수
    private fun Int.dpToPx(): Int {
        return (this * resources.displayMetrics.density).toInt()
    }
}