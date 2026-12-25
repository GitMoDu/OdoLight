package com.dogecoding.odolight.protocol

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsConcept
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsNumeric
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamDocument
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamEncoder
import com.dogecoding.android_embedded.inertia.components.date_time.TextDate
import com.dogecoding.android_embedded.inertia.components.odometry.OdometryBase

enum class LampType(
    val displayName: String,
    val description: String,
    val defaultAccentHex: Long,
) {
    GENERIC_LAMP(
        displayName = "Generic Lamp",
        description = "Standard OdoLight smart lamp",
        defaultAccentHex = 0xFFFF8A50,
    ),
    CUSTOM(
        displayName = "Custom Lamp",
        description = "Custom OdoLight installation",
        defaultAccentHex = 0xFF00E676,
    );

    companion object {
        fun fromStoredName(raw: String?): LampType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GENERIC_LAMP
    }
}

sealed interface DecodedInstallationMetrics {
    /** Auto-descriptive CompactFieldStream v1 document tree. */
    data class CfsDocumentMetrics(
        val document: CompactFieldStreamDocument,
    ) : DecodedInstallationMetrics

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
 * Known OdoLight installation report `recordFormat` schema IDs (`uint16_t`).
 */
object InstallationRecordFormats {
    /** Auto-descriptive CompactFieldStream document format ID. */
    const val CFS_DOCUMENT_V1: Int = 0xCF50

    fun formatHex(recordFormat: Int): String =
        "0x%04X".format(recordFormat and 0xFFFF)
}

object InstallationReportCodec {
    /**
     * Decodes an installation payload as a CompactFieldStream (CFS) document,
     * falling back to [DecodedInstallationMetrics.RawPayload] when opaque.
     */
    fun decode(payload: ByteArray): DecodedInstallationMetrics {
        if (payload.isEmpty()) return DecodedInstallationMetrics.RawPayload(payload)

        val cfsDoc = OdoLightCfsReportDecoder.decode(payload)
        return if (cfsDoc != null) {
            DecodedInstallationMetrics.CfsDocumentMetrics(cfsDoc)
        } else {
            DecodedInstallationMetrics.RawPayload(payload)
        }
    }

    fun encode(metrics: DecodedInstallationMetrics): ByteArray = when (metrics) {
        is DecodedInstallationMetrics.CfsDocumentMetrics -> {
            OdoLightCfsReportEncoder.encodeDocument(metrics.document)
        }

        is DecodedInstallationMetrics.RawPayload -> metrics.bytes.copyOf()
    }
}

/**
 * OdoLight Consumer Scalar Extension Codes (band 192..255) for CFS Installation Reports.
 */
object OdoLightCfsNumeric {
    const val LAMP_FIXTURE = 192
    const val LAMP_LAYOUT = 193
    const val PLACE_CONTEXT = 194
    const val COLOR_CAPABILITY = 195
    const val POWER_LIFECYCLE = 196
    const val CONTROL_MODE = 197
    const val AUTO_SENSOR = 198
}

/**
 * Bitwise packing & unpacking helper for 32-bit hardware metadata flags.
 *
 * Bit Allocations:
 * - Bits  0..5  (6 bits): LampFixtureEnum     (max 64 values)
 * - Bits  6..9  (4 bits): LampLayoutEnum      (max 16 values)
 * - Bits 10..15 (6 bits): PlaceContextEnum    (max 64 values)
 * - Bits 16..19 (4 bits): ColorCapabilityEnum (max 16 values)
 * - Bits 20..22 (3 bits): PowerLifecycleEnum  (max 8 values)
 * - Bits 23..25 (3 bits): ControlModeEnum     (max 8 values)
 * - Bits 26..29 (4 bits): AutoSensorEnum      (max 16 values)
 * - Bits 30..31 (2 bits): Reserved
 */
object HardwareMetadataBitfield {

    fun pack(
        fixture: LampFixtureEnum,
        layout: LampLayoutEnum,
        placeContext: PlaceContextEnum,
        colorCapability: ColorCapabilityEnum,
        powerLifecycle: PowerLifecycleEnum,
        controlMode: ControlModeEnum,
        autoSensor: AutoSensorEnum,
    ): Long {
        var packed = 0L
        packed = packed or ((fixture.code.toLong() and 0x3FL) shl 0)
        packed = packed or ((layout.code.toLong() and 0x0FL) shl 6)
        packed = packed or ((placeContext.code.toLong() and 0x3FL) shl 10)
        packed = packed or ((colorCapability.code.toLong() and 0x0FL) shl 16)
        packed = packed or ((powerLifecycle.code.toLong() and 0x07L) shl 20)
        packed = packed or ((controlMode.code.toLong() and 0x07L) shl 23)
        packed = packed or ((autoSensor.code.toLong() and 0x0FL) shl 26)
        return packed
    }

    fun unpackFixture(packed: Long): LampFixtureEnum =
        LampFixtureEnum.fromCode(((packed shr 0) and 0x3FL).toInt())

    fun unpackLayout(packed: Long): LampLayoutEnum =
        LampLayoutEnum.fromCode(((packed shr 6) and 0x0FL).toInt())

    fun unpackPlaceContext(packed: Long): PlaceContextEnum =
        PlaceContextEnum.fromCode(((packed shr 10) and 0x3FL).toInt())

    fun unpackColorCapability(packed: Long): ColorCapabilityEnum =
        ColorCapabilityEnum.fromCode(((packed shr 16) and 0x0FL).toInt())

    fun unpackPowerLifecycle(packed: Long): PowerLifecycleEnum =
        PowerLifecycleEnum.fromCode(((packed shr 20) and 0x07L).toInt())

    fun unpackControlMode(packed: Long): ControlModeEnum =
        ControlModeEnum.fromCode(((packed shr 23) and 0x07L).toInt())

    fun unpackAutoSensor(packed: Long): AutoSensorEnum =
        AutoSensorEnum.fromCode(((packed shr 26) and 0x0FL).toInt())
}

/**
 * Tools for building auto-descriptive CompactFieldStream (CFS) installation reports for OdoLight lamps.
 */
object OdoLightCfsReportEncoder {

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
    fun encodeCfsReport(
        documentId: Long = InstallationReportMetadata.DEFAULT_DOCUMENT_ID,
        schemaVersion: Int = InstallationReportMetadata.DEFAULT_SCHEMA_VERSION,
        installationId: Long?,
        installationName: String?,
        bootCounter: ULong,
        upTimeSeconds: ULong,
        startDate: TextDate? = null,
        fixture: LampFixtureEnum = LampFixtureEnum.UNKNOWN,
        layout: LampLayoutEnum = LampLayoutEnum.SINGLE,
        placeContext: PlaceContextEnum = PlaceContextEnum.UNSPECIFIED,
        colorCapability: ColorCapabilityEnum = ColorCapabilityEnum.UNKNOWN,
        powerLifecycle: PowerLifecycleEnum = PowerLifecycleEnum.UNKNOWN,
        controlMode: ControlModeEnum = ControlModeEnum.MANUAL_ONLY,
        autoSensor: AutoSensorEnum = AutoSensorEnum.NONE,
        activeSeconds: ULong? = null,
        presenceCount: ULong? = null,
    ): ByteArray {
        val encoder = CompactFieldStreamEncoder()
        encoder.writeVersion(1uL)

        // Document Signature Structure
        if (documentId != 0L) {
            encoder.beginStructure(CfsConcept.ID)
            encoder.writeUnsigned(CfsNumeric.CODE, documentId.toULong())
            if (schemaVersion > 0) {
                encoder.writeUnsigned(CfsNumeric.VERSION, schemaVersion.toULong())
            }
            encoder.endStructure()
        }

        // Device / Installation identity and bitpacked hardware metadata structure
        if (installationId != null || !installationName.isNullOrBlank() || fixture != LampFixtureEnum.UNKNOWN) {
            encoder.beginStructure(CfsConcept.INSTALLATION)
            installationId?.let { id ->
                encoder.writeUnsigned(CfsNumeric.CODE, id.toULong())
            }
            if (!installationName.isNullOrBlank()) {
                encoder.writeText(installationName)
            }
            val packedMeta = HardwareMetadataBitfield.pack(
                fixture = fixture,
                layout = layout,
                placeContext = placeContext,
                colorCapability = colorCapability,
                powerLifecycle = powerLifecycle,
                controlMode = controlMode,
                autoSensor = autoSensor,
            )
            if (packedMeta != 0L) {
                encoder.writeUnsigned(CfsNumeric.FLAGS, packedMeta.toULong())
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


private fun CompactFieldStreamDocument.CfsNode.Structure.findNumericByCode(code: Int): CompactFieldStreamDocument.CfsNode.Numeric? =
    children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Numeric>().firstOrNull { it.code == code }

/**
 * Decoder tools for parsing and extracting base metadata & fields from CFS installation reports.
 */
object OdoLightCfsReportDecoder {

    fun decode(bytes: ByteArray): CompactFieldStreamDocument? {
        if (bytes.isEmpty()) return null
        val result = CompactFieldStreamDocument.parse(bytes)
        return if (result is CompactFieldStreamDocument.ParseResult.Valid) {
            result.document
        } else {
            null
        }
    }

    fun extractMetadata(doc: CompactFieldStreamDocument): InstallationReportMetadata? {
        val idStruct = doc.findFirstStructure(CfsConcept.ID)
        val instStruct = doc.findFirstStructure(CfsConcept.INSTALLATION)
            ?: doc.findFirstStructure(CfsConcept.DEVICE)
            ?: idStruct

        val hwStruct = doc.findFirstStructure(CfsConcept.HARDWARE)
            ?: doc.findFirstStructure(CfsConcept.CONFIG)
            ?: instStruct

        val docIdVal = idStruct?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toLong()
            ?: instStruct?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toLong()
            ?: InstallationReportMetadata.DEFAULT_DOCUMENT_ID

        val schemaVer = idStruct?.findFirstNumeric(CfsNumeric.VERSION)?.asUnsigned()?.toInt()
            ?: instStruct?.findFirstNumeric(CfsNumeric.VERSION)?.asUnsigned()?.toInt()
            ?: InstallationReportMetadata.DEFAULT_SCHEMA_VERSION

        val idVal = instStruct?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()
            ?: instStruct?.findFirstNumeric(CfsNumeric.FLAGS)?.asUnsigned()
            ?: instStruct?.findFirstNumeric(CfsNumeric.UNSIGNED)?.asUnsigned()
            ?: instStruct?.findFirstNumeric(CfsNumeric.COUNTER)?.asUnsigned()
            ?: doc.children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Numeric>()
                .firstOrNull { it.code == CfsNumeric.CODE.code || it.code == CfsNumeric.FLAGS.code }?.asUnsigned()

        val nameVal = instStruct?.findFirstText()?.text
            ?: doc.children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Text>().firstOrNull()?.text

        val chanStruct = doc.findFirstStructure(CfsConcept.CHANNEL)
        val zoneStruct = doc.findFirstStructure(CfsConcept.ZONE)

        val packedFlags = instStruct?.findFirstNumeric(CfsNumeric.FLAGS)?.asUnsigned()?.toLong()
            ?: instStruct?.findFirstNumeric(CfsNumeric.STATUS)?.asUnsigned()?.toLong()
            ?: 0L

        val fixtureVal = if (packedFlags != 0L) HardwareMetadataBitfield.unpackFixture(packedFlags) else LampFixtureEnum.fromCode(
            hwStruct?.findNumericByCode(OdoLightCfsNumeric.LAMP_FIXTURE)?.asUnsigned()?.toInt()
                ?: hwStruct?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toInt()
                ?: 0
        )
        val layoutVal = if (packedFlags != 0L) HardwareMetadataBitfield.unpackLayout(packedFlags) else LampLayoutEnum.fromCode(
            chanStruct?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toInt()
                ?: hwStruct?.findNumericByCode(OdoLightCfsNumeric.LAMP_LAYOUT)?.asUnsigned()?.toInt()
                ?: hwStruct?.findFirstNumeric(CfsNumeric.FLAGS)?.asUnsigned()?.toInt()
                ?: 0
        )
        val placeVal = if (packedFlags != 0L) HardwareMetadataBitfield.unpackPlaceContext(packedFlags) else PlaceContextEnum.fromCode(
            zoneStruct?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toInt()
                ?: hwStruct?.findNumericByCode(OdoLightCfsNumeric.PLACE_CONTEXT)?.asUnsigned()?.toInt()
                ?: hwStruct?.findFirstNumeric(CfsNumeric.INDEX)?.asUnsigned()?.toInt()
                ?: 0
        )
        val colorVal = if (packedFlags != 0L) HardwareMetadataBitfield.unpackColorCapability(packedFlags) else ColorCapabilityEnum.fromCode(
            doc.findFirstStructure(CfsConcept.COLOR)?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toInt() ?: 0
        )
        val powerVal = if (packedFlags != 0L) HardwareMetadataBitfield.unpackPowerLifecycle(packedFlags) else PowerLifecycleEnum.fromCode(
            doc.findFirstStructure(CfsConcept.POWER)?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toInt()
                ?: doc.findFirstStructure(CfsConcept.POWER)?.findFirstNumeric(CfsNumeric.STATUS)?.asUnsigned()?.toInt()
                ?: 0
        )
        val controlVal = if (packedFlags != 0L) HardwareMetadataBitfield.unpackControlMode(packedFlags) else ControlModeEnum.fromCode(
            doc.findFirstStructure(CfsConcept.MODE)?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toInt()
                ?: doc.findFirstStructure(CfsConcept.MODE)?.findFirstNumeric(CfsNumeric.INDEX)?.asUnsigned()?.toInt()
                ?: 0
        )
        val sensorVal = if (packedFlags != 0L) HardwareMetadataBitfield.unpackAutoSensor(packedFlags) else AutoSensorEnum.fromCode(
            doc.findFirstStructure(CfsConcept.SENSOR)?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toInt() ?: 0
        )

        if (idVal == null && nameVal.isNullOrBlank() && fixtureVal == LampFixtureEnum.UNKNOWN) {
            return null
        }

        return InstallationReportMetadata(
            documentId = docIdVal,
            schemaVersion = schemaVer,
            installationId = idVal?.toLong(),
            installationName = nameVal,
            recordFormat = InstallationRecordFormats.CFS_DOCUMENT_V1,
            fixture = fixtureVal,
            layout = layoutVal,
            placeContext = placeVal,
            colorCapability = colorVal,
            powerLifecycle = powerVal,
            controlMode = controlVal,
            autoSensor = sensorVal,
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
