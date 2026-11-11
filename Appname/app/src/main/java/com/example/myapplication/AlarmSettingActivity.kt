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

class AlarmSettingActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MEDICINES_JSON = "ocrMedicinesJson"
        const val EXTRA_DOCUMENT_IDS = "ocrScheduleDocumentIds"
    }

    private lateinit var medicineList: List<Medicine>
    private lateinit var groupList: List<AlarmMedicineGroup>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm_setting)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        val type = object : TypeToken<List<Medicine>>() {}.type
        medicineList = Gson().fromJson(
            intent.getStringExtra(EXTRA_MEDICINES_JSON),
            type
        ) ?: emptyList()
        val documentIds = intent.getStringArrayListExtra(EXTRA_DOCUMENT_IDS).orEmpty()

        if (medicineList.isEmpty() || medicineList.size != documentIds.size) {
            Toast.makeText(this, "저장된 약 정보를 불러오지 못했습니다.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        groupList = medicineList.mapIndexed { index, medicine ->
            val times = medicine.doseTimes.map(::toDisplayTime).toMutableList()
            AlarmMedicineGroup(
                documentId = documentIds[index],
                name = medicine.name,
                frequency = medicine.frequency,
                times = times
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
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid
        if (currentUserId == null) {
            Toast.makeText(this, "로그인이 필요합니다.", Toast.LENGTH_SHORT).show()
            return
        }

        val selectedTimes = groupList.map { group ->
            group.times.filter { it in group.enabledTimes }.distinct()
        }
        if (selectedTimes.all { it.isEmpty() }) {
            Toast.makeText(this, "최소 한 개의 알람을 켜 주세요.", Toast.LENGTH_SHORT).show()
            return
        }

        button.isEnabled = false
        val db = FirebaseFirestore.getInstance()
        val batch = db.batch()
        groupList.forEachIndexed { index, group ->
            val alarms = selectedTimes[index]
            batch.update(
                db.collection("medicationsSchedules").document(group.documentId),
                mapOf(
                    "alarms" to alarms,
                    "scheduleTime" to alarms.firstOrNull().orEmpty(),
                    "frequency" to group.times.size,
                    "doseTimes" to group.times.mapNotNull(::to24HourTime)
                )
            )
        }

        batch.commit()
            .addOnSuccessListener {
                if (FirebaseAuth.getInstance().currentUser?.uid != currentUserId) {
                    button.isEnabled = true
                    Toast.makeText(this, "로그인 계정이 변경되었습니다. 다시 시도해 주세요.", Toast.LENGTH_LONG).show()
                    return@addOnSuccessListener
                }

                groupList.forEachIndexed { index, group ->
                    val medicine = medicineList[index]
                    ScheduleAddActivity.scheduleMedicationAlarms(
                        this,
                        group.documentId,
                        medicine.name,
                        medicine.startDate,
                        medicine.endDate,
                        selectedTimes[index]
                    )
                }

                val registeredMedicines = medicineList.mapIndexed { index, medicine ->
                    medicine.copy(
                        frequency = groupList[index].times.size,
                        doseTimes = groupList[index].times.mapNotNull(::to24HourTime)
                    )
                }
                startActivity(
                    Intent(this, AlarmRegisteredActivity::class.java)
                        .putExtra(EXTRA_MEDICINES_JSON, Gson().toJson(registeredMedicines))
                )
                finish()
            }
            .addOnFailureListener { error ->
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
