package com.example.myapplication

import android.os.Bundle
import android.widget.Button
import android.widget.ImageButton
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import android.content.Intent

class AlarmSettingActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm_setting)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        // 임시 테스트 데이터 (나중에 실제 등록된 약 정보로 교체)
        val groupList = listOf(
            AlarmMedicineGroup(
                name = "클로드페니라민",
                frequency = 3,
                times = mutableListOf("08:00", "13:00", "19:00")
            ),
            AlarmMedicineGroup(
                name = "아세트아미노펜",
                frequency = 3,
                times = mutableListOf("08:00", "13:00", "19:00")
            )
        )

        val recyclerView = findViewById<RecyclerView>(R.id.recyclerAlarmGroups)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = AlarmMedicineGroupAdapter(groupList)

        val btnBack = findViewById<ImageButton>(R.id.btnBack)
        btnBack.setOnClickListener { finish() }

        val btnRegisterAlarm = findViewById<Button>(R.id.btnRegisterAlarm)
        btnRegisterAlarm.setOnClickListener {
            startActivity(Intent(this, AlarmRegisteredActivity::class.java))
            finish()
        }
    }
}