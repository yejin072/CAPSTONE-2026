package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class GuardianConnectActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guardian_connect)

        // 뒤로 가기
        findViewById<TextView>(R.id.btnBack).setOnClickListener {
            finish()
        }

        // 아이디로 보호자 추가
        findViewById<Button>(R.id.btnConnectById).setOnClickListener {
            startActivity(
                Intent(this, GuardianSearchActivity::class.java)
            )
        }

        // QR 인증으로 보호자 추가
        findViewById<Button>(R.id.btnConnectByQr).setOnClickListener {
            startActivity(
                Intent(this, GuardianQrActivity::class.java)
            )
        }
    }
}
