package com.rush.flashcards

import com.rush.flashcards.data.drive.GoogleDriveBackupCoordinator
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveBackupCoordinatorTest {

    @Test
    fun `buildDatedBackupFilename generates timestamped apkj filename`() {
        val name = GoogleDriveBackupCoordinator.buildDatedBackupFilename(1797100000000L)
        assertTrue(name.startsWith("RUSH_Backup_"))
        assertTrue(name.endsWith(".apkj"))
        assertTrue(Regex("RUSH_Backup_\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}\\.apkj").matches(name))
    }
}
