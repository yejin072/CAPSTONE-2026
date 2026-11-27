package com.example.myapplication

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID

class AlarmSettingActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MEDICINES_JSON = "ocrMedicinesJson"
    }

    private lateinit var medicineList: List<Medicine>
    private lateinit var groupList: List<AlarmMedicineGroup>
    private lateinit var loadingOverlay: View
    private var isSaving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm_setting)
        loadingOverlay = findViewById(R.id.durLoadingOverlay)
        window.statusBarColor = Color.parseColor("#3D4B8C")

        val type = object : TypeToken<List<Medicine>>() {}.type
        medicineList = runCatching {
            Gson().fromJson<List<Medicine>>(intent.getStringExtra(EXTRA_MEDICINES_JSON), type)
        }.getOrNull().orEmpty()
        if (medicineList.isEmpty()) {
            Toast.makeText(this, "약 정보를 불러오지 못했습니다.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        groupList = medicineList.map { medicine ->
            AlarmMedicineGroup(
                documentId = UUID.randomUUID().toString(),
                name = medicine.name,
                frequency = medicine.frequency,
                times = medicine.doseTimes.map(::toDisplayTime).toMutableList()
            )
        }

        val recyclerView = findViewById<RecyclerView>(R.id.recyclerAlarmGroups)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = AlarmMedicineGroupAdapter(groupList)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        val btnRegisterAlarm = findViewById<Button>(R.id.btnRegisterAlarm)
        btnRegisterAlarm.setOnClickListener { saveAlarmSelection(btnRegisterAlarm) }
    }

    /**
     * Check the signed-in user's existing medicine schedules before saving
     * the newly recognized medicines. Only fields needed for DUR comparison
     * are sent to Flask. The UID comes from Firebase Auth, not the request body.
     */
    private fun saveAlarmSelection(button: Button) {
        if (isSaving) return

        val userId = FirebaseAuth.getInstance().currentUser?.uid
        if (userId.isNullOrBlank()) {
            Toast.makeText(this, "로그인이 필요합니다.", Toast.LENGTH_SHORT).show()
            return
        }

        isSaving = true
        showLoadingOverlay(button)

        FirebaseFirestore.getInstance()
            .collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->
                if (FirebaseAuth.getInstance().currentUser?.uid != userId) {
                    resetSavingState(button)
                    Toast.makeText(
                        this,
                        "로그인 계정이 변경되어 DUR 검사를 중단했습니다.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@addOnSuccessListener
                }

                // Firestore Security Rules must also enforce document ownership.
                val currentMedicines = documents.documents.mapNotNull { document ->
                    val documentUserId = document.getString("userId")
                    val scheduleType = document.getString("type")

                    if (documentUserId != userId || scheduleType != "medicine") {
                        return@mapNotNull null
                    }

                    mapOf(
                        "type" to "medicine",
                        "medicineCode" to fieldAsString(document.get("medicineCode")),
                        "title" to fieldAsString(document.get("title")),
                        "startDate" to fieldAsString(document.get("startDate")),
                        "endDate" to fieldAsString(document.get("endDate"))
                    )
                }

                requestDurCheck(button, userId, currentMedicines)
            }
            .addOnFailureListener { error ->
                showDurCheckFailureDialog(
                    button,
                    userId,
                    "기존 복용약 목록을 Firestore에서 불러오지 못했습니다. " +
                            (error.localizedMessage ?: "네트워크와 로그인 상태를 확인해 주세요.")
                )
            }
    }

    private fun requestDurCheck(
        button: Button,
        userId: String,
        currentMedicines: List<Map<String, String>>
    ) {
        lifecycleScope.launch {
            try {
                if (FirebaseAuth.getInstance().currentUser?.uid != userId) {
                    resetSavingState(button)
                    Toast.makeText(
                        this@AlarmSettingActivity,
                        "로그인 계정이 변경되어 DUR 검사를 중단했습니다.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }

                val newMedicines = medicineList.map { medicine ->
                    mapOf(
                        "약품코드" to medicine.code,
                        "약품명" to medicine.name,
                        "복용시작일" to medicine.startDate,
                        "복용종료일" to medicine.endDate
                    )
                }

                val requestJson = Gson().toJson(
                    mapOf(
                        "new_medicines" to newMedicines,
                        "current_medicines" to currentMedicines
                    )
                )
                val requestBody = requestJson.toRequestBody(
                    "application/json; charset=utf-8".toMediaType()
                )

                val response = DurApiClient.checkDur(requestBody)

                if (FirebaseAuth.getInstance().currentUser?.uid != userId) {
                    resetSavingState(button)
                    Toast.makeText(
                        this@AlarmSettingActivity,
                        "로그인 계정이 변경되어 저장을 중단했습니다.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }

                if (!response.isSuccessful) {
                    val serverMessage = response.errorBody()?.string()
                        ?.let(::extractApiError)
                    val reason = when (response.code()) {
                        401 -> "로그인 인증이 만료되었거나 유효하지 않습니다. 다시 로그인해 주세요."
                        503 -> "DUR 또는 로그인 인증 서버를 일시적으로 사용할 수 없습니다."
                        else -> serverMessage
                            ?: "DUR 서버가 요청을 처리하지 못했습니다. (HTTP ${response.code()})"
                    }
                    showDurCheckFailureDialog(button, userId, reason)
                    return@launch
                }

                val responseJson = response.body()?.string()
                if (responseJson.isNullOrBlank()) {
                    showDurCheckFailureDialog(
                        button,
                        userId,
                        "DUR 서버에서 빈 응답을 받았습니다."
                    )
                    return@launch
                }

                val aiExplanation = try {
                    extractGeneratedAiExplanation(responseJson)
                } catch (error: Exception) {
                    null
                }

                hideLoadingOverlay()
                if (aiExplanation != null) {
                    showAiGuideDialog(button, userId, aiExplanation)
                } else {
                    val resultMessage = try {
                        formatDurResult(responseJson)
                    } catch (error: Exception) {
                        showDurCheckFailureDialog(
                            button,
                            userId,
                            "DUR 응답 형식을 읽지 못했습니다. 조회 결과를 확인할 수 없습니다."
                        )
                        return@launch
                    }
                    showDurResultDialog(button, userId, resultMessage)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showDurCheckFailureDialog(
                    button,
                    userId,
                    error.localizedMessage ?: "DUR 조회 중 네트워크 오류가 발생했습니다."
                )
            }
        }
    }

    private fun extractGeneratedAiExplanation(responseJson: String): String? {
        val root = JsonParser.parseString(responseJson).asJsonObject
        val aiExplanation = root.readObject("ai_explanation") ?: return null
        if (aiExplanation.readString("status") != "generated") return null

        return aiExplanation.readString("text").takeIf { it.isNotBlank() }
    }

    /**
     * Shows AI-generated guidance in a dedicated card-style dialog.
     * Saving still happens only after the user explicitly confirms.
     */
    private fun showAiGuideDialog(
        button: Button,
        userId: String,
        explanation: String
    ) {
        if (isFinishing || isDestroyed) {
            resetSavingState(button)
            return
        }

        val dialog = Dialog(this)
        val content = layoutInflater.inflate(
            R.layout.dialog_ai_medication_guide,
            null,
            false
        )
        content.findViewById<TextView>(R.id.tvAiExplanation).text = explanation.trim()

        dialog.setContentView(content)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnCancelListener {
            resetSavingState(button)
        }

        content.findViewById<Button>(R.id.btnConfirmAiGuide).setOnClickListener {
            dialog.dismiss()
            if (FirebaseAuth.getInstance().currentUser?.uid == userId) {
                button.text = "알람 저장 중..."
                saveMedicationSchedules(button, userId)
            } else {
                resetSavingState(button)
                Toast.makeText(
                    this,
                    "로그인 계정이 변경되어 저장을 중단했습니다.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        content.findViewById<TextView>(R.id.tvCancelAiGuide).setOnClickListener {
            dialog.dismiss()
            resetSavingState(button)
        }

        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val width = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun showDurResultDialog(
        button: Button,
        userId: String,
        resultMessage: String
    ) {
        AlertDialog.Builder(this)
            .setTitle("의약품 DUR 조회 결과")
            .setMessage(resultMessage)
            .setPositiveButton("확인 후 저장") { _, _ ->
                if (FirebaseAuth.getInstance().currentUser?.uid == userId) {
                    saveMedicationSchedules(button, userId)
                } else {
                    resetSavingState(button)
                    Toast.makeText(
                        this,
                        "로그인 계정이 변경되어 저장을 중단했습니다.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            .setNegativeButton("취소") { _, _ ->
                resetSavingState(button)
            }
            .setOnCancelListener {
                resetSavingState(button)
            }
            .show()
    }

    /**
     * A DUR/network failure is not a clean result. The user may retry, cancel,
     * or explicitly choose to save without a completed check.
     */
    private fun showDurCheckFailureDialog(
        button: Button,
        userId: String,
        reason: String
    ) {
        hideLoadingOverlay()
        if (isFinishing || isDestroyed) {
            resetSavingState(button)
            return
        }

        AlertDialog.Builder(this)
            .setTitle("DUR 조회를 완료하지 못했습니다")
            .setMessage(
                "$reason\n\n" +
                        "이번에는 새 약과 기존 복용약의 DUR 검사가 완료되지 않았습니다. " +
                        "검사하지 못한 상태를 안전하다는 뜻으로 보면 안 됩니다."
            )
            .setPositiveButton("다시 시도") { _, _ ->
                resetSavingState(button)
                saveAlarmSelection(button)
            }
            .setNeutralButton("검사 없이 저장") { _, _ ->
                if (FirebaseAuth.getInstance().currentUser?.uid == userId) {
                    saveMedicationSchedules(button, userId)
                } else {
                    resetSavingState(button)
                    Toast.makeText(
                        this,
                        "로그인 계정이 변경되어 저장을 중단했습니다.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            .setNegativeButton("취소") { _, _ ->
                resetSavingState(button)
            }
            .setOnCancelListener {
                resetSavingState(button)
            }
            .show()
    }

    private fun formatDurResult(responseJson: String): String {
        val root = JsonParser.parseString(responseJson).asJsonObject
        val dur = root.readObject("dur_result")
            ?: throw IllegalArgumentException("dur_result가 없습니다.")
        val summary = dur.readObject("summary")

        val lines = mutableListOf<String>()
        val newCount = summary?.readInt("new_medicine_count") ?: medicineList.size
        val currentCount = summary?.readInt("current_medicine_with_overlapping_period_count") ?: 0
        lines += "새로 등록할 약: ${newCount}개"
        lines += "복용 기간이 겹쳐 비교한 기존 약: ${currentCount}개"

        val easyInfo = root.readObject("easy_drug_info")
        val easySummary = easyInfo?.readObject("summary")
        if (easyInfo == null) {
            lines += "e약은요 정보: 응답에 포함되지 않았습니다."
        } else {
            val easyStatus = easyInfo.readString("status")
            val easyFound = easySummary?.readInt("found_count") ?: 0
            val easyRequested = easySummary?.readInt("requested_count") ?: 0
            lines += when (easyStatus) {
                "found" -> "e약은요 설명 자료: ${easyFound}/${easyRequested}개 조회"
                "partial" -> "e약은요 설명 자료: ${easyFound}/${easyRequested}개 조회 (일부 확인 필요)"
                "not_configured" -> "e약은요 설명 자료: 서버 API 키 설정 필요"
                "no_matching_information" -> "e약은요 설명 자료: 일치하는 품목 자료 없음"
                "no_valid_item_codes" -> "e약은요 설명 자료: 조회할 품목코드 없음"
                else -> "e약은요 설명 자료: 조회하지 못했습니다."
            }
            if (easyStatus != "found") {
                lines += "※ e약은요 자료가 없거나 조회되지 않은 약은 주의사항·부작용이 없다는 의미가 아닙니다."
            }
        }
        lines += ""

        val aiExplanation = root.readObject("ai_explanation")
        val aiStatus = aiExplanation?.readString("status").orEmpty()
        if (aiStatus.isNotBlank() && aiStatus != "generated") {
            val aiMessage = aiExplanation?.readString("message").orEmpty()
            lines += "AI 설명을 생성하지 못해 공식 DUR 조회 결과를 표시합니다."
            if (aiMessage.isNotBlank()) {
                lines += aiMessage
            }
            lines += ""
        }

        val singleRules = dur.readArray("single_item_rules")
        val combinationRules = dur.readArray("combination_rules")
        val sameProductEntries = dur.readArray("same_product_entries")
        val inputErrors = dur.readArray("input_errors")
        val dateWarnings = dur.readArray("date_check_warnings")

        if (singleRules.isNullOrEmpty() &&
            combinationRules.isNullOrEmpty() &&
            sameProductEntries.isNullOrEmpty()
        ) {
            lines += "조회한 품목코드에서 표시할 DUR 개별·병용 규칙을 찾지 못했습니다."
        }

        if (!singleRules.isNullOrEmpty()) {
            lines += "[새 약 자체의 DUR 주의 규칙]"
            singleRules?.forEach { element ->
                if (!element.isJsonObject) return@forEach
                val rule = element.asJsonObject
                val label = rule.readString("rule_type_label").ifBlank { "DUR 주의 규칙" }
                val medicineName = rule.readString("item_name").ifBlank { "약품명 정보 없음" }
                lines += "• $label — $medicineName"
                val ruleDetails = listOf(
                    rule.readString("type_name"),
                    rule.readString("effect_name"),
                    rule.readString("form_name")
                ).filter { it.isNotBlank() }.distinct()
                if (ruleDetails.isNotEmpty()) {
                    lines += "  분류/조건: ${ruleDetails.joinToString(" / ")}"
                }
                rule.readString("prohbt_content").takeIf { it.isNotBlank() }?.let {
                    lines += "  내용: $it"
                }
                rule.readString("remark").takeIf { it.isNotBlank() }?.let {
                    lines += "  비고: $it"
                }
            }
            lines += ""
        }

        if (!combinationRules.isNullOrEmpty()) {
            lines += "[새 약과 기존 복용약의 병용금기]"
            combinationRules?.forEach { element ->
                if (!element.isJsonObject) return@forEach
                val rule = element.asJsonObject
                val medicineA = rule.readObject("medicine_a")
                val medicineB = rule.readObject("medicine_b")
                val nameA = medicineA?.readString("item_name").orEmpty()
                    .ifBlank { "새 약" }
                val nameB = medicineB?.readString("item_name").orEmpty()
                    .ifBlank { "기존 복용약" }
                lines += "• $nameA ↔ $nameB"
                rule.readString("prohbt_content").takeIf { it.isNotBlank() }?.let {
                    lines += "  내용: $it"
                }
                rule.readString("remark").takeIf { it.isNotBlank() }?.let {
                    lines += "  비고: $it"
                }
            }
            lines += ""
        }

        if (!sameProductEntries.isNullOrEmpty()) {
            lines += "[같은 품목의 복용 기간 중복]"
            sameProductEntries?.forEach { element ->
                if (!element.isJsonObject) return@forEach
                val entry = element.asJsonObject
                val itemName = entry.readObject("new_medicine")
                    ?.readString("item_name").orEmpty()
                lines += "• ${itemName.ifBlank { "약품명 정보 없음" }}"
                entry.readString("notice").takeIf { it.isNotBlank() }?.let {
                    lines += "  $it"
                }
            }
            lines += ""
        }

        if (!dateWarnings.isNullOrEmpty()) {
            lines += "[복용 기간 확인 필요]"
            dateWarnings?.forEach { element ->
                if (!element.isJsonObject) return@forEach
                val warning = element.asJsonObject
                lines += "• ${warning.readString("new_item")} / ${warning.readString("current_item")}"
                warning.readString("reason").takeIf { it.isNotBlank() }?.let {
                    lines += "  $it"
                }
            }
            lines += ""
        }

        if (!inputErrors.isNullOrEmpty()) {
            lines += "[품목코드 또는 입력 확인 필요]"
            inputErrors?.forEach { element ->
                if (!element.isJsonObject) return@forEach
                val error = element.asJsonObject
                val itemName = error.readString("item_name")
                val reason = error.readString("reason")
                lines += "• ${itemName.ifBlank { "약품 정보" }}: ${reason.ifBlank { "DUR 조회 입력을 확인해 주세요." }}"
            }
            lines += ""
        }

        lines += "※ 이 결과는 공식 DUR 규칙 조회 결과이며 환자 상태와 처방 전체를 반영한 최종 안전 판정이 아닙니다."
        lines += "※ 조회된 규칙이 없거나 일부 품목코드가 누락되었다고 해서 안전하다는 뜻은 아닙니다."
        return lines.joinToString("\n")
    }

    private fun extractApiError(errorBody: String): String? = runCatching {
        JsonParser.parseString(errorBody)
            .asJsonObject
            .readString("error")
            .takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun showLoadingOverlay(button: Button) {
        button.text = "AI 분석 중..."
        button.isEnabled = false
        button.alpha = 0.85f
        loadingOverlay.visibility = View.VISIBLE
    }

    private fun hideLoadingOverlay() {
        if (::loadingOverlay.isInitialized) {
            loadingOverlay.visibility = View.GONE
        }
    }

    private fun resetSavingState(button: Button) {
        isSaving = false
        hideLoadingOverlay()
        if (!isFinishing && !isDestroyed) {
            button.text = "알람 등록하기"
            button.alpha = 1f
            button.isEnabled = true
        }
    }

    private fun saveMedicationSchedules(button: Button, userId: String) {
        button.text = "알람 저장 중..."
        button.isEnabled = false
        val db = FirebaseFirestore.getInstance()
        val collection = db.collection("medicationsSchedules")
        val batch = db.batch()
        val selectedTimes = groupList.map { group ->
            group.times.filter { it in group.enabledTimes }.distinct()
        }

        groupList.forEachIndexed { index, group ->
            val medicine = medicineList[index]
            val doseTimes = group.times.mapNotNull(::to24HourTime)
            val alarms = selectedTimes[index]
            val document = collection.document(group.documentId)
            batch.set(document, mapOf(
                "userId" to userId,
                "title" to medicine.name,
                "type" to "medicine",
                "startDate" to medicine.startDate,
                "endDate" to medicine.endDate,
                "alarms" to alarms,
                "scheduleTime" to alarms.firstOrNull().orEmpty(),
                "alarmEnabled" to alarms.isNotEmpty(),
                "enabledAlarmTimes" to alarms.mapNotNull(::to24HourTime),
                "medicineCode" to medicine.code,
                "dosage" to medicine.dosage,
                "frequency" to group.times.size,
                "days" to medicine.days,
                "doseTimes" to doseTimes
            ))
        }

        batch.commit()
            .addOnSuccessListener {
                if (FirebaseAuth.getInstance().currentUser?.uid != userId) {
                    resetSavingState(button)
                    Toast.makeText(this, "로그인 계정이 변경되어 저장을 중단했습니다.", Toast.LENGTH_LONG).show()
                    return@addOnSuccessListener
                }

                groupList.forEachIndexed { index, group ->
                    val alarms = selectedTimes[index]
                    if (alarms.isNotEmpty()) {
                        val medicine = medicineList[index]
                        ScheduleAddActivity.scheduleMedicationAlarms(
                            this,
                            group.documentId,
                            medicine.name,
                            medicine.startDate,
                            medicine.endDate,
                            alarms
                        )
                    }
                }

                val registeredMedicines = medicineList.mapIndexed { index, medicine ->
                    medicine.copy(
                        frequency = groupList[index].times.size,
                        doseTimes = groupList[index].times.mapNotNull(::to24HourTime)
                    )
                }
                startActivity(Intent(this, AlarmRegisteredActivity::class.java).apply {
                    putExtra(EXTRA_MEDICINES_JSON, Gson().toJson(registeredMedicines))
                })
                finish()
            }
            .addOnFailureListener { error ->
                resetSavingState(button)
                Toast.makeText(
                    this,
                    "알람 설정 저장에 실패했습니다: ${error.localizedMessage ?: "다시 시도해 주세요."}",
                    Toast.LENGTH_LONG
                ).show()
                android.util.Log.e("OCR_ALARM_SAVE", "알람 설정 저장 실패", error)
            }
    }

    private fun fieldAsString(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is Number -> value.toString()
        else -> ""
    }

    private fun toDisplayTime(time: String): String {
        val (hour, minute) = time.split(":").map(String::toInt)
        val period = if (hour < 12) "오전" else "오후"
        val hour12 = if (hour % 12 == 0) 12 else hour % 12
        return String.format("%s %d:%02d", period, hour12, minute)
    }

    private fun to24HourTime(time: String): String? {
        val match = Regex("^(오전|오후)\\s*(\\d{1,2}):(\\d{2})$").matchEntire(time)
            ?: return null
        val hour = match.groupValues[2].toIntOrNull() ?: return null
        val minute = match.groupValues[3].toIntOrNull() ?: return null
        if (hour !in 1..12 || minute !in 0..59) return null
        val hour24 = when {
            match.groupValues[1] == "오전" && hour == 12 -> 0
            match.groupValues[1] == "오후" && hour != 12 -> hour + 12
            else -> hour
        }
        return String.format("%02d:%02d", hour24, minute)
    }
}

private fun JsonObject.readString(name: String): String {
    val element = get(name) ?: return ""
    return if (element.isJsonNull) "" else runCatching { element.asString }.getOrDefault("")
}

private fun JsonObject.readInt(name: String): Int? {
    val element = get(name) ?: return null
    return if (element.isJsonNull) null else runCatching { element.asInt }.getOrNull()
}

private fun JsonObject.readObject(name: String): JsonObject? {
    val element = get(name) ?: return null
    return if (element.isJsonObject) element.asJsonObject else null
}

private fun JsonObject.readArray(name: String): JsonArray? {
    val element = get(name) ?: return null
    return if (element.isJsonArray) element.asJsonArray else null
}

private fun JsonArray?.isNullOrEmpty(): Boolean = this == null || size() == 0