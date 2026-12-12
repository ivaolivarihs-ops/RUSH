package com.rush.flashcards

import android.app.Application
import com.rush.flashcards.data.drive.GoogleDriveBackupCoordinator
import com.rush.flashcards.data.local.CardImageStorage
import com.rush.flashcards.data.local.RushDatabase
import com.rush.flashcards.data.repository.RushRepository

class RushApplication : Application() {
    val database: RushDatabase by lazy { RushDatabase.getInstance(this) }
    val imageStorage: CardImageStorage by lazy { CardImageStorage(this) }
    val repository: RushRepository by lazy {
        RushRepository(
            db = database,
            imageStorage = imageStorage,
            cacheDir = cacheDir
        )
    }
    val driveBackupCoordinator: GoogleDriveBackupCoordinator by lazy {
        GoogleDriveBackupCoordinator(
            context = applicationContext,
            repo = repository,
            cacheDir = cacheDir
        )
    }

    override fun onCreate() {
        super.onCreate()
        // Ensure offline-first mutation & connectivity listeners are registered on app launch
        driveBackupCoordinator
    }
}
