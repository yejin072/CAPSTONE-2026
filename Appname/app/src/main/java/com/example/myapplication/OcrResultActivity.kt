package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class OcrResultActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ocr_result)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        val medicineList = listOf(
            Medicine(name = "클로드페니라민", frequency = 3, days = 7),
            Medicine(name = "아세트아미노펜", frequency = 3, days = 7)
        )

        val recyclerView = findViewById<RecyclerView>(R.id.recyclerMedicineList)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = MedicineAdapter(medicineList) { medicine ->
            startActivity(Intent(this, MedicineDetailActivity::class.java))
        }

        val btnBack = findViewById<ImageButton>(R.id.btnBack)
        btnBack.setOnClickListener { finish() }

        val btnAddMedicine = findViewById<TextView>(R.id.btnAddMedicine)
        btnAddMedicine.setOnClickListener {
            startActivity(Intent(this, MedicineDetailActivity::class.java))
        }

        val btnConfirmAll = findViewById<Button>(R.id.btnConfirmAll)
        btnConfirmAll.setOnClickListener {
            startActivity(Intent(this, AlarmSettingActivity::class.java))
        }
    }
}