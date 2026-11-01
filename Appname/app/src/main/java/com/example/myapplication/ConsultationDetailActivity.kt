package com.example.myapplication

import android.os.Bundle
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class ConsultationDetailActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_consultation_detail)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        // 이전 화면(ConsultationHistoryActivity)에서 전달받은 데이터
        val date = intent.getStringExtra("date") ?: ""
        val title = intent.getStringExtra("title") ?: ""

        findViewById<TextView>(R.id.dateText).text = "📅 $date"
        // 임시로 제목만 보여줌 (실제 상세 요약 내용은 DB 연동 후 반영 예정)
        findViewById<TextView>(R.id.summaryContent).text = "• $title"

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
    }
}