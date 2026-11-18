package com.example.myapplication

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Calendar
import java.util.Locale

class AlarmRestoreReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ALARM_RESTORE"

        private const val ACTION_ALARM =
            "com.example.myapplication.ACTION_ALARM"

        private const val ACTION_EXACT_ALARM_PERMISSION_CHANGED =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

        private const val EXTRA_MEDICINE_NAME = "medicine_name"
        private const val EXTRA_MEDICINE_TIME = "medicine_time"
        private const val EXTRA_ORIGINAL_MEDICINE_TIME =
            "original_medicine_time"
        private const val EXTRA_MEDICINE_TYPE = "medicine_type"
        private const val EXTRA_GROUP_ID = "group_id"
        private const val EXTRA_DOCUMENT_ID = "document_id"
        private const val EXTRA_SCHEDULE_YEAR = "schedule_year"
        private const val EXTRA_SCHEDULE_MONTH = "schedule_month"
        private const val EXTRA_SCHEDULE_DAY = "schedule_day"
        private const val EXTRA_NOTIFICATION_ID = "notification_id"
    }

    override fun onReceive(context: Context, intent: Intent?) {

        val action = intent?.action

        Log.d(TAG, "알람 복구 브로드캐스트 수신: $action")

        val isRestoreAction =
            action == Intent.ACTION_BOOT_COMPLETED ||
                    action == Intent.ACTION_MY_PACKAGE_REPLACED ||
                    action == ACTION_EXACT_ALARM_PERMISSION_CHANGED

        if (!isRestoreAction) {
            return
        }

        val pendingResult = goAsync()

        val currentUser = FirebaseAuth.getInstance().currentUser

        if (currentUser == null) {

            Log.e(
                TAG,
                "로그인 사용자 정보가 없어 알람 복구를 진행할 수 없습니다."
            )

            pendingResult.finish()
            return
        }

        val userId = currentUser.uid

        FirebaseFirestore.getInstance()
            .collection("medicationsSchedules")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { documents ->

                try {

                    if (
                        FirebaseAuth.getInstance().currentUser?.uid != userId
                    ) {
                        Log.w(TAG, "사용자가 변경되어 복구를 중단합니다.")
                        return@addOnSuccessListener
                    }

                    var restoredCount = 0

                    for (document in documents) {

                        try {

                            val data = document.data

                            val type =
                                document.getString("type") ?: "medicine"

                            if (
                                type != "medicine" &&
                                type != "복약"
                            ) {
                                continue
                            }

                            val medicineName =
                                document.getString("title") ?: "복약 알림"

                            val startDate =
                                document.getString("startDate") ?: ""

                            val endDate =
                                document.getString("endDate") ?: startDate

                            val savedDates =
                                (document.get("scheduleDates") as? List<*>)
                                    ?.filterIsInstance<String>()
                                    ?: emptyList()

                            val savedAlarms =
                                document.get("alarms") as? List<*>

                            val alarmTimes =
                                savedAlarms
                                    ?.mapNotNull { it as? String }
                                    ?.map { it.trim() }
                                    ?.filter { it.isNotBlank() }
                                    ?.distinct()
                                    ?: emptyList()

                            val originalAlarms =
                                if (alarmTimes.isNotEmpty()) {
                                    alarmTimes
                                } else {
                                    val fallback =
                                        document.getString("scheduleTime")

                                    if (fallback.isNullOrBlank()) {
                                        emptyList()
                                    } else {
                                        listOf(fallback.trim())
                                    }
                                }

                            if (originalAlarms.isEmpty()) {
                                continue
                            }

                            val dates = if (savedDates.isNotEmpty()) {
                                savedDates
                            } else {
                                getDateRange(startDate, endDate)
                            }

                            for (date in dates.distinct()) {

                                if (!isTodayOrFuture(date)) {
                                    continue
                                }

                                val overrides =
                                    getDailyAlarmOverrides(data, date)

                                val deletedTimes =
                                    getDeletedAlarmTimes(data, date)

                                for (originalTime in originalAlarms) {

                                    val original =
                                        originalTime.trim()

                                    if (original in deletedTimes) {
                                        continue
                                    }

                                    val changedTime =
                                        overrides[original] ?: original

                                    if (changedTime in deletedTimes) {
                                        continue
                                    }

                                    val originalStatus =
                                        getMedicationStatus(
                                            data,
                                            date,
                                            original
                                        )

                                    val changedStatus =
                                        getMedicationStatus(
                                            data,
                                            date,
                                            changedTime
                                        )

                                    // 완료, 건너뛰기, 삭제 상태는 복구하지 않음
                                    if (
                                        originalStatus in listOf(
                                            "COMPLETED",
                                            "SKIPPED",
                                            "DELETED"
                                        )
                                    ) {
                                        continue
                                    }

                                    if (
                                        changedStatus in listOf(
                                            "COMPLETED",
                                            "SKIPPED",
                                            "DELETED"
                                        )
                                    ) {
                                        continue
                                    }

                                    // 미뤄진 알람은 변경 시간이 기록된 경우에만 복구
                                    if (
                                        originalStatus.startsWith("DELAYED") &&
                                        !overrides.containsKey(original)
                                    ) {
                                        continue
                                    }

                                    val triggerTime =
                                        parseAlarmTimeToMillis(
                                            date,
                                            changedTime
                                        )

                                    if (
                                        triggerTime <= System.currentTimeMillis()
                                    ) {
                                        continue
                                    }

                                    scheduleAlarm(
                                        context = context,
                                        documentId = document.id,
                                        medicineName = medicineName,
                                        date = date,
                                        originalTime = original,
                                        changedTime = changedTime,
                                        triggerTime = triggerTime
                                    )

                                    restoredCount++
                                }
                            }

                        } catch (e: Exception) {

                            Log.e(
                                TAG,
                                "일정 복구 중 오류: ${document.id}",
                                e
                            )
                        }
                    }

                    Log.d(
                        TAG,
                        "알람 복구 완료: ${restoredCount}개"
                    )

                } finally {
                    pendingResult.finish()
                }
            }
            .addOnFailureListener { e ->

                Log.e(
                    TAG,
                    "Firestore 일정 조회 실패",
                    e
                )

                pendingResult.finish()
            }
    }

    // 시작일부터 종료일까지 날짜 목록 생성
    private fun getDateRange(
        startDate: String,
        endDate: String
    ): List<String> {

        val start = parseDate(startDate) ?: return emptyList()
        val end = parseDate(endDate) ?: return emptyList()

        if (end.before(start)) {
            return emptyList()
        }

        val result = mutableListOf<String>()
        val calendar = start.clone() as Calendar

        while (!calendar.after(end)) {

            result.add(
                String.format(
                    Locale.KOREA,
                    "%04d-%02d-%02d",
                    calendar.get(Calendar.YEAR),
                    calendar.get(Calendar.MONTH) + 1,
                    calendar.get(Calendar.DAY_OF_MONTH)
                )
            )

            calendar.add(Calendar.DAY_OF_MONTH, 1)
        }

        return result
    }

    // yyyy-MM-dd를 Calendar로 변환
    private fun parseDate(date: String): Calendar? {

        return try {

            val parts = date.split("-")

            if (parts.size != 3) {
                return null
            }

            Calendar.getInstance().apply {

                set(Calendar.YEAR, parts[0].toInt())
                set(Calendar.MONTH, parts[1].toInt() - 1)
                set(Calendar.DAY_OF_MONTH, parts[2].toInt())

                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

        } catch (e: Exception) {

            Log.e(TAG, "날짜 변환 실패: $date", e)
            null
        }
    }

    // 오늘 또는 미래 날짜인지 확인
    private fun isTodayOrFuture(date: String): Boolean {

        val target = parseDate(date) ?: return false

        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        return !target.before(today)
    }

    // 오전/오후 시간을 밀리초로 변환
    private fun parseAlarmTimeToMillis(
        date: String,
        time: String
    ): Long {

        return try {

            val dateParts = date.split("-")

            if (dateParts.size != 3) {
                return 0L
            }

            val regex = Regex(
                """^(오전|오후)\s*(\d{1,2}):(\d{2})$"""
            )

            val match = regex.matchEntire(time.trim())
                ?: return 0L

            val amPm = match.groupValues[1]
            val hour = match.groupValues[2].toInt()
            val minute = match.groupValues[3].toInt()

            if (hour !in 1..12 || minute !in 0..59) {
                return 0L
            }

            val hour24 = when {
                amPm == "오전" && hour == 12 -> 0
                amPm == "오후" && hour != 12 -> hour + 12
                else -> hour
            }

            Calendar.getInstance().apply {

                set(Calendar.YEAR, dateParts[0].toInt())
                set(Calendar.MONTH, dateParts[1].toInt() - 1)
                set(Calendar.DAY_OF_MONTH, dateParts[2].toInt())

                set(Calendar.HOUR_OF_DAY, hour24)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)

            }.timeInMillis

        } catch (e: Exception) {

            Log.e(
                TAG,
                "알람 시간 변환 실패: $date / $time",
                e
            )

            0L
        }
    }

    // 날짜별 변경 시간 가져오기
    private fun getDailyAlarmOverrides(
        data: Map<String, Any>,
        date: String
    ): Map<String, String> {

        val overrides =
            data["dailyAlarmOverrides"] as? Map<*, *>
                ?: return emptyMap()

        val dateOverrides =
            overrides[date] as? Map<*, *>
                ?: return emptyMap()

        return dateOverrides.mapNotNull { (key, value) ->

            val original = key as? String
            val changed = value as? String

            if (
                original.isNullOrBlank() ||
                changed.isNullOrBlank()
            ) {
                null
            } else {
                original.trim() to changed.trim()
            }
        }.toMap()
    }

    // 날짜별 삭제 알람 가져오기
    private fun getDeletedAlarmTimes(
        data: Map<String, Any>,
        date: String
    ): Set<String> {

        val deletedAlarms =
            data["deletedAlarms"] as? Map<*, *>
                ?: return emptySet()

        val deletedTimes =
            deletedAlarms[date] as? List<*>
                ?: return emptySet()

        return deletedTimes
            .mapNotNull { it as? String }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()
    }

    // 날짜 및 시간별 복약 상태 가져오기
    private fun getMedicationStatus(
        data: Map<String, Any>,
        date: String,
        time: String
    ): String {

        val dailyStatus =
            data["dailyStatus"] as? Map<*, *>

        val dateStatus =
            dailyStatus?.get(date) as? Map<*, *>

        val status = dateStatus?.entries?.firstOrNull {
            (it.key as? String)?.trim() == time.trim()
        }?.value as? String

        if (!status.isNullOrBlank()) {
            return status.trim().uppercase(Locale.ROOT)
        }

        val legacyKey = "status_" + time
            .trim()
            .replace(":", "_")
            .replace(" ", "_")

        return (data[legacyKey] as? String)
            ?.trim()
            ?.uppercase(Locale.ROOT)
            ?: "EXPECTED"
    }

    // 실제 알람 등록
    private fun scheduleAlarm(
        context: Context,
        documentId: String,
        medicineName: String,
        date: String,
        originalTime: String,
        changedTime: String,
        triggerTime: Long
    ) {

        val alarmManager =
            context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val notificationId = createAlarmId(
            documentId,
            date,
            originalTime
        )

        val dateParts = date.split("-")

        if (dateParts.size != 3) {
            return
        }

        val alarmIntent = Intent(
            context,
            AlarmReceiver::class.java
        ).apply {

            action = ACTION_ALARM

            putExtra(EXTRA_MEDICINE_NAME, medicineName)
            putExtra(EXTRA_MEDICINE_TIME, changedTime)
            putExtra(EXTRA_ORIGINAL_MEDICINE_TIME, originalTime)
            putExtra(EXTRA_MEDICINE_TYPE, "medicine")
            putExtra(EXTRA_GROUP_ID, documentId)
            putExtra(EXTRA_DOCUMENT_ID, documentId)

            putExtra(
                EXTRA_SCHEDULE_YEAR,
                dateParts[0].toInt()
            )

            putExtra(
                EXTRA_SCHEDULE_MONTH,
                dateParts[1].toInt()
            )

            putExtra(
                EXTRA_SCHEDULE_DAY,
                dateParts[2].toInt()
            )

            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId,
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        try {

            val canScheduleExact =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        alarmManager.canScheduleExactAlarms()

            if (canScheduleExact) {

                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )

            } else {

                // 정확한 알람 권한이 없으면 부정확한 알람으로 대체
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
            }

            Log.d(
                TAG,
                "알람 등록: $medicineName / $date / $changedTime"
            )

        } catch (e: SecurityException) {

            Log.e(TAG, "알람 권한 오류", e)

            try {

                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )

            } catch (fallbackError: Exception) {

                Log.e(
                    TAG,
                    "대체 알람 등록 실패",
                    fallbackError
                )
            }
        }
    }

    // ScheduleAddActivity와 동일한 알람 ID 생성
    private fun createAlarmId(
        documentId: String,
        date: String,
        time: String
    ): Int {

        return (("$documentId|$date|$time")
            .hashCode()
            .and(0x7FFFFFFF) % 1_000_000) + 1
    }
}
