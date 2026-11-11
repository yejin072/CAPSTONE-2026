package com.example.myapplication

import android.app.DatePickerDialog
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

class MedicineDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MEDICINE_CODE = "medicineCode"
        const val EXTRA_MEDICINE_NAME = "medicineName"
        const val EXTRA_DOSAGE = "dosage"
        const val EXTRA_FREQUENCY = "frequency"
        const val EXTRA_DAYS = "days"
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

    // 임시로 관리하는 시간 리스트 (오전/오후, 시:분)
    private val timeList = mutableListOf(
        Pair("오전", "9:00")
    )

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

        btnConfirm.setOnClickListener { finish() }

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
        if (frequency > 0) {
            frequencyText.text = "하루 ${frequency}회"
        }

        val calendar = Calendar.getInstance()
        val startDate = formatDate(calendar)
        startDateText.text = startDate

        val days = intent.getIntExtra(EXTRA_DAYS, 0)
        if (days > 0) {
            calendar.add(Calendar.DAY_OF_YEAR, days - 1)
        }
        endDateText.text = formatDate(calendar)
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

    // 복용 횟수 옵션 클릭 처리
    private fun setupFrequencyOptions() {
        val option1 = findViewById<TextView>(R.id.option1)
        val option2 = findViewById<TextView>(R.id.option2)
        val option3 = findViewById<TextView>(R.id.option3)
        val option4 = findViewById<TextView>(R.id.option4)

        val options = listOf(option1, option2, option3, option4)
        options.forEach { option ->
            option.setOnClickListener {
                frequencyText.text = option.text
                frequencyOptions.visibility = View.GONE
            }
        }
    }

    // 시간 카드들을 화면에 그려주는 함수 (호출할 때마다 새로 그림)
    private fun renderTimeCards() {
        timeCardContainer.removeAllViews()

        // 등록된 시간 카드들
        for (time in timeList) {
            val cardView = LayoutInflater.from(this)
                .inflate(R.layout.item_time_card, timeCardContainer, false)
            cardView.findViewById<TextView>(R.id.timePeriodText).text = time.first
            cardView.findViewById<TextView>(R.id.timeValueText).text = time.second
            timeCardContainer.addView(cardView)
        }

        // 맨 끝에 "+" 추가 카드
        val addCardView = LayoutInflater.from(this)
            .inflate(R.layout.item_add_time_card, timeCardContainer, false)
        addCardView.findViewById<TextView>(R.id.btnAddTime).setOnClickListener {
            addNewTime()
        }
        timeCardContainer.addView(addCardView)
    }

    // "+" 누르면 시간 선택 팝업 띄우고, 고른 시간을 리스트에 추가
    private fun addNewTime() {
        val calendar = Calendar.getInstance()
        val hour = calendar.get(Calendar.HOUR)
        val minute = calendar.get(Calendar.MINUTE)

        android.app.TimePickerDialog(this, { _, selectedHour, selectedMinute ->
            val period = if (selectedHour < 12) "오전" else "오후"
            val displayHour = when {
                selectedHour == 0 -> 12
                selectedHour > 12 -> selectedHour - 12
                else -> selectedHour
            }
            val formatted = String.format("%d:%02d", displayHour, selectedMinute)
            timeList.add(Pair(period, formatted))
            renderTimeCards()
        }, hour, minute, false).show()
    }
}
