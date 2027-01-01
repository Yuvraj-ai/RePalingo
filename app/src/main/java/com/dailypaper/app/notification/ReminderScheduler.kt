package com.dailypaper.app.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.dailypaper.app.data.local.AssignmentStatus
import com.dailypaper.app.data.local.DailyPaperDatabase
import com.dailypaper.app.data.local.SettingsRepository
import com.dailypaper.app.domain.DayKeyCalculator
import com.dailypaper.app.worker.DailyRolloverWorker
import java.time.Clock
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object ReminderScheduler {
    private const val ROLLOVER_WORK_NAME = "repalingo_daily_rollover"
    private const val BASE_REQUEST_CODE = 4100

    suspend fun rescheduleAll(context: Context, clock: Clock = Clock.systemDefaultZone()) {
        val settings = SettingsRepository(context)
        val prefs = settings.getSnapshot()
        val dao = DailyPaperDatabase.getInstance(context).dao()

        // 1. Schedule next rollover via WorkManager
        val nextDelivery = DayKeyCalculator.nextDeliveryTriggerInstant(clock, prefs.deliveryTime)
        val delayMs = Duration.between(clock.instant(), nextDelivery).toMillis().coerceAtLeast(10_000L)

        val workRequest = OneTimeWorkRequestBuilder<DailyRolloverWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            ROLLOVER_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            workRequest
        )

        // 2. Schedule or cancel today's 3 AlarmManager reminders
        val dayKey = DayKeyCalculator.currentDayKey(clock, prefs.deliveryTime, prefs.debugDayOffset)
        val assignment = dao.getAssignmentForDay(dayKey.toString())
        val isAlreadyRead = assignment?.status == AssignmentStatus.READ.name

        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val now = ZonedDateTime.now(clock)

        prefs.reminderTimes.forEachIndexed { idx, time ->
            val pendingIntent = reminderPendingIntent(context, idx)
            if (isAlreadyRead) {
                alarmManager.cancel(pendingIntent)
            } else {
                var target = now.toLocalDate().atTime(time).atZone(clock.zone)
                if (!target.toInstant().isAfter(clock.instant())) {
                    target = target.plusDays(1)
                }
                val triggerAtMs = target.toInstant().toEpochMilli()
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMs,
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMs,
                        pendingIntent
                    )
                }
            }
        }
        if (isAlreadyRead) {
            NotificationHelper.cancelReminders(context)
        }
    }

    private fun reminderPendingIntent(context: Context, index: Int): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            putExtra("reminder_index", index)
        }
        return PendingIntent.getBroadcast(
            context,
            BASE_REQUEST_CODE + index,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
