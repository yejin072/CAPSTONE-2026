package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query

class ConsultationHistoryActivity : AppCompatActivity() {

    private lateinit var recyclerView: RecyclerView
    private val historyList = mutableListOf<ConsultationHistory>()
    private lateinit var historyAdapter: ConsultationHistoryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_consultation_history)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        recyclerView = findViewById(R.id.recyclerHistoryList)
        recyclerView.layoutManager = LinearLayoutManager(this)

        historyAdapter = ConsultationHistoryAdapter(
            historyList,
            onItemClick = { item ->
                // 🎯 상세 화면으로 이동할 때 실제 요약 내용(summary)도 함께 전달
                val intent = Intent(this, ConsultationDetailActivity::class.java).apply {
                    putExtra("documentId", item.documentId)
                    putExtra("date", item.date)
                    putExtra("title", item.title)
                    putExtra("summary", item.summary) // 👈 요약 본문 전달
                    putExtra("tag", item.tag)
                }
                startActivity(intent)
            },
            onDeleteClick = { item ->
                deleteHistoryFromFirestore(item.documentId)
            }
        )
        recyclerView.adapter = historyAdapter

        val btnBack = findViewById<ImageButton>(R.id.btnBack)
        btnBack.setOnClickListener { finish() }

        loadConsultationHistories()
    }

    override fun onResume() {
        super.onResume()
        loadConsultationHistories() // 화면으로 돌아올 때 목록 새로고침
    }

    private fun loadConsultationHistories() {
        val db = FirebaseFirestore.getInstance()
        db.collection("visitSummaries")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .get()
            .addOnSuccessListener { result ->
                historyList.clear()
                for (document in result) {
                    val docId = document.id
                    val date = document.getString("visitDate") ?: ""
                    val title = document.getString("title") ?: "진료 상담"
                    val summary = document.getString("summary") ?: "" // 👈 Firestore에서 summary 가져오기
                    val tag = document.getString("recommendation") ?: ""

                    historyList.add(
                        ConsultationHistory(
                            documentId = docId,
                            date = date,
                            title = title,
                            summary = summary,
                            tag = tag
                        )
                    )
                }
                historyAdapter.notifyDataSetChanged()
            }
            .addOnFailureListener {
                Toast.makeText(this, "기록을 불러오지 못했습니다.", Toast.LENGTH_SHORT).show()
            }
    }

    private fun deleteHistoryFromFirestore(documentId: String) {
        val db = FirebaseFirestore.getInstance()
        db.collection("visitSummaries").document(documentId)
            .delete()
            .addOnSuccessListener {
                Toast.makeText(this, "상담 기록이 삭제되었습니다.", Toast.LENGTH_SHORT).show()
                loadConsultationHistories() // 목록 새로고침
            }
            .addOnFailureListener { e ->
                Toast.makeText(this, "삭제 실패: ${e.message}", Toast.LENGTH_SHORT).show()
            }
    }
}