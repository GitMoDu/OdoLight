package com.dogecoding.homelight.protocol

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsConcept
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsNumeric
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamDocument
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamEncoder
import com.dogecoding.android_embedded.inertia.components.date_time.TextDate
import com.dogecoding.android_embedded.inertia.components.odometry.OdometryBase
import com.dogecoding.android_embedded.inertia.components.storage.versioned_record.VersionedRecordHeader
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class LampType(
    val displayName: String,
    val description: String,
    val defaultAccentHex: Long,
) {
    HALL_LAMP(
        displayName = "Hall Lamp",
        description = "Presence-controlled single-strip lamp",
        defaultAccentHex = 0xFFFF8A50,
    ),
    COUCH_LIGHT(
        displayName = "Couch Light",
        description = "Dual-strip capacitive touch lamp",
        defaultAccentHex = 0xFF9C7CFF,
    ),
    KITCHEN_LAMP(
        displayName = "Kitchen Lamp",
        description = "Under-cabinet neutral white lighting strip",
        defaultAccentHex = 0xFF29B6F6,
    ),
    CUSTOM(
        displayName = "Custom Lamp",
        description = "Custom HomeLight installation",
        defaultAccentHex = 0xFF00E676,
    );

    companion object {
        fun fromStoredName(raw: String?): LampType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CUSTOM
    }
}

sealed interface DecodedInstallationMetrics {
    /** Auto-descriptive CompactFieldStream v1 document tree. */
    data class CfsDocumentMetrics(
        val document: CompactFieldStreamDocument,
    ) : DecodedInstallationMetrics

    /** Legacy `HallLamp::Odometry::Metrics` (16 bytes LE). */
    data class HallLampMetrics(
        val activeSeconds: ULong,
        val presenceDetectionCount: ULong,
    ) : DecodedInstallationMetrics {
        companion object {
            const val BYTE_SIZE = 16
        }
    }

    /** Legacy `CouchLight::OdometryMetrics` (40 bytes LE). */
    data class CouchLightMetrics(
        val buttonPressCount: ULong,
        val offSeconds: ULong,
        val coloredDimSeconds: ULong,
        val coloredBrightSeconds: ULong,
        val whiteLightingSeconds: ULong,
    ) : DecodedInstallationMetrics {
        val totalTrackedSeconds: ULong
            get() = offSeconds + coloredDimSeconds + coloredBrightSeconds + whiteLightingSeconds

        companion object {
            const val BYTE_SIZE = 40
        }
    }

    /** Legacy synthetic demo lamp metrics (16 bytes LE). */
    data class BaseLampMetrics(
        val onSeconds: ULong,
        val offSeconds: ULong,
    ) : DecodedInstallationMetrics {
        companion object {
            const val BYTE_SIZE = 16
        }
    }

    /** Fallback when installation payload is opaque bytes. */
    data class RawPayload(
        val bytes: ByteArray,
    ) : DecodedInstallationMetrics {
        override fun equals(other: Any?): Boolean =
            this === other || (other is RawPayload && bytes.contentEquals(other.bytes))

        override fun hashCode(): Int = bytes.contentHashCode()
    }
}

/**
 * Known HomeLight optical report `recordFormat` schema IDs (`uint16_t`).
 */
object OpticalRecordFormats {
    /** Auto-descriptive CompactFieldStream document format ID. */
    const val CFS_DOCUMENT_V1: Int = 0xCF50

    /** Legacy Hall Lamp v1 record format. */
    const val HALL_LAMP_V1: Int = 0x0101
    const val HALL_LAMP_V1_RECORD_SIZE: Int =
        VersionedRecordHeader.BYTE_SIZE +
            OdometryBase.PACKED_BYTE_SIZE +
            DecodedInstallationMetrics.HallLampMetrics.BYTE_SIZE

    fun formatHex(recordFormat: Int): String =
        "0x%04X".format(recordFormat and 0xFFFF)
}

object InstallationOdometryCodec {
    /**
     * Decodes an installation payload by wire [recordFormat], attempting CFS document parsing first.
     */
    fun decode(recordFormat: Int, payload: ByteArray): DecodedInstallationMetrics {
        if (payload.isEmpty()) return DecodedInstallationMetrics.RawPayload(payload)

        val cfsDoc = HomeLightCfsOdometryDecoder.decode(payload)
        if (cfsDoc != null) {
            return DecodedInstallationMetrics.CfsDocumentMetrics(cfsDoc)
        }

        return when (recordFormat) {
            OpticalRecordFormats.HALL_LAMP_V1 -> {
                if (payload.size == DecodedInstallationMetrics.HallLampMetrics.BYTE_SIZE) {
                    val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    DecodedInstallationMetrics.HallLampMetrics(
                        activeSeconds = buf.long.toULong(),
                        presenceDetectionCount = buf.long.toULong(),
                    )
                } else {
                    DecodedInstallationMetrics.RawPayload(payload)
                }
            }

            else -> DecodedInstallationMetrics.RawPayload(payload)
        }
    }

    /**
     * Decodes a stored capture's installation payload.
     */
    fun decodeForStoredCapture(
        recordFormat: Int,
        payload: ByteArray,
        isDemo: Boolean = false,
        demoLampType: LampType? = null,
    ): DecodedInstallationMetrics {
        val byFormat = decode(recordFormat, payload)
        if (byFormat !is DecodedInstallationMetrics.RawPayload) return byFormat
        if (payload.isEmpty()) return byFormat

        val cfsDoc = HomeLightCfsOdometryDecoder.decode(payload)
        if (cfsDoc != null) {
            return DecodedInstallationMetrics.CfsDocumentMetrics(cfsDoc)
        }

        if (!isDemo || recordFormat != 0 || demoLampType == null) {
            return byFormat
        }

        return when (demoLampType) {
            LampType.HALL_LAMP -> decode(OpticalRecordFormats.HALL_LAMP_V1, payload)

            LampType.COUCH_LIGHT -> {
                if (payload.size == DecodedInstallationMetrics.CouchLightMetrics.BYTE_SIZE) {
                    val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    DecodedInstallationMetrics.CouchLightMetrics(
                        buttonPressCount = buf.long.toULong(),
                        offSeconds = buf.long.toULong(),
                        coloredDimSeconds = buf.long.toULong(),
                        coloredBrightSeconds = buf.long.toULong(),
                        whiteLightingSeconds = buf.long.toULong(),
                    )
                } else {
                    DecodedInstallationMetrics.RawPayload(payload)
                }
            }

            LampType.KITCHEN_LAMP, LampType.CUSTOM -> {
                if (payload.size == DecodedInstallationMetrics.BaseLampMetrics.BYTE_SIZE) {
                    val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    DecodedInstallationMetrics.BaseLampMetrics(
                        onSeconds = buf.long.toULong(),
                        offSeconds = buf.long.toULong(),
                    )
                } else {
                    DecodedInstallationMetrics.RawPayload(payload)
                }
            }
        }
    }

    fun encode(metrics: DecodedInstallationMetrics): ByteArray = when (metrics) {
        is DecodedInstallationMetrics.CfsDocumentMetrics -> {
            HomeLightCfsOdometryEncoder.encodeDocument(metrics.document)
        }

        is DecodedInstallationMetrics.HallLampMetrics -> {
            ByteBuffer.allocate(DecodedInstallationMetrics.HallLampMetrics.BYTE_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putLong(metrics.activeSeconds.toLong())
                .putLong(metrics.presenceDetectionCount.toLong())
                .array()
        }

        is DecodedInstallationMetrics.CouchLightMetrics -> {
            ByteBuffer.allocate(DecodedInstallationMetrics.CouchLightMetrics.BYTE_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putLong(metrics.buttonPressCount.toLong())
                .putLong(metrics.offSeconds.toLong())
                .putLong(metrics.coloredDimSeconds.toLong())
                .putLong(metrics.coloredBrightSeconds.toLong())
                .putLong(metrics.whiteLightingSeconds.toLong())
                .array()
        }

        is DecodedInstallationMetrics.BaseLampMetrics -> {
            ByteBuffer.allocate(DecodedInstallationMetrics.BaseLampMetrics.BYTE_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putLong(metrics.onSeconds.toLong())
                .putLong(metrics.offSeconds.toLong())
                .array()
        }

        is DecodedInstallationMetrics.RawPayload -> metrics.bytes.copyOf()
    }
}

/**
 * Tools for building auto-descriptive CompactFieldStream (CFS) odometry documents for HomeLight lamps.
 */
object HomeLightCfsOdometryEncoder {

    @OptIn(ExperimentalUnsignedTypes::class)
    fun encodeDocument(document: CompactFieldStreamDocument): ByteArray {
        val encoder = CompactFieldStreamEncoder()
        encoder.writeVersion(document.version)
        fun writeNodes(nodes: List<CompactFieldStreamDocument.CfsNode>) {
            for (node in nodes) {
                when (node) {
                    is CompactFieldStreamDocument.CfsNode.Structure -> {
                        val cid = node.conceptId
                        if (cid != null) {
                            encoder.beginStructure(cid)
                        } else {
                            encoder.beginStructure()
                        }
                        writeNodes(node.children)
                        encoder.endStructure()
                    }
                    is CompactFieldStreamDocument.CfsNode.Numeric -> {
                        node.asUnsigned()?.let {
                            encoder.writeUnsigned(node.code, it)
                        } ?: node.asSigned()?.let {
                            encoder.writeSigned(node.code, it)
                        } ?: encoder.writeByteArray(node.rawBytes)
                    }
                    is CompactFieldStreamDocument.CfsNode.Layout -> {
                        node.asUnsignedComponents()?.let {
                            encoder.writeUnsignedLayout(node.code, it)
                        } ?: node.asSignedComponents()?.let {
                            encoder.writeSignedLayout(node.code, it)
                        } ?: encoder.writeByteArray(node.rawBytes)
                    }
                    is CompactFieldStreamDocument.CfsNode.Text -> {
                        encoder.writeText(node.text)
                    }
                    is CompactFieldStreamDocument.CfsNode.Bytes -> {
                        encoder.writeByteArray(node.data)
                    }
                }
            }
        }
        writeNodes(document.children)
        encoder.finish()
        return encoder.toByteArray()
    }

    @OptIn(ExperimentalUnsignedTypes::class)
    fun encodeCfsOdometry(
        installationId: Long?,
        installationName: String?,
        bootCounter: ULong,
        upTimeSeconds: ULong,
        startDate: TextDate? = null,
        activeSeconds: ULong? = null,
        presenceCount: ULong? = null,
    ): ByteArray {
        val encoder = CompactFieldStreamEncoder()
        encoder.writeVersion(1uL)

        // Device / Installation identity metadata structure
        if (installationId != null || !installationName.isNullOrBlank()) {
            encoder.beginStructure(CfsConcept.INSTALLATION)
            installationId?.let { id ->
                encoder.writeUnsigned(CfsNumeric.FLAGS, id.toULong())
            }
            if (!installationName.isNullOrBlank()) {
                encoder.writeText(installationName)
            }
            encoder.endStructure()
        }

        // Odometry base structure
        encoder.beginStructure(CfsConcept.ODOMETER)
        encoder.beginStructure(CfsConcept.BOOT)
        encoder.writeUnsigned(CfsNumeric.COUNTER, bootCounter)
        encoder.endStructure()
        encoder.writeUnsigned(CfsNumeric.DURATION_SECONDS, upTimeSeconds)
        if (startDate != null && startDate.year > 0) {
            encoder.writeUnsignedLayout(
                CfsNumeric.DATE_YMD,
                ulongArrayOf(startDate.year.toULong(), startDate.month.toULong(), startDate.day.toULong()),
            )
        }

        if (activeSeconds != null || presenceCount != null) {
            encoder.beginStructure(CfsConcept.LIGHT)
            activeSeconds?.let { encoder.writeUnsigned(CfsNumeric.DURATION_SECONDS, it) }
            presenceCount?.let { encoder.writeUnsigned(CfsNumeric.COUNTER, it) }
            encoder.endStructure()
        }

        encoder.endStructure()

        encoder.finish()
        return encoder.toByteArray()
    }
}

/**
 * Decoder tools for parsing and extracting base metadata & fields from CFS odometry documents.
 */
object HomeLightCfsOdometryDecoder {

    fun decode(bytes: ByteArray): CompactFieldStreamDocument? {
        if (bytes.isEmpty()) return null
        val result = CompactFieldStreamDocument.parse(bytes)
        return if (result is CompactFieldStreamDocument.ParseResult.Valid) {
            result.document
        } else {
            null
        }
    }

    fun extractMetadata(doc: CompactFieldStreamDocument): HomeLightOpticalMetadata? {
        val instStruct = doc.findFirstStructure(CfsConcept.INSTALLATION)
            ?: doc.findFirstStructure(CfsConcept.DEVICE)
            ?: doc.findFirstStructure(CfsConcept.ID)

        val idVal = instStruct?.findFirstNumeric(CfsNumeric.FLAGS)?.asUnsigned()
            ?: instStruct?.findFirstNumeric(CfsNumeric.UNSIGNED)?.asUnsigned()
            ?: instStruct?.findFirstNumeric(CfsNumeric.COUNTER)?.asUnsigned()
            ?: doc.children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Numeric>()
                .firstOrNull { it.code == CfsNumeric.FLAGS.code || it.code == CfsNumeric.UNSIGNED.code }?.asUnsigned()

        val nameVal = instStruct?.findFirstText()?.text
            ?: doc.children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Text>().firstOrNull()?.text

        if (idVal == null && nameVal.isNullOrBlank()) {
            return null
        }

        return HomeLightOpticalMetadata(
            installationId = idVal?.toLong(),
            installationName = nameVal,
            recordFormat = OpticalRecordFormats.CFS_DOCUMENT_V1,
        )
    }

    fun extractBase(doc: CompactFieldStreamDocument): OdometryBase? {
        val odoStruct = doc.findFirstStructure(CfsConcept.ODOMETER)
            ?: doc.findFirstStructure(CfsConcept.BOOT)
            ?: doc.findFirstStructure(CfsConcept.UPTIME)

        val bootCount = odoStruct?.findFirstStructure(CfsConcept.BOOT)?.findFirstNumeric(CfsNumeric.COUNTER)?.asUnsigned()
            ?: odoStruct?.findFirstNumeric(CfsNumeric.COUNTER)?.asUnsigned()
            ?: doc.children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Numeric>()
                .firstOrNull { it.code == CfsNumeric.COUNTER.code }?.asUnsigned()
            ?: 0uL

        val uptime = odoStruct?.findFirstNumeric(CfsNumeric.DURATION_SECONDS)?.asUnsigned()
            ?: odoStruct?.findFirstStructure(CfsConcept.UPTIME)?.findFirstNumeric(CfsNumeric.DURATION_SECONDS)?.asUnsigned()
            ?: doc.children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Numeric>()
                .firstOrNull { it.code == CfsNumeric.DURATION_SECONDS.code }?.asUnsigned()
            ?: 0uL

        @OptIn(ExperimentalUnsignedTypes::class)
        val dateLayout = odoStruct?.findFirstLayout(CfsNumeric.DATE_YMD)?.asUnsignedComponents()
            ?: doc.children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Layout>()
                .firstOrNull { it.code == CfsNumeric.DATE_YMD.code }?.asUnsignedComponents()

        val startDate = if (dateLayout != null && dateLayout.size == 3) {
            TextDate(dateLayout[0].toInt(), dateLayout[1].toInt(), dateLayout[2].toInt())
        } else {
            TextDate(0, 0, 0)
        }

        if (bootCount == 0uL && uptime == 0uL && startDate.year == 0) {
            return null
        }

        return OdometryBase(
            startDate = startDate,
            bootCounter = bootCount,
            upTimeSeconds = uptime,
        )
    }
}

fun formatDurationSeconds(totalSeconds: ULong): String {
    if (totalSeconds == 0uL) return "0s"
    val days = totalSeconds / 86_400uL
    val hours = (totalSeconds % 86_400uL) / 3_600uL
    val minutes = (totalSeconds % 3_600uL) / 60uL
    val seconds = totalSeconds % 60uL

    return buildString {
        if (days > 0uL) append("${days}d ")
        if (hours > 0uL || days > 0uL) append("${hours}h ")
        if (minutes > 0uL || (days == 0uL && hours > 0uL)) append("${minutes}m")
        if (days == 0uL && hours == 0uL) {
            if (minutes > 0uL) append(" ")
            append("${seconds}s")
        }
    }.trim()
}
