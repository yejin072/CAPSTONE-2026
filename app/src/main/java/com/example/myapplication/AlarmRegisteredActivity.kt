package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class AlarmRegisteredActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm_registered)

        // 임시 테스트 데이터 (나중에 실제 등록된 약 정보로 교체)
        val medicineList = listOf(
            Medicine(name = "클로드페니라민", frequency = 3, days = 7),
            Medicine(name = "아세트아미노펜", frequency = 3, days = 7)
        )

        val container = findViewById<LinearLayout>(R.id.registeredMedicineContainer)
        for (medicine in medicineList) {
            val rowView = LayoutInflater.from(this)
                .inflate(R.layout.item_registered_medicine, container, false)
            rowView.findViewById<TextView>(R.id.medicineNameText).text = medicine.name
            rowView.findViewById<TextView>(R.id.medicineInfoText).text =
                "(${medicine.frequency}회 / ${medicine.days}일)"
            container.addView(rowView)
        }

        val btnViewSchedule = findViewById<Button>(R.id.btnViewSchedule)
        btnViewSchedule.setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java))
            finish()
        }
    }
}