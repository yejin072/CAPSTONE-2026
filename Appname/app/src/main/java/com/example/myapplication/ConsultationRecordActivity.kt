package com.example.myapplication

import android.Manifest
import androidx.appcompat.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    private var mediaRecorder: MediaRecorder? = null

    // 현재 녹음 파일
    private var currentRecordingFile: File? = null

    // 마지막으로 완료된 녹음 파일
    private var latestRecordingFile: File? = null

    private val handler = Handler(Looper.getMainLooper())

    // 마이크 권한 요청
    private val requestPermission =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->

            if (granted) {
                startRecording()
            } else {
                Toast.makeText(
                    this,
                    "마이크 권한이 필요합니다.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        private fun showRecordingNotice() {

            val navy = Color.parseColor("#3D4B8C")

            // dp 변환
            fun dp(value: Int): Int =
                (value * resources.displayMetrics.density).toInt()

            // 커스텀 제목 영역
            val titleLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(24), dp(24), dp(24), dp(8))
            }

            // 동그란 안내 아이콘
            val iconView = TextView(this).apply {
                text = "i"
                textSize = 19f
                setTextColor(navy)
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD

                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#E9EDFA"))
                }

                layoutParams = LinearLayout.LayoutParams(
                    dp(36), dp(36)
                )
            }

            // 제목
            val titleView = TextView(this).apply {
                text = "녹음 전 안내"
                textSize = 20f
                setTextColor(Color.parseColor("#222222"))
                typeface = Typeface.DEFAULT_BOLD

                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    marginStart = dp(12)
                }
            }

            titleLayout.addView(iconView)
            titleLayout.addView(titleView)

            val dialog = AlertDialog.Builder(this)
                .setCustomTitle(titleLayout)
                .setMessage(
                    """
                진료 내용을 정확하게 기억하고 요약하기 위해 진료 중 대화를 녹음합니다.
    
                녹음하기 전에 의료진에게 녹음 목적을 설명하고 동의를 구해주세요.
    
                의료진이 동의하지 않는 경우 녹음을 진행하지 말아 주세요.
                """.trimIndent()
                )
                .setNegativeButton("취소", null)
                .setPositiveButton("확인 후 녹음 시작") { _, _ ->
                    checkMicrophonePermission()
                }
                .create()

            dialog.show()

            // 팝업 테두리
            dialog.window?.setBackgroundDrawable(
                GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(20).toFloat()
                    setStroke(dp(2), navy)
                }
            )

            // 확인 버튼
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
                visibility = View.VISIBLE
                isAllCaps = false

                setTextColor(Color.WHITE)

                // 기존 버튼 배경에 남색 적용
                backgroundTintList = ColorStateList.valueOf(
                    Color.parseColor("#3D4B8C")
                )

                minHeight = dp(44)
                minWidth = dp(140)
            }

            // 취소 버튼
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).apply {
                visibility = View.VISIBLE
                isAllCaps = false
                setTextColor(Color.GRAY)
            }
        }

    // 녹음 시간 표시
    private val timerRunnable = object : Runnable {
        override fun run() {
            seconds++

            val minutes = seconds / 60
            val secs = seconds % 60

            timerText.text = String.format(
                Locale.getDefault(),
                "%02d:%02d",
                minutes,
                secs
            )

            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_consultation_record)

        window.statusBarColor =
            android.graphics.Color.parseColor("#3D4B8C")

        // UI 연결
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

        // 뒤로 가기
        btnBack.setOnClickListener {
            finish()
        }

        // 녹음 시작 / 종료
        btnMic.setOnClickListener {
            if (isRecording) {
                showDoneState()
            } else {
                showRecordingNotice()
            }
        }

        // 녹음 기록
        btnHistory.setOnClickListener {
            startActivity(
                Intent(this, ConsultationHistoryActivity::class.java)
            )
        }

        // 다시 녹음
        btnRetry.setOnClickListener {
            deleteTempAudioFile()
            resetToIdleState()
        }

        // 진료 요약 화면으로 이동
        btnSummary.setOnClickListener {

            val file = latestRecordingFile

            if (file == null || !file.exists()) {
                Toast.makeText(
                    this,
                    "녹음 파일이 없습니다.",
                    Toast.LENGTH_SHORT
                ).show()

                return@setOnClickListener
            }

            val intent = Intent(
                this,
                SummaryLoadingActivity::class.java
            )

            intent.putExtra(
                "recording_path",
                file.absolutePath
            )

            startActivity(intent)
        }
    }

    // 마이크 권한 확인
    private fun checkMicrophonePermission() {

        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            startRecording()
        } else {
            requestPermission.launch(
                Manifest.permission.RECORD_AUDIO
            )
        }
    }

    // 녹음 시작
    private fun startRecording() {

        try {

            // 임시 녹음 파일 저장 폴더
            val recordingDir = File(cacheDir, "recordings")

            if (!recordingDir.exists()) {
                recordingDir.mkdirs()
            }

            // 파일명 생성
            val timestamp = SimpleDateFormat(
                "yyyyMMdd_HHmmss",
                Locale.getDefault()
            ).format(Date())

            val file = File(
                recordingDir,
                "consultation_$timestamp.m4a"
            )

            // Android 버전에 따른 MediaRecorder 생성
            val recorder = if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            currentRecordingFile = file

            // 녹음 설정
            recorder.apply {

                setAudioSource(MediaRecorder.AudioSource.MIC)

                setOutputFormat(
                    MediaRecorder.OutputFormat.MPEG_4
                )

                setAudioEncoder(
                    MediaRecorder.AudioEncoder.AAC
                )

                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(128000)

                setOutputFile(file.absolutePath)

                prepare()
                start()
            }

            mediaRecorder = recorder
            latestRecordingFile = null

            isRecording = true
            seconds = 0

            timerText.text = "00:00"

            // 녹음 중 화면
            recBadge.visibility = View.VISIBLE
            guideText.text = "중지하려면 탭하세요"

            recordStatusText.visibility = View.GONE
            btnHistory.visibility = View.GONE

            btnMic.background =
                ContextCompat.getDrawable(
                    this,
                    R.drawable.circle_mic_recording_bg
                )

            handler.removeCallbacks(timerRunnable)
            handler.postDelayed(timerRunnable, 1000)

            Toast.makeText(
                this,
                "녹음을 시작합니다.",
                Toast.LENGTH_SHORT
            ).show()

        } catch (e: Exception) {

            mediaRecorder?.release()
            mediaRecorder = null

            currentRecordingFile?.delete()
            currentRecordingFile = null

            isRecording = false

            Log.e("ConsultationRecord", "녹음 시작 실패", e)

            Toast.makeText(
                this,
                "녹음 시작 실패: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // 녹음 종료 및 완료 화면 표시
    private fun showDoneState() {

        if (!isRecording) return

        handler.removeCallbacks(timerRunnable)

        var success = false

        try {

            mediaRecorder?.stop()
            success = true

        } catch (e: RuntimeException) {

            Log.e("ConsultationRecord", "녹음 종료 실패", e)

            Toast.makeText(
                this,
                "녹음 종료에 실패했습니다.",
                Toast.LENGTH_LONG
            ).show()

        } finally {

            mediaRecorder?.release()
            mediaRecorder = null

            isRecording = false
        }

        if (success) {

            latestRecordingFile = currentRecordingFile

            guideText.text = "녹음 완료"

            recBadge.visibility = View.GONE

            btnMic.visibility = View.GONE
            btnDone.visibility = View.VISIBLE
            doneButtonRow.visibility = View.VISIBLE

            recordStatusText.visibility = View.GONE

            Toast.makeText(
                this,
                "녹음 파일이 저장되었습니다.",
                Toast.LENGTH_SHORT
            ).show()

        } else {

            currentRecordingFile?.delete()
            currentRecordingFile = null

            resetToIdleState()
        }
    }

    // 다시 녹음할 수 있도록 초기화
    private fun resetToIdleState() {

        handler.removeCallbacks(timerRunnable)

        seconds = 0
        timerText.text = "00:00"

        isRecording = false

        guideText.text = "녹음 시작 버튼을 눌러주세요"

        recBadge.visibility = View.GONE

        btnMic.visibility = View.VISIBLE

        btnMic.background =
            ContextCompat.getDrawable(
                this,
                R.drawable.circle_mic_bg
            )

        btnDone.visibility = View.GONE
        doneButtonRow.visibility = View.GONE

        recordStatusText.visibility = View.VISIBLE
        recordStatusText.text = "녹음 시작"

        btnHistory.visibility = View.VISIBLE

        currentRecordingFile = null
        latestRecordingFile = null
    }

    // 임시 녹음 파일 삭제
    private fun deleteTempAudioFile() {

        currentRecordingFile?.let {
            if (it.exists()) it.delete()
        }

        latestRecordingFile?.let {
            if (it.exists()) it.delete()
        }

        currentRecordingFile = null
        latestRecordingFile = null
    }

    override fun onDestroy() {
        super.onDestroy()

        handler.removeCallbacks(timerRunnable)

        // 화면 종료 시 녹음 중이었다면 정리
        if (isRecording) {

            try {
                mediaRecorder?.stop()
            } catch (e: RuntimeException) {
                currentRecordingFile?.delete()
            }

            mediaRecorder?.release()
            mediaRecorder = null

            isRecording = false
        }
    }
}
