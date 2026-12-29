package com.dogecoding.odolight.data

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.documents.CfsErrorReport
import com.dogecoding.android_embedded.inertia.components.date_time.TextDate
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.OpticalProtocol
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.vision.BlobLayoutPreset
import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.data.db.OdometryCaptureEntity
import com.dogecoding.odolight.protocol.CapturedInstallationReport
import com.dogecoding.odolight.protocol.ColorCapabilityEnum
import com.dogecoding.odolight.protocol.ControlFlag
import com.dogecoding.odolight.protocol.InstallationRecordFormats
import com.dogecoding.odolight.protocol.LampFixtureEnum
import com.dogecoding.odolight.protocol.LampLayoutEnum
import com.dogecoding.odolight.protocol.LampType
import com.dogecoding.odolight.protocol.OdoLightCfsReportEncoder
import com.dogecoding.odolight.protocol.PlaceContextEnum
import com.dogecoding.odolight.protocol.SensorFlag
import java.util.Base64

/**
 * Ships a single generic local-only Demo Lamp so the app is immediately explorable out of the
 * box, plus a wire-exact simulated optical scan generator so users can test lamp discovery,
 * report decoding, icon selection, and cloud sync without physical hardware.
 */
object DemoLampSeeder {
    const val DEMO_LAMP_ID = "demo-lamp"

    /** Deterministic synthetic InstallationId emitted by the "Simulate Scan" feature. */
    const val SIMULATED_INSTALLATION_ID = 0xDE000001L

    fun createDemoLamps(nowEpochMs: Long): List<LampEntity> = listOf(
        LampEntity(
            id = DEMO_LAMP_ID,
            name = "Demo Lamp",
            location = "Showcase",
            lampType = LampType.GENERIC_LAMP.name,
            fixtureName = LampFixtureEnum.LED_STRIP.name,
            layoutName = LampLayoutEnum.SINGLE.name,
            placeContextName = PlaceContextEnum.LIVING_ROOM.name,
            hardwareSummary = "Sample OdoLight installation",
            notes = "Local-only demo lamp. Scan a real OdoLight lamp or use Simulate Scan to add lamps to your fleet.",
            preferredBlobLayout = BlobLayoutPreset.HORIZONTAL_STRIP.name,
            iconRef = null,
            accentColorHex = LampType.GENERIC_LAMP.defaultAccentHex,
            isShippedDemo = true,
            createdAtEpochMs = nowEpochMs - 1_000L,
            updatedAtEpochMs = nowEpochMs - 1_000L,
            isDeleted = false,
        ),
    )

    fun createDemoCaptures(nowEpochMs: Long): List<OdometryCaptureEntity> {
        val samplePayload = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = SIMULATED_INSTALLATION_ID,
            installationName = "Demo Lamp",
            firmwareVersion = CfsErrorReport.FirmwareVersion(1uL, 0uL, 0uL),
            bootCounter = 12uL,
            upTimeSeconds = 604_800uL,
            startDate = TextDate(2026, 10, 31),
            fixture = LampFixtureEnum.LED_STRIP,
            dimmable = true,
            multiEmitter = true,
            placeContext = PlaceContextEnum.LIVING_ROOM,
            layout = LampLayoutEnum.SINGLE,
            colorCapability = ColorCapabilityEnum.RGBW,
            controlFlags = ControlFlag.toMask(ControlFlag.MANUAL, ControlFlag.AUTOMATIC),
            sensorFlags = SensorFlag.toMask(SensorFlag.MOTION),
            activeSeconds = 118_440uL,
            presenceCount = 148uL,
        )
        val encoder = Base64.getEncoder()
        return listOf(
            OdometryCaptureEntity(
                id = "demo-capture-1",
                lampId = DEMO_LAMP_ID,
                capturedAtEpochMs = nowEpochMs - 86_400_000L,
                recordVersion = 1,
                recordFormat = InstallationRecordFormats.CFS_DOCUMENT_V1,
                startDateIso = "2026-10-31",
                bootCounter = 12L,
                upTimeSeconds = 604_800L,
                installationPayloadBase64 = encoder.encodeToString(samplePayload),
                rawFrameBase64 = "",
                linkCrcValid = true,
                recordChecksumValid = true,
                isDemo = true,
                syncedToCloud = false,
            ),
        )
    }

    /**
     * Generates an auto-descriptive CompactFieldStream (CFS) simulated optical installation report over
     * SmokeSignals optical transport and decodes it through [CapturedInstallationReport.fromOpticalPacket].
     */
    fun createSimulatedScanDump(
        nowEpochMs: Long = System.currentTimeMillis(),
        scanSequence: Int = 1,
    ): CapturedInstallationReport {
        val seq = scanSequence.coerceAtLeast(1)
        val bootCounter = (10 + seq).toULong()
        val upTimeSeconds = (86_400L * 7L + seq * 3_600L).toULong()
        val activeSeconds = (14_400L + seq * 900L).toULong()
        val presenceCount = (120L + seq * 7L).toULong()

        val payloadBytes = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = SIMULATED_INSTALLATION_ID,
            installationName = "Simulated Lamp",
            firmwareVersion = CfsErrorReport.FirmwareVersion(1uL, 0uL, 0uL),
            bootCounter = bootCounter,
            upTimeSeconds = upTimeSeconds,
            startDate = TextDate(2026, 10, 31),
            fixture = LampFixtureEnum.BACKLIGHT,
            dimmable = true,
            multiEmitter = true,
            placeContext = PlaceContextEnum.MEDIA_ROOM,
            layout = LampLayoutEnum.L_SHAPE,
            colorCapability = ColorCapabilityEnum.RGBW,
            controlFlags = ControlFlag.toMask(ControlFlag.MANUAL, ControlFlag.AUTOMATIC),
            sensorFlags = SensorFlag.toMask(SensorFlag.PRESENCE),
            activeSeconds = activeSeconds,
            presenceCount = presenceCount,
        )

        val rawFrameBytes = OpticalProtocol.encodeFrameBytes(payloadBytes)
        val packet = CapturedOpticalPacket(
            payloadBytes = payloadBytes,
            rawFrameBytes = rawFrameBytes,
            linkCrcValid = true,
            capturedAtEpochMs = nowEpochMs,
        )
        return CapturedInstallationReport.fromOpticalPacket(packet)
    }
}
