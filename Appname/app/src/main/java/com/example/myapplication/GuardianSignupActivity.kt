package com.example.myapplication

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
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import android.graphics.Rect
import android.view.View
import android.content.Intent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.ActionCodeSettings

class GuardianSignupActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore

    private lateinit var etGuardianName: EditText
    private lateinit var etGuardianId: EditText
    private lateinit var etGuardianEmail: EditText
    private lateinit var etGuardianPassword: EditText
    private lateinit var etGuardianPasswordConfirm: EditText

    private lateinit var tvPasswordToggle: ImageButton
    private lateinit var tvPasswordConfirmToggle: ImageButton

    private lateinit var btnGuardianRegister: Button
    private lateinit var btnGoGuardianLogin: TextView

    private var isPasswordVisible = false
    private var isPasswordConfirmVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guardian_signup)

        // 키보드가 올라오면 입력창이 가려지지 않도록 처리
        val signupScrollView = findViewById<android.widget.ScrollView>(
            R.id.signupScrollView
        )

        val originalBottomPadding = signupScrollView.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(signupScrollView) { view, insets ->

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

                        signupScrollView.offsetDescendantRectToMyCoords(
                            focusedView,
                            rect
                        )

                        val scrollAmount =
                            rect.bottom - signupScrollView.height +
                                    signupScrollView.paddingBottom + 24

                        if (scrollAmount > 0) {
                            signupScrollView.smoothScrollBy(0, scrollAmount)
                        }
                    }
                }
            }

            insets
        }

        ViewCompat.requestApplyInsets(signupScrollView)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()

        // 입력창 연결
        etGuardianName = findViewById(R.id.etGuardianName)
        etGuardianId = findViewById(R.id.etGuardianId)
        etGuardianEmail = findViewById(R.id.etGuardianEmail)
        etGuardianPassword = findViewById(R.id.etGuardianPassword)
        etGuardianPasswordConfirm =
            findViewById(R.id.etGuardianPasswordConfirm)

        // 비밀번호 보기 버튼 연결
        tvPasswordToggle = findViewById(R.id.tvPasswordToggle)
        tvPasswordConfirmToggle =
            findViewById(R.id.tvPasswordConfirmToggle)

        // 버튼 연결
        btnGuardianRegister = findViewById(R.id.btnGuardianRegister)
        btnGoGuardianLogin = findViewById(R.id.btnGoGuardianLogin)

        // 비밀번호 표시 / 숨기기
        tvPasswordToggle.setOnClickListener {
            isPasswordVisible = togglePasswordVisibility(
                etGuardianPassword,
                tvPasswordToggle,
                isPasswordVisible
            )
        }

        // 비밀번호 확인 표시 / 숨기기
        tvPasswordConfirmToggle.setOnClickListener {
            isPasswordConfirmVisible = togglePasswordVisibility(
                etGuardianPasswordConfirm,
                tvPasswordConfirmToggle,
                isPasswordConfirmVisible
            )
        }

        // 회원가입 버튼
        btnGuardianRegister.setOnClickListener {
            registerGuardian()
        }

        // 로그인 화면으로 이동
        btnGoGuardianLogin.setOnClickListener {
            finish()
        }
    }

    // 비밀번호 표시 / 숨기기
    private fun togglePasswordVisibility(
        editText: EditText,
        toggleButton: ImageButton,
        isVisible: Boolean
    ): Boolean {

        val cursorPosition = editText.selectionStart
        val currentTypeface = editText.typeface

        val newVisibility = !isVisible

        if (newVisibility) {
            editText.inputType =
                InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        } else {
            editText.inputType =
                InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_VARIATION_PASSWORD
        }

        // 기존 글꼴 유지
        editText.typeface = currentTypeface

        // 아이콘 변경
        toggleButton.setImageResource(
            if (newVisibility) {
                R.drawable.ic_visibility
            } else {
                R.drawable.ic_visibility_off
            }
        )

        // 접근성 설명 변경
        toggleButton.contentDescription =
            if (newVisibility) {
                "비밀번호 숨기기"
            } else {
                "비밀번호 보기"
            }

        // 커서 위치 유지
        editText.setSelection(
            cursorPosition.coerceAtLeast(0).coerceAtMost(
                editText.text.length
            )
        )

        return newVisibility
    }


    // 보호자 회원가입
    private fun registerGuardian() {

        val name = etGuardianName.text.toString().trim()
        val guardianId = etGuardianId.text.toString().trim().lowercase()
        val email = etGuardianEmail.text.toString().trim()
        val password = etGuardianPassword.text.toString()
        val passwordConfirm = etGuardianPasswordConfirm.text.toString()

        // 1. 이름 입력 여부 확인
        if (name.isEmpty()) {
            etGuardianName.error = "이름을 입력해 주세요."
            etGuardianName.requestFocus()
            return
        }

        // 2. 아이디 입력 여부 및 형식 확인
        if (guardianId.isEmpty()) {
            etGuardianId.error = "아이디를 입력해 주세요."
            etGuardianId.requestFocus()
            return
        }

        if (!guardianId.matches(Regex("^[a-z0-9_]{4,16}$"))) {
            etGuardianId.error =
                "아이디는 영문 소문자, 숫자, 밑줄(_)을 사용해 4~16자로 입력해 주세요."
            etGuardianId.requestFocus()
            return
        }

        // 3. 이메일 입력 여부 및 형식 확인
        if (email.isEmpty()) {
            etGuardianEmail.error = "이메일을 입력해 주세요."
            etGuardianEmail.requestFocus()
            return
        }

        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            etGuardianEmail.error = "올바른 이메일 주소를 입력해 주세요."
            etGuardianEmail.requestFocus()
            return
        }

        // 4. 비밀번호 입력 여부 및 길이 확인
        if (password.isEmpty()) {
            etGuardianPassword.error = "비밀번호를 입력해 주세요."
            etGuardianPassword.requestFocus()
            return
        }

        if (password.length < 6) {
            etGuardianPassword.error = "비밀번호는 6자 이상 입력해 주세요."
            etGuardianPassword.requestFocus()
            return
        }

        // 5. 비밀번호 확인 입력 여부 확인
        if (passwordConfirm.isEmpty()) {
            etGuardianPasswordConfirm.error = "비밀번호를 한 번 더 입력해 주세요."
            etGuardianPasswordConfirm.requestFocus()
            return
        }

        // 6. 비밀번호 일치 여부 확인
        if (password != passwordConfirm) {
            etGuardianPasswordConfirm.error = "비밀번호가 일치하지 않습니다."
            etGuardianPasswordConfirm.requestFocus()
            return
        }

        // 회원가입 중 중복 클릭 방지
        btnGuardianRegister.isEnabled = false
        btnGuardianRegister.text = "가입 처리 중..."

        // Firebase Authentication 계정 생성
        auth.createUserWithEmailAndPassword(email, password)
            .addOnSuccessListener { result ->

                val user = result.user

                if (user == null) {
                    btnGuardianRegister.isEnabled = true
                    btnGuardianRegister.text = "회원가입"
                    showToast("계정 생성에 실패했습니다.")
                    return@addOnSuccessListener
                }

                // 이메일 인증 언어 설정
                auth.setLanguageCode("ko")

                // 이메일 인증 후 앱으로 돌아가기 위한 설정
                val actionCodeSettings = ActionCodeSettings.newBuilder()
                    .setUrl("https://associated-account.web.app/return")
                    .setAndroidPackageName(
                        "com.example.myapplication",
                        false,
                        null
                    )
                    .setHandleCodeInApp(false)
                    .build()

                // 이메일 인증 메일 발송
                user.sendEmailVerification(actionCodeSettings)
                    .addOnSuccessListener {
                        // 인증 메일 발송 성공 후 보호자 정보 저장
                        saveGuardianInfo(
                            uid = user.uid,
                            name = name,
                            guardianId = guardianId,
                            email = email
                        )
                    }
                    .addOnFailureListener { e ->
                        android.util.Log.e(
                            "GuardianSignup",
                            "인증 메일 발송 실패",
                            e
                        )

                        // 인증 메일 발송 실패 시 생성된 계정 삭제
                        user.delete().addOnCompleteListener {
                            auth.signOut()

                            btnGuardianRegister.isEnabled = true
                            btnGuardianRegister.text = "회원가입"

                            showToast(
                                "인증 메일 발송에 실패했습니다: ${e.localizedMessage}"
                            )
                        }
                    }
            }.addOnFailureListener { exception ->

                    btnGuardianRegister.isEnabled = true
                    btnGuardianRegister.text = "회원가입"

                    val message = when {
                        exception.message?.contains(
                            "email address is already in use",
                            ignoreCase = true
                        ) == true -> {
                            "이미 사용 중인 이메일입니다."
                        }

                        exception.message?.contains(
                            "badly formatted",
                            ignoreCase = true
                        ) == true -> {
                            "이메일 형식이 올바르지 않습니다."
                        }

                        else -> {
                            "회원가입에 실패했습니다. 입력 정보를 확인해 주세요."
                        }
                    }

                    showToast(message)
                }

    }


    // Firestore에 보호자 정보 저장
    private fun saveGuardianInfo(
        uid: String,
        name: String,
        guardianId: String,
        email: String
    ) {

        val guardianRef = db.collection("guardians").document(uid)
        val guardianIdRef = db.collection("guardianIds").document(guardianId)

        db.runTransaction { transaction ->

            val existingId = transaction.get(guardianIdRef)

            if (existingId.exists()) {
                throw IllegalStateException("DUPLICATE_GUARDIAN_ID")
            }

            val guardianData = hashMapOf(
                "uid" to uid,
                "name" to name,
                "guardianId" to guardianId,
                "email" to email,
                "role" to "guardian",
                "createdAt" to FieldValue.serverTimestamp()
            )

            val guardianIdData = hashMapOf(
                "uid" to uid,
                "guardianId" to guardianId
            )

            transaction.set(guardianRef, guardianData)
            transaction.set(guardianIdRef, guardianIdData)

            null

        }.addOnSuccessListener {

            // 이메일 인증 화면으로 이동
            val intent = Intent(
                this,
                GuardianEmailVerificationActivity::class.java
            )

            intent.putExtra("guardianEmail", email)

            startActivity(intent)

            // 회원가입 화면 종료
            finish()

        }.addOnFailureListener { exception ->

            // Firestore 저장 실패 시 생성된 Auth 계정 정리
            val currentUser = auth.currentUser

            currentUser?.delete()
                ?.addOnCompleteListener {

                    auth.signOut()

                    btnGuardianRegister.isEnabled = true
                    btnGuardianRegister.text = "회원가입"

                    val message =
                        if (exception.message?.contains(
                                "DUPLICATE_GUARDIAN_ID"
                            ) == true
                        ) {
                            "이미 사용 중인 아이디입니다. 다른 아이디를 입력해 주세요."
                        } else {
                            "회원정보 저장에 실패했습니다. 다시 시도해 주세요."
                        }

                    showToast(message)
                } ?: run {

                auth.signOut()

                btnGuardianRegister.isEnabled = true
                btnGuardianRegister.text = "회원가입"

                showToast("회원정보 저장에 실패했습니다. 다시 시도해 주세요.")
            }
        }
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
