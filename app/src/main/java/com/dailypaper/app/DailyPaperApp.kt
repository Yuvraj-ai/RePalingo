package com.dailypaper.app

import android.app.Application
import androidx.glance.appwidget.updateAll
import com.dailypaper.app.data.DailyPaperRepository
import com.dailypaper.app.data.local.DailyPaperDatabase
import com.dailypaper.app.data.local.PdfStorage
import com.dailypaper.app.data.local.SettingsRepository
import com.dailypaper.app.data.remote.ArxivClient
import com.dailypaper.app.data.remote.OpenAlexClient
import com.dailypaper.app.data.remote.PaperSelector
import com.dailypaper.app.notification.NotificationHelper
import com.dailypaper.app.widget.DailyPaperWidget
import okhttp3.OkHttpClient
import java.time.Clock
import java.util.concurrent.TimeUnit

class DailyPaperApp : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var repository: DailyPaperRepository
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)

        val okHttp = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        val db = DailyPaperDatabase.getInstance(this)
        settingsRepository = SettingsRepository(this)
        val pdfStorage = PdfStorage(this)
        val arxivClient = ArxivClient(okHttp)
        val openAlexClient = OpenAlexClient(okHttp)
        val selector = PaperSelector(arxivClient, openAlexClient, pdfStorage)

        repository = DailyPaperRepository(
            dao = db.dao(),
            settings = settingsRepository,
            pdfStorage = pdfStorage,
            paperSelector = selector,
            arxivClient = arxivClient,
            clock = Clock.systemDefaultZone(),
            onWidgetDataChanged = {
                DailyPaperWidget().updateAll(this@DailyPaperApp)
            }
        )
    }
}
