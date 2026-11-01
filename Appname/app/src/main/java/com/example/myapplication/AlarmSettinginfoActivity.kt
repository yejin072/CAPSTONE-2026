package com.example.myapplication

import android.os.Bundle
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class AlarmSettinginfoActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm_setting_info)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            finish()  // 뒤로가기 → 이전 화면(내 정보)로
        }
    }
}
