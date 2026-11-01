package com.example.myapplication

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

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

    private val timerRunnable = object : Runnable {
        override fun run() {
            seconds++
            val minutes = seconds / 60
            val secs = seconds % 60
            timerText.text = String.format("%02d:%02d", minutes, secs)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_consultation_record)
        window.statusBarColor = android.graphics.Color.parseColor("#3D4B8C")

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
                showDoneState()
            } else {
                startRecording()
            }
        }

        btnHistory.setOnClickListener {
            startActivity(Intent(this, ConsultationHistoryActivity::class.java))
        }

        btnRetry.setOnClickListener {
            resetToIdleState()
        }

        btnSummary.setOnClickListener {
            startActivity(Intent(this, SummaryLoadingActivity::class.java))

        }
    }

    // 상태 1: 대기 → 상태 2: 녹음 중
    private fun startRecording() {
        isRecording = true
        seconds = 0

        recBadge.visibility = View.VISIBLE
        guideText.text = "중지 하려면 탭하세요"
        recordStatusText.visibility = View.GONE
        btnHistory.visibility = View.GONE

        btnMic.background = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.circle_mic_recording_bg)

        handler.post(timerRunnable)
        // TODO: 실제 오디오 녹음 시작 로직 연결 예정
    }

    // 상태 2: 녹음 중 → 상태 3: 완료
    private fun showDoneState() {
        isRecording = false
        handler.removeCallbacks(timerRunnable)

        recBadge.visibility = View.GONE
        guideText.text = "녹음 완료"

        btnMic.visibility = View.GONE
        btnDone.visibility = View.VISIBLE
        doneButtonRow.visibility = View.VISIBLE
        recordStatusText.visibility = View.GONE

        // TODO: 실제 오디오 녹음 종료 로직 연결 예정
    }

    // 상태 3: 완료 → 상태 1: 대기 (다시 녹음)
    private fun resetToIdleState() {
        seconds = 0
        timerText.text = "00:00"

        guideText.text = "녹음 시작 버튼을 눌러주세요"
        btnMic.visibility = View.VISIBLE
        btnMic.background = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.circle_mic_bg)
        btnDone.visibility = View.GONE
        doneButtonRow.visibility = View.GONE
        recordStatusText.visibility = View.VISIBLE
        recordStatusText.text = "녹음 시작"
        btnHistory.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(timerRunnable)
    }
}