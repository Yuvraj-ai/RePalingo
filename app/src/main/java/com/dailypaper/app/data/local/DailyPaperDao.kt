package com.dailypaper.app.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class AssignmentWithPaper(
    @Embedded val assignment: DailyAssignmentEntity,
    @Relation(
        parentColumn = "paperArxivId",
        entityColumn = "arxivId"
    )
    val paper: PaperEntity?
)

@Dao
interface DailyPaperDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPaper(paper: PaperEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSeenPaper(seen: SeenPaperEntity)

    @Query("SELECT arxivId FROM seen_papers")
    suspend fun getAllSeenArxivIds(): List<String>

    @Query("SELECT * FROM papers WHERE arxivId = :arxivId LIMIT 1")
    suspend fun getPaperById(arxivId: String): PaperEntity?

    @Query("SELECT * FROM papers WHERE arxivId = :arxivId LIMIT 1")
    fun observePaperById(arxivId: String): Flow<PaperEntity?>

    @Query("UPDATE papers SET lastPageIndex = :pageIndex, lastScrollOffset = :scrollOffset WHERE arxivId = :arxivId")
    suspend fun updateReaderPosition(arxivId: String, pageIndex: Int, scrollOffset: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAssignment(assignment: DailyAssignmentEntity)

    @Update
    suspend fun updateAssignment(assignment: DailyAssignmentEntity)

    @Query("SELECT * FROM daily_assignments WHERE dayKey = :dayKey LIMIT 1")
    suspend fun getAssignmentForDay(dayKey: String): DailyAssignmentEntity?

    @androidx.room.Transaction
    @Query("SELECT * FROM daily_assignments WHERE dayKey = :dayKey LIMIT 1")
    fun observeAssignmentWithPaper(dayKey: String): Flow<AssignmentWithPaper?>

    @androidx.room.Transaction
    @Query("SELECT * FROM daily_assignments WHERE dayKey = :dayKey LIMIT 1")
    suspend fun getAssignmentWithPaper(dayKey: String): AssignmentWithPaper?

    @Query("SELECT * FROM daily_assignments WHERE status = 'PENDING' AND dayKey < :currentDayKey ORDER BY dayKey ASC")
    suspend fun getPendingAssignmentsBefore(currentDayKey: String): List<DailyAssignmentEntity>

    @androidx.room.Transaction
    @Query("SELECT * FROM daily_assignments WHERE status = :status ORDER BY dayKey DESC")
    fun observeAssignmentsByStatus(status: String): Flow<List<AssignmentWithPaper>>

    @Query("SELECT * FROM daily_assignments ORDER BY dayKey ASC")
    fun observeAllAssignments(): Flow<List<DailyAssignmentEntity>>

    @Query("SELECT * FROM streak_state WHERE id = 1 LIMIT 1")
    suspend fun getStreakState(): StreakStateEntity?

    @Query("SELECT * FROM streak_state WHERE id = 1 LIMIT 1")
    fun observeStreakState(): Flow<StreakStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStreakState(state: StreakStateEntity)
}
