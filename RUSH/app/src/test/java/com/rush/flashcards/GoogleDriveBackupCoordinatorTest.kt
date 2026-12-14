package com.rush.flashcards

import com.rush.flashcards.data.drive.GoogleDriveBackupCoordinator
import com.rush.flashcards.data.drive.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class GoogleDriveBackupCoordinatorTest {

    @Test
    fun `buildStandardBackupFilename uses 12-hour local date-time with AM PM and RUSH apkg`() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 14, 45, 9)
        }
        val name = GoogleDriveBackupCoordinator.buildStandardBackupFilename(cal.timeInMillis)
        assertEquals("2026-12-13 02-45-09 PM RUSH.apkg", name)
        assertTrue(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}-\\d{2}-\\d{2} (AM|PM) RUSH\\.apkg").matches(name))
    }

    @Test
    fun `buildStandardBackupFilename formats morning hours with AM and never 24-hour time`() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 9, 30, 15)
        }
        val name = GoogleDriveBackupCoordinator.buildStandardBackupFilename(cal.timeInMillis)
        assertEquals("2026-12-13 09-30-15 AM RUSH.apkg", name)
    }

    @Test
    fun `buildStandardBackupFilename avoids collisions when duplicate filename exists`() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 23, 59, 30)
        }
        val first = GoogleDriveBackupCoordinator.buildStandardBackupFilename(cal.timeInMillis)
        assertEquals("2026-12-13 11-59-30 PM RUSH.apkg", first)

        val second = GoogleDriveBackupCoordinator.buildStandardBackupFilename(
            cal.timeInMillis,
            existingNames = setOf(first)
        )
        assertFalse(second == first)
        assertTrue(second.endsWith(" RUSH.apkg"))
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
