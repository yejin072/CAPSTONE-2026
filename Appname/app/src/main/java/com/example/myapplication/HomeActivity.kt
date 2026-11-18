
package com.example.myapplication

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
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
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.DocumentSnapshot
import java.util.Calendar
import java.util.Locale
import android.graphics.drawable.ColorDrawable
import android.widget.ImageView
import android.content.res.ColorStateList
import android.util.Log

class HomeActivity : AppCompatActivity() {

    private var currentYear = 0
    private var currentMonth = 0
    private var currentDay = 0

    private var isRestoringAlarms = false

    // AlarmReceiver와 공유하는 알람 식별값
    private companion object {
        const val ACTION_ALARM =
            "com.example.myapplication.ACTION_ALARM"

        const val EXTRA_MEDICINE_NAME = "medicine_name"
        const val EXTRA_MEDICINE_TIME = "medicine_time"
        const val EXTRA_ORIGINAL_MEDICINE_TIME =
            "original_medicine_time"
        const val EXTRA_MEDICINE_TYPE = "medicine_type"
        const val EXTRA_GROUP_ID = "group_id"
        const val EXTRA_DOCUMENT_ID = "document_id"
        const val EXTRA_SCHEDULE_YEAR = "schedule_year"
        const val EXTRA_SCHEDULE_MONTH = "schedule_month"
        const val EXTRA_SCHEDULE_DAY = "schedule_day"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }

    // ScheduleAddActivity와 동일한 알람 ID 생성 방식
    private fun createAlarmId(
        documentId: String,
        date: String,
        time: String
    ): Int {
        return (("$documentId|$date|$time")
            .hashCode()
            .and(0x7FFFFFFF) % 1_000_000) + 1
    }

    // 홈 화면에 표시할 복약 일정 데이터
    private data class HomeMedicationEntry(
        val document: DocumentSnapshot,
        val title: String,
        val alarmTime: String,
        var status: String
    )

    // =====================================
// 로그인한 사용자의 이름 불러오기
// =====================================

    private fun loadUserNameFromFirestore() {

        val currentUser = FirebaseAuth.getInstance().currentUser

        val nameText = findViewById<TextView>(R.id.nameText)

        if (currentUser == null) {
            nameText?.text = "사용자님"
            return
        }

        val userId = currentUser.uid

        // 이름 조회 중 잘못된 기본 이름이 표시되지 않도록 설정
        nameText?.text = "사용자님"

        FirebaseFirestore.getInstance()
            .collection("users")
            .document(userId)
            .get()
            .addOnSuccessListener { document ->

                // 조회 도중 로그인 계정이 바뀌었으면 중단
                if (FirebaseAuth.getInstance().currentUser?.uid != userId) {
                    return@addOnSuccessListener
                }

                if (document.exists()) {

                    val userName = document.getString("name")

                    if (!userName.isNullOrBlank()) {
                        nameText?.text = "${userName}님"
                    } else {
                        nameText?.text = "사용자님"
                    }

                    Log.d(
                        "HOME_USER",
                        "사용자 이름 조회 성공: $userName"
                    )

                } else {

                    nameText?.text = "사용자님"

                    Log.e(
                        "HOME_USER",
                        "users 컬렉션에서 사용자 문서를 찾을 수 없습니다. UID=$userId"
                    )
                }
            }
            .addOnFailureListener { e ->

                nameText?.text = "사용자님"

                Log.e(
                    "HOME_USER",
                    "사용자 이름 조회 실패",
                    e
                )
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContentView(R.layout.activity_home)
        enableDoubleBackToExit()

        setBottomNavigationStyle()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = Color.parseColor("#F5F1E8")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                window.decorView.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
        }

        findViewById<LinearLayout>(R.id.tabMyInfo)?.setOnClickListener {
            startActivity(Intent(this, MyInfoActivity::class.java))
            overridePendingTransition(0, 0)
        }

        findViewById<LinearLayout>(R.id.tabSchedule)?.setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java))
            overridePendingTransition(0, 0)
        }

        findViewById<LinearLayout>(R.id.tabRecord)?.setOnClickListener {
            startActivity(
                Intent(this, ConsultationRecordActivity::class.java)
            )
            overridePendingTransition(0, 0)
        }

        updateTodayDateText()

        loadUserNameFromFirestore()

        ViewCompat.setOnApplyWindowInsetsListener(
            findViewById(R.id.main)
        ) { view, insets ->

            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )

            view.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                0
            )

            insets
        }

        findViewById<com.google.android.material.card.MaterialCardView>(
            R.id.cardMedicineCapture
        )?.setOnClickListener {

            startActivity(
                Intent(this, MedicineCaptureActivity::class.java)
            )
        }

        findViewById<com.google.android.material.card.MaterialCardView>(
            R.id.cardConsultationRecord
        )?.setOnClickListener {

            startActivity(
                Intent(this, ConsultationRecordActivity::class.java)
            )
        }
    }

    override fun onResume() {
        super.onResume()

        updateTodayDateText()
        loadTodayMedicationsFromFirestore()

        // 앱으로 돌아왔을 때 정확한 알람 권한을 확인하고
        // 허용되어 있으면 기존 복약 알람을 다시 예약
        restoreMedicationAlarmsIfAllowed()
    }

    // =====================================
    // 정확한 알람 권한 확인 후 기존 일정 재예약
    // =====================================

    private fun restoreMedicationAlarmsIfAllowed() {

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return
        }

        val alarmManager =
            getSystemService(Context.ALARM_SERVICE) as AlarmManager

        if (!alarmManager.canScheduleExactAlarms()) {
            Log.d(
                "HOME_MEDICATION",
                "정확한 알람 권한이 없어 기존 알람 재예약을 건너뜁니다."
            )
            return
        }

        if (isRestoringAlarms) {
            return
        }

        val userId = FirebaseAuth.getInstance().currentUser?.uid

        if (userId.isNullOrBlank()) {
            return
        }

        isRestoringAlarms = true

        FirebaseFirestore.getInstance()
            .collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                if (FirebaseAuth.getInstance().currentUser?.uid != userId) {
                    isRestoringAlarms = false
                    return@addOnSuccessListener
                }

                var scheduledCount = 0

                for (document in documents) {

                    try {

                        val data = document.data

                        val type =
                            document.getString("type") ?: "medicine"

                        if (
                            type != "medicine" &&
                            type != "복약"
                        ) {
                            continue
                        }

                        val title =
                            document.getString("title") ?: "복약 알림"

                        val startDate =
                            document.getString("startDate") ?: ""

                        val endDate =
                            document.getString("endDate") ?: startDate

                        val scheduleDates =
                            (document.get("scheduleDates") as? List<*>)
                                ?.filterIsInstance<String>()
                                ?: emptyList()

                        val savedAlarms =
                            document.get("alarms") as? List<*>

                        val alarmTimes =
                            savedAlarms
                                ?.mapNotNull { it as? String }
                                ?.map { it.trim() }
                                ?.filter { it.isNotBlank() }
                                ?.distinct()
                                ?: emptyList()

                        val originalAlarms =
                            if (alarmTimes.isNotEmpty()) {
                                alarmTimes
                            } else {
                                val fallbackTime =
                                    document.getString("scheduleTime")

                                if (fallbackTime.isNullOrBlank()) {
                                    emptyList()
                                } else {
                                    listOf(fallbackTime.trim())
                                }
                            }

                        if (originalAlarms.isEmpty()) {
                            continue
                        }

                        // 기존 일정 날짜 + 미룬 알람의 변경 날짜
                        // 두 종류의 날짜를 모두 재예약 대상에 포함
                        val datesToRestore = mutableSetOf<String>()

                        if (scheduleDates.isNotEmpty()) {

                            datesToRestore.addAll(scheduleDates)

                        } else if (
                            startDate.isNotBlank() &&
                            endDate.isNotBlank()
                        ) {

                            val start = parseDateString(startDate)
                            val end = parseDateString(endDate)

                            if (start != null && end != null) {

                                val dateCalendar =
                                    start.clone() as Calendar

                                while (!dateCalendar.after(end)) {

                                    datesToRestore.add(
                                        String.format(
                                            Locale.KOREA,
                                            "%04d-%02d-%02d",
                                            dateCalendar.get(Calendar.YEAR),
                                            dateCalendar.get(Calendar.MONTH) + 1,
                                            dateCalendar.get(Calendar.DAY_OF_MONTH)
                                        )
                                    )

                                    dateCalendar.add(
                                        Calendar.DAY_OF_MONTH,
                                        1
                                    )
                                }
                            }
                        }

                        // 다음 날 등 원래 복약 기간 밖에 있는 변경 날짜 추가
                        val overrideData =
                            data["dailyAlarmOverrides"] as? Map<*, *>

                        overrideData?.keys?.forEach { key ->

                            val overrideDate = key as? String
                                ?: return@forEach

                            if (parseDateString(overrideDate) != null) {
                                datesToRestore.add(overrideDate)
                            }
                        }

                        for (date in datesToRestore.sorted()) {

                            // 오늘 이전 날짜는 재예약하지 않음
                            val dateCalendar = parseDateString(date)
                                ?: continue

                            val todayCalendar = Calendar.getInstance().apply {
                                set(Calendar.HOUR_OF_DAY, 0)
                                set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }

                            if (dateCalendar.before(todayCalendar)) {
                                continue
                            }

                            val overrides = getDailyAlarmOverrides(
                                data,
                                date
                            )

                            val deletedTimes = getDeletedAlarmTimes(
                                data,
                                date
                            )

                            for (originalTime in originalAlarms) {

                                val normalizedOriginal =
                                    originalTime.trim()

                                // 삭제된 원래 알람은 제외
                                if (normalizedOriginal in deletedTimes) {
                                    continue
                                }

                                val changedTime =
                                    overrides[normalizedOriginal]
                                        ?: normalizedOriginal

                                val normalizedChanged =
                                    changedTime.trim()

                                // 변경된 시간도 삭제되었는지 확인
                                if (normalizedChanged in deletedTimes) {
                                    continue
                                }

                                val originalStatus = getMedicationStatus(
                                    data,
                                    date,
                                    normalizedOriginal
                                )

                                val changedStatus = getMedicationStatus(
                                    data,
                                    date,
                                    normalizedChanged
                                )

                                // 완료, 건너뛰기, 삭제된 알람은 재예약하지 않음
                                if (
                                    originalStatus == "COMPLETED" ||
                                    originalStatus == "SKIPPED" ||
                                    originalStatus == "DELETED"
                                ) {
                                    continue
                                }

                                if (
                                    changedStatus == "COMPLETED" ||
                                    changedStatus == "SKIPPED" ||
                                    changedStatus == "DELETED"
                                ) {
                                    continue
                                }

                                // 원래 알람이 미뤄졌고 변경 시간이 없는 경우 제외
                                if (
                                    originalStatus.startsWith("DELAYED") &&
                                    !overrides.containsKey(normalizedOriginal)
                                ) {
                                    continue
                                }

                                val triggerTime = parseAlarmTimeToMillis(
                                    date,
                                    normalizedChanged
                                )

                                // 이미 지난 알람은 재예약하지 않음
                                if (triggerTime <= System.currentTimeMillis()) {
                                    continue
                                }

                                scheduleRestoredAlarm(
                                    documentId = document.id,
                                    medicineName = title,
                                    date = date,
                                    originalTime = normalizedOriginal,
                                    changedTime = normalizedChanged,
                                    triggerTime = triggerTime
                                )

                                scheduledCount++
                            }
                        }

                    } catch (e: Exception) {

                        Log.e(
                            "HOME_MEDICATION",
                            "기존 알람 재예약 중 오류: ${document.id}",
                            e
                        )
                    }
                }

                Log.d(
                    "HOME_MEDICATION",
                    "기존 복약 알람 재예약 완료: ${scheduledCount}개"
                )

                isRestoringAlarms = false
            }
            .addOnFailureListener { e ->

                Log.e(
                    "HOME_MEDICATION",
                    "기존 복약 일정 재조회 실패",
                    e
                )

                isRestoringAlarms = false
            }
    }

    // =====================================
    // yyyy-MM-dd 날짜를 Calendar로 변환
    // =====================================

    private fun parseDateString(date: String): Calendar? {

        return try {

            val parts = date.split("-")

            if (parts.size != 3) {
                return null
            }

            Calendar.getInstance().apply {

                set(Calendar.YEAR, parts[0].toInt())
                set(Calendar.MONTH, parts[1].toInt() - 1)
                set(Calendar.DAY_OF_MONTH, parts[2].toInt())

                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

        } catch (e: Exception) {

            Log.e(
                "HOME_MEDICATION",
                "날짜 변환 실패: $date",
                e
            )

            null
        }
    }

    // =====================================
    // 기존 복약 알람 재등록
    // =====================================

    private fun scheduleRestoredAlarm(
        documentId: String,
        medicineName: String,
        date: String,
        originalTime: String,
        changedTime: String,
        triggerTime: Long
    ) {

        val alarmManager =
            getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val notificationId =
            createAlarmId(
                documentId,
                date,
                originalTime
            )

        val dateParts = date.split("-")

        if (dateParts.size != 3) {
            return
        }

        val intent = Intent(
            this,
            AlarmReceiver::class.java
        ).apply {

            action = ACTION_ALARM

            putExtra(
                EXTRA_MEDICINE_NAME,
                medicineName
            )

            putExtra(
                EXTRA_MEDICINE_TIME,
                changedTime
            )

            putExtra(
                EXTRA_ORIGINAL_MEDICINE_TIME,
                originalTime
            )

            putExtra(
                EXTRA_MEDICINE_TYPE,
                "medicine"
            )

            putExtra(
                EXTRA_GROUP_ID,
                documentId
            )

            putExtra(
                EXTRA_DOCUMENT_ID,
                documentId
            )

            putExtra(
                EXTRA_SCHEDULE_YEAR,
                dateParts[0].toInt()
            )

            putExtra(
                EXTRA_SCHEDULE_MONTH,
                dateParts[1].toInt()
            )

            putExtra(
                EXTRA_SCHEDULE_DAY,
                dateParts[2].toInt()
            )

            putExtra(
                EXTRA_NOTIFICATION_ID,
                notificationId
            )
        }

        val pendingIntent = PendingIntent.getBroadcast(
            this,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        try {

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {

                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )

            } else {

                alarmManager.setExact(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
            }

            Log.d(
                "HOME_MEDICATION",
                "알람 재예약 성공: $medicineName / $date / $changedTime"
            )

        } catch (e: SecurityException) {

            Log.e(
                "HOME_MEDICATION",
                "정확한 알람 재예약 권한 오류",
                e
            )
        }
    }

    // =====================================
    // 오늘 날짜 표시
    // =====================================

    private fun updateTodayDateText() {

        val today = Calendar.getInstance()

        currentYear = today.get(Calendar.YEAR)
        currentMonth = today.get(Calendar.MONTH) + 1
        currentDay = today.get(Calendar.DAY_OF_MONTH)

        findViewById<TextView>(R.id.tvTodayDate)?.text =
            String.format(
                Locale.KOREA,
                "%d년 %02d월 %02d일",
                currentYear,
                currentMonth,
                currentDay
            )
    }

    // 날짜 문자열 생성
    private fun getTodayDateString(): String {

        return String.format(
            Locale.KOREA,
            "%04d-%02d-%02d",
            currentYear,
            currentMonth,
            currentDay
        )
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

            val year = dateParts[0].toInt()
            val month = dateParts[1].toInt() - 1
            val day = dateParts[2].toInt()

            val regex = Regex(
                """^(오전|오후)\s*(\d{1,2}):(\d{2})$"""
            )

            val match = regex.matchEntire(timeStr.trim())
                ?: return 0L

            val amPm = match.groupValues[1]
            val hour = match.groupValues[2].toInt()
            val minute = match.groupValues[3].toInt()

            if (hour !in 1..12 || minute !in 0..59) {
                return 0L
            }

            val hour24 = when {
                amPm == "오전" && hour == 12 -> 0
                amPm == "오후" && hour != 12 -> hour + 12
                else -> hour
            }

            val calendar = Calendar.getInstance().apply {

                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, day)

                set(Calendar.HOUR_OF_DAY, hour24)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            calendar.timeInMillis

        } catch (e: Exception) {

            Log.e(
                "HOME_MEDICATION",
                "알람 시간 변환 실패: $dateStr / $timeStr",
                e
            )

            0L
        }
    }

    // =====================================
    // 기존 상태 필드 이름 생성
    // =====================================

    private fun makeStatusKey(time: String): String {

        return "status_" + time
            .trim()
            .replace(":", "_")
            .replace(" ", "_")
    }

    // =====================================
    // dailyStatus에서 날짜별 상태 가져오기
    // =====================================

    private fun getDailyStatus(
        documentData: Map<String, Any>,
        date: String,
        time: String
    ): String? {

        val dailyStatus =
            documentData["dailyStatus"] as? Map<*, *>
                ?: return null

        val dateStatus =
            dailyStatus[date] as? Map<*, *>
                ?: return null

        val matchedEntry = dateStatus.entries.firstOrNull {
            (it.key as? String)?.trim() == time.trim()
        }

        return matchedEntry?.value as? String
    }

    // =====================================
    // 특정 날짜에 삭제된 알람 시간 가져오기
    // =====================================

    private fun getDeletedAlarmTimes(
        documentData: Map<String, Any>,
        date: String
    ): Set<String> {

        val deletedAlarms =
            documentData["deletedAlarms"] as? Map<*, *>
                ?: return emptySet()

        val deletedTimes =
            deletedAlarms[date] as? List<*>
                ?: return emptySet()

        return deletedTimes
            .mapNotNull { it as? String }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()
    }

    // =====================================
    // 특정 날짜의 변경된 복약 시간 가져오기
    // =====================================

    private fun getDailyAlarmOverrides(
        documentData: Map<String, Any>,
        date: String
    ): Map<String, String> {

        val overrides =
            documentData["dailyAlarmOverrides"] as? Map<*, *>
                ?: return emptyMap()

        val dateOverrides =
            overrides[date] as? Map<*, *>
                ?: return emptyMap()

        return dateOverrides.mapNotNull { (originalTime, changedTime) ->

            val original = originalTime as? String
            val changed = changedTime as? String

            if (
                original.isNullOrBlank() ||
                changed.isNullOrBlank()
            ) {
                null
            } else {
                original.trim() to changed.trim()
            }
        }.toMap()
    }

    // =====================================
    // 복약 상태 가져오기
    // =====================================

    private fun getMedicationStatus(
        documentData: Map<String, Any>,
        date: String,
        time: String
    ): String {

        val dailyStatus = getDailyStatus(
            documentData,
            date,
            time
        )

        if (!dailyStatus.isNullOrBlank()) {
            return dailyStatus.trim().uppercase(Locale.ROOT)
        }

        val legacyStatus =
            documentData[makeStatusKey(time)] as? String

        return legacyStatus?.trim()?.uppercase(Locale.ROOT)
            ?: "EXPECTED"
    }

    // =====================================
    // dailyStatus 날짜별 데이터 복사 및 수정
    // =====================================

    private fun updateDailyStatusMap(
        existingData: Any?,
        date: String,
        time: String,
        status: String
    ): MutableMap<String, Any> {

        val result = mutableMapOf<String, Any>()

        val existingMap = existingData as? Map<*, *>

        existingMap?.forEach { (dateKey, dateValue) ->

            val dateString = dateKey as? String
                ?: return@forEach

            val existingTimeMap = dateValue as? Map<*, *>
                ?: return@forEach

            val copiedTimeMap = mutableMapOf<String, Any>()

            existingTimeMap.forEach { (timeKey, statusValue) ->

                val timeString = timeKey as? String
                    ?: return@forEach

                if (statusValue != null) {
                    copiedTimeMap[timeString] = statusValue
                }
            }

            result[dateString] = copiedTimeMap
        }

        val todayMap =
            (result[date] as? MutableMap<String, Any>)
                ?: mutableMapOf()

        todayMap[time] = status
        result[date] = todayMap

        return result
    }

    // =====================================
    // 복용 시간이 지난 경우 자동 건너뛰기
    // =====================================

    private fun updateSkippedStatus(
        document: DocumentSnapshot,
        date: String,
        time: String
    ) {

        val documentData = document.data ?: return

        // 이미 삭제된 알람이면 상태를 다시 생성하지 않음
        val deletedTimes = getDeletedAlarmTimes(
            documentData,
            date
        )

        if (time.trim() in deletedTimes) {
            return
        }

        val updatedDailyStatus = updateDailyStatusMap(
            existingData = documentData["dailyStatus"],
            date = date,
            time = time,
            status = "SKIPPED"
        )

        val updates = hashMapOf<String, Any>(
            "dailyStatus" to updatedDailyStatus,
            makeStatusKey(time) to "SKIPPED"
        )

        document.reference.update(updates)
            .addOnSuccessListener {

                Log.d(
                    "HOME_MEDICATION",
                    "자동 건너뛰기 저장 성공: $date / $time"
                )
            }
            .addOnFailureListener { e ->

                Log.e(
                    "HOME_MEDICATION",
                    "자동 건너뛰기 저장 실패",
                    e
                )
            }
    }

    // =====================================
    // 오늘 복약 일정 불러오기
    // =====================================

    private fun loadTodayMedicationsFromFirestore() {

        val currentUser = FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {

            Log.e(
                "HOME_MEDICATION",
                "로그인된 사용자가 없습니다."
            )

            findViewById<LinearLayout>(
                R.id.todayMedicationContainer
            )?.removeAllViews()

            updateTopMedicineTag(0)
            updateTopHospitalTag(0)

            return
        }

        val userId = currentUser.uid
        val db = FirebaseFirestore.getInstance()

        val formattedTodayStr = getTodayDateString()

        db.collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                // 조회 중 계정이 바뀌었으면 화면 갱신 중단
                if (FirebaseAuth.getInstance().currentUser?.uid != userId) {
                    return@addOnSuccessListener
                }

                var totalAlarmCount = 0
                var totalHospitalCount = 0

                val container = findViewById<LinearLayout>(
                    R.id.todayMedicationContainer
                )

                val cardContainer =
                    findViewById<com.google.android.material.card.MaterialCardView>(
                        R.id.cardTodayMedicationContainer
                    )

                container?.removeAllViews()

                // 복약 카드를 먼저 모은 뒤 시간순으로 정렬하기 위한 목록
                val medicationEntries = mutableListOf<HomeMedicationEntry>()

                for (document in documents) {

                    try {

                        val documentData = document.data

                        val title =
                            document.getString("title") ?: "일정"

                        val type =
                            document.getString("type") ?: "medicine"

                        val startDate =
                            document.getString("startDate") ?: ""

                        val endDate =
                            document.getString("endDate")
                                ?: startDate

                        // scheduleDates가 있으면 해당 목록 우선 사용
                        val scheduleDates =
                            (document.get("scheduleDates") as? List<*>)
                                ?.filterIsInstance<String>()
                                ?: emptyList()

                        // 오늘 날짜가 미룬 알람의 변경 날짜인지 확인
                        val overrideDateKeys =
                            (documentData["dailyAlarmOverrides"] as? Map<*, *>)
                                ?.keys
                                ?.mapNotNull { it as? String }
                                ?: emptyList()

                        val isOverrideDate =
                            formattedTodayStr in overrideDateKeys

                        // 기존 일정 날짜 또는 미룬 알람 날짜라면 표시
                        val isTodayMatch =
                            if (scheduleDates.isNotEmpty()) {

                                formattedTodayStr in scheduleDates ||
                                        isOverrideDate

                            } else {

                                val isInDateRange =
                                    startDate.isNotBlank() &&
                                            endDate.isNotBlank() &&
                                            formattedTodayStr in startDate..endDate

                                isInDateRange || isOverrideDate
                            }

                        if (!isTodayMatch) continue

                        // 병원 일정
                        if (
                            type == "hospital" ||
                            type == "병원"
                        ) {
                            totalHospitalCount++
                            continue
                        }

                        // 복약 일정
                        if (
                            type != "medicine" &&
                            type != "복약"
                        ) {
                            continue
                        }

                        val savedAlarms =
                            document.get("alarms") as? List<*>

                        val alarmsList =
                            savedAlarms
                                ?.mapNotNull { it as? String }
                                ?.map { it.trim() }
                                ?.filter { it.isNotBlank() }
                                ?.distinct()
                                ?: emptyList()

                        val originalAlarms =
                            if (alarmsList.isNotEmpty()) {

                                alarmsList

                            } else {

                                val fallbackTime =
                                    document.getString("scheduleTime")

                                if (fallbackTime.isNullOrBlank()) {
                                    emptyList()
                                } else {
                                    listOf(fallbackTime.trim())
                                }
                            }

                        // 오늘 날짜의 변경 시간 가져오기
                        val todayOverrides = getDailyAlarmOverrides(
                            documentData,
                            formattedTodayStr
                        )

                        // 기본 시간 대신 변경된 시간 사용
                        val todayAlarms = originalAlarms.map { originalTime ->

                            todayOverrides.entries.firstOrNull {
                                it.key.trim() == originalTime.trim()
                            }?.value ?: originalTime
                        }.distinct()

                        // 오늘 삭제된 알람 목록
                        val deletedAlarmTimes = getDeletedAlarmTimes(
                            documentData,
                            formattedTodayStr
                        )

                        for (alarmTime in todayAlarms) {

                            val normalizedAlarmTime = alarmTime.trim()

                            val originalTime = originalAlarms.firstOrNull { original ->
                                (todayOverrides[original.trim()] ?: original).trim() ==
                                        normalizedAlarmTime
                            } ?: normalizedAlarmTime

                            if (
                                normalizedAlarmTime in deletedAlarmTimes ||
                                originalTime.trim() in deletedAlarmTimes
                            ) {
                                continue
                            }

                            var alarmStatus = getMedicationStatus(
                                documentData,
                                formattedTodayStr,
                                normalizedAlarmTime
                            )

                            Log.d(
                                "HOME_MEDICATION",
                                "문서=${document.id}, 날짜=$formattedTodayStr, " +
                                        "시간=$normalizedAlarmTime, 상태=$alarmStatus"
                            )

                            // 기존 DELETED 상태 데이터도 제외
                            if (alarmStatus == "DELETED") {
                                continue
                            }

                            totalAlarmCount++

                            // 예정 시간이 31분 이상 지난 경우 자동 건너뛰기
                            // 미룬 알람은 DELAYED 상태인 원래 시간과 구분하여 처리
                            val alarmMillis = parseAlarmTimeToMillis(
                                formattedTodayStr,
                                normalizedAlarmTime
                            )

                            val currentMillis = System.currentTimeMillis()
                            val thirtyOneMinutes = 31 * 60 * 1000L

                            if (
                                alarmStatus == "EXPECTED" &&
                                alarmMillis > 0L &&
                                currentMillis > alarmMillis + thirtyOneMinutes
                            ) {

                                alarmStatus = "SKIPPED"

                                updateSkippedStatus(
                                    document,
                                    formattedTodayStr,
                                    normalizedAlarmTime
                                )
                            }

                            // 카드를 바로 추가하지 않고 목록에 저장
                            medicationEntries.add(
                                HomeMedicationEntry(
                                    document = document,
                                    title = title,
                                    alarmTime = normalizedAlarmTime,
                                    status = alarmStatus
                                )
                            )
                        }

                    } catch (e: Exception) {

                        Log.e(
                            "HOME_MEDICATION",
                            "일정 표시 중 오류: ${document.id}",
                            e
                        )
                    }
                }

                // 모든 일정의 알람 시간을 기준으로 전체 정렬
                val sortedEntries = medicationEntries.sortedWith(
                    compareBy<HomeMedicationEntry> {
                        parseAlarmTimeToMillis(
                            formattedTodayStr,
                            it.alarmTime
                        ).let { millis ->
                            if (millis == 0L) Long.MAX_VALUE else millis
                        }
                    }.thenBy {
                        it.title
                    }
                )

                // 정렬된 순서대로 카드 생성
                if (container != null) {

                    for (entry in sortedEntries) {

                        val cardItemView =
                            LayoutInflater.from(this).inflate(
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

                        tvName?.text = entry.title
                        tvDosage?.text = entry.alarmTime

                        // 상태별 UI 표시
                        val backgroundDrawable =
                            GradientDrawable().apply {
                                shape = GradientDrawable.RECTANGLE
                                cornerRadius = 24f
                            }

                        when (entry.status) {

                            "COMPLETED" -> {

                                tvStatus?.text = "완료"

                                tvStatus?.setTextColor(
                                    Color.parseColor("#155724")
                                )

                                backgroundDrawable.setColor(
                                    Color.parseColor("#D4EDDA")
                                )
                            }

                            "SKIPPED" -> {

                                tvStatus?.text = "종료"

                                tvStatus?.setTextColor(
                                    Color.parseColor("#383D41")
                                )

                                backgroundDrawable.setColor(
                                    Color.parseColor("#E2E3E5")
                                )
                            }

                            "DELAYED",
                            "DELAYED_10",
                            "DELAYED_30" -> {

                                tvStatus?.text = "미룸"

                                tvStatus?.setTextColor(
                                    Color.parseColor("#1F4E79")
                                )

                                backgroundDrawable.setColor(
                                    Color.parseColor("#DDEBF7")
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

                        tvStatus?.background = backgroundDrawable

                        container.addView(cardItemView)
                    }
                }

                cardContainer?.visibility = View.VISIBLE

                // 오늘 복약 일정이 없는 경우
                if (totalAlarmCount == 0 && container != null) {

                    val emptyTextView = TextView(this).apply {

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

                updateTopMedicineTag(totalAlarmCount)
                updateTopHospitalTag(totalHospitalCount)

                Log.d(
                    "HOME_MEDICATION",
                    "오늘 복약 ${totalAlarmCount}회 / 병원 ${totalHospitalCount}회"
                )
            }
            .addOnFailureListener { e ->

                Log.e(
                    "HOME_MEDICATION",
                    "오늘 일정 불러오기 실패",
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

        tvMedicineTagText?.text = "복약 ${count}회"
    }

    // =====================================
    // 상단 병원 내원 횟수 표시
    // =====================================

    private fun updateTopHospitalTag(count: Int) {

        val tvHospitalTagText =
            findViewById<TextView>(R.id.tvHospitalTagText)

        tvHospitalTagText?.text = "병원 내원 ${count}회"
    }

    // =====================================
    // 하단 네비게이션 색상 고정
    // =====================================

    private fun setBottomNavigationStyle() {

        val tabIds = listOf(
            R.id.tabHome,
            R.id.tabSchedule,
            R.id.tabRecord,
            R.id.tabMyInfo
        )

        tabIds.forEach { tabId ->

            val tab = findViewById<LinearLayout>(tabId)
                ?: return@forEach

            val tabColor = if (tabId == R.id.tabHome) {
                Color.parseColor("#2B4C9B")
            } else {
                Color.BLACK
            }

            tab.background = ColorDrawable(Color.TRANSPARENT)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                tab.foreground = ColorDrawable(Color.TRANSPARENT)
            }

            tab.stateListAnimator = null

            for (i in 0 until tab.childCount) {

                when (val child = tab.getChildAt(i)) {

                    is ImageView -> {
                        child.imageTintList =
                            ColorStateList.valueOf(tabColor)

                        child.isDuplicateParentStateEnabled = false
                    }

                    is TextView -> {
                        child.setTextColor(tabColor)

                        child.isDuplicateParentStateEnabled = false
                    }
                }
            }
        }
    }
}
