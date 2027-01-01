package com.dailypaper.app.domain

import com.dailypaper.app.data.local.AssignmentStatus
import com.dailypaper.app.data.local.DailyAssignmentEntity
import com.dailypaper.app.data.local.DailyPaperDao
import com.dailypaper.app.data.local.StreakStateEntity
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.max

interface StreakStore {
    suspend fun getStreakState(): StreakStateEntity?
    suspend fun upsertStreakState(state: StreakStateEntity)
    suspend fun getPendingAssignmentsBefore(dayKey: String): List<DailyAssignmentEntity>
    suspend fun getAssignmentForDay(dayKey: String): DailyAssignmentEntity?
    suspend fun updateAssignment(assignment: DailyAssignmentEntity)
}

class RoomStreakStore(private val dao: DailyPaperDao) : StreakStore {
    override suspend fun getStreakState(): StreakStateEntity? = dao.getStreakState()
    override suspend fun upsertStreakState(state: StreakStateEntity) = dao.upsertStreakState(state)
    override suspend fun getPendingAssignmentsBefore(dayKey: String): List<DailyAssignmentEntity> =
        dao.getPendingAssignmentsBefore(dayKey)
    override suspend fun getAssignmentForDay(dayKey: String): DailyAssignmentEntity? =
        dao.getAssignmentForDay(dayKey)
    override suspend fun updateAssignment(assignment: DailyAssignmentEntity) =
        dao.updateAssignment(assignment)
}

data class RolloverResult(
    val currentDayKey: LocalDate,
    val pdfsToDelete: List<String>,
    val streakState: StreakStateEntity
)

data class MarkReadResult(
    val updated: Boolean,
    val pdfToDelete: String?,
    val streakState: StreakStateEntity
)

class StreakEngine(
    private val store: StreakStore,
    private val clock: Clock
) {
    companion object {
        const val MONTHLY_FREEZES = 5
    }

    suspend fun getOrInitState(referenceDay: LocalDate): StreakStateEntity {
        val existing = store.getStreakState()
        val monthStr = YearMonth.from(referenceDay).toString()
        if (existing == null) {
            val initial = StreakStateEntity(
                id = 1,
                currentStreak = 0,
                longestStreak = 0,
                freezesRemaining = MONTHLY_FREEZES,
                lastFreezeResetMonth = monthStr,
                totalRead = 0
            )
            store.upsertStreakState(initial)
            return initial
        }
        return ensureMonthReset(existing, referenceDay).also {
            if (it != existing) store.upsertStreakState(it)
        }
    }

    private fun ensureMonthReset(state: StreakStateEntity, day: LocalDate): StreakStateEntity {
        val monthStr = YearMonth.from(day).toString()
        return if (state.lastFreezeResetMonth != monthStr) {
            state.copy(
                freezesRemaining = MONTHLY_FREEZES,
                lastFreezeResetMonth = monthStr
            )
        } else {
            state
        }
    }

    /**
     * Idempotent rollover: marks any prior PENDING assignments as MISSED,
     * applies streak freeze / reset rules chronologically, and handles monthly freeze resets.
     */
    suspend fun processRollover(currentDayKey: LocalDate): RolloverResult {
        var state = getOrInitState(currentDayKey)
        val pendingBefore = store.getPendingAssignmentsBefore(currentDayKey.toString())
        val pdfsToDelete = mutableListOf<String>()

        for (assignment in pendingBefore) {
            val pendingDay = LocalDate.parse(assignment.dayKey)
            state = ensureMonthReset(state, pendingDay)

            val freezeUsed: Boolean
            if (state.freezesRemaining > 0) {
                freezeUsed = true
                state = state.copy(freezesRemaining = state.freezesRemaining - 1)
            } else {
                freezeUsed = false
                state = state.copy(currentStreak = 0)
            }

            store.updateAssignment(
                assignment.copy(
                    status = AssignmentStatus.MISSED.name,
                    freezeUsed = freezeUsed
                )
            )
            assignment.paperArxivId?.let { pdfsToDelete.add(it) }
        }

        state = ensureMonthReset(state, currentDayKey)
        store.upsertStreakState(state)

        return RolloverResult(
            currentDayKey = currentDayKey,
            pdfsToDelete = pdfsToDelete,
            streakState = state
        )
    }

    /**
     * Marks [assignmentDayKey] as READ.
     * - Today's PENDING paper increments currentStreak & totalRead.
     * - A MISSED paper read later increments totalRead only (does not repair streak).
     * - Calling twice on an already-READ paper is a safe no-op.
     */
    suspend fun markRead(
        assignmentDayKey: LocalDate,
        currentDayKey: LocalDate,
        takeaway: String?
    ): MarkReadResult {
        var state = getOrInitState(currentDayKey)
        val assignment = store.getAssignmentForDay(assignmentDayKey.toString())
            ?: return MarkReadResult(updated = false, pdfToDelete = null, streakState = state)

        if (assignment.status == AssignmentStatus.READ.name ||
            assignment.status == AssignmentStatus.SKIPPED_OFFLINE.name
        ) {
            return MarkReadResult(updated = false, pdfToDelete = null, streakState = state)
        }

        val isTodayPending = assignmentDayKey == currentDayKey &&
            assignment.status == AssignmentStatus.PENDING.name

        val cleanTakeaway = takeaway?.trim()?.takeIf { it.isNotEmpty() }
        store.updateAssignment(
            assignment.copy(
                status = AssignmentStatus.READ.name,
                readAtEpochMs = clock.millis(),
                takeaway = cleanTakeaway
            )
        )

        val newStreak = if (isTodayPending) state.currentStreak + 1 else state.currentStreak
        val newLongest = max(state.longestStreak, newStreak)
        state = state.copy(
            currentStreak = newStreak,
            longestStreak = newLongest,
            totalRead = state.totalRead + 1
        )
        store.upsertStreakState(state)

        return MarkReadResult(
            updated = true,
            pdfToDelete = assignment.paperArxivId,
            streakState = state
        )
    }

    fun canReroll(assignment: DailyAssignmentEntity?, currentDayKey: LocalDate): Boolean {
        if (assignment == null) return false
        return assignment.dayKey == currentDayKey.toString() &&
            assignment.status == AssignmentStatus.PENDING.name &&
            assignment.rerolledCount < 1
    }
}
