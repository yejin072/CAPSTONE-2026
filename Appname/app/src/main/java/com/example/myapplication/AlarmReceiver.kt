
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
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_ALARM =
            "com.example.myapplication.ACTION_ALARM"

        private const val ACTION_AUTO_DISMISS = "ACTION_AUTO_DISMISS"
        private const val ACTION_COMPLETE = "ACTION_COMPLETE"
        private const val ACTION_SKIP = "ACTION_SKIP"
        private const val ACTION_SNOOZE_10 = "ACTION_SNOOZE_10"
        private const val ACTION_SNOOZE_30 = "ACTION_SNOOZE_30"

        private const val AUTO_DISMISS_DELAY = 30 * 60 * 1000L

        private const val PREFS_NAME = "SchedulePrefs"
        private const val KEY_AUTO_DISMISS_START = "auto_dismiss_start_"

        private const val CHANNEL_ID = "MEDICINE_CHANNEL_ID_ALARM_V3"
    }

    override fun onReceive(context: Context, intent: Intent) {

        val action = intent.action

        val medicineName =
            intent.getStringExtra("medicine_name") ?: "약"

        val timeStr =
            intent.getStringExtra("medicine_time") ?: ""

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

        // 30분 뒤 자동 종료 처리
        if (action == ACTION_AUTO_DISMISS) {
            handleAutoDismiss(context, notificationId)
            return
        }

        val db = FirebaseFirestore.getInstance()

        val docRef =
            if (documentId.isNotBlank()) {
                db.collection("medicationsSchedules")
                    .document(documentId)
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

        // =====================================
        // 복용 완료
        // =====================================

        if (action == ACTION_COMPLETE) {

            stopAlarmSound(context)
            cancelAutoDismiss(context, notificationId)

            if (docRef != null && timeStr.isNotBlank()) {
                saveTimeStatus(
                    docRef,
                    scheduleDate,
                    timeStr,
                    "COMPLETED"
                )
            }

            NotificationManagerCompat.from(context)
                .cancel(notificationId)

            Log.d(
                "MEDICATION_STATUS",
                "복용 완료 처리: $scheduleDate / $timeStr"
            )

            return
        }

        // =====================================
        // 복용 건너뛰기
        // =====================================

        if (action == ACTION_SKIP) {

            stopAlarmSound(context)
            cancelAutoDismiss(context, notificationId)

            if (docRef != null && timeStr.isNotBlank()) {
                saveTimeStatus(
                    docRef,
                    scheduleDate,
                    timeStr,
                    "SKIPPED"
                )
            }

            NotificationManagerCompat.from(context)
                .cancel(notificationId)

            return
        }

        // =====================================
        // 10분 / 30분 뒤 다시 알림
        // =====================================

        if (
            action == ACTION_SNOOZE_10 ||
            action == ACTION_SNOOZE_30
        ) {

            stopAlarmSound(context)
            cancelAutoDismiss(context, notificationId)

            val delayMinutes =
                if (action == ACTION_SNOOZE_10) 10 else 30

            val delayedCal = Calendar.getInstance().apply {
                add(Calendar.MINUTE, delayMinutes)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            val delayedTimeStr =
                formatCalendarTime(delayedCal)

            val newScheduleDate = SimpleDateFormat(
                "yyyy-MM-dd",
                Locale.KOREA
            ).format(delayedCal.time)

            val oldStatusKey = makeStatusKey(timeStr)
            val newStatusKey = makeStatusKey(delayedTimeStr)

            val snoozeNotificationId =
                if (notificationId != 0) notificationId else 1

            if (docRef != null) {

                db.runTransaction { transaction ->

                    val snapshot = transaction.get(docRef)

                    if (!snapshot.exists()) {
                        throw IllegalStateException(
                            "일정 문서를 찾을 수 없습니다."
                        )
                    }

                    val dailyOverrides =
                        getUpdatedDailyAlarmOverrides(
                            existingData = snapshot.get(
                                "dailyAlarmOverrides"
                            ),
                            date = newScheduleDate,
                            originalTime = originalTimeStr,
                            delayedTime = delayedTimeStr
                        )

                    val dailyStatus =
                        getUpdatedDailyStatus(
                            existingData = snapshot.get("dailyStatus"),
                            oldDate = scheduleDate,
                            oldTime = timeStr,
                            oldStatus = "DELAYED",
                            newDate = newScheduleDate,
                            newTime = delayedTimeStr,
                            newStatus = "EXPECTED"
                        )

                    val updates = hashMapOf<String, Any>(
                        "dailyAlarmOverrides" to dailyOverrides,
                        "dailyStatus" to dailyStatus,
                        oldStatusKey to "DELAYED",
                        newStatusKey to "EXPECTED"
                    )

                    transaction.update(docRef, updates)

                    null

                }.addOnSuccessListener {

                    Log.d(
                        "SNOOZE",
                        "날짜별 알람 변경 성공: " +
                                "$newScheduleDate / " +
                                "$originalTimeStr → $delayedTimeStr"
                    )

                    cancelScheduledAlarm(
                        context = context,
                        documentId = documentId,
                        date = newScheduleDate,
                        time = originalTimeStr
                    )

                    scheduleSnoozeAlarm(
                        context = context,
                        medicineName = medicineName,
                        delayedTimeStr = delayedTimeStr,
                        medicineType = medicineType,
                        groupId = groupId,
                        documentId = documentId,
                        delayedCal = delayedCal,
                        originalTimeStr = originalTimeStr,
                        notificationId = snoozeNotificationId
                    )

                    NotificationManagerCompat.from(context)
                        .cancel(notificationId)

                }.addOnFailureListener { e ->

                    Log.e(
                        "SNOOZE",
                        "날짜별 알람 변경 실패",
                        e
                    )

                    NotificationManagerCompat.from(context)
                        .cancel(notificationId)
                }

            } else {

                scheduleSnoozeAlarm(
                    context = context,
                    medicineName = medicineName,
                    delayedTimeStr = delayedTimeStr,
                    medicineType = medicineType,
                    groupId = groupId,
                    documentId = documentId,
                    delayedCal = delayedCal,
                    originalTimeStr = originalTimeStr,
                    notificationId = snoozeNotificationId
                )

                NotificationManagerCompat.from(context)
                    .cancel(notificationId)
            }

            return
        }

        // =====================================
        // 일반 알람 수신
        // =====================================

        if (action == ACTION_ALARM) {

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
                notificationId = if (notificationId != 0) {
                    notificationId
                } else {
                    1
                },
                baseId = baseId
            )
        }
    }

    // =====================================
    // 알람 소리 재생 서비스 시작
    // =====================================

    private fun startAlarmSoundService(context: Context) {

        val intent = Intent(
            context,
            AlarmSoundService::class.java
        ).apply {
            action = AlarmSoundService.ACTION_PLAY
        }

        try {

            ContextCompat.startForegroundService(
                context,
                intent
            )

            Log.d(
                "MEDICINE_SOUND",
                "알람 소리 서비스 실행 요청"
            )

        } catch (e: Exception) {

            Log.e(
                "MEDICINE_SOUND",
                "알람 소리 서비스 실행 실패",
                e
            )
        }
    }

    // =====================================
    // 알람 소리 재생 서비스 중단
    // =====================================

    private fun stopAlarmSound(context: Context) {

        val intent = Intent(
            context,
            AlarmSoundService::class.java
        )

        try {

            context.stopService(intent)

            Log.d(
                "MEDICINE_SOUND",
                "알람 소리 서비스 중단 요청"
            )

        } catch (e: Exception) {

            Log.e(
                "MEDICINE_SOUND",
                "알람 소리 서비스 중단 실패",
                e
            )
        }
    }

    // =====================================
    // 시간 포맷
    // =====================================

    private fun formatCalendarTime(calendar: Calendar): String {

        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)

        val amPm =
            if (hour < 12) "오전" else "오후"

        val hour12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }

        return String.format(
            Locale.KOREA,
            "%s %02d:%02d",
            amPm,
            hour12,
            minute
        )
    }

    // =====================================
    // 알람 ID 생성
    // =====================================

    private fun createAlarmId(
        documentId: String,
        date: String,
        time: String
    ): Int {

        return (
                ("$documentId|$date|$time")
                    .hashCode()
                    .and(0x7FFFFFFF) % 1_000_000
                ) + 1
    }

    // =====================================
    // 기존 예약 알람 취소
    // =====================================

    private fun cancelScheduledAlarm(
        context: Context,
        documentId: String,
        date: String,
        time: String
    ) {

        if (
            documentId.isBlank() ||
            date.isBlank() ||
            time.isBlank()
        ) {
            Log.w(
                "SNOOZE",
                "기존 알람 취소 생략: 문서 ID, 날짜 또는 시간이 비어 있습니다."
            )
            return
        }

        val alarmId = createAlarmId(
            documentId,
            date,
            time
        )

        val alarmIntent = Intent(
            context,
            AlarmReceiver::class.java
        ).apply {
            action = ACTION_ALARM
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarmId,
            alarmIntent,
            PendingIntent.FLAG_NO_CREATE or
                    PendingIntent.FLAG_IMMUTABLE
        )

        if (pendingIntent != null) {

            val alarmManager =
                context.getSystemService(
                    Context.ALARM_SERVICE
                ) as AlarmManager

            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()

            Log.d(
                "SNOOZE",
                "기존 기본 알람 취소: $date / $time / ID=$alarmId"
            )

        } else {

            Log.d(
                "SNOOZE",
                "취소할 기존 기본 알람 없음: $date / $time / ID=$alarmId"
            )
        }
    }

    // =====================================
    // 스누즈 알람 예약
    // =====================================

    private fun scheduleSnoozeAlarm(
        context: Context,
        medicineName: String,
        delayedTimeStr: String,
        medicineType: String,
        groupId: String,
        documentId: String,
        delayedCal: Calendar,
        originalTimeStr: String,
        notificationId: Int
    ) {

        val delayedDateKey = SimpleDateFormat(
            "yyyy-MM-dd",
            Locale.KOREA
        ).format(delayedCal.time)

        val snoozeIntent = Intent(
            context,
            AlarmReceiver::class.java
        ).apply {

            action = ACTION_ALARM

            putExtra("medicine_name", medicineName)
            putExtra("medicine_time", delayedTimeStr)
            putExtra("original_medicine_time", originalTimeStr)
            putExtra("medicine_type", medicineType)
            putExtra("group_id", groupId)
            putExtra("document_id", documentId)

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

        val snoozeAlarmId =
            if (documentId.isNotBlank()) {
                createAlarmId(
                    documentId,
                    delayedDateKey,
                    delayedTimeStr
                )
            } else {
                notificationId
            }

        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            snoozeAlarmId,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        scheduleAlarm(
            context,
            delayedCal.timeInMillis,
            snoozePendingIntent
        )

        Log.d(
            "SNOOZE",
            "스누즈 알람 예약: " +
                    "$delayedDateKey / $delayedTimeStr / " +
                    "알람 ID=$snoozeAlarmId / " +
                    "알림 ID=$notificationId"
        )
    }

    // =====================================
    // 상태 필드 이름
    // =====================================

    private fun makeStatusKey(time: String): String {

        return "status_" + time
            .trim()
            .replace(":", "_")
            .replace(" ", "_")
    }

    // =====================================
    // 날짜별 알람 변경 정보
    // =====================================

    private fun getUpdatedDailyAlarmOverrides(
        existingData: Any?,
        date: String,
        originalTime: String,
        delayedTime: String
    ): MutableMap<String, Any> {

        val result = mutableMapOf<String, Any>()

        val existing = existingData as? Map<*, *>

        existing?.forEach { (dateKey, value) ->

            val dateString =
                dateKey as? String ?: return@forEach

            val timeMap =
                value as? Map<*, *> ?: return@forEach

            val copiedMap = mutableMapOf<String, Any>()

            timeMap.forEach inner@{ (timeKey, timeValue) ->

                val key = timeKey as? String ?: return@inner
                val valueString = timeValue as? String ?: return@inner

                copiedMap[key] = valueString
            }

            result[dateString] = copiedMap
        }

        val dateMap =
            (result[date] as? MutableMap<String, Any>)
                ?: mutableMapOf()

        dateMap[originalTime] = delayedTime
        result[date] = dateMap

        return result
    }

    // =====================================
    // 날짜별 복용 상태
    // =====================================

    private fun getUpdatedDailyStatus(
        existingData: Any?,
        oldDate: String,
        oldTime: String,
        oldStatus: String,
        newDate: String,
        newTime: String,
        newStatus: String
    ): MutableMap<String, Any> {

        val result = mutableMapOf<String, Any>()

        val existing = existingData as? Map<*, *>

        existing?.forEach { (dateKey, value) ->

            val date =
                dateKey as? String ?: return@forEach

            val timeMap =
                value as? Map<*, *> ?: return@forEach

            val copiedMap = mutableMapOf<String, Any>()

            timeMap.forEach inner@{ (timeKey, statusValue) ->

                val time = timeKey as? String ?: return@inner
                val status = statusValue as? String ?: return@inner

                copiedMap[time] = status
            }

            result[date] = copiedMap
        }

        val oldDateMap =
            (result[oldDate] as? MutableMap<String, Any>)
                ?: mutableMapOf()

        oldDateMap[oldTime] = oldStatus
        result[oldDate] = oldDateMap

        val newDateMap =
            (result[newDate] as? MutableMap<String, Any>)
                ?: mutableMapOf()

        newDateMap[newTime] = newStatus
        result[newDate] = newDateMap

        return result
    }

    // =====================================
    // 복용 상태 저장
    // =====================================

    private fun saveTimeStatus(
        docRef: DocumentReference,
        date: String,
        time: String,
        status: String
    ) {

        val statusKey = makeStatusKey(time)

        FirebaseFirestore.getInstance()
            .runTransaction { transaction ->

                val snapshot = transaction.get(docRef)

                if (!snapshot.exists()) {
                    throw IllegalStateException(
                        "일정 문서를 찾을 수 없습니다."
                    )
                }

                val dailyStatus =
                    getUpdatedDailyStatus(
                        existingData = snapshot.get("dailyStatus"),
                        oldDate = date,
                        oldTime = time,
                        oldStatus = status,
                        newDate = date,
                        newTime = time,
                        newStatus = status
                    )

                val updates = hashMapOf<String, Any>(
                    "dailyStatus" to dailyStatus,
                    statusKey to status
                )

                transaction.update(docRef, updates)

                null

            }.addOnSuccessListener {

                Log.d(
                    "MEDICATION_STATUS",
                    "저장 성공: $date / $time / $status"
                )

            }.addOnFailureListener { e ->

                Log.e(
                    "MEDICATION_STATUS",
                    "저장 실패: $date / $time / $status",
                    e
                )
            }
    }

    // =====================================
    // 복약 알림 표시
    // =====================================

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

        // 최초 알람과 스누즈 알람 모두 소리 서비스 시작
        startAlarmSoundService(context)

        val notificationManager =
            context.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager

        val channel = NotificationChannel(
            CHANNEL_ID,
            "복약 알람",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {

            description = "약 복용 시간 알림"

            // 시스템 알림음은 끄고 별도 서비스에서 소리 재생
            setSound(null, null)

            // 알림 진동 활성화
            enableVibration(true)

            lockscreenVisibility =
                NotificationCompat.VISIBILITY_PUBLIC
        }

        notificationManager.createNotificationChannel(channel)

        // =====================================
        // 다크 모드 / 라이트 모드 글자색 설정
        // =====================================

        val isDarkMode =
            (context.resources.configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES

        val textColor =
            if (isDarkMode) {
                Color.WHITE
            } else {
                Color.BLACK
            }

        // =====================================
        // 알림 클릭 시 홈 화면 이동
        // =====================================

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

        // =====================================
        // 알림 버튼 PendingIntent
        // =====================================

        val completePI = createActionPendingIntent(
            context, ACTION_COMPLETE, baseId + 1,
            medicineName, timeStr, medicineType,
            groupId, documentId, year, month, day,
            originalTimeStr, notificationId
        )

        val snooze10PI = createActionPendingIntent(
            context, ACTION_SNOOZE_10, baseId + 2,
            medicineName, timeStr, medicineType,
            groupId, documentId, year, month, day,
            originalTimeStr, notificationId
        )

        val snooze30PI = createActionPendingIntent(
            context, ACTION_SNOOZE_30, baseId + 3,
            medicineName, timeStr, medicineType,
            groupId, documentId, year, month, day,
            originalTimeStr, notificationId
        )

        val skipPI = createActionPendingIntent(
            context, ACTION_SKIP, baseId + 4,
            medicineName, timeStr, medicineType,
            groupId, documentId, year, month, day,
            originalTimeStr, notificationId
        )

        // =====================================
        // 커스텀 알림 레이아웃
        // =====================================

        val customLayout = RemoteViews(
            context.packageName,
            R.layout.notification_custom
        ).apply {

            setTextViewText(
                R.id.tvMessage,
                "[$timeStr] $medicineName 복용해 주세요!"
            )

            // 다크 모드 / 라이트 모드에 따라 글자색 변경
            setTextColor(
                R.id.tvTitle,
                textColor
            )

            setTextColor(
                R.id.tvMessage,
                textColor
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


// =====================================
// 알림 생성
// =====================================

        val notification = NotificationCompat.Builder(
            context,
            CHANNEL_ID
        )
            .setSmallIcon(R.drawable.ic_pill)
            .setStyle(
                NotificationCompat.DecoratedCustomViewStyle()
            )
            .setCustomContentView(customLayout)
            .setCustomBigContentView(customLayout)

            // 상단 팝업 표시를 위한 높은 우선순위
            .setPriority(NotificationCompat.PRIORITY_HIGH)

            // 복약 알림으로 분류
            .setCategory(NotificationCompat.CATEGORY_ALARM)

            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentPendingIntent)

            // 상단 팝업에서도 커스텀 레이아웃 사용
            .setCustomHeadsUpContentView(customLayout)

            .setAutoCancel(true)

            // setSilent(true)는 사용하지 않음
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE)

            .build()

// =====================================
// 알림 권한 및 채널 확인
// =====================================

        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(
                "MEDICINE_NOTIFICATION",
                "알림 권한 없음"
            )
            return
        }

        try {

            val notificationCompat =
                NotificationManagerCompat.from(context)

            val channelImportance =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    notificationManager
                        .getNotificationChannel(CHANNEL_ID)
                        ?.importance
                } else {
                    null
                }

            Log.d(
                "MEDICINE_NOTIFICATION",
                "알림 허용 여부: ${notificationCompat.areNotificationsEnabled()}, " +
                        "채널 중요도: $channelImportance"
            )

            if (!notificationCompat.areNotificationsEnabled()) {
                Log.e(
                    "MEDICINE_NOTIFICATION",
                    "앱 알림이 비활성화되어 있습니다."
                )
                return
            }

            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                channelImportance == NotificationManager.IMPORTANCE_NONE
            ) {
                Log.e(
                    "MEDICINE_NOTIFICATION",
                    "복약 알림 채널이 차단되어 있습니다."
                )
                return
            }

            notificationCompat.notify(
                notificationId,
                notification
            )

            Log.d(
                "MEDICINE_NOTIFICATION",
                "복약 알림 등록 성공: ID=$notificationId"
            )

            scheduleAutoDismiss(context, notificationId)

        } catch (e: Exception) {

            Log.e(
                "MEDICINE_NOTIFICATION",
                "알림 표시 실패",
                e
            )
        }


        // Android 13 이상 알림 권한 확인
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(
                "MEDICINE_NOTIFICATION",
                "알림 권한 없음. 별도 알람 소리는 재생 요청됨."
            )
            return
        }

        try {

            NotificationManagerCompat.from(context)
                .notify(notificationId, notification)

            scheduleAutoDismiss(context, notificationId)

        } catch (e: SecurityException) {

            Log.e(
                "MEDICINE_NOTIFICATION",
                "알림 표시 권한 오류",
                e
            )
        }
    }

    // =====================================
    // 알림 버튼 PendingIntent
    // =====================================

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

        val intent = Intent(
            context,
            AlarmReceiver::class.java
        ).apply {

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

    // =====================================
    // 자동 종료 예약
    // =====================================

    private fun scheduleAutoDismiss(
        context: Context,
        notificationId: Int,
        targetElapsed: Long? = null
    ) {

        val prefs = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

        val startKey =
            KEY_AUTO_DISMISS_START + notificationId

        val startElapsed =
            if (targetElapsed == null) {

                val now = SystemClock.elapsedRealtime()

                prefs.edit()
                    .putLong(startKey, now)
                    .apply()

                now

            } else {
                targetElapsed
            }

        if (startElapsed < 0L) return

        val targetTime =
            startElapsed + AUTO_DISMISS_DELAY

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

            putExtra(
                "notification_id",
                notificationId
            )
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

        scheduleAlarm(
            context,
            triggerTime,
            pendingIntent
        )
    }

    // =====================================
    // 자동 종료 수신
    // =====================================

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

        if (startElapsed < 0L) return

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
                context,
                notificationId,
                startElapsed
            )
        }
    }

    // =====================================
    // 자동 종료 취소
    // =====================================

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
            notificationId * 100 + 5,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val alarmManager =
            context.getSystemService(
                Context.ALARM_SERVICE
            ) as AlarmManager

        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()

        context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )
            .edit()
            .remove(KEY_AUTO_DISMISS_START + notificationId)
            .apply()
    }

    // =====================================
    // 알람 예약
    // =====================================

    private fun scheduleAlarm(
        context: Context,
        triggerTime: Long,
        pendingIntent: PendingIntent
    ) {

        val alarmManager =
            context.getSystemService(
                Context.ALARM_SERVICE
            ) as AlarmManager

        try {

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

        } catch (e: SecurityException) {

            Log.e(
                "MEDICINE_ALARM",
                "정확한 알람 권한 오류",
                e
            )

            try {

                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )

            } catch (fallbackError: Exception) {

                Log.e(
                    "MEDICINE_ALARM",
                    "알람 예약 실패",
                    fallbackError
                )
            }
        }
    }
}
