
package com.example.myapplication

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SummaryResultActivity : AppCompatActivity() {

    private lateinit var detailsContainer: LinearLayout
    private lateinit var followUpCard: LinearLayout

    private var followUpDate = ""
    private var followUpTitle = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_summary_result)

        detailsContainer = findViewById(R.id.detailsContainer)
        followUpCard = findViewById(R.id.followUpCard)

        val analysisJson = intent.getStringExtra("analysis_json")

        val sentAt = intent.getLongExtra("sent_at", System.currentTimeMillis())

        findViewById<TextView>(R.id.dateText).text =
            SimpleDateFormat(
                "yyyy.MM.dd E  a h시 mm분",
                Locale.KOREAN
            ).format(Date(sentAt))

        findViewById<View>(R.id.btnBack).setOnClickListener {
            finish()
        }

        if (analysisJson.isNullOrBlank()) {
            showError("진료 분석 결과를 불러오지 못했습니다.")
            followUpCard.visibility = View.GONE
            return
        }

        try {
            val analysis = JSONObject(analysisJson)

            // 서버 내부 오류 확인
            if (analysis.has("error")) {
                showError("진료 분석 중 오류가 발생했습니다.")
                followUpCard.visibility = View.GONE
                return
            }

            // 진료 내용 표시
            addSection("주요 증상", analysis.optJSONArray("symptoms"))
            addSection("진단", analysis.optJSONArray("diagnosis"))
            addSection("처방 약물", analysis.optJSONArray("medications"))
            addSection("의사 안내", analysis.optJSONArray("doctor_instructions"))
            addSection("주의사항", analysis.optJSONArray("precautions"))

            // 다음 진료 일정 표시
            showFollowUp(analysis.optJSONObject("follow_up"))

        } catch (e: Exception) {
            showError("진료 결과를 표시하는 중 오류가 발생했습니다.")
            followUpCard.visibility = View.GONE
        }

        findViewById<Button>(R.id.btnRegisterSchedule).setOnClickListener {
            // 기존 일정 등록 화면으로 이동
            val intent = android.content.Intent(
                this,
                ScheduleRegisteredActivity::class.java
            ).apply {
                putExtra("date", followUpDate)
                putExtra("appointment_title", followUpTitle)
            }

            startActivity(intent)
        }
    }

    // 진료 항목 하나를 카드 안에 추가
    private fun addSection(title: String, items: JSONArray?) {

        if (items == null || items.length() == 0) return

        val contents = mutableListOf<String>()

        for (i in 0 until items.length()) {
            val item = items.opt(i)

            val content = when (item) {
                is JSONObject -> formatObject(item)
                is String -> item.trim()
                else -> ""
            }

            if (content.isNotBlank()) {
                contents.add(content)
            }
        }

        if (contents.isEmpty()) return

        // 항목 사이 구분선
        if (detailsContainer.childCount > 0) {
            val divider = View(this).apply {
                setBackgroundColor(0xFFEAEAEA.toInt())
            }

            val dividerParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(12)
            }

            detailsContainer.addView(divider, dividerParams)
        }

        // 항목 제목
        val titleView = TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(0xFF3D4B8C.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
        }

        detailsContainer.addView(titleView)

        // 항목 내용
        val contentView = TextView(this).apply {
            text = contents.joinToString("\n") { "• $it" }
            textSize = 14f
            setTextColor(0xFF333333.toInt())
            setLineSpacing(dp(3).toFloat(), 1f)
        }

        val contentParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(6)
        }

        detailsContainer.addView(contentView, contentParams)
    }

    // JSON 객체를 화면에 표시할 문자열로 변환
    private fun formatObject(item: JSONObject): String {

        val fields = listOf(
            "name",
            "duration",
            "description",
            "status",
            "dose",
            "frequency",
            "timing"
        )

        val values = mutableListOf<String>()

        for (field in fields) {
            if (!item.has(field) || item.isNull(field)) continue

            val value = item.optString(field).trim()

            if (value.isNotBlank()) {
                values.add(value)
            }
        }

        return values.joinToString(" · ")
    }

    // 다음 진료 일정 표시
    private fun showFollowUp(followUp: JSONObject?) {

        if (followUp == null || !followUp.optBoolean("needed", false)) {
            followUpCard.visibility = View.GONE
            return
        }

        followUpDate = getJsonString(followUp, "date")
        followUpTitle = getJsonString(followUp, "appointment_title")

        val rawExpression = getJsonString(followUp, "raw_expression")

        val reason = when {
            followUpTitle.isNotBlank() -> followUpTitle
            rawExpression.isNotBlank() -> rawExpression
            else -> "의사 권고 일정"
        }

        findViewById<TextView>(R.id.followUpReasonText).text = "• $reason"

        val displayDate = if (followUpDate.isNotBlank()) {
            formatDate(followUpDate)
        } else {
            "날짜 확인 필요"
        }

        findViewById<TextView>(R.id.recommendedDateText).text = displayDate

        followUpCard.visibility = View.VISIBLE
    }

    private fun getJsonString(json: JSONObject, key: String): String {
        if (!json.has(key) || json.isNull(key)) return ""
        return json.optString(key).trim()
    }

    // yyyy-MM-dd 형식의 날짜를 yyyy.MM.dd로 표시
    private fun formatDate(date: String): String {
        return try {
            val inputFormat = SimpleDateFormat("yyyy-MM-dd", Locale.KOREAN)
            val outputFormat = SimpleDateFormat("yyyy.MM.dd", Locale.KOREAN)
            val parsedDate = inputFormat.parse(date)

            if (parsedDate != null) outputFormat.format(parsedDate) else date
        } catch (e: Exception) {
            date
        }
    }

    private fun showError(message: String) {
        val errorView = TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(0xFF777777.toInt())
            gravity = Gravity.CENTER
        }

        detailsContainer.addView(errorView)
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
