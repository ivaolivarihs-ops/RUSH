package com.rush.flashcards.data.drive

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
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
import java.io.FileInputStream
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

        const val ROLLING_SYNC_FILENAME = "rush_sync_latest.apkj"
        private const val DATED_BACKUP_PREFIX = "RUSH_Backup_"
        private const val AUTO_SYNC_DEBOUNCE_MS = 8_000L

        fun buildDatedBackupFilename(nowMs: Long, existingNames: Set<String> = emptySet()): String {
            val baseFmt = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US)
            val baseName = "${DATED_BACKUP_PREFIX}${baseFmt.format(Date(nowMs))}.apkj"
            if (baseName !in existingNames) return baseName
            val secFmt = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)
            return "${DATED_BACKUP_PREFIX}${secFmt.format(Date(nowMs))}.apkj"
        }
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
                    statusText = "Invalid folder link"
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
                        _events.value = "Connected to '${folder.name}' (${files.size} backup(s) found)"
                    }.onFailure { e ->
                        _status.update {
                            it.copy(
                                isConnecting = false,
                                lastSyncError = e.localizedMessage ?: "Failed to connect to Google Drive folder",
                                syncState = SyncState.ERROR,
                                statusText = "Connection failed"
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
                KEY_SYNC_FILE_ID, KEY_LAST_SHA256, KEY_PENDING_CHANGES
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
                    statusText = "Saved locally (Drive not connected)"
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
     * Manual dated backup: always creates a separate dated snapshot file (never overwrites prior dated backups).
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
                        statusText = "Sync error"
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
                    statusText = if (it.hasPendingChanges) "Offline — changes pending sync" else "Offline"
                )
            }
            if (!isAuto) _events.value = "Offline — backup will sync automatically when connected."
            return
        }

        scope.launch {
            syncMutex.withLock {
                _status.update {
                    it.copy(
                        isSyncing = true,
                        lastSyncError = null,
                        syncState = SyncState.SYNCING,
                        statusText = if (isAuto) "Syncing changes to Google Drive..." else "Creating dated backup on Google Drive..."
                    )
                }
                val syncDir = File(cacheDir, "gdrive_sync").apply { mkdirs() }
                val tempArchive = File(syncDir, "rush_upload_stage.apkj")

                val outcome = runCatching {
                    val manifest = repo.exportAllToApkjFile(tempArchive)
                    val lastSha = repo.getSettingValue(KEY_LAST_SHA256)

                    withDriveToken(_status.value.accountName) { token ->
                        val remoteFiles = apiClient.listBackupFiles(folderId, token)
                        if (isAuto) {
                            // Routine automatic sync: update single rolling sync file without touching dated snapshots
                            val existingSyncId = repo.getSettingValue(KEY_SYNC_FILE_ID)?.takeIf { id ->
                                id.isNotBlank() && remoteFiles.any { it.id == id }
                            } ?: remoteFiles.firstOrNull { it.name == ROLLING_SYNC_FILENAME }?.id

                            if (existingSyncId == null || manifest.payloadSha256 != lastSha) {
                                val uploaded = apiClient.uploadOrUpdateFile(
                                    folderId = folderId,
                                    existingFileId = existingSyncId,
                                    fileName = ROLLING_SYNC_FILENAME,
                                    localFile = tempArchive,
                                    accessToken = token
                                )
                                repo.setSetting(KEY_SYNC_FILE_ID, uploaded.id)
                            }
                        } else {
                            // Manual dated backup: always create a new dated file and never overwrite older snapshots
                            val existingNames = remoteFiles.map { it.name }.toSet()
                            val datedName = buildDatedBackupFilename(System.currentTimeMillis(), existingNames)
                            apiClient.uploadOrUpdateFile(
                                folderId = folderId,
                                existingFileId = null,
                                fileName = datedName,
                                localFile = tempArchive,
                                accessToken = token
                            )
                        }

                        val updatedList = apiClient.listBackupFiles(folderId, token)
                        manifest.payloadSha256 to updatedList
                    }
                }

                tempArchive.delete()

                outcome.onSuccess { (sha, files) ->
                    val now = System.currentTimeMillis()
                    repo.setSetting(KEY_LAST_SYNCED_AT, now.toString())
                    if (!isAuto) {
                        repo.setSetting(KEY_LAST_BACKUP_AT, now.toString())
                    }
                    repo.setSetting(KEY_LAST_SHA256, sha)
                    repo.setSetting(KEY_PENDING_CHANGES, "false")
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
                    if (!isAuto) _events.value = "Dated Google Drive backup created"
                }.onFailure { e ->
                    val errMsg = e.localizedMessage ?: "Google Drive sync failed"
                    _status.update { cur ->
                        cur.copy(
                            isSyncing = false,
                            lastSyncError = errMsg,
                            syncState = SyncState.ERROR,
                            statusText = "Sync error: $errMsg"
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
                _events.value = "Internet connection required to download backup from Google Drive."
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
                val localFile = File(restoreDir, file.name)

                val outcome = runCatching {
                    withDriveToken(_status.value.accountName) { token ->
                        apiClient.downloadFile(file.id, localFile, token)
                    }
                    lastDownloadedRestoreFile = localFile
                    val localSummary = repo.getLocalDataSummary()

                    // Validate integrity (ZIP + manifest + SHA-256 checksum)
                    val inspected = FileInputStream(localFile).use { repo.inspectApkj(it) }
                    val isOlder = localSummary.cardCount > 0 &&
                        localSummary.latestActivityAt > inspected.manifest.exportedAt
                    if (localSummary.deckCount == 0 && localSummary.cardCount == 0) {
                        repo.restoreFullBackup(inspected.payload, replaceExisting = true)
                        null to inspected
                    } else {
                        RestoreConflictInfo(
                            driveFile = file,
                            inspectedApkj = inspected,
                            localDeckCount = localSummary.deckCount,
                            localCardCount = localSummary.cardCount,
                            localReviewCount = localSummary.reviewCount,
                            localLatestActivityAt = localSummary.latestActivityAt,
                            backupDeckCount = inspected.manifest.deckCount,
                            backupCardCount = inspected.manifest.cardCount,
                            backupReviewCount = inspected.manifest.historyCount,
                            backupTimestampMs = inspected.manifest.exportedAt,
                            isBackupOlderThanLocal = isOlder
                        ) to inspected
                    }
                }

                outcome.onSuccess { (conflict, inspected) ->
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
                        localFile.delete()
                        _events.value = "Restored ${inspected.manifest.deckCount} deck(s), ${inspected.manifest.cardCount} card(s), and study history"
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
                    localFile.delete()
                    val msg = e.localizedMessage ?: "Backup validation or restore failed"
                    _status.update {
                        it.copy(
                            isRestoring = false,
                            lastSyncError = msg,
                            syncState = SyncState.ERROR,
                            statusText = "Restore failed: $msg"
                        )
                    }
                    _events.value = "Restore failed: $msg"
                }
            }
        }
    }

    fun confirmRestoreConflict(replaceExisting: Boolean) {
        val conflict = _status.value.pendingRestoreConflict ?: return
        scope.launch {
            syncMutex.withLock {
                _status.update {
                    it.copy(
                        isRestoring = true,
                        pendingRestoreConflict = null,
                        syncState = SyncState.SYNCING,
                        statusText = "Restoring backup..."
                    )
                }
                runCatching {
                    val inspected = conflict.inspectedApkj ?: error("Validated backup payload missing")
                    val summary = repo.restoreFullBackup(inspected.payload, replaceExisting = replaceExisting)
                    "Restored ${summary.decksAdded} deck(s), ${summary.cardsAdded} card(s), ${summary.historyEntriesRestored} review(s)"
                }.onSuccess { msg ->
                    lastDownloadedRestoreFile?.delete()
                    lastDownloadedRestoreFile = null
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
                            statusText = "Restore failed: $msg"
                        )
                    }
                    _events.value = "Restore failed: $msg"
                }
            }
        }
    }

    fun cancelRestoreConflict() {
        lastDownloadedRestoreFile?.delete()
        lastDownloadedRestoreFile = null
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
            hasPending || (!isOnline && hasPending) -> SyncState.PENDING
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
            isSyncing -> "Syncing to Google Drive..."
            !isOnline && hasPending -> "Offline — changes pending sync"
            !isOnline -> "Offline"
            lastError != null -> "Sync error"
            hasPending -> "Changes pending sync"
            lastSyncedAt != null -> "Synced with Google Drive"
            else -> "Connected (no backup yet)"
        }
    }
}
