
package com.example.myapplication

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Calendar

class HomeActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth

    private var currentYear = 0
    private var currentMonth = 0
    private var currentDay = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_home)

        // Firebase 로그인 정보 확인
        auth = FirebaseAuth.getInstance()

        // 로그인된 계정이 없으면 로그인 화면으로 이동
        if (auth.currentUser == null) {
            moveToLogin()
            return
        }

        // 로그인한 Google 계정의 이름 표시
        val currentUser = auth.currentUser
        val userName = currentUser?.displayName
            ?.takeIf { it.isNotBlank() }
            ?: "사용자"

        findViewById<TextView>(R.id.nameText).text = "${userName}님"

        // 상단 상태바 색상 및 아이콘 테마 설정
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = Color.parseColor("#F5F1E8")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                window.decorView.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
        }

        // 하단 네비게이션 탭 연결
        findViewById<LinearLayout>(R.id.tabMyInfo)?.setOnClickListener {
            startActivity(Intent(this, MyInfoActivity::class.java))
            overridePendingTransition(0, 0)
        }

        findViewById<LinearLayout>(R.id.tabSchedule)?.setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java))
            overridePendingTransition(0, 0)
        }

        findViewById<LinearLayout>(R.id.tabRecord)?.setOnClickListener {
            startActivity(Intent(this, ConsultationRecordActivity::class.java))
            overridePendingTransition(0, 0)
        }

        // 오늘 날짜 계산 및 상단 날짜 텍스트뷰 설정
        val today = Calendar.getInstance()
        currentYear = today.get(Calendar.YEAR)
        currentMonth = today.get(Calendar.MONTH) + 1
        currentDay = today.get(Calendar.DAY_OF_MONTH)

        val dateText = findViewById<TextView>(R.id.tvTodayDate)
        dateText?.text = String.format(
            "%d년 %02d월 %02d일",
            currentYear,
            currentMonth,
            currentDay
        )

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )
            v.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                systemBars.bottom
            )
            insets
        }

        // 기능 카드 버튼 연결
        val cardMedicineCapture =
            findViewById<com.google.android.material.card.MaterialCardView>(
                R.id.cardMedicineCapture
            )

        cardMedicineCapture?.setOnClickListener {
            startActivity(
                Intent(this, MedicineCaptureActivity::class.java)
            )
        }

        val cardConsultationRecord =
            findViewById<com.google.android.material.card.MaterialCardView>(
                R.id.cardConsultationRecord
            )

        cardConsultationRecord?.setOnClickListener {
            startActivity(
                Intent(this, ConsultationRecordActivity::class.java)
            )
        }
    }

    override fun onResume() {
        super.onResume()

        // 로그인 상태 확인 후 오늘의 일정 불러오기
        if (::auth.isInitialized && auth.currentUser != null) {
            loadTodayMedicationsFromFirestore()
        } else {
            moveToLogin()
        }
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

    // 복약 시간 문자열을 현재 날짜 기준 밀리초(Millis)로 변환하는 헬퍼 함수
    private fun parseAlarmTimeToMillis(
        dateStr: String,
        timeStr: String
    ): Long {
        try {
            val dateParts = dateStr.split("-")
            val y = dateParts[0].toInt()
            val m = dateParts[1].toInt() - 1
            val d = dateParts[2].toInt()

            val timeParts = timeStr.trim().split(" ")
            val amPm = timeParts[0]
            val hm = timeParts[1].split(":")

            var hour = hm[0].toInt()
            val minute = hm[1].toInt()

            if (amPm.contains("오후") && hour < 12) {
                hour += 12
            }

            if (amPm.contains("오전") && hour == 12) {
                hour = 0
            }

            val cal = Calendar.getInstance().apply {
                set(y, m, d, hour, minute, 0)
                set(Calendar.MILLISECOND, 0)
            }

            return cal.timeInMillis

        } catch (e: Exception) {
            e.printStackTrace()
            return 0L
        }
    }

    // 현재 로그인한 사용자의 오늘 복약 및 병원 일정 불러오기
    private fun loadTodayMedicationsFromFirestore() {

        val currentUser = auth.currentUser

        // 로그인 정보가 없으면 로그인 화면으로 이동
        if (currentUser == null) {
            moveToLogin()
            return
        }

        // 현재 로그인한 사용자의 UID
        val userId = currentUser.uid
        val db = FirebaseFirestore.getInstance()

        // 현재 로그인한 사용자의 일정만 조회
        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                // 비동기 조회 중 계정이 변경되거나 로그아웃된 경우 확인
                if (auth.currentUser?.uid != userId) {
                    return@addOnSuccessListener
                }

                var totalAlarmCount = 0
                var totalHospitalCount = 0

                val formattedTodayStr = String.format(
                    "%04d-%02d-%02d",
                    currentYear,
                    currentMonth,
                    currentDay
                )

                val container =
                    findViewById<LinearLayout>(R.id.todayMedicationContainer)

                val cardContainer =
                    findViewById<com.google.android.material.card.MaterialCardView>(
                        R.id.cardTodayMedicationContainer
                    )

                container?.removeAllViews()

                for (document in documents) {
                    try {
                        val title = document.getString("title") ?: "일정"
                        val type = document.getString("type") ?: "medicine"
                        val startDate = document.getString("startDate") ?: ""
                        val endDate =
                            document.getString("endDate") ?: startDate

                        // 오늘 날짜에 해당하는 일정인지 확인
                        val isTodayMatch =
                            if (startDate.isNotEmpty() && endDate.isNotEmpty()) {
                                formattedTodayStr in startDate..endDate
                            } else {
                                startDate == formattedTodayStr
                            }

                        if (isTodayMatch) {

                            // 병원 일정
                            if (type == "hospital") {
                                totalHospitalCount++

                                // 복약 일정
                            } else if (type == "medicine") {

                                val alarmsList =
                                    document.get("alarms") as? List<String>
                                        ?: emptyList()

                                if (alarmsList.isNotEmpty()) {

                                    for (alarmTime in alarmsList) {

                                        totalAlarmCount++

                                        if (container != null) {

                                            val cardItemView =
                                                LayoutInflater.from(this)
                                                    .inflate(
                                                        R.layout.item_medicine_summary,
                                                        container,
                                                        false
                                                    )

                                            val tvName =
                                                cardItemView.findViewById<TextView>(
                                                    R.id.medicineName
                                                )

                                            val tvDosage =
                                                cardItemView.findViewById<TextView>(
                                                    R.id.medicineDosage
                                                )

                                            val tvStatus =
                                                cardItemView.findViewById<TextView>(
                                                    R.id.tvStatusButton
                                                )

                                            tvName?.text = title
                                            tvDosage?.text = alarmTime

                                            val statusKey =
                                                "status_${alarmTime.replace(":", "_").replace(" ", "_")}"

                                            var alarmStatus =
                                                document.getString(statusKey)
                                                    ?: "EXPECTED"

                                            val alarmMillis =
                                                parseAlarmTimeToMillis(
                                                    formattedTodayStr,
                                                    alarmTime
                                                )

                                            val currentMillis =
                                                System.currentTimeMillis()

                                            val thirtyOneMinutes =
                                                31 * 60 * 1000L

                                            // 복약 시간이 31분 이상 지난 경우 종료 처리
                                            if (
                                                alarmStatus == "EXPECTED" &&
                                                alarmMillis > 0L &&
                                                currentMillis > (
                                                        alarmMillis + thirtyOneMinutes
                                                        )
                                            ) {

                                                alarmStatus = "SKIPPED"

                                                // 현재 사용자의 문서만 수정
                                                if (
                                                    auth.currentUser?.uid == userId &&
                                                    document.getString("userId") == userId
                                                ) {
                                                    document.reference.update(
                                                        statusKey,
                                                        "SKIPPED"
                                                    )
                                                }
                                            }

                                            // 상태별 배경 설정
                                            val backgroundDrawable =
                                                GradientDrawable().apply {
                                                    shape =
                                                        GradientDrawable.RECTANGLE
                                                    cornerRadius = 24f
                                                }

                                            when (alarmStatus) {

                                                "COMPLETED" -> {
                                                    tvStatus?.text = "완료"
                                                    tvStatus?.setTextColor(
                                                        Color.parseColor("#155724")
                                                    )
                                                    backgroundDrawable.setColor(
                                                        Color.parseColor("#D4EDDA")
                                                    )
                                                }

                                                "SKIPPED",
                                                "DELAYED_10",
                                                "DELAYED_30" -> {
                                                    tvStatus?.text = "종료"
                                                    tvStatus?.setTextColor(
                                                        Color.parseColor("#383D41")
                                                    )
                                                    backgroundDrawable.setColor(
                                                        Color.parseColor("#E2E3E5")
                                                    )
                                                }

                                                else -> {
                                                    tvStatus?.text = "예정"
                                                    tvStatus?.setTextColor(
                                                        Color.parseColor("#721C24")
                                                    )
                                                    backgroundDrawable.setColor(
                                                        Color.parseColor("#F8D7DA")
                                                    )
                                                }
                                            }

                                            tvStatus?.background =
                                                backgroundDrawable

                                            container.addView(cardItemView)
                                        }
                                    }
                                }
                            }
                        }

                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }

                cardContainer?.visibility = View.VISIBLE

                // 오늘 등록된 복약 일정이 없는 경우
                if (totalAlarmCount == 0 && container != null) {

                    val emptyTextView = TextView(this).apply {
                        text = "오늘 등록된 복약 일정이 없습니다."
                        setTextColor(Color.parseColor("#888888"))
                        textSize = 15f
                        gravity = Gravity.CENTER
                        setPadding(0, 48, 0, 48)
                    }

                    container.addView(emptyTextView)
                }

                // 상단 일정 횟수 표시
                updateTopMedicineTag(totalAlarmCount)
                updateTopHospitalTag(totalHospitalCount)

            }
            .addOnFailureListener { e ->
                e.printStackTrace()
            }
    }

    // 상단 복약 횟수 표시
    private fun updateTopMedicineTag(count: Int) {
        val tvMedicineTagText =
            findViewById<TextView>(R.id.tvMedicineTagText)

        if (tvMedicineTagText != null) {
            tvMedicineTagText.text = "복약 ${count}회"
        }
    }

    // 상단 병원 내원 횟수 표시
    private fun updateTopHospitalTag(count: Int) {
        val tvHospitalTagText =
            findViewById<TextView>(R.id.tvHospitalTagText)

        if (tvHospitalTagText != null) {
            tvHospitalTagText.text = "병원 내원 ${count}회"
        }
    }

    // 특정 복약 알람 삭제
    private fun deleteSpecificAlarm(
        docRef: DocumentReference,
        targetAlarmTime: String
    ) {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        // 문서 소유자 확인
        docRef.get()
            .addOnSuccessListener { document ->

                if (auth.currentUser?.uid != userId) {
                    return@addOnSuccessListener
                }

                // 문서가 존재하지 않는 경우
                if (!document.exists()) {
                    return@addOnSuccessListener
                }

                // 현재 로그인한 사용자의 문서인지 확인
                if (document.getString("userId") != userId) {
                    return@addOnSuccessListener
                }

                val alarmsList =
                    (document.get("alarms") as? List<String>)
                        ?.toMutableList()
                        ?: mutableListOf()

                alarmsList.remove(targetAlarmTime)

                // 알람이 하나도 남지 않으면 해당 문서 삭제
                if (alarmsList.isEmpty()) {

                    docRef.delete()
                        .addOnSuccessListener {
                            loadTodayMedicationsFromFirestore()
                        }

                } else {

                    // 남은 알람 목록으로 업데이트
                    docRef.update("alarms", alarmsList)
                        .addOnSuccessListener {
                            loadTodayMedicationsFromFirestore()
                        }
                }
            }
            .addOnFailureListener { e ->
                e.printStackTrace()
            }
    }
}
