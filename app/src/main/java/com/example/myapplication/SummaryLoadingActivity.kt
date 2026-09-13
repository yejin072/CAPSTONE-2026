package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity

class SummaryLoadingActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_summary_loading)

        // 실제로는 여기서 AI 요약 처리를 하겠지만,
        // 지금은 화면 확인용으로 2초 뒤 결과 화면으로 자동 이동
        Handler(Looper.getMainLooper()).postDelayed({
            startActivity(Intent(this, SummaryResultActivity::class.java))
            finish()
        }, 2000)
    }
}