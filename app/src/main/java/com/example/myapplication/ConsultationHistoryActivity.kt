package com.example.myapplication

import android.os.Bundle
import android.widget.ImageButton
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import android.content.Intent

class ConsultationHistoryActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_consultation_history)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        // 임시 테스트 데이터 (나중에 실제 저장된 기록으로 교체)
        val historyList = listOf(
            ConsultationHistory(
                date = "2026.01.01 (목)",
                title = "감기 증상 상담",
                tag = "7일 뒤 내원 권고"
            ),
            ConsultationHistory(
                date = "2025.12.20 (토)",
                title = "정기 검진 상담",
                tag = "이상 없음"
            )
        )

        val recyclerView = findViewById<RecyclerView>(R.id.recyclerHistoryList)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = ConsultationHistoryAdapter(historyList) { item ->
            val intent = Intent(this, ConsultationDetailActivity::class.java)
            intent.putExtra("date", item.date)
            intent.putExtra("title", item.title)
            startActivity(intent)
        }
        val btnBack = findViewById<ImageButton>(R.id.btnBack)
        btnBack.setOnClickListener { finish() }
    }
}