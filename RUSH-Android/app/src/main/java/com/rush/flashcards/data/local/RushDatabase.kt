package com.rush.flashcards.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.rush.flashcards.data.local.dao.*
import com.rush.flashcards.data.local.entity.*

@Database(
    entities = [
        CategoryEntity::class,
        DeckEntity::class,
        CardEntity::class,
        CardImageEntity::class,
        ReviewHistoryEntity::class,
        AppSettingsEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class RushDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun deckDao(): DeckDao
    abstract fun cardDao(): CardDao
    abstract fun cardImageDao(): CardImageDao
    abstract fun reviewHistoryDao(): ReviewHistoryDao
    abstract fun settingsDao(): SettingsDao

    companion object {
        @Volatile
        private var INSTANCE: RushDatabase? = null

        fun getInstance(context: Context): RushDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RushDatabase::class.java,
                    "rush_flashcards.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
