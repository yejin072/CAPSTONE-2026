package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.regex.Pattern

class SummaryLoadingActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_summary_loading)

        val audioPath = intent.getStringExtra("audio_path") ?: ""
        val speechText = intent.getStringExtra("speech_text") ?: ""

        val hasAudioFile = audioPath.isNotEmpty() && File(audioPath).exists() && File(audioPath).length() > 0
        val hasSpeechText = speechText.trim().isNotEmpty()

        if (!hasAudioFile && !hasSpeechText) {
            Toast.makeText(this, "녹음된 내용이 없거나 음성을 인식할 수 없습니다.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        Handler(Looper.getMainLooper()).postDelayed({
            processAndSaveSummary(speechText, audioPath)
        }, 1500)
    }

    private fun processAndSaveSummary(speechText: String, audioPath: String) {
        val db = FirebaseFirestore.getInstance()

        val calendar = Calendar.getInstance()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)
        val visitDateStr = dateFormat.format(calendar.time)

        var diagnosisName = ""
        var baseSummary = ""
        var rawExpressionFromJSON = ""
        var followUpDateFromJSON = ""

        try {
            if (speechText.trim().startsWith("{")) {
                val jsonObject = JSONObject(speechText)

                if (jsonObject.has("analysis")) {
                    val analysisObj = jsonObject.getJSONObject("analysis")

                    // 1. 진단명 추출
                    val diagnosisArr = analysisObj.optJSONArray("diagnosis")
                    if (diagnosisArr != null && diagnosisArr.length() > 0) {
                        diagnosisName = diagnosisArr.getString(0)
                    }

                    // 2. 기본 요약 내용 추출
                    baseSummary = analysisObj.optString("summary", "")

                    // 3. 서버의 follow_up 데이터 추출
                    if (analysisObj.has("follow_up")) {
                        val followUpObj = analysisObj.getJSONObject("follow_up")
                        rawExpressionFromJSON = followUpObj.optString("raw_expression", "")
                        followUpDateFromJSON = followUpObj.optString("date", "")
                    }
                }

                // 원문 transcript 사용
                if (baseSummary.isBlank()) {
                    baseSummary = jsonObject.optString("transcript", "")
                }
            } else {
                baseSummary = speechText
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // 🎯 1. 서버 JSON에서 직접 내려준 내원 기간 표현식 동적 결정 (하드코딩 배제)
        val recommendationContent = extractDynamicRecommendation(
            rawExpressionFromJSON,
            followUpDateFromJSON,
            "$speechText $baseSummary"
        )

        // 🎯 2. 구체적이고 동적인 요약 텍스트 구성
        val formattedSummaryBuilder = StringBuilder()

        if (diagnosisName.isNotBlank()) {
            formattedSummaryBuilder.append("· 진단/증상: ").append(diagnosisName).append("\n")
        }

        if (baseSummary.isNotBlank() && !baseSummary.contains("의학적 정보가 확인되지 않습니다")) {
            formattedSummaryBuilder.append("· 진료 내용: ").append(baseSummary).append("\n")
        } else {
            formattedSummaryBuilder.append("· 진료 내용: 담당 의사의 진료 및 경과 관찰이 진행되었습니다.\n")
        }

        formattedSummaryBuilder.append("· 재방문 안내: ").append(recommendationContent.replace(" 권고", " 예정"))

        val finalSummary = formattedSummaryBuilder.toString().trim()
        val finalTitle = if (diagnosisName.isNotBlank()) "$diagnosisName 진료" else "외래 진료 및 상담"

        val summaryData = hashMapOf<String, Any>(
            "visitDate" to visitDateStr,
            "title" to finalTitle,
            "summary" to finalSummary,
            "recommendation" to recommendationContent,
            "createdAt" to FieldValue.serverTimestamp()
        )

        db.collection("visitSummaries")
            .add(summaryData)
            .addOnSuccessListener { documentReference ->
                Log.d("SummaryLoading", "상담 요약 저장 성공: ${documentReference.id}")
                val intent = Intent(this, SummaryResultActivity::class.java).apply {
                    putExtra("documentId", documentReference.id)
                }
                startActivity(intent)
                finish()
            }
            .addOnFailureListener { e ->
                Log.e("SummaryLoading", "상담 요약 저장 실패", e)
                Toast.makeText(this, "저장 중 오류가 발생했습니다.", Toast.LENGTH_SHORT).show()
                finish()
            }
    }

    // 🎯 완전히 동적으로 내원 권고 일정을 정규식 및 문맥 추출로 판별하는 함수
    private fun extractDynamicRecommendation(
        rawExpr: String,
        followUpDate: String,
        fullText: String
    ): String {
        // 1순위: 서버 JSON의 raw_expression이 존재하는 경우 그대로 사용
        if (rawExpr.isNotBlank() && rawExpr != "false" && rawExpr != "null") {
            return if (rawExpr.contains("권고") || rawExpr.contains("내원")) rawExpr else "$rawExpr 내원 권고"
        }

        // 2순위: 서버 JSON의 follow_up date 값이 존재하는 경우 사용
        if (followUpDate.isNotBlank() && followUpDate != "false" && followUpDate != "null") {
            return "$followUpDate 내원 권고"
        }

        // 3순위: 전체 대화/요약 텍스트에서 숫자와 기간 단위(일, 주, 달, 개월 등) 동적 파싱 (정규식 패턴 감지)
        val combinedText = "$rawExpr $followUpDate $fullText"

        // 예: "이틀 뒤", "사흘 뒤", "나흘 뒤" 문맥 감지
        if (combinedText.contains("이틀") || combinedText.contains("2일")) return "2일 뒤 내원 권고"
        if (combinedText.contains("하루") || combinedText.contains("1일")) return "1일 뒤 내원 권고"
        if (combinedText.contains("사흘") || combinedText.contains("3일")) return "3일 뒤 내원 권고"
        if (combinedText.contains("나흘") || combinedText.contains("4일")) return "4일 뒤 내원 권고"

        // 예: "N일 뒤", "N주 뒤", "N개월 뒤", "N달 뒤" 정규식 동적 매칭
        val matcher = Pattern.compile("(\\d+)\\s*(일|주|개월|달)\\s*(뒤|후)?").matcher(combinedText)
        if (matcher.find()) {
            val num = matcher.group(1)
            val unit = matcher.group(2)
            return "${num}${unit} 뒤 내원 권고"
        }

        if (combinedText.contains("보름")) return "2주 뒤 내원 권고"
        if (combinedText.contains("한 달") || combinedText.contains("한달")) return "1개월 뒤 내원 권고"

        // 4순위: 특정이 안 되는 경우 기본 안내 문구 (하드코딩 날짜가 아닌 안내문)
        return "담당 의사 안내에 따라 내원"
    }
}