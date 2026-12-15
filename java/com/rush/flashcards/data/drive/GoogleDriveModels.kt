package com.rush.flashcards.data.drive

import android.content.Intent

enum class SyncState(val label: String) {
    SAVED("Saved locally"),
    SYNCING("Syncing"),
    SYNCED("Successfully synced"),
    PENDING("Waiting to sync"),
    ERROR("Synchronization failed")
}

enum class DriveBackupFileType {
    APKG
}

data class DriveFolderInfo(
    val id: String,
    val name: String,
    val canEdit: Boolean
)

data class DriveBackupFile(
    val id: String,
    val name: String,
    val type: DriveBackupFileType,
    val sizeBytes: Long,
    val modifiedAtMs: Long,
    val md5Checksum: String? = null,
    val companionMetaFileId: String? = null
)

data class RestoreConflictInfo(
    val driveFile: DriveBackupFile,
    val validatedSyncMeta: RushSyncMetadata?,
    val apkgOnlyFallback: Boolean = false,
    val localDeckCount: Int,
    val localCardCount: Int,
    val localReviewCount: Int,
    val localLatestActivityAt: Long,
    val backupDeckCount: Int,
    val backupCardCount: Int,
    val backupReviewCount: Int,
    val backupTimestampMs: Long,
    val isBackupOlderThanLocal: Boolean
)

data class DriveBackupStatus(
    val folderId: String? = null,
    val folderName: String? = null,
    val folderUrl: String? = null,
    val accountName: String? = null,
    val isConnected: Boolean = false,
    val autoSyncEnabled: Boolean = true,
    val isOnline: Boolean = true,
    val isSyncing: Boolean = false,
    val isRestoring: Boolean = false,
    val isConnecting: Boolean = false,
    val hasPendingChanges: Boolean = false,
    val syncState: SyncState = SyncState.SAVED,
    val lastSyncedAt: Long? = null,
    val lastSuccessfulBackupAt: Long? = null,
    val lastSyncError: String? = null,
    val statusText: String = "Saved locally",
    val availableBackups: List<DriveBackupFile> = emptyList(),
    val pendingRestoreConflict: RestoreConflictInfo? = null,
    val pendingConsentIntent: Intent? = null,
    val needsAccountSelection: Boolean = false,
    val needsApiConsoleSetup: Boolean = false,
    val appPackageName: String = "com.rush.flashcards",
    val appSha1: String? = null
)

sealed class DriveApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Unauthorized(message: String = "Google Drive authorization expired. Please reconnect.") : DriveApiException(message)
    class NotFound(message: String = "Google Drive folder or file not found.") : DriveApiException(message)
    class Forbidden(message: String = "Permission denied for this Google Drive folder.") : DriveApiException(message)
    class Network(message: String, cause: Throwable? = null) : DriveApiException(message, cause)
    class ApiError(message: String) : DriveApiException(message)
}
