
package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.FirebaseFirestore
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
    private var documentId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_summary_result)

        detailsContainer = findViewById(R.id.detailsContainer)
        followUpCard = findViewById(R.id.followUpCard)

        documentId = intent.getStringExtra("documentId")

        val analysisJson = intent.getStringExtra("analysis_json")
        val sentAt = intent.getLongExtra(
            "sent_at",
            System.currentTimeMillis()
        )

        // 상담 전송 시각 표시
        findViewById<TextView>(R.id.dateText).text =
            SimpleDateFormat(
                "yyyy.MM.dd E  a h시 mm분",
                Locale.KOREAN
            ).format(Date(sentAt))

        // 뒤로 가기
        findViewById<View>(R.id.btnBack).setOnClickListener {
            finish()
        }

        // 다음 진료 일정 등록
        findViewById<Button>(R.id.btnRegisterSchedule)
            .setOnClickListener {

                if (followUpDate.isBlank()) {
                    showError("등록할 다음 진료 일정이 없습니다.")
                    return@setOnClickListener
                }

                val intent = Intent(
                    this,
                    ScheduleRegisteredActivity::class.java
                ).apply {
                    putExtra("date", followUpDate)
                    putExtra("appointment_title", followUpTitle)
                }

                startActivity(intent)
            }

        // 전달받은 분석 결과 우선 사용
        if (!analysisJson.isNullOrBlank()) {
            renderAnalysis(analysisJson)
        } else {
            // 전달받은 결과가 없을 때 Firestore에서 불러오기
            loadSummaryFromFirebase()
        }
    }

    // Firestore에서 진료 기록 불러오기
    private fun loadSummaryFromFirebase() {

        val id = documentId

        if (id.isNullOrBlank()) {
            showError("진료 분석 결과를 불러오지 못했습니다.")
            followUpCard.visibility = View.GONE
            return
        }

        FirebaseFirestore.getInstance()
            .collection("visitSummaries")
            .document(id)
            .get()
            .addOnSuccessListener { document ->

                if (!document.exists()) {
                    showError("저장된 진료 기록이 없습니다.")
                    followUpCard.visibility = View.GONE
                    return@addOnSuccessListener
                }

                val analysisJson =
                    document.getString("analysisJson")

                if (!analysisJson.isNullOrBlank()) {
                    renderAnalysis(analysisJson)
                } else {
                    showError("저장된 분석 데이터가 없습니다.")
                    followUpCard.visibility = View.GONE
                }

                val sentAt = document.getLong("sentAt")

                if (sentAt != null) {
                    findViewById<TextView>(R.id.dateText).text =
                        SimpleDateFormat(
                            "yyyy.MM.dd E  a h시 mm분",
                            Locale.KOREAN
                        ).format(Date(sentAt))
                }
            }
            .addOnFailureListener {
                showError("진료 기록을 불러오는 중 오류가 발생했습니다.")
                followUpCard.visibility = View.GONE
            }
    }

    // AI 분석 결과 화면 표시
    private fun renderAnalysis(analysisJson: String) {

        try {

            val analysis = JSONObject(analysisJson)

            // 서버 내부 오류 확인
            if (analysis.has("error")) {
                showError("진료 분석 중 오류가 발생했습니다.")
                followUpCard.visibility = View.GONE
                return
            }

            // 기존 화면 구성 유지
            addSection(
                "주요 증상",
                analysis.optJSONArray("symptoms"),
                listOf("name", "duration", "description")
            )

            addSection(
                "진단",
                analysis.optJSONArray("diagnosis"),
                listOf("name", "status", "description")
            )

            addSection(
                "처방 약물",
                analysis.optJSONArray("medications"),
                listOf("name", "dose", "frequency", "timing", "duration")
            )

            addSection(
                "의사 안내",
                analysis.optJSONArray("doctor_instructions")
            )

            addSection(
                "주의사항",
                analysis.optJSONArray("precautions")
            )

            // 서버가 반환한 다음 진료 일정
            showFollowUp(
                analysis.optJSONObject("follow_up")
            )

        } catch (e: Exception) {

            showError("진료 결과를 표시하는 중 오류가 발생했습니다.")
            followUpCard.visibility = View.GONE
        }
    }

    // 진료 항목 하나를 카드 안에 추가
    private fun addSection(
        title: String,
        items: JSONArray?,
        fields: List<String> = emptyList()
    ) {

        if (items == null || items.length() == 0) return

        val contents = mutableListOf<String>()
        for (index in 0 until items.length()) {
            val item = items.opt(index)
            val content = when (item) {
                is JSONObject -> formatObject(item, fields)
                is String -> item.trim()
                else -> ""
            }
            if (content.isNotBlank()) contents.add(content)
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

            detailsContainer.addView(
                divider,
                dividerParams
            )
        }

        // 항목 제목
        val titleView = TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(0xFF3D4B8C.toInt())
            setTypeface(
                null,
                android.graphics.Typeface.BOLD
            )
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

        detailsContainer.addView(
            contentView,
            contentParams
        )
    }

    // JSON 객체를 화면에 표시할 문자열로 변환
    private fun formatObject(item: JSONObject, fields: List<String>): String {
        val values = mutableListOf<String>()

        for (field in fields) {

            if (!item.has(field) || item.isNull(field)) {
                continue
            }

            val value = item.optString(field).trim()

            if (value.isNotBlank()) {
                values.add(value)
            }
        }

        return values.joinToString(" · ")
    }

    // 다음 진료 일정 표시
    private fun showFollowUp(followUp: JSONObject?) {

        if (
            followUp == null ||
            !followUp.optBoolean("needed", false)
        ) {
            followUpCard.visibility = View.GONE
            followUpDate = ""
            followUpTitle = ""
            return
        }

        followUpDate = getJsonString(
            followUp,
            "date"
        )

        followUpTitle = getJsonString(
            followUp,
            "appointment_title"
        )

        val rawExpression = getJsonString(
            followUp,
            "raw_expression"
        )

        val reason = when {
            followUpTitle.isNotBlank() -> followUpTitle
            rawExpression.isNotBlank() -> rawExpression
            else -> "의사 권고 일정"
        }

        findViewById<TextView>(
            R.id.followUpReasonText
        ).text = "• $reason"

        val displayDate = if (followUpDate.isNotBlank()) {
            formatDate(followUpDate)
        } else {
            "날짜 확인 필요"
        }

        findViewById<TextView>(
            R.id.recommendedDateText
        ).text = displayDate

        followUpCard.visibility = View.VISIBLE
    }

    private fun getJsonString(
        json: JSONObject,
        key: String
    ): String {

        if (!json.has(key) || json.isNull(key)) {
            return ""
        }

        return json.optString(key).trim()
    }

    // yyyy-MM-dd → yyyy.MM.dd
    private fun formatDate(date: String): String {

        return try {

            val inputFormat = SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.KOREAN
            )

            val outputFormat = SimpleDateFormat(
                "yyyy.MM.dd",
                Locale.KOREAN
            )

            val parsedDate = inputFormat.parse(date)

            if (parsedDate != null) {
                outputFormat.format(parsedDate)
            } else {
                date
            }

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
        return (
            value * resources.displayMetrics.density
        ).toInt()
    }
}
