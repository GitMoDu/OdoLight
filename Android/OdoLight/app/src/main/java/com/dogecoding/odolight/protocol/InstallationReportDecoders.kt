package com.dogecoding.odolight.protocol

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsConcept
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsNumeric
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamDocument
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamEncoder
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.documents.CfsErrorReport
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
    /** Auto-descriptive CompactFieldStream v1 document tree (OdoLight odometry report). */
    data class CfsDocumentMetrics(
        val document: CompactFieldStreamDocument,
    ) : DecodedInstallationMetrics

    /** Inertia CompactFieldStream v1 Boot/Diagnostic ErrorReport (`0x9284FC9C`). */
    data class CfsErrorReportMetrics(
        val report: CfsErrorReport,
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

    /** Inertia CompactFieldStream ErrorReport v1 (`Id.Code = 0x9284FC9C`). */
    const val CFS_ERROR_REPORT_V1: Int = 0xCF5E

    fun formatHex(recordFormat: Int): String =
        "0x%04X".format(recordFormat and 0xFFFF)
}

object InstallationReportCodec {
    /**
     * Decodes an installation payload as a CompactFieldStream (CFS) document,
     * recognizing Inertia [CfsErrorReport] documents before generic OdoLight CFS documents,
     * and falling back to [DecodedInstallationMetrics.RawPayload] when opaque.
     */
    fun decode(payload: ByteArray): DecodedInstallationMetrics {
        if (payload.isEmpty()) return DecodedInstallationMetrics.RawPayload(payload)

        val cfsDoc = OdoLightCfsReportDecoder.decode(payload)
        if (cfsDoc != null) {
            val errorReport = CfsErrorReport.fromDocument(cfsDoc)
            if (errorReport != null) {
                return DecodedInstallationMetrics.CfsErrorReportMetrics(errorReport)
            }
            return DecodedInstallationMetrics.CfsDocumentMetrics(cfsDoc)
        }
        return DecodedInstallationMetrics.RawPayload(payload)
    }

    fun encode(metrics: DecodedInstallationMetrics): ByteArray = when (metrics) {
        is DecodedInstallationMetrics.CfsDocumentMetrics -> {
            OdoLightCfsReportEncoder.encodeDocument(metrics.document)
        }

        is DecodedInstallationMetrics.CfsErrorReportMetrics -> {
            OdoLightCfsReportEncoder.encodeDocument(metrics.report.document)
        }

        is DecodedInstallationMetrics.RawPayload -> metrics.bytes.copyOf()
    }
}

/**
 * 3-byte compact physical hardware descriptor codec emitted inside CFS `Hardware { ByteArray(3) }`,
 * wire-exact with `OdoLight::HardwareDescriptor` in `OdoLightMetadata.h`:
 *
 * - Byte 0: `[7: MultiEmitter] [6: Dimmable] [5..0: Fixture (6b)]`
 * - Byte 1: `[7..6: Reserved]                [5..0: Place   (6b)]`
 * - Byte 2: `[7: Reserved]     [6..4: Color (3b)] [3..0: Layout (4b)]`
 */
object HardwareDescriptorCodec {
    const val PACKED_SIZE = 3

    data class Decoded(
        val fixture: LampFixtureEnum,
        val dimmable: Boolean,
        val multiEmitter: Boolean,
        val placeContext: PlaceContextEnum,
        val layout: LampLayoutEnum,
        val colorCapability: ColorCapabilityEnum,
    )

    fun pack(
        fixture: LampFixtureEnum,
        dimmable: Boolean,
        multiEmitter: Boolean,
        placeContext: PlaceContextEnum,
        layout: LampLayoutEnum,
        colorCapability: ColorCapabilityEnum,
    ): ByteArray {
        val b0 = (fixture.code and 0x3F) or
            (if (dimmable) 0x40 else 0) or
            (if (multiEmitter) 0x80 else 0)
        val b1 = placeContext.code and 0x3F
        val b2 = (layout.code and 0x0F) or
            ((colorCapability.code and 0x07) shl 4)
        return byteArrayOf(b0.toByte(), b1.toByte(), b2.toByte())
    }

    fun unpack(bytes: ByteArray): Decoded? {
        if (bytes.size < PACKED_SIZE) return null
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        return Decoded(
            fixture = LampFixtureEnum.fromCode(b0 and 0x3F),
            dimmable = (b0 and 0x40) != 0,
            multiEmitter = (b0 and 0x80) != 0,
            placeContext = PlaceContextEnum.fromCode(b1 and 0x3F),
            layout = LampLayoutEnum.fromCode(b2 and 0x0F),
            colorCapability = ColorCapabilityEnum.fromCode((b2 ushr 4) and 0x07),
        )
    }
}

/**
 * Tools for building auto-descriptive CompactFieldStream (CFS) installation reports for OdoLight lamps.
 * Produces the wire-exact layout emitted by `OdoLight::InstallationReport` in `OdoLightReport.h`.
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
                    is CompactFieldStreamDocument.CfsNode.LogEntries -> {
                        encoder.writeLogEntries(node.entries)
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
        firmwareVersion: CfsErrorReport.FirmwareVersion? = CfsErrorReport.FirmwareVersion(1uL, 0uL, 0uL),
        bootCounter: ULong,
        upTimeSeconds: ULong,
        startDate: TextDate? = null,
        fixture: LampFixtureEnum = LampFixtureEnum.UNKNOWN,
        dimmable: Boolean = false,
        multiEmitter: Boolean = false,
        placeContext: PlaceContextEnum = PlaceContextEnum.UNKNOWN,
        layout: LampLayoutEnum = LampLayoutEnum.UNKNOWN,
        colorCapability: ColorCapabilityEnum = ColorCapabilityEnum.UNKNOWN,
        controlFlags: Long = ControlFlag.NONE,
        sensorFlags: Long = SensorFlag.NONE,
        activeSeconds: ULong? = null,
        modeDurations: List<Pair<LightModeEnum, ULong>> = emptyList(),
        presenceCount: ULong? = null,
        controllerExtraWriter: (CompactFieldStreamEncoder.() -> Unit)? = null,
    ): ByteArray {
        val encoder = CompactFieldStreamEncoder()
        encoder.writeVersion(1uL)

        // 1. Document Signature Structure
        if (documentId != 0L) {
            encoder.beginStructure(CfsConcept.ID)
            encoder.writeUnsigned(CfsNumeric.CODE, documentId.toULong())
            if (schemaVersion > 0) {
                encoder.writeUnsigned(CfsNumeric.VERSION, schemaVersion.toULong())
            }
            encoder.endStructure()
        }

        // 2. Installation Identity Structure
        encoder.beginStructure(CfsConcept.INSTALLATION)
        encoder.writeUnsigned(CfsNumeric.CODE, (installationId ?: 0L).toULong())
        if (!installationName.isNullOrBlank()) {
            encoder.writeText(installationName)
        }
        encoder.endStructure()

        // 2b. Firmware Version Structure (`Firmware { VersionMajor, VersionMinor, VersionPatch }`)
        if (firmwareVersion != null && !firmwareVersion.isEmpty) {
            encoder.beginStructure(CfsConcept.FIRMWARE)
            encoder.writeUnsigned(CfsNumeric.VERSION_MAJOR, firmwareVersion.major)
            encoder.writeUnsigned(CfsNumeric.VERSION_MINOR, firmwareVersion.minor)
            encoder.writeUnsigned(CfsNumeric.VERSION_PATCH, firmwareVersion.patch)
            encoder.endStructure()
        }

        // 3. Compact 3-byte Hardware Descriptor + optional root Controller & Sensor Flags
        val packedHardware = HardwareDescriptorCodec.pack(
            fixture = fixture,
            dimmable = dimmable,
            multiEmitter = multiEmitter,
            placeContext = placeContext,
            layout = layout,
            colorCapability = colorCapability,
        )
        encoder.beginStructure(CfsConcept.HARDWARE)
        encoder.writeByteArray(packedHardware)
        encoder.endStructure()

        if (controlFlags != ControlFlag.NONE || controllerExtraWriter != null) {
            encoder.beginStructure(CfsConcept.CONTROLLER)
            if (controlFlags != ControlFlag.NONE) {
                encoder.writeUnsigned(CfsNumeric.FLAGS, controlFlags.toULong())
            }
            controllerExtraWriter?.invoke(encoder)
            encoder.endStructure()
        }
        if (sensorFlags != SensorFlag.NONE) {
            encoder.beginStructure(CfsConcept.SENSOR)
            encoder.writeUnsigned(CfsNumeric.FLAGS, sensorFlags.toULong())
            encoder.endStructure()
        }

        // 4. Odometry base structure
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

        if (activeSeconds != null || modeDurations.isNotEmpty()) {
            encoder.beginStructure(CfsConcept.LIGHT)
            activeSeconds?.let {
                encoder.writeUnsigned(CfsNumeric.DURATION_SECONDS, it)
            }
            for ((mode, duration) in modeDurations) {
                encoder.beginStructure(CfsConcept.MODE)
                encoder.writeUnsigned(CfsNumeric.CODE, mode.code.toULong())
                encoder.writeUnsigned(CfsNumeric.DURATION_SECONDS, duration)
                encoder.endStructure()
            }
            encoder.endStructure()
        }
        presenceCount?.let {
            encoder.beginStructure(CfsConcept.SENSOR)
            encoder.writeUnsigned(CfsNumeric.COUNTER, it)
            encoder.endStructure()
        }

        encoder.endStructure()

        encoder.finish()
        return encoder.toByteArray()
    }
}

private fun CompactFieldStreamDocument.findRootStructure(
    concept: CfsConcept,
): CompactFieldStreamDocument.CfsNode.Structure? =
    children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Structure>()
        .firstOrNull { it.concept == concept }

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
        val idStruct = doc.findRootStructure(CfsConcept.ID)
        val instStruct = doc.findRootStructure(CfsConcept.INSTALLATION)
            ?: doc.findRootStructure(CfsConcept.DEVICE)
            ?: idStruct
        val firmwareStruct = doc.findRootStructure(CfsConcept.FIRMWARE)
        val hwStruct = doc.findRootStructure(CfsConcept.HARDWARE)
        val controllerStruct = doc.findRootStructure(CfsConcept.CONTROLLER)
        val sensorStruct = doc.findRootStructure(CfsConcept.SENSOR)

        val docIdVal = idStruct?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toLong()
            ?: instStruct?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()?.toLong()
            ?: InstallationReportMetadata.DEFAULT_DOCUMENT_ID

        val schemaVer = idStruct?.findFirstNumeric(CfsNumeric.VERSION)?.asUnsigned()?.toInt()
            ?: instStruct?.findFirstNumeric(CfsNumeric.VERSION)?.asUnsigned()?.toInt()
            ?: InstallationReportMetadata.DEFAULT_SCHEMA_VERSION

        val idVal = instStruct?.findFirstNumeric(CfsNumeric.CODE)?.asUnsigned()
            ?: instStruct?.findFirstNumeric(CfsNumeric.UNSIGNED)?.asUnsigned()
            ?: instStruct?.findFirstNumeric(CfsNumeric.COUNTER)?.asUnsigned()
            ?: doc.children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Numeric>()
                .firstOrNull { it.code == CfsNumeric.CODE.code }?.asUnsigned()

        val nameVal = instStruct?.findFirstText()?.text
            ?: doc.children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Text>().firstOrNull()?.text

        val firmwareVal = firmwareStruct?.let { node ->
            val major = node.findFirstNumeric(CfsNumeric.VERSION_MAJOR)?.asUnsigned() ?: 0uL
            val minor = node.findFirstNumeric(CfsNumeric.VERSION_MINOR)?.asUnsigned() ?: 0uL
            val patch = node.findFirstNumeric(CfsNumeric.VERSION_PATCH)?.asUnsigned() ?: 0uL
            CfsErrorReport.FirmwareVersion(major, minor, patch).takeIf { !it.isEmpty }
        }

        val decodedHw = hwStruct?.findFirstBytes()?.data?.let { HardwareDescriptorCodec.unpack(it) }
        val controlFlagsVal = controllerStruct?.findFirstNumeric(CfsNumeric.FLAGS)?.asUnsigned()?.toLong()
            ?: ControlFlag.NONE
        val controllerExtrasVal = controllerStruct?.children?.filterNot { child ->
            child is CompactFieldStreamDocument.CfsNode.Numeric && child.code == CfsNumeric.FLAGS.code
        } ?: emptyList()
        val sensorFlagsVal = sensorStruct?.findFirstNumeric(CfsNumeric.FLAGS)?.asUnsigned()?.toLong()
            ?: SensorFlag.NONE

        val fixtureVal = decodedHw?.fixture ?: LampFixtureEnum.UNKNOWN
        if (idVal == null && nameVal.isNullOrBlank() && decodedHw == null) {
            return null
        }

        return InstallationReportMetadata(
            documentId = docIdVal,
            schemaVersion = schemaVer,
            installationId = idVal?.toLong(),
            installationName = nameVal,
            firmwareVersion = firmwareVal,
            recordFormat = InstallationRecordFormats.CFS_DOCUMENT_V1,
            fixture = fixtureVal,
            dimmable = decodedHw?.dimmable ?: false,
            multiEmitter = decodedHw?.multiEmitter ?: false,
            placeContext = decodedHw?.placeContext ?: PlaceContextEnum.UNKNOWN,
            layout = decodedHw?.layout ?: LampLayoutEnum.UNKNOWN,
            colorCapability = decodedHw?.colorCapability ?: ColorCapabilityEnum.UNKNOWN,
            controlFlags = controlFlagsVal,
            sensorFlags = sensorFlagsVal,
            controllerExtras = controllerExtrasVal,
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
