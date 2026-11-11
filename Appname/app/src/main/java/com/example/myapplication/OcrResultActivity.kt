package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

class OcrResultActivity : AppCompatActivity() {

    private val medicineList = mutableListOf<Medicine>()
    private lateinit var medicineAdapter: MedicineAdapter
    private var saveBatchId: String = UUID.randomUUID().toString()
    private var isSaving = false

    private val detailLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val position = data.getIntExtra(MedicineDetailActivity.EXTRA_MEDICINE_POSITION, -1)

        val updatedName = data.getStringExtra(MedicineDetailActivity.EXTRA_MEDICINE_NAME)
            ?.trim()
            .orEmpty()
        if (updatedName.isBlank()) {
            Toast.makeText(this, "약 이름을 입력해 주세요.", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }

        val updatedFrequency = data.getIntExtra(MedicineDetailActivity.EXTRA_FREQUENCY, 1)
        val updatedDays = data.getIntExtra(MedicineDetailActivity.EXTRA_DAYS, 1)
        val updatedTimes = data.getStringArrayListExtra(
            MedicineDetailActivity.EXTRA_DOSE_TIMES
        ) ?: arrayListOf()
        val updatedStartDate = data.getStringExtra(MedicineDetailActivity.EXTRA_START_DATE).orEmpty()
        val updatedEndDate = data.getStringExtra(MedicineDetailActivity.EXTRA_END_DATE).orEmpty()

        if (position == -1) {
            medicineList.add(
                Medicine(
                    code = data.getStringExtra(MedicineDetailActivity.EXTRA_MEDICINE_CODE).orEmpty(),
                    name = updatedName,
                    dosage = data.getStringExtra(MedicineDetailActivity.EXTRA_DOSAGE).orEmpty(),
                    frequency = updatedFrequency,
                    days = updatedDays,
                    doseTimes = updatedTimes,
                    startDate = updatedStartDate,
                    endDate = updatedEndDate
                )
            )
            medicineAdapter.notifyItemInserted(medicineList.lastIndex)
            return@registerForActivityResult
        }
        if (position !in medicineList.indices) return@registerForActivityResult

        medicineList[position] = medicineList[position].copy(
            name = updatedName,
            frequency = updatedFrequency,
            days = updatedDays,
            doseTimes = updatedTimes,
            startDate = updatedStartDate,
            endDate = updatedEndDate
        )
        medicineAdapter.notifyItemChanged(position)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        saveBatchId = savedInstanceState?.getString(STATE_SAVE_BATCH_ID) ?: saveBatchId
        setContentView(R.layout.activity_ocr_result)

        window.statusBarColor =
            android.graphics.Color.parseColor("#3D4B8C")

        // OCR 결과 가져오기
        val medicinesJson = intent.getStringExtra("medicinesJson")

        val type = object : TypeToken<List<Medicine>>() {}.type

        medicineList.clear()
        medicineList.addAll(Gson().fromJson<List<Medicine>>(medicinesJson, type) ?: emptyList())

        val recyclerView =
            findViewById<RecyclerView>(R.id.recyclerMedicineList)

        recyclerView.layoutManager = LinearLayoutManager(this)

        medicineAdapter = MedicineAdapter(
            medicineList,
            onItemClick = { position, medicine -> openMedicineDetail(position, medicine) },
            onDeleteClick = { position ->
                if (!isSaving && position in medicineList.indices) {
                    val medicineName = medicineList[position].name
                    AlertDialog.Builder(this)
                        .setTitle("약 삭제")
                        .setMessage("'$medicineName' 약 정보를 삭제할까요?")
                        .setNegativeButton("취소", null)
                        .setPositiveButton("삭제") { _, _ ->
                            if (position in medicineList.indices) {
                                medicineList.removeAt(position)
                                medicineAdapter.notifyItemRemoved(position)
                                medicineAdapter.notifyItemRangeChanged(
                                    position,
                                    medicineList.size - position
                                )
                            }
                        }
                        .show()
                }
            }
        )
        recyclerView.adapter = medicineAdapter

        val btnBack = findViewById<ImageButton>(R.id.btnBack)

        btnBack.setOnClickListener {
            finish()
        }

        val btnAddMedicine =
            findViewById<TextView>(R.id.btnAddMedicine)

        btnAddMedicine.setOnClickListener {
            openMedicineDetail(-1)
        }

        val btnConfirmAll =
            findViewById<Button>(R.id.btnConfirmAll)

        btnConfirmAll.setOnClickListener {
            saveMedicinesAndContinue(btnConfirmAll)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_SAVE_BATCH_ID, saveBatchId)
        super.onSaveInstanceState(outState)
    }

    private fun openMedicineDetail(position: Int, medicine: Medicine? = null) {
        if (isSaving) return
        val detailIntent = Intent(this, MedicineDetailActivity::class.java).apply {
            putExtra(MedicineDetailActivity.EXTRA_MEDICINE_POSITION, position)
            medicine?.let {
                putExtra(MedicineDetailActivity.EXTRA_MEDICINE_CODE, it.code)
                putExtra(MedicineDetailActivity.EXTRA_MEDICINE_NAME, it.name)
                putExtra(MedicineDetailActivity.EXTRA_DOSAGE, it.dosage)
                putExtra(MedicineDetailActivity.EXTRA_FREQUENCY, it.frequency)
                putExtra(MedicineDetailActivity.EXTRA_DAYS, it.days)
                putExtra(MedicineDetailActivity.EXTRA_START_DATE, it.startDate)
                putExtra(MedicineDetailActivity.EXTRA_END_DATE, it.endDate)
                putStringArrayListExtra(
                    MedicineDetailActivity.EXTRA_DOSE_TIMES,
                    ArrayList(it.doseTimes)
                )
            }
        }
        detailLauncher.launch(detailIntent)
    }

    private fun saveMedicinesAndContinue(button: Button) {
        if (isSaving) return
        if (medicineList.isEmpty()) {
            Toast.makeText(this, "저장할 약 정보가 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }

        val userId = FirebaseAuth.getInstance().currentUser?.uid
        if (userId == null) {
            Toast.makeText(this, "로그인이 필요합니다.", Toast.LENGTH_SHORT).show()
            return
        }

        val preparedMedicines = try {
            medicineList.map { prepareMedicineForSaving(it) }
        } catch (e: IllegalArgumentException) {
            Toast.makeText(this, e.message ?: "약 복용 기간을 확인해 주세요.", Toast.LENGTH_LONG).show()
            return
        }

        isSaving = true
        button.isEnabled = false

        val db = FirebaseFirestore.getInstance()
        val collection = db.collection("medicationsSchedules")
        val batch = db.batch()
        val documentIds = preparedMedicines.indices.map { index -> "$saveBatchId-$index" }

        preparedMedicines.forEachIndexed { index, medicine ->
            val alarms = medicine.doseTimes.map(::toAlarmTime)
            val document = collection.document(documentIds[index])
            batch.set(
                document,
                mapOf(
                    "userId" to userId,
                    "title" to medicine.name,
                    "type" to "medicine",
                    "startDate" to medicine.startDate,
                    "endDate" to medicine.endDate,
                    "alarms" to alarms,
                    "scheduleTime" to alarms.first(),
                    "medicineCode" to medicine.code,
                    "dosage" to medicine.dosage,
                    "frequency" to medicine.frequency,
                    "days" to medicine.days,
                    "doseTimes" to medicine.doseTimes
                )
            )
        }

        batch.commit()
            .addOnSuccessListener {
                if (FirebaseAuth.getInstance().currentUser?.uid != userId) {
                    isSaving = false
                    button.isEnabled = true
                    Toast.makeText(this, "로그인 계정이 변경되어 저장을 중단했습니다.", Toast.LENGTH_LONG).show()
                    return@addOnSuccessListener
                }

                val nextIntent = Intent(this, AlarmSettingActivity::class.java).apply {
                    putExtra(AlarmSettingActivity.EXTRA_MEDICINES_JSON, Gson().toJson(preparedMedicines))
                    putStringArrayListExtra(
                        AlarmSettingActivity.EXTRA_DOCUMENT_IDS,
                        ArrayList(documentIds)
                    )
                }
                startActivity(nextIntent)
                finish()
            }
            .addOnFailureListener { error ->
                isSaving = false
                button.isEnabled = true
                Toast.makeText(
                    this,
                    "약 정보 저장에 실패했습니다: ${error.localizedMessage ?: "다시 시도해 주세요."}",
                    Toast.LENGTH_LONG
                ).show()
                android.util.Log.e("OCR_MEDICINE_SAVE", "약 일정 저장 실패", error)
            }
    }

    private fun prepareMedicineForSaving(medicine: Medicine): Medicine {
        require(medicine.name.isNotBlank()) { "약 이름이 비어 있는 항목이 있습니다." }
        val startDate = medicine.startDate.takeIf { it.isNotBlank() } ?: LocalDate.now().toString()
        val start = runCatching { LocalDate.parse(startDate) }
            .getOrElse { throw IllegalArgumentException("${medicine.name}의 시작일을 확인해 주세요.") }
        val endDate = if (medicine.endDate.isNotBlank()) {
            medicine.endDate
        } else {
            start.plusDays((medicine.days.coerceAtLeast(1) - 1).toLong()).toString()
        }
        val end = runCatching { LocalDate.parse(endDate) }
            .getOrElse { throw IllegalArgumentException("${medicine.name}의 종료일을 확인해 주세요.") }
        require(!end.isBefore(start)) { "${medicine.name}의 종료일이 시작일보다 빠릅니다." }

        val frequency = medicine.frequency.coerceIn(1, 6)
        val validTimes = medicine.doseTimes.mapNotNull(::normalizeDoseTime).distinct().take(frequency)
        val times = (validTimes + defaultDoseTimes(frequency).filterNot { it in validTimes })
            .take(frequency)
        val days = ChronoUnit.DAYS.between(start, end).toInt() + 1

        return medicine.copy(
            frequency = frequency,
            days = days,
            doseTimes = times,
            startDate = start.toString(),
            endDate = end.toString()
        )
    }

    private fun normalizeDoseTime(value: String): String? {
        val parts = value.split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return String.format("%02d:%02d", hour, minute)
    }

    private fun defaultDoseTimes(frequency: Int): List<String> = when (frequency) {
        1 -> listOf("08:00")
        2 -> listOf("08:00", "18:00")
        3 -> listOf("08:00", "12:00", "18:00")
        4 -> listOf("08:00", "12:00", "18:00", "21:00")
        5 -> listOf("08:00", "10:00", "12:00", "15:00", "18:00")
        else -> listOf("08:00", "10:00", "12:00", "15:00", "18:00", "21:00")
    }

    private fun toAlarmTime(time: String): String {
        val (hour, minute) = time.split(":").map(String::toInt)
        val period = if (hour < 12) "오전" else "오후"
        val hour12 = when (val hourIn12 = hour % 12) {
            0 -> 12
            else -> hourIn12
        }
        return String.format("%s %d:%02d", period, hour12, minute)
    }

    companion object {
        private const val STATE_SAVE_BATCH_ID = "ocrSaveBatchId"
    }
}
