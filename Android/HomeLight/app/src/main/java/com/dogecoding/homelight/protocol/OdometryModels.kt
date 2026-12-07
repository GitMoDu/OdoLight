package com.dogecoding.homelight.protocol

import com.dogecoding.android_embedded.inertia.components.odometry.OdometryBase
import com.dogecoding.android_embedded.inertia.components.odometry.OdometryRecordParser
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.storage.versioned_record.VersionedRecordHeader

/**
 * Decoded HomeLight optical odometry dump derived from a generic Layer 1 [CapturedOpticalPacket].
 *
 * Parses the HomeLight Layer 2 report payload via [HomeLightOpticalReportParser] to extract both
 * the lamp's self-identifying metadata ([metadata]: `installationId`, `installationName`,
 * `recordFormat`, `errorCode`, `errorLog`) and the optional versioned odometry record
 * ([header], [base], [installationPayload]).
 */
data class CapturedOdometryDump(
    val rawBytes: ByteArray,
    val metadata: OpticalPacketMetadata? = null,
    val header: VersionedRecordHeader?,
    val base: OdometryBase?,
    val installationPayload: ByteArray,
    val hasRecord: Boolean = base != null || installationPayload.isNotEmpty(),
    val linkCrcValid: Boolean,
    val recordChecksumValid: Boolean,
    val capturedAtEpochMs: Long,
    val parseNote: String? = null,
) {
    /**
     * True when the optical link CRC passed, packet metadata decoded cleanly, and either
     * no odometry record was attached (diagnostic-only packet) or its Fletcher32 checksum passed.
     */
    val isValidPacket: Boolean
        get() = linkCrcValid && metadata != null && (!hasRecord || recordChecksumValid)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CapturedOdometryDump) return false
        return rawBytes.contentEquals(other.rawBytes) &&
            metadata == other.metadata &&
            header == other.header &&
            base == other.base &&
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
         * Decodes a generic Layer 1 [CapturedOpticalPacket] into a HomeLight [CapturedOdometryDump],
         * parsing the HomeLight Layer 2 report envelope and applying strict schema checks for
         * known [OpticalRecordFormats] while keeping unknown record formats opaque.
         */
        fun fromOpticalPacket(packet: CapturedOpticalPacket): CapturedOdometryDump {
            val parsedReport = when (val reportResult = HomeLightOpticalReportParser.parse(packet.payloadBytes)) {
                is HomeLightOpticalReportParser.ParseResult.Valid -> reportResult
                is HomeLightOpticalReportParser.ParseResult.Invalid -> {
                    return CapturedOdometryDump(
                        rawBytes = packet.rawFrameBytes,
                        metadata = null,
                        header = null,
                        base = null,
                        installationPayload = packet.payloadBytes,
                        hasRecord = false,
                        linkCrcValid = packet.linkCrcValid,
                        recordChecksumValid = false,
                        capturedAtEpochMs = packet.capturedAtEpochMs,
                        parseNote = reportResult.reason,
                    )
                }
            }

            val metadata = parsedReport.metadata
            val recordBytes = parsedReport.recordBytes
            if (recordBytes.isEmpty()) {
                return CapturedOdometryDump(
                    rawBytes = packet.rawFrameBytes,
                    metadata = metadata,
                    header = null,
                    base = null,
                    installationPayload = ByteArray(0),
                    hasRecord = false,
                    linkCrcValid = packet.linkCrcValid,
                    recordChecksumValid = true,
                    capturedAtEpochMs = packet.capturedAtEpochMs,
                    parseNote = null,
                )
            }

            if (metadata.recordFormat == OpticalRecordFormats.HALL_LAMP_V1) {
                return when (val recordResult = OdometryRecordParser.parse(recordBytes)) {
                    is OdometryRecordParser.ParseResult.Valid -> {
                        val schemaMatches =
                            recordResult.header.version == 1 &&
                                recordBytes.size == OpticalRecordFormats.HALL_LAMP_V1_RECORD_SIZE &&
                                recordResult.installationPayload.size == DecodedInstallationMetrics.HallLampMetrics.BYTE_SIZE
                        if (schemaMatches) {
                            CapturedOdometryDump(
                                rawBytes = packet.rawFrameBytes,
                                metadata = metadata,
                                header = recordResult.header,
                                base = recordResult.base,
                                installationPayload = recordResult.installationPayload,
                                hasRecord = true,
                                linkCrcValid = packet.linkCrcValid,
                                recordChecksumValid = true,
                                capturedAtEpochMs = packet.capturedAtEpochMs,
                                parseNote = null,
                            )
                        } else {
                            CapturedOdometryDump(
                                rawBytes = packet.rawFrameBytes,
                                metadata = metadata,
                                header = recordResult.header,
                                base = null,
                                installationPayload = recordBytes,
                                hasRecord = true,
                                linkCrcValid = packet.linkCrcValid,
                                recordChecksumValid = false,
                                capturedAtEpochMs = packet.capturedAtEpochMs,
                                parseNote = "HallLamp v1 record schema mismatch: expected ${OpticalRecordFormats.HALL_LAMP_V1_RECORD_SIZE} B v1, got ${recordBytes.size} B v${recordResult.header.version}",
                            )
                        }
                    }

                    is OdometryRecordParser.ParseResult.Invalid -> {
                        CapturedOdometryDump(
                            rawBytes = packet.rawFrameBytes,
                            metadata = metadata,
                            header = recordResult.header,
                            base = null,
                            installationPayload = recordBytes,
                            hasRecord = true,
                            linkCrcValid = packet.linkCrcValid,
                            recordChecksumValid = false,
                            capturedAtEpochMs = packet.capturedAtEpochMs,
                            parseNote = recordResult.reason,
                        )
                    }
                }
            }

            // Unknown recordFormat: keep the record bytes completely opaque per protocol contract.
            return CapturedOdometryDump(
                rawBytes = packet.rawFrameBytes,
                metadata = metadata,
                header = null,
                base = null,
                installationPayload = recordBytes,
                hasRecord = true,
                linkCrcValid = packet.linkCrcValid,
                recordChecksumValid = true,
                capturedAtEpochMs = packet.capturedAtEpochMs,
                parseNote = null,
            )
        }
    }
}
