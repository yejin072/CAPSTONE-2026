
package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SummaryLoadingActivity : AppCompatActivity() {

    private var recordingPath: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_summary_loading)

        window.statusBarColor =
            android.graphics.Color.parseColor("#3D4B8C")

        recordingPath = intent.getStringExtra("recording_path")

        uploadAudio()
    }

    // 녹음 파일을 서버에 전송하고 Firebase에 저장
    private fun uploadAudio() {

        val path = recordingPath

        if (path.isNullOrBlank()) {
            showError("녹음 파일 경로를 찾을 수 없습니다.")
            return
        }

        val audioFile = File(path)

        if (!audioFile.exists() || audioFile.length() == 0L) {
            showError("녹음 파일이 존재하지 않거나 비어 있습니다.")
            return
        }

        lifecycleScope.launch {

            try {

                val requestBody = audioFile.asRequestBody(
                    "audio/mp4".toMediaType()
                )

                val filePart = MultipartBody.Part.createFormData(
                    "file",
                    audioFile.name,
                    requestBody
                )

                // 서버 전송 시작 시각
                val sentAt = System.currentTimeMillis()

                // Cloud Run 서버 전송
                val response = RetrofitClient.sttApi.sendAudio(filePart)

                if (!response.isSuccessful) {

                    val errorMessage =
                        response.errorBody()?.string()
                            ?: "서버 요청 실패 (${response.code()})"

                    throw Exception(errorMessage)
                }

                val responseBody = response.body()?.string()
                    ?: throw Exception("서버 응답이 비어 있습니다.")

                val resultJson = JSONObject(responseBody)

                val analysis = resultJson.optJSONObject("analysis")
                    ?: throw Exception("AI 분석 결과가 없습니다.")

                if (analysis.has("error")) {
                    throw Exception("AI 분석 과정에서 오류가 발생했습니다.")
                }

                val transcript = resultJson.optString("transcript", "")

                // Firebase 저장
                saveSummaryToFirebase(
                    analysis = analysis,
                    transcript = transcript,
                    sentAt = sentAt
                )

            } catch (e: Exception) {

                Log.e("SummaryLoading", "AI 분석 실패", e)

                showError(
                    e.message ?: "서버 통신 중 오류가 발생했습니다."
                )
            }
        }
    }

    // Firestore 저장
    private fun saveSummaryToFirebase(
        analysis: JSONObject,
        transcript: String,
        sentAt: Long
    ) {

        val db = FirebaseFirestore.getInstance()

        // 현재 로그인 사용자 UID
        val userId = FirebaseAuth.getInstance().currentUser?.uid

        if (userId.isNullOrBlank()) {
            Log.e(
                "SummaryLoading",
                "로그인 UID가 없어 상담 기록을 저장할 수 없습니다."
            )

            Toast.makeText(
                this,
                "로그인 정보를 확인할 수 없습니다. 다시 로그인해 주세요.",
                Toast.LENGTH_LONG
            ).show()

            moveToResult(
                analysis = analysis,
                transcript = transcript,
                sentAt = sentAt,
                documentId = null
            )
            return
        }

        // 다음 방문 정보는 서버 응답을 그대로 사용
        val followUp = analysis.optJSONObject("follow_up")

        val followUpDate = followUp?.optString("date", "") ?: ""

        val appointmentTitle =
            followUp?.optString("appointment_title", "") ?: ""

        val symptomArray = analysis.optJSONArray("symptoms")
        val symptomNames = mutableListOf<String>()
        if (symptomArray != null) {
            for (index in 0 until symptomArray.length()) {
                val symptom = symptomArray.optJSONObject(index) ?: continue
                val name = symptom.optString("name", "").trim()
                if (name.isNotBlank()) symptomNames.add(name)
            }
        }
        val title = symptomNames.joinToString(" · ").ifBlank { "진료 상담 기록" }

        val instructionArray = analysis.optJSONArray("doctor_instructions")
        val instructions = mutableListOf<String>()
        if (instructionArray != null) {
            for (index in 0 until instructionArray.length()) {
                val instruction = instructionArray.optString(index, "").trim()
                if (instruction.isNotBlank()) instructions.add(instruction)
            }
        }

        val summary = analysis.optString("summary", "")

        val summaryData = hashMapOf<String, Any>(
            "userId" to userId,
            "visitDate" to SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.KOREA
            ).format(Date(sentAt)),
            "title" to title,
            "summary" to summary,
            "recommendation" to instructions.joinToString(" · "),
            "followUpDate" to followUpDate,
            "appointmentTitle" to appointmentTitle,
            "transcript" to transcript,
            "analysisJson" to analysis.toString(),
            "sentAt" to sentAt,
            "createdAt" to FieldValue.serverTimestamp()
        )

        db.collection("visitSummaries")
            .add(summaryData)
            .addOnSuccessListener { documentReference ->

                Log.d(
                    "SummaryLoading",
                    "상담 요약 저장 성공: ${documentReference.id}"
                )

                moveToResult(
                    analysis = analysis,
                    transcript = transcript,
                    sentAt = sentAt,
                    documentId = documentReference.id
                )
            }
            .addOnFailureListener { e ->

                Log.e(
                    "SummaryLoading",
                    "상담 요약 저장 실패",
                    e
                )

                // 저장에 실패해도 분석 결과는 사용자에게 표시
                moveToResult(
                    analysis = analysis,
                    transcript = transcript,
                    sentAt = sentAt,
                    documentId = null
                )
            }
    }

    // 결과 화면으로 이동
    private fun moveToResult(
        analysis: JSONObject,
        transcript: String,
        sentAt: Long,
        documentId: String?
    ) {

        val resultIntent = Intent(
            this,
            SummaryResultActivity::class.java
        ).apply {

            putExtra("analysis_json", analysis.toString())
            putExtra("transcript", transcript)
            putExtra("sent_at", sentAt)

            if (documentId != null) {
                putExtra("documentId", documentId)
            }
        }

        startActivity(resultIntent)
        finish()
    }

    // 오류 안내
    private fun showError(message: String) {

        if (isFinishing || isDestroyed) return

        AlertDialog.Builder(this)
            .setTitle("AI 요약 실패")
            .setMessage(message)
            .setPositiveButton("다시 시도") { _, _ ->
                uploadAudio()
            }
            .setNegativeButton("취소") { _, _ ->
                finish()
            }
            .setCancelable(false)
            .show()
    }
}
