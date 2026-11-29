package com.example.myapplication

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.launch
import java.util.Calendar
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class LoginActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var credentialManager: CredentialManager
    private lateinit var db: FirebaseFirestore

    private var isCheckingAccount = false

    private lateinit var notificationPermissionLauncher:
            ActivityResultLauncher<String>

    private var notificationPermissionCallback: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()
        credentialManager = CredentialManager.create(this)


        // Android 알림 권한 요청 결과 처리
        notificationPermissionLauncher =
            registerForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { isGranted ->

                if (isGranted) {
                    Log.d("LoginActivity", "알림 권한 허용")
                } else {
                    Log.d("LoginActivity", "알림 권한 거부")
                }

                // 권한 허용 여부와 관계없이 다음 화면으로 이동
                notificationPermissionCallback?.invoke()
                notificationPermissionCallback = null
            }

        val googleButton =
            findViewById<LinearLayout>(R.id.googleButton)

        val guardianButton =
            findViewById<LinearLayout>(R.id.guardianButton)

        // Google 로그인
        googleButton.setOnClickListener {
            signInWithGoogle()
        }

        // 보호자 로그인 화면으로 이동
        guardianButton.setOnClickListener {
            startActivity(
                Intent(this, GuardianLoginActivity::class.java)
            )
        }

        // 기존 로그인 상태 확인
        checkSavedLogin()
    }

    // Android 13 이상 알림 권한 요청
    private fun requestNotificationPermission(
        onComplete: () -> Unit
    ) {
        // Android 12 이하에서는 런타임 알림 권한이 필요하지 않음
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            onComplete()
            return
        }

        // 이미 알림 권한이 허용된 경우
        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            onComplete()
            return
        }

        // 권한 요청 후 실행할 작업 저장
        notificationPermissionCallback = onComplete

        // 사용자에게 알림 권한 요청
        notificationPermissionLauncher.launch(
            Manifest.permission.POST_NOTIFICATIONS
        )
    }

    // 앱 실행 시 기존 로그인 계정 확인
    private fun checkSavedLogin() {

        val currentUser = auth.currentUser ?: return

        if (isCheckingAccount) return

        isCheckingAccount = true

        currentUser.reload().addOnCompleteListener { task ->

            if (isFinishing || isDestroyed) return@addOnCompleteListener

            if (!task.isSuccessful) {
                isCheckingAccount = false
                auth.signOut()
                Log.e(
                    "LoginActivity",
                    "저장된 로그인 정보 확인 실패",
                    task.exception
                )
                return@addOnCompleteListener
            }

            val refreshedUser = auth.currentUser

            if (refreshedUser == null) {
                isCheckingAccount = false
                return@addOnCompleteListener
            }

            // 현재 로그인 계정이 사용자인지 보호자인지 확인
            checkCurrentAccount(refreshedUser.uid)
        }
    }

    // Google 로그인 요청
    private fun signInWithGoogle() {

        lifecycleScope.launch {
            try {
                val googleOption = GetSignInWithGoogleOption.Builder(
                    serverClientId = getString(R.string.default_web_client_id)
                ).build()

                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleOption)
                    .build()

                val result = credentialManager.getCredential(
                    context = this@LoginActivity,
                    request = request
                )

                val credential = result.credential

                if (
                    credential is CustomCredential &&
                    credential.type ==
                    GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val googleCredential =
                        GoogleIdTokenCredential.createFrom(credential.data)

                    firebaseAuthWithGoogle(googleCredential.idToken)

                } else {
                    Toast.makeText(
                        this@LoginActivity,
                        "Google 계정을 확인할 수 없습니다.",
                        Toast.LENGTH_SHORT
                    ).show()
                }

            } catch (e: GetCredentialException) {

                Log.e(
                    "LoginActivity",
                    "Google 로그인 실패",
                    e
                )

                Toast.makeText(
                    this@LoginActivity,
                    "Google 로그인에 실패했습니다. 다시 시도해 주세요.",
                    Toast.LENGTH_LONG
                ).show()

            } catch (e: Exception) {

                Log.e(
                    "LoginActivity",
                    "로그인 중 오류 발생",
                    e
                )

                Toast.makeText(
                    this@LoginActivity,
                    "로그인 중 문제가 발생했습니다. 잠시 후 다시 시도해 주세요.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // Google ID Token으로 Firebase 로그인
    private fun firebaseAuthWithGoogle(idToken: String) {

        val credential = GoogleAuthProvider.getCredential(
            idToken,
            null
        )

        auth.signInWithCredential(credential)
            .addOnCompleteListener(this) { task ->

                if (task.isSuccessful) {

                    val currentUser = auth.currentUser

                    if (currentUser == null) {
                        Toast.makeText(
                            this,
                            "로그인 계정을 확인할 수 없습니다.",
                            Toast.LENGTH_SHORT
                        ).show()
                        return@addOnCompleteListener
                    }

                    Toast.makeText(
                        this,
                        "${currentUser.email} 계정으로 로그인되었습니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    // Google 로그인 계정도 역할을 먼저 확인
                    checkCurrentAccount(currentUser.uid)

                } else {

                    Toast.makeText(
                        this,
                        "로그인에 실패했습니다: ${task.exception?.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
    }

    // 현재 로그인 계정이 보호자인지 사용자인지 확인
    private fun checkCurrentAccount(userId: String) {

        if (auth.currentUser?.uid != userId) {
            isCheckingAccount = false
            return
        }

        db.collection("guardians")
            .document(userId)
            .get()
            .addOnSuccessListener { document ->

                if (isFinishing || isDestroyed) return@addOnSuccessListener

                if (auth.currentUser?.uid != userId) {
                    isCheckingAccount = false
                    return@addOnSuccessListener
                }

                if (document.exists()) {

                    val role = document.getString("role")

                    // 보호자 계정인 경우
                    if (role == "guardian") {

                        val currentUser = auth.currentUser

                        if (currentUser == null) {
                            isCheckingAccount = false
                            return@addOnSuccessListener
                        }

                        // 이메일 인증 여부 확인
                        if (!currentUser.isEmailVerified) {

                            auth.signOut()
                            isCheckingAccount = false

                            Toast.makeText(
                                this,
                                "보호자 이메일 인증 후 로그인해 주세요.",
                                Toast.LENGTH_LONG
                            ).show()

                            return@addOnSuccessListener
                        }

                        isCheckingAccount = false
                        moveToGuardianHome()

                    } else {

                        // 보호자 문서가 있지만 역할이 잘못된 경우
                        auth.signOut()
                        isCheckingAccount = false

                        Toast.makeText(
                            this,
                            "계정 정보를 확인할 수 없습니다.",
                            Toast.LENGTH_LONG
                        ).show()
                    }

                } else {

                    // guardians 문서가 없으면 일반 사용자 계정으로 확인
                    checkUserProfile(userId)
                }
            }
            .addOnFailureListener { e ->

                if (auth.currentUser?.uid != userId) {
                    isCheckingAccount = false
                    return@addOnFailureListener
                }

                isCheckingAccount = false

                Log.e(
                    "LoginActivity",
                    "계정 유형 확인 실패",
                    e
                )

                Toast.makeText(
                    this,
                    "계정 정보를 확인할 수 없습니다. 네트워크를 확인해 주세요.",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    // Firestore에 출생 연도가 등록되어 있는지 확인
    private fun checkUserProfile(userId: String) {

        db.collection("users")
            .document(userId)
            .get()
            .addOnSuccessListener { document ->

                if (auth.currentUser?.uid != userId) {
                    isCheckingAccount = false
                    return@addOnSuccessListener
                }

                val birthYear = document.getLong("birthYear")

                isCheckingAccount = false

                if (birthYear != null) {
                    CareMateWorkerApi.registerCurrentPushToken()

                    requestNotificationPermission {
                        moveToHome()
                    }
                } else {
                    showBirthYearDialog(userId)
                }
            }
            .addOnFailureListener { e ->

                if (auth.currentUser?.uid != userId) {
                    isCheckingAccount = false
                    return@addOnFailureListener
                }

                isCheckingAccount = false

                Toast.makeText(
                    this,
                    "사용자 정보를 확인할 수 없습니다: ${e.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()

                Log.e(
                    "LoginActivity",
                    "사용자 정보 조회 실패",
                    e
                )
            }
    }

    // 보호자 홈 화면으로 이동
    private fun moveToGuardianHome() {

        val intent = Intent(
            this,
            GuardianHomeActivity::class.java
        )

        intent.flags =
            Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK

        startActivity(intent)
        finish()
    }

    // dp 변환 함수
    private fun Int.dp(): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            this.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    // 최초 로그인 사용자에게 출생 연도 입력받기
    private fun showBirthYearDialog(userId: String) {

        val input = EditText(this).apply {
            hint = "예: 2002"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)

            textSize = 18f
            setPadding(20.dp(), 12.dp(), 20.dp(), 12.dp())

            setTextColor(Color.parseColor("#172B4D"))
            setHintTextColor(Color.parseColor("#9AA4B2"))

            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 16.dp().toFloat()
                setStroke(
                    1.dp(),
                    Color.parseColor("#263B63")
                )
            }
        }

        // 입력창 바깥 여백
        val inputContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28.dp(), 8.dp(), 28.dp(), 8.dp())

            addView(
                input,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    58.dp()
                )
            )
        }

        // 팝업 생성
        val dialog = AlertDialog.Builder(this)
            .setTitle("출생 연도 등록")
            .setMessage("서비스 이용을 위해 출생 연도를 입력해 주세요.")
            .setView(inputContainer)
            .setCancelable(false)
            .setPositiveButton("등록", null)
            .setNegativeButton("취소") { _, _ ->

                auth.signOut()

                Toast.makeText(
                    this,
                    "출생 연도를 등록해야 서비스를 이용할 수 있습니다.",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .create()

        dialog.setOnShowListener {

            val titleView = dialog.findViewById<TextView>(
                dialog.context.resources.getIdentifier(
                    "alertTitle",
                    "id",
                    "android"
                )
            )

            titleView?.setTextColor(
                Color.parseColor("#172B4D")
            )

            dialog.findViewById<TextView>(
                android.R.id.message
            )?.setTextColor(
                Color.parseColor("#333333")
            )

            // 흰색 팝업 배경
            dialog.window?.setBackgroundDrawable(
                GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = 20.dp().toFloat()
                }
            )

            // 등록 버튼 디자인 및 클릭 이벤트
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {

                setTextColor(Color.parseColor("#172B4D"))
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD

                setOnClickListener {

                    val birthYearText =
                        input.text.toString().trim()

                    val birthYear =
                        birthYearText.toIntOrNull()

                    val currentYear =
                        Calendar.getInstance().get(Calendar.YEAR)

                    // 출생 연도 유효성 검사
                    if (
                        birthYear == null ||
                        birthYearText.length != 4 ||
                        birthYear < 1900 ||
                        birthYear > currentYear
                    ) {
                        input.error = "올바른 출생 연도를 입력해 주세요."
                        return@setOnClickListener
                    }

                    // 현재 로그인 계정 확인
                    if (auth.currentUser?.uid != userId) {
                        dialog.dismiss()
                        return@setOnClickListener
                    }

                    saveUserProfile(userId, birthYear)

                    dialog.dismiss()
                }
            }

            // 취소 버튼 디자인
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).apply {
                setTextColor(Color.parseColor("#888888"))
                textSize = 15f
            }
        }

        dialog.show()
    }

    // 사용자 이름과 출생 연도를 Firestore에 저장
    private fun saveUserProfile(
        userId: String,
        birthYear: Int
    ) {

        val currentUser = auth.currentUser ?: return

        if (currentUser.uid != userId) return

        val profile = hashMapOf(
            "name" to (currentUser.displayName ?: "사용자"),
            "birthYear" to birthYear
        )

        db.collection("users")
            .document(userId)
            .set(
                profile,
                SetOptions.merge()
            )
            .addOnSuccessListener {

                if (auth.currentUser?.uid != userId) {
                    return@addOnSuccessListener
                }

                Toast.makeText(
                    this,
                    "출생 연도가 등록되었습니다.",
                    Toast.LENGTH_SHORT
                ).show()

                CareMateWorkerApi.registerCurrentPushToken()

                requestNotificationPermission {
                    moveToHome()
                }
            }
            .addOnFailureListener { e ->

                if (auth.currentUser?.uid != userId) {
                    return@addOnFailureListener
                }

                Toast.makeText(
                    this,
                    "출생 연도 저장에 실패했습니다: ${e.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    // 사용자 홈 화면으로 이동
    private fun moveToHome() {

        val intent = Intent(
            this,
            HomeActivity::class.java
        ).apply {
            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }
}
