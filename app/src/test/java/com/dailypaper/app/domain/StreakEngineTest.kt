package com.dailypaper.app.domain

import com.dailypaper.app.data.local.AssignmentStatus
import com.dailypaper.app.data.local.DailyAssignmentEntity
import com.dailypaper.app.data.local.StreakStateEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class FakeStreakStore : StreakStore {
    var streakState: StreakStateEntity? = null
    val assignments = linkedMapOf<String, DailyAssignmentEntity>()

    override suspend fun getStreakState(): StreakStateEntity? = streakState
    override suspend fun upsertStreakState(state: StreakStateEntity) {
        streakState = state
    }

    override suspend fun getPendingAssignmentsBefore(dayKey: String): List<DailyAssignmentEntity> =
        assignments.values
            .filter { it.status == AssignmentStatus.PENDING.name && it.dayKey < dayKey }
            .sortedBy { it.dayKey }

    override suspend fun getAssignmentForDay(dayKey: String): DailyAssignmentEntity? =
        assignments[dayKey]

    override suspend fun updateAssignment(assignment: DailyAssignmentEntity) {
        assignments[assignment.dayKey] = assignment
    }
}

class MutableClock(
    private var currentInstant: Instant,
    private var currentZone: ZoneId = ZoneId.of("UTC")
) : Clock() {
    override fun getZone(): ZoneId = currentZone
    override fun withZone(zone: ZoneId): Clock = MutableClock(currentInstant, zone)
    override fun instant(): Instant = currentInstant
    fun advanceTo(instant: Instant) {
        currentInstant = instant
    }
    fun setZone(zone: ZoneId) {
        currentZone = zone
    }
}

class StreakEngineTest {

    @Test
    fun `dayKey respects custom delivery time before and after boundary`() {
        val clock = MutableClock(
            Instant.parse("2027-01-10T07:59:00Z"),
            ZoneId.of("UTC")
        )
        val delivery = LocalTime.of(8, 0)
        assertEquals(LocalDate.of(2027, 1, 9), DayKeyCalculator.currentDayKey(clock, delivery))

        clock.advanceTo(Instant.parse("2027-01-10T08:00:00Z"))
        assertEquals(LocalDate.of(2027, 1, 10), DayKeyCalculator.currentDayKey(clock, delivery))
    }

    @Test
    fun `dayKey handles timezone change cleanly`() {
        // 2027-01-10 04:00 UTC = 2027-01-10 09:30 Asia/Kolkata, 2027-01-09 20:00 America/Los_Angeles
        val clock = MutableClock(
            Instant.parse("2027-01-10T04:00:00Z"),
            ZoneId.of("Asia/Kolkata")
        )
        val delivery = LocalTime.of(0, 0)
        assertEquals(LocalDate.of(2027, 1, 10), DayKeyCalculator.currentDayKey(clock, delivery))

        clock.setZone(ZoneId.of("America/Los_Angeles"))
        assertEquals(LocalDate.of(2027, 1, 9), DayKeyCalculator.currentDayKey(clock, delivery))
    }

    @Test
    fun `rollover is idempotent and marks missed paper with freeze`() = runTest {
        val store = FakeStreakStore()
        val clock = MutableClock(Instant.parse("2027-01-10T10:00:00Z"))
        val engine = StreakEngine(store, clock)

        // Day 1 read -> streak 1
        store.assignments["2027-01-08"] = DailyAssignmentEntity(
            dayKey = "2027-01-08",
            paperArxivId = "1706.03762",
            status = AssignmentStatus.PENDING.name,
            assignedAtEpochMs = 1000L
        )
        engine.markRead(LocalDate.of(2027, 1, 8), LocalDate.of(2027, 1, 8), "Transformers")
        assertEquals(1, store.streakState?.currentStreak)

        // Day 2 left pending -> missed on Day 3 rollover
        store.assignments["2027-01-09"] = DailyAssignmentEntity(
            dayKey = "2027-01-09",
            paperArxivId = "1512.03385",
            status = AssignmentStatus.PENDING.name,
            assignedAtEpochMs = 2000L
        )

        val firstRollover = engine.processRollover(LocalDate.of(2027, 1, 10))
        assertEquals(listOf("1512.03385"), firstRollover.pdfsToDelete)
        assertEquals(AssignmentStatus.MISSED.name, store.assignments["2027-01-09"]?.status)
        assertTrue(store.assignments["2027-01-09"]?.freezeUsed == true)
        assertEquals(1, firstRollover.streakState.currentStreak)
        assertEquals(4, firstRollover.streakState.freezesRemaining)

        // Running rollover a second time must be a safe no-op
        val secondRollover = engine.processRollover(LocalDate.of(2027, 1, 10))
        assertTrue(secondRollover.pdfsToDelete.isEmpty())
        assertEquals(1, secondRollover.streakState.currentStreak)
        assertEquals(4, secondRollover.streakState.freezesRemaining)
    }

    @Test
    fun `streak resets to 0 when freezes exhausted`() = runTest {
        val store = FakeStreakStore()
        val clock = MutableClock(Instant.parse("2027-01-10T10:00:00Z"))
        val engine = StreakEngine(store, clock)
        store.streakState = StreakStateEntity(
            currentStreak = 7,
            longestStreak = 7,
            freezesRemaining = 0,
            lastFreezeResetMonth = "2027-01",
            totalRead = 7
        )
        store.assignments["2027-01-09"] = DailyAssignmentEntity(
            dayKey = "2027-01-09",
            paperArxivId = "2005.14165",
            status = AssignmentStatus.PENDING.name,
            assignedAtEpochMs = 1000L
        )

        val result = engine.processRollover(LocalDate.of(2027, 1, 10))
        assertEquals(0, result.streakState.currentStreak)
        assertEquals(7, result.streakState.longestStreak)
        assertEquals(0, result.streakState.freezesRemaining)
        assertFalse(store.assignments["2027-01-09"]?.freezeUsed == true)
    }

    @Test
    fun `freezes reset to 5 on new calendar month with no carry over`() = runTest {
        val store = FakeStreakStore()
        val clock = MutableClock(Instant.parse("2027-02-01T09:00:00Z"))
        val engine = StreakEngine(store, clock)
        store.streakState = StreakStateEntity(
            currentStreak = 4,
            longestStreak = 4,
            freezesRemaining = 1,
            lastFreezeResetMonth = "2027-01",
            totalRead = 4
        )

        val result = engine.processRollover(LocalDate.of(2027, 2, 1))
        assertEquals(5, result.streakState.freezesRemaining)
        assertEquals("2027-02", result.streakState.lastFreezeResetMonth)
        assertEquals(4, result.streakState.currentStreak)
    }

    @Test
    fun `reading a missed paper later increments totalRead without repairing streak`() = runTest {
        val store = FakeStreakStore()
        val clock = MutableClock(Instant.parse("2027-01-10T10:00:00Z"))
        val engine = StreakEngine(store, clock)
        store.streakState = StreakStateEntity(
            currentStreak = 0,
            longestStreak = 5,
            freezesRemaining = 2,
            lastFreezeResetMonth = "2027-01",
            totalRead = 5
        )
        store.assignments["2027-01-08"] = DailyAssignmentEntity(
            dayKey = "2027-01-08",
            paperArxivId = "1706.03762",
            status = AssignmentStatus.MISSED.name,
            assignedAtEpochMs = 1000L
        )

        val res = engine.markRead(
            assignmentDayKey = LocalDate.of(2027, 1, 8),
            currentDayKey = LocalDate.of(2027, 1, 10),
            takeaway = "Attention is all you need"
        )
        assertTrue(res.updated)
        assertEquals("1706.03762", res.pdfToDelete)
        assertEquals(6, res.streakState.totalRead)
        assertEquals(0, res.streakState.currentStreak)
        assertEquals("Attention is all you need", store.assignments["2027-01-08"]?.takeaway)
    }

    @Test
    fun `reroll allowed only once per day while pending`() {
        val store = FakeStreakStore()
        val clock = MutableClock(Instant.parse("2027-01-10T10:00:00Z"))
        val engine = StreakEngine(store, clock)
        val day = LocalDate.of(2027, 1, 10)

        val fresh = DailyAssignmentEntity("2027-01-10", "1706.03762", AssignmentStatus.PENDING.name, 1000L, rerolledCount = 0)
        assertTrue(engine.canReroll(fresh, day))

        val rerolled = fresh.copy(rerolledCount = 1)
        assertFalse(engine.canReroll(rerolled, day))

        val read = fresh.copy(status = AssignmentStatus.READ.name)
        assertFalse(engine.canReroll(read, day))

        assertNull(store.streakState)
    }
}
