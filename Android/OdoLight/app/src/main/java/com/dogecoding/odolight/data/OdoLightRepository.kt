package com.dogecoding.odolight.data

import android.content.Context
import android.net.Uri
import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.data.db.OdoLightDao
import com.dogecoding.odolight.data.db.OdometryCaptureEntity
import com.dogecoding.odolight.protocol.CapturedInstallationReport
import com.dogecoding.odolight.protocol.CfsErrorReportFormatter
import com.dogecoding.odolight.protocol.DecodedInstallationMetrics
import com.dogecoding.odolight.protocol.InstallationReportCodec
import com.dogecoding.odolight.protocol.LampFixtureEnum
import com.dogecoding.odolight.protocol.LampLayoutEnum
import com.dogecoding.odolight.protocol.LampType
import com.dogecoding.odolight.protocol.InstallationRecordFormats
import com.dogecoding.odolight.protocol.PlaceContextEnum
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.vision.BlobLayoutPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import java.util.Base64
import java.util.UUID

data class LampSummary(
    val lamp: LampEntity,
    val latestCapture: OdometryCaptureEntity?,
    val captureCount: Int,
    val activeErrorCapture: OdometryCaptureEntity? = null,
) {
    val decodedLatestMetrics: DecodedInstallationMetrics?
        get() = latestCapture?.let {
            InstallationReportCodec.decode(it.installationPayloadBytes())
        }
}

data class LampDetail(
    val lamp: LampEntity,
    val captures: List<OdometryCaptureEntity>,
) {
    /** Latest non-error odometry capture so boot errors never clobber odometry or profile data. */
    val latestCapture: OdometryCaptureEntity?
        get() = captures.firstOrNull { !it.isErrorReport }

    /**
     * Most recent ErrorReport capture when it is at least as recent as the latest odometry capture.
     * Automatically clears once a newer healthy odometry report is scanned.
     */
    val activeErrorCapture: OdometryCaptureEntity?
        get() {
            val latestError = captures.firstOrNull { it.isErrorReport } ?: return null
            val latestOdo = latestCapture
            return if (latestOdo == null || latestError.capturedAtEpochMs >= latestOdo.capturedAtEpochMs) {
                latestError
            } else {
                null
            }
        }

    val decodedLatestMetrics: DecodedInstallationMetrics?
        get() = latestCapture?.let {
            InstallationReportCodec.decode(it.installationPayloadBytes())
        }
}

class OdoLightRepository(
    context: Context,
    private val dao: OdoLightDao,
    val iconStorage: LampIconStorage,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _localMutations = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    val localMutations: SharedFlow<Unit> = _localMutations.asSharedFlow()

    val lampsWithSummary: Flow<List<LampSummary>> = combine(
        dao.observeActiveLamps(),
        dao.observeAllCaptures(),
    ) { lamps, captures ->
        val capturesByLamp = captures.groupBy { it.lampId }
        lamps.map { lamp ->
            val lampCaptures = capturesByLamp[lamp.id].orEmpty()
            val latestOdo = lampCaptures.firstOrNull { !it.isErrorReport }
            val latestError = lampCaptures.firstOrNull { it.isErrorReport }
            val activeError = if (latestError != null &&
                (latestOdo == null || latestError.capturedAtEpochMs >= latestOdo.capturedAtEpochMs)
            ) {
                latestError
            } else {
                null
            }
            LampSummary(
                lamp = lamp,
                latestCapture = latestOdo,
                captureCount = lampCaptures.size,
                activeErrorCapture = activeError,
            )
        }
    }

    fun observeLampDetail(lampId: String): Flow<LampDetail?> = combine(
        dao.observeLamp(lampId),
        dao.observeCapturesForLamp(lampId),
    ) { lamp, captures ->
        lamp?.let { LampDetail(lamp = it, captures = captures) }
    }

    suspend fun seedDemoLampsIfFirstRun() {
        val alreadySeeded = prefs.getBoolean(KEY_DEMO_SEEDED, false)
        val storedSeedVersion = prefs.getInt(KEY_DEMO_SEED_VERSION, 0)
        if (!alreadySeeded && dao.getTotalLampRowCount() == 0) {
            val now = System.currentTimeMillis()
            dao.upsertLamps(DemoLampSeeder.createDemoLamps(now))
            dao.upsertCaptures(DemoLampSeeder.createDemoCaptures(now))
            prefs.edit()
                .putBoolean(KEY_DEMO_SEEDED, true)
                .putInt(KEY_DEMO_SEED_VERSION, CURRENT_DEMO_SEED_VERSION)
                .apply()
            return
        }
        if (!alreadySeeded) {
            prefs.edit().putBoolean(KEY_DEMO_SEEDED, true).apply()
        }
        if (storedSeedVersion < CURRENT_DEMO_SEED_VERSION) {
            refreshExistingShippedDemoLamps()
            prefs.edit().putInt(KEY_DEMO_SEED_VERSION, CURRENT_DEMO_SEED_VERSION).apply()
        }
    }

    /**
     * Updates any active (non-deleted) shipped demo lamps and their shipped demo captures
     * when the demo CFS payload or hardware metadata schema revision changes, without
     * resurrecting demo lamps the user explicitly deleted.
     */
    private suspend fun refreshExistingShippedDemoLamps() {
        val now = System.currentTimeMillis()
        val demoLamps = DemoLampSeeder.createDemoLamps(now)
        val demoCaptures = DemoLampSeeder.createDemoCaptures(now)
        val refreshedLampIds = HashSet<String>()
        for (demo in demoLamps) {
            val existing = dao.getLampById(demo.id)
            if (existing != null && !existing.isDeleted && existing.isShippedDemo) {
                dao.upsertLamp(
                    demo.copy(
                        iconRef = existing.iconRef,
                        createdAtEpochMs = existing.createdAtEpochMs,
                        updatedAtEpochMs = now,
                    ),
                )
                refreshedLampIds += demo.id
            }
        }
        val capturesToRefresh = demoCaptures.filter { it.lampId in refreshedLampIds }
        if (capturesToRefresh.isNotEmpty()) {
            dao.upsertCaptures(capturesToRefresh)
        }
    }

    suspend fun restoreShippedDemoLamps() {
        val now = System.currentTimeMillis()
        val demoLamps = DemoLampSeeder.createDemoLamps(now)
        val demoCaptures = DemoLampSeeder.createDemoCaptures(now)
        for (demo in demoLamps) {
            val existing = dao.getLampById(demo.id)
            dao.upsertLamp(
                demo.copy(
                    iconRef = existing?.takeIf { !it.isDeleted }?.iconRef,
                    createdAtEpochMs = existing?.createdAtEpochMs ?: demo.createdAtEpochMs,
                    updatedAtEpochMs = now,
                    isDeleted = false,
                ),
            )
        }
        if (demoCaptures.isNotEmpty()) {
            dao.upsertCaptures(demoCaptures)
        }
        notifyLocalMutation()
    }

    suspend fun addLamp(
        name: String,
        location: String,
        lampType: LampType,
        hardwareSummary: String,
        notes: String,
        preferredBlobLayout: BlobLayoutPreset,
        iconRef: String?,
        preallocatedId: String? = null,
    ): LampEntity {
        val now = System.currentTimeMillis()
        val lamp = LampEntity(
            id = preallocatedId ?: UUID.randomUUID().toString(),
            name = name.trim(),
            location = location.trim(),
            lampType = lampType.name,
            hardwareSummary = hardwareSummary.trim(),
            notes = notes.trim(),
            preferredBlobLayout = preferredBlobLayout.name,
            iconRef = iconRef,
            accentColorHex = lampType.defaultAccentHex,
            isShippedDemo = false,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            isDeleted = false,
        )
        dao.upsertLamp(lamp)
        notifyLocalMutation()
        return lamp
    }

    suspend fun updateLamp(
        lampId: String,
        name: String,
        location: String,
        lampType: LampType,
        hardwareSummary: String,
        notes: String,
        preferredBlobLayout: BlobLayoutPreset,
        iconRef: String?,
    ) {
        val existing = dao.getLampById(lampId) ?: return
        val oldLocalFile = existing.localIconFileName()
        val newLocalFile = iconRef?.takeIf { it.startsWith(LampEntity.FILE_PREFIX) }
            ?.removePrefix(LampEntity.FILE_PREFIX)
        if (oldLocalFile != null && oldLocalFile != newLocalFile) {
            iconStorage.deleteIconFile(oldLocalFile)
        }

        val updated = existing.copy(
            name = name.trim(),
            location = location.trim(),
            lampType = lampType.name,
            hardwareSummary = hardwareSummary.trim(),
            notes = notes.trim(),
            preferredBlobLayout = preferredBlobLayout.name,
            iconRef = iconRef,
            accentColorHex = lampType.defaultAccentHex,
            updatedAtEpochMs = System.currentTimeMillis(),
            isDeleted = false,
        )
        dao.upsertLamp(updated)
        notifyLocalMutation()
    }

    suspend fun updateLampBasics(
        lampId: String,
        name: String,
        location: String,
    ) {
        val existing = dao.getLampById(lampId) ?: return
        val trimmedName = name.trim().ifBlank { existing.name }
        val trimmedLocation = location.trim()
        if (trimmedName == existing.name && trimmedLocation == existing.location) return
        dao.upsertLamp(
            existing.copy(
                name = trimmedName,
                location = trimmedLocation,
                updatedAtEpochMs = System.currentTimeMillis(),
            ),
        )
        notifyLocalMutation()
    }

    suspend fun updateLampIconFromUri(lampId: String, sourceUri: Uri): Boolean {
        val existing = dao.getLampById(lampId) ?: return false
        val newIconRef = iconStorage.saveIconFromUri(lampId, sourceUri) ?: return false
        existing.localIconFileName()?.let { oldFile ->
            val newFile = newIconRef.removePrefix(LampEntity.FILE_PREFIX)
            if (oldFile != newFile) iconStorage.deleteIconFile(oldFile)
        }
        dao.upsertLamp(
            existing.copy(
                iconRef = newIconRef,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
        )
        notifyLocalMutation()
        return true
    }

    suspend fun clearLampIcon(lampId: String) {
        val existing = dao.getLampById(lampId) ?: return
        existing.localIconFileName()?.let { iconStorage.deleteIconFile(it) }
        dao.upsertLamp(
            existing.copy(
                iconRef = null,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
        )
        notifyLocalMutation()
    }

    suspend fun removeLamp(lampId: String) {
        val existing = dao.getLampById(lampId) ?: return
        existing.localIconFileName()?.let { iconStorage.deleteIconFile(it) }
        val now = System.currentTimeMillis()
        val maxCaptureTs = dao.getCapturesForLamp(lampId).maxOfOrNull { it.capturedAtEpochMs } ?: 0L
        val clearedAt = maxOf(now, maxCaptureTs, existing.historyClearedAtEpochMs)
        dao.deleteCapturesForLamp(lampId)
        dao.upsertLamp(
            existing.copy(
                iconRef = null,
                isDeleted = true,
                historyClearedAtEpochMs = clearedAt,
                updatedAtEpochMs = maxOf(now, existing.updatedAtEpochMs + 1L),
            ),
        )
        notifyLocalMutation()
    }

    suspend fun clearCaptureHistory(lampId: String) {
        val existing = dao.getLampById(lampId) ?: return
        val now = System.currentTimeMillis()
        val maxCaptureTs = dao.getCapturesForLamp(lampId).maxOfOrNull { it.capturedAtEpochMs } ?: 0L
        val clearedAt = maxOf(now, maxCaptureTs, existing.historyClearedAtEpochMs)
        dao.deleteCapturesForLamp(lampId)
        dao.upsertLamp(
            existing.copy(
                historyClearedAtEpochMs = clearedAt,
                updatedAtEpochMs = maxOf(now, existing.updatedAtEpochMs + 1L),
            ),
        )
        notifyLocalMutation()
    }

    enum class LampMatchKind {
        MATCHED_EXISTING,
        CREATED_NEW,
        /** ErrorReport whose deviceId is absent or does not match any active lamp (shown without saving). */
        UNMATCHED_DIAGNOSTIC,
    }

    data class ResolvedOpticalCapture(
        val lamp: LampEntity?,
        val capture: OdometryCaptureEntity?,
        val matchKind: LampMatchKind,
    )

    /**
     * Resolves the transmitting lamp strictly by `OpticalOutput`'s `installationId`.
     *
     * - For Inertia CFS `ErrorReport` packets:
     *   - Existing active lamp matching `deviceId` -> appends the error capture without
     *     overwriting the lamp's hardware metadata or optical profile ([LampMatchKind.MATCHED_EXISTING]).
     *   - Unknown or anonymous `deviceId` -> returns [LampMatchKind.UNMATCHED_DIAGNOSTIC] with
     *     `lamp = null, capture = null` so the scanner displays the diagnostic without creating a ghost lamp.
     * - For normal OdoLight odometry reports:
     *   - Existing active lamp with the same `installationId` -> appends the capture ([LampMatchKind.MATCHED_EXISTING]).
     *   - Unseen (or previously removed) `installationId` -> creates/revives a lamp keyed deterministically
     *     by `"0x%08X"` so multi-device cloud sync converges on the same `Lamps/<id>.zip` package, and
     *     signals [LampMatchKind.CREATED_NEW] so the scanner can present the "New lamp found!" icon prompt.
     */
    suspend fun resolveAndSaveOpticalCapture(
        report: CapturedInstallationReport,
    ): ResolvedOpticalCapture {
        val meta = report.metadata
        val now = System.currentTimeMillis()
        val instId = meta?.installationId

        if (report.isErrorReport) {
            val active = if (instId != null) dao.findActiveLampByInstallationId(instId) else null
            if (active != null) {
                val capture = saveOpticalCapture(active.id, report)
                return ResolvedOpticalCapture(
                    lamp = active,
                    capture = capture,
                    matchKind = LampMatchKind.MATCHED_EXISTING,
                )
            }
            return ResolvedOpticalCapture(
                lamp = null,
                capture = null,
                matchKind = LampMatchKind.UNMATCHED_DIAGNOSTIC,
            )
        }

        val instName = meta?.installationName?.trim().orEmpty()

        val observedProfileName = report.opticalProfile?.name
        val (resolvedLamp, matchKind) = if (instId != null) {
            val active = dao.findActiveLampByInstallationId(instId)
            if (active != null) {
                val newFix = if (meta.fixture != LampFixtureEnum.UNKNOWN) meta.fixture.name else active.fixtureName
                val newLay = if (meta.layout != LampLayoutEnum.UNKNOWN) {
                    meta.layout.name
                } else {
                    active.layoutName
                }
                val newPlace = if (meta.placeContext != PlaceContextEnum.UNKNOWN) meta.placeContext.name else active.placeContextName
                val newProfile = observedProfileName ?: active.opticalProfileName
                val updated = if (newFix != active.fixtureName ||
                    newLay != active.layoutName ||
                    newPlace != active.placeContextName ||
                    newProfile != active.opticalProfileName
                ) {
                    val modified = active.copy(
                        fixtureName = newFix,
                        layoutName = newLay,
                        placeContextName = newPlace,
                        opticalProfileName = newProfile,
                        updatedAtEpochMs = maxOf(now, active.updatedAtEpochMs + 1L),
                    )
                    dao.upsertLamp(modified)
                    modified
                } else {
                    active
                }
                updated to LampMatchKind.MATCHED_EXISTING
            } else {
                val previous = dao.findAnyLampByInstallationId(instId)
                val canonicalId = previous?.id ?: LampEntity.canonicalIdForInstallation(instId)
                val displayName = instName.ifBlank {
                    previous?.name?.takeIf { it.isNotBlank() } ?: "Lamp $canonicalId"
                }
                val created = LampEntity(
                    id = canonicalId,
                    installationId = instId,
                    name = displayName,
                    location = previous?.location.orEmpty(),
                    lampType = LampType.GENERIC_LAMP.name,
                    fixtureName = meta.fixture.name,
                    layoutName = meta.layout.name,
                    placeContextName = meta.placeContext.name,
                    hardwareSummary = "ID $canonicalId · Format ${InstallationRecordFormats.formatHex(meta.recordFormat)}",
                    notes = previous?.notes?.takeIf { it.isNotBlank() }
                        ?: "Discovered via OdoLight OpticalOutput stream.",
                    preferredBlobLayout = previous?.preferredBlobLayout ?: BlobLayoutPreset.HORIZONTAL_STRIP.name,
                    opticalProfileName = observedProfileName ?: previous?.opticalProfileName,
                    iconRef = null,
                    accentColorHex = LampType.GENERIC_LAMP.defaultAccentHex,
                    isShippedDemo = false,
                    createdAtEpochMs = previous?.createdAtEpochMs ?: now,
                    updatedAtEpochMs = maxOf(now, (previous?.updatedAtEpochMs ?: 0L) + 1L),
                    isDeleted = false,
                    historyClearedAtEpochMs = previous?.historyClearedAtEpochMs ?: 0L,
                )
                dao.upsertLamp(created)
                created to LampMatchKind.CREATED_NEW
            }
        } else {
            val created = LampEntity(
                id = UUID.randomUUID().toString(),
                installationId = null,
                name = instName.ifBlank { "Scanned Lamp" },
                location = "",
                lampType = LampType.CUSTOM.name,
                fixtureName = meta?.fixture?.name ?: LampFixtureEnum.UNKNOWN.name,
                layoutName = meta?.layout?.name ?: LampLayoutEnum.UNKNOWN.name,
                placeContextName = meta?.placeContext?.name ?: PlaceContextEnum.UNKNOWN.name,
                hardwareSummary = "Captured via OpticalOutput",
                notes = "",
                preferredBlobLayout = BlobLayoutPreset.HORIZONTAL_STRIP.name,
                opticalProfileName = observedProfileName,
                iconRef = null,
                accentColorHex = LampType.CUSTOM.defaultAccentHex,
                isShippedDemo = false,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                isDeleted = false,
            )
            dao.upsertLamp(created)
            created to LampMatchKind.CREATED_NEW
        }

        val capture = saveOpticalCapture(resolvedLamp.id, report)
        return ResolvedOpticalCapture(
            lamp = resolvedLamp,
            capture = capture,
            matchKind = matchKind,
        )
    }

    suspend fun saveOpticalCapture(
        lampId: String,
        report: CapturedInstallationReport,
    ): OdometryCaptureEntity {
        val encoder = Base64.getEncoder()
        val meta = report.metadata
        val lampClearedAt = dao.getLampById(lampId)?.historyClearedAtEpochMs ?: 0L
        val effectiveCapturedAt = if (lampClearedAt > 0L) {
            maxOf(report.capturedAtEpochMs, lampClearedAt + 1L)
        } else {
            report.capturedAtEpochMs
        }
        val errorReport = report.errorReport
        val entity = OdometryCaptureEntity(
            id = UUID.randomUUID().toString(),
            lampId = lampId,
            capturedAtEpochMs = effectiveCapturedAt,
            recordVersion = report.header?.version ?: 0,
            startDateIso = report.base?.startDate?.toIsoString(),
            bootCounter = report.base?.bootCounter?.toLong() ?: 0L,
            upTimeSeconds = report.base?.upTimeSeconds?.toLong() ?: 0L,
            installationPayloadBase64 = encoder.encodeToString(report.installationPayload),
            rawFrameBase64 = encoder.encodeToString(report.rawBytes),
            linkCrcValid = report.linkCrcValid,
            recordChecksumValid = report.recordChecksumValid,
            isDemo = false,
            syncedToCloud = false,
            opticalInstallationId = meta?.installationId,
            opticalInstallationName = meta?.installationName?.takeIf { it.isNotBlank() },
            recordFormat = meta?.recordFormat ?: 0,
            errorCode = errorReport?.errorInfo?.bootCode?.toInt() ?: 0,
            errorLog = errorReport?.let { CfsErrorReportFormatter.formatCompactLog(it) },
        )
        dao.upsertCapture(entity)
        notifyLocalMutation()
        return entity
    }

    // --- Cloud sync data accessors ---

    suspend fun getAllLampsIncludingDeleted(): List<LampEntity> =
        dao.getAllLampsIncludingDeleted()

    suspend fun getAllCaptures(): List<OdometryCaptureEntity> =
        dao.getAllCaptures()

    suspend fun applyMergedCloudData(
        mergedLamps: List<LampEntity>,
        mergedCaptures: List<OdometryCaptureEntity>,
    ) {
        val effectiveLamps = mutableListOf<LampEntity>()
        val effectiveClearedByLampId = HashMap<String, Long>(mergedLamps.size)
        val deletedLampIds = HashSet<String>()

        for (incomingLamp in mergedLamps) {
            val currentLocal = dao.getLampById(incomingLamp.id)
            val resolvedLamp = if (currentLocal == null) {
                incomingLamp
            } else {
                val effectiveClearedAt = maxOf(
                    incomingLamp.historyClearedAtEpochMs,
                    currentLocal.historyClearedAtEpochMs,
                )
                val base = if (currentLocal.updatedAtEpochMs > incomingLamp.updatedAtEpochMs) {
                    currentLocal
                } else {
                    incomingLamp
                }
                base.copy(historyClearedAtEpochMs = effectiveClearedAt)
            }
            effectiveLamps.add(resolvedLamp)
            effectiveClearedByLampId[resolvedLamp.id] = resolvedLamp.historyClearedAtEpochMs
            if (resolvedLamp.isDeleted) {
                deletedLampIds.add(resolvedLamp.id)
            }
        }

        if (effectiveLamps.isNotEmpty()) {
            dao.upsertLamps(effectiveLamps)
        }

        val capturesToUpsert = mergedCaptures.filter { capture ->
            if (capture.lampId in deletedLampIds) return@filter false
            val clearedAt = effectiveClearedByLampId[capture.lampId] ?: 0L
            capture.isDemo || capture.capturedAtEpochMs > clearedAt
        }
        if (capturesToUpsert.isNotEmpty()) {
            dao.upsertCaptures(capturesToUpsert)
        }

        for (lamp in effectiveLamps) {
            if (lamp.isDeleted) {
                dao.deleteCapturesForLamp(lamp.id)
            } else if (lamp.historyClearedAtEpochMs > 0L) {
                dao.deleteNonDemoCapturesClearedAtOrBefore(lamp.id, lamp.historyClearedAtEpochMs)
            }
        }
    }

    suspend fun markLampCapturesSynced(lampId: String) {
        dao.markLampCapturesSynced(lampId)
    }

    private fun notifyLocalMutation() {
        _localMutations.tryEmit(Unit)
    }

    companion object {
        private const val PREFS_NAME = "odolight_app_prefs"
        private const val KEY_DEMO_SEEDED = "demo_lamps_seeded_v1"
        private const val KEY_DEMO_SEED_VERSION = "demo_lamps_seed_version"
        private const val CURRENT_DEMO_SEED_VERSION = 4
    }
}
