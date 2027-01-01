package com.dailypaper.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PaperEntity::class,
        DailyAssignmentEntity::class,
        SeenPaperEntity::class,
        StreakStateEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class DailyPaperDatabase : RoomDatabase() {
    abstract fun dao(): DailyPaperDao

    companion object {
        @Volatile
        private var INSTANCE: DailyPaperDatabase? = null

        fun getInstance(context: Context): DailyPaperDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DailyPaperDatabase::class.java,
                    "daily_paper.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
