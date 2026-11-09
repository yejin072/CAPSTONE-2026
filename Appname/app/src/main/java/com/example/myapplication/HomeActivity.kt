
package com.example.myapplication

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Calendar
import java.util.Locale

class HomeActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth

    private var currentYear = 0
    private var currentMonth = 0
    private var currentDay = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContentView(R.layout.activity_home)

        // Android 13(API 33) 이상 알림 권한 요청
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {

            if (
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {

                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    100
                )
            }
        }

        // Firebase 로그인 정보 확인
        auth = FirebaseAuth.getInstance()

        if (auth.currentUser == null) {
            moveToLogin()
            return
        }

        // 로그인한 Google 계정의 이름 표시
        val currentUser = auth.currentUser

        val userName = currentUser?.displayName
            ?.takeIf { it.isNotBlank() }
            ?: "사용자"

        findViewById<TextView>(R.id.nameText).text =
            "${userName}님"

        // 상단 상태바 색상 및 아이콘 테마 설정
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {

            window.statusBarColor =
                Color.parseColor("#F5F1E8")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                window.decorView.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
        }

        // 하단 네비게이션 탭 연결
        findViewById<LinearLayout>(R.id.tabMyInfo)
            ?.setOnClickListener {

                startActivity(
                    Intent(this, MyInfoActivity::class.java)
                )

                overridePendingTransition(0, 0)
            }

        findViewById<LinearLayout>(R.id.tabSchedule)
            ?.setOnClickListener {

                startActivity(
                    Intent(this, ScheduleActivity::class.java)
                )

                overridePendingTransition(0, 0)
            }

        findViewById<LinearLayout>(R.id.tabRecord)
            ?.setOnClickListener {

                startActivity(
                    Intent(this, ConsultationRecordActivity::class.java)
                )

                overridePendingTransition(0, 0)
            }

        // 오늘 날짜 계산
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

        // 시스템 화면 여백 처리
        ViewCompat.setOnApplyWindowInsetsListener(
            findViewById(R.id.main)
        ) { v, insets ->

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

            // 화면이 다시 나타날 때 오늘 날짜 갱신
            val today = Calendar.getInstance()

            currentYear = today.get(Calendar.YEAR)
            currentMonth = today.get(Calendar.MONTH) + 1
            currentDay = today.get(Calendar.DAY_OF_MONTH)

            findViewById<TextView>(R.id.tvTodayDate)?.text =
                String.format(
                    "%d년 %02d월 %02d일",
                    currentYear,
                    currentMonth,
                    currentDay
                )

            loadTodayMedicationsFromFirestore()

        } else {

            moveToLogin()
        }
    }

    // =====================================
    // 로그인 화면으로 이동
    // =====================================

    private fun moveToLogin() {

        val intent = Intent(
            this,
            LoginActivity::class.java
        ).apply {

            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    // =====================================
    // 복약 시간 문자열을 밀리초로 변환
    // =====================================

    private fun parseAlarmTimeToMillis(
        dateStr: String,
        timeStr: String
    ): Long {

        return try {

            val dateParts = dateStr.split("-")

            if (dateParts.size != 3) return 0L

            val y = dateParts[0].toInt()
            val m = dateParts[1].toInt() - 1
            val d = dateParts[2].toInt()

            val timeParts = timeStr.trim().split(" ")

            if (timeParts.size != 2) return 0L

            val amPm = timeParts[0]
            val hm = timeParts[1].split(":")

            if (hm.size != 2) return 0L

            var hour = hm[0].toInt()
            val minute = hm[1].toInt()

            if (amPm.contains("오후") && hour < 12) {
                hour += 12
            }

            if (amPm.contains("오전") && hour == 12) {
                hour = 0
            }

            if (
                hour !in 0..23 ||
                minute !in 0..59
            ) {
                return 0L
            }

            val cal = Calendar.getInstance().apply {

                set(Calendar.YEAR, y)
                set(Calendar.MONTH, m)
                set(Calendar.DAY_OF_MONTH, d)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            cal.timeInMillis

        } catch (e: Exception) {

            android.util.Log.e(
                "HOME_MEDICATION",
                "복약 시간 변환 실패: $timeStr",
                e
            )

            0L
        }
    }

    // =====================================
    // 연기된 복약 상태인지 확인
    // =====================================

    private fun isDelayedStatus(status: String): Boolean {

        val normalizedStatus = status.trim().uppercase(Locale.ROOT)

        return normalizedStatus.startsWith("DELAYED") ||
                normalizedStatus == "SNOOZED_10" ||
                normalizedStatus == "SNOOZED_30"
    }

    // =====================================
    // 오늘 복약 및 병원 일정 불러오기
    // =====================================

    private fun loadTodayMedicationsFromFirestore() {

        val currentUser = auth.currentUser

        if (currentUser == null) {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        val db = FirebaseFirestore.getInstance()

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                // 조회 중 계정이 변경되었는지 확인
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
                    findViewById<LinearLayout>(
                        R.id.todayMedicationContainer
                    )

                val cardContainer =
                    findViewById<com.google.android.material.card.MaterialCardView>(
                        R.id.cardTodayMedicationContainer
                    )

                container?.removeAllViews()

                for (document in documents) {

                    try {

                        val title =
                            document.getString("title") ?: "일정"

                        val type =
                            document.getString("type") ?: "medicine"

                        val startDate =
                            document.getString("startDate") ?: ""

                        val endDate =
                            document.getString("endDate") ?: startDate

                        // 오늘 날짜에 해당하는 일정인지 확인
                        val scheduleDates =
                            (document.get("scheduleDates") as? List<*>)
                                ?.mapNotNull { it as? String }

                        val isTodayMatch =
                            if (type == "medicine" && scheduleDates != null) {

                                formattedTodayStr in scheduleDates

                            } else if (
                                startDate.isNotEmpty() &&
                                endDate.isNotEmpty()
                            ) {

                                formattedTodayStr in startDate..endDate

                            } else {

                                startDate == formattedTodayStr
                            }

                        if (!isTodayMatch) continue

                        // =====================================
                        // 병원 일정
                        // =====================================

                        if (type == "hospital") {

                            totalHospitalCount++

                        }

                        // =====================================
                        // 복약 일정
                        // =====================================

                        else if (type == "medicine") {

                            val alarmsList =
                                (document.get("alarms") as? List<*>)
                                    ?.mapNotNull { it as? String }
                                    ?: emptyList()

                            if (alarmsList.isNotEmpty()) {

                                for (alarmTime in alarmsList) {

                                    totalAlarmCount++

                                    if (container == null) continue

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

                                    // =====================================
                                    // 날짜별 복용 상태 읽기
                                    // dailyStatus / 날짜 / 알람 시간
                                    // =====================================

                                    val dailyStatus =
                                        document.get("dailyStatus") as? Map<*, *>

                                    val todayStatus =
                                        dailyStatus?.get(
                                            formattedTodayStr
                                        ) as? Map<*, *>

                                    var alarmStatus =
                                        (todayStatus?.get(alarmTime) as? String)
                                            ?.trim()
                                            ?.uppercase(Locale.ROOT)
                                            ?: "EXPECTED"

                                    android.util.Log.d(
                                        "HOME_STATUS",
                                        "약: $title / 시간: $alarmTime / 상태: $alarmStatus"
                                    )

                                    val alarmMillis =
                                        parseAlarmTimeToMillis(
                                            formattedTodayStr,
                                            alarmTime
                                        )

                                    val currentMillis =
                                        System.currentTimeMillis()

                                    val thirtyOneMinutes =
                                        31 * 60 * 1000L

                                    // =====================================
                                    // 예정 시간이 31분 이상 지난 경우
                                    // EXPECTED 상태만 SKIPPED 처리
                                    //
                                    // DELAYED_10, DELAYED_30 등
                                    // 연기된 상태는 SKIPPED로 변경하지 않음
                                    // =====================================

                                    if (
                                        alarmStatus == "EXPECTED" &&
                                        alarmMillis > 0L &&
                                        currentMillis >
                                        alarmMillis + thirtyOneMinutes
                                    ) {

                                        alarmStatus = "SKIPPED"

                                        // 현재 사용자 문서에 날짜별 상태 저장
                                        if (
                                            auth.currentUser?.uid == userId &&
                                            document.getString("userId") == userId
                                        ) {

                                            val fieldPath = FieldPath.of(
                                                "dailyStatus",
                                                formattedTodayStr,
                                                alarmTime
                                            )

                                            document.reference.update(
                                                fieldPath,
                                                "SKIPPED"
                                            ).addOnSuccessListener {

                                                android.util.Log.d(
                                                    "HOME_STATUS",
                                                    "미복용 상태 SKIPPED 저장 성공: $alarmTime"
                                                )

                                            }.addOnFailureListener { e ->

                                                android.util.Log.e(
                                                    "HOME_STATUS",
                                                    "미복용 상태 저장 실패",
                                                    e
                                                )
                                            }
                                        }
                                    }

                                    // =====================================
                                    // 상태별 배경 및 텍스트 설정
                                    // =====================================

                                    val backgroundDrawable =
                                        GradientDrawable().apply {

                                            shape =
                                                GradientDrawable.RECTANGLE

                                            cornerRadius = 24f
                                        }

                                    when {

                                        alarmStatus == "COMPLETED" -> {

                                            tvStatus?.text = "완료"

                                            tvStatus?.setTextColor(
                                                Color.parseColor("#155724")
                                            )

                                            backgroundDrawable.setColor(
                                                Color.parseColor("#D4EDDA")
                                            )
                                        }

                                        isDelayedStatus(alarmStatus) -> {

                                            // 10분 뒤 / 30분 뒤 알림 모두 예정 표시
                                            tvStatus?.text = "예정"

                                            tvStatus?.setTextColor(
                                                Color.parseColor("#62252A")
                                            )

                                            backgroundDrawable.setColor(
                                                Color.parseColor("#F2D8D9")
                                            )
                                        }

                                        alarmStatus == "SKIPPED" -> {

                                            tvStatus?.text = "종료"

                                            tvStatus?.setTextColor(
                                                Color.parseColor("#383D41")
                                            )

                                            backgroundDrawable.setColor(
                                                Color.parseColor("#E2E3E5")
                                            )
                                        }

                                        else -> {

                                            // EXPECTED 등 기본 상태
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

                    } catch (e: Exception) {

                        android.util.Log.e(
                            "HOME_MEDICATION",
                            "일정 표시 중 오류: ${document.id}",
                            e
                        )
                    }
                }

                // 오늘 일정 카드 표시
                cardContainer?.visibility = View.VISIBLE

                // 오늘 복약 일정이 없는 경우
                if (
                    totalAlarmCount == 0 &&
                    container != null
                ) {

                    val emptyTextView =
                        TextView(this).apply {

                            text = "오늘 등록된 복약 일정이 없습니다."

                            setTextColor(
                                Color.parseColor("#888888")
                            )

                            textSize = 15f

                            gravity = Gravity.CENTER

                            setPadding(
                                0,
                                48,
                                0,
                                48
                            )
                        }

                    container.addView(emptyTextView)
                }

                // 상단 일정 횟수 표시
                updateTopMedicineTag(totalAlarmCount)
                updateTopHospitalTag(totalHospitalCount)
            }
            .addOnFailureListener { e ->

                android.util.Log.e(
                    "HOME_MEDICATION",
                    "오늘의 일정 불러오기 실패",
                    e
                )
            }
    }

    // =====================================
    // 상단 복약 횟수 표시
    // =====================================

    private fun updateTopMedicineTag(count: Int) {

        val tvMedicineTagText =
            findViewById<TextView>(R.id.tvMedicineTagText)

        if (tvMedicineTagText != null) {

            tvMedicineTagText.text =
                "복약 ${count}회"
        }
    }

    // =====================================
    // 상단 병원 내원 횟수 표시
    // =====================================

    private fun updateTopHospitalTag(count: Int) {

        val tvHospitalTagText =
            findViewById<TextView>(R.id.tvHospitalTagText)

        if (tvHospitalTagText != null) {

            tvHospitalTagText.text =
                "병원 내원 ${count}회"
        }
    }

    // =====================================
    // 특정 복약 알람 삭제
    // =====================================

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

                if (!document.exists()) {
                    return@addOnSuccessListener
                }

                if (document.getString("userId") != userId) {
                    return@addOnSuccessListener
                }

                val alarmsList =
                    (document.get("alarms") as? List<*>)
                        ?.mapNotNull { it as? String }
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

                android.util.Log.e(
                    "HOME_DELETE",
                    "알람 삭제 실패",
                    e
                )
            }
    }
}
