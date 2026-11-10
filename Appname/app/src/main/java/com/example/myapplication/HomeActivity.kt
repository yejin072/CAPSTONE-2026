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
import java.util.Calendar
import java.util.Locale
import android.graphics.drawable.ColorDrawable
import android.widget.ImageView
import android.content.res.ColorStateList

class HomeActivity : AppCompatActivity() {

    private var currentYear = 0
    private var currentMonth = 0
    private var currentDay = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContentView(R.layout.activity_home)
        enableDoubleBackToExit()

        // 하단 네비게이션 색상 및 클릭 효과 고정
        setBottomNavigationStyle()

        // 상태바 설정
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = Color.parseColor("#F5F1E8")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                window.decorView.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
        }

        // 하단 네비게이션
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

        // 오늘 날짜
        val today = Calendar.getInstance()

        currentYear = today.get(Calendar.YEAR)
        currentMonth = today.get(Calendar.MONTH) + 1
        currentDay = today.get(Calendar.DAY_OF_MONTH)

        val dateText = findViewById<TextView>(R.id.tvTodayDate)

        dateText?.text = String.format(
            Locale.KOREA,
            "%d년 %02d월 %02d일",
            currentYear,
            currentMonth,
            currentDay
        )

        // 시스템 영역 설정
        ViewCompat.setOnApplyWindowInsetsListener(
            findViewById(R.id.main)
        ) { view, insets ->

            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
            )

            // 상단 상태 표시줄만 반영
            // 하단 여백은 루트에 추가하지 않음
            view.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                0
            )

            insets
        }

        // 기능 카드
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
        loadTodayMedicationsFromFirestore()
    }

    // =====================================
    // 날짜 문자열 생성
    // =====================================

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

            android.util.Log.e(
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

        return dateStatus[time] as? String
    }

    // =====================================
    // 복약 상태 가져오기
    // dailyStatus 우선, 기존 필드는 호환용
    // =====================================

    private fun getMedicationStatus(
        documentData: Map<String, Any>,
        date: String,
        time: String
    ): String {

        // 1. 날짜별 상태 우선 확인
        val dailyStatus = getDailyStatus(
            documentData,
            date,
            time
        )

        if (!dailyStatus.isNullOrBlank()) {
            return dailyStatus
        }

        // 2. 기존 상태 필드 확인
        val legacyStatus =
            documentData[makeStatusKey(time)] as? String

        return legacyStatus ?: "EXPECTED"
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

                val statusString = statusValue as? String
                    ?: return@forEach

                copiedTimeMap[timeString] = statusString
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
        document: com.google.firebase.firestore.DocumentSnapshot,
        date: String,
        time: String
    ) {

        val documentData = document.data ?: return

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

                android.util.Log.d(
                    "HOME_MEDICATION",
                    "자동 건너뛰기 저장 성공: $date / $time"
                )
            }
            .addOnFailureListener { e ->

                android.util.Log.e(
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

            android.util.Log.e(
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

                for (document in documents) {

                    try {

                        val documentData =
                            document.data

                        val title =
                            document.getString("title") ?: "일정"

                        val type =
                            document.getString("type") ?: "medicine"

                        val startDate =
                            document.getString("startDate") ?: ""

                        val endDate =
                            document.getString("endDate")
                                ?: startDate

                        // 오늘 날짜가 일정 기간에 포함되는지 확인
                        val isTodayMatch =
                            startDate.isNotBlank() &&
                                    endDate.isNotBlank() &&
                                    formattedTodayStr in startDate..endDate

                        if (!isTodayMatch) continue

                        // ---------------------------------
                        // 병원 일정
                        // ---------------------------------

                        if (type == "hospital") {

                            totalHospitalCount++
                            continue
                        }

                        // ---------------------------------
                        // 복약 일정
                        // ---------------------------------

                        if (type != "medicine") continue

                        val savedAlarms =
                            document.get("alarms") as? List<*>

                        val alarmsList =
                            savedAlarms
                                ?.mapNotNull { it as? String }
                                ?.distinct()
                                ?: emptyList()

                        // alarms가 있으면 반드시 alarms 사용
                        // scheduleTime은 구버전 데이터에만 사용
                        val todayAlarms =
                            if (alarmsList.isNotEmpty()) {

                                alarmsList

                            } else {

                                val fallbackTime =
                                    document.getString("scheduleTime")

                                if (fallbackTime.isNullOrBlank()) {
                                    emptyList()
                                } else {
                                    listOf(fallbackTime)
                                }
                            }

                        for (alarmTime in todayAlarms) {

                            totalAlarmCount++

                            if (container == null) continue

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

                            tvName?.text = title
                            tvDosage?.text = alarmTime

                            // ---------------------------------
                            // 날짜별 상태 우선 확인
                            // ---------------------------------

                            var alarmStatus = getMedicationStatus(
                                documentData,
                                formattedTodayStr,
                                alarmTime
                            )

                            // ---------------------------------
                            // 예정 시간이 31분 이상 지난 경우
                            // 자동으로 건너뛰기 처리
                            // ---------------------------------

                            val alarmMillis =
                                parseAlarmTimeToMillis(
                                    formattedTodayStr,
                                    alarmTime
                                )

                            val currentMillis =
                                System.currentTimeMillis()

                            val thirtyOneMinutes =
                                31 * 60 * 1000L

                            if (
                                alarmStatus == "EXPECTED" &&
                                alarmMillis > 0L &&
                                currentMillis > alarmMillis + thirtyOneMinutes
                            ) {

                                alarmStatus = "SKIPPED"

                                updateSkippedStatus(
                                    document,
                                    formattedTodayStr,
                                    alarmTime
                                )
                            }

                            // ---------------------------------
                            // 상태별 UI 표시
                            // ---------------------------------

                            val backgroundDrawable =
                                GradientDrawable().apply {

                                    shape = GradientDrawable.RECTANGLE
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

                    } catch (e: Exception) {

                        android.util.Log.e(
                            "HOME_MEDICATION",
                            "일정 표시 중 오류: ${document.id}",
                            e
                        )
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

                android.util.Log.d(
                    "HOME_MEDICATION",
                    "오늘 복약 ${totalAlarmCount}회 / 병원 ${totalHospitalCount}회"
                )
            }
            .addOnFailureListener { e ->

                android.util.Log.e(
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
    // 특정 복약 알람 삭제
    // =====================================

    private fun deleteSpecificAlarm(
        docRef: com.google.firebase.firestore.DocumentReference,
        targetAlarmTime: String
    ) {

        docRef.get()
            .addOnSuccessListener { document ->

                if (!document.exists()) return@addOnSuccessListener

                val alarmsList =
                    document.get("alarms") as? List<*>
                        ?: emptyList<Any>()

                val updatedAlarms =
                    alarmsList
                        .mapNotNull { it as? String }
                        .toMutableList()

                updatedAlarms.remove(targetAlarmTime)

                if (updatedAlarms.isEmpty()) {

                    docRef.delete()
                        .addOnSuccessListener {
                            loadTodayMedicationsFromFirestore()
                        }

                } else {

                    val updates = hashMapOf<String, Any>(
                        "alarms" to updatedAlarms,
                        "scheduleTime" to updatedAlarms.first()
                    )

                    docRef.update(updates)
                        .addOnSuccessListener {
                            loadTodayMedicationsFromFirestore()
                        }
                }
            }
            .addOnFailureListener { e ->

                android.util.Log.e(
                    "HOME_MEDICATION",
                    "복약 알람 삭제 실패",
                    e
                )
            }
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

            // 탭 배경을 투명하게 고정
            tab.background = ColorDrawable(Color.TRANSPARENT)

            // 눌림 전경 효과 제거
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                tab.foreground = ColorDrawable(Color.TRANSPARENT)
            }

            // 그림자 및 상태별 애니메이션 제거
            tab.stateListAnimator = null

            // 자식 뷰 색상 고정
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
