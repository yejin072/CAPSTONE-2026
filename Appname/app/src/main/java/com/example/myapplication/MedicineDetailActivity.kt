package com.example.myapplication

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.Calendar
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class MedicineDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MEDICINE_CODE = "medicineCode"
        const val EXTRA_MEDICINE_POSITION = "medicinePosition"
        const val EXTRA_MEDICINE_NAME = "medicineName"
        const val EXTRA_DOSAGE = "dosage"
        const val EXTRA_FREQUENCY = "frequency"
        const val EXTRA_DAYS = "days"
        const val EXTRA_DOSE_TIMES = "doseTimes"
        const val EXTRA_START_DATE = "startDate"
        const val EXTRA_END_DATE = "endDate"
    }

    private lateinit var inputMedicineName: EditText
    private lateinit var btnClearName: ImageButton
    private lateinit var btnBack: ImageButton
    private lateinit var btnConfirm: Button

    private lateinit var startDateText: TextView
    private lateinit var endDateText: TextView
    private lateinit var btnStartDate: LinearLayout
    private lateinit var btnEndDate: LinearLayout

    private lateinit var btnFrequency: LinearLayout
    private lateinit var frequencyText: TextView
    private lateinit var frequencyOptions: LinearLayout

    private lateinit var timeCardContainer: LinearLayout

    // 복용 횟수는 이 목록의 개수로 결정하고, 각 시간은 별도로 수정한다.
    private val timeList = mutableListOf(DoseTime(8, 0))

    private data class DoseTime(val hour: Int, val minute: Int)

    private val maximumDoseTimes = 6

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_medicine_detail)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        inputMedicineName = findViewById(R.id.inputMedicineName)
        btnClearName = findViewById(R.id.btnClearName)
        btnBack = findViewById(R.id.btnBack)
        btnConfirm = findViewById(R.id.btnConfirm)

        startDateText = findViewById(R.id.startDateText)
        endDateText = findViewById(R.id.endDateText)
        btnStartDate = findViewById(R.id.btnStartDate)
        btnEndDate = findViewById(R.id.btnEndDate)

        btnFrequency = findViewById(R.id.btnFrequency)
        frequencyText = findViewById(R.id.frequencyText)
        frequencyOptions = findViewById(R.id.frequencyOptions)

        timeCardContainer = findViewById(R.id.timeCardContainer)

        btnBack.setOnClickListener { finish() }

        btnClearName.setOnClickListener { inputMedicineName.text.clear() }

        btnConfirm.setOnClickListener { returnEditedMedicine() }

        btnStartDate.setOnClickListener { showDatePicker(startDateText) }
        btnEndDate.setOnClickListener { showDatePicker(endDateText) }

        btnFrequency.setOnClickListener {
            frequencyOptions.visibility =
                if (frequencyOptions.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        setupFrequencyOptions()
        populateFromOcrResult()
        renderTimeCards()
    }

    private fun populateFromOcrResult() {
        val medicineName = intent.getStringExtra(EXTRA_MEDICINE_NAME).orEmpty()
        if (medicineName.isNotBlank()) {
            inputMedicineName.setText(medicineName)
        }

        val frequency = intent.getIntExtra(EXTRA_FREQUENCY, 0)
        setDoseTimeCount(frequency.takeIf { it > 0 } ?: 1)
        intent.getStringArrayListExtra(EXTRA_DOSE_TIMES)
            ?.mapNotNull(::parseDoseTime)
            ?.takeIf { it.isNotEmpty() }
            ?.let { savedTimes ->
                timeList.clear()
                timeList.addAll(savedTimes.take(maximumDoseTimes))
                frequencyText.text = "하루 ${timeList.size}회"
            }

        val calendar = Calendar.getInstance()
        val days = intent.getIntExtra(EXTRA_DAYS, 0)
        if (days > 0) {
            calendar.add(Calendar.DAY_OF_YEAR, days - 1)
        }
        startDateText.text = intent.getStringExtra(EXTRA_START_DATE)
            ?.takeIf { it.isNotBlank() }
            ?: formatDate(Calendar.getInstance())
        endDateText.text = intent.getStringExtra(EXTRA_END_DATE)
            ?.takeIf { it.isNotBlank() }
            ?: formatDate(calendar)
    }

    private fun formatDate(calendar: Calendar): String = String.format(
        "%04d-%02d-%02d",
        calendar.get(Calendar.YEAR),
        calendar.get(Calendar.MONTH) + 1,
        calendar.get(Calendar.DAY_OF_MONTH)
    )

    // 날짜 선택 팝업
    private fun showDatePicker(targetText: TextView) {
        val calendar = Calendar.getInstance()
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH)
        val day = calendar.get(Calendar.DAY_OF_MONTH)

        DatePickerDialog(this, { _, selectedYear, selectedMonth, selectedDay ->
            val formatted = String.format(
                "%04d-%02d-%02d", selectedYear, selectedMonth + 1, selectedDay
            )
            targetText.text = formatted
        }, year, month, day).show()
    }

    // 복용 횟수 옵션을 고르면 시간 카드 수도 함께 맞춘다.
    private fun setupFrequencyOptions() {
        val option1 = findViewById<TextView>(R.id.option1)
        val option2 = findViewById<TextView>(R.id.option2)
        val option3 = findViewById<TextView>(R.id.option3)
        val option4 = findViewById<TextView>(R.id.option4)
        val option5 = findViewById<TextView>(R.id.option5)
        val option6 = findViewById<TextView>(R.id.option6)

        val options = listOf(option1, option2, option3, option4, option5, option6)
        options.forEach { option ->
            option.setOnClickListener {
                val selectedCount = option.text.toString()
                    .filter { it.isDigit() }
                    .toIntOrNull() ?: 1
                setDoseTimeCount(selectedCount)
                frequencyOptions.visibility = View.GONE
            }
        }
    }

    private fun setDoseTimeCount(requestedCount: Int) {
        val count = requestedCount.coerceIn(1, maximumDoseTimes)
        while (timeList.size > count) {
            timeList.removeAt(timeList.lastIndex)
        }
        while (timeList.size < count) {
            when (timeList.size) {
                0 -> timeList.add(DoseTime(8, 0))
                1 -> timeList.add(DoseTime(18, 0))
                2 -> timeList.add(1, DoseTime(12, 0))
                3 -> timeList.add(DoseTime(21, 0))
                4 -> timeList.add(2, DoseTime(15, 0))
                else -> timeList.add(1, DoseTime(10, 0))
            }
        }
        frequencyText.text = "하루 ${timeList.size}회"
        renderTimeCards()
    }

    // 시간 카드들을 화면에 그려주는 함수 (호출할 때마다 새로 그림)
    private fun renderTimeCards() {
        timeCardContainer.removeAllViews()

        // 등록된 시간 카드들
        for ((index, time) in timeList.withIndex()) {
            val cardView = LayoutInflater.from(this)
                .inflate(R.layout.item_time_card, timeCardContainer, false)
            cardView.findViewById<TextView>(R.id.timePeriodText).text =
                if (time.hour < 12) "오전" else "오후"
            cardView.findViewById<TextView>(R.id.timeValueText).text = formatTime(time)
            cardView.setOnClickListener { editTime(index) }
            cardView.findViewById<TextView>(R.id.btnRemoveTime).apply {
                visibility = if (timeList.size > 1) View.VISIBLE else View.GONE
                setOnClickListener {
                    timeList.removeAt(index)
                    setDoseTimeCount(timeList.size)
                }
            }
            timeCardContainer.addView(cardView)
        }

        // 맨 끝에 "+" 추가 카드
        val addCardView = LayoutInflater.from(this)
            .inflate(R.layout.item_add_time_card, timeCardContainer, false)
        val canAddTime = timeList.size < maximumDoseTimes
        addCardView.visibility = if (canAddTime) View.VISIBLE else View.GONE
        addCardView.setOnClickListener { if (canAddTime) setDoseTimeCount(timeList.size + 1) }
        timeCardContainer.addView(addCardView)
    }

    private fun editTime(index: Int) {
        val currentTime = timeList[index]
        android.app.TimePickerDialog(
            this,
            { _, selectedHour, selectedMinute ->
                timeList[index] = DoseTime(selectedHour, selectedMinute)
                renderTimeCards()
            },
            currentTime.hour,
            currentTime.minute,
            false
        ).show()
    }

    private fun formatTime(time: DoseTime): String {
        val displayHour = when {
            time.hour % 12 == 0 -> 12
            else -> time.hour % 12
        }
        return String.format("%d:%02d", displayHour, time.minute)
    }

    private fun parseDoseTime(value: String): DoseTime? {
        val parts = value.split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return DoseTime(hour, minute)
    }

    private fun returnEditedMedicine() {
        val result = Intent().apply {
            putExtra(EXTRA_MEDICINE_POSITION, intent.getIntExtra(EXTRA_MEDICINE_POSITION, -1))
            putExtra(EXTRA_MEDICINE_CODE, intent.getStringExtra(EXTRA_MEDICINE_CODE).orEmpty())
            putExtra(EXTRA_MEDICINE_NAME, inputMedicineName.text.toString())
            putExtra(EXTRA_DOSAGE, intent.getStringExtra(EXTRA_DOSAGE).orEmpty())
            putExtra(EXTRA_FREQUENCY, timeList.size)
            putExtra(EXTRA_START_DATE, startDateText.text.toString())
            putExtra(EXTRA_END_DATE, endDateText.text.toString())
            val selectedDays = runCatching {
                val start = LocalDate.parse(startDateText.text.toString())
                val end = LocalDate.parse(endDateText.text.toString())
                ChronoUnit.DAYS.between(start, end).toInt() + 1
            }.getOrNull()?.takeIf { it > 0 }
                ?: intent.getIntExtra(EXTRA_DAYS, 0)
            putExtra(EXTRA_DAYS, selectedDays)
            putStringArrayListExtra(
                EXTRA_DOSE_TIMES,
                ArrayList(timeList.map { String.format("%02d:%02d", it.hour, it.minute) })
            )
        }
        setResult(RESULT_OK, result)
        finish()
    }
}
