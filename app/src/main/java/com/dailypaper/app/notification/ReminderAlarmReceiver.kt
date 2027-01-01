package com.dailypaper.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dailypaper.app.data.local.AssignmentStatus
import com.dailypaper.app.data.local.DailyPaperDatabase
import com.dailypaper.app.data.local.SettingsRepository
import com.dailypaper.app.domain.DayKeyCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Clock

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val clock = Clock.systemDefaultZone()
                val prefs = SettingsRepository(context).getSnapshot()
                val dayKey = DayKeyCalculator.currentDayKey(clock, prefs.deliveryTime, prefs.debugDayOffset)
                val dao = DailyPaperDatabase.getInstance(context).dao()
                val current = dao.getAssignmentWithPaper(dayKey.toString())

                if (current != null &&
                    current.assignment.status == AssignmentStatus.PENDING.name &&
                    current.paper != null
                ) {
                    NotificationHelper.showPaperReminder(context, current.paper.title)
                }

                ReminderScheduler.rescheduleAll(context, clock)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
