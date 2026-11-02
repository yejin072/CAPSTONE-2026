
package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.launch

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

    private fun uploadAudio() {

        val path = recordingPath

        if (path.isNullOrBlank()) {
            showError("녹음 파일 경로를 찾을 수 없습니다.")
            return
        }

        val audioFile = File(path)

        if (!audioFile.exists()) {
            showError("녹음 파일이 존재하지 않습니다.")
            return
        }

        lifecycleScope.launch {

            try {
                // 녹음 파일을 multipart 형식으로 변환
                val requestBody = audioFile.asRequestBody(
                    "audio/mp4".toMediaType()
                )

                val filePart = MultipartBody.Part.createFormData(
                    "file",
                    audioFile.name,
                    requestBody
                )

                // Cloud Run 서버에 녹음 파일 전송
                // 서버에 전송을 시작하는 시각 기록
                val sentAt = System.currentTimeMillis()

                val response = RetrofitClient.sttApi.sendAudio(filePart)

                if (!response.isSuccessful) {
                    val errorMessage =
                        response.errorBody()?.string()
                            ?: "서버 요청 실패 (${response.code()})"

                    throw Exception(errorMessage)
                }

                val responseBody = response.body()?.string()
                    ?: throw Exception("서버 응답이 비어 있습니다.")

                // 서버 응답 JSON 파싱
                val resultJson = JSONObject(responseBody)

                val analysis = resultJson.optJSONObject("analysis")
                    ?: throw Exception("AI 분석 결과가 없습니다.")

                if (analysis.has("error")) {
                    throw Exception("AI 분석 과정에서 오류가 발생했습니다.")
                }

                // 결과 화면으로 분석 데이터 전달
                val resultIntent = Intent(
                    this@SummaryLoadingActivity,
                    SummaryResultActivity::class.java
                ).apply {
                    putExtra("analysis_json", analysis.toString())
                    putExtra(
                        "transcript",
                        resultJson.optString("transcript"))

                    // 서버 전송 시각 전달
                    putExtra("sent_at", sentAt)
                }

                startActivity(resultIntent)
                finish()

            } catch (e: Exception) {
                showError(
                    e.message ?: "서버 통신 중 오류가 발생했습니다."
                )
            }
        }
    }

    private fun showError(message: String) {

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
