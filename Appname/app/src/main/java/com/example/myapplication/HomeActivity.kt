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

    // 홈 화면에 표시할 복약 일정 데이터
    private data class HomeMedicationEntry(
        val document: DocumentSnapshot,
        val title: String,
        val alarmTime: String,
        var status: String
    )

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
    }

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

    // 복약 시간 문자열을 밀리초로 변환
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

    // 기존 상태 필드 이름 생성
    private fun makeStatusKey(time: String): String {

        return "status_" + time
            .trim()
            .replace(":", "_")
            .replace(" ", "_")
    }

    // dailyStatus에서 날짜별 상태 가져오기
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

    // 특정 날짜에 삭제된 알람 시간 가져오기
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

    // 특정 날짜의 변경된 복약 시간 가져오기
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

    // dailyStatus 날짜별 데이터 복사 및 수정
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

    // 복용 시간이 지난 경우 자동 건너뛰기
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

    // 오늘 복약 일정 불러오기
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

                        val isTodayMatch =
                            if (scheduleDates.isNotEmpty()) {

                                formattedTodayStr in scheduleDates

                            } else {

                                startDate.isNotBlank() &&
                                        endDate.isNotBlank() &&
                                        formattedTodayStr in startDate..endDate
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

                            "SKIPPED",
                            "DELAYED",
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

    // 상단 복약 횟수 표시
    private fun updateTopMedicineTag(count: Int) {

        val tvMedicineTagText =
            findViewById<TextView>(R.id.tvMedicineTagText)

        tvMedicineTagText?.text = "복약 ${count}회"
    }

    // 상단 병원 내원 횟수 표시
    private fun updateTopHospitalTag(count: Int) {

        val tvHospitalTagText =
            findViewById<TextView>(R.id.tvHospitalTagText)

        tvHospitalTagText?.text = "병원 내원 ${count}회"
    }

    // 하단 네비게이션 색상 고정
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