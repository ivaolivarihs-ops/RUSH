package com.rush.flashcards

import android.app.Application
import com.rush.flashcards.data.local.RushDatabase
import com.rush.flashcards.data.repository.RushRepository

class RushApplication : Application() {
    val database: RushDatabase by lazy { RushDatabase.getInstance(this) }
    val repository: RushRepository by lazy { RushRepository(database) }
}
