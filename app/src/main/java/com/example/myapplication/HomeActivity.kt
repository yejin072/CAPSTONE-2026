package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.widget.TextView

class HomeActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_home)

        findViewById<LinearLayout>(R.id.tabMyInfo).setOnClickListener {
            startActivity(Intent(this, MyInfoActivity::class.java))
            overridePendingTransition(0, 0)
        }

        val dateText = findViewById<TextView>(R.id.dateText)
        val today = java.util.Calendar.getInstance()
        val year = today.get(java.util.Calendar.YEAR)
        val month = today.get(java.util.Calendar.MONTH) + 1
        val day = today.get(java.util.Calendar.DAY_OF_MONTH)
        dateText.text = String.format("%d년 %02d월 %02d일", year, month, day)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, 0)
            insets
        }

        val cardMedicineCapture = findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardMedicineCapture)
        cardMedicineCapture.setOnClickListener {
            startActivity(Intent(this, MedicineCaptureActivity::class.java))
        }
        val cardConsultationRecord = findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardConsultationRecord)
        cardConsultationRecord.setOnClickListener {
            startActivity(Intent(this, ConsultationRecordActivity::class.java))
        }
        val tabSchedule = findViewById<LinearLayout>(R.id.tabSchedule)
        tabSchedule.setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java))
        }
        val tabRecord = findViewById<LinearLayout>(R.id.tabRecord)
        tabRecord.setOnClickListener {
            startActivity(Intent(this, ConsultationRecordActivity::class.java))
        }


    }
}