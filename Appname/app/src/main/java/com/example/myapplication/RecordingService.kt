package com.example.myapplication

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Owns the recorder so an Activity being stopped does not stop an active consultation recording. */
class RecordingService : Service() {
    private var recorder: MediaRecorder? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (!isRecording) startRecording()
            ACTION_STOP -> if (isRecording) stopRecording() else stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (isRecording) {
            // This path is only for an unexpected service destruction; normal user completion
            // goes through stopRecording(). Keep the shared UI state truthful either way.
            try {
                recorder?.stop()
                lastCompletedFile = currentRecordingFile
            } catch (_: RuntimeException) {
                currentRecordingFile?.delete()
                lastCompletedFile = null
            } finally {
                recorder?.release()
                recorder = null
                currentRecordingFile = null
                isRecording = false
                lastCompletedDurationSeconds = elapsedRecordingSeconds()
                recordingStartedAtElapsedRealtime = 0L
            }
        } else {
            recorder?.release()
            recorder = null
        }
        super.onDestroy()
    }

    private fun startRecording() {
        try {
            startRecordingForeground()
            val directory = File(cacheDir, RECORDING_DIRECTORY).apply { mkdirs() }
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val output = File(directory, "consultation_$timestamp.m4a")
            val newRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else {
                @Suppress("DEPRECATION") MediaRecorder()
            }
            newRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44_100)
                setAudioEncodingBitRate(128_000)
                setOutputFile(output.absolutePath)
                prepare()
                start()
            }
            recorder = newRecorder
            currentRecordingFile = output
            lastCompletedFile = null
            lastCompletedDurationSeconds = 0L
            recordingStartedAtElapsedRealtime = SystemClock.elapsedRealtime()
            isRecording = true
            publishState()
        } catch (exception: Exception) {
            recorder?.release()
            recorder = null
            currentRecordingFile?.delete()
            currentRecordingFile = null
            isRecording = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            publishState(exception.message ?: "녹음을 시작할 수 없습니다.")
            stopSelf()
        }
    }

    private fun stopRecording() {
        val output = currentRecordingFile
        val durationSeconds = elapsedRecordingSeconds()
        var completed = false
        try { recorder?.stop(); completed = true } catch (_: RuntimeException) { output?.delete() } finally {
            recorder?.release()
            recorder = null
            isRecording = false
            recordingStartedAtElapsedRealtime = 0L
            currentRecordingFile = null
            lastCompletedFile = if (completed) output else null
            lastCompletedDurationSeconds = if (completed) durationSeconds else 0L
            stopForeground(STOP_FOREGROUND_REMOVE)
            publishState(if (completed) null else "녹음을 저장하지 못했습니다.")
            stopSelf()
        }
    }

    private fun startRecordingForeground() {
        createNotificationChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("진료 상담 녹음 중")
            .setContentText("앱을 벗어나도 녹음이 계속됩니다.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else startForeground(NOTIFICATION_ID, notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "진료 상담 녹음", NotificationManager.IMPORTANCE_LOW).apply {
                description = "진료 상담 녹음이 진행 중일 때 표시됩니다."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun publishState(error: String? = null) {
        sendBroadcast(Intent(ACTION_RECORDING_STATE_CHANGED).apply {
            setPackage(packageName)
            putExtra(EXTRA_IS_RECORDING, isRecording)
            putExtra(EXTRA_RECORDING_PATH, lastCompletedFile?.absolutePath)
            putExtra(EXTRA_ERROR, error)
        })
    }

    private fun elapsedRecordingSeconds(): Long =
        ((SystemClock.elapsedRealtime() - recordingStartedAtElapsedRealtime) / 1_000).coerceAtLeast(0L)

    companion object {
        const val ACTION_START = "com.example.myapplication.action.START_RECORDING"
        const val ACTION_STOP = "com.example.myapplication.action.STOP_RECORDING"
        const val ACTION_RECORDING_STATE_CHANGED = "com.example.myapplication.action.RECORDING_STATE_CHANGED"
        const val EXTRA_IS_RECORDING = "extra_is_recording"
        const val EXTRA_RECORDING_PATH = "extra_recording_path"
        const val EXTRA_ERROR = "extra_error"
        private const val CHANNEL_ID = "consultation_recording"
        private const val NOTIFICATION_ID = 2001
        private const val RECORDING_DIRECTORY = "recordings"
        @Volatile
        var isRecording: Boolean = false
            private set
        @Volatile
        var recordingStartedAtElapsedRealtime: Long = 0L
            private set
        @Volatile
        var currentRecordingFile: File? = null
            private set
        @Volatile
        var lastCompletedFile: File? = null
            private set
        @Volatile
        var lastCompletedDurationSeconds: Long = 0L
            private set

        fun start(context: Context) = androidx.core.content.ContextCompat.startForegroundService(
            context, Intent(context, RecordingService::class.java).setAction(ACTION_START)
        )
        fun stop(context: Context) = context.startService(
            Intent(context, RecordingService::class.java).setAction(ACTION_STOP)
        )
    }
}
