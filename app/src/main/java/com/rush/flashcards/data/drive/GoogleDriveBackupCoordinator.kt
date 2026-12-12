package com.rush.flashcards.data.drive

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.rush.flashcards.data.backup.ApkjInspectResult
import com.rush.flashcards.data.export.DetectedPackageType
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
        private const val KEY_INCLUDE_APKG = "gdrive_include_apkg"
        private const val KEY_LAST_BACKUP_AT = "gdrive_last_backup_at"
        private const val KEY_LAST_SHA256 = "gdrive_last_uploaded_sha256"
        private const val KEY_PENDING_CHANGES = "gdrive_pending_changes"
        private const val KEY_APKJ_FILE_ID = "gdrive_apkj_file_id"
        private const val KEY_APKG_FILE_ID = "gdrive_apkg_file_id"

        const val BACKUP_APKJ_FILENAME = "rush_backup_latest.apkj"
        const val BACKUP_APKG_FILENAME = "rush_collection_latest.apkg"
        private const val AUTO_SYNC_DEBOUNCE_MS = 8_000L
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
        val includeApkg = repo.getSettingValue(KEY_INCLUDE_APKG)?.toBooleanStrictOrNull() ?: true
        val lastBackupAt = repo.getSettingValue(KEY_LAST_BACKUP_AT)?.toLongOrNull()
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
                includeApkgBackup = includeApkg,
                isOnline = isOnline,
                hasPendingChanges = hasPending,
                lastSuccessfulBackupAt = lastBackupAt,
                appPackageName = authHelper.getPackageName(),
                appSha1 = authHelper.getSigningSha1(),
                statusText = computeStatusText(isConnected, isOnline, false, hasPending, null, lastBackupAt)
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
                    statusText = "Invalid folder link"
                )
            }
            return
        }

        scope.launch {
            _status.update { it.copy(isConnecting = true, lastSyncError = null, statusText = "Connecting to Google Drive...") }
            val tokenResult = authHelper.acquireToken(_status.value.accountName)
            when (tokenResult) {
                is TokenResult.NeedsUserConsent -> {
                    pendingLinkAfterAuth = linkOrId
                    _status.update {
                        it.copy(
                            isConnecting = false,
                            pendingConsentIntent = tokenResult.intent,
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
                        // Reset cached remote file IDs when switching folder
                        repo.setSetting(KEY_APKJ_FILE_ID, "")
                        repo.setSetting(KEY_APKG_FILE_ID, "")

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
                                statusText = computeStatusText(true, st.isOnline, false, st.hasPendingChanges, null, st.lastSuccessfulBackupAt)
                            )
                        }
                        _events.value = "Connected to '${folder.name}' (${files.size} backup(s) found)"
                    }.onFailure { e ->
                        _status.update {
                            it.copy(
                                isConnecting = false,
                                lastSyncError = e.localizedMessage ?: "Failed to connect to Google Drive folder",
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
                KEY_APKJ_FILE_ID, KEY_APKG_FILE_ID, KEY_LAST_SHA256, KEY_PENDING_CHANGES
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
                    statusText = "Not connected"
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

    fun setIncludeApkgBackup(enabled: Boolean) {
        scope.launch {
            repo.setSetting(KEY_INCLUDE_APKG, enabled.toString())
            _status.update { it.copy(includeApkgBackup = enabled) }
        }
    }

    fun notifyDataChanged() {
        scope.launch {
            repo.setSetting(KEY_PENDING_CHANGES, "true")
            _status.update { st ->
                st.copy(
                    hasPendingChanges = true,
                    statusText = computeStatusText(st.isConnected, st.isOnline, st.isSyncing, true, st.lastSyncError, st.lastSuccessfulBackupAt)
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

    fun backupNow() {
        syncNow(isAuto = false)
    }

    fun refreshAvailableBackups() {
        val folderId = _status.value.folderId ?: return
        scope.launch {
            if (!checkCurrentlyOnline()) {
                _status.update { it.copy(isOnline = false, statusText = "Offline") }
                return@launch
            }
            runCatching {
                withDriveToken(_status.value.accountName) { token ->
                    apiClient.listBackupFiles(folderId, token)
                }
            }.onSuccess { files ->
                _status.update { it.copy(availableBackups = files, lastSyncError = null) }
            }.onFailure { e ->
                _status.update { it.copy(lastSyncError = e.localizedMessage) }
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
                    statusText = if (it.hasPendingChanges) "Offline — changes queued for sync" else "Offline"
                )
            }
            if (!isAuto) _events.value = "Offline — backup will sync automatically when connected."
            return
        }

        scope.launch {
            syncMutex.withLock {
                _status.update { it.copy(isSyncing = true, lastSyncError = null, statusText = "Syncing backup to Google Drive...") }
                val syncDir = File(cacheDir, "gdrive_sync").apply { mkdirs() }
                val apkjFile = File(syncDir, BACKUP_APKJ_FILENAME)
                val apkgFile = File(syncDir, BACKUP_APKG_FILENAME)

                val outcome = runCatching {
                    val manifest = repo.exportAllToApkjFile(apkjFile)
                    val lastSha = repo.getSettingValue(KEY_LAST_SHA256)

                    withDriveToken(_status.value.accountName) { token ->
                        val remoteFiles = apiClient.listBackupFiles(folderId, token)
                        val existingApkjId = repo.getSettingValue(KEY_APKJ_FILE_ID)?.takeIf { id ->
                            id.isNotBlank() && remoteFiles.any { it.id == id }
                        } ?: remoteFiles.firstOrNull { it.name == BACKUP_APKJ_FILENAME }?.id

                        val shouldUploadApkj = !isAuto || existingApkjId == null || manifest.payloadSha256 != lastSha
                        if (shouldUploadApkj) {
                            val uploadedApkj = apiClient.uploadOrUpdateFile(
                                folderId = folderId,
                                existingFileId = existingApkjId,
                                fileName = BACKUP_APKJ_FILENAME,
                                localFile = apkjFile,
                                accessToken = token
                            )
                            repo.setSetting(KEY_APKJ_FILE_ID, uploadedApkj.id)
                        }

                        if (_status.value.includeApkgBackup && manifest.deckCount > 0) {
                            repo.exportAllToApkgFile(apkgFile)
                            val existingApkgId = repo.getSettingValue(KEY_APKG_FILE_ID)?.takeIf { id ->
                                id.isNotBlank() && remoteFiles.any { it.id == id }
                            } ?: remoteFiles.firstOrNull { it.name == BACKUP_APKG_FILENAME }?.id

                            if (shouldUploadApkj || existingApkgId == null) {
                                val uploadedApkg = apiClient.uploadOrUpdateFile(
                                    folderId = folderId,
                                    existingFileId = existingApkgId,
                                    fileName = BACKUP_APKG_FILENAME,
                                    localFile = apkgFile,
                                    accessToken = token
                                )
                                repo.setSetting(KEY_APKG_FILE_ID, uploadedApkg.id)
                            }
                        }

                        val updatedList = apiClient.listBackupFiles(folderId, token)
                        manifest.payloadSha256 to updatedList
                    }
                }

                apkjFile.delete()
                apkgFile.delete()

                outcome.onSuccess { (sha, files) ->
                    val now = System.currentTimeMillis()
                    repo.setSetting(KEY_LAST_BACKUP_AT, now.toString())
                    repo.setSetting(KEY_LAST_SHA256, sha)
                    repo.setSetting(KEY_PENDING_CHANGES, "false")
                    _status.update { cur ->
                        cur.copy(
                            isSyncing = false,
                            hasPendingChanges = false,
                            lastSuccessfulBackupAt = now,
                            lastSyncError = null,
                            availableBackups = files,
                            statusText = computeStatusText(true, cur.isOnline, false, false, null, now)
                        )
                    }
                    if (!isAuto) _events.value = "Google Drive backup complete"
                }.onFailure { e ->
                    val errMsg = e.localizedMessage ?: "Google Drive sync failed"
                    _status.update { cur ->
                        cur.copy(
                            isSyncing = false,
                            lastSyncError = errMsg,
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
                _status.update { it.copy(isRestoring = true, lastSyncError = null, statusText = "Downloading & validating ${file.name}...") }
                val restoreDir = File(cacheDir, "gdrive_restore").apply { mkdirs() }
                val localFile = File(restoreDir, file.name)

                val outcome = runCatching {
                    withDriveToken(_status.value.accountName) { token ->
                        apiClient.downloadFile(file.id, localFile, token)
                    }
                    lastDownloadedRestoreFile = localFile
                    val localSummary = repo.getLocalDataSummary()

                    when (file.type) {
                        DriveBackupFileType.APKJ -> {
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
                        DriveBackupFileType.APKG -> {
                            val detected = FileInputStream(localFile).use { repo.detectPackageType(it) }
                            require(detected == DetectedPackageType.APKG) {
                                "Backup validation failed: ${file.name} is not a valid .apkg archive."
                            }
                            if (localSummary.deckCount == 0 && localSummary.cardCount == 0) {
                                val (decks, cards) = FileInputStream(localFile).use { repo.importApkg(it) }
                                _events.value = "Restored $decks deck(s), $cards card(s) from .apkg"
                                null to null
                            } else {
                                RestoreConflictInfo(
                                    driveFile = file,
                                    inspectedApkj = null,
                                    localDeckCount = localSummary.deckCount,
                                    localCardCount = localSummary.cardCount,
                                    localReviewCount = localSummary.reviewCount,
                                    localLatestActivityAt = localSummary.latestActivityAt,
                                    backupDeckCount = 0,
                                    backupCardCount = 0,
                                    backupReviewCount = 0,
                                    backupTimestampMs = file.modifiedAtMs,
                                    isBackupOlderThanLocal = localSummary.latestActivityAt > file.modifiedAtMs
                                ) to null
                            }
                        }
                    }
                }

                outcome.onSuccess { (conflict, inspected) ->
                    if (conflict != null) {
                        _status.update {
                            it.copy(
                                isRestoring = false,
                                pendingRestoreConflict = conflict,
                                statusText = "Confirm restore"
                            )
                        }
                    } else {
                        localFile.delete()
                        if (inspected != null) {
                            _events.value = "Restored ${inspected.manifest.deckCount} deck(s), ${inspected.manifest.cardCount} card(s), and study history"
                        }
                        _status.update { cur ->
                            cur.copy(
                                isRestoring = false,
                                pendingRestoreConflict = null,
                                hasPendingChanges = false,
                                statusText = computeStatusText(cur.isConnected, cur.isOnline, false, false, null, cur.lastSuccessfulBackupAt)
                            )
                        }
                    }
                }.onFailure { e ->
                    localFile.delete()
                    val msg = e.localizedMessage ?: "Restore failed"
                    _status.update {
                        it.copy(
                            isRestoring = false,
                            lastSyncError = msg,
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
                _status.update { it.copy(isRestoring = true, pendingRestoreConflict = null, statusText = "Restoring backup...") }
                runCatching {
                    val inspected = conflict.inspectedApkj
                    if (inspected != null) {
                        val summary = repo.restoreFullBackup(inspected.payload, replaceExisting = replaceExisting)
                        "Restored ${summary.decksAdded} deck(s), ${summary.cardsAdded} card(s), ${summary.historyEntriesRestored} review(s)"
                    } else {
                        val file = lastDownloadedRestoreFile ?: error("Downloaded backup file missing")
                        val (decks, cards) = FileInputStream(file).use { repo.importApkg(it) }
                        "Imported $decks deck(s), $cards card(s) from .apkg"
                    }
                }.onSuccess { msg ->
                    lastDownloadedRestoreFile?.delete()
                    lastDownloadedRestoreFile = null
                    _events.value = msg
                    _status.update { cur ->
                        cur.copy(
                            isRestoring = false,
                            hasPendingChanges = false,
                            lastSyncError = null,
                            statusText = computeStatusText(cur.isConnected, cur.isOnline, false, false, null, cur.lastSuccessfulBackupAt)
                        )
                    }
                }.onFailure { e ->
                    val msg = e.localizedMessage ?: "Restore failed"
                    _status.update { it.copy(isRestoring = false, lastSyncError = msg, statusText = "Restore failed: $msg") }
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
                statusText = computeStatusText(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, cur.lastSyncError, cur.lastSuccessfulBackupAt)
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
                            statusText = computeStatusText(cur.isConnected, true, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSuccessfulBackupAt)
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
                            statusText = computeStatusText(cur.isConnected, stillOnline, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSuccessfulBackupAt)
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

    private fun computeStatusText(
        isConnected: Boolean,
        isOnline: Boolean,
        isSyncing: Boolean,
        hasPending: Boolean,
        lastError: String?,
        lastBackupAt: Long?
    ): String {
        return when {
            !isConnected -> "Not connected"
            isSyncing -> "Syncing..."
            !isOnline && hasPending -> "Offline — changes queued"
            !isOnline -> "Offline"
            lastError != null -> "Sync error"
            hasPending -> "Changes pending sync"
            lastBackupAt != null -> "Up to date"
            else -> "Connected (no backup yet)"
        }
    }
}
