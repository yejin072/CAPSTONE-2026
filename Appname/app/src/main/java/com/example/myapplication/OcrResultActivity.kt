package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class OcrResultActivity : AppCompatActivity() {

    private val medicineList = mutableListOf<Medicine>()
    private lateinit var medicineAdapter: MedicineAdapter

    private val detailLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val position = data.getIntExtra(MedicineDetailActivity.EXTRA_MEDICINE_POSITION, -1)
        if (position !in medicineList.indices) return@registerForActivityResult

        medicineList[position] = medicineList[position].copy(
            name = data.getStringExtra(MedicineDetailActivity.EXTRA_MEDICINE_NAME)
                ?: medicineList[position].name,
            frequency = data.getIntExtra(
                MedicineDetailActivity.EXTRA_FREQUENCY,
                medicineList[position].frequency
            ),
            days = data.getIntExtra(
                MedicineDetailActivity.EXTRA_DAYS,
                medicineList[position].days
            ),
            doseTimes = data.getStringArrayListExtra(
                MedicineDetailActivity.EXTRA_DOSE_TIMES
            ) ?: medicineList[position].doseTimes,
            startDate = data.getStringExtra(MedicineDetailActivity.EXTRA_START_DATE)
                ?: medicineList[position].startDate,
            endDate = data.getStringExtra(MedicineDetailActivity.EXTRA_END_DATE)
                ?: medicineList[position].endDate
        )
        medicineAdapter.notifyItemChanged(position)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

        medicineAdapter = MedicineAdapter(medicineList) { position, medicine ->
            val detailIntent = Intent(this, MedicineDetailActivity::class.java).apply {
                putExtra(MedicineDetailActivity.EXTRA_MEDICINE_POSITION, position)
                putExtra(MedicineDetailActivity.EXTRA_MEDICINE_CODE, medicine.code)
                putExtra(MedicineDetailActivity.EXTRA_MEDICINE_NAME, medicine.name)
                putExtra(MedicineDetailActivity.EXTRA_DOSAGE, medicine.dosage)
                putExtra(MedicineDetailActivity.EXTRA_FREQUENCY, medicine.frequency)
                putExtra(MedicineDetailActivity.EXTRA_DAYS, medicine.days)
                putExtra(MedicineDetailActivity.EXTRA_START_DATE, medicine.startDate)
                putExtra(MedicineDetailActivity.EXTRA_END_DATE, medicine.endDate)
                putStringArrayListExtra(
                    MedicineDetailActivity.EXTRA_DOSE_TIMES,
                    ArrayList(medicine.doseTimes)
                )
            }
            detailLauncher.launch(detailIntent)
        }
        recyclerView.adapter = medicineAdapter

        val btnBack = findViewById<ImageButton>(R.id.btnBack)

        btnBack.setOnClickListener {
            finish()
        }

        val btnAddMedicine =
            findViewById<TextView>(R.id.btnAddMedicine)

        btnAddMedicine.setOnClickListener {
            startActivity(
                Intent(this, MedicineDetailActivity::class.java)
            )
        }

        val btnConfirmAll =
            findViewById<Button>(R.id.btnConfirmAll)

        btnConfirmAll.setOnClickListener {
            startActivity(
                Intent(this, AlarmSettingActivity::class.java)
            )
        }
    }
}
