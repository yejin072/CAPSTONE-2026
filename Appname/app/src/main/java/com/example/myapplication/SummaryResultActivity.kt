package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.ImageButton
import androidx.appcompat.app.AppCompatActivity

class SummaryResultActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_summary_result)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        val btnBack = findViewById<ImageButton>(R.id.btnBack)
        btnBack.setOnClickListener { finish() }

        val btnRegisterSchedule = findViewById<Button>(R.id.btnRegisterSchedule)
        btnRegisterSchedule.setOnClickListener {
            startActivity(Intent(this, ScheduleRegisteredActivity::class.java))
            finish()
        }
    }
}