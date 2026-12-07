package com.dogecoding.homelight.data

import android.content.Context
import android.net.Uri
import com.dogecoding.homelight.data.db.HomeLightDao
import com.dogecoding.homelight.data.db.LampEntity
import com.dogecoding.homelight.data.db.OdometryCaptureEntity
import com.dogecoding.homelight.protocol.CapturedOdometryDump
import com.dogecoding.homelight.protocol.DecodedInstallationMetrics
import com.dogecoding.homelight.protocol.InstallationOdometryCodec
import com.dogecoding.homelight.protocol.LampType
import com.dogecoding.homelight.protocol.OpticalRecordFormats
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.BlobLayoutPreset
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
) {
    val decodedLatestMetrics: DecodedInstallationMetrics?
        get() = latestCapture?.let {
            InstallationOdometryCodec.decodeForStoredCapture(
                recordFormat = it.recordFormat,
                payload = it.installationPayloadBytes(),
                isDemo = it.isDemo,
                demoLampType = lamp.resolvedLampType(),
            )
        }
}

data class LampDetail(
    val lamp: LampEntity,
    val captures: List<OdometryCaptureEntity>,
) {
    val latestCapture: OdometryCaptureEntity? get() = captures.firstOrNull()
    val decodedLatestMetrics: DecodedInstallationMetrics?
        get() = latestCapture?.let {
            InstallationOdometryCodec.decodeForStoredCapture(
                recordFormat = it.recordFormat,
                payload = it.installationPayloadBytes(),
                isDemo = it.isDemo,
                demoLampType = lamp.resolvedLampType(),
            )
        }
}

class HomeLightRepository(
    context: Context,
    private val dao: HomeLightDao,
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
            LampSummary(
                lamp = lamp,
                latestCapture = lampCaptures.firstOrNull(),
                captureCount = lampCaptures.size,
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
        if (!alreadySeeded && dao.getTotalLampRowCount() == 0) {
            val now = System.currentTimeMillis()
            dao.upsertLamps(DemoLampSeeder.createDemoLamps(now))
            dao.upsertCaptures(DemoLampSeeder.createDemoCaptures(now))
            prefs.edit().putBoolean(KEY_DEMO_SEEDED, true).apply()
        } else if (!alreadySeeded) {
            prefs.edit().putBoolean(KEY_DEMO_SEEDED, true).apply()
        }
    }

    suspend fun restoreShippedDemoLamps() {
        val now = System.currentTimeMillis()
        val demoLamps = DemoLampSeeder.createDemoLamps(now)
        val demoCaptures = DemoLampSeeder.createDemoCaptures(now)
        for (demo in demoLamps) {
            val existing = dao.getLampById(demo.id)
            if (existing == null || existing.isDeleted) {
                dao.upsertLamp(demo.copy(updatedAtEpochMs = now, isDeleted = false))
            }
        }
        val existingCaptures = dao.getAllCaptures().map { it.id }.toSet()
        val missingDemoCaptures = demoCaptures.filter { it.id !in existingCaptures }
        if (missingDemoCaptures.isNotEmpty()) {
            dao.upsertCaptures(missingDemoCaptures)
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
    }

    data class ResolvedOpticalCapture(
        val lamp: LampEntity,
        val capture: OdometryCaptureEntity,
        val matchKind: LampMatchKind,
    )

    /**
     * Resolves the transmitting lamp strictly by `OpticalOutput`'s `installationId`.
     *
     * - Existing active lamp with the same `installationId` -> appends the capture ([LampMatchKind.MATCHED_EXISTING]).
     * - Unseen (or previously removed) `installationId` -> creates/revives a lamp keyed deterministically
     *   by `"0x%08X"` so multi-device cloud sync converges on the same `Lamps/<id>.zip` package, and
     *   signals [LampMatchKind.CREATED_NEW] so the scanner can present the "New lamp found!" icon prompt.
     */
    suspend fun resolveAndSaveOpticalCapture(
        dump: CapturedOdometryDump,
    ): ResolvedOpticalCapture {
        val meta = dump.metadata
        val now = System.currentTimeMillis()
        val instId = meta?.installationId
        val instName = meta?.installationName?.trim().orEmpty()

        val (resolvedLamp, matchKind) = if (instId != null) {
            val active = dao.findActiveLampByInstallationId(instId)
            if (active != null) {
                active to LampMatchKind.MATCHED_EXISTING
            } else {
                val previous = dao.findAnyLampByInstallationId(instId)
                val inferredType = inferLampTypeFromPacket(
                    installationName = instName,
                    recordFormat = meta.recordFormat,
                )
                val canonicalId = previous?.id ?: LampEntity.canonicalIdForInstallation(instId)
                val displayName = instName.ifBlank {
                    previous?.name?.takeIf { it.isNotBlank() } ?: "Lamp $canonicalId"
                }
                val created = LampEntity(
                    id = canonicalId,
                    installationId = instId,
                    name = displayName,
                    location = previous?.location.orEmpty(),
                    lampType = inferredType.name,
                    hardwareSummary = "Optical ID $canonicalId · Format ${OpticalRecordFormats.formatHex(meta.recordFormat)}",
                    notes = previous?.notes?.takeIf { it.isNotBlank() }
                        ?: "Discovered via HomeLight OpticalOutput stream.",
                    preferredBlobLayout = BlobLayoutPreset.HORIZONTAL_STRIP.name,
                    iconRef = null,
                    accentColorHex = inferredType.defaultAccentHex,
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
                hardwareSummary = "Captured via OpticalOutput",
                notes = "",
                preferredBlobLayout = BlobLayoutPreset.HORIZONTAL_STRIP.name,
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

        val capture = saveOpticalCapture(resolvedLamp.id, dump)
        return ResolvedOpticalCapture(
            lamp = resolvedLamp,
            capture = capture,
            matchKind = matchKind,
        )
    }

    suspend fun saveOpticalCapture(
        lampId: String,
        dump: CapturedOdometryDump,
    ): OdometryCaptureEntity {
        val encoder = Base64.getEncoder()
        val meta = dump.metadata
        val lampClearedAt = dao.getLampById(lampId)?.historyClearedAtEpochMs ?: 0L
        val effectiveCapturedAt = if (lampClearedAt > 0L) {
            maxOf(dump.capturedAtEpochMs, lampClearedAt + 1L)
        } else {
            dump.capturedAtEpochMs
        }
        val entity = OdometryCaptureEntity(
            id = UUID.randomUUID().toString(),
            lampId = lampId,
            capturedAtEpochMs = effectiveCapturedAt,
            recordVersion = dump.header?.version ?: 0,
            startDateIso = dump.base?.startDate?.toIsoString(),
            bootCounter = dump.base?.bootCounter?.toLong() ?: 0L,
            upTimeSeconds = dump.base?.upTimeSeconds?.toLong() ?: 0L,
            installationPayloadBase64 = encoder.encodeToString(dump.installationPayload),
            rawFrameBase64 = encoder.encodeToString(dump.rawBytes),
            linkCrcValid = dump.linkCrcValid,
            recordChecksumValid = dump.recordChecksumValid,
            isDemo = false,
            syncedToCloud = false,
            opticalInstallationId = meta?.installationId,
            opticalInstallationName = meta?.installationName?.takeIf { it.isNotBlank() },
            recordFormat = meta?.recordFormat ?: 0,
            errorCode = meta?.errorCode ?: 0,
            errorLog = meta?.errorLog?.takeIf { it.isNotBlank() },
        )
        dao.upsertCapture(entity)
        notifyLocalMutation()
        return entity
    }

    private fun inferLampTypeFromPacket(
        installationName: String,
        recordFormat: Int,
    ): LampType {
        if (recordFormat == OpticalRecordFormats.HALL_LAMP_V1) return LampType.HALL_LAMP
        val lower = installationName.lowercase()
        return when {
            lower.contains("hall") -> LampType.HALL_LAMP
            lower.contains("couch") || lower.contains("sofa") -> LampType.COUCH_LIGHT
            lower.contains("kitchen") -> LampType.KITCHEN_LAMP
            else -> LampType.CUSTOM
        }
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
        private const val PREFS_NAME = "homelight_app_prefs"
        private const val KEY_DEMO_SEEDED = "demo_lamps_seeded_v1"
    }
}
