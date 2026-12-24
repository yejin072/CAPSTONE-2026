package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class AlarmRegisteredActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm_registered)

        val medicineType = object : TypeToken<List<Medicine>>() {}.type
        val medicineList: List<Medicine> = Gson().fromJson(
            intent.getStringExtra(AlarmSettingActivity.EXTRA_MEDICINES_JSON),
            medicineType
        ) ?: emptyList()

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
