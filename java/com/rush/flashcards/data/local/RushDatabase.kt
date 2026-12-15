package com.rush.flashcards.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rush.flashcards.data.local.dao.*
import com.rush.flashcards.data.local.entity.*

@Database(
    entities = [
        CategoryEntity::class,
        DeckEntity::class,
        CardEntity::class,
        CardImageEntity::class,
        ReviewHistoryEntity::class,
        AppSettingsEntity::class,
        ActivityLogEntity::class
    ],
    version = 9,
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
    abstract fun activityLogDao(): ActivityLogDao

    companion object {
        @Volatile
        private var INSTANCE: RushDatabase? = null

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE decks ADD COLUMN parentDeckId TEXT")
                db.execSQL("ALTER TABLE decks ADD COLUMN isMainDeck INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_decks_parentDeckId ON decks(parentDeckId)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cards ADD COLUMN cramDifficulty TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_cramDifficulty ON cards(cramDifficulty)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cards ADD COLUMN cramReviewCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE cards ADD COLUMN lastCramStudiedAt INTEGER")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE decks ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE decks ADD COLUMN activityClearedAt INTEGER")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS activity_logs (" +
                        "id TEXT NOT NULL PRIMARY KEY, " +
                        "type TEXT NOT NULL, " +
                        "itemName TEXT NOT NULL, " +
                        "deckId TEXT, " +
                        "deckPath TEXT, " +
                        "details TEXT NOT NULL DEFAULT '', " +
                        "timestamp INTEGER NOT NULL)"
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_deck_deleted_sort ON cards(deckId, deletedAt, sortOrder, createdAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_deleted_status_due ON cards(deletedAt, status, dueAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_history_deleted_reviewed ON review_history(deletedAt, reviewedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_categories_deleted_name ON categories(deletedAt, name)")
                db.execSQL("UPDATE decks SET categoryId = NULL WHERE categoryId IN (SELECT id FROM categories WHERE LOWER(TRIM(name)) = 'uncategorized')")
                db.execSQL("DELETE FROM categories WHERE LOWER(TRIM(name)) = 'uncategorized'")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cards ADD COLUMN categoryId TEXT REFERENCES categories(id) ON DELETE SET NULL")
                db.execSQL("ALTER TABLE cards ADD COLUMN cardType TEXT NOT NULL DEFAULT 'BASIC'")
                db.execSQL("ALTER TABLE cards ADD COLUMN typeMetadataJson TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_categoryId ON cards(categoryId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_cardType ON cards(cardType)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_category_deleted ON cards(categoryId, deletedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_categories_parentCategoryId ON categories(parentCategoryId)")
            }
        }

        fun getInstance(context: Context): RushDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RushDatabase::class.java,
                    "rush_flashcards.db"
                )
                    .addMigrations(
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9
                    )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
