
package com.example.myapplication

import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ScheduleAddActivity : AppCompatActivity() {

    private var isHospitalMode = true

    private var selectedStartDate: String? = null
    private var selectedEndDate: String? = null
    private var selectedHospitalDate: String? = null

    private var editingDocumentId: String? = null

    // 저장 중복 클릭 방지
    private var isSaving = false

    // 수정 데이터 로딩 완료 여부
    private var isEditDataLoaded = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_schedule_add)

        val btnBack = findViewById<ImageButton>(R.id.btnBack)

        val btnTypeHospital =
            findViewById<TextView>(R.id.btnTypeHospital)

        val btnTypeMedicine =
            findViewById<TextView>(R.id.btnTypeMedicine)

        val hospitalForm =
            findViewById<LinearLayout>(R.id.hospitalForm)

        val medicineForm =
            findViewById<LinearLayout>(R.id.medicineForm)

        val btnSave = findViewById<Button>(R.id.btnSave)

        val hospitalDateText =
            findViewById<TextView>(R.id.hospitalDateText)

        val hospitalTimeText =
            findViewById<TextView>(R.id.hospitalTimeText)

        val medStartDateText =
            findViewById<TextView>(R.id.medStartDateText)

        val medEndDateText =
            findViewById<TextView>(R.id.medEndDateText)

        val alarmTimeContainer =
            findViewById<LinearLayout>(R.id.alarmTimeContainer)

        val btnAddAlarmTime =
            findViewById<TextView>(R.id.btnAddAlarmTime)

        // =====================================
        // 입력 내용 삭제 버튼
        // =====================================

        findViewById<ImageButton>(
            R.id.btnClearHospitalTitle
        ).setOnClickListener {
            findViewById<EditText>(
                R.id.inputHospitalTitle
            ).text.clear()
        }

        findViewById<ImageButton>(
            R.id.btnClearMedicineName
        ).setOnClickListener {
            findViewById<EditText>(
                R.id.inputMedicineName
            ).text.clear()
        }

        // =====================================
        // 뒤로 가기
        // =====================================

        btnBack.setOnClickListener {
            finish()
        }

        // =====================================
        // 내원 모드
        // =====================================

        btnTypeHospital.setOnClickListener {

            isHospitalMode = true

            btnTypeHospital.setBackgroundResource(
                R.drawable.toggle_selected_bg
            )

            btnTypeHospital.setTextColor(
                resources.getColor(
                    android.R.color.white,
                    null
                )
            )

            btnTypeMedicine.setBackgroundResource(
                R.drawable.rounded_white_box
            )

            btnTypeMedicine.setTextColor(
                0xFF1A1A1A.toInt()
            )

            hospitalForm.visibility = View.VISIBLE
            medicineForm.visibility = View.GONE
        }

        // =====================================
        // 복약 모드
        // =====================================

        btnTypeMedicine.setOnClickListener {

            isHospitalMode = false

            btnTypeMedicine.setBackgroundResource(
                R.drawable.toggle_selected_bg
            )

            btnTypeMedicine.setTextColor(
                resources.getColor(
                    android.R.color.white,
                    null
                )
            )

            btnTypeHospital.setBackgroundResource(
                R.drawable.rounded_white_box
            )

            btnTypeHospital.setTextColor(
                0xFF1A1A1A.toInt()
            )

            medicineForm.visibility = View.VISIBLE
            hospitalForm.visibility = View.GONE
        }

        // =====================================
        // 내원 날짜 선택
        // =====================================

        findViewById<LinearLayout>(
            R.id.btnHospitalDate
        ).setOnClickListener {

            showDatePicker { year, month, day ->

                val selectedDate = formatDate(
                    year,
                    month,
                    day
                )

                selectedHospitalDate = selectedDate
                hospitalDateText.text = selectedDate
            }
        }

        // =====================================
        // 내원 시간 선택
        // =====================================

        findViewById<LinearLayout>(
            R.id.btnHospitalTime
        ).setOnClickListener {

            showTimeButtonDialog(hospitalTimeText)
        }

        // =====================================
        // 복약 시작 날짜 선택
        // =====================================

        findViewById<LinearLayout>(
            R.id.btnMedStartDate
        ).setOnClickListener {

            showDatePicker { year, month, day ->

                val selectedDate = formatDate(
                    year,
                    month,
                    day
                )

                selectedStartDate = selectedDate
                medStartDateText.text = selectedDate
            }
        }

        // =====================================
        // 복약 종료 날짜 선택
        // =====================================

        findViewById<LinearLayout>(
            R.id.btnMedEndDate
        ).setOnClickListener {

            showDatePicker { year, month, day ->

                val selectedDate = formatDate(
                    year,
                    month,
                    day
                )

                selectedEndDate = selectedDate
                medEndDateText.text = selectedDate
            }
        }

        // =====================================
        // 복약 알람 시간 설정
        // =====================================

        // 신규 등록일 때 기본 알람
        addAlarmTimeRow(
            alarmTimeContainer,
            "오전 09:00",
            true
        )

        // 알람 추가 버튼
        btnAddAlarmTime.setOnClickListener {

            addAlarmTimeRow(
                alarmTimeContainer,
                "오전 09:00",
                true
            )
        }

        // =====================================
        // 기존 일정 수정 모드
        // =====================================

        editingDocumentId =
            intent.getStringExtra("documentId")

        if (editingDocumentId != null) {

            isEditDataLoaded = false
            btnSave.isEnabled = false

            loadScheduleDataForEdit(
                editingDocumentId!!,
                alarmTimeContainer,
                btnSave
            )
        }

        // =====================================
        // 저장하기
        // =====================================

        btnSave.setOnClickListener {

            if (isSaving) return@setOnClickListener

            if (!isEditDataLoaded) {

                Toast.makeText(
                    this,
                    "기존 일정 정보를 불러오는 중입니다.",
                    Toast.LENGTH_SHORT
                ).show()

                return@setOnClickListener
            }

            val currentUser =
                FirebaseAuth.getInstance().currentUser

            if (currentUser == null) {

                Toast.makeText(
                    this,
                    "로그인이 필요합니다.",
                    Toast.LENGTH_SHORT
                ).show()

                return@setOnClickListener
            }

            val userId = currentUser.uid
            val db = FirebaseFirestore.getInstance()

            val scheduleData =
                mutableMapOf<String, Any>()

            // ---------------------------------
            // 내원 일정
            // ---------------------------------

            if (isHospitalMode) {

                val title = findViewById<EditText>(
                    R.id.inputHospitalTitle
                ).text.toString().trim()

                val startDate = selectedHospitalDate

                val scheduleTime =
                    hospitalTimeText.text.toString().trim()

                if (title.isBlank()) {

                    showToast("내원 제목을 입력해 주세요.")
                    return@setOnClickListener
                }

                if (startDate == null) {

                    showToast("내원 날짜를 선택해 주세요.")
                    return@setOnClickListener
                }

                scheduleData["userId"] = userId
                scheduleData["title"] = title
                scheduleData["type"] = "hospital"
                scheduleData["startDate"] = startDate
                scheduleData["endDate"] = startDate
                scheduleData["scheduleTime"] = scheduleTime
                scheduleData["alarms"] = emptyList<String>()
            }

            // ---------------------------------
            // 복약 일정
            // ---------------------------------

            else {

                val title = findViewById<EditText>(
                    R.id.inputMedicineName
                ).text.toString().trim()

                val startDate = selectedStartDate
                val endDate = selectedEndDate

                if (title.isBlank()) {

                    showToast("약 이름을 입력해 주세요.")
                    return@setOnClickListener
                }

                if (startDate == null || endDate == null) {

                    showToast(
                        "복약 시작일과 종료일을 선택해 주세요."
                    )

                    return@setOnClickListener
                }

                if (!isValidDate(startDate) ||
                    !isValidDate(endDate)
                ) {

                    showToast("올바른 날짜를 선택해 주세요.")
                    return@setOnClickListener
                }

                if (startDate > endDate) {

                    AlertDialog.Builder(this)
                        .setTitle("날짜 설정 오류")
                        .setMessage(
                            "종료일을 시작일보다 빠르게 설정할 수 없습니다."
                        )
                        .setPositiveButton("확인", null)
                        .show()

                    return@setOnClickListener
                }

                // 활성화된 알람만 수집
                val activeAlarms = mutableListOf<String>()

                for (i in 0 until alarmTimeContainer.childCount) {

                    val alarmRow =
                        alarmTimeContainer.getChildAt(i)

                    if (alarmRow !is LinearLayout) continue

                    val timeText =
                        alarmRow.getChildAt(0) as? TextView

                    val alarmSwitch =
                        alarmRow.getChildAt(1) as? SwitchCompat

                    if (
                        timeText != null &&
                        alarmSwitch != null &&
                        alarmSwitch.isChecked
                    ) {

                        val alarmTime =
                            timeText.text.toString().trim()

                        if (convertTo24Hour(alarmTime) == null) {

                            showToast(
                                "알람 시간을 다시 확인해 주세요."
                            )

                            return@setOnClickListener
                        }

                        activeAlarms.add(alarmTime)
                    }
                }

                val uniqueAlarms =
                    activeAlarms.distinct()

                if (uniqueAlarms.isEmpty()) {

                    showToast(
                        "최소 한 개의 알람을 활성화해 주세요."
                    )

                    return@setOnClickListener
                }

                scheduleData["userId"] = userId
                scheduleData["title"] = title
                scheduleData["type"] = "medicine"
                scheduleData["startDate"] = startDate
                scheduleData["endDate"] = endDate
                scheduleData["alarms"] = uniqueAlarms
                scheduleData["scheduleTime"] =
                    uniqueAlarms.first()
            }

            // =====================================
            // Firestore 저장
            // =====================================

            isSaving = true
            btnSave.isEnabled = false

            val collection =
                db.collection("medicationsSchedules")

            val documentId = editingDocumentId

            if (documentId != null) {

                // ---------------------------------
                // 기존 일정 수정
                // ---------------------------------

                val docRef =
                    collection.document(documentId)

                docRef.get()
                    .addOnSuccessListener { oldDocument ->

                        // 로그인 계정 변경 확인
                        val latestUserId =
                            FirebaseAuth.getInstance()
                                .currentUser?.uid

                        if (latestUserId != userId) {

                            resetSaveButton(btnSave)

                            showToast(
                                "로그인 계정이 변경되었습니다. 다시 시도해 주세요."
                            )

                            return@addOnSuccessListener
                        }

                        if (!oldDocument.exists()) {

                            resetSaveButton(btnSave)

                            showToast(
                                "수정할 일정을 찾을 수 없습니다."
                            )

                            return@addOnSuccessListener
                        }

                        // 소유자 확인
                        if (
                            oldDocument.getString("userId") != userId
                        ) {

                            resetSaveButton(btnSave)

                            showToast(
                                "일정을 수정할 권한이 없습니다."
                            )

                            return@addOnSuccessListener
                        }

                        // 기존 알람 정보
                        val oldType =
                            oldDocument.getString("type") ?: ""

                        val oldStartDate =
                            oldDocument.getString("startDate") ?: ""

                        val oldEndDate =
                            oldDocument.getString("endDate")
                                ?: oldStartDate

                        val savedAlarmList =
                            oldDocument.get("alarms") as? List<*>

                        val oldAlarms =
                            if (!savedAlarmList.isNullOrEmpty()) {

                                savedAlarmList.mapNotNull {
                                    it as? String
                                }

                            } else if (oldType == "medicine") {

                                listOfNotNull(
                                    oldDocument.getString(
                                        "scheduleTime"
                                    )
                                )

                            } else {
                                emptyList()
                            }

                        // Firestore 수정
                        docRef.update(scheduleData)
                            .addOnSuccessListener {

                                // 기존 복약 알람 취소
                                if (
                                    oldType == "medicine" &&
                                    oldStartDate.isNotBlank() &&
                                    oldEndDate.isNotBlank() &&
                                    oldAlarms.isNotEmpty()
                                ) {

                                    cancelMedicationAlarms(
                                        this,
                                        documentId,
                                        oldStartDate,
                                        oldEndDate,
                                        oldAlarms
                                    )
                                }

                                // 수정된 일정이 복약 일정이면 재예약
                                if (
                                    scheduleData["type"] == "medicine"
                                ) {

                                    scheduleMedicationAlarms(
                                        this,
                                        documentId,
                                        scheduleData["title"] as String,
                                        scheduleData["startDate"] as String,
                                        scheduleData["endDate"] as String,
                                        scheduleData["alarms"] as List<String>
                                    )
                                }

                                showToast("일정이 수정되었습니다.")
                                finish()
                            }
                            .addOnFailureListener { e ->

                                resetSaveButton(btnSave)

                                showToast(
                                    "일정 수정에 실패했습니다: ${e.message}"
                                )

                                android.util.Log.e(
                                    "SCHEDULE_UPDATE",
                                    "일정 수정 실패",
                                    e
                                )
                            }
                    }
                    .addOnFailureListener { e ->

                        resetSaveButton(btnSave)

                        showToast(
                            "기존 일정 정보를 확인하지 못했습니다."
                        )

                        android.util.Log.e(
                            "SCHEDULE_UPDATE",
                            "기존 일정 조회 실패",
                            e
                        )
                    }

            } else {

                // ---------------------------------
                // 신규 일정 등록
                // ---------------------------------

                collection.add(scheduleData)
                    .addOnSuccessListener { documentReference ->

                        val newDocumentId =
                            documentReference.id

                        if (
                            scheduleData["type"] == "medicine"
                        ) {

                            scheduleMedicationAlarms(
                                this,
                                newDocumentId,
                                scheduleData["title"] as String,
                                scheduleData["startDate"] as String,
                                scheduleData["endDate"] as String,
                                scheduleData["alarms"] as List<String>
                            )
                        }

                        showToast("일정이 등록되었습니다.")
                        finish()
                    }
                    .addOnFailureListener { e ->

                        resetSaveButton(btnSave)

                        showToast(
                            "일정 저장에 실패했습니다: ${e.message}"
                        )

                        android.util.Log.e(
                            "SCHEDULE_SAVE",
                            "일정 저장 실패",
                            e
                        )
                    }
            }
        }
    }

    // =====================================
    // 공통 함수
    // =====================================

    private fun showToast(message: String) {

        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun resetSaveButton(button: Button) {

        isSaving = false
        button.isEnabled = true
    }

    private fun formatDate(
        year: Int,
        month: Int,
        day: Int
    ): String {

        return String.format(
            Locale.KOREA,
            "%04d-%02d-%02d",
            year,
            month,
            day
        )
    }

    private fun isValidDate(date: String): Boolean {

        val format = SimpleDateFormat(
            "yyyy-MM-dd",
            Locale.KOREA
        ).apply {
            isLenient = false
        }

        return try {
            format.parse(date) != null
        } catch (e: Exception) {
            false
        }
    }

    // =====================================
    // 복약 알람 예약 및 취소
    // =====================================

    companion object {

        // AlarmReceiver와 동일한 액션
        private const val ACTION_ALARM =
            "com.example.myapplication.ACTION_ALARM"

        private const val EXTRA_MEDICINE_NAME =
            "medicine_name"

        private const val EXTRA_MEDICINE_TIME =
            "medicine_time"

        private const val EXTRA_ORIGINAL_MEDICINE_TIME =
            "original_medicine_time"

        private const val EXTRA_MEDICINE_TYPE =
            "medicine_type"

        private const val EXTRA_GROUP_ID =
            "group_id"

        private const val EXTRA_DOCUMENT_ID =
            "document_id"

        private const val EXTRA_SCHEDULE_YEAR =
            "schedule_year"

        private const val EXTRA_SCHEDULE_MONTH =
            "schedule_month"

        private const val EXTRA_SCHEDULE_DAY =
            "schedule_day"

        private const val EXTRA_NOTIFICATION_ID =
            "notification_id"

        // 일정 ID + 날짜 + 시간으로 알람 ID 생성
        // 최대 1,000,000 범위이므로 AlarmReceiver의
        // notificationId * 100 계산에도 Int 범위가 충분함.
        private fun createAlarmId(
            documentId: String,
            date: String,
            time: String
        ): Int {

            return (
                    ("$documentId|$date|$time")
                        .hashCode()
                        .and(0x7FFFFFFF) % 1_000_000
                    ) + 1
        }

        // 오전/오후 시간을 24시간제로 변환
        private fun convertTo24Hour(
            time: String
        ): Pair<Int, Int>? {

            val regex =
                Regex("""^(오전|오후)\s*(\d{1,2}):(\d{2})$""")

            val match =
                regex.matchEntire(time) ?: return null

            val amPm = match.groupValues[1]

            val hour =
                match.groupValues[2].toIntOrNull()
                    ?: return null

            val minute =
                match.groupValues[3].toIntOrNull()
                    ?: return null

            if (hour !in 1..12 || minute !in 0..59) {
                return null
            }

            val hour24 = when {
                amPm == "오전" && hour == 12 -> 0
                amPm == "오후" && hour != 12 -> hour + 12
                else -> hour
            }

            return Pair(hour24, minute)
        }

        private fun createDateFormat(): SimpleDateFormat {

            return SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.KOREA
            ).apply {
                isLenient = false
            }
        }

        // =====================================
        // 복약 알람 예약
        // =====================================

        fun scheduleMedicationAlarms(
            context: Context,
            documentId: String,
            medicineName: String,
            startDate: String,
            endDate: String,
            alarmTimes: List<String>
        ) {

            val alarmManager =
                context.getSystemService(
                    Context.ALARM_SERVICE
                ) as AlarmManager

            val dateFormat = createDateFormat()

            try {

                val start =
                    dateFormat.parse(startDate) ?: return

                val end =
                    dateFormat.parse(endDate) ?: return

                if (start.after(end)) {
                    return
                }

                val calendar =
                    Calendar.getInstance().apply {

                        time = start

                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }

                val lastCalendar =
                    Calendar.getInstance().apply {

                        time = end

                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }

                while (!calendar.after(lastCalendar)) {

                    val date =
                        dateFormat.format(calendar.time)

                    for (alarmTime in alarmTimes.distinct()) {

                        val convertedTime =
                            convertTo24Hour(alarmTime)
                                ?: continue

                        val triggerCalendar =
                            calendar.clone() as Calendar

                        triggerCalendar.set(
                            Calendar.HOUR_OF_DAY,
                            convertedTime.first
                        )

                        triggerCalendar.set(
                            Calendar.MINUTE,
                            convertedTime.second
                        )

                        triggerCalendar.set(
                            Calendar.SECOND,
                            0
                        )

                        triggerCalendar.set(
                            Calendar.MILLISECOND,
                            0
                        )

                        // 이미 지난 시간은 예약하지 않음
                        if (
                            triggerCalendar.timeInMillis <=
                            System.currentTimeMillis()
                        ) {
                            continue
                        }

                        val alarmId = createAlarmId(
                            documentId,
                            date,
                            alarmTime
                        )

                        // 같은 날짜의 알람들을 묶기 위한 ID
                        val groupId =
                            "${documentId}_$date"

                        val intent = Intent(
                            context,
                            AlarmReceiver::class.java
                        ).apply {

                            action = ACTION_ALARM

                            putExtra(
                                EXTRA_MEDICINE_NAME,
                                medicineName
                            )

                            putExtra(
                                EXTRA_MEDICINE_TIME,
                                alarmTime
                            )

                            // 다시 알림을 눌렀을 때 원래 복약 시간 보존
                            putExtra(
                                EXTRA_ORIGINAL_MEDICINE_TIME,
                                alarmTime
                            )

                            putExtra(
                                EXTRA_MEDICINE_TYPE,
                                "medicine"
                            )

                            putExtra(
                                EXTRA_GROUP_ID,
                                groupId
                            )

                            putExtra(
                                EXTRA_DOCUMENT_ID,
                                documentId
                            )

                            putExtra(
                                EXTRA_SCHEDULE_YEAR,
                                calendar.get(Calendar.YEAR)
                            )

                            putExtra(
                                EXTRA_SCHEDULE_MONTH,
                                calendar.get(Calendar.MONTH) + 1
                            )

                            putExtra(
                                EXTRA_SCHEDULE_DAY,
                                calendar.get(Calendar.DAY_OF_MONTH)
                            )

                            putExtra(
                                EXTRA_NOTIFICATION_ID,
                                alarmId
                            )
                        }

                        val pendingIntent =
                            PendingIntent.getBroadcast(
                                context,
                                alarmId,
                                intent,
                                PendingIntent.FLAG_UPDATE_CURRENT or
                                        PendingIntent.FLAG_IMMUTABLE
                            )

                        try {

                            if (
                                Build.VERSION.SDK_INT >=
                                Build.VERSION_CODES.S &&
                                !alarmManager.canScheduleExactAlarms()
                            ) {

                                // 정확한 알람 권한이 없으면 근사 알람
                                alarmManager.setAndAllowWhileIdle(
                                    AlarmManager.RTC_WAKEUP,
                                    triggerCalendar.timeInMillis,
                                    pendingIntent
                                )

                            } else {

                                alarmManager.setExactAndAllowWhileIdle(
                                    AlarmManager.RTC_WAKEUP,
                                    triggerCalendar.timeInMillis,
                                    pendingIntent
                                )
                            }

                            android.util.Log.d(
                                "MEDICINE_ALARM",
                                "알람 예약 성공: " +
                                        "$medicineName / $date / $alarmTime / ID=$alarmId"
                            )

                        } catch (e: SecurityException) {

                            android.util.Log.e(
                                "MEDICINE_ALARM",
                                "정확한 알람 권한 오류",
                                e
                            )

                            // 권한 오류 시 근사 알람으로 재시도
                            try {

                                alarmManager.setAndAllowWhileIdle(
                                    AlarmManager.RTC_WAKEUP,
                                    triggerCalendar.timeInMillis,
                                    pendingIntent
                                )

                            } catch (fallbackError: Exception) {

                                android.util.Log.e(
                                    "MEDICINE_ALARM",
                                    "대체 알람 예약 실패",
                                    fallbackError
                                )
                            }
                        }
                    }

                    calendar.add(
                        Calendar.DAY_OF_MONTH,
                        1
                    )
                }

            } catch (e: Exception) {

                android.util.Log.e(
                    "MEDICINE_ALARM",
                    "알람 날짜 처리 실패",
                    e
                )
            }
        }

        // =====================================
        // 복약 알람 취소
        // ScheduleActivity에서도 호출하는 함수
        // =====================================

        fun cancelMedicationAlarms(
            context: Context,
            documentId: String,
            startDate: String,
            endDate: String,
            alarmTimes: List<String>
        ) {

            val alarmManager =
                context.getSystemService(
                    Context.ALARM_SERVICE
                ) as AlarmManager

            val dateFormat = createDateFormat()

            try {

                val start =
                    dateFormat.parse(startDate) ?: return

                val end =
                    dateFormat.parse(endDate) ?: return

                if (start.after(end)) {
                    return
                }

                val calendar =
                    Calendar.getInstance().apply {

                        time = start

                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }

                val lastCalendar =
                    Calendar.getInstance().apply {

                        time = end

                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }

                while (!calendar.after(lastCalendar)) {

                    val date =
                        dateFormat.format(calendar.time)

                    for (alarmTime in alarmTimes.distinct()) {

                        val alarmId = createAlarmId(
                            documentId,
                            date,
                            alarmTime
                        )

                        val intent = Intent(
                            context,
                            AlarmReceiver::class.java
                        ).apply {
                            action = ACTION_ALARM
                        }

                        val pendingIntent =
                            PendingIntent.getBroadcast(
                                context,
                                alarmId,
                                intent,
                                PendingIntent.FLAG_NO_CREATE or
                                        PendingIntent.FLAG_IMMUTABLE
                            )

                        if (pendingIntent != null) {

                            alarmManager.cancel(pendingIntent)
                            pendingIntent.cancel()

                            android.util.Log.d(
                                "MEDICINE_ALARM",
                                "알람 취소: $documentId / $date / $alarmTime"
                            )
                        }
                    }

                    calendar.add(
                        Calendar.DAY_OF_MONTH,
                        1
                    )
                }

                android.util.Log.d(
                    "MEDICINE_ALARM",
                    "기존 알람 취소 완료: $documentId"
                )

            } catch (e: Exception) {

                android.util.Log.e(
                    "MEDICINE_ALARM",
                    "알람 취소 실패",
                    e
                )
            }
        }
    }

    // =====================================
    // 기존 일정 데이터 불러오기
    // =====================================

    private fun loadScheduleDataForEdit(
        documentId: String,
        alarmTimeContainer: LinearLayout,
        btnSave: Button
    ) {

        val currentUser =
            FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {

            showToast("로그인이 필요합니다.")
            finish()
            return
        }

        val originalUserId = currentUser.uid

        FirebaseFirestore.getInstance()
            .collection("medicationsSchedules")
            .document(documentId)
            .get()
            .addOnSuccessListener { document ->

                // 로딩 도중 계정이 변경되었는지 확인
                val latestUserId =
                    FirebaseAuth.getInstance()
                        .currentUser?.uid

                if (latestUserId != originalUserId) {

                    showToast(
                        "로그인 계정이 변경되었습니다."
                    )

                    finish()
                    return@addOnSuccessListener
                }

                if (!document.exists()) {

                    showToast(
                        "해당 일정을 찾을 수 없습니다."
                    )

                    finish()
                    return@addOnSuccessListener
                }

                // 다른 사용자의 일정 수정 방지
                val savedUserId =
                    document.getString("userId")

                if (savedUserId != originalUserId) {

                    showToast(
                        "해당 일정을 수정할 권한이 없습니다."
                    )

                    finish()
                    return@addOnSuccessListener
                }

                val title =
                    document.getString("title") ?: ""

                val type =
                    document.getString("type") ?: "medicine"

                val startDate =
                    document.getString("startDate") ?: ""

                val endDate =
                    document.getString("endDate")
                        ?: startDate

                val scheduleTime =
                    document.getString("scheduleTime")
                        ?: "오전 09:00"

                // ---------------------------------
                // 내원 일정
                // ---------------------------------

                if (type == "hospital") {

                    findViewById<TextView>(
                        R.id.btnTypeHospital
                    ).performClick()

                    findViewById<EditText>(
                        R.id.inputHospitalTitle
                    ).setText(title)

                    selectedHospitalDate = startDate

                    findViewById<TextView>(
                        R.id.hospitalDateText
                    ).text = startDate

                    findViewById<TextView>(
                        R.id.hospitalTimeText
                    ).text = scheduleTime
                }

                // ---------------------------------
                // 복약 일정
                // ---------------------------------

                else if (type == "medicine") {

                    findViewById<TextView>(
                        R.id.btnTypeMedicine
                    ).performClick()

                    findViewById<EditText>(
                        R.id.inputMedicineName
                    ).setText(title)

                    selectedStartDate = startDate
                    selectedEndDate = endDate

                    findViewById<TextView>(
                        R.id.medStartDateText
                    ).text = startDate

                    findViewById<TextView>(
                        R.id.medEndDateText
                    ).text = endDate

                    // 기본 생성된 행 제거
                    alarmTimeContainer.removeAllViews()

                    val savedAlarms =
                        document.get("alarms") as? List<*>

                    val validAlarms =
                        savedAlarms
                            ?.mapNotNull { it as? String }
                            ?.filter {
                                convertTo24Hour(it) != null
                            }
                            ?.distinct()
                            ?: emptyList()

                    if (validAlarms.isNotEmpty()) {

                        validAlarms.forEach { alarmTime ->

                            addAlarmTimeRow(
                                alarmTimeContainer,
                                alarmTime,
                                true
                            )
                        }

                    } else {

                        // 기존 알람이 없는 경우 기본 시간은 표시하되
                        // 자동 활성화하지 않음
                        val fallbackTime =
                            if (
                                convertTo24Hour(scheduleTime) != null
                            ) {
                                scheduleTime
                            } else {
                                "오전 09:00"
                            }

                        addAlarmTimeRow(
                            alarmTimeContainer,
                            fallbackTime,
                            false
                        )
                    }
                }

                // ---------------------------------
                // 알 수 없는 일정 유형
                // ---------------------------------

                else {

                    showToast(
                        "알 수 없는 일정 유형입니다."
                    )

                    finish()
                    return@addOnSuccessListener
                }

                isEditDataLoaded = true
                btnSave.isEnabled = true
            }
            .addOnFailureListener { e ->

                showToast(
                    "일정 정보를 불러오지 못했습니다."
                )

                android.util.Log.e(
                    "SCHEDULE_LOAD",
                    "일정 불러오기 실패",
                    e
                )

                finish()
            }
    }

    // =====================================
    // 날짜 선택 다이얼로그
    // =====================================

    private fun showDatePicker(
        onDateSelected: (Int, Int, Int) -> Unit
    ) {

        val calendar = Calendar.getInstance()

        DatePickerDialog(
            this,
            { _, year, month, dayOfMonth ->

                onDateSelected(
                    year,
                    month + 1,
                    dayOfMonth
                )
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    // =====================================
    // 복약 알람 카드 추가
    // =====================================

    private fun addAlarmTimeRow(
        container: LinearLayout,
        initialTime: String,
        initiallyChecked: Boolean = true
    ) {

        val alarmRow = LinearLayout(this).apply {

            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 12.dp()
            }

            setPadding(
                12.dp(),
                12.dp(),
                12.dp(),
                12.dp()
            )

            background = GradientDrawable().apply {
                setColor(0xFFFFFFFF.toInt())
                cornerRadius = 22.dp().toFloat()
                setStroke(
                    1.dp(),
                    0xFFEDF0F5.toInt()
                )
            }

            elevation = 2.dp().toFloat()
        }

        // 알람 시간 표시
        val timeText = TextView(this).apply {

            layoutParams = LinearLayout.LayoutParams(
                0,
                44.dp(),
                1f
            )

            text = initialTime
            setTextColor(0xFF333B4F.toInt())
            textSize = 14f

            setTypeface(
                null,
                Typeface.BOLD
            )

            setPadding(
                4.dp(),
                0,
                4.dp(),
                0
            )

            gravity = Gravity.CENTER_VERTICAL

            setOnClickListener {
                showTimeButtonDialog(this)
            }
        }

        // 알람 활성화 스위치
        val alarmSwitch = SwitchCompat(this).apply {

            layoutParams = LinearLayout.LayoutParams(
                48.dp(),
                44.dp()
            ).apply {
                marginStart = 4.dp()
                marginEnd = 5.dp()
            }

            isChecked = initiallyChecked

            showText = false
            textOn = ""
            textOff = ""

            thumbTintList = ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_checked),
                    intArrayOf()
                ),
                intArrayOf(
                    0xFFFFFFFF.toInt(),
                    0xFFFFFFFF.toInt()
                )
            )

            trackTintList = ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_checked),
                    intArrayOf()
                ),
                intArrayOf(
                    0xFF6688C7.toInt(),
                    0xFFD9DDE5.toInt()
                )
            )

            contentDescription = "알람 활성화"
        }

        // 위로 이동
        val btnUp = createAlarmControlButton(
            "▲",
            "위로 이동",
            "move"
        )

        btnUp.setOnClickListener {
            moveAlarmRow(
                alarmRow,
                container,
                -1
            )
        }

        // 아래로 이동
        val btnDown = createAlarmControlButton(
            "▼",
            "아래로 이동",
            "move"
        )

        btnDown.setOnClickListener {
            moveAlarmRow(
                alarmRow,
                container,
                1
            )
        }

        // 삭제
        val btnDelete = createAlarmControlButton(
            "×",
            "알람 삭제",
            "delete"
        )

        btnDelete.setOnClickListener {
            container.removeView(alarmRow)
        }

        alarmRow.addView(timeText)
        alarmRow.addView(alarmSwitch)

        addControlWithMargin(
            alarmRow,
            btnUp
        )

        addControlWithMargin(
            alarmRow,
            btnDown
        )

        addControlWithMargin(
            alarmRow,
            btnDelete
        )

        container.addView(alarmRow)
    }

    // =====================================
    // 알람 이동 / 삭제 버튼 디자인
    // =====================================

    private fun createAlarmControlButton(
        buttonText: String,
        description: String,
        type: String
    ): TextView {

        return TextView(this).apply {

            layoutParams = LinearLayout.LayoutParams(
                36.dp(),
                40.dp()
            )

            text = buttonText
            gravity = Gravity.CENTER

            textSize =
                if (type == "delete") 23f else 15f

            setTypeface(
                null,
                Typeface.BOLD
            )

            contentDescription = description

            setTextColor(
                if (type == "delete") {
                    0xFFD65B65.toInt()
                } else {
                    0xFF405A83.toInt()
                }
            )

            val backgroundColor =
                if (type == "delete") {
                    0xFFFFEEEE.toInt()
                } else {
                    0xFFEAF0FA.toInt()
                }

            background = GradientDrawable().apply {
                setColor(backgroundColor)
                cornerRadius = 14.dp().toFloat()
            }

            isClickable = true
            isFocusable = true
        }
    }

    // =====================================
    // 버튼 사이 여백 설정
    // =====================================

    private fun addControlWithMargin(
        row: LinearLayout,
        button: TextView
    ) {

        val params = LinearLayout.LayoutParams(
            button.layoutParams.width,
            40.dp()
        ).apply {
            marginStart = 5.dp()
        }

        row.addView(
            button,
            params
        )
    }

    // =====================================
    // 알람 행 위 / 아래 이동
    // =====================================

    private fun moveAlarmRow(
        row: LinearLayout,
        container: LinearLayout,
        direction: Int
    ) {

        val currentIndex =
            container.indexOfChild(row)

        if (currentIndex == -1) return

        val newIndex =
            currentIndex + direction

        if (
            newIndex < 0 ||
            newIndex >= container.childCount
        ) {
            return
        }

        container.removeViewAt(currentIndex)
        container.addView(row, newIndex)
    }

    // =====================================
    // dp를 px로 변환
    // =====================================

    private fun Int.dp(): Int {

        return (
                this * resources.displayMetrics.density
                ).toInt()
    }

    // =====================================
    // 커스텀 시간 선택 다이얼로그
    // =====================================

    private fun showTimeButtonDialog(
        timeTextView: TextView
    ) {

        val dialogView = layoutInflater.inflate(
            R.layout.dialog_time_picker,
            null
        )

        val btnAm =
            dialogView.findViewById<TextView>(
                R.id.btnAm
            )

        val btnPm =
            dialogView.findViewById<TextView>(
                R.id.btnPm
            )

        val etHour =
            dialogView.findViewById<EditText>(
                R.id.etHour
            )

        val etMinute =
            dialogView.findViewById<EditText>(
                R.id.etMinute
            )

        val btnCancel =
            dialogView.findViewById<TextView>(
                R.id.btnCancel
            )

        val btnConfirm =
            dialogView.findViewById<TextView>(
                R.id.btnConfirm
            )

        // 기존 시간 불러오기
        val previousTime =
            timeTextView.text.toString()

        val timePattern =
            Regex("""^(오전|오후)\s*(\d{1,2}):(\d{2})$""")

        val match =
            timePattern.matchEntire(previousTime)

        var isAm =
            match?.groupValues?.get(1) != "오후"

        etHour.setText(
            match?.groupValues?.get(2) ?: "09"
        )

        etMinute.setText(
            match?.groupValues?.get(3) ?: "00"
        )

        // 오전 / 오후 선택 UI
        fun updateAmPm() {

            if (isAm) {

                btnAm.setBackgroundColor(
                    0xFFD0E1FD.toInt()
                )

                btnAm.setTextColor(
                    0xFF1E2A5E.toInt()
                )

                btnPm.setBackgroundColor(
                    0x00000000
                )

                btnPm.setTextColor(
                    0xFF49454F.toInt()
                )

            } else {

                btnPm.setBackgroundColor(
                    0xFFD0E1FD.toInt()
                )

                btnPm.setTextColor(
                    0xFF1E2A5E.toInt()
                )

                btnAm.setBackgroundColor(
                    0x00000000
                )

                btnAm.setTextColor(
                    0xFF49454F.toInt()
                )
            }
        }

        // 입력창 포커스 색상
        fun updateInputFocus(
            selectedView: EditText
        ) {

            etHour.setBackgroundColor(
                if (selectedView == etHour) {
                    0xFFD0E1FD.toInt()
                } else {
                    0xFFFFFFFF.toInt()
                }
            )

            etMinute.setBackgroundColor(
                if (selectedView == etMinute) {
                    0xFFD0E1FD.toInt()
                } else {
                    0xFFFFFFFF.toInt()
                }
            )

            etHour.setTextColor(
                if (selectedView == etHour) {
                    0xFF1E2A5E.toInt()
                } else {
                    0xFF49454F.toInt()
                }
            )

            etMinute.setTextColor(
                if (selectedView == etMinute) {
                    0xFF1E2A5E.toInt()
                } else {
                    0xFF49454F.toInt()
                }
            )
        }

        btnAm.setOnClickListener {

            isAm = true
            updateAmPm()
        }

        btnPm.setOnClickListener {

            isAm = false
            updateAmPm()
        }

        etHour.setOnFocusChangeListener { _, hasFocus ->

            if (hasFocus) {
                updateInputFocus(etHour)
            }
        }

        etMinute.setOnFocusChangeListener { _, hasFocus ->

            if (hasFocus) {
                updateInputFocus(etMinute)
            }
        }

        etHour.setOnClickListener {

            etHour.requestFocus()
            updateInputFocus(etHour)
        }

        etMinute.setOnClickListener {

            etMinute.requestFocus()
            updateInputFocus(etMinute)
        }

        updateAmPm()
        updateInputFocus(etHour)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        btnConfirm.setOnClickListener {

            val hour =
                etHour.text.toString().toIntOrNull()

            val minute =
                etMinute.text.toString().toIntOrNull()

            if (hour == null || hour !in 1..12) {

                showToast(
                    "시간은 1~12 사이로 입력해 주세요."
                )

                etHour.requestFocus()
                updateInputFocus(etHour)

                return@setOnClickListener
            }

            if (minute == null || minute !in 0..59) {

                showToast(
                    "분은 0~59 사이로 입력해 주세요."
                )

                etMinute.requestFocus()
                updateInputFocus(etMinute)

                return@setOnClickListener
            }

            val amPm =
                if (isAm) "오전" else "오후"

            timeTextView.text = String.format(
                Locale.KOREA,
                "%s %02d:%02d",
                amPm,
                hour,
                minute
            )

            val imm = getSystemService(
                Context.INPUT_METHOD_SERVICE
            ) as InputMethodManager

            imm.hideSoftInputFromWindow(
                etMinute.windowToken,
                0
            )

            dialog.dismiss()
        }

        dialog.show()

        etHour.requestFocus()
        updateInputFocus(etHour)
    }
}
