package com.example.myapplication

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.FirebaseFirestore

class ScheduleRegisteredActivity : AppCompatActivity() {

    private var scheduleType: String = "hospital"
    private var title: String = ""
    private var startDate: String = ""
    private var endDate: String = ""
    private var documentId: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Intent에서 전달받은 값 읽기
        scheduleType = intent.getStringExtra("scheduleType") ?: "hospital"
        title = intent.getStringExtra("title") ?: ""
        startDate = intent.getStringExtra("startDate") ?: ""
        endDate = intent.getStringExtra("endDate") ?: startDate
        documentId = intent.getStringExtra("documentId") ?: ""

        // 일정 타입에 따라 알맞은 XML 레이아웃 동적 로드
        if (scheduleType == "medicine") {
            setContentView(R.layout.activity_alarm_registered)

            // 복약 일정일 때 등록된 약 정보 컨테이너에 텍스트 세팅
            val medicineContainer = findViewById<LinearLayout>(R.id.registeredMedicineContainer)
            if (medicineContainer != null && title.isNotEmpty()) {
                medicineContainer.removeAllViews()
                // 약 정보 전체를 담는 세로 레이아웃
                val medicineItem = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, 8, 0, 8)
                }

                // 약 이름
                val nameTextView = TextView(this).apply {
                    text = title
                    textSize = 16f
                    setTextColor(Color.parseColor("#1A1A1A"))
                    setTypeface(null, android.graphics.Typeface.BOLD)

                    setOnClickListener {
                        showScheduleManageDialog(title, documentId)
                    }
                }

                // 복용 횟수 / 복용 일수
                val infoTextView = TextView(this).apply {
                    text = "(2회 / 5일)"
                    textSize = 13f
                    setTextColor(Color.parseColor("#888888"))
                    setPadding(0, 4, 0, 0)
                }

                medicineItem.addView(nameTextView)
                medicineItem.addView(infoTextView)

                medicineContainer.addView(medicineItem)
            }
        } else {
            setContentView(R.layout.activity_schedule_registered)

            // 병원 일정일 때 날짜 세팅
            val tvDate = findViewById<TextView>(R.id.scheduleDateText)
            if (tvDate != null && startDate.isNotEmpty()) {
                tvDate.text = startDate.replace("-", ".")
            }
        }

        // "일정 보기" 버튼 클릭 시 닫기
        findViewById<Button>(R.id.btnViewSchedule).setOnClickListener {
            finish()
        }
    }

    /**
     * 약 이름 + 전체 일정 삭제 기능이 포함된 동적 다이얼로그 팝업
     */
    private fun showScheduleManageDialog(medicationName: String, docId: String) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_schedule_manage, null)

        val btnDeleteEntireSchedule = dialogView.findViewById<TextView>(R.id.btnDeleteEntireSchedule)
        val btnDeleteSpecificAlarm = dialogView.findViewById<TextView>(R.id.btnDeleteSpecificAlarm)
        val btnEditSchedule = dialogView.findViewById<TextView>(R.id.btnEditSchedule)

        // 🎯 [핵심] 넘어온 약 이름(예: "클로드페니라민")을 조합하여 "클로드페니라민 전체 일정 삭제"로 강제 세팅
        val cleanName = medicationName.substringBefore("(").trim()
        btnDeleteEntireSchedule.text = if (cleanName.isNotBlank()) {
            "$cleanName 전체 일정 삭제"
        } else {
            "전체 일정 삭제"
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnDeleteEntireSchedule.setOnClickListener {
            if (docId.isNotBlank()) {
                FirebaseFirestore.getInstance()
                    .collection("medicationsSchedules")
                    .document(docId)
                    .delete()
                    .addOnSuccessListener {
                        Toast.makeText(this, "$cleanName 전체 일정이 삭제되었습니다.", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        // TODO: 화면 목록 새로고침 로직
                    }
            }
        }

        dialog.show()
    }
}