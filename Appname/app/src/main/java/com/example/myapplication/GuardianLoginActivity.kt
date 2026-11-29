package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.util.Patterns
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import android.graphics.Rect
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.activity.OnBackPressedCallback

class GuardianLoginActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore

    private lateinit var etGuardianEmail: EditText
    private lateinit var etGuardianId: EditText
    private lateinit var etGuardianPassword: EditText
    private lateinit var tvPasswordToggle: ImageButton

    private lateinit var btnGuardianLogin: Button
    private lateinit var btnGuardianSignup: TextView
    private lateinit var btnBackToLogin: TextView

    private var isPasswordVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guardian_login)

        // 키보드가 올라오면 입력창이 가려지지 않도록 처리
        val loginScrollView = findViewById<android.widget.ScrollView>(
            R.id.loginScrollView
        )

        val originalBottomPadding = loginScrollView.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(loginScrollView) { view, insets ->

            val imeBottom = if (insets.isVisible(WindowInsetsCompat.Type.ime())) {
                insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            } else {
                0
            }

            view.setPadding(
                view.paddingLeft,
                view.paddingTop,
                view.paddingRight,
                originalBottomPadding + imeBottom
            )

            if (imeBottom > 0) {
                view.post {
                    val focusedView = currentFocus

                    if (focusedView != null) {
                        val rect = Rect()
                        focusedView.getDrawingRect(rect)

                        loginScrollView.offsetDescendantRectToMyCoords(
                            focusedView,
                            rect
                        )

                        val scrollAmount =
                            rect.bottom - loginScrollView.height +
                                    loginScrollView.paddingBottom + 24

                        if (scrollAmount > 0) {
                            loginScrollView.smoothScrollBy(0, scrollAmount)
                        }
                    }
                }
            }

            insets
        }

        ViewCompat.requestApplyInsets(loginScrollView)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()

        // 화면 요소 연결
        etGuardianEmail = findViewById(R.id.etGuardianEmail)
        etGuardianId = findViewById(R.id.etGuardianId)
        etGuardianPassword = findViewById(R.id.etGuardianPassword)
        tvPasswordToggle = findViewById(R.id.tvPasswordToggle)

        btnGuardianLogin = findViewById(R.id.btnGuardianLogin)
        btnGuardianSignup = findViewById(R.id.btnGuardianSignup)
        btnBackToLogin = findViewById(R.id.btnBackToLogin)

        // 비밀번호 표시 / 숨기기
        tvPasswordToggle.setOnClickListener {
            togglePasswordVisibility()
        }

        // 로그인 버튼
        btnGuardianLogin.setOnClickListener {
            loginGuardian()
        }

        // 회원가입 버튼
        btnGuardianSignup.setOnClickListener {
            val intent = Intent(this, GuardianSignupActivity::class.java)
            startActivity(intent)
        }

        btnBackToLogin.setOnClickListener {
            navigateToPatientLogin()
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    navigateToPatientLogin()
                }
            }
        )
    }

    // 비밀번호 표시 / 숨기기
    private fun togglePasswordVisibility() {

        val cursorPosition = etGuardianPassword.selectionStart
        val currentTypeface = etGuardianPassword.typeface

        if (isPasswordVisible) {
            etGuardianPassword.inputType =
                InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_VARIATION_PASSWORD

            isPasswordVisible = false

        } else {
            etGuardianPassword.inputType =
                InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD

            isPasswordVisible = true
        }

        // 기존 글꼴 유지
        etGuardianPassword.typeface = currentTypeface

        // 아이콘 변경
        tvPasswordToggle.setImageResource(
            if (isPasswordVisible) {
                R.drawable.ic_visibility
            } else {
                R.drawable.ic_visibility_off
            }
        )

        // 접근성 설명 변경
        tvPasswordToggle.contentDescription =
            if (isPasswordVisible) {
                "비밀번호 숨기기"
            } else {
                "비밀번호 보기"
            }

        // 커서 위치 유지
        etGuardianPassword.setSelection(
            cursorPosition.coerceAtLeast(0).coerceAtMost(
                etGuardianPassword.text.length
            )
        )
    }

    // 보호자 로그인
    private fun loginGuardian() {

        val email = etGuardianEmail.text.toString().trim()
        val guardianId = etGuardianId.text.toString().trim()
        val password = etGuardianPassword.text.toString()

        // 이메일 입력 여부 확인
        if (email.isEmpty()) {
            etGuardianEmail.error = "이메일을 입력해 주세요."
            etGuardianEmail.requestFocus()
            return
        }

        // 이메일 형식 확인
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            etGuardianEmail.error = "올바른 이메일 주소를 입력해 주세요."
            etGuardianEmail.requestFocus()
            return
        }

        // 아이디 입력 여부 확인
        if (guardianId.isEmpty()) {
            etGuardianId.error = "아이디를 입력해 주세요."
            etGuardianId.requestFocus()
            return
        }

        // 비밀번호 입력 여부 확인
        if (password.isEmpty()) {
            etGuardianPassword.error = "비밀번호를 입력해 주세요."
            etGuardianPassword.requestFocus()
            return
        }

        // 로그인 중 중복 클릭 방지
        btnGuardianLogin.isEnabled = false
        btnGuardianLogin.text = "로그인 중..."

        // Firebase Authentication 로그인
        auth.signInWithEmailAndPassword(
            email,
            password
        ).addOnCompleteListener { task ->

            if (task.isSuccessful) {

                val currentUser = auth.currentUser

                if (currentUser == null) {
                    showLoginError()
                    return@addOnCompleteListener
                }

                // Firebase에서 최신 이메일 인증 상태 불러오기
                currentUser.reload().addOnCompleteListener { reloadTask ->

                    if (!reloadTask.isSuccessful) {
                        auth.signOut()
                        resetLoginButton()

                        Toast.makeText(
                            this,
                            "계정 정보를 확인하지 못했습니다. 다시 시도해 주세요.",
                            Toast.LENGTH_LONG
                        ).show()

                        return@addOnCompleteListener
                    }

                    val refreshedUser = auth.currentUser

                    if (refreshedUser == null) {
                        showLoginError()
                        return@addOnCompleteListener
                    }

                    // 이메일 인증 여부 확인
                    if (!refreshedUser.isEmailVerified) {

                        auth.signOut()
                        resetLoginButton()

                        Toast.makeText(
                            this,
                            "이메일 인증 후 로그인해 주세요. 받은 편지함을 확인해 주세요.",
                            Toast.LENGTH_LONG
                        ).show()

                        return@addOnCompleteListener
                    }

                    // 이메일 인증이 완료된 경우에만 보호자 정보 확인
                    checkGuardianAccount(
                        refreshedUser.uid,
                        guardianId
                    )
                }

            } else {

                resetLoginButton()

                Toast.makeText(
                    this,
                    "이메일 또는 비밀번호를 확인해 주세요.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }


    // Firestore 보호자 계정 및 아이디 확인
    private fun checkGuardianAccount(
        guardianUid: String,
        inputGuardianId: String
    ) {

        db.collection("guardians")
            .document(guardianUid)
            .get()
            .addOnSuccessListener { document ->

                // 로그인 계정이 변경되었는지 확인
                if (auth.currentUser?.uid != guardianUid) {
                    return@addOnSuccessListener
                }

                val role = document.getString("role")
                val savedGuardianId = document.getString("guardianId")

                if (
                    document.exists() &&
                    role == "guardian" &&
                    savedGuardianId == inputGuardianId
                ) {

                    Toast.makeText(
                        this,
                        "보호자 로그인에 성공했습니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    CareMateWorkerApi.registerCurrentPushToken()

                    val intent = Intent(
                        this,
                        GuardianHomeActivity::class.java
                    ).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TASK
                    }

                    startActivity(intent)
                    finish()

                } else {

                    // 아이디가 다르거나 보호자 정보가 없는 경우 로그아웃
                    auth.signOut()

                    resetLoginButton()

                    Toast.makeText(
                        this,
                        "아이디 또는 보호자 계정 정보를 확인해 주세요.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            .addOnFailureListener { e ->

                if (auth.currentUser?.uid != guardianUid) {
                    return@addOnFailureListener
                }

                resetLoginButton()

                Toast.makeText(
                    this,
                    "계정 정보를 불러오지 못했습니다. 네트워크를 확인해 주세요.",
                    Toast.LENGTH_LONG
                ).show()

                android.util.Log.e(
                    "GuardianLoginActivity",
                    "보호자 정보 조회 실패",
                    e
                )
            }
    }

    // 로그인 버튼 상태 복구
    private fun resetLoginButton() {
        btnGuardianLogin.isEnabled = true
        btnGuardianLogin.text = "로그인"
    }

    private fun navigateToPatientLogin() {
        val intent = Intent(this, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        startActivity(intent)
        finish()
    }

    // 로그인 오류 처리
    private fun showLoginError() {

        resetLoginButton()

        Toast.makeText(
            this,
            "로그인 계정을 확인할 수 없습니다.",
            Toast.LENGTH_SHORT
        ).show()
    }
}
