package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.ActionCodeSettings
import com.google.firebase.auth.FirebaseAuth

class GuardianEmailVerificationActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth

    private lateinit var tvGuardianEmail: TextView
    private lateinit var btnCheckVerification: Button
    private lateinit var btnResendVerification: Button

    // 인증 완료 후 앱으로 돌아왔는지 확인
    private var shouldCheckOnResume = false

    // 중복 확인 및 중복 화면 이동 방지
    private var isCheckingVerification = false
    private var hasNavigated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guardian_email_verification)

        auth = FirebaseAuth.getInstance()

        // 한국어 이메일 템플릿 사용
        auth.setLanguageCode("ko")

        tvGuardianEmail = findViewById(R.id.tvGuardianEmail)
        btnCheckVerification = findViewById(R.id.btnCheckVerification)
        btnResendVerification = findViewById(R.id.btnResendVerification)

        // 회원가입 시 입력한 이메일 표시
        val email = intent.getStringExtra("guardianEmail")
            ?: auth.currentUser?.email
            ?: ""

        tvGuardianEmail.text = email

        // 처음 실행된 경우에도 /return 링크로 진입했다면 자동 확인
        shouldCheckOnResume = intent.data?.path == "/return"

        // 이메일 인증 여부 수동 확인
        btnCheckVerification.setOnClickListener {
            checkEmailVerification()
        }

        // 인증 메일 다시 보내기
        btnResendVerification.setOnClickListener {
            resendVerificationEmail()
        }
    }

    // 인증 완료 후 앱으로 돌아왔을 때 실행
    override fun onResume() {
        super.onResume()

        if (shouldCheckOnResume) {
            shouldCheckOnResume = false
            checkEmailVerification(showUnverifiedMessage = false)
        }
    }

    // 이미 실행 중인 Activity가 인증 링크를 전달받았을 때
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        setIntent(intent)

        if (intent.data?.path == "/return") {
            shouldCheckOnResume = true
        }
    }

    // 이메일 인증 설정 생성
    private fun createActionCodeSettings(): ActionCodeSettings {
        return ActionCodeSettings.newBuilder()
            .setUrl("https://associated-account.web.app/return")
            .setAndroidPackageName(
                "com.example.myapplication",
                false,
                null
            )
            .setHandleCodeInApp(false)
            .build()
    }

    // 이메일 인증 여부 확인
    private fun checkEmailVerification(
        showUnverifiedMessage: Boolean = true
    ) {

        if (isCheckingVerification || hasNavigated) {
            return
        }

        val user = auth.currentUser

        if (user == null) {
            Toast.makeText(
                this,
                "로그인 정보가 없습니다. 다시 회원가입해 주세요.",
                Toast.LENGTH_LONG
            ).show()

            return
        }

        isCheckingVerification = true
        btnCheckVerification.isEnabled = false

        user.reload().addOnCompleteListener { task ->

            isCheckingVerification = false
            btnCheckVerification.isEnabled = true

            if (!task.isSuccessful) {
                Toast.makeText(
                    this,
                    "인증 상태를 확인하지 못했습니다. 다시 시도해 주세요.",
                    Toast.LENGTH_LONG
                ).show()

                return@addOnCompleteListener
            }

            val refreshedUser = auth.currentUser

            if (refreshedUser == null) {
                Toast.makeText(
                    this,
                    "계정 정보를 확인할 수 없습니다.",
                    Toast.LENGTH_LONG
                ).show()

                return@addOnCompleteListener
            }

            if (refreshedUser.isEmailVerified) {

                hasNavigated = true

                Toast.makeText(
                    this,
                    "이메일 인증이 완료되었습니다!",
                    Toast.LENGTH_SHORT
                ).show()

                // 인증 완료 후 로그아웃
                auth.signOut()

                // 보호자 로그인 화면으로 이동
                val loginIntent = Intent(
                    this,
                    GuardianLoginActivity::class.java
                )

                startActivity(loginIntent)
                finish()

            } else {

                if (showUnverifiedMessage) {
                    Toast.makeText(
                        this,
                        "아직 이메일 인증이 완료되지 않았습니다. 메일의 인증 버튼을 눌러 주세요.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    // 인증 메일 다시 보내기
    private fun resendVerificationEmail() {

        val user = auth.currentUser

        if (user == null) {
            Toast.makeText(
                this,
                "계정 정보를 확인할 수 없습니다.",
                Toast.LENGTH_LONG
            ).show()

            return
        }

        btnResendVerification.isEnabled = false

        // 한국어 인증 메일 발송
        auth.setLanguageCode("ko")

        // 최초 발송과 동일한 인증 페이지 및 앱 복귀 설정
        val actionCodeSettings = createActionCodeSettings()

        user.sendEmailVerification(actionCodeSettings)
            .addOnSuccessListener {

                Toast.makeText(
                    this,
                    "인증 메일을 다시 보냈습니다. 받은 편지함을 확인해 주세요.",
                    Toast.LENGTH_LONG
                ).show()

                btnResendVerification.isEnabled = true
            }
            .addOnFailureListener {

                Toast.makeText(
                    this,
                    "인증 메일 발송에 실패했습니다. 잠시 후 다시 시도해 주세요.",
                    Toast.LENGTH_LONG
                ).show()

                btnResendVerification.isEnabled = true
            }
    }
}