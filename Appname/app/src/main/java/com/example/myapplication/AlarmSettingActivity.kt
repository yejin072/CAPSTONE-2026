package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.UUID

class AlarmSettingActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MEDICINES_JSON = "ocrMedicinesJson"
    }

    private lateinit var medicineList: List<Medicine>
    private lateinit var groupList: List<AlarmMedicineGroup>
    private var isSaving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm_setting)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        val type = object : TypeToken<List<Medicine>>() {}.type
        medicineList = runCatching {
            Gson().fromJson<List<Medicine>>(intent.getStringExtra(EXTRA_MEDICINES_JSON), type)
        }.getOrNull().orEmpty()
        if (medicineList.isEmpty()) {
            Toast.makeText(this, "약 정보를 불러오지 못했습니다.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        groupList = medicineList.map { medicine ->
            AlarmMedicineGroup(
                documentId = UUID.randomUUID().toString(),
                name = medicine.name,
                frequency = medicine.frequency,
                times = medicine.doseTimes.map(::toDisplayTime).toMutableList()
            )
        }

        val recyclerView = findViewById<RecyclerView>(R.id.recyclerAlarmGroups)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = AlarmMedicineGroupAdapter(groupList)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        val btnRegisterAlarm = findViewById<Button>(R.id.btnRegisterAlarm)
        btnRegisterAlarm.setOnClickListener { saveAlarmSelection(btnRegisterAlarm) }
    }

    private fun saveAlarmSelection(button: Button) {
        if (isSaving) return
        val userId = FirebaseAuth.getInstance().currentUser?.uid
        if (userId == null) {
            Toast.makeText(this, "로그인이 필요합니다.", Toast.LENGTH_SHORT).show()
            return
        }

        isSaving = true
        button.isEnabled = false
        val db = FirebaseFirestore.getInstance()
        val collection = db.collection("medicationsSchedules")
        val batch = db.batch()
        val selectedTimes = groupList.map { group ->
            group.times.filter { it in group.enabledTimes }.distinct()
        }

        groupList.forEachIndexed { index, group ->
            val medicine = medicineList[index]
            val doseTimes = group.times.mapNotNull(::to24HourTime)
            val alarms = selectedTimes[index]
            val document = collection.document(group.documentId)
            batch.set(document, mapOf(
                "userId" to userId,
                "title" to medicine.name,
                "type" to "medicine",
                "startDate" to medicine.startDate,
                "endDate" to medicine.endDate,
                "alarms" to alarms,
                "scheduleTime" to alarms.firstOrNull().orEmpty(),
                "alarmEnabled" to alarms.isNotEmpty(),
                "enabledAlarmTimes" to alarms.mapNotNull(::to24HourTime),
                "medicineCode" to medicine.code,
                "dosage" to medicine.dosage,
                "frequency" to group.times.size,
                "days" to medicine.days,
                "doseTimes" to doseTimes
            ))
        }

        batch.commit()
            .addOnSuccessListener {
                if (FirebaseAuth.getInstance().currentUser?.uid != userId) {
                    isSaving = false
                    button.isEnabled = true
                    Toast.makeText(this, "로그인 계정이 변경되어 저장을 중단했습니다.", Toast.LENGTH_LONG).show()
                    return@addOnSuccessListener
                }

                groupList.forEachIndexed { index, group ->
                    val alarms = selectedTimes[index]
                    if (alarms.isNotEmpty()) {
                        val medicine = medicineList[index]
                        ScheduleAddActivity.scheduleMedicationAlarms(
                            this,
                            group.documentId,
                            medicine.name,
                            medicine.startDate,
                            medicine.endDate,
                            alarms
                        )
                    }
                }

                val registeredMedicines = medicineList.mapIndexed { index, medicine ->
                    medicine.copy(
                        frequency = groupList[index].times.size,
                        doseTimes = groupList[index].times.mapNotNull(::to24HourTime)
                    )
                }
                startActivity(Intent(this, AlarmRegisteredActivity::class.java).apply {
                    putExtra(EXTRA_MEDICINES_JSON, Gson().toJson(registeredMedicines))
                })
                finish()
            }
            .addOnFailureListener { error ->
                isSaving = false
                button.isEnabled = true
                Toast.makeText(
                    this,
                    "알람 설정 저장에 실패했습니다: ${error.localizedMessage ?: "다시 시도해 주세요."}",
                    Toast.LENGTH_LONG
                ).show()
                android.util.Log.e("OCR_ALARM_SAVE", "알람 설정 저장 실패", error)
            }
    }

    private fun toDisplayTime(time: String): String {
        val (hour, minute) = time.split(":").map(String::toInt)
        val period = if (hour < 12) "오전" else "오후"
        val hour12 = if (hour % 12 == 0) 12 else hour % 12
        return String.format("%s %d:%02d", period, hour12, minute)
    }

    private fun to24HourTime(time: String): String? {
        val match = Regex("^(오전|오후)\\s*(\\d{1,2}):(\\d{2})$").matchEntire(time)
            ?: return null
        val hour = match.groupValues[2].toIntOrNull() ?: return null
        val minute = match.groupValues[3].toIntOrNull() ?: return null
        if (hour !in 1..12 || minute !in 0..59) return null
        val hour24 = when {
            match.groupValues[1] == "오전" && hour == 12 -> 0
            match.groupValues[1] == "오후" && hour != 12 -> hour + 12
            else -> hour
        }
        return String.format("%02d:%02d", hour24, minute)
    }
}