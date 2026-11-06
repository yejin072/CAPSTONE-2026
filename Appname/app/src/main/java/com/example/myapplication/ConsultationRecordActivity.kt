package com.example.myapplication

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.Locale
import com.google.firebase.firestore.FirebaseFirestore

class ConsultationRecordActivity : AppCompatActivity() {

    private lateinit var timerText: TextView
    private lateinit var guideText: TextView
    private lateinit var recBadge: TextView
    private lateinit var recordStatusText: TextView
    private lateinit var btnMic: ImageButton
    private lateinit var btnDone: ImageButton
    private lateinit var btnBack: ImageButton
    private lateinit var btnHistory: Button
    private lateinit var doneButtonRow: LinearLayout
    private lateinit var btnRetry: Button
    private lateinit var btnSummary: Button

    private var isRecording = false
    private var seconds = 0
    private val handler = Handler(Looper.getMainLooper())

    private var mediaRecorder: MediaRecorder? = null
    private var audioFilePath: String = ""

    private val recordAudioPermissionCode = 200

    private val timerRunnable = object : Runnable {
        override fun run() {
            seconds++
            val minutes = seconds / 60
            val secs = seconds % 60
            timerText.text = String.format(Locale.KOREA, "%02d:%02d", minutes, secs)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_consultation_record)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

        checkAudioPermission()

        timerText = findViewById(R.id.timerText)
        guideText = findViewById(R.id.guideText)
        recBadge = findViewById(R.id.recBadge)
        recordStatusText = findViewById(R.id.recordStatusText)
        btnMic = findViewById(R.id.btnMic)
        btnDone = findViewById(R.id.btnDone)
        btnBack = findViewById(R.id.btnBack)
        btnHistory = findViewById(R.id.btnHistory)
        doneButtonRow = findViewById(R.id.doneButtonRow)
        btnRetry = findViewById(R.id.btnRetry)
        btnSummary = findViewById(R.id.btnSummary)

        btnBack.setOnClickListener { finish() }

        btnMic.setOnClickListener {
            if (isRecording) {
                stopRecording()
                showDoneState()
            } else {
                startRecordingWithPermissionCheck()
            }
        }

        btnHistory.setOnClickListener {
            startActivity(Intent(this, ConsultationHistoryActivity::class.java))
        }

        btnRetry.setOnClickListener {
            deleteTempAudioFile()
            resetToIdleState()
        }

        btnSummary.setOnClickListener {
            if (seconds < 3) {
                Toast.makeText(this, "녹음된 내용이 너무 짧거나 없습니다.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            uploadAudioAndGetSummary()
        }
    }

    private fun checkAudioPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showFriendlyPermissionDialog()
        }
    }

    private fun showFriendlyPermissionDialog() {
        AlertDialog.Builder(this)
            .setTitle("🎙️ 음성 녹음 권한 안내")
            .setMessage("의사 선생님과의 상담 내용을 녹음해 정확히 요약해 드리기 위해 마이크 권한이 필요합니다.\n\n[허용하기]를 눌러 나타나는 창에서 '앱 사용 중에만 허용'을 선택해 주세요.")
            .setPositiveButton("허용하기") { _, _ ->
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.RECORD_AUDIO),
                    recordAudioPermissionCode
                )
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun startRecordingWithPermissionCheck() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startRecording()
        } else {
            showFriendlyPermissionDialog()
        }
    }

    private fun startRecording() {
        audioFilePath = "${externalCacheDir?.absolutePath}/consultation_record_${System.currentTimeMillis()}.3gp"

        mediaRecorder = MediaRecorder().apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.THREE_GPP)
            setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB)
            setOutputFile(audioFilePath)
            try {
                prepare()
                start()
            } catch (e: Exception) {
                e.printStackTrace()
                Toast.makeText(this@ConsultationRecordActivity, "녹음을 시작할 수 없습니다.", Toast.LENGTH_SHORT).show()
                return
            }
        }

        isRecording = true
        seconds = 0

        recBadge.visibility = View.VISIBLE
        guideText.text = "중지 하려면 탭하세요"
        recordStatusText.visibility = View.GONE
        btnHistory.visibility = View.GONE

        btnMic.background = ContextCompat.getDrawable(this, R.drawable.circle_mic_recording_bg)
        handler.post(timerRunnable)
    }

    private fun stopRecording() {
        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
            mediaRecorder = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun showDoneState() {
        isRecording = false
        handler.removeCallbacks(timerRunnable)

        recBadge.visibility = View.GONE
        guideText.text = "녹음 완료"

        btnMic.visibility = View.GONE
        btnDone.visibility = View.VISIBLE
        doneButtonRow.visibility = View.VISIBLE
        recordStatusText.visibility = View.GONE
    }

    private fun resetToIdleState() {
        stopRecording()
        seconds = 0
        timerText.text = "00:00"

        guideText.text = "녹음 시작 버튼을 눌러주세요"
        btnMic.visibility = View.VISIBLE
        btnMic.background = ContextCompat.getDrawable(this, R.drawable.circle_mic_bg)
        btnDone.visibility = View.GONE
        doneButtonRow.visibility = View.GONE
        recordStatusText.visibility = View.VISIBLE
        recordStatusText.text = "녹음 시작"
        btnHistory.visibility = View.VISIBLE
    }

    private fun deleteTempAudioFile() {
        if (audioFilePath.isNotEmpty()) {
            val file = File(audioFilePath)
            if (file.exists()) {
                file.delete()
            }
        }
    }

    private fun uploadAudioAndGetSummary() {
        val audioFile = File(audioFilePath)
        if (!audioFile.exists()) {
            Toast.makeText(this, "녹음 파일이 존재하지 않습니다.", Toast.LENGTH_SHORT).show()
            return
        }

        Toast.makeText(this, "AI가 상담 내용을 분석 중입니다...", Toast.LENGTH_SHORT).show()

        val requestFile = audioFile.asRequestBody("audio/3gp".toMediaTypeOrNull())
        val body = MultipartBody.Part.createFormData("file", audioFile.name, requestFile)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val response = RetrofitClient.sttApi.sendAudio(body)
                if (response.isSuccessful && response.body() != null) {
                    val serverResponseText = response.body()?.string() ?: ""
                    Log.d("STT_DEBUG", "서버 응답 성공: $serverResponseText")

                    withContext(Dispatchers.Main) {
                        // 🎯 하드코딩 제거: 서버에서 받은 진짜 텍스트를 로딩 화면으로 전달
                        moveToLoadingActivity(serverResponseText)
                    }
                } else {
                    Log.e("STT_DEBUG", "서버 분석 실패: ${response.errorBody()?.string()}")
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@ConsultationRecordActivity, "서버 분석에 실패했습니다.", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                Log.e("STT_DEBUG", "네트워크 오류: ${e.message}")
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@ConsultationRecordActivity, "네트워크 오류가 발생했습니다.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // 🎯 둥지(Loading) 액티비티로 오디오 경로와 서버 인식 텍스트를 깔끔하게 전달
    private fun moveToLoadingActivity(speechText: String) {
        val intent = Intent(this, SummaryLoadingActivity::class.java).apply {
            putExtra("audio_path", audioFilePath)
            putExtra("speech_text", speechText)
        }
        startActivity(intent)
        finish()
    }

    // 🎯 상담 기록 및 연관 녹음 파일 전체 삭제 기능 함수
    fun deleteConsultationRecord(documentId: String, path: String, onComplete: () -> Unit) {
        val db = FirebaseFirestore.getInstance()
        db.collection("visitSummaries").document(documentId)
            .delete()
            .addOnSuccessListener {
                if (path.isNotEmpty()) {
                    val file = File(path)
                    if (file.exists()) file.delete()
                }
                Toast.makeText(this, "상담 기록이 삭제되었습니다.", Toast.LENGTH_SHORT).show()
                onComplete()
            }
            .addOnFailureListener { e ->
                Toast.makeText(this, "삭제 실패: ${e.message}", Toast.LENGTH_SHORT).show()
            }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(timerRunnable)
        stopRecording()
    }
}