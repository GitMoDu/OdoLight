package com.dogecoding.homelight.cloud

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.core.content.edit
import androidx.lifecycle.viewModelScope
import com.dogecoding.android_components.cloud.CloudStorageViewModel
import com.dogecoding.android_components.cloud.preferences.CloudPreferences
import com.dogecoding.homelight.HomeLightApp
import com.dogecoding.homelight.data.db.LampEntity
import com.dogecoding.homelight.data.db.OdometryCaptureEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Optional Google Drive / OneDrive cloud sync for HomeLight, built on `AndroidEmbedded`'s
 * [CloudStorageViewModel].
 *
 * Cloud storage structure under `HomeLight/`:
 * ```text
 * HomeLight/
 * ├── homelight_config.json        # App config + cloud provider breadcrumb + installationIds only
 * └── Lamps/                       # Standalone folder: one self-contained archive per lamp
 *     └── <installationId>.zip     # lamp.json (metadata + odometry captures) + optional icon.jpg
 * ```
 */
class HomeLightCloudViewModel(application: Application) : CloudStorageViewModel(application) {

    private val app = application as HomeLightApp
    private val repository = app.repository
    private val iconStorage = app.iconStorage
    private val syncPrefs = application.getSharedPreferences(SYNC_PREFS_NAME, Context.MODE_PRIVATE)

    private val _autoSyncEnabled = MutableStateFlow(
        syncPrefs.getBoolean(KEY_AUTO_SYNC_ENABLED, true),
    )
    val autoSyncEnabled: StateFlow<Boolean> = _autoSyncEnabled.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _lastSyncEpochMs = MutableStateFlow(
        syncPrefs.getLong(KEY_LAST_SYNC_EPOCH_MS, 0L).takeIf { it > 0L },
    )
    val lastSyncEpochMs: StateFlow<Long?> = _lastSyncEpochMs.asStateFlow()

    private val _lastSyncStatus = MutableStateFlow<String?>(null)
    val lastSyncStatus: StateFlow<String?> = _lastSyncStatus.asStateFlow()

    private var debouncedSyncJob: Job? = null

    @Volatile
    private var pendingImmediateSync = false

    init {
        // Trigger an initial sync once a cloud provider becomes active (sign-in or auto-login).
        viewModelScope.launch {
            activeProvider.collectLatest { provider ->
                if (provider != null && _autoSyncEnabled.value) {
                    delay(1_200L)
                    syncNow(silent = true)
                }
            }
        }

        // Auto-sync on local changes (lamp edits, icon updates, captures, removals).
        viewModelScope.launch {
            repository.localMutations.collect {
                if (_autoSyncEnabled.value &&
                    cloudProvider.value != CloudPreferences.PROVIDER_NONE &&
                    activeProvider.value != null
                ) {
                    scheduleDebouncedSync()
                }
            }
        }
    }

    override fun getRootName(): String = ROOT_FOLDER_NAME

    override fun getSubPath(): String = LAMPS_SUB_PATH

    override fun getSubPaths(): List<String> = listOf(LAMPS_SUB_PATH)

    fun isCloudConnected(): Boolean =
        cloudProvider.value != CloudPreferences.PROVIDER_NONE && activeProvider.value != null

    fun providerDisplayName(): String = when (cloudProvider.value) {
        CloudPreferences.PROVIDER_GOOGLE -> "Google Drive"
        CloudPreferences.PROVIDER_ONEDRIVE -> "Microsoft OneDrive"
        else -> "Local"
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        _autoSyncEnabled.value = enabled
        syncPrefs.edit { putBoolean(KEY_AUTO_SYNC_ENABLED, enabled) }
        if (enabled && activeProvider.value != null) {
            scheduleDebouncedSync()
        }
    }

    /**
     * Triggers an immediate cloud sync without waiting for the mutation debounce timer
     * (used right after capturing a lamp/odometry packet or attaching a lamp icon photo).
     * If a sync is already in flight, queues one immediate follow-up sync on completion.
     */
    fun syncImmediately(silent: Boolean = true) {
        if (!isCloudConnected()) return
        debouncedSyncJob?.cancel()
        if (_isSyncing.value) {
            pendingImmediateSync = true
            return
        }
        syncNow(silent = silent)
    }

    private fun scheduleDebouncedSync() {
        debouncedSyncJob?.cancel()
        debouncedSyncJob = viewModelScope.launch {
            delay(AUTO_SYNC_DEBOUNCE_MS)
            syncNow(silent = true)
        }
    }

    fun syncNow(silent: Boolean = false) {
        if (_isSyncing.value) {
            pendingImmediateSync = true
            return
        }

        viewModelScope.launch {
            val provider = activeProvider.value
            val providerKey = cloudProvider.value
            if (provider == null || providerKey == CloudPreferences.PROVIDER_NONE) {
                if (!silent) {
                    _lastSyncStatus.value = "Connect Google Drive or OneDrive first"
                }
                return@launch
            }

            _isSyncing.value = true
            _lastSyncStatus.value = "Syncing with ${providerDisplayName()}..."

            try {
                val rootPath = cloudPath.value ?: withTimeoutOrNull(5_000L) {
                    cloudPath.first { !it.isNullOrEmpty() }
                } ?: getRootName()

                val lampsFolder = "$rootPath/$LAMPS_SUB_PATH"
                val configPath = "$rootPath/$CONFIG_FILE_NAME"

                provider.createFolder(rootPath)
                provider.createFolder(lampsFolder)

                val now = System.currentTimeMillis()

                // 1. Read singular app config JSON (`HomeLight/homelight_config.json`) if present.
                val rootFiles = runCatching { provider.listFiles(rootPath) }
                    .getOrElse {
                        handleCloudError(it as? Exception ?: Exception(it), "listing HomeLight folder")
                        throw it
                    }
                val remoteConfig = if (rootFiles.any { !it.isFolder && it.name == CONFIG_FILE_NAME }) {
                    val out = ByteArrayOutputStream()
                    runCatching {
                        provider.readFile(configPath, out)
                        CloudSyncMerger.decodeAppConfig(out.toString(Charsets.UTF_8.name()))
                    }.getOrNull()
                } else {
                    null
                }

                // 2. Discover all standalone lamp zip packages inside `HomeLight/Lamps/`.
                val remoteLampFiles = runCatching { provider.listFiles(lampsFolder) }
                    .getOrDefault(emptyList())
                    .filter { !it.isFolder && it.name.endsWith(ZIP_EXTENSION, ignoreCase = true) }

                val remoteKeysFromFolder = remoteLampFiles
                    .map { it.name.removeSuffix(ZIP_EXTENSION) }
                val remoteKeysFromConfig = remoteConfig?.installationIds.orEmpty()
                    .filter { it.isNotBlank() }

                val remoteZipFileByKey = remoteLampFiles.associateBy {
                    it.name.removeSuffix(ZIP_EXTENSION)
                }
                val allRemoteKeys = (remoteKeysFromFolder + remoteKeysFromConfig).distinct()

                val remotePackages = LinkedHashMap<String, UnpackedLampPackage>()
                for (key in allRemoteKeys) {
                    val fileName = remoteZipFileByKey[key]?.name ?: "${sanitizeFileSegment(key)}$ZIP_EXTENSION"
                    val zipPath = "$lampsFolder/$fileName"
                    val out = ByteArrayOutputStream()
                    val unpacked = runCatching {
                        provider.readFile(zipPath, out)
                        CloudSyncMerger.unpackLampZip(out.toByteArray())
                    }.getOrNull()
                    if (unpacked != null) {
                        remotePackages[unpacked.installationKey] = unpacked
                    }
                }

                // 3. Load local lamps (non-demo or installationId-linked) & captures.
                val allLocalLamps = withContext(Dispatchers.IO) {
                    repository.getAllLampsIncludingDeleted()
                }
                val localByKey = LinkedHashMap<String, LampEntity>()
                for (lamp in allLocalLamps) {
                    val key = lamp.cloudInstallationKey() ?: continue
                    localByKey[key] = lamp
                }

                val allLocalCaptures = withContext(Dispatchers.IO) {
                    repository.getAllCaptures()
                }
                val localCapturesByLampId = allLocalCaptures.groupBy { it.lampId }

                // 4. Merge each lamp package (metadata + odometry captures + embedded icon.jpg).
                val allKeys = (localByKey.keys + remotePackages.keys).distinct()
                val mergedLampsToSave = mutableListOf<LampEntity>()
                val mergedCapturesToSave = mutableListOf<OdometryCaptureEntity>()
                val activeInstallationIds = mutableListOf<String>()
                var totalSyncedCaptures = 0

                for (key in allKeys) {
                    val localLamp = localByKey[key]
                    val remotePkg = remotePackages[key]
                    val remoteLamp = remotePkg?.lamp

                    var winningLamp = CloudSyncMerger.mergeLamp(localLamp, remoteLamp) ?: continue

                    // Reconcile icon.jpg embedded inside the lamp's zip archive.
                    var localIconBytes: ByteArray? = null
                    val winningIconFile = winningLamp.localIconFileName()
                    val remoteIconBytes = remotePkg?.iconJpegBytes

                    if (!winningLamp.isDeleted) {
                        if (winningIconFile != null && iconStorage.hasIconFile(winningIconFile)) {
                            localIconBytes = iconStorage.readIconBytes(winningIconFile)
                        } else if (remoteIconBytes != null && remoteIconBytes.isNotEmpty()) {
                            // Restore icon picture from the zip archive into local icon storage.
                            val targetFileName = winningIconFile ?: "lamp_${sanitizeFileSegment(key)}.jpg"
                            iconStorage.writeIconBytes(targetFileName, remoteIconBytes)
                            if (winningLamp.iconRef != "${LampEntity.FILE_PREFIX}$targetFileName") {
                                winningLamp = winningLamp.copy(iconRef = "${LampEntity.FILE_PREFIX}$targetFileName")
                            }
                            localIconBytes = remoteIconBytes
                        }
                    }

                    val localCaptures = localLamp?.let { localCapturesByLampId[it.id].orEmpty() }.orEmpty()
                        .map { it.copy(lampId = winningLamp.id) }
                    val remoteCaptures = remotePkg?.captures.orEmpty()
                        .map { it.copy(lampId = winningLamp.id) }
                    val mergedCaptures = if (winningLamp.isDeleted) {
                        emptyList()
                    } else {
                        CloudSyncMerger.mergeCaptures(
                            local = localCaptures,
                            remote = remoteCaptures,
                            clearedAtEpochMs = winningLamp.historyClearedAtEpochMs,
                        )
                    }

                    mergedLampsToSave.add(winningLamp)
                    if (!winningLamp.isDeleted) {
                        activeInstallationIds.add(key)
                        mergedCapturesToSave.addAll(mergedCaptures)
                        totalSyncedCaptures += mergedCaptures.size
                    }

                    // Upload standalone `HomeLight/Lamps/<installationId>.zip` if new or modified.
                    val needsZipUpload = remotePkg == null ||
                        winningLamp != remoteLamp ||
                        mergedCaptures.map { it.id } != remoteCaptures.map { it.id } ||
                        localCaptures.any {
                            !it.isDemo && !it.syncedToCloud &&
                                it.capturedAtEpochMs > winningLamp.historyClearedAtEpochMs
                        } ||
                        (localIconBytes != null && !localIconBytes.contentEquals(remoteIconBytes))

                    if (needsZipUpload) {
                        val zipBytes = CloudSyncMerger.packLampZip(
                            installationKey = key,
                            lamp = winningLamp,
                            captures = mergedCaptures,
                            iconJpegBytes = localIconBytes,
                            nowEpochMs = now,
                        )
                        val zipPath = "$lampsFolder/${sanitizeFileSegment(key)}$ZIP_EXTENSION"
                        provider.writeFile(
                            filePath = zipPath,
                            inputStream = ByteArrayInputStream(zipBytes),
                            mimeType = "application/zip",
                        )
                    }
                }

                // 5. Persist merged lamps & captures locally and mark synced.
                withContext(Dispatchers.IO) {
                    repository.applyMergedCloudData(mergedLampsToSave, mergedCapturesToSave)
                    for (lamp in mergedLampsToSave) {
                        repository.markLampCapturesSynced(lamp.id)
                    }
                }

                // 6. Write singular app config (`HomeLight/homelight_config.json`) listing ONLY
                //    non-auth config, cloud storage breadcrumb, and active installationIds.
                val configDto = CloudAppConfigDto(
                    schemaVersion = CloudAppConfigDto.CURRENT_SCHEMA_VERSION,
                    updatedAtEpochMs = now,
                    cloudStorage = CloudStorageBreadcrumbDto(
                        provider = providerKey,
                        providerDisplayName = providerDisplayName(),
                        rootFolder = rootPath,
                    ),
                    appConfig = CloudAppPreferencesDto(
                        autoSyncEnabled = _autoSyncEnabled.value,
                    ),
                    installationIds = activeInstallationIds.sorted(),
                )
                val configJson = CloudSyncMerger.encodeAppConfig(configDto)
                provider.writeFile(
                    filePath = configPath,
                    inputStream = ByteArrayInputStream(configJson.toByteArray(Charsets.UTF_8)),
                    mimeType = "application/json",
                )

                _lastSyncEpochMs.value = now
                syncPrefs.edit { putLong(KEY_LAST_SYNC_EPOCH_MS, now) }
                _lastSyncStatus.value =
                    "Synced ${activeInstallationIds.size} ${if (activeInstallationIds.size == 1) "lamp" else "lamps"} & $totalSyncedCaptures records"
                refreshStorageUsage()
            } catch (e: Exception) {
                Log.e(TAG, "Cloud sync failed: ${e.message}", e)
                handleCloudError(e, "HomeLight sync")
                _lastSyncStatus.value = "Sync failed: ${e.message ?: "Unknown error"}"
            } finally {
                _isSyncing.value = false
                if (pendingImmediateSync) {
                    pendingImmediateSync = false
                    syncNow(silent = true)
                }
            }
        }
    }

    private fun sanitizeFileSegment(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9._-]"), "_")

    companion object {
        private const val TAG = "HomeLightCloudVM"
        private const val SYNC_PREFS_NAME = "homelight_cloud_sync_prefs"
        private const val KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled"
        private const val KEY_LAST_SYNC_EPOCH_MS = "last_sync_epoch_ms"
        private const val AUTO_SYNC_DEBOUNCE_MS = 2_000L

        const val ROOT_FOLDER_NAME = "HomeLight"
        const val LAMPS_SUB_PATH = "Lamps"
        const val CONFIG_FILE_NAME = "homelight_config.json"
        const val ZIP_EXTENSION = ".zip"
    }
}
