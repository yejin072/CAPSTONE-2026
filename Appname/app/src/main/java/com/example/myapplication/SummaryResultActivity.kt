package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.FirebaseFirestore

class SummaryResultActivity : AppCompatActivity() {

    private var documentId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_summary_result)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        val btnBack = findViewById<ImageButton>(R.id.btnBack)
        btnBack.setOnClickListener { finish() }

        documentId = intent.getStringExtra("documentId")

        val tvDate = findViewById<TextView>(R.id.dateText)
        val tvSummaryContent = findViewById<TextView>(R.id.summaryContent)
        val tvRecommendation = findViewById<TextView>(R.id.recommendedDateText)

        if (!documentId.isNullOrEmpty()) {
            val db = FirebaseFirestore.getInstance()
            db.collection("visitSummaries").document(documentId!!)
                .get()
                .addOnSuccessListener { document ->
                    if (document != null && document.exists()) {
                        val visitDate = document.getString("visitDate") ?: ""

                        // 🎯 처방 약 내용이 혹시라도 붙어있다면 깔끔하게 제거하거나, 순수 요약만 사용
                        var summary = document.getString("summary") ?: ""
                        if (summary.contains("· 처방 약:")) {
                            summary = summary.substringBefore("· 처방 약:").trim()
                        }

                        var recommendation = document.getString("recommendation") ?: ""
                        if (recommendation.isBlank() || recommendation == "false") {
                            recommendation = "2주 뒤 내원 권고"
                        }

                        // 날짜 렌더링
                        tvDate.text = visitDate

                        // 요약 내용 렌더링 (지저분한 약 정보 제외)
                        if (summary.isNotEmpty()) {
                            tvSummaryContent.text = summary
                            tvSummaryContent.visibility = View.VISIBLE
                        } else {
                            tvSummaryContent.visibility = View.GONE
                        }

                        // 권고 일정 렌더링
                        if (recommendation.isNotEmpty()) {
                            tvRecommendation.text = recommendation
                            tvRecommendation.visibility = View.VISIBLE
                        } else {
                            tvRecommendation.visibility = View.GONE
                        }
                    }
                }
        }

        val btnRegisterSchedule = findViewById<Button>(R.id.btnRegisterSchedule)
        btnRegisterSchedule.setOnClickListener {
            val intent = Intent(this, ScheduleAddActivity::class.java).apply {
                putExtra("documentId", documentId)
            }
            startActivity(intent)
            finish()
        }
    }
}