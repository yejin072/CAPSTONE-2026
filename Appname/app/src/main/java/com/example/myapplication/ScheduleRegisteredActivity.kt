package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity

class ScheduleRegisteredActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_schedule_registered)

        val btnViewSchedule = findViewById<Button>(R.id.btnViewSchedule)
        btnViewSchedule.setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java))
            finish()
        }
    }
}