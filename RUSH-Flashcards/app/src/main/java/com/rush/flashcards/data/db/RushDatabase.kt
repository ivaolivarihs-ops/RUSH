package com.rush.flashcards.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rush.flashcards.data.model.DeckEntity
import com.rush.flashcards.data.model.FlashcardEntity
import com.rush.flashcards.data.model.ReviewLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [DeckEntity::class, FlashcardEntity::class, ReviewLogEntity::class],
    version = 1,
    exportSchema = false
)
abstract class RushDatabase : RoomDatabase() {
    abstract fun deckDao(): DeckDao
    abstract fun cardDao(): CardDao

    companion object {
        @Volatile
        private var INSTANCE: RushDatabase? = null

        fun getInstance(context: Context): RushDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    RushDatabase::class.java,
                    "rush_flashcards.db"
                )
                    .addCallback(SeedCallback())
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }

    private class SeedCallback : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            INSTANCE?.let { database ->
                CoroutineScope(Dispatchers.IO).launch {
                    val dDao = database.deckDao()
                    val cDao = database.cardDao()
                    val medSurgId = dDao.insertDeck(DeckEntity(name = "Medical-Surgical Nursing", displayOrder = 0, categoryTag = "Med-Surg"))
                    val cardioId = dDao.insertDeck(DeckEntity(name = "Cardiovascular & Pleural", parentDeckId = medSurgId, displayOrder = 0, categoryTag = "Cardio"))
                    val pharmId = dDao.insertDeck(DeckEntity(name = "Pharmacology", displayOrder = 1, categoryTag = "Pharm"))
                    val archiveId = dDao.insertDeck(DeckEntity(name = "Board Review Master Deck", displayOrder = 2, categoryTag = "PNLE"))

                    cDao.insertCard(FlashcardEntity(deckId = cardioId, front = "Max initial thoracentesis drainage volume?", back = "1,000 to 1,500 mL to prevent re-expansion pulmonary edema.", displayOrder = 0))
                    cDao.insertCard(FlashcardEntity(deckId = cardioId, front = "Beck's Triad in Cardiac Tamponade", back = "1. Hypotension
2. JVD
3. Muffled heart sounds", displayOrder = 1))
                    cDao.insertCard(FlashcardEntity(deckId = pharmId, front = "Antidote for Heparin overdose", back = "Protamine sulfate", displayOrder = 0))
                    cDao.insertCard(FlashcardEntity(deckId = archiveId, front = "RA 9173", back = "Philippine Nursing Act of 2002", displayOrder = 0))
                }
            }
        }
    }
}
