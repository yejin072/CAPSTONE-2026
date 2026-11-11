package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class OcrResultActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ocr_result)

        window.statusBarColor =
            android.graphics.Color.parseColor("#3D4B8C")

        // OCR 결과 가져오기
        val medicinesJson = intent.getStringExtra("medicinesJson")

        val type = object : TypeToken<List<Medicine>>() {}.type

        val medicineList: List<Medicine> =
            Gson().fromJson(medicinesJson, type) ?: emptyList()

        val recyclerView =
            findViewById<RecyclerView>(R.id.recyclerMedicineList)

        recyclerView.layoutManager = LinearLayoutManager(this)

        recyclerView.adapter = MedicineAdapter(medicineList) { medicine ->
            val detailIntent = Intent(this, MedicineDetailActivity::class.java).apply {
                putExtra(MedicineDetailActivity.EXTRA_MEDICINE_CODE, medicine.code)
                putExtra(MedicineDetailActivity.EXTRA_MEDICINE_NAME, medicine.name)
                putExtra(MedicineDetailActivity.EXTRA_DOSAGE, medicine.dosage)
                putExtra(MedicineDetailActivity.EXTRA_FREQUENCY, medicine.frequency)
                putExtra(MedicineDetailActivity.EXTRA_DAYS, medicine.days)
            }
            startActivity(
                detailIntent
            )
        }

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
