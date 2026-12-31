package com.dogecoding.odolight.protocol

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamDocument
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.documents.CfsErrorReport
import com.dogecoding.android_embedded.inertia.components.odometry.OdometryBase
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.OpticalProfile
import com.dogecoding.android_embedded.inertia.components.storage.versioned_record.VersionedRecordHeader

/**
 * Transport-agnostic installation report metadata extracted from an OdoLight CFS document.
 */
data class InstallationReportMetadata(
    val documentId: Long = DEFAULT_DOCUMENT_ID,
    val schemaVersion: Int = DEFAULT_SCHEMA_VERSION,
    val installationId: Long?,
    val installationName: String?,
    val firmwareVersion: CfsErrorReport.FirmwareVersion? = null,
    val recordFormat: Int = InstallationRecordFormats.CFS_DOCUMENT_V1,
    val fixture: LampFixtureEnum = LampFixtureEnum.UNKNOWN,
    val dimmable: Boolean = false,
    val multiEmitter: Boolean = false,
    val placeContext: PlaceContextEnum = PlaceContextEnum.UNKNOWN,
    val layout: LampLayoutEnum = LampLayoutEnum.UNKNOWN,
    val colorCapability: ColorCapabilityEnum = ColorCapabilityEnum.UNKNOWN,
    val controlFlags: Long = ControlFlag.NONE,
    val sensorFlags: Long = SensorFlag.NONE,
    val controllerExtras: List<CompactFieldStreamDocument.CfsNode> = emptyList(),
) {
    val installationIdHex: String
        get() = "0x%08X".format((installationId ?: 0L) and 0xFFFF_FFFFL)

    val firmwareVersionLabel: String?
        get() = firmwareVersion?.takeIf { !it.isEmpty }?.let { "v$it" }

    val controls: Set<ControlFlag>
        get() = ControlFlag.fromMask(controlFlags)

    val sensors: Set<SensorFlag>
        get() = SensorFlag.fromMask(sensorFlags)

    companion object {
        /** CRC32 hash of "OdoLight" = 0x7F3D5EBF (2134728383) */
        const val DEFAULT_DOCUMENT_ID: Long = 0x7F3D5EBFL
        const val DEFAULT_SCHEMA_VERSION: Int = 1
    }
}

/**
 * Decoded OdoLight unified self-contained Installation Report.
 *
 * Transport-agnostic: can be decoded directly from raw CFS bytes via [fromPayloadBytes] or
 * adapted from a Layer 1 [CapturedOpticalPacket] via [fromOpticalPacket].
 */
data class CapturedInstallationReport(
    val rawBytes: ByteArray,
    val metadata: InstallationReportMetadata? = null,
    val header: VersionedRecordHeader? = null,
    val base: OdometryBase? = null,
    val cfsDocument: CompactFieldStreamDocument? = null,
    val errorReport: CfsErrorReport? = null,
    val installationPayload: ByteArray = ByteArray(0),
    val hasRecord: Boolean = base != null || installationPayload.isNotEmpty() || cfsDocument != null || errorReport != null,
    val linkCrcValid: Boolean = true,
    val recordChecksumValid: Boolean = true,
    val capturedAtEpochMs: Long = System.currentTimeMillis(),
    val parseNote: String? = null,
    val opticalProfile: OpticalProfile? = null,
) {
    /** True when this captured packet is an Inertia CFS v1 [CfsErrorReport] (`0x9284FC9C`). */
    val isErrorReport: Boolean
        get() = errorReport != null

    /**
     * True when the transport link check passed and either metadata decoded or a record/CFS document was present.
     */
    val isValidPacket: Boolean
        get() = linkCrcValid && (metadata != null || cfsDocument != null || errorReport != null) && (!hasRecord || recordChecksumValid)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CapturedInstallationReport) return false
        return rawBytes.contentEquals(other.rawBytes) &&
            metadata == other.metadata &&
            header == other.header &&
            base == other.base &&
            cfsDocument == other.cfsDocument &&
            errorReport == other.errorReport &&
            installationPayload.contentEquals(other.installationPayload) &&
            hasRecord == other.hasRecord &&
            linkCrcValid == other.linkCrcValid &&
            recordChecksumValid == other.recordChecksumValid &&
            capturedAtEpochMs == other.capturedAtEpochMs &&
            parseNote == other.parseNote &&
            opticalProfile == other.opticalProfile
    }

    override fun hashCode(): Int {
        var result = rawBytes.contentHashCode()
        result = 31 * result + (metadata?.hashCode() ?: 0)
        result = 31 * result + (header?.hashCode() ?: 0)
        result = 31 * result + (base?.hashCode() ?: 0)
        result = 31 * result + (cfsDocument?.hashCode() ?: 0)
        result = 31 * result + (errorReport?.hashCode() ?: 0)
        result = 31 * result + installationPayload.contentHashCode()
        result = 31 * result + hasRecord.hashCode()
        result = 31 * result + linkCrcValid.hashCode()
        result = 31 * result + recordChecksumValid.hashCode()
        result = 31 * result + capturedAtEpochMs.hashCode()
        result = 31 * result + (parseNote?.hashCode() ?: 0)
        result = 31 * result + (opticalProfile?.hashCode() ?: 0)
        return result
    }

    companion object {
        /**
         * Transport-agnostic entry point: decodes raw report payload bytes into a
         * [CapturedInstallationReport], attempting CFS v1 parsing first (recognizing
         * Inertia [CfsErrorReport] documents separately from OdoLight odometry reports)
         * and preserving unknown payloads as opaque bytes.
         */
        fun fromPayloadBytes(
            payloadBytes: ByteArray,
            rawBytes: ByteArray = payloadBytes,
            linkCrcValid: Boolean = true,
            capturedAtEpochMs: Long = System.currentTimeMillis(),
            opticalProfile: OpticalProfile? = null,
        ): CapturedInstallationReport {
            val cfsDoc = OdoLightCfsReportDecoder.decode(payloadBytes)
            if (cfsDoc != null) {
                val decodedError = CfsErrorReport.fromDocument(cfsDoc)
                if (decodedError != null) {
                    val errorMeta = InstallationReportMetadata(
                        documentId = CfsErrorReport.DOCUMENT_ID.toLong(),
                        schemaVersion = CfsErrorReport.SCHEMA_VERSION.toInt(),
                        installationId = decodedError.deviceId?.toLong(),
                        installationName = null,
                        firmwareVersion = decodedError.firmwareVersion,
                        recordFormat = InstallationRecordFormats.CFS_ERROR_REPORT_V1,
                    )
                    return CapturedInstallationReport(
                        rawBytes = rawBytes,
                        metadata = errorMeta,
                        header = null,
                        base = null,
                        cfsDocument = cfsDoc,
                        errorReport = decodedError,
                        installationPayload = payloadBytes,
                        hasRecord = true,
                        linkCrcValid = linkCrcValid,
                        recordChecksumValid = true,
                        capturedAtEpochMs = capturedAtEpochMs,
                        parseNote = null,
                        opticalProfile = opticalProfile,
                    )
                }

                val extractedMeta = OdoLightCfsReportDecoder.extractMetadata(cfsDoc)
                val extractedBase = OdoLightCfsReportDecoder.extractBase(cfsDoc)
                return CapturedInstallationReport(
                    rawBytes = rawBytes,
                    metadata = extractedMeta,
                    header = null,
                    base = extractedBase,
                    cfsDocument = cfsDoc,
                    errorReport = null,
                    installationPayload = payloadBytes,
                    hasRecord = true,
                    linkCrcValid = linkCrcValid,
                    recordChecksumValid = true,
                    capturedAtEpochMs = capturedAtEpochMs,
                    parseNote = null,
                    opticalProfile = opticalProfile,
                )
            }

            return CapturedInstallationReport(
                rawBytes = rawBytes,
                metadata = null,
                header = null,
                base = null,
                cfsDocument = null,
                errorReport = null,
                installationPayload = payloadBytes,
                hasRecord = payloadBytes.isNotEmpty(),
                linkCrcValid = linkCrcValid,
                recordChecksumValid = true,
                capturedAtEpochMs = capturedAtEpochMs,
                parseNote = "Opaque report payload (${payloadBytes.size} bytes)",
                opticalProfile = opticalProfile,
            )
        }

        /**
         * Adapts a Layer 1 [CapturedOpticalPacket] into an OdoLight [CapturedInstallationReport].
         */
        fun fromOpticalPacket(packet: CapturedOpticalPacket): CapturedInstallationReport =
            fromPayloadBytes(
                payloadBytes = packet.payloadBytes,
                rawBytes = packet.rawFrameBytes,
                linkCrcValid = packet.linkCrcValid,
                capturedAtEpochMs = packet.capturedAtEpochMs,
                opticalProfile = packet.profile,
            )
    }
}
