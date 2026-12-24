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
import kotlin.math.roundToInt
import androidx.appcompat.app.AlertDialog
import java.util.UUID
import java.time.LocalDate
import java.time.temporal.ChronoUnit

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
            startActivity(
                Intent(this, GuardianConnectActivity::class.java)
            )
        }

        // 보호자 연결 해제하기
        findViewById<LinearLayout>(R.id.btnGuardianDisconnect).setOnClickListener {
            showDisconnectConfirmDialog()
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

    // 4주 단위 복약률 기간 생성
// 최초 기준일은 2026-11-30이며, 28일마다 다음 기간으로 이동한다.
    private fun getCurrentFourWeekRange(): Pair<String, String> {

        val anchorDate = LocalDate.of(2026, 11, 30)
        val today = LocalDate.now()

        val daysFromAnchor = ChronoUnit.DAYS.between(anchorDate, today)
        val periodIndex = Math.floorDiv(daysFromAnchor, 28L)

        val periodStart = anchorDate.plusDays(periodIndex * 28L)
        val periodEnd = periodStart.plusDays(27)

        return Pair(
            periodStart.toString(),
            periodEnd.toString()
        )
    }

    // 현재 4주 기간을 월요일~일요일의 4개 주차로 나눈다.
    private fun generateMonthlyWeeks(): List<Pair<String, String>> {

        val (periodStart, _) = getCurrentFourWeekRange()
        val startDate = LocalDate.parse(periodStart)

        return (0 until 4).map { index ->

            val weekStart = startDate.plusDays(index * 7L)
            val weekEnd = weekStart.plusDays(6)

            Pair(
                weekStart.toString(),
                weekEnd.toString()
            )
        }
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

    // 보호자 연결 해제 확인 창
    private fun showDisconnectConfirmDialog() {
        AlertDialog.Builder(this)
            .setTitle("보호자 연결 해제")
            .setMessage(
                "보호자에게 연결 해제 요청을 보내시겠어요?\n\n" +
                        "상대방이 요청을 수락해야 연결이 해제됩니다."
            )
            .setNegativeButton("취소", null)
            .setPositiveButton("요청 보내기") { _, _ ->
                requestGuardianDisconnect()
            }
            .show()
    }

    // 보호자 연결 해제 요청 전송
    // 보호자 연결 해제 요청 전송
    // ID 연결인지 QR 연결인지 먼저 확인
    private fun requestGuardianDisconnect() {
        val currentUid = auth.currentUser?.uid

        if (currentUid == null) {
            moveToLogin()
            return
        }

        Toast.makeText(
            this,
            "현재 연결 상태를 확인하고 있어요.",
            Toast.LENGTH_SHORT
        ).show()

        // 1. 먼저 ID 연결 확인
        db.collection("idconnections")
            .whereEqualTo("userUid", currentUid)
            .get()
            .addOnSuccessListener { documents ->

                if (!isSameUser(currentUid)) return@addOnSuccessListener

                val activeIdConnections = documents.documents.filter { document ->
                    document.getString("source") == "id" &&
                            document.getString("status") in
                            listOf("accepted", "disconnect_pending")
                }

                // 중복된 ID 연결이 있으면 임의로 하나를 선택하지 않음
                if (activeIdConnections.size > 1) {
                    showDisconnectError(
                        "여러 개의 ID 연결 정보가 확인되었습니다. 관리자에게 문의해 주세요."
                    )
                    return@addOnSuccessListener
                }

                val idConnection = activeIdConnections.firstOrNull()

                if (idConnection != null) {
                    val status = idConnection.getString("status")

                    // 이미 해제 요청을 보낸 상태
                    if (status == "disconnect_pending") {
                        showDisconnectPendingDialog()
                        return@addOnSuccessListener
                    }

                    // 2. ID 연결이면 Firestore 직접 처리
                    requestIdConnectionDisconnect(
                        currentUid = currentUid,
                        connectionId = idConnection.id
                    )

                } else {
                    // 3. ID 연결이 없으면 QR 연결 해제 요청
                    requestQrConnectionDisconnect(currentUid)
                }
            }
            .addOnFailureListener { error ->

                if (!isSameUser(currentUid)) return@addOnFailureListener

                Log.e(
                    "MyInfoDebug",
                    "ID 연결 조회 실패",
                    error
                )

                // 조회 실패를 연결 없음으로 판단하면 안 되므로
                // QR 연결 해제를 시도하지 않음
                showDisconnectError(
                    "현재 연결 상태를 확인하지 못했어요.\n인터넷 연결을 확인한 후 다시 시도해 주세요."
                )
            }
    }


    // =====================================================
    // ID 검색으로 연결된 보호자 연결 해제 요청
    // Cloudflare Worker를 사용하지 않고 Firestore 직접 처리
    // =====================================================
    private fun requestIdConnectionDisconnect(
        currentUid: String,
        connectionId: String
    ) {
        if (!isSameUser(currentUid)) return

        val connectionRef = db.collection("idconnections")
            .document(connectionId)

        val requestId = UUID.randomUUID().toString()

        Toast.makeText(
            this,
            "보호자에게 연결 해제 요청을 보내는 중이에요.",
            Toast.LENGTH_SHORT
        ).show()

        db.runTransaction { transaction ->

            // 연결 문서 읽기
            val connectionSnapshot = transaction.get(connectionRef)

            if (!connectionSnapshot.exists()) {
                throw IllegalStateException("연결 정보를 찾을 수 없습니다.")
            }

            val savedUserUid =
                connectionSnapshot.getString("userUid")

            val savedSource =
                connectionSnapshot.getString("source")

            val savedStatus =
                connectionSnapshot.getString("status")

            // ID 연결인지 확인
            if (savedSource != "id") {
                throw IllegalStateException("ID 연결 정보가 아닙니다.")
            }

            // 현재 로그인한 사용자 본인의 연결인지 확인
            if (savedUserUid != currentUid) {
                throw IllegalStateException("연결 계정 정보가 일치하지 않습니다.")
            }

            // 이미 요청된 상태라면 중복 요청하지 않음
            if (savedStatus == "disconnect_pending") {
                return@runTransaction "disconnect_pending"
            }

            if (savedStatus != "accepted") {
                throw IllegalStateException("현재 연결 상태에서는 해제 요청을 보낼 수 없습니다.")
            }

            // ID 연결 해제 요청 기록
            transaction.update(
                connectionRef,
                mapOf(
                    "status" to "disconnect_pending",
                    "disconnectRequestId" to requestId,
                    "disconnectRequestedBy" to currentUid,
                    "disconnectRequestedByRole" to "user",
                    "disconnectRequestedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            "disconnect_pending"
        }
            .addOnSuccessListener { result ->

                if (!isSameUser(currentUid)) return@addOnSuccessListener

                if (result == "disconnect_pending") {
                    showDisconnectPendingDialog()
                }
            }
            .addOnFailureListener { error ->

                if (!isSameUser(currentUid)) return@addOnFailureListener

                Log.e(
                    "MyInfoDebug",
                    "ID 연결 해제 요청 실패",
                    error
                )

                showDisconnectError(
                    error.message
                        ?.takeIf { it.isNotBlank() }
                        ?: "ID 연결 해제 요청을 보내지 못했어요."
                )
            }
    }


    // =====================================================
    // QR 연결 해제 요청
    // QR 연결만 기존 Cloudflare Worker 사용
    // =====================================================
    private fun requestQrConnectionDisconnect(currentUid: String) {

        if (!isSameUser(currentUid)) return

        Toast.makeText(
            this,
            "보호자에게 연결 해제 요청을 보내는 중이에요.",
            Toast.LENGTH_SHORT
        ).show()

        CareMateWorkerApi.requestQrDisconnect(
            object : CareMateWorkerApi.ApiCallback {

                override fun onSuccess(response: org.json.JSONObject) {
                    runOnUiThread {

                        if (!isSameUser(currentUid)) {
                            return@runOnUiThread
                        }

                        val status = response.optString("status")

                        if (status == "disconnect_pending") {
                            showDisconnectPendingDialog()
                        } else {
                            AlertDialog.Builder(this@MyInfoActivity)
                                .setTitle("요청 처리 확인")
                                .setMessage(
                                    "요청은 처리되었지만 연결 해제 상태를 확인할 수 없어요.\n\n" +
                                            "잠시 후 다시 확인해 주세요."
                                )
                                .setPositiveButton("확인", null)
                                .show()
                        }
                    }
                }

                override fun onError(message: String) {
                    runOnUiThread {

                        if (!isSameUser(currentUid)) {
                            return@runOnUiThread
                        }

                        Log.e(
                            "MyInfoDebug",
                            "QR 연결 해제 요청 실패: $message"
                        )

                        showDisconnectError(message)
                    }
                }
            }
        )
    }


    // =====================================================
    // 연결 해제 요청 전송 완료 안내
    // =====================================================
    private fun showDisconnectPendingDialog() {
        if (isFinishing || isDestroyed) return

        AlertDialog.Builder(this)
            .setTitle("요청 전송 완료")
            .setMessage(
                "보호자에게 연결 해제 요청을 보냈어요.\n\n" +
                        "상대방이 수락하면 연결이 해제됩니다."
            )
            .setPositiveButton("확인", null)
            .show()
    }


    // =====================================================
    // 연결 해제 요청 오류 안내
    // =====================================================
    private fun showDisconnectError(message: String) {
        if (isFinishing || isDestroyed) return

        AlertDialog.Builder(this)
            .setTitle("요청 실패")
            .setMessage(
                "연결 해제 요청을 보내지 못했어요.\n\n$message"
            )
            .setPositiveButton("확인", null)
            .show()
    }

    // 복약 달성률 계산 및 적용
    private fun calculateAndApplyRate() {

        val userId = auth.currentUser?.uid ?: run {
            moveToLogin()
            return
        }

        val weeks = generateMonthlyWeeks()
        val today = todayString()

        // 현재 4주 복약률 기간
        val (periodStart, periodEnd) = getCurrentFourWeekRange()

        // 전체 4주 예정 및 완료 횟수
        var monthlyScheduled = 0
        var monthlyTaken = 0

        // 주차별 예정 및 완료 횟수
        val weeklyScheduled = MutableList(4) { 0 }
        val weeklyTaken = MutableList(4) { 0 }

        Log.d(
            "MyInfoDebug",
            "4주 복약률 계산 시작: 기간=$periodStart~$periodEnd, 오늘=$today"
        )

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                // 조회 도중 계정이 바뀌었으면 중단
                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                Log.d(
                    "MyInfoDebug",
                    "조회된 일정 수=${documents.size()}, " +
                            "4주 기간=$periodStart~$periodEnd"
                )

                for (doc in documents) {

                    // 다른 사용자의 일정 제외
                    if (doc.getString("userId") != userId) {
                        continue
                    }

                    // 약 복용 일정만 집계
                    val type = doc.getString("type") ?: ""

                    if (!type.equals("medicine", ignoreCase = true)) {
                        continue
                    }

                    // 알람 시간 가져오기
                    val alarms = getMedicineAlarmTimes(doc)

                    if (alarms.isEmpty()) {
                        continue
                    }

                    // 현재 4주 기간에 해당하는 일정 날짜 가져오기
                    // 미래 일정도 포함한다.
                    val dates = getScheduleDates(
                        doc = doc,
                        reportStart = periodStart,
                        reportEnd = periodEnd
                    )

                    for (date in dates) {

                        // 해당 날짜가 몇 주차에 속하는지 확인
                        val weekIndex = weeks.indexOfFirst {
                            date >= it.first && date <= it.second
                        }

                        for (originalTime in alarms) {

                            // 삭제된 알람 제외
                            if (isDeletedAlarm(doc, date, originalTime)) {
                                continue
                            }

                            // 날짜별 복약 상태 확인
                            val status = getDailyStatus(
                                doc,
                                date,
                                originalTime
                            )

                            // 삭제 상태 알람 제외
                            if (status == "DELETED") {
                                continue
                            }

                            // ---------------------------------
                            // 1. 전체 4주 복약률 계산
                            // ---------------------------------

                            // 미래 날짜도 예정 횟수에 포함
                            monthlyScheduled++

                            // 오늘까지 실제 완료된 알람만 완료 횟수에 포함
                            if (date <= today && status == "COMPLETED") {
                                monthlyTaken++
                            }

                            // ---------------------------------
                            // 2. 주간 복약률 계산
                            // ---------------------------------

                            if (weekIndex != -1) {

                                // 주간 예정 횟수
                                weeklyScheduled[weekIndex]++

                                // 주간 완료 횟수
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

                // ---------------------------------
                // 3. 전체 4주 달성률 계산
                // ---------------------------------

                val monthlyRate = if (monthlyScheduled > 0) {

                    (
                            monthlyTaken.toDouble() /
                                    monthlyScheduled.toDouble() * 100.0
                            ).roundToInt().coerceIn(0, 100)

                } else {
                    0
                }

                // ---------------------------------
                // 4. 주간 통계 데이터 생성
                // ---------------------------------

                val weeklyStats = hashMapOf<String, Any>()

                for (index in weeks.indices) {

                    val weekScheduled = weeklyScheduled[index]
                    val weekTaken = weeklyTaken[index]

                    val weekRate = if (weekScheduled > 0) {

                        weekTaken.toDouble() /
                                weekScheduled.toDouble() * 100.0

                    } else {
                        0.0
                    }

                    val weeklyData = hashMapOf<String, Any>(
                        "startdate" to weeks[index].first,
                        "enddate" to weeks[index].second,
                        "scheduled" to weekScheduled,
                        "taken" to weekTaken,
                        "rate" to weekRate
                    )

                    weeklyStats["week${index + 1}"] = weeklyData

                    Log.d(
                        "MyInfoDebug",
                        "${index + 1}주차: " +
                                "기간=${weeks[index].first}~${weeks[index].second}, " +
                                "예정=$weekScheduled, 완료=$weekTaken, " +
                                "달성률=${weekRate.roundToInt()}%"
                    )
                }

                // 저장 전 계정 재확인
                if (!isSameUser(userId)) {
                    return@addOnSuccessListener
                }

                // ---------------------------------
                // 5. 내 정보 화면에 복약률 적용
                // ---------------------------------

                tvMyInfoRate.text = monthlyRate.toString()
                progressBarMyInfo.progress = monthlyRate

                Log.d(
                    "MyInfoDebug",
                    "4주 전체 결과: 기간=$periodStart~$periodEnd, " +
                            "예정=$monthlyScheduled, 완료=$monthlyTaken, " +
                            "달성률=$monthlyRate%"
                )

                // ---------------------------------
                // 6. Firestore에 복약률 저장
                // ---------------------------------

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

                        if (!isSameUser(userId)) {
                            return@addOnSuccessListener
                        }

                        Log.d(
                            "MyInfoDebug",
                            "4주 복약률 Firestore 저장 성공"
                        )
                    }
                    .addOnFailureListener { e ->

                        Log.e(
                            "MyInfoDebug",
                            "복약률 Firestore 저장 실패",
                            e
                        )
                    }
            }
            .addOnFailureListener { e ->

                if (!isSameUser(userId)) {
                    return@addOnFailureListener
                }

                Log.e(
                    "MyInfoDebug",
                    "복약 일정 조회 실패",
                    e
                )
            }
    }
}