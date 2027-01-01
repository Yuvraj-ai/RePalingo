package com.dailypaper.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dailypaper.app.DailyPaperApp
import com.dailypaper.app.notification.ReminderScheduler

class DailyRolloverWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as DailyPaperApp
        app.repository.syncAndEnsureTodayPaper()
        ReminderScheduler.rescheduleAll(applicationContext)
        return Result.success()
    }
}
