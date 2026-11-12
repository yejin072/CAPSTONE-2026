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

        findViewById<LinearLayout>(R.id.btnRateDetail).setOnClickListener {
            startActivity(Intent(this, RateDetailActivity::class.java))
        }

        findViewById<LinearLayout>(R.id.btnAlarmSettinginfo).setOnClickListener {
            startActivity(Intent(this, AlarmSettinginfoActivity::class.java))
        }

        findViewById<LinearLayout>(R.id.tabHome).setOnClickListener {
            startActivity(Intent(this, HomeActivity::class.java))
            overridePendingTransition(0, 0)
            finish()
        }

        findViewById<LinearLayout>(R.id.tabSchedule).setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java))
            overridePendingTransition(0, 0)
            finish()
        }

        findViewById<LinearLayout>(R.id.tabRecord).setOnClickListener {
            startActivity(Intent(this, ConsultationRecordActivity::class.java))
            overridePendingTransition(0, 0)
            finish()
        }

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

    private fun moveToLogin() {
        val intent = Intent(this, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    private fun isSameUser(userId: String): Boolean {
        return auth.currentUser?.uid == userId
    }

    private fun dateFormat(): SimpleDateFormat {
        return SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).apply {
            isLenient = false
        }
    }

    private fun parseDate(value: String): Date? {
        return try {
            dateFormat().parse(value)
        } catch (e: Exception) {
            Log.e("MyInfoDebug", "날짜 파싱 실패: $value", e)
            null
        }
    }

    private fun formatDate(date: Date): String {
        return dateFormat().format(date)
    }

    private fun todayString(): String {
        return formatDate(Date())
    }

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

    // 이번 달의 완전한 월요일~일요일 주차를 생성한다.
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

    // scheduleDates가 있으면 해당 날짜를 사용하고,
    // 없으면 startDate~endDate를 사용한다.
    // 집계 종료일은 오늘을 넘지 않는다.
    private fun getScheduleDates(
        doc: DocumentSnapshot,
        reportStart: String,
        reportEnd: String,
        today: String
    ): List<String> {

        val effectiveEnd = minOf(reportEnd, today)
        if (reportStart > effectiveEnd) return emptyList()

        val savedDates = (doc.get("scheduleDates") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.filter { it.isNotBlank() && parseDate(it) != null }
            ?.distinct()

        if (!savedDates.isNullOrEmpty()) {
            return savedDates
                .filter { it >= reportStart && it <= effectiveEnd }
                .sorted()
        }

        val startString = doc.getString("startDate")
            ?: doc.getString("scheduleDate")
            ?: return emptyList()

        val endString = doc.getString("endDate") ?: startString

        val startDate = parseDate(startString) ?: return emptyList()
        val endDate = parseDate(endString) ?: return emptyList()
        val rangeStart = parseDate(reportStart) ?: return emptyList()
        val rangeEnd = parseDate(effectiveEnd) ?: return emptyList()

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

    // dailyStatus[날짜][원래 알람 시간]만 사용한다.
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

    // 원래 알람 또는 변경된 알람 시간이 삭제 목록에 있으면 제외한다.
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

    private fun calculateAndApplyRate() {
        val userId = auth.currentUser?.uid ?: run {
            moveToLogin()
            return
        }

        val weeks = generateMonthlyWeeks()

        if (weeks.isEmpty()) {
            Log.w("MyInfoDebug", "이번 달에 집계할 완전한 주차가 없습니다.")
            tvMyInfoRate.text = "0"
            progressBarMyInfo.progress = 0
            return
        }

        val today = todayString()
        val reportStart = weeks.first().first
        val reportEnd = weeks.last().second

        val weeklyScheduled = MutableList(weeks.size) { 0 }
        val weeklyTaken = MutableList(weeks.size) { 0 }

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                if (!isSameUser(userId)) return@addOnSuccessListener

                var scheduledCount = 0
                var takenCount = 0

                Log.d(
                    "MyInfoDebug",
                    "조회된 일정 수=${documents.size()}, 기간=$reportStart~$reportEnd, 오늘=$today"
                )

                for (doc in documents) {
                    if (doc.getString("userId") != userId) continue

                    val type = doc.getString("type") ?: ""
                    if (!type.equals("medicine", ignoreCase = true)) {
                        continue
                    }

                    val alarms = getMedicineAlarmTimes(doc)
                    if (alarms.isEmpty()) continue

                    val dates = getScheduleDates(
                        doc = doc,
                        reportStart = reportStart,
                        reportEnd = reportEnd,
                        today = today
                    )

                    for (date in dates) {
                        val weekIndex = weeks.indexOfFirst {
                            date >= it.first && date <= it.second
                        }

                        if (weekIndex == -1) continue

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

                            // 모든 유효한 원래 알람은 예정 횟수에 포함한다.
                            scheduledCount++
                            weeklyScheduled[weekIndex]++

                            // COMPLETED만 완료 횟수에 포함한다.
                            if (status == "COMPLETED") {
                                takenCount++
                                weeklyTaken[weekIndex]++
                            }

                            Log.d(
                                "MyInfoDebug",
                                "집계: 날짜=$date, 시간=$originalTime, 상태=$status"
                            )
                        }
                    }
                }

                // 월간 달성률 = 월간 완료 횟수 / 월간 예정 횟수 * 100
                val monthlyRate = if (scheduledCount > 0) {
                    (takenCount.toDouble() / scheduledCount.toDouble() * 100.0)
                        .roundToInt()
                        .coerceIn(0, 100)
                } else {
                    0
                }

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

                tvMyInfoRate.text = monthlyRate.toString()
                progressBarMyInfo.progress = monthlyRate

                Log.d(
                    "MyInfoDebug",
                    "월간 결과: 예정=$scheduledCount, 완료=$takenCount, 달성률=$monthlyRate%"
                )

                val rateData = hashMapOf<String, Any>(
                    "userId" to userId,
                    "monthlyScheduled" to scheduledCount,
                    "monthlyTaken" to takenCount,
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