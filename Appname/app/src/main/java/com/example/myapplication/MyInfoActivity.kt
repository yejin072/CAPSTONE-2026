
package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MyInfoActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore

    // 프로필 정보
    private lateinit var tvProfileName: TextView
    private lateinit var tvProfileBirthYear: TextView
    private lateinit var tvProfileInitial: TextView

    // 복용률 정보
    private lateinit var tvMyInfoRate: TextView
    private lateinit var progressBarMyInfo: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_my_info)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()

        tvProfileName = findViewById(R.id.tvProfileName)
        tvProfileBirthYear = findViewById(R.id.tvProfileBirthYear)
        tvProfileInitial = findViewById(R.id.tvProfileInitial)

        tvMyInfoRate = findViewById(R.id.tvMyInfoRate)
        progressBarMyInfo = findViewById(R.id.progressBarMyInfo)

        progressBarMyInfo.max = 100

        if (auth.currentUser == null) {
            moveToLogin()
            return
        }

        // 복용률 상세보기
        findViewById<LinearLayout>(R.id.btnRateDetail)
            .setOnClickListener {
                startActivity(
                    Intent(this, RateDetailActivity::class.java)
                )
            }

        // 알림 설정
        findViewById<LinearLayout>(R.id.btnAlarmSettinginfo)
            .setOnClickListener {
                startActivity(
                    Intent(this, AlarmSettinginfoActivity::class.java)
                )
            }

        // 하단 홈 탭
        findViewById<LinearLayout>(R.id.tabHome)
            .setOnClickListener {
                startActivity(
                    Intent(this, HomeActivity::class.java)
                )
                overridePendingTransition(0, 0)
                finish()
            }

        // 하단 일정 탭
        findViewById<LinearLayout>(R.id.tabSchedule)
            .setOnClickListener {
                startActivity(
                    Intent(this, ScheduleActivity::class.java)
                )
            }

        // 하단 녹음 탭
        findViewById<LinearLayout>(R.id.tabRecord)
            .setOnClickListener {
                startActivity(
                    Intent(this, ConsultationRecordActivity::class.java)
                )
            }

        // 로그아웃
        findViewById<Button>(R.id.btnLogout)
            .setOnClickListener {
                auth.signOut()
                moveToLogin()
            }
    }

    override fun onResume() {
        super.onResume()

        if (!::auth.isInitialized || auth.currentUser == null) {
            moveToLogin()
            return
        }

        loadUserProfile()
        calculateAndApplyRateDynamically()
    }

    // 로그인 화면으로 이동
    private fun moveToLogin() {
        val intent = Intent(this, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    // 현재 로그인 계정이 작업 시작 시점과 같은지 확인
    private fun isSameUser(userId: String): Boolean {
        return auth.currentUser?.uid == userId
    }

    // 로그인한 사용자 이름과 출생 연도 불러오기
    private fun loadUserProfile() {
        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        val googleName = currentUser.displayName
            ?.takeIf { it.isNotBlank() }
            ?: "사용자"

        tvProfileName.text = googleName
        tvProfileInitial.text =
            googleName.firstOrNull()?.toString() ?: "?"

        tvProfileBirthYear.text = "생년 정보 확인 중..."

        db.collection("users")
            .document(userId)
            .get()
            .addOnSuccessListener { document ->

                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                val savedName = document.getString("name")
                    ?.takeIf { it.isNotBlank() }

                val userName = savedName ?: googleName

                tvProfileName.text = userName
                tvProfileInitial.text =
                    userName.firstOrNull()?.toString() ?: "?"

                val birthYear = document.getLong("birthYear")

                tvProfileBirthYear.text =
                    if (birthYear != null) {
                        "${birthYear}년생"
                    } else {
                        "생년 정보 없음"
                    }
            }
            .addOnFailureListener { e ->

                if (!isSameUser(userId)) {
                    return@addOnFailureListener
                }

                Log.e(
                    "MyInfoDebug",
                    "사용자 프로필 조회 실패: ${e.message}",
                    e
                )

                tvProfileName.text = googleName
                tvProfileInitial.text =
                    googleName.firstOrNull()?.toString() ?: "?"

                tvProfileBirthYear.text = "생년 정보 없음"
            }
    }

    // 현재 로그인한 사용자의 이번 달 복용률 계산
    private fun calculateAndApplyRateDynamically() {
        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        // 조회 결과가 오기 전 기본값은 0%
        tvMyInfoRate.text = "0"
        progressBarMyInfo.progress = 0

        Log.d("MyInfoDebug", "복용률 계산 UID: $userId")

        // 반드시 현재 로그인한 사용자의 일정만 조회
        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                var monthlyScheduled = 0.0
                var monthlyTaken = 0.0

                val dateFormat =
                    SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).apply {
                        isLenient = false
                    }

                // 이번 달 시작일
                val calendar = Calendar.getInstance()

                calendar.set(Calendar.DAY_OF_MONTH, 1)
                calendar.set(Calendar.HOUR_OF_DAY, 0)
                calendar.set(Calendar.MINUTE, 0)
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)

                val monthStart = calendar.time

                // 이번 달 마지막 날
                calendar.set(
                    Calendar.DAY_OF_MONTH,
                    calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
                )

                calendar.set(Calendar.HOUR_OF_DAY, 23)
                calendar.set(Calendar.MINUTE, 59)
                calendar.set(Calendar.SECOND, 59)
                calendar.set(Calendar.MILLISECOND, 999)

                val monthEnd = calendar.time

                Log.d(
                    "MyInfoDebug",
                    "현재 계정 일정 개수: ${documents.size()}"
                )

                for (doc in documents) {

                    // 문서 소유자 재확인
                    if (doc.getString("userId") != userId) {
                        continue
                    }

                    // 병원 일정은 복용률에서 제외
                    val type = doc.getString("type") ?: ""

                    if (
                        type.equals("hospital", true) ||
                        type.equals("병원", true)
                    ) {
                        continue
                    }

                    // 일정 날짜 확인
                    val scheduleDateStr =
                        doc.getString("startDate")
                            ?: doc.getString("scheduleDate")
                            ?: ""

                    // 날짜가 없거나 잘못된 일정은 이번 달 집계에서 제외
                    if (scheduleDateStr.isBlank()) {
                        Log.d(
                            "MyInfoDebug",
                            "날짜가 없어 집계에서 제외: ${doc.id}"
                        )
                        continue
                    }

                    val scheduleDate = try {
                        dateFormat.parse(scheduleDateStr)
                    } catch (e: Exception) {
                        Log.e(
                            "MyInfoDebug",
                            "날짜 파싱 실패: $scheduleDateStr",
                            e
                        )
                        null
                    } ?: continue

                    // 이번 달에 등록된 일정만 계산
                    if (
                        scheduleDate.before(monthStart) ||
                        scheduleDate.after(monthEnd)
                    ) {
                        continue
                    }

                    val alarmsList = doc.get("alarms") as? List<*>

                    if (!alarmsList.isNullOrEmpty()) {

                        for (alarmTime in alarmsList) {

                            monthlyScheduled += 1.0

                            val timeStr = alarmTime.toString().trim()

                            val statusKey =
                                "status_${timeStr.replace(":", "_").replace(" ", "_")}"

                            val statusValue =
                                doc.get(statusKey)?.toString() ?: ""

                            var isCompleted =
                                isTakenStatus(statusValue)

                            // 개별 알람 상태가 없으면 일반 상태 확인
                            if (!isCompleted) {
                                val generalStatus =
                                    doc.getString("status") ?: ""

                                isCompleted =
                                    isTakenStatus(generalStatus)
                            }

                            if (isCompleted) {
                                monthlyTaken += 1.0
                            }
                        }

                    } else {

                        // 알람이 없는 복용 일정은 일정 하나를 기준으로 계산
                        monthlyScheduled += 1.0

                        val status =
                            doc.getString("status") ?: ""

                        if (isTakenStatus(status)) {
                            monthlyTaken += 1.0
                        }
                    }
                }

                val rateDouble =
                    if (monthlyScheduled > 0.0) {
                        (monthlyTaken / monthlyScheduled) * 100.0
                    } else {
                        0.0
                    }

                val rateInt = rateDouble.toInt().coerceIn(0, 100)

                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                tvMyInfoRate.text = rateInt.toString()
                progressBarMyInfo.progress = rateInt

                Log.d(
                    "MyInfoDebug",
                    "이번 달 예정 횟수: $monthlyScheduled, " +
                            "완료 횟수: $monthlyTaken, " +
                            "복용률: $rateInt%"
                )
            }
            .addOnFailureListener { e ->

                Log.e(
                    "MyInfoDebug",
                    "Firestore 복용률 조회 실패: ${e.message}",
                    e
                )

                if (!isSameUser(userId)) {
                    return@addOnFailureListener
                }

                tvMyInfoRate.text = "0"
                progressBarMyInfo.progress = 0
            }
    }

    // 복용 완료 상태인지 확인
    private fun isTakenStatus(status: String): Boolean {
        if (status.isBlank()) {
            return false
        }

        val lowerStatus = status.trim().lowercase()

        return lowerStatus == "taken" ||
                lowerStatus == "completed" ||
                lowerStatus == "complete" ||
                lowerStatus == "done" ||
                lowerStatus == "true" ||
                status.contains("완료", true) ||
                status.contains("성공", true)
    }
}
