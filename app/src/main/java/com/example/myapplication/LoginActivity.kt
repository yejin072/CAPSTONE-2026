package com.example.myapplication

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import android.content.Intent
import android.widget.LinearLayout



class LoginActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        val googleButton = findViewById<LinearLayout>(R.id.googleButton)

        googleButton.setOnClickListener {
            // TODO: 여기에 실제 구글 로그인 처리 코드 필요
            // 로그인 성공하면 사용자 이름을 HomeActivity로 전달해야 함
            val intent = Intent(this, HomeActivity::class.java)
            startActivity(intent)
        }
    }
}