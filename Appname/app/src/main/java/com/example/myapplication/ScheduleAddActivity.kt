package com.example.myapplication

import android.app.AlarmManager
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Calendar
import java.util.Collections
import java.util.Locale

class ScheduleAddActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth

    private lateinit var btnTypeHospital: TextView
    private lateinit var btnTypeMedicine: TextView
    private lateinit var hospitalForm: LinearLayout
    private lateinit var medicineForm: LinearLayout

    private lateinit var hospitalDateText: TextView
    private lateinit var hospitalTimeText: TextView
    private lateinit var medStartDateText: TextView
    private lateinit var medEndDateText: TextView
    private lateinit var alarmTimeContainer: LinearLayout

    private var selectedType = "hospital"
    private val alarmTimeList = mutableListOf("오전 09:00")

    private var editingDocumentId: String? = null

    private lateinit var inputHospitalTitle: EditText
    private lateinit var inputMedicineName: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_schedule_add)

        auth = FirebaseAuth.getInstance()

        window.statusBarColor = Color.parseColor("#3D4B8C")

        if (auth.currentUser == null) {
            moveToLogin()
            return
        }

        checkExactAlarmPermission()

        btnTypeHospital = findViewById(R.id.btnTypeHospital)
        btnTypeMedicine = findViewById(R.id.btnTypeMedicine)
        hospitalForm = findViewById(R.id.hospitalForm)
        medicineForm = findViewById(R.id.medicineForm)

        hospitalDateText = findViewById(R.id.hospitalDateText)
        hospitalTimeText = findViewById(R.id.hospitalTimeText)
        medStartDateText = findViewById(R.id.medStartDateText)
        medEndDateText = findViewById(R.id.medEndDateText)
        alarmTimeContainer = findViewById(R.id.alarmTimeContainer)

        inputHospitalTitle = findViewById(R.id.inputHospitalTitle)
        inputMedicineName = findViewById(R.id.inputMedicineName)

        editingDocumentId = intent.getStringExtra("documentId")

        if (editingDocumentId != null) {
            loadScheduleDataForEdit(editingDocumentId!!)
        }

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            finish()
        }

        btnTypeHospital.setOnClickListener {
            switchType("hospital")
        }

        btnTypeMedicine.setOnClickListener {
            switchType("medicine")
        }

        findViewById<ImageButton>(R.id.btnClearHospitalTitle).setOnClickListener {
            inputHospitalTitle.text.clear()
        }

        findViewById<ImageButton>(R.id.btnClearMedicineName).setOnClickListener {
            inputMedicineName.text.clear()
        }

        findViewById<LinearLayout>(R.id.btnHospitalDate).setOnClickListener {
            showDatePicker(hospitalDateText)
        }

        findViewById<LinearLayout>(R.id.btnHospitalTime).setOnClickListener {
            val currentTime =
                hospitalTimeText.text.toString().ifEmpty { "오전 09:00" }

            showCustomTimePickerDialog(currentTime) { formattedTime ->
                hospitalTimeText.text = formattedTime
            }
        }

        findViewById<LinearLayout>(R.id.btnMedStartDate).setOnClickListener {
            showDatePicker(medStartDateText)
        }

        findViewById<LinearLayout>(R.id.btnMedEndDate).setOnClickListener {
            showDatePicker(medEndDateText)
        }

        findViewById<TextView>(R.id.btnAddAlarmTime).setOnClickListener {
            showCustomTimePickerDialog("오전 09:00") { formattedTime ->
                alarmTimeList.add(formattedTime)
                renderAlarmTimes()
            }
        }

        findViewById<Button>(R.id.btnSave).setOnClickListener {

            // 저장 버튼을 누른 시점의 로그인 계정 확인
            val currentUser = auth.currentUser

            if (currentUser == null) {
                moveToLogin()
                return@setOnClickListener
            }

            val userId = currentUser.uid

            val title = if (selectedType == "hospital") {
                inputHospitalTitle.text.toString().ifEmpty { "병원 내원" }
            } else {
                inputMedicineName.text.toString().ifEmpty { "약 이름" }
            }

            val startDate = if (selectedType == "hospital") {
                hospitalDateText.text.toString()
            } else {
                medStartDateText.text.toString()
            }

            val endDateRaw = medEndDateText.text.toString()

            val endDate = if (
                selectedType == "hospital" || endDateRaw.isEmpty()
            ) {
                startDate
            } else {
                endDateRaw
            }

            val alarmsToSave = if (selectedType == "hospital") {
                val hTime = hospitalTimeText.text.toString()

                if (hTime == "시간 선택" || hTime.isEmpty()) {
                    listOf("오전 09:00")
                } else {
                    listOf(hTime)
                }
            } else {
                if (alarmTimeList.isEmpty()) {
                    listOf("오전 09:00")
                } else {
                    alarmTimeList.toList()
                }
            }

            val db = FirebaseFirestore.getInstance()

            // 기존 일정 수정
            if (editingDocumentId != null) {

                val docId = editingDocumentId!!

                val docRef = db.collection("medicationsSchedules")
                    .document(docId)

                docRef.get()
                    .addOnSuccessListener { document ->

                        // 비동기 작업 중 계정이 바뀌었는지 확인
                        if (!isSameUser(userId)) {
                            handleAccountChanged()
                            return@addOnSuccessListener
                        }

                        if (!document.exists()) {
                            Toast.makeText(
                                this,
                                "수정할 일정을 찾을 수 없습니다.",
                                Toast.LENGTH_SHORT
                            ).show()
                            return@addOnSuccessListener
                        }

                        // 문서의 소유자 확인
                        if (document.getString("userId") != userId) {
                            Toast.makeText(
                                this,
                                "수정 권한이 없거나 기존 일정의 사용자 정보가 없습니다.",
                                Toast.LENGTH_LONG
                            ).show()
                            return@addOnSuccessListener
                        }

                        val updateData = mutableMapOf<String, Any>(
                            "title" to title,
                            "type" to selectedType,
                            "startDate" to startDate,
                            "endDate" to endDate,
                            "alarms" to alarmsToSave
                        )

                        if (selectedType == "medicine") {
                            for (alarmTime in alarmsToSave) {
                                val statusKey =
                                    "status_${alarmTime.replace(":", "_").replace(" ", "_")}"

                                updateData[statusKey] = "EXPECTED"
                            }
                        }

                        // 업데이트 직전에도 계정 확인
                        if (!isSameUser(userId)) {
                            handleAccountChanged()
                            return@addOnSuccessListener
                        }

                        docRef.update(updateData)
                            .addOnSuccessListener {

                                if (!isSameUser(userId)) {
                                    handleAccountChanged()
                                    return@addOnSuccessListener
                                }

                                registerAlarmsForSchedule(
                                    startDate,
                                    endDate,
                                    alarmsToSave,
                                    title,
                                    selectedType,
                                    docId
                                )

                                navigateToRegisteredScreen(
                                    selectedType,
                                    title,
                                    startDate,
                                    endDate
                                )
                            }
                            .addOnFailureListener { e ->
                                e.printStackTrace()

                                Toast.makeText(
                                    this,
                                    "일정 수정에 실패했습니다.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                    }
                    .addOnFailureListener { e ->
                        e.printStackTrace()

                        Toast.makeText(
                            this,
                            "일정 정보를 확인하지 못했습니다.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

            } else {

                // 현재 로그인한 사용자의 일정만 조회
                db.collection("medicationsSchedules")
                    .whereEqualTo("userId", userId)
                    .get()
                    .addOnSuccessListener { querySnapshot ->

                        if (!isSameUser(userId)) {
                            handleAccountChanged()
                            return@addOnSuccessListener
                        }

                        // 현재 사용자 소유의 동일한 제목·유형 일정만 찾기
                        val existingDoc = querySnapshot.documents.firstOrNull {
                            it.getString("userId") == userId &&
                                    it.getString("title") == title &&
                                    it.getString("type") == selectedType
                        }

                        if (existingDoc != null) {

                            val docId = existingDoc.id

                            // 기존 문서의 소유자 재확인
                            if (existingDoc.getString("userId") != userId) {
                                Toast.makeText(
                                    this,
                                    "해당 일정을 수정할 권한이 없습니다.",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@addOnSuccessListener
                            }

                            val existingAlarms =
                                existingDoc.get("alarms") as? List<String>
                                    ?: listOf()

                            val mergedAlarms =
                                (existingAlarms + alarmsToSave).distinct()

                            val updateData = mutableMapOf<String, Any>(
                                "alarms" to mergedAlarms,
                                "startDate" to startDate,
                                "endDate" to endDate
                            )

                            if (selectedType == "medicine") {
                                for (alarmTime in mergedAlarms) {
                                    val statusKey =
                                        "status_${alarmTime.replace(":", "_").replace(" ", "_")}"

                                    updateData[statusKey] = "EXPECTED"
                                }
                            }

                            if (!isSameUser(userId)) {
                                handleAccountChanged()
                                return@addOnSuccessListener
                            }

                            db.collection("medicationsSchedules")
                                .document(docId)
                                .update(updateData)
                                .addOnSuccessListener {

                                    if (!isSameUser(userId)) {
                                        handleAccountChanged()
                                        return@addOnSuccessListener
                                    }

                                    registerAlarmsForSchedule(
                                        startDate,
                                        endDate,
                                        mergedAlarms,
                                        title,
                                        selectedType,
                                        docId
                                    )

                                    navigateToRegisteredScreen(
                                        selectedType,
                                        title,
                                        startDate,
                                        endDate
                                    )
                                }
                                .addOnFailureListener { e ->
                                    e.printStackTrace()

                                    Toast.makeText(
                                        this,
                                        "일정 저장에 실패했습니다.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }

                        } else {

                            // 새로운 일정 생성
                            val scheduleData = hashMapOf<String, Any>(
                                "userId" to userId,
                                "title" to title,
                                "type" to selectedType,
                                "startDate" to startDate,
                                "endDate" to endDate,
                                "alarms" to alarmsToSave,
                                "timestamp" to FieldValue.serverTimestamp()
                            )

                            if (selectedType == "medicine") {
                                for (alarmTime in alarmsToSave) {
                                    val statusKey =
                                        "status_${alarmTime.replace(":", "_").replace(" ", "_")}"

                                    scheduleData[statusKey] = "EXPECTED"
                                }
                            }

                            if (!isSameUser(userId)) {
                                handleAccountChanged()
                                return@addOnSuccessListener
                            }

                            db.collection("medicationsSchedules")
                                .add(scheduleData)
                                .addOnSuccessListener { docRef ->

                                    if (!isSameUser(userId)) {
                                        handleAccountChanged()
                                        return@addOnSuccessListener
                                    }

                                    registerAlarmsForSchedule(
                                        startDate,
                                        endDate,
                                        alarmsToSave,
                                        title,
                                        selectedType,
                                        docRef.id
                                    )

                                    navigateToRegisteredScreen(
                                        selectedType,
                                        title,
                                        startDate,
                                        endDate
                                    )
                                }
                                .addOnFailureListener { e ->
                                    e.printStackTrace()

                                    Toast.makeText(
                                        this,
                                        "일정 등록에 실패했습니다.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                        }
                    }
                    .addOnFailureListener { e ->
                        e.printStackTrace()

                        Toast.makeText(
                            this,
                            "기존 일정을 확인하지 못했습니다.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
            }
        }

        renderAlarmTimes()
    }

    // 현재 로그인 계정이 처음 작업을 시작했을 때의 계정과 같은지 확인
    private fun isSameUser(userId: String): Boolean {
        return auth.currentUser?.uid == userId
    }

    // 작업 중 로그아웃되었거나 계정이 바뀐 경우 로그인 화면으로 이동
    private fun handleAccountChanged() {
        Toast.makeText(
            this,
            "로그인 계정이 변경되었습니다. 다시 로그인해 주세요.",
            Toast.LENGTH_SHORT
        ).show()

        moveToLogin()
    }

    private fun moveToLogin() {
        val intent = Intent(this, LoginActivity::class.java).apply {
            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }

    private fun checkExactAlarmPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

            val alarmManager =
                getSystemService(Context.ALARM_SERVICE) as AlarmManager

            if (!alarmManager.canScheduleExactAlarms()) {

                AlertDialog.Builder(this)
                    .setTitle("복약 알림 권한 안내")
                    .setMessage(
                        "약 먹을 시간에 맞춰 정확하게 알려드리기 위해 권한 허용이 필요합니다.\n\n" +
                                "[설정하러 가기]를 누르신 후 화면에서 스위치를 열어 허용해 주세요."
                    )
                    .setPositiveButton("설정하러 가기") { _, _ ->

                        try {
                            val intent = Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM
                            ).apply {
                                data = android.net.Uri.parse("package:$packageName")
                            }

                            startActivity(intent)

                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                    .setNegativeButton("취소", null)
                    .show()
            }
        }
    }

    private fun navigateToRegisteredScreen(
        type: String,
        title: String,
        startDate: String,
        endDate: String
    ) {
        val intent = Intent(
            this,
            ScheduleRegisteredActivity::class.java
        ).apply {
            putExtra("scheduleType", type)
            putExtra("title", title)
            putExtra("startDate", startDate)
            putExtra("endDate", endDate)
        }

        startActivity(intent)
        finish()
    }

    private fun registerAlarmsForSchedule(
        startDateStr: String,
        endDateStr: String,
        alarms: List<String>,
        title: String,
        type: String,
        docId: String
    ) {
        try {
            val startParts = startDateStr.split("-").map { it.trim() }
            val endParts = endDateStr.split("-").map { it.trim() }

            if (startParts.size >= 3 && endParts.size >= 3) {

                val startCal = Calendar.getInstance().apply {
                    set(
                        startParts[0].toInt(),
                        startParts[1].toInt() - 1,
                        startParts[2].toInt(),
                        0,
                        0,
                        0
                    )

                    set(Calendar.MILLISECOND, 0)
                }

                val endCal = Calendar.getInstance().apply {
                    set(
                        endParts[0].toInt(),
                        endParts[1].toInt() - 1,
                        endParts[2].toInt(),
                        0,
                        0,
                        0
                    )

                    set(Calendar.MILLISECOND, 0)
                }

                var dayCount = 0

                while (!startCal.after(endCal)) {

                    val y = startCal.get(Calendar.YEAR)
                    val m = startCal.get(Calendar.MONTH) + 1
                    val d = startCal.get(Calendar.DAY_OF_MONTH)

                    for ((timeIndex, timeStr) in alarms.withIndex()) {

                        val requestCode =
                            (docId.hashCode() and 0xfffffff) +
                                    (dayCount * 1000) +
                                    (timeIndex * 10)

                        scheduleSingleAlarm(
                            y,
                            m,
                            d,
                            timeStr,
                            title,
                            type,
                            docId,
                            requestCode
                        )
                    }

                    startCal.add(Calendar.DATE, 1)
                    dayCount++
                }
            }

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun scheduleSingleAlarm(
        year: Int,
        month: Int,
        day: Int,
        timeStr: String,
        title: String,
        type: String,
        docId: String,
        requestCode: Int
    ) {
        val alarmManager =
            getSystemService(Context.ALARM_SERVICE) as AlarmManager

        try {
            val parts = timeStr.trim().split(" ")

            if (parts.size < 2) return

            val amPm = parts[0]
            val timeSubParts = parts[1].split(":")

            var hour = timeSubParts[0].toInt()
            val minute = timeSubParts[1].toInt()

            if (amPm.contains("오후") && hour < 12) {
                hour += 12
            } else if (amPm.contains("오전") && hour == 12) {
                hour = 0
            }

            val calendar = Calendar.getInstance().apply {
                set(year, month - 1, day, hour, minute, 0)
                set(Calendar.MILLISECOND, 0)
            }

            val now = System.currentTimeMillis()

            Log.d(
                "ALARM_SET_DEBUG",
                "설정 시각: ${calendar.time}, 현재 시각: ${Calendar.getInstance().time}"
            )

            if (calendar.timeInMillis > now) {

                val intent = Intent(
                    this,
                    AlarmReceiver::class.java
                ).apply {
                    action = AlarmReceiver.ACTION_ALARM

                    putExtra("medicine_name", title)
                    putExtra("medicine_time", timeStr)
                    putExtra("medicine_type", type)
                    putExtra("group_id", docId)
                    putExtra("document_id", docId)
                    putExtra("notification_id", requestCode)
                    putExtra("schedule_year", year)
                    putExtra("schedule_month", month)
                    putExtra("schedule_day", day)
                }

                val pendingIntent = PendingIntent.getBroadcast(
                    this,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or
                            PendingIntent.FLAG_IMMUTABLE
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

                    if (alarmManager.canScheduleExactAlarms()) {

                        alarmManager.setExactAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            calendar.timeInMillis,
                            pendingIntent
                        )

                    } else {

                        alarmManager.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            calendar.timeInMillis,
                            pendingIntent
                        )
                    }

                } else {

                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        calendar.timeInMillis,
                        pendingIntent
                    )
                }

            } else {

                Log.w(
                    "ALARM_SET_DEBUG",
                    "지나간 시간이므로 알람이 예약되지 않았습니다: $timeStr"
                )
            }

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // 기존 일정 불러오기
    private fun loadScheduleDataForEdit(docId: String) {

        val userId = auth.currentUser?.uid

        if (userId == null) {
            moveToLogin()
            return
        }

        val db = FirebaseFirestore.getInstance()

        db.collection("medicationsSchedules")
            .document(docId)
            .get()
            .addOnSuccessListener { document ->

                if (!isSameUser(userId)) {
                    handleAccountChanged()
                    return@addOnSuccessListener
                }

                if (document.exists()) {

                    if (document.getString("userId") != userId) {

                        Toast.makeText(
                            this,
                            "이 일정을 수정할 권한이 없습니다.",
                            Toast.LENGTH_SHORT
                        ).show()

                        finish()
                        return@addOnSuccessListener
                    }

                    val type =
                        document.getString("type") ?: "hospital"

                    val title =
                        document.getString("title") ?: ""

                    val startDate =
                        document.getString("startDate") ?: ""

                    val endDate =
                        document.getString("endDate") ?: ""

                    val alarms =
                        document.get("alarms") as? List<String>
                            ?: listOf()

                    switchType(type)

                    if (type == "hospital") {

                        inputHospitalTitle.setText(title)
                        hospitalDateText.text = startDate

                        if (alarms.isNotEmpty()) {
                            hospitalTimeText.text = alarms[0]
                        }

                    } else {

                        inputMedicineName.setText(title)
                        medStartDateText.text = startDate
                        medEndDateText.text = endDate

                        alarmTimeList.clear()
                        alarmTimeList.addAll(alarms)

                        renderAlarmTimes()
                    }

                } else {

                    Toast.makeText(
                        this,
                        "일정을 찾을 수 없습니다.",
                        Toast.LENGTH_SHORT
                    ).show()

                    finish()
                }
            }
            .addOnFailureListener { e ->

                e.printStackTrace()

                Toast.makeText(
                    this,
                    "일정 정보를 불러오지 못했습니다.",
                    Toast.LENGTH_SHORT
                ).show()

                finish()
            }
    }

    private fun switchType(type: String) {

        selectedType = type

        if (type == "hospital") {

            btnTypeHospital.background =
                ContextCompat.getDrawable(
                    this,
                    R.drawable.toggle_selected_bg
                )

            btnTypeHospital.setTextColor(Color.WHITE)

            btnTypeMedicine.background =
                ContextCompat.getDrawable(
                    this,
                    R.drawable.rounded_white_box
                )

            btnTypeMedicine.setTextColor(
                Color.parseColor("#1A1A1A")
            )

            hospitalForm.visibility = View.VISIBLE
            medicineForm.visibility = View.GONE

        } else {

            btnTypeMedicine.background =
                ContextCompat.getDrawable(
                    this,
                    R.drawable.toggle_selected_bg
                )

            btnTypeMedicine.setTextColor(Color.WHITE)

            btnTypeHospital.background =
                ContextCompat.getDrawable(
                    this,
                    R.drawable.rounded_white_box
                )

            btnTypeHospital.setTextColor(
                Color.parseColor("#1A1A1A")
            )

            medicineForm.visibility = View.VISIBLE
            hospitalForm.visibility = View.GONE
        }
    }

    private fun showDatePicker(targetText: TextView) {

        val calendar = Calendar.getInstance()

        DatePickerDialog(
            this,
            { _, year, month, day ->

                targetText.text = String.format(
                    Locale.KOREA,
                    "%04d-%02d-%02d",
                    year,
                    month + 1,
                    day
                )

            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun showCustomTimePickerDialog(
        initialTime: String = "오전 09:00",
        onTimeSelected: (String) -> Unit
    ) {

        val dialogView = LayoutInflater.from(this)
            .inflate(R.layout.dialog_time_picker, null)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawable(
            ColorDrawable(Color.TRANSPARENT)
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

        val btnOk =
            dialogView.findViewById<TextView>(R.id.btnConfirm)

        var isAm = true

        try {
            val parts = initialTime.trim().split(" ")

            if (parts.size >= 2) {

                isAm = parts[0].contains("오전")

                val hm = parts[1].split(":")

                if (hm.size >= 2) {
                    etHour.setText(hm[0])
                    etMinute.setText(hm[1])
                }
            }

        } catch (e: Exception) {

            etHour.setText("09")
            etMinute.setText("00")
        }

        val updateAmPmUI = {

            if (isAm) {

                btnAm.setBackgroundColor(
                    Color.parseColor("#D0E1FD")
                )

                btnAm.setTextColor(
                    Color.parseColor("#1E2A5E")
                )

                btnPm.setBackgroundColor(Color.TRANSPARENT)

                btnPm.setTextColor(
                    Color.parseColor("#49454F")
                )

            } else {

                btnPm.setBackgroundColor(
                    Color.parseColor("#D0E1FD")
                )

                btnPm.setTextColor(
                    Color.parseColor("#1E2A5E")
                )

                btnAm.setBackgroundColor(Color.TRANSPARENT)

                btnAm.setTextColor(
                    Color.parseColor("#49454F")
                )
            }
        }

        updateAmPmUI()

        btnAm.setOnClickListener {
            isAm = true
            updateAmPmUI()
        }

        btnPm.setOnClickListener {
            isAm = false
            updateAmPmUI()
        }

        etHour.setOnFocusChangeListener { _, hasFocus ->

            if (hasFocus) {

                etHour.setBackgroundColor(
                    Color.parseColor("#D0E1FD")
                )

                etMinute.setBackgroundColor(
                    Color.parseColor("#F0F0F0")
                )
            }
        }

        etMinute.setOnFocusChangeListener { _, hasFocus ->

            if (hasFocus) {

                etMinute.setBackgroundColor(
                    Color.parseColor("#D0E1FD")
                )

                etHour.setBackgroundColor(
                    Color.parseColor("#F0F0F0")
                )
            }
        }

        btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        btnOk.setOnClickListener {

            val period = if (isAm) "오전" else "오후"

            val rawHour =
                etHour.text.toString().toIntOrNull() ?: 9

            val rawMinute =
                etMinute.text.toString().toIntOrNull() ?: 0

            val hourStr = String.format(
                Locale.KOREA,
                "%02d",
                rawHour
            )

            val minuteStr = String.format(
                Locale.KOREA,
                "%02d",
                rawMinute
            )

            val formatted = "$period $hourStr:$minuteStr"

            onTimeSelected(formatted)

            dialog.dismiss()
        }

        dialog.show()
    }

    private fun renderAlarmTimes() {

        alarmTimeContainer.removeAllViews()

        for (i in alarmTimeList.indices) {

            val time = alarmTimeList[i]

            val rowView = LayoutInflater.from(this)
                .inflate(
                    R.layout.item_alarm_time_row,
                    alarmTimeContainer,
                    false
                )

            val timeText =
                rowView.findViewById<TextView>(R.id.timeText)

            val alarmSwitch =
                rowView.findViewById<Switch>(R.id.alarmSwitch)

            val btnUp =
                rowView.findViewById<ImageView>(R.id.btnUp)

            val btnDown =
                rowView.findViewById<ImageView>(R.id.btnDown)

            val btnDelete =
                rowView.findViewById<ImageView>(R.id.btnDelete)

            timeText.text = time
            alarmSwitch.isChecked = true

            timeText.setOnClickListener {

                showCustomTimePickerDialog(time) { newFormattedTime ->

                    alarmTimeList[i] = newFormattedTime

                    renderAlarmTimes()
                }
            }

            btnDelete.setOnClickListener {

                alarmTimeList.removeAt(i)

                renderAlarmTimes()
            }

            btnUp.setOnClickListener {

                if (i > 0) {

                    Collections.swap(
                        alarmTimeList,
                        i,
                        i - 1
                    )

                    renderAlarmTimes()
                }
            }

            btnDown.setOnClickListener {

                if (i < alarmTimeList.size - 1) {

                    Collections.swap(
                        alarmTimeList,
                        i,
                        i + 1
                    )

                    renderAlarmTimes()
                }
            }

            alarmTimeContainer.addView(rowView)
        }
    }
}