package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

class MyInfoActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_my_info)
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
            overridePendingTransition(0, 0)
            finish()
        }
        // 하단 '일정' 탭 → 일정 화면으로 이동
        findViewById<LinearLayout>(R.id.tabSchedule).setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java))
        }

        // 하단 '녹음' 탭 → AI 상담 녹음 화면으로 이동
        findViewById<LinearLayout>(R.id.tabRecord).setOnClickListener {
            startActivity(Intent(this, ConsultationRecordActivity::class.java))
        }

        findViewById<Button>(R.id.btnLogout).setOnClickListener {
            val intent = Intent(this, LoginActivity::class.java)
            startActivity(intent)
            finish()
        }
    }
}
