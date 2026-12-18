package com.rush.flashcards.data.drive

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.rush.flashcards.data.local.entity.ActivityType
import com.rush.flashcards.data.repository.RushRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GoogleDriveBackupCoordinator(
    private val context: Context,
    private val repo: RushRepository,
    private val cacheDir: File,
    private val apiClient: GoogleDriveApiClient = GoogleDriveApiClient(),
    private val authHelper: GoogleDriveAuthHelper = GoogleDriveAuthHelper(context)
) {
    companion object {
        private const val KEY_FOLDER_ID = "gdrive_folder_id"
        private const val KEY_FOLDER_NAME = "gdrive_folder_name"
        private const val KEY_FOLDER_URL = "gdrive_folder_url"
        private const val KEY_ACCOUNT_NAME = "gdrive_account_name"
        private const val KEY_AUTO_SYNC = "gdrive_auto_sync"
        private const val KEY_LAST_BACKUP_AT = "gdrive_last_backup_at"
        private const val KEY_LAST_SYNCED_AT = "gdrive_last_synced_at"
        private const val KEY_LAST_SHA256 = "gdrive_last_uploaded_sha256"
        private const val KEY_PENDING_CHANGES = "gdrive_pending_changes"
        private const val KEY_SYNC_FILE_ID = "gdrive_sync_file_id"
        private const val KEY_SYNC_META_FILE_ID = "gdrive_sync_meta_file_id"

        const val ROLLING_SYNC_FILENAME = "rush_sync_latest.apkg"
        private const val STANDARD_APKG_SUFFIX = " RUSH.apkg"
        private const val AUTO_SYNC_DEBOUNCE_MS = 8_000L

        /**
         * Standard APKG backup filename format used consistently across manual sync,
         * automatic sync, local backups, and Google Drive backups:
         * YYYY-MM-DD hh-mm-ss AM/PM RUSH.apkg (12-hour local time with seconds).
         */
        fun buildStandardBackupFilename(nowMs: Long, existingNames: Set<String> = emptySet()): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd hh-mm-ss a", Locale.US)
            val baseName = "${fmt.format(Date(nowMs))}$STANDARD_APKG_SUFFIX"
            if (baseName !in existingNames) return baseName
            var counter = 2
            while (true) {
                val candidate = "${fmt.format(Date(nowMs))} ($counter)$STANDARD_APKG_SUFFIX"
                if (candidate !in existingNames) return candidate
                counter++
            }
        }

        fun buildDatedBackupFilename(nowMs: Long, existingNames: Set<String> = emptySet()): String =
            buildStandardBackupFilename(nowMs, existingNames)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private var debounceJob: Job? = null
    private var pendingLinkAfterAuth: String? = null
    private var pendingActionAfterAuth: (() -> Unit)? = null

    private val _status = MutableStateFlow(DriveBackupStatus())
    val status: StateFlow<DriveBackupStatus> = _status.asStateFlow()

    private val _events = MutableStateFlow<String?>(null)
    val events: StateFlow<String?> = _events.asStateFlow()

    private var lastDownloadedRestoreFile: File? = null
    private var lastDownloadedMetaFile: File? = null

    init {
        repo.onDataMutated = { notifyDataChanged() }
        registerNetworkCallback()
        scope.launch {
            loadPersistedState()
        }
    }

    fun clearEvent() {
        _events.value = null
    }

    fun createChooseAccountIntent() = authHelper.createChooseAccountIntent()

    fun consumeConsentIntent() {
        _status.update { it.copy(pendingConsentIntent = null) }
    }

    fun consumeAccountSelectionRequest() {
        _status.update { it.copy(needsAccountSelection = false) }
    }

    fun onAccountSelected(accountName: String) {
        scope.launch {
            repo.setSetting(KEY_ACCOUNT_NAME, accountName)
            _status.update { it.copy(accountName = accountName, needsAccountSelection = false, lastSyncError = null) }
            val link = pendingLinkAfterAuth
            if (link != null) {
                pendingLinkAfterAuth = null
                connectFolder(link)
            } else {
                pendingActionAfterAuth?.invoke()
                pendingActionAfterAuth = null
            }
        }
    }

    fun onConsentCompleted() {
        scope.launch {
            val link = pendingLinkAfterAuth
            if (link != null) {
                pendingLinkAfterAuth = null
                connectFolder(link)
            } else {
                pendingActionAfterAuth?.invoke()
                pendingActionAfterAuth = null
            }
        }
    }

    private suspend fun loadPersistedState() {
        val folderId = repo.getSettingValue(KEY_FOLDER_ID)
        val folderName = repo.getSettingValue(KEY_FOLDER_NAME)
        val folderUrl = repo.getSettingValue(KEY_FOLDER_URL)
        val accountName = repo.getSettingValue(KEY_ACCOUNT_NAME)
        val autoSync = repo.getSettingValue(KEY_AUTO_SYNC)?.toBooleanStrictOrNull() ?: true
        val lastBackupAt = repo.getSettingValue(KEY_LAST_BACKUP_AT)?.toLongOrNull()
        val lastSyncedAt = repo.getSettingValue(KEY_LAST_SYNCED_AT)?.toLongOrNull() ?: lastBackupAt
        val hasPending = repo.getSettingValue(KEY_PENDING_CHANGES)?.toBooleanStrictOrNull() ?: false
        val isOnline = checkCurrentlyOnline()
        val isConnected = !folderId.isNullOrBlank()

        _status.update {
            it.copy(
                folderId = folderId,
                folderName = folderName,
                folderUrl = folderUrl,
                accountName = accountName,
                isConnected = isConnected,
                autoSyncEnabled = autoSync,
                isOnline = isOnline,
                hasPendingChanges = hasPending,
                lastSyncedAt = lastSyncedAt,
                lastSuccessfulBackupAt = lastBackupAt,
                appPackageName = authHelper.getPackageName(),
                appSha1 = authHelper.getSigningSha1(),
                syncState = computeSyncState(isConnected, isOnline, false, hasPending, null, lastSyncedAt),
                statusText = computeStatusText(isConnected, isOnline, false, hasPending, null, lastSyncedAt)
            )
        }

        if (isConnected && isOnline && hasPending && autoSync) {
            syncNow(isAuto = true)
        } else if (isConnected && isOnline) {
            refreshAvailableBackups()
        }
    }

    fun connectFolder(linkOrId: String) {
        val folderId = GoogleDriveLinkParser.extractFolderId(linkOrId)
        if (folderId == null) {
            _status.update {
                it.copy(
                    lastSyncError = "Invalid Google Drive folder link. Paste a Drive folder URL (e.g. drive.google.com/drive/folders/...).",
                    syncState = SyncState.ERROR,
                    statusText = "Synchronization failed"
                )
            }
            return
        }

        scope.launch {
            _status.update {
                it.copy(
                    isConnecting = true,
                    lastSyncError = null,
                    syncState = SyncState.SYNCING,
                    statusText = "Connecting to Google Drive..."
                )
            }
            val tokenResult = authHelper.acquireToken(_status.value.accountName)
            when (tokenResult) {
                is TokenResult.NeedsUserConsent -> {
                    pendingLinkAfterAuth = linkOrId
                    _status.update {
                        it.copy(
                            isConnecting = false,
                            pendingConsentIntent = tokenResult.intent,
                            syncState = SyncState.PENDING,
                            statusText = "Google Drive permission required"
                        )
                    }
                    return@launch
                }
                is TokenResult.Error -> {
                    if (tokenResult.needsAccountSelection) {
                        pendingLinkAfterAuth = linkOrId
                    }
                    _status.update {
                        it.copy(
                            isConnecting = false,
                            needsAccountSelection = tokenResult.needsAccountSelection,
                            needsApiConsoleSetup = tokenResult.isUnregisteredApiConsole,
                            appPackageName = authHelper.getPackageName(),
                            appSha1 = authHelper.getSigningSha1(),
                            lastSyncError = tokenResult.message,
                            syncState = SyncState.ERROR,
                            statusText = if (tokenResult.isUnregisteredApiConsole) "Google Cloud OAuth setup needed" else "Account sign-in needed"
                        )
                    }
                    return@launch
                }
                is TokenResult.Success -> {
                    runCatching {
                        withDriveToken(tokenResult.accountName) { token ->
                            val folder = apiClient.verifyFolder(folderId, token)
                            val files = apiClient.listBackupFiles(folder.id, token)
                            folder to files
                        }
                    }.onSuccess { (folder, files) ->
                        val canonicalUrl = GoogleDriveLinkParser.canonicalFolderUrl(folder.id)
                        repo.setSetting(KEY_FOLDER_ID, folder.id)
                        repo.setSetting(KEY_FOLDER_NAME, folder.name)
                        repo.setSetting(KEY_FOLDER_URL, canonicalUrl)
                        repo.setSetting(KEY_ACCOUNT_NAME, tokenResult.accountName)
                        repo.setSetting(KEY_SYNC_FILE_ID, "")
                        repo.setSetting(KEY_SYNC_META_FILE_ID, "")

                        _status.update { st ->
                            st.copy(
                                folderId = folder.id,
                                folderName = folder.name,
                                folderUrl = canonicalUrl,
                                accountName = tokenResult.accountName,
                                isConnected = true,
                                isConnecting = false,
                                needsApiConsoleSetup = false,
                                lastSyncError = null,
                                availableBackups = files,
                                syncState = computeSyncState(true, st.isOnline, false, st.hasPendingChanges, null, st.lastSyncedAt),
                                statusText = computeStatusText(true, st.isOnline, false, st.hasPendingChanges, null, st.lastSyncedAt)
                            )
                        }
                        _events.value = "Connected to '${folder.name}' (${files.size} APKG backup(s) found)"
                    }.onFailure { e ->
                        _status.update {
                            it.copy(
                                isConnecting = false,
                                lastSyncError = e.localizedMessage ?: "Failed to connect to Google Drive folder",
                                syncState = SyncState.ERROR,
                                statusText = "Synchronization failed"
                            )
                        }
                    }
                }
            }
        }
    }

    fun disconnectFolder() {
        scope.launch {
            debounceJob?.cancel()
            listOf(
                KEY_FOLDER_ID, KEY_FOLDER_NAME, KEY_FOLDER_URL,
                KEY_SYNC_FILE_ID, KEY_SYNC_META_FILE_ID, KEY_LAST_SHA256, KEY_PENDING_CHANGES
            ).forEach { repo.setSetting(it, "") }
            _status.update {
                it.copy(
                    folderId = null,
                    folderName = null,
                    folderUrl = null,
                    isConnected = false,
                    hasPendingChanges = false,
                    lastSyncError = null,
                    availableBackups = emptyList(),
                    syncState = SyncState.SAVED,
                    statusText = "Saved locally"
                )
            }
            _events.value = "Disconnected Google Drive folder"
        }
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        scope.launch {
            repo.setSetting(KEY_AUTO_SYNC, enabled.toString())
            _status.update { it.copy(autoSyncEnabled = enabled) }
            if (enabled && _status.value.isConnected && _status.value.hasPendingChanges && _status.value.isOnline) {
                syncNow(isAuto = true)
            }
        }
    }

    fun notifyDataChanged() {
        scope.launch {
            repo.setSetting(KEY_PENDING_CHANGES, "true")
            _status.update { st ->
                val newState = computeSyncState(st.isConnected, st.isOnline, st.isSyncing, true, null, st.lastSyncedAt)
                st.copy(
                    hasPendingChanges = true,
                    lastSyncError = null,
                    syncState = newState,
                    statusText = computeStatusText(st.isConnected, st.isOnline, st.isSyncing, true, null, st.lastSyncedAt)
                )
            }
            if (_status.value.isConnected && _status.value.autoSyncEnabled) {
                debounceJob?.cancel()
                debounceJob = scope.launch {
                    delay(AUTO_SYNC_DEBOUNCE_MS)
                    if (_status.value.isOnline && _status.value.isConnected && _status.value.autoSyncEnabled) {
                        syncNow(isAuto = true)
                    }
                }
            }
        }
    }

    /**
     * Manual dated backup: always creates a separate dated APKG + metadata snapshot file.
     */
    fun backupNow() {
        syncNow(isAuto = false)
    }

    fun refreshAvailableBackups() {
        val folderId = _status.value.folderId ?: return
        scope.launch {
            if (!checkCurrentlyOnline()) {
                _status.update { cur ->
                    cur.copy(
                        isOnline = false,
                        syncState = computeSyncState(cur.isConnected, false, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt),
                        statusText = computeStatusText(cur.isConnected, false, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt)
                    )
                }
                return@launch
            }
            runCatching {
                withDriveToken(_status.value.accountName) { token ->
                    apiClient.listBackupFiles(folderId, token)
                }
            }.onSuccess { files ->
                _status.update { it.copy(availableBackups = files, lastSyncError = null) }
            }.onFailure { e ->
                _status.update {
                    it.copy(
                        lastSyncError = e.localizedMessage,
                        syncState = SyncState.ERROR,
                        statusText = "Synchronization failed"
                    )
                }
            }
        }
    }

    fun syncNow(isAuto: Boolean = false) {
        val st = _status.value
        val folderId = st.folderId
        if (!st.isConnected || folderId.isNullOrBlank()) {
            if (!isAuto) _events.value = "Connect a Google Drive folder first."
            return
        }
        if (!checkCurrentlyOnline()) {
            _status.update {
                it.copy(
                    isOnline = false,
                    syncState = if (it.hasPendingChanges) SyncState.PENDING else SyncState.SAVED,
                    statusText = if (it.hasPendingChanges) "Waiting to sync" else "Offline"
                )
            }
            if (!isAuto) _events.value = "Offline — APKG backup will sync automatically when connected."
            return
        }

        scope.launch {
            syncMutex.withLock {
                _status.update {
                    it.copy(
                        isSyncing = true,
                        lastSyncError = null,
                        syncState = SyncState.SYNCING,
                        statusText = if (isAuto) "Syncing APKG & progress to Google Drive..." else "Creating dated APKG backup..."
                    )
                }
                val syncDir = File(cacheDir, "gdrive_sync").apply { mkdirs() }
                val tempApkg = File(syncDir, "rush_upload_stage.apkg")
                val tempMeta = File(syncDir, "rush_upload_stage.rushmeta.json")

                val outcome = runCatching {
                    val syncMeta = repo.exportAllToApkgWithMetadata(tempApkg, tempMeta)
                    require(tempApkg.exists() && tempApkg.length() > 0L) {
                        "Failed to stage APKG archive for upload."
                    }
                    require(tempMeta.exists() && tempMeta.length() > 0L) {
                        "Failed to stage RUSH sync metadata for upload."
                    }
                    val lastSha = repo.getSettingValue(KEY_LAST_SHA256)

                    withDriveToken(_status.value.accountName) { token ->
                        val remoteFiles = apiClient.listBackupFiles(folderId, token)
                        val companionMap = apiClient.listCompanionMetaFiles(folderId, token)
                        val uploadedFileId: String

                        if (isAuto) {
                            val existingSyncFile = repo.getSettingValue(KEY_SYNC_FILE_ID)?.takeIf { id ->
                                id.isNotBlank()
                            }?.let { id -> remoteFiles.firstOrNull { it.id == id } }
                                ?: remoteFiles.firstOrNull { it.name == ROLLING_SYNC_FILENAME }

                            val existingSyncId = existingSyncFile?.id
                            val existingMetaId = repo.getSettingValue(KEY_SYNC_META_FILE_ID)?.takeIf { id ->
                                id.isNotBlank() && companionMap.values.contains(id)
                            } ?: existingSyncFile?.name?.let { companionMap[RushSyncMetadata.companionFilenameFor(it)] }

                            if (existingSyncId == null || existingMetaId == null || syncMeta.apkgSha256 != lastSha) {
                                val existingNames = remoteFiles
                                    .filter { it.id != existingSyncId }
                                    .map { it.name }
                                    .toSet()
                                val syncFileName = buildStandardBackupFilename(System.currentTimeMillis(), existingNames)
                                val syncMetaName = RushSyncMetadata.companionFilenameFor(syncFileName)

                                val uploadedApkg = apiClient.uploadOrUpdateFile(
                                    folderId = folderId,
                                    existingFileId = existingSyncId,
                                    fileName = syncFileName,
                                    localFile = tempApkg,
                                    accessToken = token
                                )
                                require(uploadedApkg.id.isNotBlank() && uploadedApkg.sizeBytes == tempApkg.length()) {
                                    "APKG upload verification failed (size mismatch)."
                                }
                                val uploadedMeta = apiClient.uploadOrUpdateFile(
                                    folderId = folderId,
                                    existingFileId = existingMetaId,
                                    fileName = syncMetaName,
                                    localFile = tempMeta,
                                    accessToken = token,
                                    mediaType = "application/json"
                                )
                                require(uploadedMeta.id.isNotBlank() && uploadedMeta.sizeBytes == tempMeta.length()) {
                                    "Metadata upload verification failed."
                                }
                                repo.setSetting(KEY_SYNC_FILE_ID, uploadedApkg.id)
                                repo.setSetting(KEY_SYNC_META_FILE_ID, uploadedMeta.id)
                                uploadedFileId = uploadedApkg.id
                            } else {
                                uploadedFileId = existingSyncId
                            }
                        } else {
                            val existingNames = remoteFiles.map { it.name }.toSet()
                            val datedName = buildDatedBackupFilename(System.currentTimeMillis(), existingNames)
                            val datedMetaName = RushSyncMetadata.companionFilenameFor(datedName)

                            val uploadedApkg = apiClient.uploadOrUpdateFile(
                                folderId = folderId,
                                existingFileId = null,
                                fileName = datedName,
                                localFile = tempApkg,
                                accessToken = token
                            )
                            require(uploadedApkg.id.isNotBlank() && uploadedApkg.sizeBytes == tempApkg.length()) {
                                "Dated APKG backup upload verification failed."
                            }
                            val uploadedMeta = apiClient.uploadOrUpdateFile(
                                folderId = folderId,
                                existingFileId = null,
                                fileName = datedMetaName,
                                localFile = tempMeta,
                                accessToken = token,
                                mediaType = "application/json"
                            )
                            require(uploadedMeta.id.isNotBlank() && uploadedMeta.sizeBytes == tempMeta.length()) {
                                "Dated backup metadata upload verification failed."
                            }
                            uploadedFileId = uploadedApkg.id
                        }

                        val updatedList = apiClient.listBackupFiles(folderId, token)
                        require(updatedList.any { it.id == uploadedFileId }) {
                            "Remote verification failed: uploaded APKG not visible in Drive folder."
                        }
                        syncMeta to updatedList
                    }
                }

                tempApkg.delete()
                tempMeta.delete()

                outcome.onSuccess { (syncMeta, files) ->
                    val now = System.currentTimeMillis()
                    repo.setSetting(KEY_LAST_SYNCED_AT, now.toString())
                    if (!isAuto) {
                        repo.setSetting(KEY_LAST_BACKUP_AT, now.toString())
                    }
                    repo.setSetting(KEY_LAST_SHA256, syncMeta.apkgSha256)
                    repo.setSetting(KEY_PENDING_CHANGES, "false")
                    val notesPart = if (syncMeta.noteCount > 0) ", ${syncMeta.noteCount} note(s)" else ""
                    repo.logActivity(
                        type = ActivityType.BACKUP_SYNCED,
                        itemName = if (isAuto) ROLLING_SYNC_FILENAME else "Dated APKG Backup",
                        details = "${syncMeta.deckCount} deck(s), ${syncMeta.cardCount} card(s), ${syncMeta.historyCount} review(s)$notesPart"
                    )
                    _status.update { cur ->
                        val backupTime = if (!isAuto) now else cur.lastSuccessfulBackupAt
                        cur.copy(
                            isSyncing = false,
                            hasPendingChanges = false,
                            lastSyncedAt = now,
                            lastSuccessfulBackupAt = backupTime,
                            lastSyncError = null,
                            availableBackups = files,
                            syncState = SyncState.SYNCED,
                            statusText = computeStatusText(true, cur.isOnline, false, false, null, now)
                        )
                    }
                    if (!isAuto) _events.value = "Dated APKG backup created & verified on Google Drive"
                }.onFailure { e ->
                    val errMsg = e.localizedMessage ?: "Google Drive sync failed"
                    _status.update { cur ->
                        cur.copy(
                            isSyncing = false,
                            lastSyncError = errMsg,
                            syncState = SyncState.ERROR,
                            statusText = "Synchronization failed"
                        )
                    }
                    if (!isAuto) _events.value = "Backup failed: $errMsg"
                }
            }
        }
    }

    fun prepareRestoreFromDrive(file: DriveBackupFile) {
        scope.launch {
            if (!checkCurrentlyOnline()) {
                _events.value = "Internet connection required to download APKG backup from Google Drive."
                return@launch
            }
            syncMutex.withLock {
                _status.update {
                    it.copy(
                        isRestoring = true,
                        lastSyncError = null,
                        syncState = SyncState.SYNCING,
                        statusText = "Downloading & validating ${file.name}..."
                    )
                }
                val restoreDir = File(cacheDir, "gdrive_restore").apply { mkdirs() }
                val localApkg = File(restoreDir, file.name)
                val localMeta = file.companionMetaFileId?.let {
                    File(restoreDir, RushSyncMetadata.companionFilenameFor(file.name))
                }

                val outcome = runCatching {
                    withDriveToken(_status.value.accountName) { token ->
                        apiClient.downloadFile(file.id, localApkg, token)
                        if (file.companionMetaFileId != null && localMeta != null) {
                            apiClient.downloadFile(file.companionMetaFileId, localMeta, token)
                        }
                    }
                    lastDownloadedRestoreFile = localApkg
                    lastDownloadedMetaFile = localMeta

                    val localSummary = repo.getLocalDataSummary()
                    val validated = repo.validateAndInspectApkgBackup(localApkg, localMeta)
                    val meta = validated.rushMetadata
                    val backupTimestampMs = meta?.exportedAt
                        ?: file.modifiedAtMs.takeIf { it > 0L }
                        ?: validated.inspection.collectionCreatedAtMs
                    val backupDecks = meta?.deckCount ?: validated.inspection.deckCount
                    val backupCards = meta?.cardCount ?: validated.inspection.cardCount
                    val backupReviews = meta?.historyCount ?: validated.inspection.reviewLogCount
                    val isOlder = localSummary.cardCount > 0 && localSummary.latestActivityAt > backupTimestampMs

                    if (localSummary.deckCount == 0 && localSummary.cardCount == 0) {
                        val restoredSummary = repo.restoreFromApkgSyncBackup(
                            apkgFile = localApkg,
                            rushMetadata = meta,
                            replaceExisting = true
                        )
                        null to listOf(backupDecks, backupCards, restoredSummary.historyEntriesRestored, restoredSummary.notesRestored)
                    } else {
                        RestoreConflictInfo(
                            driveFile = file,
                            validatedSyncMeta = meta,
                            apkgOnlyFallback = (meta == null),
                            localDeckCount = localSummary.deckCount,
                            localCardCount = localSummary.cardCount,
                            localReviewCount = localSummary.reviewCount,
                            localLatestActivityAt = localSummary.latestActivityAt,
                            backupDeckCount = backupDecks,
                            backupCardCount = backupCards,
                            backupReviewCount = backupReviews,
                            backupTimestampMs = backupTimestampMs,
                            isBackupOlderThanLocal = isOlder
                        ) to listOf(backupDecks, backupCards, backupReviews, meta?.noteCount ?: validated.inspection.noteCount)
                    }
                }

                outcome.onSuccess { (conflict, counts) ->
                    if (conflict != null) {
                        _status.update { cur ->
                            cur.copy(
                                isRestoring = false,
                                pendingRestoreConflict = conflict,
                                syncState = computeSyncState(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, null, cur.lastSyncedAt),
                                statusText = "Confirm restore"
                            )
                        }
                    } else {
                        localApkg.delete()
                        localMeta?.delete()
                        lastDownloadedRestoreFile = null
                        lastDownloadedMetaFile = null
                        val restoredNotesPart = if (counts.getOrElse(3) { 0 } > 0) ", ${counts[3]} note(s)" else ""
                        _events.value = "Restored ${counts[0]} deck(s), ${counts[1]} card(s), ${counts[2]} review(s)$restoredNotesPart"
                        _status.update { cur ->
                            cur.copy(
                                isRestoring = false,
                                pendingRestoreConflict = null,
                                hasPendingChanges = false,
                                syncState = SyncState.SYNCED,
                                statusText = computeStatusText(cur.isConnected, cur.isOnline, false, false, null, cur.lastSyncedAt)
                            )
                        }
                    }
                }.onFailure { e ->
                    localApkg.delete()
                    localMeta?.delete()
                    lastDownloadedRestoreFile = null
                    lastDownloadedMetaFile = null
                    val msg = e.localizedMessage ?: "APKG backup validation or restore failed"
                    _status.update {
                        it.copy(
                            isRestoring = false,
                            lastSyncError = msg,
                            syncState = SyncState.ERROR,
                            statusText = "Synchronization failed"
                        )
                    }
                    _events.value = "Restore failed: $msg"
                }
            }
        }
    }

    fun confirmRestoreConflict(replaceExisting: Boolean) {
        val conflict = _status.value.pendingRestoreConflict ?: return
        val localApkg = lastDownloadedRestoreFile
        if (localApkg == null || !localApkg.exists()) {
            _events.value = "Downloaded APKG file is no longer available. Please try restoring again."
            cancelRestoreConflict()
            return
        }
        scope.launch {
            syncMutex.withLock {
                _status.update {
                    it.copy(
                        isRestoring = true,
                        pendingRestoreConflict = null,
                        syncState = SyncState.SYNCING,
                        statusText = "Restoring APKG backup..."
                    )
                }
                runCatching {
                    val summary = repo.restoreFromApkgSyncBackup(
                        apkgFile = localApkg,
                        rushMetadata = conflict.validatedSyncMeta,
                        replaceExisting = replaceExisting
                    )
                    val notesSuffix = if (summary.notesRestored > 0) ", ${summary.notesRestored} note(s)" else ""
                    "Restored ${summary.decksAdded} deck(s), ${summary.cardsAdded} card(s), ${summary.historyEntriesRestored} review(s)$notesSuffix"
                }.onSuccess { msg ->
                    lastDownloadedRestoreFile?.delete()
                    lastDownloadedMetaFile?.delete()
                    lastDownloadedRestoreFile = null
                    lastDownloadedMetaFile = null
                    _events.value = msg
                    _status.update { cur ->
                        cur.copy(
                            isRestoring = false,
                            hasPendingChanges = false,
                            lastSyncError = null,
                            syncState = SyncState.SYNCED,
                            statusText = computeStatusText(cur.isConnected, cur.isOnline, false, false, null, cur.lastSyncedAt)
                        )
                    }
                }.onFailure { e ->
                    val msg = e.localizedMessage ?: "Restore failed"
                    _status.update {
                        it.copy(
                            isRestoring = false,
                            lastSyncError = msg,
                            syncState = SyncState.ERROR,
                            statusText = "Synchronization failed"
                        )
                    }
                    _events.value = "Restore failed: $msg"
                }
            }
        }
    }

    fun cancelRestoreConflict() {
        lastDownloadedRestoreFile?.delete()
        lastDownloadedMetaFile?.delete()
        lastDownloadedRestoreFile = null
        lastDownloadedMetaFile = null
        _status.update { cur ->
            cur.copy(
                pendingRestoreConflict = null,
                syncState = computeSyncState(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt),
                statusText = computeStatusText(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt)
            )
        }
    }

    private suspend fun <T> withDriveToken(accountName: String?, block: suspend (String) -> T): T {
        val res = authHelper.acquireToken(accountName)
        val token = when (res) {
            is TokenResult.Success -> res.token
            is TokenResult.NeedsUserConsent -> {
                _status.update { it.copy(pendingConsentIntent = res.intent) }
                throw DriveApiException.Unauthorized("Please grant Google Drive permission.")
            }
            is TokenResult.Error -> {
                _status.update {
                    it.copy(
                        needsAccountSelection = res.needsAccountSelection,
                        needsApiConsoleSetup = res.isUnregisteredApiConsole,
                        appPackageName = authHelper.getPackageName(),
                        appSha1 = authHelper.getSigningSha1()
                    )
                }
                throw DriveApiException.Unauthorized(res.message)
            }
        }

        return try {
            block(token)
        } catch (unauth: DriveApiException.Unauthorized) {
            authHelper.invalidateToken(token)
            val retryRes = authHelper.acquireToken(accountName)
            if (retryRes is TokenResult.Success) {
                block(retryRes.token)
            } else {
                throw unauth
            }
        }
    }

    private fun registerNetworkCallback() {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _status.update { cur ->
                        cur.copy(
                            isOnline = true,
                            syncState = computeSyncState(cur.isConnected, true, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt),
                            statusText = computeStatusText(cur.isConnected, true, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt)
                        )
                    }
                    val st = _status.value
                    if (st.isConnected && st.autoSyncEnabled && st.hasPendingChanges) {
                        syncNow(isAuto = true)
                    }
                }

                override fun onLost(network: Network) {
                    val stillOnline = checkCurrentlyOnline()
                    _status.update { cur ->
                        cur.copy(
                            isOnline = stillOnline,
                            syncState = computeSyncState(cur.isConnected, stillOnline, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt),
                            statusText = computeStatusText(cur.isConnected, stillOnline, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt)
                        )
                    }
                }
            })
        }
    }

    fun massImportApkgFiles(
        files: List<DriveBackupFile>,
        includeProgress: Boolean = true
    ) {
        if (files.isEmpty()) {
            _events.value = "Select at least one .apkg file to import."
            return
        }
        scope.launch {
            if (!checkCurrentlyOnline()) {
                _events.value = "Internet connection required to import APKG files from Google Drive."
                return@launch
            }
            syncMutex.withLock {
                val importDir = File(cacheDir, "gdrive_mass_import").apply { mkdirs() }
                var totalDecks = 0
                var totalCards = 0
                var totalReviews = 0
                var totalNotes = 0
                var filesImported = 0
                val failedFiles = mutableListOf<String>()

                try {
                    files.forEachIndexed { index, file ->
                        _status.update {
                            it.copy(
                                isRestoring = true,
                                lastSyncError = null,
                                syncState = SyncState.SYNCING,
                                statusText = "Importing ${index + 1}/${files.size}: ${file.name}..."
                            )
                        }
                        val localApkg = File(importDir, "import_${index}_${file.name}")
                        try {
                            withDriveToken(_status.value.accountName) { token ->
                                apiClient.downloadFile(file.id, localApkg, token)
                            }
                            val summary = java.io.BufferedInputStream(
                                java.io.FileInputStream(localApkg),
                                65_536
                            ).use { bis ->
                                repo.importApkg(bis, includeProgress = includeProgress)
                            }
                            totalDecks += summary.decksAdded
                            totalCards += summary.cardsAdded
                            totalReviews += summary.reviewsImported
                            totalNotes += summary.notesImported
                            filesImported++
                        } catch (e: Exception) {
                            failedFiles.add("${file.name}: ${e.localizedMessage ?: "failed"}")
                        } finally {
                            localApkg.delete()
                        }
                    }
                } finally {
                    importDir.deleteRecursively()
                }

                if (filesImported > 0) {
                    repo.setSetting(KEY_PENDING_CHANGES, "true")
                }

                val hasErrors = failedFiles.isNotEmpty()
                val errSummary = if (hasErrors) failedFiles.joinToString("; ") else null
                _status.update { cur ->
                    val nextPending = cur.hasPendingChanges || filesImported > 0
                    cur.copy(
                        isRestoring = false,
                        hasPendingChanges = nextPending,
                        lastSyncError = if (filesImported == 0) errSummary else null,
                        syncState = computeSyncState(
                            cur.isConnected,
                            cur.isOnline,
                            false,
                            nextPending,
                            if (filesImported == 0) errSummary else null,
                            cur.lastSyncedAt
                        ),
                        statusText = computeStatusText(
                            cur.isConnected,
                            cur.isOnline,
                            false,
                            nextPending,
                            if (filesImported == 0) errSummary else null,
                            cur.lastSyncedAt
                        )
                    )
                }

                val notesSummary = if (totalNotes > 0) ", $totalNotes note(s)" else ""
                _events.value = if (hasErrors) {
                    "Imported $filesImported/${files.size} APKG(s) ($totalDecks decks, $totalCards cards$notesSummary). Failed: ${failedFiles.first()}"
                } else {
                    "Mass import complete: $totalDecks deck(s), $totalCards card(s), $totalReviews review(s)$notesSummary from $filesImported APKG file(s)"
                }

                if (filesImported > 0 && _status.value.autoSyncEnabled && _status.value.isConnected && _status.value.isOnline) {
                    notifyDataChanged()
                }
            }
        }
    }

    private fun checkCurrentlyOnline(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    private fun computeSyncState(
        isConnected: Boolean,
        isOnline: Boolean,
        isSyncing: Boolean,
        hasPending: Boolean,
        lastError: String?,
        lastSyncedAt: Long?
    ): SyncState {
        return when {
            isSyncing -> SyncState.SYNCING
            lastError != null && isConnected -> SyncState.ERROR
            !isConnected -> SyncState.SAVED
            hasPending -> SyncState.PENDING
            lastSyncedAt != null -> SyncState.SYNCED
            else -> SyncState.SAVED
        }
    }

    private fun computeStatusText(
        isConnected: Boolean,
        isOnline: Boolean,
        isSyncing: Boolean,
        hasPending: Boolean,
        lastError: String?,
        lastSyncedAt: Long?
    ): String {
        return when {
            !isConnected -> "Saved locally"
            isSyncing -> "Syncing..."
            !isOnline && hasPending -> "Waiting to sync (offline)"
            !isOnline -> "Offline"
            lastError != null -> "Synchronization failed"
            hasPending -> "Waiting to sync"
            lastSyncedAt != null -> "Successfully synced"
            else -> "Connected (no backup yet)"
        }
    }
}
