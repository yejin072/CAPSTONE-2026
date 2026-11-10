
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

        private const val TAG_SNOOZE = "SNOOZE_DEBUG"
        private const val TAG_ALARM = "MEDICINE_ALARM"
        private const val TAG_NOTIFICATION = "MEDICINE_NOTIFICATION"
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

        Log.d(
            TAG_ALARM,
            "AlarmReceiver 수신: action=$action, " +
                    "time=$timeStr, notificationId=$notificationId, " +
                    "documentId=$documentId"
        )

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

        /*
         * 최초 알람이 예정되어 있던 날짜.
         *
         * 일반 반복 알람에서는 scheduleDate를 사용하고,
         * 스누즈 알람에서는 전달받은 original_schedule_date를 사용한다.
         *
         * 따라서 자정을 넘어 스누즈하더라도 최초 날짜가 유지된다.
         */
        val originalScheduleDate =
            intent.getStringExtra("original_schedule_date")
                ?: scheduleDate

        // =====================================
        // 복용 완료
        // =====================================

        if (action == ACTION_COMPLETE) {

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

            Log.d(TAG_ALARM, "복용 완료: $timeStr")
            return
        }

        // =====================================
        // 복용 건너뛰기
        // =====================================

        if (action == ACTION_SKIP) {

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

            Log.d(TAG_ALARM, "복용 건너뛰기: $timeStr")
            return
        }

        // =====================================
        // 10분 / 30분 뒤 다시 알림
        // =====================================

        if (
            action == ACTION_SNOOZE_10 ||
            action == ACTION_SNOOZE_30
        ) {

            cancelAutoDismiss(context, notificationId)

            val delayMinutes =
                if (action == ACTION_SNOOZE_10) 10 else 30

            // 버튼을 누른 현재 시각을 기준으로 계산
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

            Log.d(
                TAG_SNOOZE,
                "스누즈 버튼 클릭: " +
                        "기존=$timeStr, 변경=$delayedTimeStr, " +
                        "원래 날짜=$originalScheduleDate, " +
                        "실제 예약 날짜=$newScheduleDate"
            )

            if (docRef != null) {

                val pendingResult = goAsync()

                db.runTransaction { transaction ->

                    val snapshot = transaction.get(docRef)

                    if (!snapshot.exists()) {
                        throw IllegalStateException(
                            "일정 문서를 찾을 수 없습니다."
                        )
                    }

                    /*
                     * 중요:
                     * 변경 정보는 최초 알람 날짜에 저장한다.
                     * 실제 스누즈 예약 날짜(newScheduleDate)와
                     * 최초 알람 날짜(originalScheduleDate)는 다를 수 있다.
                     */
                    val dailyOverrides =
                        getUpdatedDailyAlarmOverrides(
                            existingData = snapshot.get(
                                "dailyAlarmOverrides"
                            ),
                            date = originalScheduleDate,
                            originalTime = originalTimeStr,
                            delayedTime = delayedTimeStr
                        )

                    /*
                     * 복용 상태는 실제 알람이 울렸던 날짜와
                     * 새 알람이 예약된 날짜를 기준으로 관리한다.
                     */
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

                    // alarms / scheduleTime은 변경하지 않는다.
                    transaction.update(docRef, updates)

                    null

                }.addOnSuccessListener {

                    Log.d(
                        TAG_SNOOZE,
                        "Firestore 스누즈 저장 성공: " +
                                "$originalScheduleDate / " +
                                "$originalTimeStr → $delayedTimeStr"
                    )

                    try {

                        val scheduled = scheduleSnoozeAlarm(
                            context = context,
                            medicineName = medicineName,
                            delayedTimeStr = delayedTimeStr,
                            medicineType = medicineType,
                            groupId = groupId,
                            documentId = documentId,
                            delayedCal = delayedCal,
                            originalTimeStr = originalTimeStr,
                            originalScheduleDate = originalScheduleDate,
                            notificationId = snoozeNotificationId
                        )

                        if (scheduled) {
                            Log.d(
                                TAG_SNOOZE,
                                "스누즈 알람 예약 완료: $delayedTimeStr"
                            )
                        } else {
                            Log.e(
                                TAG_SNOOZE,
                                "스누즈 알람 예약 실패: $delayedTimeStr"
                            )
                        }

                        NotificationManagerCompat.from(context)
                            .cancel(notificationId)

                    } catch (e: Exception) {

                        Log.e(
                            TAG_SNOOZE,
                            "스누즈 알람 예약 중 예외 발생",
                            e
                        )

                    } finally {
                        pendingResult.finish()
                    }

                }.addOnFailureListener { e ->

                    Log.e(
                        TAG_SNOOZE,
                        "Firestore 스누즈 저장 실패",
                        e
                    )

                    NotificationManagerCompat.from(context)
                        .cancel(notificationId)

                    pendingResult.finish()
                }

            } else {

                Log.w(
                    TAG_SNOOZE,
                    "documentId가 없어 Firestore 저장 없이 알람 예약"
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
                    originalScheduleDate = originalScheduleDate,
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

            Log.d(
                TAG_ALARM,
                "복약 알람 실행: $medicineName / $timeStr / ID=$notificationId"
            )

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
                originalScheduleDate = originalScheduleDate,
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
        originalScheduleDate: String,
        notificationId: Int
    ): Boolean {

        val snoozeIntent = Intent(
            context,
            AlarmReceiver::class.java
        ).apply {

            action = ACTION_ALARM

            putExtra("medicine_name", medicineName)
            putExtra("medicine_time", delayedTimeStr)
            putExtra("original_medicine_time", originalTimeStr)
            putExtra("original_schedule_date", originalScheduleDate)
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

        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        Log.d(
            TAG_SNOOZE,
            """
            스누즈 예약 시도
            약 이름: $medicineName
            기존 시간: $originalTimeStr
            원래 날짜: $originalScheduleDate
            변경 시간: $delayedTimeStr
            notificationId: $notificationId
            예약 시각: ${delayedCal.time}
            현재 시각: ${Calendar.getInstance().time}
            """.trimIndent()
        )

        val success = scheduleAlarm(
            context,
            delayedCal.timeInMillis,
            snoozePendingIntent
        )

        Log.d(
            TAG_SNOOZE,
            "스누즈 예약 결과: success=$success, " +
                    "time=$delayedTimeStr, ID=$notificationId"
        )

        return success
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
    // dailyAlarmOverrides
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
        originalScheduleDate: String,
        notificationId: Int,
        baseId: Int
    ) {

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
            enableLights(true)
            enableVibration(true)

            lockscreenVisibility =
                NotificationCompat.VISIBILITY_PUBLIC
        }

        notificationManager.createNotificationChannel(channel)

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

        val completePI = createActionPendingIntent(
            context, ACTION_COMPLETE, baseId + 1,
            medicineName, timeStr, medicineType,
            groupId, documentId, year, month, day,
            originalTimeStr, originalScheduleDate, notificationId
        )

        val snooze10PI = createActionPendingIntent(
            context, ACTION_SNOOZE_10, baseId + 2,
            medicineName, timeStr, medicineType,
            groupId, documentId, year, month, day,
            originalTimeStr, originalScheduleDate, notificationId
        )

        val snooze30PI = createActionPendingIntent(
            context, ACTION_SNOOZE_30, baseId + 3,
            medicineName, timeStr, medicineType,
            groupId, documentId, year, month, day,
            originalTimeStr, originalScheduleDate, notificationId
        )

        val skipPI = createActionPendingIntent(
            context, ACTION_SKIP, baseId + 4,
            medicineName, timeStr, medicineType,
            groupId, documentId, year, month, day,
            originalTimeStr, originalScheduleDate, notificationId
        )

        val customLayout = RemoteViews(
            context.packageName,
            R.layout.notification_custom
        ).apply {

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
            .setSmallIcon(R.drawable.ic_pill)
            .setStyle(
                NotificationCompat.DecoratedCustomViewStyle()
            )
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

            Log.e(
                TAG_NOTIFICATION,
                "알림 표시 실패: POST_NOTIFICATIONS 권한 없음"
            )

            return
        }

        try {

            NotificationManagerCompat.from(context)
                .notify(notificationId, notification)

            Log.d(
                TAG_NOTIFICATION,
                "복약 알림 표시 성공: $timeStr / ID=$notificationId"
            )

            scheduleAutoDismiss(context, notificationId)

        } catch (e: SecurityException) {

            Log.e(
                TAG_NOTIFICATION,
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
        originalScheduleDate: String,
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
            putExtra("original_schedule_date", originalScheduleDate)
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

            Log.d(
                TAG_NOTIFICATION,
                "자동 종료 실행: ID=$notificationId"
            )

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
    ): Boolean {

        val alarmManager =
            context.getSystemService(
                Context.ALARM_SERVICE
            ) as AlarmManager

        val now = System.currentTimeMillis()

        Log.d(
            TAG_ALARM,
            "알람 예약 요청: 현재=${Calendar.getInstance().time}, " +
                    "예약=${Calendar.getInstance().apply {
                        timeInMillis = triggerTime
                    }.time}, 남은 시간=${triggerTime - now}ms"
        )

        if (triggerTime <= now) {

            Log.e(
                TAG_ALARM,
                "알람 예약 실패: 예약 시간이 이미 지났습니다."
            )

            return false
        }

        return try {

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

                val exactAllowed =
                    alarmManager.canScheduleExactAlarms()

                Log.d(
                    TAG_ALARM,
                    "정확한 알람 권한: $exactAllowed"
                )

                if (exactAllowed) {

                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTime,
                        pendingIntent
                    )

                    Log.d(
                        TAG_ALARM,
                        "정확한 알람 예약 성공"
                    )

                } else {

                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTime,
                        pendingIntent
                    )

                    Log.w(
                        TAG_ALARM,
                        "정확한 알람 권한 없음: 일반 알람으로 예약"
                    )
                }

            } else {

                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )

                Log.d(
                    TAG_ALARM,
                    "정확한 알람 예약 성공 (Android S 미만)"
                )
            }

            true

        } catch (e: SecurityException) {

            Log.e(
                TAG_ALARM,
                "정확한 알람 예약 권한 오류",
                e
            )

            try {

                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )

                Log.w(
                    TAG_ALARM,
                    "일반 알람으로 대체 예약 성공"
                )

                true

            } catch (fallbackError: Exception) {

                Log.e(
                    TAG_ALARM,
                    "대체 알람 예약도 실패",
                    fallbackError
                )

                false
            }

        } catch (e: Exception) {

            Log.e(
                TAG_ALARM,
                "알람 예약 중 예외 발생",
                e
            )

            false
        }
    }
}
