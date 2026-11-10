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
import org.json.JSONObject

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
                // 처음 생성한 진료 요약과 같은 결과 화면에서 Firestore 데이터를 다시 불러옴
                val intent = Intent(this, SummaryResultActivity::class.java).apply {
                    putExtra("documentId", item.documentId)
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
                    val savedAnalysis = document.getString("analysisJson")
                        ?.let { runCatching { JSONObject(it) }.getOrNull() }
                    val symptomNames = mutableListOf<String>()
                    val symptomArray = savedAnalysis?.optJSONArray("symptoms")
                    if (symptomArray != null) {
                        for (index in 0 until symptomArray.length()) {
                            val symptom = symptomArray.optJSONObject(index) ?: continue
                            val name = symptom.optString("name", "").trim()
                            if (name.isNotBlank()) symptomNames.add(name)
                        }
                    }
                    val title = if (savedAnalysis != null) {
                        symptomNames.joinToString(" · ").ifBlank { "진료 상담" }
                    } else {
                        document.getString("title") ?: "진료 상담"
                    }
                    val summary = document.getString("summary") ?: "" // 👈 Firestore에서 summary 가져오기
                    val tag = if (savedAnalysis != null) {
                        val instructionArray = savedAnalysis.optJSONArray("doctor_instructions")
                        val instructions = mutableListOf<String>()
                        if (instructionArray != null) {
                            for (index in 0 until instructionArray.length()) {
                                val instruction = instructionArray.optString(index, "").trim()
                                if (instruction.isNotBlank()) instructions.add(instruction)
                            }
                        }
                        instructions.joinToString(" · ")
                    } else {
                        document.getString("recommendation") ?: ""
                    }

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
