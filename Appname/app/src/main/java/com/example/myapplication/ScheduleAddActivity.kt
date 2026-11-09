
package com.example.myapplication

import android.app.DatePickerDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import java.util.Calendar
import java.util.Locale
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date

class ScheduleAddActivity : AppCompatActivity() {

    private var isHospitalMode = true

    // 복약 시작일 / 종료일
    private var selectedStartDate: String? = null
    private var selectedEndDate: String? = null

    // 내원 날짜
    private var selectedHospitalDate: String? = null

    // 수정 중인 Firestore 문서 ID
    // null이면 신규 등록
    private var editingDocumentId: String? = null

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

        // =====================================
        // 입력 내용 삭제 버튼
        // =====================================

        // 내원 제목 삭제
        findViewById<ImageButton>(
            R.id.btnClearHospitalTitle
        ).setOnClickListener {

            findViewById<EditText>(
                R.id.inputHospitalTitle
            ).text.clear()
        }

        // 약 이름 삭제
        findViewById<ImageButton>(
            R.id.btnClearMedicineName
        ).setOnClickListener {

            findViewById<EditText>(
                R.id.inputMedicineName
            ).text.clear()
        }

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
                resources.getColor(android.R.color.white, null)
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
                resources.getColor(android.R.color.white, null)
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

        findViewById<LinearLayout>(R.id.btnHospitalDate)
            .setOnClickListener {

                showDatePicker { year, month, day ->

                    val selectedDate = String.format(
                        Locale.KOREA,
                        "%04d-%02d-%02d",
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

        findViewById<LinearLayout>(R.id.btnHospitalTime)
            .setOnClickListener {

                showTimeButtonDialog(hospitalTimeText)
            }

        // =====================================
        // 복약 시작 날짜 선택
        // =====================================

        findViewById<LinearLayout>(R.id.btnMedStartDate)
            .setOnClickListener {

                showDatePicker { year, month, day ->

                    val selectedDate = String.format(
                        Locale.KOREA,
                        "%04d-%02d-%02d",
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

        findViewById<LinearLayout>(R.id.btnMedEndDate)
            .setOnClickListener {

                showDatePicker { year, month, day ->

                    val selectedDate = String.format(
                        Locale.KOREA,
                        "%04d-%02d-%02d",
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
            "오전 09:00"
        )

        // 알람 추가 버튼
        btnAddAlarmTime.setOnClickListener {

            addAlarmTimeRow(
                alarmTimeContainer,
                "오전 09:00"
            )
        }

        // =====================================
        // 기존 일정 수정 모드 확인
        // =====================================

        editingDocumentId =
            intent.getStringExtra("documentId")

        if (editingDocumentId != null) {

            // 수정 모드에서는 Firestore에서 기존 데이터 불러오기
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

            val scheduleData = mutableMapOf<String, Any>()

            // ---------------------------------
            // 내원 일정
            // ---------------------------------

            if (isHospitalMode) {

                val title = findViewById<EditText>(
                    R.id.inputHospitalTitle
                ).text.toString().trim()

                val startDate =
                    selectedHospitalDate

                val scheduleTime =
                    hospitalTimeText.text.toString().trim()

                if (title.isBlank()) {

                    Toast.makeText(
                        this,
                        "내원 제목을 입력해 주세요.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@setOnClickListener
                }

                if (startDate == null) {

                    Toast.makeText(
                        this,
                        "내원 날짜를 선택해 주세요.",
                        Toast.LENGTH_SHORT
                    ).show()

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

                    Toast.makeText(
                        this,
                        "약 이름을 입력해 주세요.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@setOnClickListener
                }

                if (startDate == null || endDate == null) {

                    Toast.makeText(
                        this,
                        "복약 시작일과 종료일을 선택해 주세요.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@setOnClickListener
                }

                if (startDate > endDate) {

                    AlertDialog.Builder(this)
                        .setTitle("날짜 설정 오류")
                        .setMessage("종료일을 올바르게 설정해 주세요.")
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

                        activeAlarms.add(
                            timeText.text.toString()
                        )
                    }
                }

                if (activeAlarms.isEmpty()) {

                    Toast.makeText(
                        this,
                        "최소 한 개의 알람을 활성화해 주세요.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@setOnClickListener
                }

                scheduleData["userId"] = userId
                scheduleData["title"] = title
                scheduleData["type"] = "medicine"
                scheduleData["startDate"] = startDate
                scheduleData["endDate"] = endDate
                scheduleData["alarms"] = activeAlarms
                scheduleData["scheduleTime"] = activeAlarms.first()
            }

            // =====================================
            // Firestore 저장 및 알람 예약
            // =====================================

            btnSave.isEnabled = false

            val collection =
                db.collection("medicationsSchedules")

            val documentId = editingDocumentId

            if (documentId != null) {

                // 기존 일정 수정
                val docRef = collection.document(documentId)

                docRef.get()
                    .addOnSuccessListener { oldDocument ->

                        if (!oldDocument.exists()) {

                            btnSave.isEnabled = true

                            Toast.makeText(
                                this,
                                "수정할 일정을 찾을 수 없습니다.",
                                Toast.LENGTH_SHORT
                            ).show()

                            return@addOnSuccessListener
                        }

                        if (
                            oldDocument.getString("userId") != userId
                        ) {

                            btnSave.isEnabled = true

                            Toast.makeText(
                                this,
                                "일정을 수정할 권한이 없습니다.",
                                Toast.LENGTH_SHORT
                            ).show()

                            return@addOnSuccessListener
                        }

                        // 수정 전 기존 알람 정보 보관
                        val oldType =
                            oldDocument.getString("type") ?: ""

                        val oldStartDate =
                            oldDocument.getString("startDate") ?: ""

                        val oldEndDate =
                            oldDocument.getString("endDate")
                                ?: oldStartDate

                        val oldAlarms =
                            (oldDocument.get("alarms") as? List<*>)
                                ?.mapNotNull { it as? String }
                                ?: if (oldType == "medicine") {
                                    listOfNotNull(
                                        oldDocument.getString("scheduleTime")
                                    )
                                } else {
                                    emptyList()
                                }

                        docRef.update(scheduleData)
                            .addOnSuccessListener {

                                // 기존 복약 알람 취소
                                if (
                                    oldType == "medicine" &&
                                    oldStartDate.isNotBlank() &&
                                    oldEndDate.isNotBlank()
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

                                Toast.makeText(
                                    this,
                                    "일정이 수정되었습니다.",
                                    Toast.LENGTH_SHORT
                                ).show()

                                finish()
                            }
                            .addOnFailureListener { e ->

                                btnSave.isEnabled = true

                                Toast.makeText(
                                    this,
                                    "일정 수정에 실패했습니다: ${e.message}",
                                    Toast.LENGTH_LONG
                                ).show()

                                android.util.Log.e(
                                    "SCHEDULE_UPDATE",
                                    "일정 수정 실패",
                                    e
                                )
                            }
                    }
                    .addOnFailureListener { e ->

                        btnSave.isEnabled = true

                        Toast.makeText(
                            this,
                            "기존 일정 정보를 확인하지 못했습니다.",
                            Toast.LENGTH_SHORT
                        ).show()

                        android.util.Log.e(
                            "SCHEDULE_UPDATE",
                            "기존 일정 조회 실패",
                            e
                        )
                    }

            } else {

                // 신규 일정 등록
                collection.add(scheduleData)
                    .addOnSuccessListener { documentReference ->

                        val newDocumentId = documentReference.id

                        // 복약 일정인 경우에만 알람 예약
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

                        Toast.makeText(
                            this,
                            "일정이 등록되었습니다.",
                            Toast.LENGTH_SHORT
                        ).show()

                        finish()
                    }
                    .addOnFailureListener { e ->

                        btnSave.isEnabled = true

                        Toast.makeText(
                            this,
                            "일정 저장에 실패했습니다: ${e.message}",
                            Toast.LENGTH_LONG
                        ).show()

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
    // 복약 알람 예약 및 취소
    // =====================================

    companion object {

        // 일정 ID + 날짜 + 시간으로 고유한 알람 ID 생성
        private fun createAlarmId(
            documentId: String,
            date: String,
            time: String
        ): Int {

            return (
                    ("$documentId|$date|$time").hashCode()
                        .and(0x7FFFFFFF) % 1_000_000
                    ) + 1
        }

        // 오전/오후 시간을 24시간제로 변환
        private fun convertTo24Hour(time: String): Pair<Int, Int>? {

            val regex = Regex("""^(오전|오후)\s*(\d{1,2}):(\d{2})$""")
            val match = regex.matchEntire(time) ?: return null

            val amPm = match.groupValues[1]
            val hour = match.groupValues[2].toIntOrNull() ?: return null
            val minute = match.groupValues[3].toIntOrNull() ?: return null

            if (hour !in 1..12 || minute !in 0..59) return null

            val hour24 = when {
                amPm == "오전" && hour == 12 -> 0
                amPm == "오후" && hour != 12 -> hour + 12
                else -> hour
            }

            return Pair(hour24, minute)
        }

        // 알람 예약
        fun scheduleMedicationAlarms(
            context: Context,
            documentId: String,
            medicineName: String,
            startDate: String,
            endDate: String,
            alarmTimes: List<String>
        ) {

            val alarmManager =
                context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

            val dateFormat = SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.KOREA
            ).apply {
                isLenient = false
            }

            try {

                val start = dateFormat.parse(startDate) ?: return
                val end = dateFormat.parse(endDate) ?: return

                val calendar = Calendar.getInstance().apply {
                    time = start
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }

                val lastCalendar = Calendar.getInstance().apply {
                    time = end
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }

                while (!calendar.after(lastCalendar)) {

                    val date = dateFormat.format(calendar.time)

                    for (alarmTime in alarmTimes.distinct()) {

                        val convertedTime =
                            convertTo24Hour(alarmTime) ?: continue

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

                        triggerCalendar.set(Calendar.SECOND, 0)
                        triggerCalendar.set(Calendar.MILLISECOND, 0)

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

                        val intent = Intent(
                            context,
                            AlarmReceiver::class.java
                        ).apply {

                            action = AlarmReceiver.ACTION_ALARM

                            putExtra("medicine_name", medicineName)
                            putExtra("medicine_time", alarmTime)
                            putExtra("medicine_type", "medicine")
                            putExtra("document_id", documentId)

                            putExtra(
                                "schedule_year",
                                calendar.get(Calendar.YEAR)
                            )

                            putExtra(
                                "schedule_month",
                                calendar.get(Calendar.MONTH) + 1
                            )

                            putExtra(
                                "schedule_day",
                                calendar.get(Calendar.DAY_OF_MONTH)
                            )

                            putExtra("notification_id", alarmId)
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

                                // 정확한 알람 권한이 없으면 근사 알람 사용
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
                                "알람 예약: $medicineName / $date / $alarmTime"
                            )

                        } catch (e: SecurityException) {

                            android.util.Log.e(
                                "MEDICINE_ALARM",
                                "알람 권한 오류",
                                e
                            )

                            try {
                                alarmManager.setAndAllowWhileIdle(
                                    AlarmManager.RTC_WAKEUP,
                                    triggerCalendar.timeInMillis,
                                    pendingIntent
                                )
                            } catch (fallbackError: Exception) {
                                android.util.Log.e(
                                    "MEDICINE_ALARM",
                                    "알람 예약 실패",
                                    fallbackError
                                )
                            }
                        }
                    }

                    calendar.add(Calendar.DAY_OF_MONTH, 1)
                }

            } catch (e: Exception) {

                android.util.Log.e(
                    "MEDICINE_ALARM",
                    "알람 날짜 처리 실패",
                    e
                )
            }
        }

        // 기존 알람 예약 취소
        fun cancelMedicationAlarms(
            context: Context,
            documentId: String,
            startDate: String,
            endDate: String,
            alarmTimes: List<String>
        ) {

            val alarmManager =
                context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

            val dateFormat = SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.KOREA
            ).apply {
                isLenient = false
            }

            try {

                val start = dateFormat.parse(startDate) ?: return
                val end = dateFormat.parse(endDate) ?: return

                val calendar = Calendar.getInstance().apply {
                    time = start
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }

                val lastCalendar = Calendar.getInstance().apply {
                    time = end
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }

                while (!calendar.after(lastCalendar)) {

                    val date = dateFormat.format(calendar.time)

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
                            action = AlarmReceiver.ACTION_ALARM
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
                        }
                    }

                    calendar.add(Calendar.DAY_OF_MONTH, 1)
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

            Toast.makeText(
                this,
                "로그인이 필요합니다.",
                Toast.LENGTH_SHORT
            ).show()

            finish()
            return
        }

        val db = FirebaseFirestore.getInstance()

        db.collection("medicationsSchedules")
            .document(documentId)
            .get()
            .addOnSuccessListener { document ->

                if (!document.exists()) {

                    Toast.makeText(
                        this,
                        "해당 일정을 찾을 수 없습니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    finish()
                    return@addOnSuccessListener
                }

                // 다른 사용자의 일정 수정 방지
                val savedUserId =
                    document.getString("userId")

                if (savedUserId != currentUser.uid) {

                    Toast.makeText(
                        this,
                        "해당 일정을 수정할 권한이 없습니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    finish()
                    return@addOnSuccessListener
                }

                // 기존 데이터 가져오기
                val title =
                    document.getString("title") ?: ""

                val type =
                    document.getString("type") ?: "medicine"

                val startDate =
                    document.getString("startDate") ?: ""

                val endDate =
                    document.getString("endDate") ?: ""

                val scheduleTime =
                    document.getString("scheduleTime")
                        ?: "오전 09:00"

                // ---------------------------------
                // 내원 일정 불러오기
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
                // 복약 일정 불러오기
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

                    // 처음 자동 생성된 오전 9시 행 제거
                    alarmTimeContainer.removeAllViews()

                    // 기존 알람 시간 불러오기
                    val savedAlarms =
                        document.get("alarms") as? List<*>

                    if (!savedAlarms.isNullOrEmpty()) {

                        savedAlarms.forEach { alarm ->

                            val alarmTime = alarm as? String

                            if (alarmTime != null) {

                                addAlarmTimeRow(
                                    alarmTimeContainer,
                                    alarmTime
                                )
                            }
                        }

                    } else {

                        // 기존 알람이 없다면 기본 시간 표시
                        addAlarmTimeRow(
                            alarmTimeContainer,
                            "오전 09:00"
                        )
                    }
                }

                // ---------------------------------
                // 알 수 없는 일정 유형
                // ---------------------------------

                else {

                    Toast.makeText(
                        this,
                        "알 수 없는 일정 유형입니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    finish()
                }
            }
            .addOnFailureListener { e ->

                Toast.makeText(
                    this,
                    "일정 정보를 불러오지 못했습니다.",
                    Toast.LENGTH_SHORT
                ).show()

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
        initialTime: String
    ) {

        // 알람 카드 전체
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
                setStroke(1.dp(), 0xFFEDF0F5.toInt())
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

            isChecked = true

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
            moveAlarmRow(alarmRow, container, -1)
        }

        // 아래로 이동
        val btnDown = createAlarmControlButton(
            "▼",
            "아래로 이동",
            "move"
        )

        btnDown.setOnClickListener {
            moveAlarmRow(alarmRow, container, 1)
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

        // 카드 내부 구성
        alarmRow.addView(timeText)
        alarmRow.addView(alarmSwitch)

        addControlWithMargin(alarmRow, btnUp)
        addControlWithMargin(alarmRow, btnDown)
        addControlWithMargin(alarmRow, btnDelete)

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

            textSize = if (type == "delete") 23f else 15f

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

        row.addView(button, params)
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
            dialogView.findViewById<TextView>(R.id.btnAm)

        val btnPm =
            dialogView.findViewById<TextView>(R.id.btnPm)

        val etHour =
            dialogView.findViewById<EditText>(R.id.etHour)

        val etMinute =
            dialogView.findViewById<EditText>(R.id.etMinute)

        val btnCancel =
            dialogView.findViewById<TextView>(R.id.btnCancel)

        val btnConfirm =
            dialogView.findViewById<TextView>(R.id.btnConfirm)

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
        fun updateInputFocus(selectedView: EditText) {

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

        // 오전 선택
        btnAm.setOnClickListener {

            isAm = true
            updateAmPm()
        }

        // 오후 선택
        btnPm.setOnClickListener {

            isAm = false
            updateAmPm()
        }

        // 시 입력창 포커스
        etHour.setOnFocusChangeListener { _, hasFocus ->

            if (hasFocus) {
                updateInputFocus(etHour)
            }
        }

        // 분 입력창 포커스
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

        // 초기 상태
        updateAmPm()
        updateInputFocus(etHour)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        // 취소
        btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        // 시간 확인
        btnConfirm.setOnClickListener {

            val hour =
                etHour.text.toString().toIntOrNull()

            val minute =
                etMinute.text.toString().toIntOrNull()

            if (hour == null || hour !in 1..12) {

                Toast.makeText(
                    this,
                    "시간은 1~12 사이로 입력해 주세요.",
                    Toast.LENGTH_SHORT
                ).show()

                etHour.requestFocus()
                updateInputFocus(etHour)

                return@setOnClickListener
            }

            if (minute == null || minute !in 0..59) {

                Toast.makeText(
                    this,
                    "분은 0~59 사이로 입력해 주세요.",
                    Toast.LENGTH_SHORT
                ).show()

                etMinute.requestFocus()
                updateInputFocus(etMinute)

                return@setOnClickListener
            }

            val amPm =
                if (isAm) "오전" else "오후"

            // 선택한 시간 표시
            timeTextView.text = String.format(
                Locale.KOREA,
                "%s %02d:%02d",
                amPm,
                hour,
                minute
            )

            // 키보드 닫기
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

        // 다이얼로그가 열린 뒤 시 입력창 포커스
        etHour.requestFocus()
        updateInputFocus(etHour)
    }
}
