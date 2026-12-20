package com.dogecoding.homelight.protocol

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamDocument
import com.dogecoding.android_embedded.inertia.components.odometry.OdometryBase
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.storage.versioned_record.VersionedRecordHeader

/**
 * Self-contained installation report metadata extracted from a HomeLight optical packet or CFS document.
 */
data class HomeLightOpticalMetadata(
    val documentId: Long = DEFAULT_DOCUMENT_ID,
    val schemaVersion: Int = DEFAULT_SCHEMA_VERSION,
    val installationId: Long?,
    val installationName: String?,
    val recordFormat: Int = OpticalRecordFormats.CFS_DOCUMENT_V1,
    val fixture: LampFixtureEnum = LampFixtureEnum.UNKNOWN,
    val layout: LampLayoutEnum = LampLayoutEnum.SINGLE,
    val placeContext: PlaceContextEnum = PlaceContextEnum.UNSPECIFIED,
    val colorCapability: ColorCapabilityEnum = ColorCapabilityEnum.UNKNOWN,
    val powerLifecycle: PowerLifecycleEnum = PowerLifecycleEnum.UNKNOWN,
    val controlMode: ControlModeEnum = ControlModeEnum.MANUAL_ONLY,
    val autoSensor: AutoSensorEnum = AutoSensorEnum.NONE,
) {
    val installationIdHex: String
        get() = "0x%08X".format((installationId ?: 0L) and 0xFFFF_FFFFL)

    companion object {
        /** CRC32 hash of "HomeLight" = 54293084L (0x033C719C) */
        const val DEFAULT_DOCUMENT_ID: Long = 54293084L
        const val DEFAULT_SCHEMA_VERSION: Int = 1
    }
}

/**
 * Decoded HomeLight unified self-contained Installation Report derived from a Layer 1 [CapturedOpticalPacket].
 *
 * Supports both auto-descriptive CompactFieldStream (CFS) v1 documents ([cfsDocument]) and
 * legacy binary records ([base], [installationPayload]).
 */
data class CapturedInstallationReport(
    val rawBytes: ByteArray,
    val metadata: HomeLightOpticalMetadata? = null,
    val header: VersionedRecordHeader? = null,
    val base: OdometryBase? = null,
    val cfsDocument: CompactFieldStreamDocument? = null,
    val installationPayload: ByteArray = ByteArray(0),
    val hasRecord: Boolean = base != null || installationPayload.isNotEmpty() || cfsDocument != null,
    val linkCrcValid: Boolean = true,
    val recordChecksumValid: Boolean = true,
    val capturedAtEpochMs: Long = System.currentTimeMillis(),
    val parseNote: String? = null,
) {
    /**
     * True when the optical link CRC passed and either metadata decoded or a record/CFS document was present.
     */
    val isValidPacket: Boolean
        get() = linkCrcValid && (metadata != null || cfsDocument != null) && (!hasRecord || recordChecksumValid)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CapturedInstallationReport) return false
        return rawBytes.contentEquals(other.rawBytes) &&
            metadata == other.metadata &&
            header == other.header &&
            base == other.base &&
            cfsDocument == other.cfsDocument &&
            installationPayload.contentEquals(other.installationPayload) &&
            hasRecord == other.hasRecord &&
            linkCrcValid == other.linkCrcValid &&
            recordChecksumValid == other.recordChecksumValid &&
            capturedAtEpochMs == other.capturedAtEpochMs &&
            parseNote == other.parseNote
    }

    override fun hashCode(): Int {
        var result = rawBytes.contentHashCode()
        result = 31 * result + (metadata?.hashCode() ?: 0)
        result = 31 * result + (header?.hashCode() ?: 0)
        result = 31 * result + (base?.hashCode() ?: 0)
        result = 31 * result + (cfsDocument?.hashCode() ?: 0)
        result = 31 * result + installationPayload.contentHashCode()
        result = 31 * result + hasRecord.hashCode()
        result = 31 * result + linkCrcValid.hashCode()
        result = 31 * result + recordChecksumValid.hashCode()
        result = 31 * result + capturedAtEpochMs.hashCode()
        result = 31 * result + (parseNote?.hashCode() ?: 0)
        return result
    }

    companion object {
        /**
         * Decodes a generic Layer 1 [CapturedOpticalPacket] into a HomeLight [CapturedInstallationReport].
         *
         * First attempts auto-descriptive CompactFieldStream (CFS) document parsing. If the payload
         * is a valid CFS document, extracts metadata, base fields, and tree representation automatically.
         * Otherwise, keeps raw payload bytes opaque.
         */
        fun fromOpticalPacket(packet: CapturedOpticalPacket): CapturedInstallationReport {
            val cfsDoc = HomeLightCfsReportDecoder.decode(packet.payloadBytes)
            if (cfsDoc != null) {
                val extractedMeta = HomeLightCfsReportDecoder.extractMetadata(cfsDoc)
                val extractedBase = HomeLightCfsReportDecoder.extractBase(cfsDoc)
                return CapturedInstallationReport(
                    rawBytes = packet.rawFrameBytes,
                    metadata = extractedMeta,
                    header = null,
                    base = extractedBase,
                    cfsDocument = cfsDoc,
                    installationPayload = packet.payloadBytes,
                    hasRecord = true,
                    linkCrcValid = packet.linkCrcValid,
                    recordChecksumValid = true,
                    capturedAtEpochMs = packet.capturedAtEpochMs,
                    parseNote = null,
                )
            }

            return CapturedInstallationReport(
                rawBytes = packet.rawFrameBytes,
                metadata = null,
                header = null,
                base = null,
                cfsDocument = null,
                installationPayload = packet.payloadBytes,
                hasRecord = packet.payloadBytes.isNotEmpty(),
                linkCrcValid = packet.linkCrcValid,
                recordChecksumValid = true,
                capturedAtEpochMs = packet.capturedAtEpochMs,
                parseNote = "Opaque optical payload (${packet.payloadBytes.size} bytes)",
            )
        }
    }
}

/** Migration typealias for smooth transition */
typealias CapturedOdometryDump = CapturedInstallationReport
