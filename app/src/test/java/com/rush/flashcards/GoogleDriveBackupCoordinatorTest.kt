package com.rush.flashcards

import com.rush.flashcards.data.drive.GoogleDriveBackupCoordinator
import com.rush.flashcards.data.drive.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveBackupCoordinatorTest {

    @Test
    fun `buildDatedBackupFilename generates timestamped apkg filename`() {
        val name = GoogleDriveBackupCoordinator.buildDatedBackupFilename(1797100000000L)
        assertTrue(name.startsWith("RUSH_Backup_"))
        assertTrue(name.endsWith(".apkg"))
        assertTrue(Regex("RUSH_Backup_\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}\\.apkg").matches(name))
    }

    @Test
    fun `rolling sync filename uses apkg format`() {
        assertEquals("rush_sync_latest.apkg", GoogleDriveBackupCoordinator.ROLLING_SYNC_FILENAME)
    }

    @Test
    fun `sync state labels reflect required user-facing statuses`() {
        assertEquals("Saved locally", SyncState.SAVED.label)
        assertEquals("Waiting to sync", SyncState.PENDING.label)
        assertEquals("Syncing", SyncState.SYNCING.label)
        assertEquals("Successfully synced", SyncState.SYNCED.label)
        assertEquals("Synchronization failed", SyncState.ERROR.label)
    }
}
