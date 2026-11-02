
package com.example.myapplication

import android.Manifest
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
import java.util.Calendar
import java.util.Locale

class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_ALARM = "ACTION_ALARM"

        private const val ACTION_AUTO_DISMISS = "ACTION_AUTO_DISMISS"
        private const val ACTION_COMPLETE = "ACTION_COMPLETE"
        private const val ACTION_SKIP = "ACTION_SKIP"
        private const val ACTION_SNOOZE_10 = "ACTION_SNOOZE_10"
        private const val ACTION_SNOOZE_30 = "ACTION_SNOOZE_30"

        private const val AUTO_DISMISS_DELAY = 31 * 60 * 1000L

        private const val PREFS_NAME = "SchedulePrefs"
        private const val KEY_AUTO_DISMISS_START = "auto_dismiss_start_"

        private const val CHANNEL_ID = "MEDICINE_CHANNEL_ID"
    }

    override fun onReceive(context: Context, intent: Intent) {
        android.util.Log.d(
            "MED_ALARM_DEBUG",
            "extras=${intent.extras?.keySet()?.joinToString()}"
        )

        android.util.Log.d(
            "MED_ALARM_DEBUG",
            "component=${intent.component}, data=${intent.data}, flags=${intent.flags}"
        )

        val action = intent.action

        val medicineName =
            intent.getStringExtra("medicine_name") ?: ""

        val timeStr =
            intent.getStringExtra("medicine_time") ?: ""

        val notificationId =
            intent.getIntExtra("notification_id", 0)

        android.util.Log.d(
            "MED_ALARM_DEBUG",
            "onReceive: action=$action, id=$notificationId, time=$timeStr"
        )

        val medicineType =
            intent.getStringExtra("medicine_type") ?: "medicine"

        val scheduleYear =
            intent.getIntExtra(
                "schedule_year",
                Calendar.getInstance().get(Calendar.YEAR)
            )

        val scheduleMonth =
            intent.getIntExtra(
                "schedule_month",
                Calendar.getInstance().get(Calendar.MONTH) + 1
            )

        val scheduleDay =
            intent.getIntExtra(
                "schedule_day",
                Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
            )

        val groupId =
            intent.getStringExtra("group_id") ?: ""

        val baseId = notificationId * 10

        val prefs = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        val count = prefs.getInt("item_count", 0)

        // --------------------------------------------------
        // 1. 알림 표시 후 31분이 지나면 자동 해제
        // --------------------------------------------------
        if (action == ACTION_AUTO_DISMISS) {
            handleAutoDismiss(context, notificationId)
            return
        }

        // --------------------------------------------------
        // 2. 복용 완료
        // --------------------------------------------------
        if (action == ACTION_COMPLETE) {
            cancelAutoDismiss(context, notificationId)

            updateScheduleStatus(
                context = context,
                medicineName = medicineName,
                timeStr = timeStr,
                year = scheduleYear,
                month = scheduleMonth,
                day = scheduleDay,
                medicineType = medicineType,
                status = "완료"
            )

            NotificationManagerCompat.from(context)
                .cancel(notificationId)

            return
        }

        // --------------------------------------------------
        // 3. 복용 건너뛰기
        // --------------------------------------------------
        if (action == ACTION_SKIP) {
            cancelAutoDismiss(context, notificationId)

            updateScheduleStatus(
                context = context,
                medicineName = medicineName,
                timeStr = timeStr,
                year = scheduleYear,
                month = scheduleMonth,
                day = scheduleDay,
                medicineType = medicineType,
                status = "종료"
            )

            NotificationManagerCompat.from(context)
                .cancel(notificationId)

            return
        }

        // --------------------------------------------------
        // 4. 10분 / 30분 다시 알림
        // --------------------------------------------------
        if (
            action == ACTION_SNOOZE_10 ||
            action == ACTION_SNOOZE_30
        ) {
            cancelAutoDismiss(context, notificationId)

            val delayMinutes =
                if (action == ACTION_SNOOZE_10) 10 else 30

            val delayedCal = Calendar.getInstance().apply {
                add(Calendar.MINUTE, delayMinutes)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            val triggerTime = delayedCal.timeInMillis

            val dYear = delayedCal.get(Calendar.YEAR)
            val dMonth = delayedCal.get(Calendar.MONTH) + 1
            val dDay = delayedCal.get(Calendar.DAY_OF_MONTH)

            val dHour = delayedCal.get(Calendar.HOUR_OF_DAY)
            val dMinute = delayedCal.get(Calendar.MINUTE)

            val amPm = if (dHour < 12) "오전" else "오후"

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

            // 기존 일정의 시간과 날짜를 다시 알림 시각으로 갱신
            updateScheduleForSnooze(
                context = context,
                medicineName = medicineName,
                oldTime = timeStr,
                oldYear = scheduleYear,
                oldMonth = scheduleMonth,
                oldDay = scheduleDay,
                medicineType = medicineType,
                newTime = delayedTimeStr,
                newYear = dYear,
                newMonth = dMonth,
                newDay = dDay
            )

            val snoozeIntent = Intent(
                context,
                AlarmReceiver::class.java
            ).apply {
                this.action = ACTION_ALARM

                putExtra("medicine_name", medicineName)
                putExtra("medicine_time", delayedTimeStr)
                putExtra("medicine_type", medicineType)
                putExtra("group_id", groupId)

                putExtra("schedule_year", dYear)
                putExtra("schedule_month", dMonth)
                putExtra("schedule_day", dDay)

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
                context = context,
                triggerTime = triggerTime,
                pendingIntent = snoozePendingIntent
            )

            NotificationManagerCompat.from(context)
                .cancel(notificationId)

            return
        }

        // --------------------------------------------------
        // 5. 일반 복약 알림 표시
        // --------------------------------------------------
        showMedicineNotification(
            context = context,
            medicineName = medicineName,
            timeStr = timeStr,
            medicineType = medicineType,
            groupId = groupId,
            year = scheduleYear,
            month = scheduleMonth,
            day = scheduleDay,
            notificationId = notificationId,
            baseId = baseId
        )
    }

    // --------------------------------------------------
    // 복약 알림 표시
    // --------------------------------------------------
    private fun showMedicineNotification(
        context: Context,
        medicineName: String,
        timeStr: String,
        medicineType: String,
        groupId: String,
        year: Int,
        month: Int,
        day: Int,
        notificationId: Int,
        baseId: Int
    ) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE)
                    as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "복약 알람",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "약 복용 시간 알림"
            }

            notificationManager.createNotificationChannel(channel)
        }

        // 알림을 누르면 홈 화면으로 이동
        val clickIntent = Intent(
            context,
            HomeActivity::class.java
        ).apply {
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

        // 복용 완료
        val completePI = createActionPendingIntent(
            context = context,
            action = ACTION_COMPLETE,
            requestCode = baseId + 1,
            medicineName = medicineName,
            timeStr = timeStr,
            medicineType = medicineType,
            groupId = groupId,
            year = year,
            month = month,
            day = day,
            notificationId = notificationId
        )

        // 10분 다시 알림
        val snooze10PI = createActionPendingIntent(
            context = context,
            action = ACTION_SNOOZE_10,
            requestCode = baseId + 2,
            medicineName = medicineName,
            timeStr = timeStr,
            medicineType = medicineType,
            groupId = groupId,
            year = year,
            month = month,
            day = day,
            notificationId = notificationId
        )

        // 30분 다시 알림
        val snooze30PI = createActionPendingIntent(
            context = context,
            action = ACTION_SNOOZE_30,
            requestCode = baseId + 3,
            medicineName = medicineName,
            timeStr = timeStr,
            medicineType = medicineType,
            groupId = groupId,
            year = year,
            month = month,
            day = day,
            notificationId = notificationId
        )

        // 복용 건너뛰기
        val skipPI = createActionPendingIntent(
            context = context,
            action = ACTION_SKIP,
            requestCode = baseId + 4,
            medicineName = medicineName,
            timeStr = timeStr,
            medicineType = medicineType,
            groupId = groupId,
            year = year,
            month = month,
            day = day,
            notificationId = notificationId
        )

        val customLayout = RemoteViews(
            context.packageName,
            R.layout.notification_custom
        ).apply {
            setTextViewText(
                R.id.tvTitle,
                "💊 복약 알람"
            )

            setTextViewText(
                R.id.tvMessage,
                "[$timeStr] $medicineName 복용해 주세요!"
            )

            setOnClickPendingIntent(
                R.id.btnComplete,
                completePI
            )

            setOnClickPendingIntent(
                R.id.btnSnooze10,
                snooze10PI
            )

            setOnClickPendingIntent(
                R.id.btnSnooze30,
                snooze30PI
            )

            setOnClickPendingIntent(
                R.id.btnSkip,
                skipPI
            )
        }

        val notification = NotificationCompat.Builder(
            context,
            CHANNEL_ID
        )
            .setSmallIcon(R.drawable.bg_white_pill)
            .setStyle(
                NotificationCompat.DecoratedCustomViewStyle()
            )
            .setCustomContentView(customLayout)
            .setCustomBigContentView(customLayout)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)
            .build()

        // Android 13 이상 알림 권한 확인
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        android.util.Log.d(
            "MED_ALARM_DEBUG",
            "showNotification: id=$notificationId, time=$timeStr"
        )

        try {
            NotificationManagerCompat.from(context)
                .notify(notificationId, notification)

            // 알림이 실제 표시된 시점부터 31분 타이머 시작
            scheduleAutoDismiss(context, notificationId)

        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    // --------------------------------------------------
    // 액션 PendingIntent 생성
    // --------------------------------------------------
    private fun createActionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
        medicineName: String,
        timeStr: String,
        medicineType: String,
        groupId: String,
        year: Int,
        month: Int,
        day: Int,
        notificationId: Int
    ): PendingIntent {
        val intent = Intent(
            context,
            AlarmReceiver::class.java
        ).apply {
            this.action = action

            putExtra("medicine_name", medicineName)
            putExtra("medicine_time", timeStr)
            putExtra("medicine_type", medicineType)
            putExtra("group_id", groupId)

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

    // --------------------------------------------------
    // 일정 상태 변경
    // --------------------------------------------------
    private fun updateScheduleStatus(
        context: Context,
        medicineName: String,
        timeStr: String,
        year: Int,
        month: Int,
        day: Int,
        medicineType: String,
        status: String
    ) {
        val prefs = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        val count = prefs.getInt("item_count", 0)
        val editor = prefs.edit()

        for (i in 0 until count) {
            val title =
                prefs.getString("item_${i}_title", "") ?: ""

            val time =
                prefs.getString("item_${i}_time", "") ?: ""

            val savedType =
                prefs.getString("item_${i}_type", "") ?: ""

            val savedYear =
                prefs.getInt("item_${i}_year", -1)

            val savedMonth =
                prefs.getInt("item_${i}_month", -1)

            val savedDay =
                prefs.getInt("item_${i}_day", -1)

            if (
                title.trim() == medicineName.trim() &&
                time == timeStr &&
                savedYear == year &&
                savedMonth == month &&
                savedDay == day &&
                (medicineType.isBlank() || savedType == medicineType)
            ) {
                editor.putString(
                    "item_${i}_status",
                    status
                )
                break
            }
        }

        editor.apply()
    }

    // --------------------------------------------------
    // 다시 알림: 저장된 일정의 날짜와 시간 갱신
    // --------------------------------------------------
    private fun updateScheduleForSnooze(
        context: Context,
        medicineName: String,
        oldTime: String,
        oldYear: Int,
        oldMonth: Int,
        oldDay: Int,
        medicineType: String,
        newTime: String,
        newYear: Int,
        newMonth: Int,
        newDay: Int
    ) {
        val prefs = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        val count = prefs.getInt("item_count", 0)
        val editor = prefs.edit()

        for (i in 0 until count) {
            val title =
                prefs.getString("item_${i}_title", "") ?: ""

            val time =
                prefs.getString("item_${i}_time", "") ?: ""

            val savedType =
                prefs.getString("item_${i}_type", "") ?: ""

            val savedYear =
                prefs.getInt("item_${i}_year", -1)

            val savedMonth =
                prefs.getInt("item_${i}_month", -1)

            val savedDay =
                prefs.getInt("item_${i}_day", -1)

            if (
                title.trim() == medicineName.trim() &&
                time == oldTime &&
                savedYear == oldYear &&
                savedMonth == oldMonth &&
                savedDay == oldDay &&
                (medicineType.isBlank() || savedType == medicineType)
            ) {
                editor.putString(
                    "item_${i}_time",
                    newTime
                )

                editor.putInt(
                    "item_${i}_year",
                    newYear
                )

                editor.putInt(
                    "item_${i}_month",
                    newMonth
                )

                editor.putInt(
                    "item_${i}_day",
                    newDay
                )

                editor.putString(
                    "item_${i}_status",
                    "예정"
                )

                break
            }
        }

        editor.apply()
    }

    // --------------------------------------------------
    // 31분 자동 해제 예약
    // --------------------------------------------------
    private fun scheduleAutoDismiss(
        context: Context,
        notificationId: Int,
        targetElapsed: Long? = null
    ) {
        val alarmManager =
            context.getSystemService(Context.ALARM_SERVICE)
                    as AlarmManager

        val prefs = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        val startKey =
            KEY_AUTO_DISMISS_START + notificationId

        val startElapsed = if (targetElapsed == null) {
            val now = SystemClock.elapsedRealtime()

            prefs.edit()
                .putLong(startKey, now)
                .apply()

            now
        } else {
            prefs.getLong(startKey, -1L)
        }

        if (startElapsed < 0L) {
            return
        }

        val targetTime = targetElapsed
            ?: (startElapsed + AUTO_DISMISS_DELAY)

        val remainingTime =
            targetTime - SystemClock.elapsedRealtime()

        if (remainingTime <= 0L) {
            NotificationManagerCompat.from(context)
                .cancel(notificationId)

            prefs.edit()
                .remove(startKey)
                .apply()

            return
        }

        val dismissIntent = Intent(
            context,
            AlarmReceiver::class.java
        ).apply {
            action = ACTION_AUTO_DISMISS
            putExtra("notification_id", notificationId)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 5,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val triggerTime =
            System.currentTimeMillis() + remainingTime

        scheduleAlarm(
            context,
            triggerTime,
            pendingIntent
        )
    }

    // --------------------------------------------------
    // 자동 해제 처리
    // --------------------------------------------------
    private fun handleAutoDismiss(
        context: Context,
        notificationId: Int
    ) {
        val prefs = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        val startKey =
            KEY_AUTO_DISMISS_START + notificationId

        val startElapsed =
            prefs.getLong(startKey, -1L)

        if (startElapsed < 0L) {
            return
        }

        val elapsedTime =
            SystemClock.elapsedRealtime() - startElapsed

        if (elapsedTime >= AUTO_DISMISS_DELAY) {
            NotificationManagerCompat.from(context)
                .cancel(notificationId)

            prefs.edit()
                .remove(startKey)
                .apply()
        } else {
            scheduleAutoDismiss(
                context = context,
                notificationId = notificationId,
                targetElapsed = startElapsed + AUTO_DISMISS_DELAY
            )
        }
    }

    // --------------------------------------------------
    // 자동 해제 예약 취소
    // --------------------------------------------------
    private fun cancelAutoDismiss(
        context: Context,
        notificationId: Int
    ) {
        val dismissIntent = Intent(
            context,
            AlarmReceiver::class.java
        ).apply {
            action = ACTION_AUTO_DISMISS
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId * 10 + 5,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val alarmManager =
            context.getSystemService(Context.ALARM_SERVICE)
                    as AlarmManager

        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()

        context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        ).edit()
            .remove(KEY_AUTO_DISMISS_START + notificationId)
            .apply()
    }

    // --------------------------------------------------
    // 알람 예약
    // --------------------------------------------------
    private fun scheduleAlarm(
        context: Context,
        triggerTime: Long,
        pendingIntent: PendingIntent
    ) {
        val alarmManager =
            context.getSystemService(Context.ALARM_SERVICE)
                    as AlarmManager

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
