package com.dogecoding.odolight.cloud

import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.data.db.OdometryCaptureEntity
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Non-sensitive cloud storage breadcrumb written inside `OdoLight/odolight_config.json`
 * so anyone inspecting the config knows *which* cloud storage holds it (zero auth secrets).
 */
data class CloudStorageBreadcrumbDto(
    val provider: String = "",
    val providerDisplayName: String = "",
    val rootFolder: String = "OdoLight",
)

/**
 * Non-auth app-level configuration preferences persisted in `OdoLight/odolight_config.json`.
 */
data class CloudAppPreferencesDto(
    val autoSyncEnabled: Boolean = true,
)

/**
 * Singular lightweight app config stored at `OdoLight/odolight_config.json`.
 *
 * Intentionally excludes all auth credentials and full lamp payloads — it carries only the
 * cloud storage breadcrumb, app settings, and the list of active `installationIds` pointing
 * back to `OdoLight/Lamps/<installationId>.zip`.
 */
data class CloudAppConfigDto(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val updatedAtEpochMs: Long = 0L,
    val cloudStorage: CloudStorageBreadcrumbDto = CloudStorageBreadcrumbDto(),
    val appConfig: CloudAppPreferencesDto = CloudAppPreferencesDto(),
    val installationIds: List<String> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
    }
}

/**
 * Self-contained JSON manifest (`lamp.json`) inside `OdoLight/Lamps/<installationId>.zip`,
 * paired with an optional `icon.jpg` picture in the same archive.
 */
data class CloudLampPackageDto(
    val schemaVersion: Int = CloudAppConfigDto.CURRENT_SCHEMA_VERSION,
    val installationId: String = "",
    val updatedAtEpochMs: Long = 0L,
    val hasIcon: Boolean = false,
    val lamp: CloudLampDto = CloudLampDto(),
    val captures: List<CloudOdometryCaptureDto> = emptyList(),
)

/**
 * Unpacked contents of a single `OdoLight/Lamps/<installationId>.zip` archive.
 */
data class UnpackedLampPackage(
    val installationKey: String,
    val lamp: LampEntity,
    val captures: List<OdometryCaptureEntity>,
    val iconJpegBytes: ByteArray?,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UnpackedLampPackage) return false
        return installationKey == other.installationKey &&
            lamp == other.lamp &&
            captures == other.captures &&
            iconJpegBytes.contentEquals(other.iconJpegBytes)
    }

    override fun hashCode(): Int {
        var result = installationKey.hashCode()
        result = 31 * result + lamp.hashCode()
        result = 31 * result + captures.hashCode()
        result = 31 * result + (iconJpegBytes?.contentHashCode() ?: 0)
        return result
    }
}

data class CloudLampDto(
    val id: String = "",
    val installationId: Long? = null,
    val name: String = "",
    val location: String = "",
    val lampType: String = "CUSTOM",
    val hardwareSummary: String = "",
    val notes: String = "",
    val preferredBlobLayout: String = "HORIZONTAL_STRIP",
    val opticalProfileName: String? = null,
    val iconRef: String? = null,
    val accentColorHex: Long = 0xFF00E676L,
    val isShippedDemo: Boolean = false,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    val isDeleted: Boolean = false,
    val historyClearedAtEpochMs: Long = 0L,
) {
    fun toEntity(): LampEntity = LampEntity(
        id = id,
        installationId = installationId,
        name = name,
        location = location,
        lampType = lampType,
        hardwareSummary = hardwareSummary,
        notes = notes,
        preferredBlobLayout = preferredBlobLayout,
        opticalProfileName = opticalProfileName,
        iconRef = iconRef,
        accentColorHex = accentColorHex,
        isShippedDemo = isShippedDemo,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        isDeleted = isDeleted,
        historyClearedAtEpochMs = historyClearedAtEpochMs,
    )

    companion object {
        fun fromEntity(entity: LampEntity): CloudLampDto = CloudLampDto(
            id = entity.id,
            installationId = entity.installationId,
            name = entity.name,
            location = entity.location,
            lampType = entity.lampType,
            hardwareSummary = entity.hardwareSummary,
            notes = entity.notes,
            preferredBlobLayout = entity.preferredBlobLayout,
            opticalProfileName = entity.opticalProfileName,
            iconRef = entity.iconRef,
            accentColorHex = entity.accentColorHex,
            isShippedDemo = entity.isShippedDemo,
            createdAtEpochMs = entity.createdAtEpochMs,
            updatedAtEpochMs = entity.updatedAtEpochMs,
            isDeleted = entity.isDeleted,
            historyClearedAtEpochMs = entity.historyClearedAtEpochMs,
        )
    }
}

data class CloudOdometryCaptureDto(
    val id: String = "",
    val lampId: String = "",
    val capturedAtEpochMs: Long = 0L,
    val recordVersion: Int = 0,
    val startDateIso: String? = null,
    val bootCounter: Long = 0L,
    val upTimeSeconds: Long = 0L,
    val installationPayloadBase64: String = "",
    val rawFrameBase64: String = "",
    val linkCrcValid: Boolean = true,
    val recordChecksumValid: Boolean = true,
    val opticalInstallationId: Long? = null,
    val opticalInstallationName: String? = null,
    val recordFormat: Int = 0,
    val errorCode: Int = 0,
    val errorLog: String? = null,
) {
    fun toEntity(): OdometryCaptureEntity = OdometryCaptureEntity(
        id = id,
        lampId = lampId,
        capturedAtEpochMs = capturedAtEpochMs,
        recordVersion = recordVersion,
        startDateIso = startDateIso,
        bootCounter = bootCounter,
        upTimeSeconds = upTimeSeconds,
        installationPayloadBase64 = installationPayloadBase64,
        rawFrameBase64 = rawFrameBase64,
        linkCrcValid = linkCrcValid,
        recordChecksumValid = recordChecksumValid,
        isDemo = false,
        syncedToCloud = true,
        opticalInstallationId = opticalInstallationId,
        opticalInstallationName = opticalInstallationName,
        recordFormat = recordFormat,
        errorCode = errorCode,
        errorLog = errorLog,
    )

    companion object {
        fun fromEntity(entity: OdometryCaptureEntity): CloudOdometryCaptureDto =
            CloudOdometryCaptureDto(
                id = entity.id,
                lampId = entity.lampId,
                capturedAtEpochMs = entity.capturedAtEpochMs,
                recordVersion = entity.recordVersion,
                startDateIso = entity.startDateIso,
                bootCounter = entity.bootCounter,
                upTimeSeconds = entity.upTimeSeconds,
                installationPayloadBase64 = entity.installationPayloadBase64,
                rawFrameBase64 = entity.rawFrameBase64,
                linkCrcValid = entity.linkCrcValid,
                recordChecksumValid = entity.recordChecksumValid,
                opticalInstallationId = entity.opticalInstallationId,
                opticalInstallationName = entity.opticalInstallationName,
                recordFormat = entity.recordFormat,
                errorCode = entity.errorCode,
                errorLog = entity.errorLog,
            )
    }
}

/**
 * Pure JSON + ZIP codec & deterministic bidirectional merger for OdoLight cloud storage:
 * ```text
 * OdoLight/
 * ├── odolight_config.json       (app config + cloud storage breadcrumb + installationIds only)
 * └── Lamps/
 *     └── <installationId>.zip    (lamp.json + optional icon.jpg)
 * ```
 */
object CloudSyncMerger {
    const val ZIP_ENTRY_LAMP_JSON = "lamp.json"
    const val ZIP_ENTRY_ICON_JPG = "icon.jpg"

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    fun encodeAppConfig(config: CloudAppConfigDto): String = gson.toJson(config)

    fun decodeAppConfig(json: String): CloudAppConfigDto? = runCatching {
        gson.fromJson(json, CloudAppConfigDto::class.java)
    }.getOrNull()

    /**
     * Packs a single lamp (`lamp.json` + optional `icon.jpg`) into a standalone `.zip` byte array.
     */
    fun packLampZip(
        installationKey: String,
        lamp: LampEntity,
        captures: List<OdometryCaptureEntity>,
        iconJpegBytes: ByteArray?,
        nowEpochMs: Long,
    ): ByteArray {
        val validIconBytes = iconJpegBytes?.takeIf { it.isNotEmpty() && !lamp.isDeleted }
        val pkgDto = CloudLampPackageDto(
            schemaVersion = CloudAppConfigDto.CURRENT_SCHEMA_VERSION,
            installationId = installationKey,
            updatedAtEpochMs = nowEpochMs,
            hasIcon = validIconBytes != null,
            lamp = CloudLampDto.fromEntity(lamp),
            captures = captures
                .filter { !it.isDemo }
                .sortedByDescending { it.capturedAtEpochMs }
                .map(CloudOdometryCaptureDto::fromEntity),
        )
        val manifestBytes = gson.toJson(pkgDto).toByteArray(Charsets.UTF_8)

        val baos = ByteArrayOutputStream(manifestBytes.size + (validIconBytes?.size ?: 0) + 512)
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry(ZIP_ENTRY_LAMP_JSON))
            zos.write(manifestBytes)
            zos.closeEntry()

            if (validIconBytes != null) {
                zos.putNextEntry(ZipEntry(ZIP_ENTRY_ICON_JPG))
                zos.write(validIconBytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    /**
     * Unpacks a standalone `OdoLight/Lamps/<installationId>.zip` archive into its
     * [LampEntity], [OdometryCaptureEntity] list, and optional `icon.jpg` bytes.
     */
    fun unpackLampZip(zipBytes: ByteArray): UnpackedLampPackage? {
        if (zipBytes.isEmpty()) return null
        var manifestJson: String? = null
        var iconBytes: ByteArray? = null

        runCatching {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        when (entry.name) {
                            ZIP_ENTRY_LAMP_JSON -> {
                                manifestJson = zis.readBytes().toString(Charsets.UTF_8)
                            }
                            ZIP_ENTRY_ICON_JPG -> {
                                iconBytes = zis.readBytes().takeIf { it.isNotEmpty() }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }.onFailure { return null }

        val json = manifestJson ?: return null
        val dto = runCatching {
            gson.fromJson(json, CloudLampPackageDto::class.java)
        }.getOrNull() ?: return null

        val lamp = dto.lamp.toEntity()
        if (lamp.id.isBlank()) return null

        val key = dto.installationId.ifBlank { lamp.cloudInstallationKey() ?: lamp.id }
        val captures = dto.captures.orEmpty()
            .filter { it.id.isNotBlank() }
            .map { it.toEntity().copy(lampId = lamp.id) }

        return UnpackedLampPackage(
            installationKey = key,
            lamp = lamp,
            captures = captures,
            iconJpegBytes = iconBytes,
        )
    }

    /**
     * Merges a single local lamp and remote lamp using last-write-wins (`updatedAtEpochMs`).
     * Soft-delete tombstones participate in last-write-wins so deletions propagate across devices,
     * and `historyClearedAtEpochMs` is merged monotonically via `maxOf(...)` so history clears
     * are never lost due to concurrent metadata edits.
     */
    fun mergeLamp(local: LampEntity?, remote: LampEntity?): LampEntity? = when {
        local == null -> remote
        remote == null -> local
        else -> {
            val winner = if (remote.updatedAtEpochMs > local.updatedAtEpochMs) remote else local
            val fallback = if (winner === remote) local else remote
            val mergedClearedAt = maxOf(local.historyClearedAtEpochMs, remote.historyClearedAtEpochMs)
            val mergedProfile = winner.opticalProfileName ?: fallback.opticalProfileName
            if (winner.historyClearedAtEpochMs == mergedClearedAt && winner.opticalProfileName == mergedProfile) {
                winner
            } else {
                winner.copy(
                    historyClearedAtEpochMs = mergedClearedAt,
                    opticalProfileName = mergedProfile,
                )
            }
        }
    }

    /**
     * Merges local and remote lamp lists by `cloudInstallationKey()` (or `id`), applying
     * last-write-wins per lamp with monotonic `historyClearedAtEpochMs`.
     */
    fun mergeLamps(local: List<LampEntity>, remote: List<LampEntity>): List<LampEntity> {
        val merged = LinkedHashMap<String, LampEntity>()
        for (lamp in local) {
            val key = lamp.cloudInstallationKey() ?: lamp.id
            merged[key] = lamp
        }
        for (remoteLamp in remote) {
            val key = remoteLamp.cloudInstallationKey() ?: remoteLamp.id
            val existing = merged[key]
            merged[key] = mergeLamp(existing, remoteLamp) ?: remoteLamp
        }
        return merged.values.sortedBy { it.createdAtEpochMs }
    }

    /**
     * Merges local and remote odometry captures for a lamp by union on capture `id`,
     * excluding any capture at or before [clearedAtEpochMs].
     * Demo captures stay local-only and are never uploaded to cloud storage.
     */
    fun mergeCaptures(
        local: List<OdometryCaptureEntity>,
        remote: List<OdometryCaptureEntity>,
        clearedAtEpochMs: Long = 0L,
    ): List<OdometryCaptureEntity> {
        val merged = LinkedHashMap<String, OdometryCaptureEntity>()
        for (capture in remote) {
            if (capture.capturedAtEpochMs > clearedAtEpochMs) {
                merged[capture.id] = capture.copy(syncedToCloud = true)
            }
        }
        for (capture in local) {
            if (!capture.isDemo && capture.capturedAtEpochMs > clearedAtEpochMs) {
                merged.putIfAbsent(capture.id, capture.copy(syncedToCloud = true))
            }
        }
        return merged.values.sortedByDescending { it.capturedAtEpochMs }
    }
}
