
package com.example.myapplication

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Calendar
import java.util.Locale

class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_ALARM = "com.example.myapplication.ACTION_ALARM"

        private const val ACTION_AUTO_DISMISS = "ACTION_AUTO_DISMISS"
        private const val ACTION_COMPLETE = "ACTION_COMPLETE"
        private const val ACTION_SKIP = "ACTION_SKIP"
        private const val ACTION_SNOOZE_10 = "ACTION_SNOOZE_10"
        private const val ACTION_SNOOZE_30 = "ACTION_SNOOZE_30"

        private const val AUTO_DISMISS_DELAY = 30 * 60 * 1000L

        private const val PREFS_NAME = "SchedulePrefs"
        private const val KEY_AUTO_DISMISS_START = "auto_dismiss_start_"
        private const val CHANNEL_ID = "MEDICINE_CHANNEL_ID"
    }

    override fun onReceive(context: Context, intent: Intent) {

        val action = intent.action

        val medicineName =
            intent.getStringExtra("medicine_name") ?: "약"

        // 현재 알람 시간
        val timeStr =
            intent.getStringExtra("medicine_time") ?: ""

        // 최초 예정 시간 (스누즈를 여러 번 눌러도 유지)
        val originalTimeStr =
            intent.getStringExtra("original_medicine_time") ?: timeStr

        val notificationId =
            intent.getIntExtra("notification_id", 0)

        val medicineType =
            intent.getStringExtra("medicine_type") ?: "medicine"

        val groupId =
            intent.getStringExtra("group_id") ?: ""

        val documentId =
            intent.getStringExtra("document_id") ?: ""

        val scheduleYear = intent.getIntExtra(
            "schedule_year",
            Calendar.getInstance().get(Calendar.YEAR)
        )

        val scheduleMonth = intent.getIntExtra(
            "schedule_month",
            Calendar.getInstance().get(Calendar.MONTH) + 1
        )

        val scheduleDay = intent.getIntExtra(
            "schedule_day",
            Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
        )

        val baseId =
            if (notificationId != 0) notificationId * 100 else 1000

        // 자동 알림 종료 처리
        if (action == ACTION_AUTO_DISMISS) {
            handleAutoDismiss(context, notificationId)
            return
        }

        val db = FirebaseFirestore.getInstance()

        val docRef =
            if (documentId.isNotEmpty()) {
                db.collection("medicationsSchedules").document(documentId)
            } else {
                null
            }

        val scheduleDate = String.format(
            Locale.KOREA,
            "%04d-%02d-%02d",
            scheduleYear,
            scheduleMonth,
            scheduleDay
        )

        // 복용 완료
        if (action == ACTION_COMPLETE) {

            cancelAutoDismiss(context, notificationId)

            if (docRef != null && timeStr.isNotEmpty()) {
                saveTimeStatus(
                    docRef = docRef,
                    date = scheduleDate,
                    time = timeStr,
                    status = "COMPLETED"
                )
            }

            NotificationManagerCompat.from(context).cancel(notificationId)
            return
        }

        // 복용 건너뛰기
        if (action == ACTION_SKIP) {

            cancelAutoDismiss(context, notificationId)

            if (docRef != null && timeStr.isNotEmpty()) {
                saveTimeStatus(
                    docRef = docRef,
                    date = scheduleDate,
                    time = timeStr,
                    status = "SKIPPED"
                )
            }

            NotificationManagerCompat.from(context).cancel(notificationId)
            return
        }

        // 10분 / 30분 뒤 다시 알림
        if (action == ACTION_SNOOZE_10 || action == ACTION_SNOOZE_30) {

            cancelAutoDismiss(context, notificationId)

            val delayMinutes =
                if (action == ACTION_SNOOZE_10) 10 else 30

            val delayedCal = Calendar.getInstance().apply {
                add(Calendar.MINUTE, delayMinutes)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            val triggerTime = delayedCal.timeInMillis

            val dHour = delayedCal.get(Calendar.HOUR_OF_DAY)
            val dMinute = delayedCal.get(Calendar.MINUTE)

            val amPm =
                if (dHour < 12) "오전" else "오후"

            val hour12 = when {
                dHour == 0 -> 12
                dHour > 12 -> dHour - 12
                else -> dHour
            }

            val delayedTimeStr = String.format(
                Locale.KOREA,
                "%s %02d:%02d",
                amPm,
                hour12,
                dMinute
            )

            val oldStatusKey = makeStatusKey(timeStr)
            val newStatusKey = makeStatusKey(delayedTimeStr)

            // Firestore의 기존 알람 시간을 새 시간으로 교체
            if (docRef != null) {

                db.runTransaction { transaction ->

                    val snapshot = transaction.get(docRef)

                    val alarms = (
                            snapshot.get("alarms") as? List<*>
                            )?.filterIsInstance<String>()?.toMutableList()
                        ?: mutableListOf()

                    // 기존 시간의 위치를 찾아 새 시간으로 교체
                    val oldIndex = alarms.indexOf(timeStr)

                    if (oldIndex >= 0) {
                        alarms[oldIndex] = delayedTimeStr
                    } else if (!alarms.contains(delayedTimeStr)) {
                        alarms.add(delayedTimeStr)
                    }

                    val updates = hashMapOf<String, Any>(
                        "alarms" to alarms,
                        oldStatusKey to "DELAYED",
                        newStatusKey to "EXPECTED"
                    )

                    transaction.update(docRef, updates)

                    null
                }.addOnSuccessListener {
                    android.util.Log.d(
                        "SNOOZE",
                        "알람 시간 변경 성공: $timeStr → $delayedTimeStr"
                    )
                }.addOnFailureListener { e ->
                    android.util.Log.e(
                        "SNOOZE",
                        "알람 시간 변경 실패",
                        e
                    )
                }
            }

            // 다시 알림 예약
            val snoozeIntent =
                Intent(context, AlarmReceiver::class.java).apply {

                    this.action = ACTION_ALARM

                    putExtra("medicine_name", medicineName)
                    putExtra("medicine_time", delayedTimeStr)

                    // 최초 예정 시간 유지
                    putExtra("original_medicine_time", originalTimeStr)

                    putExtra("medicine_type", medicineType)
                    putExtra("group_id", groupId)
                    putExtra("document_id", documentId)

                    // 스누즈된 실제 날짜 전달
                    putExtra(
                        "schedule_year",
                        delayedCal.get(Calendar.YEAR)
                    )

                    putExtra(
                        "schedule_month",
                        delayedCal.get(Calendar.MONTH) + 1
                    )

                    putExtra(
                        "schedule_day",
                        delayedCal.get(Calendar.DAY_OF_MONTH)
                    )

                    putExtra("notification_id", notificationId)
                }

            val snoozeRequestId =
                baseId + if (action == ACTION_SNOOZE_10) 2 else 3

            val snoozePendingIntent = PendingIntent.getBroadcast(
                context,
                snoozeRequestId,
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                        PendingIntent.FLAG_IMMUTABLE
            )

            scheduleAlarm(
                context,
                triggerTime,
                snoozePendingIntent
            )

            NotificationManagerCompat.from(context).cancel(notificationId)

            return
        }

        // 일반 알람 수신 시 알림 표시
        showMedicineNotification(
            context = context,
            medicineName = medicineName,
            timeStr = timeStr,
            medicineType = medicineType,
            groupId = groupId,
            documentId = documentId,
            year = scheduleYear,
            month = scheduleMonth,
            day = scheduleDay,
            originalTimeStr = originalTimeStr,
            notificationId = if (notificationId != 0) notificationId else 1,
            baseId = baseId
        )
    }

    // 상태 필드 이름 생성
    private fun makeStatusKey(time: String): String {
        return "status_" + time
            .trim()
            .replace(":", "_")
            .replace(" ", "_")
    }

    // 복용 시간별 상태 저장
    private fun saveTimeStatus(
        docRef: com.google.firebase.firestore.DocumentReference,
        date: String,
        time: String,
        status: String
    ) {

        val statusKey = makeStatusKey(time)

        docRef.update(statusKey, status)
            .addOnSuccessListener {
                android.util.Log.d(
                    "MEDICATION_STATUS",
                    "저장 성공: $date / $time / $status"
                )
            }
            .addOnFailureListener { e ->
                android.util.Log.e(
                    "MEDICATION_STATUS",
                    "저장 실패: $date / $time / $status",
                    e
                )
            }
    }

    @SuppressLint("MissingPermission")
    private fun showMedicineNotification(
        context: Context,
        medicineName: String,
        timeStr: String,
        medicineType: String,
        groupId: String,
        documentId: String,
        year: Int,
        month: Int,
        day: Int,
        originalTimeStr: String,
        notificationId: Int,
        baseId: Int
    ) {

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val channel = NotificationChannel(
            CHANNEL_ID,
            "복약 알람",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "약 복용 시간 알림"
            enableLights(true)
            enableVibration(true)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
        }

        notificationManager.createNotificationChannel(channel)

        val clickIntent =
            Intent(context, HomeActivity::class.java).apply {
                flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
            }

        val contentPendingIntent = PendingIntent.getActivity(
            context,
            baseId,
            clickIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val completePI = createActionPendingIntent(
            context,
            ACTION_COMPLETE,
            baseId + 1,
            medicineName,
            timeStr,
            medicineType,
            groupId,
            documentId,
            year,
            month,
            day,
            originalTimeStr,
            notificationId
        )

        val snooze10PI = createActionPendingIntent(
            context,
            ACTION_SNOOZE_10,
            baseId + 2,
            medicineName,
            timeStr,
            medicineType,
            groupId,
            documentId,
            year,
            month,
            day,
            originalTimeStr,
            notificationId
        )

        val snooze30PI = createActionPendingIntent(
            context,
            ACTION_SNOOZE_30,
            baseId + 3,
            medicineName,
            timeStr,
            medicineType,
            groupId,
            documentId,
            year,
            month,
            day,
            originalTimeStr,
            notificationId
        )

        val skipPI = createActionPendingIntent(
            context,
            ACTION_SKIP,
            baseId + 4,
            medicineName,
            timeStr,
            medicineType,
            groupId,
            documentId,
            year,
            month,
            day,
            originalTimeStr,
            notificationId
        )

        val customLayout =
            RemoteViews(context.packageName, R.layout.notification_custom).apply {

                setTextViewText(
                    R.id.tvMessage,
                    "[$timeStr] $medicineName 복용해 주세요!"
                )

                setOnClickPendingIntent(R.id.btnComplete, completePI)
                setOnClickPendingIntent(R.id.btnSnooze10, snooze10PI)
                setOnClickPendingIntent(R.id.btnSnooze30, snooze30PI)
                setOnClickPendingIntent(R.id.btnSkip, skipPI)
            }

        val notification =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_pill)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(customLayout)
                .setCustomBigContentView(customLayout)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(contentPendingIntent)
                .setFullScreenIntent(contentPendingIntent, true)
                .setAutoCancel(true)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .build()

        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        try {
            NotificationManagerCompat.from(context)
                .notify(notificationId, notification)

            scheduleAutoDismiss(context, notificationId)

        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    // 알림 버튼 PendingIntent 생성
    private fun createActionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
        medicineName: String,
        timeStr: String,
        medicineType: String,
        groupId: String,
        documentId: String,
        year: Int,
        month: Int,
        day: Int,
        originalTimeStr: String,
        notificationId: Int
    ): PendingIntent {

        val intent =
            Intent(context, AlarmReceiver::class.java).apply {

                this.action = action

                putExtra("medicine_name", medicineName)
                putExtra("medicine_time", timeStr)
                putExtra("original_medicine_time", originalTimeStr)

                putExtra("medicine_type", medicineType)
                putExtra("group_id", groupId)
                putExtra("document_id", documentId)

                putExtra("schedule_year", year)
                putExtra("schedule_month", month)
                putExtra("schedule_day", day)

                putExtra("notification_id", notificationId)
            }

        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )
    }

    // 알림 자동 종료 예약
    private fun scheduleAutoDismiss(
        context: Context,
        notificationId: Int,
        targetElapsed: Long? = null
    ) {

        val prefs =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val startKey = KEY_AUTO_DISMISS_START + notificationId

        val startElapsed =
            if (targetElapsed == null) {
                val now = SystemClock.elapsedRealtime()
                prefs.edit().putLong(startKey, now).apply()
                now
            } else {
                targetElapsed
            }

        if (startElapsed < 0L) return

        val targetTime = startElapsed + AUTO_DISMISS_DELAY

        val remainingTime =
            targetTime - SystemClock.elapsedRealtime()

        if (remainingTime <= 0L) {
            NotificationManagerCompat.from(context).cancel(notificationId)
            prefs.edit().remove(startKey).apply()
            return
        }

        val dismissIntent =
            Intent(context, AlarmReceiver::class.java).apply {
                action = ACTION_AUTO_DISMISS
                putExtra("notification_id", notificationId)
            }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId * 100 + 5,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val triggerTime =
            System.currentTimeMillis() + remainingTime

        scheduleAlarm(context, triggerTime, pendingIntent)
    }

    // 자동 종료 알람 수신
    private fun handleAutoDismiss(
        context: Context,
        notificationId: Int
    ) {

        val sp =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val startKey = KEY_AUTO_DISMISS_START + notificationId

        val startElapsed = sp.getLong(startKey, -1L)

        if (startElapsed < 0L) return

        val elapsedTime =
            SystemClock.elapsedRealtime() - startElapsed

        if (elapsedTime >= AUTO_DISMISS_DELAY) {

            NotificationManagerCompat.from(context).cancel(notificationId)

            sp.edit().remove(startKey).apply()

        } else {

            scheduleAutoDismiss(
                context,
                notificationId,
                startElapsed
            )
        }
    }

    // 자동 종료 취소
    private fun cancelAutoDismiss(
        context: Context,
        notificationId: Int
    ) {

        val dismissIntent =
            Intent(context, AlarmReceiver::class.java).apply {
                action = ACTION_AUTO_DISMISS
            }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId * 100 + 5,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val alarmManager =
            context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_AUTO_DISMISS_START + notificationId)
            .apply()
    }

    // 알람 예약
    private fun scheduleAlarm(
        context: Context,
        triggerTime: Long,
        pendingIntent: PendingIntent
    ) {

        val alarmManager =
            context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

            if (alarmManager.canScheduleExactAlarms()) {

                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )

            } else {

                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
            }

        } else {

            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerTime,
                pendingIntent
            )
        }
    }
}
