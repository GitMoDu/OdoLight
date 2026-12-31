package com.dogecoding.odolight.ui

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsConcept
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsNumeric
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamDocument
import com.dogecoding.odolight.data.LampDetail
import com.dogecoding.odolight.data.db.OdometryCaptureEntity
import com.dogecoding.odolight.protocol.CfsErrorReportFormatter
import com.dogecoding.odolight.protocol.ColorCapabilityEnum
import com.dogecoding.odolight.protocol.ControlFlag
import com.dogecoding.odolight.protocol.DecodedInstallationMetrics
import com.dogecoding.odolight.protocol.InstallationRecordFormats
import com.dogecoding.odolight.protocol.InstallationReportCodec
import com.dogecoding.odolight.protocol.InstallationReportMetadata
import com.dogecoding.odolight.protocol.LampFixtureEnum
import com.dogecoding.odolight.protocol.LampLayoutEnum
import com.dogecoding.odolight.protocol.LightModeEnum
import com.dogecoding.odolight.protocol.OdoLightCfsReportDecoder
import com.dogecoding.odolight.protocol.PlaceContextEnum
import com.dogecoding.odolight.protocol.SensorFlag
import com.dogecoding.odolight.protocol.formatDurationSeconds
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

enum class MetricTone {
    DEFAULT,
    CYAN,
    GREEN,
    AMBER,
    CORAL,
}

enum class MetricIcon {
    UPTIME,
    BOOTS,
    CALENDAR,
    LIGHT,
    COLOR,
    SENSOR,
    POWER,
    BATTERY,
    TEMPERATURE,
    CONTROL,
    ALERT,
    ENVIRONMENT,
    COMMS,
    HARDWARE,
    COUNTER,
}

data class LightActivitySummaryUi(
    val activeDurationText: String,
    val activePercentText: String?,
    val activeRatio: Float?,
    val activeModes: List<SpecificMetricItemUi>,
    val inactiveNote: String? = null,
)

data class CommonOdometryUi(
    val hasParsedBase: Boolean,
    val uptimeText: String,
    val uptimeSubtitle: String?,
    val secondaryTileLabel: String,
    val secondaryTileValue: String,
    val secondaryTileSubtitle: String?,
    val secondaryTileProgress: Float?,
    val secondaryTileIcon: MetricIcon,
    val secondaryTileTone: MetricTone,
    val lightActivity: LightActivitySummaryUi?,
    val statusBadgeText: String,
    val statusTone: MetricTone,
    val capturedAtEpochMs: Long,
    val opaqueFallbackText: String? = null,
)

sealed interface SpecRowBadge {
    data class Place(val placeContext: PlaceContextEnum) : SpecRowBadge
    data class Fixture(val fixture: LampFixtureEnum) : SpecRowBadge
    data class Layout(val layout: LampLayoutEnum) : SpecRowBadge
}

data class SpecRowUi(
    val label: String,
    val value: String,
    val icon: MetricIcon = MetricIcon.HARDWARE,
    val badge: SpecRowBadge? = null,
)

data class SpecificMetricItemUi(
    val label: String,
    val value: String,
    val secondaryNote: String? = null,
    val progressRatio: Float? = null,
    val tone: MetricTone = MetricTone.DEFAULT,
    val icon: MetricIcon = MetricIcon.COUNTER,
)

data class SpecificMetricGroupUi(
    val title: String,
    val items: List<SpecificMetricItemUi>,
    val icon: MetricIcon = MetricIcon.COUNTER,
)

data class ActiveBootErrorUi(
    val capturedAtEpochMs: Long,
    val headline: String,
    val resetCauseLabel: String?,
    val firmwareBadge: String,
    val logEntriesBlock: String?,
    val copyableDiagnostic: String,
    val linkCrcValid: Boolean,
)

data class LampDetailReportUi(
    val commonOdometry: CommonOdometryUi?,
    val activeBootError: ActiveBootErrorUi? = null,
    val installationProfile: List<SpecRowUi>,
    val installationIdBadge: String?,
    val specificGroups: List<SpecificMetricGroupUi>,
    val cfsVersionLabel: String?,
    val rawReportText: String?,
    val opaquePayloadHex: String? = null,
    val opaquePayloadSizeBytes: Int = 0,
)

/**
 * Parses a [LampDetail] and its latest self-describing CFS document into structured UI models:
 * - Common Odometry KPIs (uptime, boots, start date, average per boot / capture count)
 * - Installation Profile (identity, place, fixture, layout, color, sensor, power, control mode)
 * - Installation-Specific Metrics (all additional CFS structures & telemetry beyond common fields)
 */
object LampReportUiParser {

    private val integerFormatter: NumberFormat
        get() = NumberFormat.getIntegerInstance(Locale.US)

    private val legacyMetadataOnlyConcepts = setOf(
        CfsConcept.CHANNEL,
        CfsConcept.ZONE,
        CfsConcept.COLOR,
        CfsConcept.POWER,
        CfsConcept.MODE,
    )

    fun buildDetailUi(detail: LampDetail): LampDetailReportUi {
        val lamp = detail.lamp
        val latest = detail.latestCapture
        val payloadBytes = latest?.installationPayloadBytes() ?: ByteArray(0)
        val decoded = if (latest != null) InstallationReportCodec.decode(payloadBytes) else null
        val cfsDoc = (decoded as? DecodedInstallationMetrics.CfsDocumentMetrics)?.document
        val cfsMeta = cfsDoc?.let { OdoLightCfsReportDecoder.extractMetadata(it) }

        val uptimeSeconds = latest?.upTimeSeconds?.takeIf { it > 0L }?.toULong()
        val hasPresenceSensor = SensorFlag.hasMotionOrPresence(cfsMeta?.sensorFlags ?: SensorFlag.NONE)

        val extractedTelemetry = if (cfsDoc != null) {
            extractTelemetry(
                document = cfsDoc,
                uptimeSeconds = uptimeSeconds,
                hasPresenceSensor = hasPresenceSensor,
            )
        } else {
            ExtractedTelemetry(lightActivity = null, specificGroups = emptyList())
        }

        val odometryCaptureCount = detail.captures.count { !it.isErrorReport }
        val commonOdometry = latest?.let { capture ->
            buildCommonOdometry(
                capture = capture,
                totalCaptureCount = odometryCaptureCount,
                payloadBytes = payloadBytes,
                lightActivity = extractedTelemetry.lightActivity,
            )
        }

        val activeBootError = detail.activeErrorCapture?.let { errorCapture ->
            buildActiveBootErrorUi(lampName = lamp.name, capture = errorCapture)
        }

        val heroMeta = LampMetaFeaturesFormatter.resolve(lamp, decoded)
        val installationProfile = buildInstallationProfile(
            detail = detail,
            cfsMeta = cfsMeta,
            effectivePlace = heroMeta.placeContext,
            effectiveFixture = heroMeta.fixture,
            effectiveLayout = heroMeta.layout,
            cfsDoc = cfsDoc,
            latestCapture = latest,
        )

        val opaqueHex = if (decoded is DecodedInstallationMetrics.RawPayload && decoded.bytes.isNotEmpty()) {
            decoded.bytes.joinToString(" ") { b ->
                String.format(Locale.US, "%02X", b.toInt() and 0xFF)
            }
        } else {
            null
        }

        return LampDetailReportUi(
            commonOdometry = commonOdometry,
            activeBootError = activeBootError,
            installationProfile = installationProfile,
            installationIdBadge = lamp.formattedInstallationId() ?: cfsMeta?.installationIdHex,
            specificGroups = extractedTelemetry.specificGroups,
            cfsVersionLabel = cfsDoc?.let { "CFS v${it.version}" },
            rawReportText = cfsDoc?.formatPretty(),
            opaquePayloadHex = opaqueHex,
            opaquePayloadSizeBytes = if (opaqueHex != null) payloadBytes.size else 0,
        )
    }

    private fun buildActiveBootErrorUi(
        lampName: String,
        capture: OdometryCaptureEntity,
    ): ActiveBootErrorUi {
        val decoded = InstallationReportCodec.decode(capture.installationPayloadBytes())
        if (decoded is DecodedInstallationMetrics.CfsErrorReportMetrics) {
            val report = decoded.report
            val bootLabel = report.errorInfo?.bootLabel
            val resetLabel = report.errorInfo?.resetLabel
            val fwBadge = CfsErrorReportFormatter.formatFirmwareLabel(report.firmwareVersion)
                ?.let { "FW $it" }
                ?: if (capture.linkCrcValid) "ERROR" else "CRC WARN"
            return ActiveBootErrorUi(
                capturedAtEpochMs = capture.capturedAtEpochMs,
                headline = CfsErrorReportFormatter.headline(report),
                resetCauseLabel = if (bootLabel != null && resetLabel != null) "Reset cause: $resetLabel" else null,
                firmwareBadge = fwBadge,
                logEntriesBlock = CfsErrorReportFormatter.formatLogEntriesBlock(report),
                copyableDiagnostic = CfsErrorReportFormatter.formatCopyableDiagnostic(
                    report = report,
                    lampName = lampName,
                    linkCrcValid = capture.linkCrcValid,
                ),
                linkCrcValid = capture.linkCrcValid,
            )
        }

        val fallbackHeadline = capture.errorLog?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
            ?: if (capture.errorCode != 0) "Boot Error #${capture.errorCode}" else "Boot Error Report"
        val fallbackDetails = capture.errorLog?.lineSequence()?.drop(1)?.joinToString("\n")?.takeIf { it.isNotBlank() }
        return ActiveBootErrorUi(
            capturedAtEpochMs = capture.capturedAtEpochMs,
            headline = fallbackHeadline,
            resetCauseLabel = null,
            firmwareBadge = if (capture.linkCrcValid) "ERROR" else "CRC WARN",
            logEntriesBlock = fallbackDetails,
            copyableDiagnostic = capture.errorLog ?: fallbackHeadline,
            linkCrcValid = capture.linkCrcValid,
        )
    }

    /**
     * Produces a concise single-line summary of installation-specific metrics for capture history rows
     * (e.g., `"Active 1d 8h 54m (19.6%) • Detections: 148"`), replacing raw `"CFS Doc v1 (N nodes)"` labels.
     */
    fun summarizeCaptureSpecifics(
        capture: OdometryCaptureEntity,
        decoded: DecodedInstallationMetrics,
    ): String? {
        return when (decoded) {
            is DecodedInstallationMetrics.CfsErrorReportMetrics -> {
                CfsErrorReportFormatter.formatOneLineSummary(decoded.report)
            }

            is DecodedInstallationMetrics.CfsDocumentMetrics -> {
                val cfsMeta = OdoLightCfsReportDecoder.extractMetadata(decoded.document)
                val extracted = extractTelemetry(
                    document = decoded.document,
                    uptimeSeconds = capture.upTimeSeconds.takeIf { it > 0L }?.toULong(),
                    hasPresenceSensor = SensorFlag.hasMotionOrPresence(cfsMeta?.sensorFlags ?: SensorFlag.NONE),
                )
                val light = extracted.lightActivity
                val groups = extracted.specificGroups

                if (light != null) {
                    val parts = mutableListOf<String>()
                    val pctSuffix = light.activeRatio?.let {
                        String.format(Locale.US, " (%.1f%%)", it * 100f)
                    }.orEmpty()
                    parts += "Active ${light.activeDurationText}$pctSuffix"

                    if (light.activeModes.isNotEmpty()) {
                        light.activeModes.take(2).forEach { mode ->
                            parts += "${mode.label}: ${mode.value}"
                        }
                        if (groups.isNotEmpty()) {
                            parts += "+${groups.size} more"
                        }
                    } else if (groups.isNotEmpty()) {
                        val firstItem = groups.first().items.firstOrNull()
                        if (firstItem != null) {
                            parts += "${firstItem.label}: ${firstItem.value}"
                        }
                        if (groups.size > 1) {
                            parts += "+${groups.size - 1} more"
                        }
                    }
                    return parts.joinToString(" • ")
                }

                if (groups.isEmpty()) {
                    return null
                }
                val firstGroup = groups.first()
                val snippets = firstGroup.items.take(3).map { item ->
                    "${item.label}: ${item.value}"
                }
                val suffix = if (groups.size > 1) " • +${groups.size - 1} more" else ""
                "${firstGroup.title} — ${snippets.joinToString(" • ")}$suffix"
            }

            is DecodedInstallationMetrics.RawPayload -> {
                if (decoded.bytes.isNotEmpty()) "${decoded.bytes.size} B raw payload" else null
            }
        }
    }

    private fun buildCommonOdometry(
        capture: OdometryCaptureEntity,
        totalCaptureCount: Int,
        payloadBytes: ByteArray,
        lightActivity: LightActivitySummaryUi?,
    ): CommonOdometryUi {
        val crcOk = capture.linkCrcValid && capture.recordChecksumValid
        val (badgeText, badgeTone) = when {
            capture.isDemo -> "DEMO SAMPLE" to MetricTone.AMBER
            crcOk -> "CRC OK" to MetricTone.GREEN
            else -> "CRC WARN" to MetricTone.CORAL
        }

        val hasParsedBase = capture.recordVersion > 0 ||
            !capture.startDateIso.isNullOrBlank() ||
            capture.upTimeSeconds > 0L ||
            capture.bootCounter > 0L

        if (!hasParsedBase) {
            val fallback = if (payloadBytes.isNotEmpty()) {
                "Opaque record (${InstallationRecordFormats.formatHex(capture.recordFormat)}): ${payloadBytes.size} bytes"
            } else {
                "Valid optical envelope with no odometry record attached"
            }
            return CommonOdometryUi(
                hasParsedBase = false,
                uptimeText = "—",
                uptimeSubtitle = null,
                secondaryTileLabel = "CAPTURES",
                secondaryTileValue = integerFormatter.format(totalCaptureCount),
                secondaryTileSubtitle = null,
                secondaryTileProgress = null,
                secondaryTileIcon = MetricIcon.COUNTER,
                secondaryTileTone = MetricTone.DEFAULT,
                lightActivity = null,
                statusBadgeText = badgeText,
                statusTone = badgeTone,
                capturedAtEpochMs = capture.capturedAtEpochMs,
                opaqueFallbackText = fallback,
            )
        }

        val uptimeText = formatDurationSeconds(capture.upTimeSeconds.coerceAtLeast(0L).toULong())
        val startDate = capture.startDateIso?.takeIf { it.isNotBlank() }

        return if (lightActivity != null) {
            CommonOdometryUi(
                hasParsedBase = true,
                uptimeText = uptimeText,
                uptimeSubtitle = startDate?.let { "Since $it" },
                secondaryTileLabel = "ACTIVE",
                secondaryTileValue = lightActivity.activeDurationText,
                secondaryTileSubtitle = lightActivity.activePercentText,
                secondaryTileProgress = lightActivity.activeRatio,
                secondaryTileIcon = MetricIcon.LIGHT,
                secondaryTileTone = MetricTone.GREEN,
                lightActivity = lightActivity,
                statusBadgeText = badgeText,
                statusTone = badgeTone,
                capturedAtEpochMs = capture.capturedAtEpochMs,
            )
        } else if (startDate != null) {
            CommonOdometryUi(
                hasParsedBase = true,
                uptimeText = uptimeText,
                uptimeSubtitle = null,
                secondaryTileLabel = "STARTED",
                secondaryTileValue = startDate,
                secondaryTileSubtitle = null,
                secondaryTileProgress = null,
                secondaryTileIcon = MetricIcon.CALENDAR,
                secondaryTileTone = MetricTone.DEFAULT,
                lightActivity = null,
                statusBadgeText = badgeText,
                statusTone = badgeTone,
                capturedAtEpochMs = capture.capturedAtEpochMs,
            )
        } else {
            CommonOdometryUi(
                hasParsedBase = true,
                uptimeText = uptimeText,
                uptimeSubtitle = null,
                secondaryTileLabel = "CAPTURES",
                secondaryTileValue = integerFormatter.format(totalCaptureCount),
                secondaryTileSubtitle = null,
                secondaryTileProgress = null,
                secondaryTileIcon = MetricIcon.COUNTER,
                secondaryTileTone = MetricTone.DEFAULT,
                lightActivity = null,
                statusBadgeText = badgeText,
                statusTone = badgeTone,
                capturedAtEpochMs = capture.capturedAtEpochMs,
            )
        }
    }

    private fun buildInstallationProfile(
        detail: LampDetail,
        cfsMeta: InstallationReportMetadata?,
        effectivePlace: PlaceContextEnum,
        effectiveFixture: LampFixtureEnum,
        effectiveLayout: LampLayoutEnum,
        cfsDoc: CompactFieldStreamDocument?,
        latestCapture: OdometryCaptureEntity?,
    ): List<SpecRowUi> {
        val lamp = detail.lamp
        val rows = mutableListOf<SpecRowUi>()

        if (effectivePlace != PlaceContextEnum.UNKNOWN) {
            rows += SpecRowUi(
                label = "Place",
                value = effectivePlace.displayName,
                icon = MetricIcon.ENVIRONMENT,
                badge = SpecRowBadge.Place(effectivePlace),
            )
        }
        if (lamp.location.isNotBlank() &&
            !lamp.location.equals(effectivePlace.displayName, ignoreCase = true)
        ) {
            rows += SpecRowUi("Location", lamp.location, MetricIcon.ENVIRONMENT)
        }
        if (effectiveFixture != LampFixtureEnum.UNKNOWN) {
            rows += SpecRowUi(
                label = "Fixture",
                value = effectiveFixture.displayName,
                icon = MetricIcon.LIGHT,
                badge = SpecRowBadge.Fixture(effectiveFixture),
            )
        }
        if (effectiveLayout != LampLayoutEnum.UNKNOWN) {
            rows += SpecRowUi(
                label = "Layout",
                value = effectiveLayout.displayName,
                icon = MetricIcon.LIGHT,
                badge = SpecRowBadge.Layout(effectiveLayout),
            )
        }
        if (cfsMeta != null) {
            if (cfsMeta.colorCapability != ColorCapabilityEnum.UNKNOWN) {
                rows += SpecRowUi("Color", cfsMeta.colorCapability.displayName, MetricIcon.COLOR)
            }
            val outputParts = buildList {
                if (cfsMeta.dimmable) {
                    add("Dimmable")
                } else if (cfsMeta.fixture != LampFixtureEnum.UNKNOWN ||
                    cfsMeta.colorCapability != ColorCapabilityEnum.UNKNOWN ||
                    cfsMeta.multiEmitter
                ) {
                    add("On/Off")
                }
                if (cfsMeta.multiEmitter) {
                    add("Multi-Emitter")
                }
            }
            if (outputParts.isNotEmpty()) {
                rows += SpecRowUi("Output", outputParts.joinToString(" · "), MetricIcon.LIGHT)
            }
            if (cfsMeta.sensorFlags != SensorFlag.NONE) {
                rows += SpecRowUi("Sensors", SensorFlag.formatMask(cfsMeta.sensorFlags), MetricIcon.SENSOR)
            }
            rows += SpecRowUi("Control", ControlFlag.formatMask(cfsMeta.controlFlags), MetricIcon.CONTROL)
        }
        if (lamp.hardwareSummary.isNotBlank()) {
            rows += SpecRowUi("Hardware", lamp.hardwareSummary, MetricIcon.HARDWARE)
        }
        cfsMeta?.firmwareVersionLabel?.let { fwLabel ->
            rows += SpecRowUi("Firmware", fwLabel, MetricIcon.HARDWARE)
        }
        if (latestCapture != null && (latestCapture.bootCounter > 0L || latestCapture.upTimeSeconds > 0L)) {
            rows += SpecRowUi(
                label = "Boots",
                value = integerFormatter.format(latestCapture.bootCounter.coerceAtLeast(0L)),
                icon = MetricIcon.BOOTS,
            )
        }
        val opticalProfile = lamp.resolvedOpticalProfile()
        val opticalScanValue = if (opticalProfile != null) {
            "${lamp.resolvedBlobLayout().displayName} · ${opticalProfile.label}"
        } else {
            lamp.resolvedBlobLayout().displayName
        }
        rows += SpecRowUi("Optical Scan", opticalScanValue, MetricIcon.COMMS)

        if (cfsDoc != null) {
            val formatHex = InstallationRecordFormats.formatHex(
                latestCapture?.recordFormat ?: InstallationRecordFormats.CFS_DOCUMENT_V1,
            )
            rows += SpecRowUi("Report Schema", "CFS v${cfsDoc.version} ($formatHex)", MetricIcon.COUNTER)
        } else if (latestCapture != null && latestCapture.recordVersion > 0) {
            rows += SpecRowUi("Record Version", "v${latestCapture.recordVersion}", MetricIcon.COUNTER)
        }

        return rows
    }

    private data class ExtractedTelemetry(
        val lightActivity: LightActivitySummaryUi?,
        val specificGroups: List<SpecificMetricGroupUi>,
    )

    private class LightActivitySlot {
        var value: LightActivitySummaryUi? = null
    }

    /**
     * Walks the CFS document tree and extracts promoted light activity (for the Odometry card)
     * plus all remaining installation-specific telemetry structures beyond common header fields.
     */
    private fun extractTelemetry(
        document: CompactFieldStreamDocument,
        uptimeSeconds: ULong?,
        hasPresenceSensor: Boolean,
    ): ExtractedTelemetry {
        val groups = mutableListOf<SpecificMetricGroupUi>()
        val ungroupedRootItems = mutableListOf<SpecificMetricItemUi>()
        val lightActivitySlot = LightActivitySlot()

        for (node in document.children) {
            when (node) {
                is CompactFieldStreamDocument.CfsNode.Structure -> {
                    processRootStructure(
                        structure = node,
                        uptimeSeconds = uptimeSeconds,
                        hasPresenceSensor = hasPresenceSensor,
                        lightActivitySlot = lightActivitySlot,
                        outGroups = groups,
                    )
                }

                else -> {
                    formatLeafNode(
                        node = node,
                        parentConcept = null,
                        uptimeSeconds = uptimeSeconds,
                        hasPresenceSensor = hasPresenceSensor,
                    )?.let { ungroupedRootItems += it }
                }
            }
        }

        if (ungroupedRootItems.isNotEmpty()) {
            groups += SpecificMetricGroupUi(
                title = "Additional Metrics",
                items = ungroupedRootItems,
                icon = MetricIcon.COUNTER,
            )
        }

        return ExtractedTelemetry(
            lightActivity = lightActivitySlot.value,
            specificGroups = groups,
        )
    }

    private fun processRootStructure(
        structure: CompactFieldStreamDocument.CfsNode.Structure,
        uptimeSeconds: ULong?,
        hasPresenceSensor: Boolean,
        lightActivitySlot: LightActivitySlot,
        outGroups: MutableList<SpecificMetricGroupUi>,
    ) {
        val concept = structure.concept

        // 1. Common signature structure (`Id { Code, Version }`)
        if (concept == CfsConcept.ID) {
            val extras = structure.children.filterNot { child ->
                child is CompactFieldStreamDocument.CfsNode.Numeric &&
                    (child.code == CfsNumeric.CODE.code || child.code == CfsNumeric.VERSION.code)
            }
            if (extras.isNotEmpty()) {
                collectStructureGroups(
                    title = "Document Identity",
                    concept = concept,
                    children = extras,
                    uptimeSeconds = uptimeSeconds,
                    hasPresenceSensor = hasPresenceSensor,
                    outGroups = outGroups,
                )
            }
            return
        }

        // 2. Common installation identity structure (`Installation { Code/Flags, Name }`)
        if (concept == CfsConcept.INSTALLATION) {
            val extras = structure.children.filterNot { child ->
                child is CompactFieldStreamDocument.CfsNode.Text ||
                    (child is CompactFieldStreamDocument.CfsNode.Numeric &&
                        (child.code == CfsNumeric.CODE.code ||
                            child.code == CfsNumeric.FLAGS.code ||
                            child.code == CfsNumeric.STATUS.code))
            }
            if (extras.isNotEmpty()) {
                collectStructureGroups(
                    title = "Installation",
                    concept = concept,
                    children = extras,
                    uptimeSeconds = uptimeSeconds,
                    hasPresenceSensor = hasPresenceSensor,
                    outGroups = outGroups,
                )
            }
            return
        }

        // 2b. Firmware version (`Firmware { VersionMajor, VersionMinor, VersionPatch }`)
        if (concept == CfsConcept.FIRMWARE) {
            val extras = structure.children.filterNot { child ->
                child is CompactFieldStreamDocument.CfsNode.Numeric &&
                    (child.code == CfsNumeric.VERSION_MAJOR.code ||
                        child.code == CfsNumeric.VERSION_MINOR.code ||
                        child.code == CfsNumeric.VERSION_PATCH.code)
            }
            if (extras.isNotEmpty()) {
                collectStructureGroups(
                    title = "Firmware",
                    concept = concept,
                    children = extras,
                    uptimeSeconds = uptimeSeconds,
                    hasPresenceSensor = hasPresenceSensor,
                    outGroups = outGroups,
                )
            }
            return
        }

        // 3a. Packed 3-byte Hardware descriptor (`Hardware { ByteArray(3) }`)
        if (concept == CfsConcept.HARDWARE) {
            val extras = structure.children.filterNot { child ->
                child is CompactFieldStreamDocument.CfsNode.Bytes ||
                    (child is CompactFieldStreamDocument.CfsNode.Numeric &&
                        child.code == CfsNumeric.CODE.code)
            }
            if (extras.isNotEmpty()) {
                collectStructureGroups(
                    title = "Hardware",
                    concept = concept,
                    children = extras,
                    uptimeSeconds = uptimeSeconds,
                    hasPresenceSensor = hasPresenceSensor,
                    outGroups = outGroups,
                )
            }
            return
        }

        // 3b. Root capability flag structures (`Controller { Flags }`, `Sensor { Flags }`)
        if (concept == CfsConcept.CONTROLLER || concept == CfsConcept.SENSOR) {
            val extras = structure.children.filterNot { child ->
                child is CompactFieldStreamDocument.CfsNode.Numeric &&
                    (child.code == CfsNumeric.FLAGS.code || child.code == CfsNumeric.CODE.code)
            }
            if (extras.isNotEmpty()) {
                collectStructureGroups(
                    title = formatConceptTitle(concept, structure.conceptId),
                    concept = concept,
                    children = extras,
                    uptimeSeconds = uptimeSeconds,
                    hasPresenceSensor = hasPresenceSensor,
                    outGroups = outGroups,
                )
            }
            return
        }

        // 3c. Legacy hardware self-description enum wrappers (e.g., `Color { Code }`, `Power { Code }`)
        // Skip them ONLY when they solely carry a single enum Code/Status/Flags/Index.
        if (concept in legacyMetadataOnlyConcepts && isPureMetadataCodeWrapper(structure)) {
            return
        }

        // 4. Common Odometer structure: filter out base Boot/Counter, Uptime DurationSeconds, Start DateYMD
        if (concept == CfsConcept.ODOMETER) {
            val remaining = mutableListOf<CompactFieldStreamDocument.CfsNode>()
            var skippedBaseUptime = false
            var skippedBaseDate = false
            var skippedBaseBoot = false

            for (child in structure.children) {
                val isBaseBoot = !skippedBaseBoot &&
                    child is CompactFieldStreamDocument.CfsNode.Structure &&
                    child.concept == CfsConcept.BOOT &&
                    child.children.size == 1 &&
                    (child.children.first() as? CompactFieldStreamDocument.CfsNode.Numeric)?.code == CfsNumeric.COUNTER.code

                val isBaseUptime = !skippedBaseUptime &&
                    child is CompactFieldStreamDocument.CfsNode.Numeric &&
                    child.code == CfsNumeric.DURATION_SECONDS.code

                val isBaseDate = !skippedBaseDate &&
                    child is CompactFieldStreamDocument.CfsNode.Layout &&
                    child.code == CfsNumeric.DATE_YMD.code

                when {
                    isBaseBoot -> skippedBaseBoot = true
                    isBaseUptime -> skippedBaseUptime = true
                    isBaseDate -> skippedBaseDate = true
                    else -> remaining += child
                }
            }

            if (remaining.isNotEmpty()) {
                collectStructureGroups(
                    title = "Odometry Telemetry",
                    concept = concept,
                    children = remaining,
                    uptimeSeconds = uptimeSeconds,
                    hasPresenceSensor = hasPresenceSensor,
                    lightActivitySlot = lightActivitySlot,
                    outGroups = outGroups,
                )
            }
            return
        }

        // 5. Any other installation-specific root structure
        val title = formatConceptTitle(concept, structure.conceptId)
        collectStructureGroups(
            title = title,
            concept = concept,
            children = structure.children,
            uptimeSeconds = uptimeSeconds,
            hasPresenceSensor = hasPresenceSensor,
            lightActivitySlot = lightActivitySlot,
            outGroups = outGroups,
        )
    }

    private data class LightModeDurationEntry(
        val code: Int,
        val durationSeconds: ULong,
        val index: Int?,
    )

    private fun collectStructureGroups(
        title: String,
        concept: CfsConcept?,
        children: List<CompactFieldStreamDocument.CfsNode>,
        uptimeSeconds: ULong?,
        hasPresenceSensor: Boolean,
        lightActivitySlot: LightActivitySlot? = null,
        outGroups: MutableList<SpecificMetricGroupUi>,
    ) {
        val directItems = mutableListOf<SpecificMetricItemUi>()
        val nestedStructures = mutableListOf<CompactFieldStreamDocument.CfsNode.Structure>()
        val lightModeEntries = mutableListOf<LightModeDurationEntry>()
        var directDurationSeconds: ULong? = null
        val promoteLightToOdometry = concept == CfsConcept.LIGHT &&
            lightActivitySlot != null &&
            lightActivitySlot.value == null

        for (child in children) {
            if (child is CompactFieldStreamDocument.CfsNode.Structure) {
                val parsedMode = if (concept == CfsConcept.LIGHT && child.concept == CfsConcept.MODE) {
                    parseLightModeDurationEntry(child)
                } else {
                    null
                }
                if (parsedMode != null) {
                    lightModeEntries += parsedMode
                } else {
                    nestedStructures += child
                }
            } else {
                if (concept == CfsConcept.LIGHT &&
                    child is CompactFieldStreamDocument.CfsNode.Numeric &&
                    child.code == CfsNumeric.DURATION_SECONDS.code &&
                    directDurationSeconds == null
                ) {
                    directDurationSeconds = child.asUnsigned() ?: 0uL
                    if (promoteLightToOdometry) {
                        continue
                    }
                }
                formatLeafNode(
                    node = child,
                    parentConcept = concept,
                    uptimeSeconds = uptimeSeconds,
                    hasPresenceSensor = hasPresenceSensor,
                )?.let { directItems += it }
            }
        }

        if (promoteLightToOdometry && (directDurationSeconds != null || lightModeEntries.isNotEmpty())) {
            lightActivitySlot.value = buildLightActivitySummary(
                directActiveSeconds = directDurationSeconds,
                modeEntries = lightModeEntries,
                uptimeSeconds = uptimeSeconds,
            )
        } else if (lightModeEntries.isNotEmpty()) {
            val emittingEntries = lightModeEntries.filter { LightModeEnum.isEmittingCode(it.code) }
            val totalActiveSeconds = directDurationSeconds ?: saturatingSum(emittingEntries.map { it.durationSeconds })
            val combinedItems = mutableListOf<SpecificMetricItemUi>()
            if (directDurationSeconds == null && emittingEntries.isNotEmpty()) {
                combinedItems += buildDurationMetricItem(
                    label = "Active Time",
                    seconds = totalActiveSeconds,
                    uptimeSeconds = uptimeSeconds,
                    showDutyRatio = true,
                    tone = MetricTone.CYAN,
                    icon = MetricIcon.UPTIME,
                )
            }
            combinedItems += directItems
            for (entry in lightModeEntries) {
                combinedItems += buildLightModeDurationItem(
                    entry = entry,
                    uptimeSeconds = uptimeSeconds,
                    totalActiveSeconds = totalActiveSeconds.takeIf { it > 0uL },
                )
            }
            directItems.clear()
            directItems += combinedItems
        }

        if (directItems.isNotEmpty()) {
            outGroups += SpecificMetricGroupUi(
                title = title,
                items = directItems,
                icon = resolveConceptIcon(concept),
            )
        }

        for (nested in nestedStructures) {
            val nestedTitle = formatConceptTitle(nested.concept, nested.conceptId)
            collectStructureGroups(
                title = nestedTitle,
                concept = nested.concept,
                children = nested.children,
                uptimeSeconds = uptimeSeconds,
                hasPresenceSensor = hasPresenceSensor,
                lightActivitySlot = lightActivitySlot,
                outGroups = outGroups,
            )
        }
    }

    private fun buildLightActivitySummary(
        directActiveSeconds: ULong?,
        modeEntries: List<LightModeDurationEntry>,
        uptimeSeconds: ULong?,
    ): LightActivitySummaryUi {
        val emittingEntries = modeEntries.filter { LightModeEnum.isEmittingCode(it.code) }
        val nonEmittingEntries = modeEntries.filterNot { LightModeEnum.isEmittingCode(it.code) }

        val totalActiveSeconds = directActiveSeconds ?: saturatingSum(emittingEntries.map { it.durationSeconds })
        val activeRatio = if (uptimeSeconds != null && uptimeSeconds > 0uL && totalActiveSeconds <= uptimeSeconds) {
            (totalActiveSeconds.toDouble() / uptimeSeconds.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }
        val activePercentText = activeRatio?.let { ratio ->
            val activePct = ratio * 100f
            val offPct = (100f - activePct).coerceAtLeast(0f)
            String.format(Locale.US, "%.1f%% active • %.1f%% off", activePct, offPct)
        }

        val activeModeItems = emittingEntries.map { entry ->
            buildLightModeDurationItem(
                entry = entry,
                uptimeSeconds = uptimeSeconds,
                totalActiveSeconds = totalActiveSeconds.takeIf { it > 0uL },
            )
        }

        // Plain `Off` is already captured by `X% off` in the headline Active tile; show a concise
        // muted inactive breakdown only when additional non-emitting states (e.g. Standby) exist.
        val hasDetailedInactiveStates = nonEmittingEntries.any { it.code != LightModeEnum.OFF.code }
        val inactiveNote = if (hasDetailedInactiveStates) {
            nonEmittingEntries.joinToString(" • ") { entry ->
                val baseName = LightModeEnum.formatCode(entry.code)
                val label = if (entry.index != null) "$baseName #${entry.index}" else baseName
                val duration = formatDurationSeconds(entry.durationSeconds)
                val pct = if (uptimeSeconds != null && uptimeSeconds > 0uL && entry.durationSeconds <= uptimeSeconds) {
                    val ratio = (entry.durationSeconds.toDouble() / uptimeSeconds.toDouble()) * 100.0
                    String.format(Locale.US, " (%.1f%%)", ratio)
                } else {
                    ""
                }
                "$label $duration$pct"
            }
        } else {
            null
        }

        return LightActivitySummaryUi(
            activeDurationText = formatDurationSeconds(totalActiveSeconds),
            activePercentText = activePercentText,
            activeRatio = activeRatio,
            activeModes = activeModeItems,
            inactiveNote = inactiveNote,
        )
    }

    private fun saturatingSum(values: Iterable<ULong>): ULong =
        values.fold(0uL) { acc, v ->
            if (ULong.MAX_VALUE - acc < v) ULong.MAX_VALUE else acc + v
        }

    private fun parseLightModeDurationEntry(
        structure: CompactFieldStreamDocument.CfsNode.Structure,
    ): LightModeDurationEntry? {
        if (structure.children.isEmpty()) return null

        var modeCode: Int? = null
        var durationSeconds: ULong? = null
        var modeIndex: Int? = null

        for (child in structure.children) {
            val numeric = child as? CompactFieldStreamDocument.CfsNode.Numeric ?: return null
            val unsigned = numeric.asUnsigned() ?: return null
            when (numeric.code) {
                CfsNumeric.CODE.code -> {
                    if (modeCode != null) return null
                    modeCode = unsigned.toInt()
                }

                CfsNumeric.DURATION_SECONDS.code -> {
                    if (durationSeconds != null) return null
                    durationSeconds = unsigned
                }

                CfsNumeric.INDEX.code -> {
                    if (modeIndex != null) return null
                    modeIndex = unsigned.toInt()
                }

                else -> return null
            }
        }

        val resolvedCode = modeCode ?: return null
        val resolvedDuration = durationSeconds ?: return null
        return LightModeDurationEntry(
            code = resolvedCode,
            durationSeconds = resolvedDuration,
            index = modeIndex,
        )
    }

    private fun buildLightModeDurationItem(
        entry: LightModeDurationEntry,
        uptimeSeconds: ULong?,
        totalActiveSeconds: ULong?,
    ): SpecificMetricItemUi {
        val baseName = LightModeEnum.formatCode(entry.code)
        val label = if (entry.index != null) "$baseName #${entry.index}" else baseName
        val mode = LightModeEnum.fromCode(entry.code)
        val isEmitting = LightModeEnum.isEmittingCode(entry.code)

        val (tone, icon) = when {
            !isEmitting ->
                MetricTone.DEFAULT to MetricIcon.UPTIME

            mode in setOf(
                LightModeEnum.FIREPLACE,
                LightModeEnum.CANDLE,
                LightModeEnum.SUNRISE,
                LightModeEnum.SUNSET,
            ) -> MetricTone.AMBER to MetricIcon.LIGHT

            entry.code in 32..47 || mode == LightModeEnum.RAINBOW || mode == LightModeEnum.AURORA ->
                MetricTone.CYAN to MetricIcon.COLOR

            else -> MetricTone.CYAN to MetricIcon.LIGHT
        }

        val formatted = formatDurationSeconds(entry.durationSeconds)
        val uptimePct = if (uptimeSeconds != null && uptimeSeconds > 0uL && entry.durationSeconds <= uptimeSeconds) {
            (entry.durationSeconds.toDouble() / uptimeSeconds.toDouble()) * 100.0
        } else {
            null
        }

        if (isEmitting && totalActiveSeconds != null && entry.durationSeconds <= totalActiveSeconds) {
            val activeShare = (entry.durationSeconds.toDouble() / totalActiveSeconds.toDouble()).toFloat().coerceIn(0f, 1f)
            val note = if (uptimePct != null) {
                String.format(Locale.US, "%.1f%% of active • %.1f%% uptime", activeShare * 100f, uptimePct)
            } else {
                String.format(Locale.US, "%.1f%% of active", activeShare * 100f)
            }
            return SpecificMetricItemUi(
                label = label,
                value = formatted,
                secondaryNote = note,
                progressRatio = activeShare,
                tone = tone,
                icon = icon,
            )
        }

        return buildDurationMetricItem(
            label = label,
            seconds = entry.durationSeconds,
            uptimeSeconds = uptimeSeconds,
            showDutyRatio = true,
            tone = tone,
            icon = icon,
        )
    }

    private fun buildDurationMetricItem(
        label: String,
        seconds: ULong,
        uptimeSeconds: ULong?,
        showDutyRatio: Boolean,
        tone: MetricTone,
        icon: MetricIcon,
    ): SpecificMetricItemUi {
        val formatted = formatDurationSeconds(seconds)
        val ratio = if (showDutyRatio && uptimeSeconds != null && uptimeSeconds > 0uL && seconds <= uptimeSeconds) {
            (seconds.toDouble() / uptimeSeconds.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }
        val note = ratio?.let {
            String.format(Locale.US, "%.1f%% of total uptime", it * 100f)
        }
        return SpecificMetricItemUi(
            label = label,
            value = formatted,
            secondaryNote = note,
            progressRatio = ratio,
            tone = tone,
            icon = icon,
        )
    }

    private fun isPureMetadataCodeWrapper(structure: CompactFieldStreamDocument.CfsNode.Structure): Boolean {
        if (structure.children.isEmpty()) return true
        return structure.children.all { child ->
            child is CompactFieldStreamDocument.CfsNode.Numeric &&
                (child.code == CfsNumeric.CODE.code ||
                    child.code == CfsNumeric.STATUS.code ||
                    child.code == CfsNumeric.FLAGS.code ||
                    child.code == CfsNumeric.INDEX.code)
        }
    }

    @OptIn(ExperimentalUnsignedTypes::class)
    private fun formatLeafNode(
        node: CompactFieldStreamDocument.CfsNode,
        parentConcept: CfsConcept?,
        uptimeSeconds: ULong?,
        hasPresenceSensor: Boolean,
    ): SpecificMetricItemUi? {
        return when (node) {
            is CompactFieldStreamDocument.CfsNode.Numeric -> {
                val vocab = node.vocabulary
                val label = resolveNumericLabel(parentConcept, vocab, node.code, hasPresenceSensor)
                val icon = resolveLeafIcon(parentConcept, vocab, hasPresenceSensor)
                formatNumericMetric(
                    label = label,
                    node = node,
                    vocab = vocab,
                    parentConcept = parentConcept,
                    uptimeSeconds = uptimeSeconds,
                    icon = icon,
                )
            }

            is CompactFieldStreamDocument.CfsNode.Layout -> {
                val vocab = node.vocabulary
                val label = resolveLayoutLabel(vocab, node.code)
                val formatted = formatLayoutValue(node, vocab)
                val icon = resolveLeafIcon(parentConcept, vocab, hasPresenceSensor)
                SpecificMetricItemUi(label = label, value = formatted, icon = icon)
            }

            is CompactFieldStreamDocument.CfsNode.Text -> {
                val label = when (parentConcept) {
                    CfsConcept.ERROR, CfsConcept.FAULT, CfsConcept.WARNING, CfsConcept.ALARM -> "Message"
                    CfsConcept.FIRMWARE -> "Firmware"
                    CfsConcept.SERIAL -> "Serial"
                    else -> "Note"
                }
                val tone = if (parentConcept in setOf(CfsConcept.ERROR, CfsConcept.FAULT, CfsConcept.ALARM)) {
                    MetricTone.CORAL
                } else {
                    MetricTone.DEFAULT
                }
                SpecificMetricItemUi(
                    label = label,
                    value = node.text,
                    tone = tone,
                    icon = resolveConceptIcon(parentConcept),
                )
            }

            is CompactFieldStreamDocument.CfsNode.Bytes -> {
                val preview = node.data.take(8).joinToString(" ") { b ->
                    String.format(Locale.US, "%02X", b.toInt() and 0xFF)
                }
                val suffix = if (node.data.size > 8) " … (${node.data.size} B)" else ""
                SpecificMetricItemUi(
                    label = "Binary Data",
                    value = "$preview$suffix",
                    icon = MetricIcon.HARDWARE,
                )
            }

            is CompactFieldStreamDocument.CfsNode.LogEntries -> {
                val summary = if (node.entries.isEmpty()) {
                    "None"
                } else {
                    "${node.entries.size} ${if (node.entries.size == 1) "entry" else "entries"}"
                }
                val tone = if (node.entries.isNotEmpty() &&
                    parentConcept in setOf(CfsConcept.ERROR, CfsConcept.FAULT, CfsConcept.ALARM)
                ) {
                    MetricTone.CORAL
                } else {
                    MetricTone.DEFAULT
                }
                SpecificMetricItemUi(
                    label = "Log Entries",
                    value = summary,
                    tone = tone,
                    icon = MetricIcon.ALERT,
                )
            }

            is CompactFieldStreamDocument.CfsNode.Structure -> null
        }
    }

    private fun formatNumericMetric(
        label: String,
        node: CompactFieldStreamDocument.CfsNode.Numeric,
        vocab: CfsNumeric?,
        parentConcept: CfsConcept?,
        uptimeSeconds: ULong?,
        icon: MetricIcon,
    ): SpecificMetricItemUi {
        val alertTone = when (parentConcept) {
            CfsConcept.ERROR, CfsConcept.FAULT, CfsConcept.ALARM -> MetricTone.CORAL
            CfsConcept.WARNING -> MetricTone.AMBER
            else -> MetricTone.DEFAULT
        }

        when (vocab) {
            CfsNumeric.DURATION_SECONDS -> {
                val seconds = node.asUnsigned() ?: 0uL
                val showDutyRatio = parentConcept in setOf(
                    CfsConcept.LIGHT,
                    CfsConcept.MODE,
                    CfsConcept.ACTIVE_TIME,
                    CfsConcept.IDLE_TIME,
                    CfsConcept.LED,
                )
                return buildDurationMetricItem(
                    label = label,
                    seconds = seconds,
                    uptimeSeconds = uptimeSeconds,
                    showDutyRatio = showDutyRatio,
                    tone = if (parentConcept == CfsConcept.LIGHT || parentConcept == CfsConcept.ACTIVE_TIME) {
                        MetricTone.CYAN
                    } else {
                        alertTone
                    },
                    icon = icon,
                )
            }

            CfsNumeric.DURATION_MILLISECONDS -> {
                val ms = node.asUnsigned() ?: 0uL
                val formatted = when {
                    ms >= 60_000uL -> formatDurationSeconds(ms / 1000uL)
                    ms >= 1_000uL -> String.format(Locale.US, "%.2f s", ms.toDouble() / 1000.0)
                    else -> "$ms ms"
                }
                return SpecificMetricItemUi(label = label, value = formatted, tone = alertTone, icon = icon)
            }

            CfsNumeric.DURATION_MICROSECONDS -> {
                val us = node.asUnsigned() ?: 0uL
                val formatted = if (us >= 1_000uL) {
                    String.format(Locale.US, "%.2f ms", us.toDouble() / 1000.0)
                } else {
                    "$us µs"
                }
                return SpecificMetricItemUi(label = label, value = formatted, tone = alertTone, icon = icon)
            }

            CfsNumeric.COUNTER -> {
                val count = node.asUnsigned() ?: 0uL
                val tone = when {
                    alertTone != MetricTone.DEFAULT && count > 0uL -> alertTone
                    parentConcept == CfsConcept.LIGHT || parentConcept == CfsConcept.SENSOR -> MetricTone.GREEN
                    else -> MetricTone.DEFAULT
                }
                return SpecificMetricItemUi(
                    label = label,
                    value = integerFormatter.format(count.toLong()),
                    tone = tone,
                    icon = icon,
                )
            }

            CfsNumeric.BOOL -> {
                val b = (node.asUnsigned() ?: 0uL) != 0uL
                return SpecificMetricItemUi(
                    label = label,
                    value = if (b) "Yes" else "No",
                    tone = if (b) MetricTone.GREEN else MetricTone.DEFAULT,
                    icon = icon,
                )
            }

            CfsNumeric.FRACTION_UNSIGNED_8,
            CfsNumeric.FRACTION_UNSIGNED_16,
            CfsNumeric.FRACTION_UNSIGNED_32 -> {
                val raw = node.asUnsigned() ?: 0uL
                val ratio = if (vocab.fractionDenominator > 0uL) {
                    (raw.toDouble() / vocab.fractionDenominator.toDouble()).toFloat().coerceIn(0f, 1f)
                } else {
                    null
                }
                val formatted = ratio?.let { String.format(Locale.US, "%.1f%%", it * 100f) } ?: raw.toString()
                return SpecificMetricItemUi(
                    label = label,
                    value = formatted,
                    progressRatio = ratio,
                    tone = MetricTone.CYAN,
                    icon = icon,
                )
            }

            CfsNumeric.TEMPERATURE_CENTI_KELVIN -> {
                val raw = node.asUnsigned()?.toLong() ?: 0L
                val celsius = (raw - 27315L) / 100.0
                return SpecificMetricItemUi(
                    label = label,
                    value = String.format(Locale.US, "%.1f °C", celsius),
                    tone = alertTone,
                    icon = icon,
                )
            }

            CfsNumeric.TEMPERATURE_DELTA_CENTI_KELVIN -> {
                val raw = node.asSigned() ?: 0L
                val deltaC = raw / 100.0
                return SpecificMetricItemUi(
                    label = label,
                    value = String.format(Locale.US, "%+.1f °C", deltaC),
                    tone = alertTone,
                    icon = icon,
                )
            }

            CfsNumeric.VOLTAGE_MILLIVOLTS -> {
                val mv = node.asSigned() ?: 0L
                val formatted = if (abs(mv) >= 1000L) {
                    String.format(Locale.US, "%.2f V", mv / 1000.0)
                } else {
                    "$mv mV"
                }
                return SpecificMetricItemUi(label = label, value = formatted, tone = alertTone, icon = icon)
            }

            CfsNumeric.CURRENT_MILLIAMPS -> {
                val ma = node.asSigned() ?: 0L
                val formatted = if (abs(ma) >= 1000L) {
                    String.format(Locale.US, "%.2f A", ma / 1000.0)
                } else {
                    "$ma mA"
                }
                return SpecificMetricItemUi(label = label, value = formatted, tone = alertTone, icon = icon)
            }

            CfsNumeric.POWER_MILLIWATTS -> {
                val mw = node.asSigned() ?: 0L
                val formatted = if (abs(mw) >= 1000L) {
                    String.format(Locale.US, "%.2f W", mw / 1000.0)
                } else {
                    "$mw mW"
                }
                return SpecificMetricItemUi(label = label, value = formatted, tone = alertTone, icon = icon)
            }

            CfsNumeric.ENERGY_MILLIWATT_HOURS -> {
                val mwh = node.asSigned() ?: 0L
                val formatted = if (abs(mwh) >= 1000L) {
                    String.format(Locale.US, "%.2f Wh", mwh / 1000.0)
                } else {
                    "$mwh mWh"
                }
                return SpecificMetricItemUi(label = label, value = formatted, tone = alertTone, icon = icon)
            }

            CfsNumeric.COLOR_TEMPERATURE_KELVIN -> {
                val k = node.asUnsigned() ?: 0uL
                return SpecificMetricItemUi(
                    label = label,
                    value = "${integerFormatter.format(k.toLong())} K",
                    tone = MetricTone.AMBER,
                    icon = icon,
                )
            }

            CfsNumeric.ILLUMINANCE_LUX -> {
                val lx = node.asUnsigned() ?: 0uL
                return SpecificMetricItemUi(
                    label = label,
                    value = "${integerFormatter.format(lx.toLong())} lx",
                    tone = MetricTone.AMBER,
                    icon = icon,
                )
            }

            CfsNumeric.BYTE_COUNT -> {
                val bytes = node.asUnsigned() ?: 0uL
                val formatted = when {
                    bytes >= 1_048_576uL -> String.format(Locale.US, "%.1f MB", bytes.toDouble() / 1_048_576.0)
                    bytes >= 1_024uL -> String.format(Locale.US, "%.1f KB", bytes.toDouble() / 1_024.0)
                    else -> "$bytes B"
                }
                return SpecificMetricItemUi(label = label, value = formatted, tone = alertTone, icon = icon)
            }

            CfsNumeric.CODE -> {
                val formatted = if (parentConcept == CfsConcept.MODE) {
                    node.asUnsigned()?.let { LightModeEnum.formatCode(it.toInt()) }
                        ?: formatGenericNumeric(node, vocab)
                } else {
                    formatGenericNumeric(node, vocab)
                }
                return SpecificMetricItemUi(label = label, value = formatted, tone = alertTone, icon = icon)
            }

            else -> {
                val formatted = formatGenericNumeric(node, vocab)
                return SpecificMetricItemUi(label = label, value = formatted, tone = alertTone, icon = icon)
            }
        }
    }

    private fun formatGenericNumeric(
        node: CompactFieldStreamDocument.CfsNode.Numeric,
        vocab: CfsNumeric?,
    ): String {
        if (vocab != null) {
            val unit = vocab.unitSymbol
            if (vocab.decimalPlaces > 0) {
                val divisor = Math.pow(10.0, vocab.decimalPlaces.toDouble())
                val number = if (vocab.isSigned) {
                    node.asSigned()?.let { it / divisor }
                } else {
                    node.asUnsigned()?.let { it.toDouble() / divisor }
                }
                if (number != null) {
                    val text = String.format(Locale.US, "%.${vocab.decimalPlaces}f", number)
                    return when {
                        unit == null -> text
                        unit == "°" -> "$text$unit"
                        else -> "$text $unit"
                    }
                }
            } else if (vocab.isSigned) {
                node.asSigned()?.let { v ->
                    return if (unit != null) "$v $unit" else v.toString()
                }
            } else {
                node.asUnsigned()?.let { v ->
                    return if (unit != null) "$v $unit" else v.toString()
                }
            }
        }
        node.asUnsigned()?.let { return it.toString() }
        node.asSigned()?.let { return it.toString() }
        return node.rawBytes.joinToString(" ") { b -> String.format(Locale.US, "%02X", b.toInt() and 0xFF) }
    }

    @OptIn(ExperimentalUnsignedTypes::class)
    private fun formatLayoutValue(
        node: CompactFieldStreamDocument.CfsNode.Layout,
        vocab: CfsNumeric?,
    ): String {
        when (vocab) {
            CfsNumeric.DATE_YMD -> {
                node.asUnsignedComponents()?.takeIf { it.size == 3 }?.let { c ->
                    return "%04d-%02d-%02d".format(Locale.US, c[0].toInt(), c[1].toInt(), c[2].toInt())
                }
            }

            CfsNumeric.RGB_888 -> {
                node.asUnsignedComponents()?.takeIf { it.size == 3 }?.let { c ->
                    return "#%02X%02X%02X".format(Locale.US, c[0].toInt() and 0xFF, c[1].toInt() and 0xFF, c[2].toInt() and 0xFF)
                }
            }

            CfsNumeric.RGBA_8888 -> {
                node.asUnsignedComponents()?.takeIf { it.size == 4 }?.let { c ->
                    return "rgba(${c[0]}, ${c[1]}, ${c[2]}, ${c[3]})"
                }
            }

            CfsNumeric.RANGE_MIN_MAX -> {
                node.asSignedComponents()?.takeIf { it.size == 2 }?.let { c ->
                    return "${c[0]} – ${c[1]}"
                }
            }

            else -> Unit
        }
        val suffix = vocab?.unitSymbol?.let { " $it" } ?: ""
        return if (vocab?.isSigned == true) {
            node.asSignedComponents()?.joinToString(", ", "[", "]")?.plus(suffix) ?: "[]"
        } else {
            node.asUnsignedComponents()?.joinToString(", ", "[", "]")?.plus(suffix) ?: "[]"
        }
    }

    private fun resolveNumericLabel(
        parentConcept: CfsConcept?,
        vocab: CfsNumeric?,
        rawCode: Int,
        hasPresenceSensor: Boolean,
    ): String {
        if (vocab == null) return "Metric #$rawCode"

        return when (vocab) {
            CfsNumeric.DURATION_SECONDS,
            CfsNumeric.DURATION_MILLISECONDS,
            CfsNumeric.DURATION_MICROSECONDS -> when (parentConcept) {
                CfsConcept.LIGHT, CfsConcept.ACTIVE_TIME, CfsConcept.LED -> "Active Time"
                CfsConcept.IDLE_TIME -> "Idle Time"
                CfsConcept.SESSION -> "Session Duration"
                else -> "Duration"
            }

            CfsNumeric.COUNTER -> when (parentConcept) {
                CfsConcept.LIGHT -> if (hasPresenceSensor) "Presence Triggers" else "Activations"
                CfsConcept.SENSOR, CfsConcept.OCCUPANCY, CfsConcept.PROXIMITY -> "Detections"
                CfsConcept.BUTTON, CfsConcept.SWITCH -> "Presses"
                CfsConcept.CYCLE -> "Cycles"
                CfsConcept.SESSION -> "Sessions"
                CfsConcept.RESET, CfsConcept.WATCHDOG -> "Resets"
                CfsConcept.ERROR, CfsConcept.FAULT, CfsConcept.WARNING, CfsConcept.ALARM -> "Events"
                CfsConcept.BOOT -> "Boots"
                else -> "Count"
            }

            CfsNumeric.FRACTION_UNSIGNED_8,
            CfsNumeric.FRACTION_UNSIGNED_16,
            CfsNumeric.FRACTION_UNSIGNED_32 -> when (parentConcept) {
                CfsConcept.LIGHT, CfsConcept.LED, CfsConcept.DIMMER -> "Brightness"
                CfsConcept.STATE_OF_CHARGE, CfsConcept.BATTERY -> "Charge Level"
                CfsConcept.STATE_OF_HEALTH, CfsConcept.HEALTH -> "Health"
                CfsConcept.EFFORT -> "Effort"
                else -> "Level"
            }

            CfsNumeric.TEMPERATURE_CENTI_KELVIN -> "Temperature"
            CfsNumeric.TEMPERATURE_DELTA_CENTI_KELVIN -> "Temp Delta"
            CfsNumeric.VOLTAGE_MILLIVOLTS, CfsNumeric.VOLTAGE_MICROVOLTS -> "Voltage"
            CfsNumeric.CURRENT_MILLIAMPS, CfsNumeric.CURRENT_MICROAMPS -> "Current"
            CfsNumeric.POWER_MILLIWATTS -> "Power"
            CfsNumeric.ENERGY_MILLIWATT_HOURS, CfsNumeric.ENERGY_MILLIJOULES -> "Energy"
            CfsNumeric.CHARGE_MILLIAMP_HOURS -> "Charge"
            CfsNumeric.COLOR_TEMPERATURE_KELVIN -> "Color Temp"
            CfsNumeric.ILLUMINANCE_LUX -> "Ambient Light"
            CfsNumeric.SIGNAL_STRENGTH_DECI_DBM -> "Signal Strength"
            CfsNumeric.SNR_DECI_DB -> "SNR"
            CfsNumeric.BYTE_COUNT -> "Size"
            CfsNumeric.BITRATE_BPS -> "Bitrate"
            CfsNumeric.BOOL -> "Enabled"
            else -> humanizeCamelCase(vocab.displayName)
        }
    }

    private fun resolveLayoutLabel(vocab: CfsNumeric?, rawCode: Int): String = when (vocab) {
        CfsNumeric.DATE_YMD -> "Date"
        CfsNumeric.DATE_TIME_YMD_SECONDS -> "Timestamp"
        CfsNumeric.RGB_888, CfsNumeric.RGBA_8888 -> "Color"
        CfsNumeric.RANGE_MIN_MAX -> "Range"
        CfsNumeric.GEO_LAT_LON_E7 -> "Coordinates"
        null -> "Layout #$rawCode"
        else -> humanizeCamelCase(vocab.displayName)
    }

    private fun formatConceptTitle(concept: CfsConcept?, conceptId: ULong?): String = when (concept) {
        CfsConcept.LIGHT -> "Light Activity"
        CfsConcept.LED -> "LED Output"
        CfsConcept.CPU -> "CPU"
        CfsConcept.BLE -> "BLE"
        CfsConcept.WIFI -> "Wi-Fi"
        CfsConcept.UART -> "UART"
        CfsConcept.CAN -> "CAN Bus"
        CfsConcept.I2C -> "I²C Bus"
        CfsConcept.SPI -> "SPI Bus"
        CfsConcept.IMU -> "IMU"
        CfsConcept.GNSS -> "GNSS"
        null -> if (conceptId != null) "Module #$conceptId" else "Custom Metrics"
        else -> humanizeCamelCase(concept.displayName)
    }

    private fun resolveConceptIcon(concept: CfsConcept?): MetricIcon = when (concept) {
        CfsConcept.LIGHT,
        CfsConcept.LED,
        CfsConcept.DRIVER,
        CfsConcept.DIMMER,
        CfsConcept.ILLUMINANCE -> MetricIcon.LIGHT

        CfsConcept.COLOR -> MetricIcon.COLOR

        CfsConcept.SENSOR,
        CfsConcept.OCCUPANCY,
        CfsConcept.PROXIMITY,
        CfsConcept.CONTACT,
        CfsConcept.VIBRATION,
        CfsConcept.IMU,
        CfsConcept.ACCELEROMETER,
        CfsConcept.GYROSCOPE,
        CfsConcept.MAGNETOMETER,
        CfsConcept.OPTICAL_FLOW,
        CfsConcept.ENCODER,
        CfsConcept.RANGE,
        CfsConcept.PULSE -> MetricIcon.SENSOR

        CfsConcept.POWER,
        CfsConcept.SUPPLY,
        CfsConcept.INVERTER,
        CfsConcept.GRID,
        CfsConcept.LOAD,
        CfsConcept.SHUNT,
        CfsConcept.SOLAR,
        CfsConcept.IMPEDANCE,
        CfsConcept.VOLTAGE_SPREAD -> MetricIcon.POWER

        CfsConcept.BATTERY,
        CfsConcept.CELL,
        CfsConcept.CELL_GROUP,
        CfsConcept.CHARGE,
        CfsConcept.CHARGER,
        CfsConcept.STATE_OF_CHARGE,
        CfsConcept.STATE_OF_HEALTH,
        CfsConcept.STATE_OF_FUNCTION -> MetricIcon.BATTERY

        CfsConcept.HEATER,
        CfsConcept.FAN,
        CfsConcept.COOLANT,
        CfsConcept.COMPRESSOR,
        CfsConcept.DEW_POINT -> MetricIcon.TEMPERATURE

        CfsConcept.MODE,
        CfsConcept.COMMAND,
        CfsConcept.SETPOINT,
        CfsConcept.SWITCH,
        CfsConcept.BUTTON,
        CfsConcept.RELAY,
        CfsConcept.CONTROLLER,
        CfsConcept.DAMPER,
        CfsConcept.VALVE,
        CfsConcept.PUMP,
        CfsConcept.MOTOR,
        CfsConcept.BRAKE,
        CfsConcept.STEERING,
        CfsConcept.ACCELERATOR,
        CfsConcept.CONFIG,
        CfsConcept.CALIBRATION,
        CfsConcept.LIMIT,
        CfsConcept.THRESHOLD,
        CfsConcept.ENABLED -> MetricIcon.CONTROL

        CfsConcept.ERROR,
        CfsConcept.FAULT,
        CfsConcept.WARNING,
        CfsConcept.ALARM,
        CfsConcept.DIAGNOSTIC,
        CfsConcept.HEALTH,
        CfsConcept.LEAK,
        CfsConcept.WATCHDOG -> MetricIcon.ALERT

        CfsConcept.HUMIDITY,
        CfsConcept.BAROMETER,
        CfsConcept.ABSOLUTE_PRESSURE,
        CfsConcept.DIFFERENTIAL_PRESSURE,
        CfsConcept.AIR_QUALITY,
        CfsConcept.GAS,
        CfsConcept.CARBON_DIOXIDE,
        CfsConcept.CARBON_MONOXIDE,
        CfsConcept.VOLATILE_ORGANIC_COMPOUNDS,
        CfsConcept.PARTICULATE_MATTER,
        CfsConcept.WIND,
        CfsConcept.AIRSPEED,
        CfsConcept.FLOW,
        CfsConcept.LIQUID_LEVEL,
        CfsConcept.SOUND,
        CfsConcept.DUCT,
        CfsConcept.FILTER,
        CfsConcept.OPENING,
        CfsConcept.DOOR,
        CfsConcept.WINDOW,
        CfsConcept.LOCK -> MetricIcon.ENVIRONMENT

        CfsConcept.RADIO,
        CfsConcept.BLE,
        CfsConcept.WIFI,
        CfsConcept.UART,
        CfsConcept.CAN,
        CfsConcept.I2C,
        CfsConcept.SPI,
        CfsConcept.BUS,
        CfsConcept.LINK,
        CfsConcept.OPTICAL,
        CfsConcept.PACKET,
        CfsConcept.GNSS -> MetricIcon.COMMS

        CfsConcept.HARDWARE,
        CfsConcept.DEVICE,
        CfsConcept.CPU,
        CfsConcept.MEMORY,
        CfsConcept.STORAGE,
        CfsConcept.FIRMWARE,
        CfsConcept.SERIAL,
        CfsConcept.VERSION,
        CfsConcept.ID,
        CfsConcept.INSTALLATION,
        CfsConcept.MODULE,
        CfsConcept.CHANNEL,
        CfsConcept.ZONE,
        CfsConcept.ANCHOR -> MetricIcon.HARDWARE

        CfsConcept.BOOT,
        CfsConcept.RESET -> MetricIcon.BOOTS

        CfsConcept.UPTIME,
        CfsConcept.ACTIVE_TIME,
        CfsConcept.IDLE_TIME,
        CfsConcept.SESSION,
        CfsConcept.ODOMETER -> MetricIcon.UPTIME

        CfsConcept.START,
        CfsConcept.END,
        CfsConcept.TIMESTAMP -> MetricIcon.CALENDAR

        else -> MetricIcon.COUNTER
    }

    private fun resolveLeafIcon(
        parentConcept: CfsConcept?,
        vocab: CfsNumeric?,
        hasPresenceSensor: Boolean,
    ): MetricIcon {
        val isBatteryConcept = parentConcept in setOf(
            CfsConcept.BATTERY,
            CfsConcept.CELL,
            CfsConcept.CELL_GROUP,
            CfsConcept.CHARGE,
            CfsConcept.CHARGER,
            CfsConcept.STATE_OF_CHARGE,
            CfsConcept.STATE_OF_HEALTH,
            CfsConcept.STATE_OF_FUNCTION,
        )
        val isAlertConcept = parentConcept in setOf(
            CfsConcept.ERROR,
            CfsConcept.FAULT,
            CfsConcept.WARNING,
            CfsConcept.ALARM,
        )

        return when (vocab) {
            CfsNumeric.DURATION_SECONDS,
            CfsNumeric.DURATION_MILLISECONDS,
            CfsNumeric.DURATION_MICROSECONDS -> MetricIcon.UPTIME

            CfsNumeric.DATE_YMD,
            CfsNumeric.DATE_TIME_YMD_SECONDS,
            CfsNumeric.UNIX_TIMESTAMP_SECONDS,
            CfsNumeric.UNIX_TIMESTAMP_MILLISECONDS -> MetricIcon.CALENDAR

            CfsNumeric.COUNTER -> when {
                isAlertConcept -> MetricIcon.ALERT
                parentConcept in setOf(CfsConcept.BOOT, CfsConcept.RESET, CfsConcept.WATCHDOG) -> MetricIcon.BOOTS
                (parentConcept == CfsConcept.LIGHT && hasPresenceSensor) ||
                    parentConcept in setOf(CfsConcept.SENSOR, CfsConcept.OCCUPANCY, CfsConcept.PROXIMITY) -> MetricIcon.SENSOR
                parentConcept in setOf(CfsConcept.BUTTON, CfsConcept.SWITCH) -> MetricIcon.CONTROL
                else -> MetricIcon.COUNTER
            }

            CfsNumeric.FRACTION_UNSIGNED_8,
            CfsNumeric.FRACTION_UNSIGNED_16,
            CfsNumeric.FRACTION_UNSIGNED_32,
            CfsNumeric.FRACTION_SIGNED_8,
            CfsNumeric.FRACTION_SIGNED_16,
            CfsNumeric.FRACTION_SIGNED_32 -> when {
                parentConcept in setOf(CfsConcept.LIGHT, CfsConcept.LED, CfsConcept.DIMMER) -> MetricIcon.LIGHT
                isBatteryConcept -> MetricIcon.BATTERY
                parentConcept == CfsConcept.HEALTH -> MetricIcon.ALERT
                else -> resolveConceptIcon(parentConcept)
            }

            CfsNumeric.TEMPERATURE_CENTI_KELVIN,
            CfsNumeric.TEMPERATURE_DELTA_CENTI_KELVIN -> MetricIcon.TEMPERATURE

            CfsNumeric.COLOR_TEMPERATURE_KELVIN,
            CfsNumeric.RGB_888,
            CfsNumeric.RGBA_8888 -> MetricIcon.COLOR

            CfsNumeric.ILLUMINANCE_LUX,
            CfsNumeric.IRRADIANCE_MILLIWATTS_PER_SQUARE_METER -> MetricIcon.LIGHT

            CfsNumeric.CHARGE_MILLIAMP_HOURS -> MetricIcon.BATTERY

            CfsNumeric.VOLTAGE_MILLIVOLTS,
            CfsNumeric.VOLTAGE_MICROVOLTS,
            CfsNumeric.CURRENT_MILLIAMPS,
            CfsNumeric.CURRENT_MICROAMPS,
            CfsNumeric.POWER_MILLIWATTS,
            CfsNumeric.ENERGY_MILLIWATT_HOURS,
            CfsNumeric.ENERGY_MILLIJOULES,
            CfsNumeric.RESISTANCE_MILLIOHMS,
            CfsNumeric.RESISTANCE_MICROOHMS,
            CfsNumeric.CAPACITANCE_MICROFARADS -> if (isBatteryConcept) MetricIcon.BATTERY else MetricIcon.POWER

            CfsNumeric.SIGNAL_STRENGTH_DECI_DBM,
            CfsNumeric.SNR_DECI_DB,
            CfsNumeric.BITRATE_BPS -> MetricIcon.COMMS

            CfsNumeric.BYTE_COUNT -> MetricIcon.HARDWARE

            CfsNumeric.PRESSURE_PASCALS,
            CfsNumeric.VOLUME_MILLILITERS,
            CfsNumeric.FLOW_MILLILITERS_PER_MINUTE,
            CfsNumeric.FLOW_LITERS_PER_MINUTE,
            CfsNumeric.FLOW_CUBIC_METERS_PER_HOUR,
            CfsNumeric.MASS_FLOW_MILLIGRAMS_PER_SECOND,
            CfsNumeric.CONCENTRATION_PPM,
            CfsNumeric.CONCENTRATION_PPB,
            CfsNumeric.CONCENTRATION_MICROGRAMS_PER_CUBIC_METER,
            CfsNumeric.ACIDITY_MILLI_PH,
            CfsNumeric.CONDUCTIVITY_MICRO_SIEMENS_PER_CM,
            CfsNumeric.SOUND_LEVEL_DECI_DECIBELS -> MetricIcon.ENVIRONMENT

            CfsNumeric.BOOL -> if (isAlertConcept) MetricIcon.ALERT else MetricIcon.CONTROL

            else -> resolveConceptIcon(parentConcept)
        }
    }

    private fun humanizeCamelCase(raw: String): String {
        if (raw.isEmpty()) return raw
        val sb = StringBuilder(raw.length + 4)
        for (i in raw.indices) {
            val ch = raw[i]
            if (i > 0 && ch.isUpperCase() && raw[i - 1].isLowerCase()) {
                sb.append(' ')
            }
            sb.append(ch)
        }
        return sb.toString()
    }
}
