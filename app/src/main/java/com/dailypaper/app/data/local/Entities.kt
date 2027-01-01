package com.dailypaper.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class AssignmentStatus {
    PENDING,
    READ,
    MISSED,
    SKIPPED_OFFLINE
}

@Entity(tableName = "papers")
data class PaperEntity(
    @PrimaryKey val arxivId: String,
    val title: String,
    val authors: String,
    val abstractText: String,
    val categories: String,
    val publishedDate: String,
    val citationCount: Int,
    val pdfUrl: String,
    val arxivUrl: String,
    val lastPageIndex: Int = 0,
    val lastScrollOffset: Int = 0
)

@Entity(
    tableName = "daily_assignments",
    foreignKeys = [
        ForeignKey(
            entity = PaperEntity::class,
            parentColumns = ["arxivId"],
            childColumns = ["paperArxivId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("paperArxivId")]
)
data class DailyAssignmentEntity(
    @PrimaryKey val dayKey: String,
    val paperArxivId: String?,
    val status: String,
    val assignedAtEpochMs: Long,
    val readAtEpochMs: Long? = null,
    val takeaway: String? = null,
    val rerolledCount: Int = 0,
    val freezeUsed: Boolean = false
)

@Entity(tableName = "seen_papers")
data class SeenPaperEntity(
    @PrimaryKey val arxivId: String,
    val seenAtEpochMs: Long
)

@Entity(tableName = "streak_state")
data class StreakStateEntity(
    @PrimaryKey val id: Int = 1,
    val currentStreak: Int = 0,
    val longestStreak: Int = 0,
    val freezesRemaining: Int = 5,
    val lastFreezeResetMonth: String,
    val totalRead: Int = 0
)
