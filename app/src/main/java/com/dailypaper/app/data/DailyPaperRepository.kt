package com.dailypaper.app.data

import com.dailypaper.app.BuildConfig
import com.dailypaper.app.data.local.AssignmentStatus
import com.dailypaper.app.data.local.AssignmentWithPaper
import com.dailypaper.app.data.local.DailyAssignmentEntity
import com.dailypaper.app.data.local.DailyPaperDao
import com.dailypaper.app.data.local.PaperEntity
import com.dailypaper.app.data.local.PdfStorage
import com.dailypaper.app.data.local.SeenPaperEntity
import com.dailypaper.app.data.local.SettingsRepository
import com.dailypaper.app.data.local.StreakStateEntity
import com.dailypaper.app.data.local.UserPreferences
import com.dailypaper.app.data.remote.ArxivClient
import com.dailypaper.app.data.remote.PaperSelectionResult
import com.dailypaper.app.data.remote.PaperSelector
import com.dailypaper.app.domain.DayKeyCalculator
import com.dailypaper.app.domain.RoomStreakStore
import com.dailypaper.app.domain.StreakEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.time.LocalDate

sealed class TodayUiLoadResult {
    data class Ready(val assignment: AssignmentWithPaper) : TodayUiLoadResult()
    data class OfflineOrError(val message: String) : TodayUiLoadResult()
}

class DailyPaperRepository(
    private val dao: DailyPaperDao,
    private val settings: SettingsRepository,
    private val pdfStorage: PdfStorage,
    private val paperSelector: PaperSelector,
    private val arxivClient: ArxivClient,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val onWidgetDataChanged: suspend () -> Unit = {}
) {
    private val rolloverMutex = Mutex()
    private val streakEngine = StreakEngine(RoomStreakStore(dao), clock)

    suspend fun currentDayKey(): LocalDate {
        val prefs = settings.getSnapshot()
        return DayKeyCalculator.currentDayKey(clock, prefs.deliveryTime, prefs.debugDayOffset)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeTodayAssignment(): Flow<AssignmentWithPaper?> =
        settings.preferencesFlow.flatMapLatest { prefs ->
            val dayKey = DayKeyCalculator.currentDayKey(clock, prefs.deliveryTime, prefs.debugDayOffset)
            dao.observeAssignmentWithPaper(dayKey.toString())
        }

    fun observeReadHistory(): Flow<List<AssignmentWithPaper>> =
        dao.observeAssignmentsByStatus(AssignmentStatus.READ.name)

    fun observeMissedHistory(): Flow<List<AssignmentWithPaper>> =
        dao.observeAssignmentsByStatus(AssignmentStatus.MISSED.name)

    fun observeAllAssignments(): Flow<List<DailyAssignmentEntity>> =
        dao.observeAllAssignments()

    fun observeStreakState(): Flow<StreakStateEntity?> = dao.observeStreakState()

    fun observePaper(arxivId: String): Flow<PaperEntity?> = dao.observePaperById(arxivId)

    /**
     * Runs idempotent rollover and ensures today has a paper delivered (if online).
     */
    suspend fun syncAndEnsureTodayPaper(): TodayUiLoadResult = rolloverMutex.withLock {
        val prefs = settings.getSnapshot()
        val dayKey = DayKeyCalculator.currentDayKey(clock, prefs.deliveryTime, prefs.debugDayOffset)

        val rollover = streakEngine.processRollover(dayKey)
        rollover.pdfsToDelete.forEach { pdfStorage.deletePdf(it) }

        val existing = dao.getAssignmentWithPaper(dayKey.toString())
        if (existing != null && existing.paper != null &&
            existing.assignment.status != AssignmentStatus.SKIPPED_OFFLINE.name
        ) {
            // Ensure PDF exists if still PENDING
            if (existing.assignment.status == AssignmentStatus.PENDING.name &&
                !pdfStorage.hasPdf(existing.paper.arxivId)
            ) {
                withContext(Dispatchers.IO) {
                    arxivClient.downloadPdf(existing.paper.pdfUrl, pdfStorage.pdfFileFor(existing.paper.arxivId))
                }
            }
            onWidgetDataChanged()
            return TodayUiLoadResult.Ready(existing)
        }

        // Need to select and download a paper for today
        val seenIds = dao.getAllSeenArxivIds().toSet()
        val apiKey = effectiveApiKey(prefs)
        return when (val result = paperSelector.selectAndDownloadPaper(prefs, seenIds, apiKey)) {
            is PaperSelectionResult.Success -> {
                dao.insertPaper(result.paper)
                dao.insertSeenPaper(SeenPaperEntity(result.paper.arxivId, clock.millis()))
                val assignment = DailyAssignmentEntity(
                    dayKey = dayKey.toString(),
                    paperArxivId = result.paper.arxivId,
                    status = AssignmentStatus.PENDING.name,
                    assignedAtEpochMs = clock.millis(),
                    rerolledCount = existing?.assignment?.rerolledCount ?: 0
                )
                dao.insertAssignment(assignment)
                pdfStorage.deleteAllExcept(result.paper.arxivId)
                onWidgetDataChanged()
                TodayUiLoadResult.Ready(AssignmentWithPaper(assignment, result.paper))
            }
            is PaperSelectionResult.Failure -> {
                if (existing == null) {
                    // Record offline skip so streak is not penalized
                    dao.insertAssignment(
                        DailyAssignmentEntity(
                            dayKey = dayKey.toString(),
                            paperArxivId = null,
                            status = AssignmentStatus.SKIPPED_OFFLINE.name,
                            assignedAtEpochMs = clock.millis()
                        )
                    )
                }
                onWidgetDataChanged()
                TodayUiLoadResult.OfflineOrError(result.reason)
            }
        }
    }

    suspend fun rerollToday(): TodayUiLoadResult = rolloverMutex.withLock {
        val prefs = settings.getSnapshot()
        val dayKey = DayKeyCalculator.currentDayKey(clock, prefs.deliveryTime, prefs.debugDayOffset)
        val existing = dao.getAssignmentWithPaper(dayKey.toString())
            ?: return TodayUiLoadResult.OfflineOrError("No paper assigned for today yet.")

        if (!streakEngine.canReroll(existing.assignment, dayKey)) {
            return TodayUiLoadResult.OfflineOrError("Daily reroll already used.")
        }

        val seenIds = dao.getAllSeenArxivIds().toSet()
        val apiKey = effectiveApiKey(prefs)
        return when (val result = paperSelector.selectAndDownloadPaper(prefs, seenIds, apiKey)) {
            is PaperSelectionResult.Success -> {
                val oldId = existing.assignment.paperArxivId
                dao.insertPaper(result.paper)
                dao.insertSeenPaper(SeenPaperEntity(result.paper.arxivId, clock.millis()))
                val updated = existing.assignment.copy(
                    paperArxivId = result.paper.arxivId,
                    assignedAtEpochMs = clock.millis(),
                    rerolledCount = existing.assignment.rerolledCount + 1
                )
                dao.updateAssignment(updated)
                pdfStorage.deletePdf(oldId)
                TodayUiLoadResult.Ready(AssignmentWithPaper(updated, result.paper))
            }
            is PaperSelectionResult.Failure -> {
                TodayUiLoadResult.OfflineOrError(result.reason)
            }
        }
    }

    suspend fun markAsRead(assignmentDayKey: LocalDate, takeaway: String?): Boolean {
        val currentDay = currentDayKey()
        val result = streakEngine.markRead(assignmentDayKey, currentDay, takeaway)
        if (result.updated) {
            pdfStorage.deletePdf(result.pdfToDelete)
            onWidgetDataChanged()
        }
        return result.updated
    }

    suspend fun ensurePdfDownloadedForReader(paper: PaperEntity): File? {
        val file = pdfStorage.pdfFileFor(paper.arxivId)
        if (pdfStorage.hasPdf(paper.arxivId)) return file
        val ok = withContext(Dispatchers.IO) {
            arxivClient.downloadPdf(paper.pdfUrl, file)
        }
        return if (ok) file else null
    }

    suspend fun saveReaderPosition(arxivId: String, pageIndex: Int, scrollOffset: Int) {
        dao.updateReaderPosition(arxivId, pageIndex, scrollOffset)
    }

    suspend fun simulateNextDay(): TodayUiLoadResult {
        settings.incrementDebugDayOffset()
        return syncAndEnsureTodayPaper()
    }

    private fun effectiveApiKey(prefs: UserPreferences): String =
        prefs.openAlexApiKey.ifBlank { BuildConfig.OPENALEX_API_KEY }
}
