package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import android.os.Handler
import android.os.Looper

class OcrLoadingActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ocr_loading)

        // 실제로는 여기서 OCR 처리를 하겠지만,
        // 지금은 화면 확인용으로 2초 뒤 결과 화면으로 자동 이동
        Handler(Looper.getMainLooper()).postDelayed({
            startActivity(Intent(this, OcrResultActivity::class.java))
            finish()
        }, 2000)
    }
}