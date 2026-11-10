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
import java.util.Locale

class ScheduleAddActivity : AppCompatActivity() {

    private var isHospitalMode = true

    private var selectedStartDate: String? = null
    private var selectedEndDate: String? = null
    private var selectedHospitalDate: String? = null

    private var editingDocumentId: String? = null
    private var editingTargetDate: String? = null

    private var isSaving = false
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

        findViewById<ImageButton>(R.id.btnClearHospitalTitle)
            .setOnClickListener {
                findViewById<EditText>(
                    R.id.inputHospitalTitle
                ).text.clear()
            }

        findViewById<ImageButton>(R.id.btnClearMedicineName)
            .setOnClickListener {
                findViewById<EditText>(
                    R.id.inputMedicineName
                ).text.clear()
            }

        btnBack.setOnClickListener {
            finish()
        }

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

            btnTypeMedicine.setTextColor(0xFF1A1A1A.toInt())

            hospitalForm.visibility = View.VISIBLE
            medicineForm.visibility = View.GONE
        }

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

            btnTypeHospital.setTextColor(0xFF1A1A1A.toInt())

            medicineForm.visibility = View.VISIBLE
            hospitalForm.visibility = View.GONE
        }

        findViewById<LinearLayout>(R.id.btnHospitalDate)
            .setOnClickListener {

                showDatePicker { year, month, day ->

                    val selectedDate =
                        formatDate(year, month, day)

                    selectedHospitalDate = selectedDate
                    hospitalDateText.text = selectedDate
                }
            }

        findViewById<LinearLayout>(R.id.btnHospitalTime)
            .setOnClickListener {
                showTimeButtonDialog(hospitalTimeText)
            }

        findViewById<LinearLayout>(R.id.btnMedStartDate)
            .setOnClickListener {

                showDatePicker { year, month, day ->

                    val selectedDate =
                        formatDate(year, month, day)

                    selectedStartDate = selectedDate
                    medStartDateText.text = selectedDate
                }
            }

        findViewById<LinearLayout>(R.id.btnMedEndDate)
            .setOnClickListener {

                showDatePicker { year, month, day ->

                    val selectedDate =
                        formatDate(year, month, day)

                    selectedEndDate = selectedDate
                    medEndDateText.text = selectedDate
                }
            }

        addAlarmTimeRow(
            alarmTimeContainer,
            "오전 09:00",
            true
        )

        btnAddAlarmTime.setOnClickListener {

            addAlarmTimeRow(
                alarmTimeContainer,
                "오전 09:00",
                true
            )
        }

        editingDocumentId =
            intent.getStringExtra("documentId")

        editingTargetDate =
            intent.getStringExtra("targetDate")

        if (editingDocumentId != null) {

            isEditDataLoaded = false
            btnSave.isEnabled = false

            loadScheduleDataForEdit(
                editingDocumentId!!,
                alarmTimeContainer,
                btnSave
            )
        }

        btnSave.setOnClickListener {

            if (isSaving) return@setOnClickListener

            if (!isEditDataLoaded) {
                showToast("기존 일정 정보를 불러오는 중입니다.")
                return@setOnClickListener
            }

            val currentUser =
                FirebaseAuth.getInstance().currentUser

            if (currentUser == null) {
                showToast("로그인이 필요합니다.")
                return@setOnClickListener
            }

            val userId = currentUser.uid
            val db = FirebaseFirestore.getInstance()

            val scheduleData = mutableMapOf<String, Any>()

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

            } else {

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
                    showToast("복약 시작일과 종료일을 선택해 주세요.")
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

                // 화면에 표시된 시간을 수집한다.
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
                            showToast("알람 시간을 다시 확인해 주세요.")
                            return@setOnClickListener
                        }

                        activeAlarms.add(alarmTime)
                    }
                }

                val uniqueAlarms = activeAlarms.distinct()

                if (uniqueAlarms.isEmpty()) {
                    showToast("최소 한 개의 알람을 활성화해 주세요.")
                    return@setOnClickListener
                }

                scheduleData["userId"] = userId
                scheduleData["title"] = title
                scheduleData["type"] = "medicine"
                scheduleData["startDate"] = startDate
                scheduleData["endDate"] = endDate

                /*
                 * 특정 날짜에서 일정을 수정하는 경우에는
                 * 화면에 표시된 스누즈 시간을 기본 반복 알람에 저장하지 않는다.
                 *
                 * 기본 alarms와 scheduleTime은 그대로 두고,
                 * 아래 Firestore 저장 단계에서 해당 날짜의
                 * dailyAlarmOverrides만 수정한다.
                 */
                if (editingTargetDate.isNullOrBlank()) {

                    scheduleData["alarms"] = uniqueAlarms
                    scheduleData["scheduleTime"] =
                        uniqueAlarms.first()
                }
            }

            isSaving = true
            btnSave.isEnabled = false

            val collection =
                db.collection("medicationsSchedules")

            val documentId = editingDocumentId

            if (documentId != null) {

                val docRef =
                    collection.document(documentId)

                docRef.get()
                    .addOnSuccessListener { oldDocument ->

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
                            showToast("수정할 일정을 찾을 수 없습니다.")

                            return@addOnSuccessListener
                        }

                        if (
                            oldDocument.getString("userId") != userId
                        ) {

                            resetSaveButton(btnSave)
                            showToast("일정을 수정할 권한이 없습니다.")

                            return@addOnSuccessListener
                        }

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
                                    oldDocument.getString("scheduleTime")
                                )

                            } else {
                                emptyList()
                            }

                        val isDateSpecificMedicineEdit =
                            !editingTargetDate.isNullOrBlank() &&
                                    oldType == "medicine" &&
                                    scheduleData["type"] == "medicine"

                        if (isDateSpecificMedicineEdit) {

                            /*
                             * 기존 dailyAlarmOverrides 전체를 읽고 복사한다.
                             * 다른 날짜의 스누즈 기록은 그대로 보존한다.
                             */
                            val savedOverrides =
                                oldDocument.get("dailyAlarmOverrides")
                                        as? Map<*, *>

                            val updatedOverrides =
                                mutableMapOf<String, Any>()

                            savedOverrides?.forEach { (dateKey, value) ->

                                val date = dateKey as? String
                                    ?: return@forEach

                                val dateOverrides =
                                    value as? Map<*, *>
                                        ?: return@forEach

                                val copiedDateOverrides =
                                    mutableMapOf<String, String>()

                                dateOverrides.forEach {
                                        (originalTime, changedTime) ->

                                    val original =
                                        originalTime as? String
                                            ?: return@forEach

                                    val changed =
                                        changedTime as? String
                                            ?: return@forEach

                                    copiedDateOverrides[original] = changed
                                }

                                updatedOverrides[date] =
                                    copiedDateOverrides
                            }

                            val targetDate = editingTargetDate!!

                            val targetOverrides =
                                (
                                        updatedOverrides[targetDate]
                                                as? MutableMap<String, String>
                                        ) ?: mutableMapOf()

                            /*
                             * 각 행은 다음 두 값을 따로 보관한다.
                             *
                             * timeText.tag : 원래 반복 알람 시간
                             * alarmRow.tag : 수정 화면을 열었을 때 표시된 시간
                             *
                             * 따라서 사용자가 시간을 직접 바꾼 경우에만
                             * 해당 날짜의 override를 갱신할 수 있다.
                             */
                            for (i in 0 until alarmTimeContainer.childCount) {

                                val alarmRow =
                                    alarmTimeContainer.getChildAt(i)
                                            as? LinearLayout
                                        ?: continue

                                val timeText =
                                    alarmRow.getChildAt(0) as? TextView
                                        ?: continue

                                val alarmSwitch =
                                    alarmRow.getChildAt(1) as? SwitchCompat
                                        ?: continue

                                if (!alarmSwitch.isChecked) continue

                                val originalTime =
                                    timeText.tag as? String
                                        ?: continue

                                // 실제 반복 알람에 존재하는 항목만 수정한다.
                                if (!oldAlarms.contains(originalTime)) {
                                    continue
                                }

                                val initialDisplayTime =
                                    alarmRow.tag as? String
                                        ?: originalTime

                                val currentDisplayTime =
                                    timeText.text.toString().trim()

                                if (
                                    convertTo24Hour(currentDisplayTime) == null
                                ) {
                                    showToast("알람 시간을 다시 확인해 주세요.")
                                    resetSaveButton(btnSave)
                                    return@addOnSuccessListener
                                }

                                /*
                                 * 사용자가 수정 화면에서 시간을 변경한 경우에만
                                 * 날짜별 override를 변경한다.
                                 *
                                 * 원래 시간으로 되돌렸다면 override를 제거한다.
                                 * 변경하지 않았다면 기존 override를 유지한다.
                                 */
                                if (
                                    currentDisplayTime != initialDisplayTime
                                ) {

                                    if (currentDisplayTime == originalTime) {
                                        targetOverrides.remove(originalTime)
                                    } else {
                                        targetOverrides[originalTime] =
                                            currentDisplayTime
                                    }
                                }
                            }

                            if (targetOverrides.isEmpty()) {
                                updatedOverrides.remove(targetDate)
                            } else {
                                updatedOverrides[targetDate] =
                                    targetOverrides
                            }

                            scheduleData["dailyAlarmOverrides"] =
                                updatedOverrides
                        }

                        /*
                         * dailyAlarmOverrides를 제외한 일반 수정에서는
                         * 기존 방식대로 일정을 저장한다.
                         *
                         * 날짜별 수정에서는 위에서 만든 dailyAlarmOverrides만
                         * 추가로 갱신하며, alarms와 scheduleTime은 변경하지 않는다.
                         */
                        docRef.update(scheduleData)
                            .addOnSuccessListener {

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

                                if (
                                    scheduleData["type"] == "medicine"
                                ) {

                                    val alarmsToSchedule =
                                        if (isDateSpecificMedicineEdit) {
                                            oldAlarms
                                        } else {
                                            scheduleData["alarms"] as? List<String>
                                                ?: emptyList()
                                        }

                                    if (alarmsToSchedule.isNotEmpty()) {

                                        scheduleMedicationAlarms(
                                            this,
                                            documentId,
                                            scheduleData["title"] as String,
                                            scheduleData["startDate"] as String,
                                            scheduleData["endDate"] as String,
                                            alarmsToSchedule
                                        )
                                    }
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

    companion object {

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

        private const val EXTRA_ORIGINAL_SCHEDULE_DATE =
            "original_schedule_date"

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

                if (start.after(end)) return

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

                            putExtra(
                                EXTRA_ORIGINAL_SCHEDULE_DATE,
                                date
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

                        } catch (e: SecurityException) {

                            android.util.Log.e(
                                "MEDICINE_ALARM",
                                "정확한 알람 권한 오류",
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
                                    "대체 알람 예약 실패",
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

                if (start.after(end)) return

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
                        }
                    }

                    calendar.add(Calendar.DAY_OF_MONTH, 1)
                }

            } catch (e: Exception) {

                android.util.Log.e(
                    "MEDICINE_ALARM",
                    "알람 취소 실패",
                    e
                )
            }
        }
    }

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

                val latestUserId =
                    FirebaseAuth.getInstance()
                        .currentUser?.uid

                if (latestUserId != originalUserId) {
                    showToast("로그인 계정이 변경되었습니다.")
                    finish()
                    return@addOnSuccessListener
                }

                if (!document.exists()) {
                    showToast("해당 일정을 찾을 수 없습니다.")
                    finish()
                    return@addOnSuccessListener
                }

                if (
                    document.getString("userId") != originalUserId
                ) {
                    showToast("해당 일정을 수정할 권한이 없습니다.")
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

                } else if (type == "medicine") {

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

                    /*
                     * 선택한 날짜의 dailyAlarmOverrides만 조회한다.
                     * 변경 기록이 있으면 해당 날짜에 표시할 시간으로 사용한다.
                     */
                    val allOverrides =
                        document.get("dailyAlarmOverrides")
                                as? Map<*, *>

                    val overridesForTargetDate =
                        if (!editingTargetDate.isNullOrBlank()) {

                            allOverrides?.get(editingTargetDate)
                                    as? Map<*, *>
                                ?: emptyMap<Any, Any>()

                        } else {
                            emptyMap<Any, Any>()
                        }

                    if (validAlarms.isNotEmpty()) {

                        validAlarms.forEach { originalAlarmTime ->

                            val overriddenTime =
                                overridesForTargetDate[
                                    originalAlarmTime
                                ] as? String

                            val displayTime =
                                overriddenTime
                                    ?.takeIf {
                                        it.isNotBlank() &&
                                                convertTo24Hour(it) != null
                                    }
                                    ?: originalAlarmTime

                            /*
                             * originalAlarmTime은 원래 반복 알람으로 보관하고,
                             * displayTime은 현재 선택 날짜에 표시되는 시간으로 보관한다.
                             */
                            addAlarmTimeRow(
                                alarmTimeContainer,
                                displayTime,
                                true,
                                originalAlarmTime
                            )
                        }

                    } else {

                        val fallbackTime =
                            if (convertTo24Hour(scheduleTime) != null) {
                                scheduleTime
                            } else {
                                "오전 09:00"
                            }

                        addAlarmTimeRow(
                            alarmTimeContainer,
                            fallbackTime,
                            false,
                            fallbackTime
                        )
                    }

                } else {

                    showToast("알 수 없는 일정 유형입니다.")
                    finish()
                    return@addOnSuccessListener
                }

                isEditDataLoaded = true
                btnSave.isEnabled = true
            }
            .addOnFailureListener { e ->

                showToast("일정 정보를 불러오지 못했습니다.")

                android.util.Log.e(
                    "SCHEDULE_LOAD",
                    "일정 불러오기 실패",
                    e
                )

                finish()
            }
    }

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

    private fun addAlarmTimeRow(
        container: LinearLayout,
        initialTime: String,
        initiallyChecked: Boolean = true,
        originalAlarmTime: String = initialTime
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

            // 수정 화면을 처음 열었을 때의 표시 시간
            tag = initialTime
        }

        val timeText = TextView(this).apply {

            layoutParams = LinearLayout.LayoutParams(
                0,
                44.dp(),
                1f
            )

            text = initialTime

            // 원래 반복 알람 시간을 별도로 보관한다.
            tag = originalAlarmTime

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
            btnDelete
        )

        container.addView(alarmRow)
    }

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

            val backgroundColor =
                if (type == "delete") {
                    0xFFFFEEEE.toInt()
                } else {
                    0xFFEAF0FA.toInt()
                }

            setTextColor(
                if (type == "delete") {
                    0xFFD65B65.toInt()
                } else {
                    0xFF405A83.toInt()
                }
            )

            background = GradientDrawable().apply {
                setColor(backgroundColor)
                cornerRadius = 14.dp().toFloat()
            }

            isClickable = true
            isFocusable = true
        }
    }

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

    private fun Int.dp(): Int {

        return (
                this * resources.displayMetrics.density
                ).toInt()
    }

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

        fun updateAmPm() {

            if (isAm) {

                btnAm.setBackgroundColor(0xFFD0E1FD.toInt())
                btnAm.setTextColor(0xFF1E2A5E.toInt())

                btnPm.setBackgroundColor(0x00000000)
                btnPm.setTextColor(0xFF49454F.toInt())

            } else {

                btnPm.setBackgroundColor(0xFFD0E1FD.toInt())
                btnPm.setTextColor(0xFF1E2A5E.toInt())

                btnAm.setBackgroundColor(0x00000000)
                btnAm.setTextColor(0xFF49454F.toInt())
            }
        }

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

        btnAm.setOnClickListener {
            isAm = true
            updateAmPm()
        }

        btnPm.setOnClickListener {
            isAm = false
            updateAmPm()
        }

        etHour.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) updateInputFocus(etHour)
        }

        etMinute.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) updateInputFocus(etMinute)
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

            val newTime = String.format(
                Locale.KOREA,
                "%s %02d:%02d",
                amPm,
                hour,
                minute
            )

            // 선택한 시간은 현재 행의 표시 시간만 변경한다.
            // 원래 반복 알람 시간(tag)은 유지된다.
            timeTextView.text = newTime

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