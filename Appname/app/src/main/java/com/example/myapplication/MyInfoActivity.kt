package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MyInfoActivity : AppCompatActivity() {

    private lateinit var tvMyInfoRate: TextView
    private lateinit var progressBarMyInfo: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_my_info)
        enableDoubleBackToExit()

        tvMyInfoRate = findViewById(R.id.tvMyInfoRate)
        progressBarMyInfo = findViewById(R.id.progressBarMyInfo)

        // 복용률 상세보기
        findViewById<LinearLayout>(R.id.btnRateDetail).setOnClickListener {
            startActivity(Intent(this, RateDetailActivity::class.java))
        }

        // 알림 설정
        findViewById<LinearLayout>(R.id.btnAlarmSettinginfo).setOnClickListener {
            startActivity(Intent(this, AlarmSettinginfoActivity::class.java))
        }

        // 하단 '홈' 탭 → 홈 화면으로 돌아가기
        findViewById<LinearLayout>(R.id.tabHome).setOnClickListener {
            startActivity(Intent(this, HomeActivity::class.java))
            overridePendingTransition(R.anim.tab_enter, R.anim.tab_exit)
            finish()
        }
        // 하단 '일정' 탭 → 일정 화면으로 이동
        findViewById<LinearLayout>(R.id.tabSchedule).setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java))
            overridePendingTransition(R.anim.tab_enter, R.anim.tab_exit)
        }

        // 하단 '녹음' 탭 → AI 상담 녹음 화면으로 이동
        findViewById<LinearLayout>(R.id.tabRecord).setOnClickListener {
            startActivity(Intent(this, ConsultationRecordActivity::class.java))
            overridePendingTransition(R.anim.tab_enter, R.anim.tab_exit)
        }

        findViewById<Button>(R.id.btnLogout).setOnClickListener {
            val intent = Intent(this, LoginActivity::class.java)
            startActivity(intent)
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        // 🎯 화면 진입 시 실제 medicationsSchedules 데이터를 기반으로 이번 달 월간 복용률 실시간 동적 연산 수행
        calculateAndApplyRateDynamically()
    }

    private fun calculateAndApplyRateDynamically() {
        val db = FirebaseFirestore.getInstance()

        db.collection("medicationsSchedules")
            .get()
            .addOnSuccessListener { documents ->
                var monthlyScheduled = 0.0 // 이번 달 총 분모
                var monthlyTaken = 0.0     // 이번 달 총 분자

                val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)

                // 이번 달의 시작일과 종료일 계산
                val cal = Calendar.getInstance()
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                val monthStart = cal.time

                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                cal.set(Calendar.HOUR_OF_DAY, 23)
                cal.set(Calendar.MINUTE, 59)
                cal.set(Calendar.SECOND, 59)
                val monthEnd = cal.time

                if (!documents.isEmpty) {
                    for (doc in documents) {
                        val type = doc.getString("type") ?: ""

                        if (type.equals("hospital", true) || type.equals("병원", true)) {
                            continue
                        }

                        val scheduleDateStr = doc.getString("startDate")
                            ?: doc.getString("scheduleDate")
                            ?: ""

                        // 날짜가 이번 달 범위 내에 있는지 확인 (날짜 정보가 없으면 기본 포함)
                        var isInCurrentMonth = true
                        if (scheduleDateStr.isNotEmpty()) {
                            try {
                                val targetDate = dateFormat.parse(scheduleDateStr)
                                if (targetDate != null) {
                                    if (targetDate.before(monthStart) || targetDate.after(monthEnd)) {
                                        isInCurrentMonth = false
                                    }
                                }
                            } catch (e: Exception) {
                                // 파싱 실패 시 기본 포함
                            }
                        }

                        if (!isInCurrentMonth) continue

                        val alarmsList = doc.get("alarms") as? List<*>

                        if (alarmsList != null && alarmsList.isNotEmpty()) {
                            for (alarmTime in alarmsList) {
                                monthlyScheduled += 1.0

                                val timeStr = alarmTime.toString().trim()
                                var isCompleted = false

                                for ((key, value) in doc.data) {
                                    if (key.startsWith("status_") && key.contains(timeStr.replace(":", "_").replace(" ", "_"))) {
                                        val statusVal = value?.toString() ?: ""
                                        if (isTakenStatus(statusVal)) {
                                            isCompleted = true
                                            break
                                        }
                                    }
                                }

                                if (!isCompleted) {
                                    val generalStatus = doc.getString("status") ?: ""
                                    if (isTakenStatus(generalStatus)) {
                                        isCompleted = true
                                    }
                                }

                                if (isCompleted) {
                                    monthlyTaken += 1.0
                                }
                            }
                        } else {
                            monthlyScheduled += 1.0
                            val status = doc.getString("status") ?: ""
                            if (isTakenStatus(status)) {
                                monthlyTaken += 1.0
                            }
                        }
                    }
                }

                // 🎯 순수 변수 공식 적용: (takenCount / scheduledCount) * 100
                val rateDouble = if (monthlyScheduled > 0.0) {
                    (monthlyTaken / monthlyScheduled) * 100.0
                } else {
                    0.0
                }

                // 반올림 적용
                val rateInt = Math.round(rateDouble).toInt()

                tvMyInfoRate.text = rateInt.toString()
                progressBarMyInfo.progress = rateInt
            }
            .addOnFailureListener { e ->
                Log.e("MyInfoDebug", "Firestore 쿼리 실패: ${e.message}")
                tvMyInfoRate.text = "0"
                progressBarMyInfo.progress = 0
            }
    }

    private fun isTakenStatus(status: String): Boolean {
        if (status.isEmpty()) return false
        val lowerStatus = status.trim().lowercase()
        return lowerStatus == "taken" ||
                lowerStatus == "completed" ||
                lowerStatus == "complete" ||
                lowerStatus == "done" ||
                lowerStatus == "true" ||
                status.contains("완료", true) ||
                status.contains("성공", true)
    }
}
