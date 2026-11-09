package com.example.myapplication

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Calendar

class HomeActivity : AppCompatActivity() {

    private var currentYear = 0
    private var currentMonth = 0
    private var currentDay = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_home)
        enableDoubleBackToExit()

        // 상단 상태바 색상 및 아이콘 테마 설정 (#F5F1E8 배경에 맞춤)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = Color.parseColor("#F5F1E8")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
        }

        // 하단 네비게이션 탭 연결
        findViewById<LinearLayout>(R.id.tabMyInfo)?.setOnClickListener {
            startActivity(Intent(this, MyInfoActivity::class.java))
            overridePendingTransition(R.anim.tab_enter, R.anim.tab_exit)
        }
        findViewById<LinearLayout>(R.id.tabSchedule)?.setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java))
            overridePendingTransition(R.anim.tab_enter, R.anim.tab_exit)
        }
        findViewById<LinearLayout>(R.id.tabRecord)?.setOnClickListener {
            startActivity(Intent(this, ConsultationRecordActivity::class.java))
            overridePendingTransition(R.anim.tab_enter, R.anim.tab_exit)
        }

        // 오늘 날짜 계산 및 상단 날짜 텍스트뷰 설정
        val today = Calendar.getInstance()
        currentYear = today.get(Calendar.YEAR)
        currentMonth = today.get(Calendar.MONTH) + 1
        currentDay = today.get(Calendar.DAY_OF_MONTH)

        val dateText = findViewById<TextView>(R.id.tvTodayDate)
        dateText?.text = String.format("%d년 %02d월 %02d일", currentYear, currentMonth, currentDay)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        // 기능 카드 버튼 연결
        val cardMedicineCapture = findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardMedicineCapture)
        cardMedicineCapture?.setOnClickListener {
            startActivity(Intent(this, MedicineCaptureActivity::class.java))
        }
        val cardConsultationRecord = findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardConsultationRecord)
        cardConsultationRecord?.setOnClickListener {
            startActivity(Intent(this, ConsultationRecordActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        loadTodayMedicationsFromFirestore()
    }

    // 복약 시간 문자열을 현재 날짜 기준 밀리초(Millis)로 변환하는 헬퍼 함수
    private fun parseAlarmTimeToMillis(dateStr: String, timeStr: String): Long {
        try {
            val dateParts = dateStr.split("-")
            val y = dateParts[0].toInt()
            val m = dateParts[1].toInt() - 1
            val d = dateParts[2].toInt()

            val timeParts = timeStr.trim().split(" ")
            val amPm = timeParts[0]
            val hm = timeParts[1].split(":")
            var hour = hm[0].toInt()
            val minute = hm[1].toInt()

            if (amPm.contains("오후") && hour < 12) hour += 12
            if (amPm.contains("오전") && hour == 12) hour = 0

            val cal = Calendar.getInstance().apply {
                set(y, m, d, hour, minute, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return cal.timeInMillis
        } catch (e: Exception) {
            return 0L
        }
    }

    private fun loadTodayMedicationsFromFirestore() {
        val db = FirebaseFirestore.getInstance()
        db.collection("medicationsSchedules")
            .get()
            .addOnSuccessListener { documents ->
                var totalAlarmCount = 0
                var totalHospitalCount = 0
                val formattedTodayStr = String.format("%04d-%02d-%02d", currentYear, currentMonth, currentDay)

                val container = findViewById<LinearLayout>(R.id.todayMedicationContainer)
                val cardContainer = findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardTodayMedicationContainer)

                container?.removeAllViews()

                for (document in documents) {
                    try {
                        val title = document.getString("title") ?: "일정"
                        val type = document.getString("type") ?: "medicine"
                        val startDate = document.getString("startDate") ?: ""
                        val endDate = document.getString("endDate") ?: startDate

                        val isTodayMatch = if (startDate.isNotEmpty() && endDate.isNotEmpty()) {
                            formattedTodayStr in startDate..endDate
                        } else {
                            startDate == formattedTodayStr
                        }

                        if (isTodayMatch) {
                            if (type == "hospital") {
                                totalHospitalCount++
                            } else if (type == "medicine") {
                                val alarmsList = document.get("alarms") as? List<String> ?: listOf()

                                if (alarmsList.isNotEmpty()) {
                                    for (alarmTime in alarmsList) {
                                        totalAlarmCount++

                                        if (container != null) {
                                            val cardItemView = LayoutInflater.from(this)
                                                .inflate(R.layout.item_medicine_summary, container, false)

                                            val tvName = cardItemView.findViewById<TextView>(R.id.medicineName)
                                            val tvDosage = cardItemView.findViewById<TextView>(R.id.medicineDosage)
                                            val tvStatus = cardItemView.findViewById<TextView>(R.id.tvStatusButton)

                                            tvName?.text = title
                                            tvDosage?.text = alarmTime

                                            val statusKey = "status_${alarmTime.replace(":", "_").replace(" ", "_")}"
                                            var alarmStatus = document.getString(statusKey) ?: "EXPECTED"

                                            val alarmMillis = parseAlarmTimeToMillis(formattedTodayStr, alarmTime)
                                            val currentMillis = System.currentTimeMillis()

                                            val thirtyOneMinutes = 31 * 60 * 1000L
                                            if (alarmStatus == "EXPECTED" && alarmMillis > 0L && currentMillis > (alarmMillis + thirtyOneMinutes)) {
                                                alarmStatus = "SKIPPED"
                                                document.reference.update(statusKey, "SKIPPED")
                                            }

                                            val backgroundDrawable = GradientDrawable().apply {
                                                shape = GradientDrawable.RECTANGLE
                                                cornerRadius = 24f
                                            }

                                            when (alarmStatus) {
                                                "COMPLETED" -> {
                                                    tvStatus?.text = "완료"
                                                    tvStatus?.setTextColor(Color.parseColor("#155724"))
                                                    backgroundDrawable.setColor(Color.parseColor("#D4EDDA"))
                                                }
                                                "SKIPPED", "DELAYED_10", "DELAYED_30" -> {
                                                    tvStatus?.text = "종료"
                                                    tvStatus?.setTextColor(Color.parseColor("#383D41"))
                                                    backgroundDrawable.setColor(Color.parseColor("#E2E3E5"))
                                                }
                                                else -> {
                                                    tvStatus?.text = "예정"
                                                    tvStatus?.setTextColor(Color.parseColor("#721C24"))
                                                    backgroundDrawable.setColor(Color.parseColor("#F8D7DA"))
                                                }
                                            }
                                            tvStatus?.background = backgroundDrawable

                                            container.addView(cardItemView)
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }

                cardContainer?.visibility = View.VISIBLE

                if (totalAlarmCount == 0 && container != null) {
                    val emptyTextView = TextView(this).apply {
                        text = "오늘 등록된 복약 일정이 없습니다."
                        setTextColor(Color.parseColor("#888888"))
                        textSize = 15f
                        gravity = Gravity.CENTER
                        setPadding(0, 48, 0, 48)
                    }
                    container.addView(emptyTextView)
                }

                updateTopMedicineTag(totalAlarmCount)
                updateTopHospitalTag(totalHospitalCount)

            }
            .addOnFailureListener { e ->
                e.printStackTrace()
            }
    }

    private fun updateTopMedicineTag(count: Int) {
        val tvMedicineTagText = findViewById<TextView>(R.id.tvMedicineTagText)
        if (tvMedicineTagText != null) {
            tvMedicineTagText.text = "복약 ${count}회"
        }
    }

    private fun updateTopHospitalTag(count: Int) {
        val tvHospitalTagText = findViewById<TextView>(R.id.tvHospitalTagText)
        if (tvHospitalTagText != null) {
            tvHospitalTagText.text = "병원 내원 ${count}회"
        }
    }

    private fun deleteSpecificAlarm(docRef: com.google.firebase.firestore.DocumentReference, targetAlarmTime: String) {
        docRef.get().addOnSuccessListener { document ->
            val alarmsList = document.get("alarms") as? MutableList<String> ?: mutableListOf()
            alarmsList.remove(targetAlarmTime)

            if (alarmsList.isEmpty()) {
                docRef.delete().addOnSuccessListener { loadTodayMedicationsFromFirestore() }
            } else {
                docRef.update("alarms", alarmsList).addOnSuccessListener { loadTodayMedicationsFromFirestore() }
            }
        }
    }
}
