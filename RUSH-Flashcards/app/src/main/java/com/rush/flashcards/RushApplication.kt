package com.rush.flashcards

import android.app.Application
import com.rush.flashcards.data.db.RushDatabase
import com.rush.flashcards.data.repository.DeckRepository

class RushApplication : Application() {
    val database by lazy { RushDatabase.getInstance(this) }
    val repository by lazy { DeckRepository(database.deckDao(), database.cardDao()) }
}
