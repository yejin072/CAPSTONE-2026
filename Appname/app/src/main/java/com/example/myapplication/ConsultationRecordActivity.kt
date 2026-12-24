package com.example.myapplication

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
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

    private var latestRecordingFile: File? = null
    private val handler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false

    private val requestMicrophonePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) requestNotificationThenStartRecording()
            else toast("녹음을 위해 마이크 권한이 필요합니다.")
        }

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // A foreground service may still run if this is declined; Android exposes it in the
            // active-apps manager, while allowing it makes the recording notification visible.
            RecordingService.start(this)
        }

    private val recordingStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val error = intent.getStringExtra(RecordingService.EXTRA_ERROR)
            latestRecordingFile = intent.getStringExtra(RecordingService.EXTRA_RECORDING_PATH)?.let(::File)
                ?: RecordingService.lastCompletedFile
            renderRecordingState(error)
        }
    }

    private val timerRunnable = object : Runnable {
        override fun run() {
            renderElapsedTime()
            if (RecordingService.isRecording) handler.postDelayed(this, 1_000)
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
            if (RecordingService.isRecording) RecordingService.stop(this) else showRecordingNotice()
        }
        btnHistory.setOnClickListener { startActivity(Intent(this, ConsultationHistoryActivity::class.java)) }
        btnRetry.setOnClickListener {
            latestRecordingFile?.delete()
            latestRecordingFile = null
            renderIdleState()
        }
        btnSummary.setOnClickListener {
            val file = latestRecordingFile
            if (file?.exists() != true) {
                toast("녹음 파일이 없습니다.")
                return@setOnClickListener
            }
            startActivity(Intent(this, SummaryLoadingActivity::class.java).apply {
                putExtra("recording_path", file.absolutePath)
            })
        }
        latestRecordingFile = RecordingService.lastCompletedFile
        renderRecordingState()
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this, recordingStateReceiver,
            IntentFilter(RecordingService.ACTION_RECORDING_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
        if (!RecordingService.isRecording) {
            latestRecordingFile = RecordingService.lastCompletedFile ?: latestRecordingFile
        }
        renderRecordingState()
    }

    override fun onStop() {
        if (receiverRegistered) unregisterReceiver(recordingStateReceiver)
        receiverRegistered = false
        handler.removeCallbacks(timerRunnable)
        super.onStop()
    }

    private fun showRecordingNotice() {
        val navy = Color.parseColor("#3D4B8C")
        fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

        // Keep the original custom dialog treatment instead of the platform default title.
        val titleLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(8))
        }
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
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        }
        val titleView = TextView(this).apply {
            text = "녹음 전 안내"
            textSize = 20f
            setTextColor(Color.parseColor("#222222"))
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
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
            .setPositiveButton("확인 후 녹음 시작") { _, _ -> checkMicrophonePermission() }
            .create()

        dialog.show()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(20).toFloat()
            setStroke(dp(2), navy)
        })
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            isAllCaps = false
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(navy)
            minHeight = dp(44)
            minWidth = dp(140)
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).apply {
            isAllCaps = false
            setTextColor(Color.GRAY)
        }
    }

    private fun checkMicrophonePermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            requestNotificationThenStartRecording()
        } else requestMicrophonePermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun requestNotificationThenStartRecording() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            RecordingService.start(this)
        }
    }

    private fun renderRecordingState(error: String? = null) {
        handler.removeCallbacks(timerRunnable)
        when {
            RecordingService.isRecording -> {
                latestRecordingFile = null
                recBadge.visibility = View.VISIBLE
                guideText.text = "녹음 중입니다. 완료하려면 버튼을 누르세요."
                recordStatusText.visibility = View.GONE
                btnHistory.visibility = View.GONE
                btnMic.visibility = View.VISIBLE
                btnMic.setBackgroundResource(R.drawable.circle_mic_recording_bg)
                btnDone.visibility = View.GONE
                doneButtonRow.visibility = View.GONE
                renderElapsedTime()
                handler.postDelayed(timerRunnable, 1_000)
            }
            latestRecordingFile?.exists() == true -> renderDoneState()
            else -> {
                renderIdleState()
                error?.let(::toast)
            }
        }
    }

    private fun renderElapsedTime() {
        val seconds = ((SystemClock.elapsedRealtime() - RecordingService.recordingStartedAtElapsedRealtime) / 1_000)
            .coerceAtLeast(0)
        timerText.text = String.format(Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60)
    }

    private fun renderDoneState() {
        renderDuration(RecordingService.lastCompletedDurationSeconds)
        recBadge.visibility = View.GONE
        guideText.text = "녹음 완료"
        recordStatusText.visibility = View.GONE
        btnHistory.visibility = View.GONE
        btnMic.visibility = View.GONE
        btnDone.visibility = View.VISIBLE
        doneButtonRow.visibility = View.VISIBLE
    }

    private fun renderIdleState() {
        timerText.text = "00:00"
        recBadge.visibility = View.GONE
        guideText.text = "녹음 시작 버튼을 눌러 주세요."
        recordStatusText.visibility = View.VISIBLE
        recordStatusText.text = "녹음 시작"
        btnHistory.visibility = View.VISIBLE
        btnMic.visibility = View.VISIBLE
        btnMic.setBackgroundResource(R.drawable.circle_mic_bg)
        btnDone.visibility = View.GONE
        doneButtonRow.visibility = View.GONE
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun renderDuration(seconds: Long) {
        timerText.text = String.format(
            Locale.getDefault(),
            "%02d:%02d",
            seconds / 60,
            seconds % 60
        )
    }
}
