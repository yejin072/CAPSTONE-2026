
package com.example.myapplication

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat

class AlarmSoundService : Service() {

    companion object {
        const val ACTION_PLAY =
            "com.example.myapplication.action.PLAY_ALARM_SOUND"

        const val ACTION_STOP =
            "com.example.myapplication.action.STOP_ALARM_SOUND"

        private const val CHANNEL_ID = "MEDICINE_SOUND_SERVICE_CHANNEL"
        private const val NOTIFICATION_ID = 9876

        private const val SOUND_DURATION_MS = 20_000L
    }

    private val handler = Handler(Looper.getMainLooper())

    private var mediaPlayer: MediaPlayer? = null
    private var stopRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        when (intent?.action) {

            ACTION_STOP -> {
                stopSound()
                stopForeground(true)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_PLAY, null -> {
                // 서비스 알림을 먼저 등록
                startForeground(
                    NOTIFICATION_ID,
                    createForegroundNotification()
                )

                playSound()
            }
        }

        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            val channel = NotificationChannel(
                CHANNEL_ID,
                "복약 알람 소리",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "복약 알람 소리 재생 서비스"
                setSound(null, null)
                enableVibration(false)
            }

            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(channel)
        }
    }

    private fun createForegroundNotification(): Notification {

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("복약 알람")
            .setContentText("복약 알림 소리를 재생하고 있습니다.")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun playSound() {

        // 기존 재생이 있다면 먼저 정리
        stopSound()

        try {

            val alarmUri =
                RingtoneManager.getDefaultUri(
                    RingtoneManager.TYPE_ALARM
                ) ?: RingtoneManager.getDefaultUri(
                    RingtoneManager.TYPE_NOTIFICATION
                )

            if (alarmUri == null) {
                Log.e("MEDICINE_SOUND", "알람 소리를 찾을 수 없습니다.")
                stopSelf()
                return
            }

            val player = MediaPlayer()
            mediaPlayer = player

            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(
                        AudioAttributes.CONTENT_TYPE_SONIFICATION
                    )
                    .build()
            )

            player.setDataSource(this, alarmUri)

            // 소리가 끝나면 처음부터 반복
            player.isLooping = true

            player.setOnPreparedListener { preparedPlayer ->

                // 다른 알람으로 교체된 경우 이전 플레이어는 재생하지 않음
                if (mediaPlayer !== preparedPlayer) {
                    try {
                        preparedPlayer.release()
                    } catch (_: Exception) {
                    }
                    return@setOnPreparedListener
                }

                preparedPlayer.start()

                // 실제 재생이 시작된 시점부터 20초 계산
                val runnable = Runnable {

                    if (mediaPlayer === preparedPlayer) {

                        stopSound()

                        stopForeground(true)
                        stopSelf()
                    }
                }

                stopRunnable = runnable

                handler.postDelayed(
                    runnable,
                    SOUND_DURATION_MS
                )
            }

            player.setOnErrorListener { errorPlayer, what, extra ->

                Log.e(
                    "MEDICINE_SOUND",
                    "재생 오류: what=$what, extra=$extra"
                )

                if (mediaPlayer === errorPlayer) {
                    stopSound()
                    stopForeground(true)
                    stopSelf()
                }

                true
            }

            player.prepareAsync()

        } catch (e: Exception) {

            Log.e(
                "MEDICINE_SOUND",
                "알람 소리 재생 실패",
                e
            )

            stopSound()
            stopForeground(true)
            stopSelf()
        }
    }

    private fun stopSound() {

        stopRunnable?.let {
            handler.removeCallbacks(it)
        }

        stopRunnable = null

        val player = mediaPlayer
        mediaPlayer = null

        if (player != null) {

            try {
                if (player.isPlaying) {
                    player.stop()
                }
            } catch (e: Exception) {
                Log.e(
                    "MEDICINE_SOUND",
                    "소리 중단 실패",
                    e
                )
            }

            try {
                player.release()
            } catch (e: Exception) {
                Log.e(
                    "MEDICINE_SOUND",
                    "플레이어 해제 실패",
                    e
                )
            }
        }
    }

    override fun onDestroy() {

        stopSound()
        handler.removeCallbacksAndMessages(null)

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
