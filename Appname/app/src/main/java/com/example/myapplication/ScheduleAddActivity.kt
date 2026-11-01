package com.example.myapplication

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.Calendar

class ScheduleAddActivity : AppCompatActivity() {

    private lateinit var btnTypeHospital: TextView
    private lateinit var btnTypeMedicine: TextView
    private lateinit var hospitalForm: LinearLayout
    private lateinit var medicineForm: LinearLayout

    private lateinit var hospitalDateText: TextView
    private lateinit var hospitalTimeText: TextView
    private lateinit var medStartDateText: TextView
    private lateinit var medEndDateText: TextView
    private lateinit var alarmTimeContainer: LinearLayout

    // 현재 선택된 타입 ("hospital" or "medicine")
    private var selectedType = "hospital"

    // 임시로 관리하는 알람 시간 리스트
    private val alarmTimeList = mutableListOf("오전 08:00", "오후 01:00", "오후 07:00")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_schedule_add)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        btnTypeHospital = findViewById(R.id.btnTypeHospital)
        btnTypeMedicine = findViewById(R.id.btnTypeMedicine)
        hospitalForm = findViewById(R.id.hospitalForm)
        medicineForm = findViewById(R.id.medicineForm)

        hospitalDateText = findViewById(R.id.hospitalDateText)
        hospitalTimeText = findViewById(R.id.hospitalTimeText)
        medStartDateText = findViewById(R.id.medStartDateText)
        medEndDateText = findViewById(R.id.medEndDateText)
        alarmTimeContainer = findViewById(R.id.alarmTimeContainer)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        btnTypeHospital.setOnClickListener { switchType("hospital") }
        btnTypeMedicine.setOnClickListener { switchType("medicine") }

        val inputHospitalTitle = findViewById<EditText>(R.id.inputHospitalTitle)
        findViewById<ImageButton>(R.id.btnClearHospitalTitle).setOnClickListener {
            inputHospitalTitle.text.clear()
        }

        val inputMedicineName = findViewById<EditText>(R.id.inputMedicineName)
        findViewById<ImageButton>(R.id.btnClearMedicineName).setOnClickListener {
            inputMedicineName.text.clear()
        }

        findViewById<LinearLayout>(R.id.btnHospitalDate).setOnClickListener {
            showDatePicker(hospitalDateText)
        }
        findViewById<LinearLayout>(R.id.btnHospitalTime).setOnClickListener {
            showTimePicker(hospitalTimeText)
        }
        findViewById<LinearLayout>(R.id.btnMedStartDate).setOnClickListener {
            showDatePicker(medStartDateText)
        }
        findViewById<LinearLayout>(R.id.btnMedEndDate).setOnClickListener {
            showDatePicker(medEndDateText)
        }

        findViewById<TextView>(R.id.btnAddAlarmTime).setOnClickListener {
            showAddAlarmTimePicker()
        }

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            // TODO: 실제 저장(DB) 처리 + 일정 화면으로 이동 예정
            finish()
        }

        renderAlarmTimes()
    }

    // 내원/복약 토글 전환
    private fun switchType(type: String) {
        selectedType = type
        if (type == "hospital") {
            btnTypeHospital.background = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.toggle_selected_bg)
            btnTypeHospital.setTextColor(android.graphics.Color.WHITE)
            btnTypeMedicine.background = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.rounded_white_box)
            btnTypeMedicine.setTextColor(android.graphics.Color.parseColor("#1A1A1A"))

            hospitalForm.visibility = View.VISIBLE
            medicineForm.visibility = View.GONE
        } else {
            btnTypeMedicine.background = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.toggle_selected_bg)
            btnTypeMedicine.setTextColor(android.graphics.Color.WHITE)
            btnTypeHospital.background = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.rounded_white_box)
            btnTypeHospital.setTextColor(android.graphics.Color.parseColor("#1A1A1A"))

            medicineForm.visibility = View.VISIBLE
            hospitalForm.visibility = View.GONE
        }
    }

    // 날짜 선택 팝업
    private fun showDatePicker(targetText: TextView) {
        val calendar = Calendar.getInstance()
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH)
        val day = calendar.get(Calendar.DAY_OF_MONTH)

        DatePickerDialog(this, { _, selectedYear, selectedMonth, selectedDay ->
            val formatted = String.format("%04d-%02d-%02d", selectedYear, selectedMonth + 1, selectedDay)
            targetText.text = formatted
        }, year, month, day).show()
    }

    // 시간 선택 팝업 (내원 시간용)
    private fun showTimePicker(targetText: TextView) {
        val calendar = Calendar.getInstance()
        val hour = calendar.get(Calendar.HOUR)
        val minute = calendar.get(Calendar.MINUTE)

        TimePickerDialog(this, { _, selectedHour, selectedMinute ->
            targetText.text = formatTime(selectedHour, selectedMinute)
        }, hour, minute, false).show()
    }

    // "+알람추가" 눌렀을 때 시간 선택 팝업
    private fun showAddAlarmTimePicker() {
        val calendar = Calendar.getInstance()
        val hour = calendar.get(Calendar.HOUR)
        val minute = calendar.get(Calendar.MINUTE)

        TimePickerDialog(this, { _, selectedHour, selectedMinute ->
            alarmTimeList.add(formatTime(selectedHour, selectedMinute))
            renderAlarmTimes()
        }, hour, minute, false).show()
    }

    // 24시간 -> "오전/오후 hh:mm" 형식으로 변환
    private fun formatTime(hour24: Int, minute: Int): String {
        val period = if (hour24 < 12) "오전" else "오후"
        val displayHour = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        return String.format("%s %02d:%02d", period, displayHour, minute)
    }

    // 알람 시간 리스트를 화면에 그리는 함수
    private fun renderAlarmTimes() {
        alarmTimeContainer.removeAllViews()
        for (time in alarmTimeList) {
            val rowView = LayoutInflater.from(this)
                .inflate(R.layout.item_alarm_time_toggle, alarmTimeContainer, false)
            rowView.findViewById<TextView>(R.id.alarmTimeLabelText).text = time
            rowView.findViewById<Switch>(R.id.alarmToggleSwitch).isChecked = true
            alarmTimeContainer.addView(rowView)
        }
    }
}