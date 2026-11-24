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
import kotlin.jvm.java
import kotlin.math.roundToInt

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

        tvProfileName = findViewById(R.id.tvProfileName)
        tvProfileBirthYear = findViewById(R.id.tvProfileBirthYear)
        tvProfileInitial = findViewById(R.id.tvProfileInitial)

        tvMyInfoRate = findViewById(R.id.tvMyInfoRate)
        progressBarMyInfo = findViewById(R.id.progressBarMyInfo)
        progressBarMyInfo.max = 100

        tvMyInfoRate.text = "0"
        progressBarMyInfo.progress = 0

        if (auth.currentUser == null) {
            moveToLogin()
            return
        }

        // 복용률 상세보기
        findViewById<LinearLayout>(R.id.btnRateDetail).setOnClickListener {
            startActivity(Intent(this, RateDetailActivity::class.java))
        }

        // 알림 설정
        findViewById<LinearLayout>(R.id.btnAlarmSettinginfo).setOnClickListener {
            startActivity(Intent(this, AlarmSettinginfoActivity::class.java))
        }

        // 보호자 추가하기
        findViewById<LinearLayout>(R.id.btnGuardianAdd).setOnClickListener {
            Toast.makeText(
                this,
                "보호자 연결 기능을 준비 중입니다.",
                Toast.LENGTH_SHORT
            ).show()
        }

        // 하단 홈 탭
        findViewById<LinearLayout>(R.id.tabHome).setOnClickListener {
            startActivity(Intent(this, HomeActivity::class.java))
            overridePendingTransition(0, 0)
            finish()
        }

        // 하단 일정 탭
        findViewById<LinearLayout>(R.id.tabSchedule).setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java))
            overridePendingTransition(0, 0)
            finish()
        }

        // 하단 녹음 탭
        findViewById<LinearLayout>(R.id.tabRecord).setOnClickListener {
            startActivity(Intent(this, ConsultationRecordActivity::class.java))
            overridePendingTransition(0, 0)
            finish()
        }

        // 로그아웃
        findViewById<Button>(R.id.btnLogout).setOnClickListener {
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

        loadUserProfile()
        calculateAndApplyRate()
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

    // 날짜 형식
    private fun dateFormat(): SimpleDateFormat {
        return SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).apply {
            isLenient = false
        }
    }

    // 문자열을 날짜로 변환
    private fun parseDate(value: String): Date? {
        return try {
            dateFormat().parse(value)
        } catch (e: Exception) {
            Log.e("MyInfoDebug", "날짜 파싱 실패: $value", e)
            null
        }
    }

    // 날짜를 문자열로 변환
    private fun formatDate(date: Date): String {
        return dateFormat().format(date)
    }

    // 오늘 날짜
    private fun todayString(): String {
        return formatDate(Date())
    }

    // 로그인한 사용자 프로필 불러오기
    private fun loadUserProfile() {
        val user = auth.currentUser ?: return
        val userId = user.uid

        val googleName = user.displayName
            ?.takeIf { it.isNotBlank() }
            ?: "사용자"

        tvProfileName.text = googleName
        tvProfileInitial.text = googleName.firstOrNull()?.toString() ?: "?"
        tvProfileBirthYear.text = "생년 정보 확인 중..."

        db.collection("users")
            .document(userId)
            .get()
            .addOnSuccessListener { document ->
                if (!isSameUser(userId)) return@addOnSuccessListener

                val savedName = document.getString("name")
                    ?.takeIf { it.isNotBlank() }

                val name = savedName ?: googleName

                tvProfileName.text = name
                tvProfileInitial.text = name.firstOrNull()?.toString() ?: "?"

                val birthYear = document.getLong("birthYear")

                tvProfileBirthYear.text =
                    if (birthYear != null) "${birthYear}년생"
                    else "생년 정보 없음"
            }
            .addOnFailureListener { e ->
                if (!isSameUser(userId)) return@addOnFailureListener

                Log.e("MyInfoDebug", "프로필 조회 실패", e)

                tvProfileName.text = googleName
                tvProfileInitial.text = googleName.firstOrNull()?.toString() ?: "?"
                tvProfileBirthYear.text = "생년 정보 없음"
            }
    }

    // 이번 달의 완전한 월요일~일요일 주차 생성
    private fun generateMonthlyWeeks(): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()

        val now = Calendar.getInstance()
        val month = now.get(Calendar.MONTH)
        val year = now.get(Calendar.YEAR)

        val calendar = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
        }

        while (calendar.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
            calendar.add(Calendar.DAY_OF_MONTH, 1)
        }

        while (
            calendar.get(Calendar.MONTH) == month &&
            calendar.get(Calendar.YEAR) == year
        ) {
            val start = calendar.clone() as Calendar
            val end = calendar.clone() as Calendar
            end.add(Calendar.DAY_OF_MONTH, 6)

            if (
                end.get(Calendar.MONTH) != month ||
                end.get(Calendar.YEAR) != year
            ) {
                break
            }

            result.add(
                Pair(
                    formatDate(start.time),
                    formatDate(end.time)
                )
            )

            calendar.add(Calendar.DAY_OF_MONTH, 7)
        }

        return result
    }

    // 월간 통계 범위: 해당 월 1일~말일
    private fun getCurrentMonthRange(): Pair<String, String> {
        val startCalendar = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
        }

        val endCalendar = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
        }

        return Pair(
            formatDate(startCalendar.time),
            formatDate(endCalendar.time)
        )
    }

    // 통계 기간에 해당하는 복약 일정 날짜 가져오기
    // 미래 날짜도 분모 집계를 위해 포함
    private fun getScheduleDates(
        doc: DocumentSnapshot,
        reportStart: String,
        reportEnd: String
    ): List<String> {

        if (reportStart > reportEnd) return emptyList()

        val savedDates = (doc.get("scheduleDates") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.filter { it.isNotBlank() && parseDate(it) != null }
            ?.distinct()

        if (!savedDates.isNullOrEmpty()) {
            return savedDates
                .filter { it >= reportStart && it <= reportEnd }
                .sorted()
        }

        val startString = doc.getString("startDate")
            ?: doc.getString("scheduleDate")
            ?: return emptyList()

        val endString = doc.getString("endDate") ?: startString

        val startDate = parseDate(startString) ?: return emptyList()
        val endDate = parseDate(endString) ?: return emptyList()
        val rangeStart = parseDate(reportStart) ?: return emptyList()
        val rangeEnd = parseDate(reportEnd) ?: return emptyList()

        val start = Calendar.getInstance().apply {
            time = if (startDate.before(rangeStart)) rangeStart else startDate
        }

        val end = Calendar.getInstance().apply {
            time = if (endDate.after(rangeEnd)) rangeEnd else endDate
        }

        if (start.time.after(end.time)) return emptyList()

        val result = mutableListOf<String>()

        while (!start.time.after(end.time)) {
            result.add(formatDate(start.time))
            start.add(Calendar.DAY_OF_MONTH, 1)
        }

        return result
    }

    // 복약 알람 시간 가져오기
    private fun getMedicineAlarmTimes(doc: DocumentSnapshot): List<String> {
        val alarms = (doc.get("alarms") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() && it != "시간 미정" }
            ?.distinct()
            ?: emptyList()

        if (alarms.isNotEmpty()) return alarms

        val scheduleTime = doc.getString("scheduleTime")?.trim()

        return if (!scheduleTime.isNullOrBlank() && scheduleTime != "시간 미정") {
            listOf(scheduleTime)
        } else {
            emptyList()
        }
    }

    // 날짜별 복약 상태 가져오기
    private fun getDailyStatus(
        doc: DocumentSnapshot,
        date: String,
        originalTime: String
    ): String {

        val dailyStatus = doc.get("dailyStatus") as? Map<*, *>
            ?: return ""

        val dateStatus = dailyStatus[date] as? Map<*, *>
            ?: return ""

        return dateStatus[originalTime]
            ?.toString()
            ?.trim()
            ?.uppercase(Locale.KOREA)
            ?: ""
    }

    // 삭제된 알람인지 확인
    private fun isDeletedAlarm(
        doc: DocumentSnapshot,
        date: String,
        originalTime: String
    ): Boolean {

        val deletedAlarms = doc.get("deletedAlarms") as? Map<*, *>

        val deletedTimes = (deletedAlarms?.get(date) as? List<*>)
            ?.mapNotNull { it?.toString() }
            ?: emptyList()

        val overrides = doc.get("dailyAlarmOverrides") as? Map<*, *>
        val dateOverrides = overrides?.get(date) as? Map<*, *>
        val changedTime = dateOverrides?.get(originalTime)?.toString()

        return originalTime in deletedTimes ||
                (!changedTime.isNullOrBlank() && changedTime in deletedTimes)
    }

    // 복약 달성률 계산 및 적용
    private fun calculateAndApplyRate() {
        val userId = auth.currentUser?.uid ?: run {
            moveToLogin()
            return
        }

        val weeks = generateMonthlyWeeks()
        val today = todayString()

        // 월간 통계 범위: 해당 월 1일~말일 전체
        val (monthStart, monthEnd) = getCurrentMonthRange()

        // 주간 통계는 각 주차별로 별도 집계
        val weeklyScheduled = MutableList(weeks.size) { 0 }
        val weeklyTaken = MutableList(weeks.size) { 0 }

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->
                if (!isSameUser(userId)) return@addOnSuccessListener

                var monthlyScheduled = 0
                var monthlyTaken = 0

                Log.d(
                    "MyInfoDebug",
                    "조회된 일정 수=${documents.size()}, " +
                            "월간 기간=$monthStart~$monthEnd, 오늘=$today"
                )

                for (doc in documents) {
                    if (doc.getString("userId") != userId) continue

                    val type = doc.getString("type") ?: ""
                    if (!type.equals("medicine", ignoreCase = true)) {
                        continue
                    }

                    val alarms = getMedicineAlarmTimes(doc)
                    if (alarms.isEmpty()) continue

                    // 월 전체 날짜를 가져오므로 미래 일정도 포함
                    val dates = getScheduleDates(
                        doc = doc,
                        reportStart = monthStart,
                        reportEnd = monthEnd
                    )

                    for (date in dates) {
                        val weekIndex = weeks.indexOfFirst {
                            date >= it.first && date <= it.second
                        }

                        for (originalTime in alarms) {

                            if (isDeletedAlarm(doc, date, originalTime)) {
                                continue
                            }

                            val status = getDailyStatus(
                                doc,
                                date,
                                originalTime
                            )

                            if (status == "DELETED") {
                                continue
                            }

                            // 1. 월간 분모: 해당 월에 예정된 모든 유효 알람
                            // 미래 날짜도 포함
                            monthlyScheduled++

                            // 2. 월간 분자: 오늘까지 실제 완료된 알람만 포함
                            if (date <= today && status == "COMPLETED") {
                                monthlyTaken++
                            }

                            // 3. 주간 분모와 분자 별도 집계
                            if (weekIndex != -1) {
                                weeklyScheduled[weekIndex]++

                                if (date <= today && status == "COMPLETED") {
                                    weeklyTaken[weekIndex]++
                                }
                            }

                            Log.d(
                                "MyInfoDebug",
                                "집계: 날짜=$date, 시간=$originalTime, " +
                                        "상태=$status, 주차=${weekIndex + 1}, " +
                                        "오늘=$today"
                            )
                        }
                    }
                }

                // 월간 달성률 = 완료 횟수 / 예정 횟수 * 100
                val monthlyRate = if (monthlyScheduled > 0) {
                    (monthlyTaken.toDouble() / monthlyScheduled.toDouble() * 100.0)
                        .roundToInt()
                        .coerceIn(0, 100)
                } else {
                    0
                }

                // 주간 통계 데이터 생성
                val weeklyStats = hashMapOf<String, Any>()

                for (index in weeks.indices) {
                    val weekScheduled = weeklyScheduled[index]
                    val weekTaken = weeklyTaken[index]

                    val weekRate = if (weekScheduled > 0) {
                        weekTaken.toDouble() / weekScheduled.toDouble() * 100.0
                    } else {
                        0.0
                    }

                    weeklyStats["week${index + 1}"] = hashMapOf(
                        "startdate" to weeks[index].first,
                        "enddate" to weeks[index].second,
                        "scheduled" to weekScheduled,
                        "taken" to weekTaken,
                        "rate" to weekRate
                    )

                    Log.d(
                        "MyInfoDebug",
                        "${index + 1}주차: 예정=$weekScheduled, 완료=$weekTaken, " +
                                "달성률=${weekRate.roundToInt()}%"
                    )
                }

                if (!isSameUser(userId)) return@addOnSuccessListener

                // 화면에 월간 달성률 적용
                tvMyInfoRate.text = monthlyRate.toString()
                progressBarMyInfo.progress = monthlyRate

                Log.d(
                    "MyInfoDebug",
                    "월간 결과: 기간=$monthStart~$monthEnd, " +
                            "예정=$monthlyScheduled, 완료=$monthlyTaken, " +
                            "달성률=$monthlyRate%"
                )

                // Firestore에 복약 달성률 저장
                val rateData = hashMapOf<String, Any>(
                    "userId" to userId,
                    "monthlyScheduled" to monthlyScheduled,
                    "monthlyTaken" to monthlyTaken,
                    "monthlyRate" to monthlyRate,
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "weeklyStats" to weeklyStats
                )

                db.collection("medicationrates")
                    .document(userId)
                    .set(rateData, SetOptions.merge())
                    .addOnSuccessListener {
                        Log.d("MyInfoDebug", "달성률 Firestore 저장 성공")
                    }
                    .addOnFailureListener { e ->
                        Log.e("MyInfoDebug", "달성률 Firestore 저장 실패", e)
                    }
            }
            .addOnFailureListener { e ->
                Log.e("MyInfoDebug", "복약 일정 조회 실패", e)
            }
    }
}