
package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MyInfoActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore

    private lateinit var tvProfileName: TextView
    private lateinit var tvProfileBirthYear: TextView
    private lateinit var tvProfileInitial: TextView

    private lateinit var tvMyInfoRate: TextView
    private lateinit var progressBarMyInfo: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_my_info)
        enableDoubleBackToExit()

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()

        // 프로필 뷰 연결
        tvProfileName = findViewById(R.id.tvProfileName)
        tvProfileBirthYear = findViewById(R.id.tvProfileBirthYear)
        tvProfileInitial = findViewById(R.id.tvProfileInitial)

        // 복용률 뷰 연결
        tvMyInfoRate = findViewById(R.id.tvMyInfoRate)
        progressBarMyInfo = findViewById(R.id.progressBarMyInfo)

        progressBarMyInfo.max = 100

        // 로그인 여부 확인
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
                overridePendingTransition(0, 0)
                finish()
            }


        // 하단 AI 상담 녹음 탭
        findViewById<LinearLayout>(R.id.tabRecord)
            .setOnClickListener {
                startActivity(
                    Intent(this, ConsultationRecordActivity::class.java)
                )
                overridePendingTransition(0, 0)
                finish()
            }

        // 로그아웃
        findViewById<Button>(R.id.btnLogout)
            .setOnClickListener {

                auth.signOut()

                Toast.makeText(
                    this,
                    "로그아웃되었습니다.",
                    Toast.LENGTH_SHORT
                ).show()

                moveToLogin()
            }
    }

    override fun onResume() {
        super.onResume()

        if (!::auth.isInitialized || auth.currentUser == null) {
            moveToLogin()
            return
        }

        Log.d("MyInfoDebug", "MyInfoActivity onResume 실행")

        // 사용자 프로필 불러오기
        loadUserProfile()

        // 월간 및 주차별 복용률 계산
        calculateAndApplyRateDynamically()
    }

    // 로그인 화면으로 이동
    private fun moveToLogin() {

        val intent = Intent(
            this,
            LoginActivity::class.java
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    // 현재 로그인 사용자 확인
    private fun isSameUser(userId: String): Boolean {
        return auth.currentUser?.uid == userId
    }

    // 날짜 형식
    private fun dateFormat(): SimpleDateFormat {
        return SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).apply {
            isLenient = false
        }
    }

    // 문자열 날짜를 Date로 변환
    private fun parseDate(dateString: String): Date? {
        return try {
            dateFormat().parse(dateString)
        } catch (e: Exception) {
            Log.e("MyInfoDebug", "날짜 파싱 실패: $dateString", e)
            null
        }
    }

    // Date를 문자열로 변환
    private fun formatDate(date: Date): String {
        return dateFormat().format(date)
    }

    // 오늘 날짜
    private fun getTodayString(): String {
        return formatDate(Date())
    }

    // 이번 달 시작일
    private fun getMonthStartString(): String {
        val calendar = Calendar.getInstance()
        calendar.set(Calendar.DAY_OF_MONTH, 1)
        return formatDate(calendar.time)
    }

    // 이번 달 마지막 날
    private fun getMonthEndString(): String {
        val calendar = Calendar.getInstance()

        calendar.set(
            Calendar.DAY_OF_MONTH,
            calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
        )

        return formatDate(calendar.time)
    }

    // 이번 달 첫 번째 월요일
    private fun getFirstMondayString(): String {

        val calendar = Calendar.getInstance().apply {
            time = parseDate(getMonthStartString()) ?: Date()
        }

        while (calendar.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
            calendar.add(Calendar.DAY_OF_MONTH, 1)
        }

        return formatDate(calendar.time)
    }

    // 이번 달 마지막 일요일
    private fun getLastSundayString(): String {

        val calendar = Calendar.getInstance().apply {
            time = parseDate(getMonthEndString()) ?: Date()
        }

        while (calendar.get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY) {
            calendar.add(Calendar.DAY_OF_MONTH, -1)
        }

        return formatDate(calendar.time)
    }

    // 사용자 프로필 불러오기
    private fun loadUserProfile() {

        val currentUser = auth.currentUser ?: run {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        val googleName = currentUser.displayName
            ?.takeIf { it.isNotBlank() }
            ?: "사용자"

        // 우선 Google 계정 이름 표시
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

                Log.d(
                    "MyInfoDebug",
                    "프로필 조회 성공: $userName / $birthYear"
                )
            }
            .addOnFailureListener { e ->

                if (!isSameUser(userId)) {
                    return@addOnFailureListener
                }

                Log.e(
                    "MyInfoDebug",
                    "프로필 조회 실패",
                    e
                )

                tvProfileName.text = googleName

                tvProfileInitial.text =
                    googleName.firstOrNull()?.toString() ?: "?"

                tvProfileBirthYear.text = "생년 정보 없음"
            }
    }

    // 복약 일정 날짜 계산
    // scheduleDates가 있으면 해당 날짜를 사용
    // 없으면 startDate ~ endDate로 날짜 생성
    private fun getScheduleDates(
        doc: DocumentSnapshot,
        reportStart: String,
        reportEnd: String,
        today: String
    ): List<String> {

        val savedDates = (doc.get("scheduleDates") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?: emptyList()

        val result = mutableListOf<String>()

        // 오늘 이후 날짜는 계산하지 않음
        val effectiveEnd = minOf(reportEnd, today)

        if (reportStart > effectiveEnd) {
            return emptyList()
        }

        if (savedDates.isNotEmpty()) {

            for (dateString in savedDates) {

                if (parseDate(dateString) == null) {
                    continue
                }

                if (
                    dateString >= reportStart &&
                    dateString <= effectiveEnd
                ) {
                    result.add(dateString)
                }
            }

        } else {

            val startString = doc.getString("startDate")
                ?: doc.getString("scheduleDate")
                ?: return emptyList()

            val endString = doc.getString("endDate")
                ?: startString

            val startDate = parseDate(startString)
                ?: return emptyList()

            val endDate = parseDate(endString)
                ?: return emptyList()

            val startCalendar = Calendar.getInstance().apply {
                time = startDate
            }

            val endCalendar = Calendar.getInstance().apply {
                time = endDate
            }

            val reportStartDate = parseDate(reportStart)
                ?: return emptyList()

            val effectiveEndDate = parseDate(effectiveEnd)
                ?: return emptyList()

            if (startCalendar.time.before(reportStartDate)) {
                startCalendar.time = reportStartDate
            }

            if (endCalendar.time.after(effectiveEndDate)) {
                endCalendar.time = effectiveEndDate
            }

            if (startCalendar.time.after(endCalendar.time)) {
                return emptyList()
            }

            while (!startCalendar.time.after(endCalendar.time)) {

                result.add(formatDate(startCalendar.time))

                startCalendar.add(Calendar.DAY_OF_MONTH, 1)
            }
        }

        return result.distinct().sorted()
    }

    // 주차별 날짜 범위 생성
    // week1: 첫 번째 월요일 ~ 일요일
    // week2: 다음 월요일 ~ 일요일
    private fun generateMonthlyWeeks(): List<Pair<String, String>> {

        val result = mutableListOf<Pair<String, String>>()

        val firstMonday = parseDate(getFirstMondayString())
            ?: return result

        val lastSunday = parseDate(getLastSundayString())
            ?: return result

        val calendar = Calendar.getInstance().apply {
            time = firstMonday
        }

        while (true) {

            val weekStart = calendar.clone() as Calendar

            val weekEnd = calendar.clone() as Calendar
            weekEnd.add(Calendar.DAY_OF_MONTH, 6)

            if (weekEnd.time.after(lastSunday)) {
                break
            }

            result.add(
                Pair(
                    formatDate(weekStart.time),
                    formatDate(weekEnd.time)
                )
            )

            calendar.add(Calendar.DAY_OF_MONTH, 7)
        }

        return result
    }

    // 복용 완료 상태 확인
    private fun isTakenStatus(status: String): Boolean {

        if (status.isBlank()) return false

        val lowerStatus = status.trim().lowercase(Locale.KOREA)

        return lowerStatus == "taken" ||
                lowerStatus == "completed" ||
                lowerStatus == "complete" ||
                lowerStatus == "done" ||
                lowerStatus == "true" ||
                status.contains("완료", true) ||
                status.contains("성공", true)
    }

    // 특정 알람 시간의 복용 상태 확인
    private fun isAlarmTaken(
        doc: DocumentSnapshot,
        alarmTime: String
    ): Boolean {

        val statusKey = "status_" +
                alarmTime.trim()
                    .replace(":", "_")
                    .replace(" ", "_")

        val alarmStatus = doc.get(statusKey)?.toString() ?: ""

        if (isTakenStatus(alarmStatus)) {
            return true
        }

        // 개별 알람 상태가 없으면 전체 상태 확인
        val generalStatus = doc.getString("status") ?: ""

        return isTakenStatus(generalStatus)
    }

    // 복용률 계산 및 Firestore 저장
    private fun calculateAndApplyRateDynamically() {

        val currentUser = auth.currentUser ?: run {
            moveToLogin()
            return
        }

        val userId = currentUser.uid

        // 초기 화면
        tvMyInfoRate.text = "0"
        progressBarMyInfo.progress = 0

        // 통계 기간
        val reportStart = getFirstMondayString()
        val reportEnd = getLastSundayString()
        val today = getTodayString()

        val weeks = generateMonthlyWeeks()

        // 주차별 통계 초기화
        val weeklyScheduled = mutableMapOf<Int, Int>()
        val weeklyTaken = mutableMapOf<Int, Int>()

        for (weekIndex in weeks.indices) {

            weeklyScheduled[weekIndex + 1] = 0
            weeklyTaken[weekIndex + 1] = 0
        }

        Log.d(
            "MyInfoDebug",
            "복용률 계산 시작 / UID: $userId / " +
                    "기간: $reportStart ~ $reportEnd / 오늘: $today"
        )

        Log.d(
            "MyInfoDebug",
            "생성된 주차 개수: ${weeks.size}"
        )

        // 현재 로그인 사용자의 복약 일정만 조회
        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                var monthlyScheduled = 0
                var monthlyTaken = 0

                Log.d(
                    "MyInfoDebug",
                    "조회된 복약 일정 개수: ${documents.size()}"
                )

                for (doc in documents) {

                    if (doc.getString("userId") != userId) {
                        continue
                    }

                    val type = doc.getString("type") ?: ""

                    // 병원 일정 제외
                    if (
                        type.equals("hospital", true) ||
                        type.equals("병원", true)
                    ) {
                        continue
                    }

                    // 알람 시간 목록
                    val alarms = (doc.get("alarms") as? List<*>)
                        ?.mapNotNull { it as? String }
                        ?.filter { it.isNotBlank() }
                        ?: emptyList()

                    // 복약 일정 날짜
                    val dates = getScheduleDates(
                        doc = doc,
                        reportStart = reportStart,
                        reportEnd = reportEnd,
                        today = today
                    )

                    if (dates.isEmpty()) {
                        continue
                    }

                    // 날짜별 복용 예정 및 완료 횟수 계산
                    for (dateString in dates) {

                        // 해당 날짜가 속하는 주차 확인
                        val weekNumber = weeks.indexOfFirst { week ->

                            dateString >= week.first &&
                                    dateString <= week.second

                        } + 1

                        if (weekNumber <= 0) {
                            continue
                        }

                        if (alarms.isNotEmpty()) {

                            // 알람이 있는 일정
                            for (alarmTime in alarms) {

                                monthlyScheduled++

                                weeklyScheduled[weekNumber] =
                                    (weeklyScheduled[weekNumber] ?: 0) + 1

                                val completed = isAlarmTaken(
                                    doc,
                                    alarmTime
                                )

                                if (completed) {

                                    monthlyTaken++

                                    weeklyTaken[weekNumber] =
                                        (weeklyTaken[weekNumber] ?: 0) + 1
                                }
                            }

                        } else {

                            // 알람이 없는 일정
                            monthlyScheduled++

                            weeklyScheduled[weekNumber] =
                                (weeklyScheduled[weekNumber] ?: 0) + 1

                            val status = doc.getString("status") ?: ""

                            if (isTakenStatus(status)) {

                                monthlyTaken++

                                weeklyTaken[weekNumber] =
                                    (weeklyTaken[weekNumber] ?: 0) + 1
                            }
                        }
                    }
                }

                // 월간 복용률 계산
                val monthlyRate = if (monthlyScheduled > 0) {

                    Math.round(
                        monthlyTaken.toDouble() /
                                monthlyScheduled.toDouble() * 100.0
                    ).toInt().coerceIn(0, 100)

                } else {
                    0
                }

                // 주차별 통계 생성
                val weeklyStats = mutableMapOf<String, Any>()

                for (index in weeks.indices) {

                    val weekNumber = index + 1

                    val scheduled =
                        weeklyScheduled[weekNumber] ?: 0

                    val taken =
                        weeklyTaken[weekNumber] ?: 0

                    val weeklyRate = if (scheduled > 0) {

                        Math.round(
                            taken.toDouble() /
                                    scheduled.toDouble() * 100.0
                        ).toInt().coerceIn(0, 100)

                    } else {
                        0
                    }

                    val weekData = hashMapOf<String, Any>(
                        "startdate" to weeks[index].first,
                        "enddate" to weeks[index].second,
                        "scheduled" to scheduled,
                        "taken" to taken,
                        "rate" to weeklyRate
                    )

                    weeklyStats["week$weekNumber"] = weekData

                    Log.d(
                        "MyInfoDebug",
                        "${weekNumber}주차 " +
                                "(${weeks[index].first} ~ ${weeks[index].second}) " +
                                "예정: $scheduled / 완료: $taken / " +
                                "복용률: $weeklyRate%"
                    )
                }

                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                // 화면에 월간 복용률 반영
                tvMyInfoRate.text = monthlyRate.toString()
                progressBarMyInfo.progress = monthlyRate

                Log.d(
                    "MyInfoDebug",
                    "월간 예정: $monthlyScheduled / " +
                            "월간 완료: $monthlyTaken / " +
                            "월간 복용률: $monthlyRate%"
                )

                // Firestore 저장 데이터
                val rateData = hashMapOf<String, Any>(
                    "userId" to userId,
                    "monthlyScheduled" to monthlyScheduled,
                    "monthlyTaken" to monthlyTaken,
                    "monthlyRate" to monthlyRate,
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "weeklyStats" to weeklyStats
                )

                Log.d(
                    "MyInfoDebug",
                    "medicationrates 저장 요청: $rateData"
                )

                // 사용자 UID를 문서 ID로 사용
                db.collection("medicationrates")
                    .document(userId)
                    .set(
                        rateData,
                        SetOptions.merge()
                    )
                    .addOnSuccessListener {

                        Log.d(
                            "MyInfoDebug",
                            "medicationrates 저장 성공 / 문서 ID: $userId"
                        )
                    }
                    .addOnFailureListener { e ->

                        Log.e(
                            "MyInfoDebug",
                            "medicationrates 저장 실패",
                            e
                        )
                    }
            }
            .addOnFailureListener { e ->

                Log.e(
                    "MyInfoDebug",
                    "복약 일정 조회 실패",
                    e
                )

                if (!isSameUser(userId)) {
                    return@addOnFailureListener
                }

                tvMyInfoRate.text = "0"
                progressBarMyInfo.progress = 0
            }
    }
}
