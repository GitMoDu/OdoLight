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
import com.dogecoding.odolight.protocol.LightModeEnum
import com.dogecoding.odolight.protocol.OdoLightCfsReportEncoder
import com.dogecoding.odolight.protocol.PlaceContextEnum
import com.dogecoding.odolight.protocol.SensorFlag
import java.util.Base64

/**
 * Ships a single generic local-only Demo Lamp so the app is immediately explorable out of the
 * box, plus a wire-exact simulated optical scan generator so users can test lamp discovery,
 * report decoding, multi-mode light odometry, icon selection, and cloud sync without hardware.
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
            hardwareSummary = "Sample multi-mode OdoLight installation",
            notes = "Local-only demo lamp showcasing multi-mode light odometry. Scan a real OdoLight lamp or use Simulate Scan to add lamps to your fleet.",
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
        // 7d 0h (604,800 s) total uptime split cleanly across non-emitting and emitting modes
        // so Active Time (25.0% = 1d 18h) is synthesized automatically without extra wire bytes.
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
            modeDurations = listOf(
                LightModeEnum.OFF to 423_360uL,          // 70.0%
                LightModeEnum.STANDBY to 30_240uL,       //  5.0%
                LightModeEnum.WHITE to 60_480uL,         // 10.0%
                LightModeEnum.COLOR_DIM to 48_384uL,     //  8.0%
                LightModeEnum.COLOR_BRIGHT to 18_144uL,  //  3.0%
                LightModeEnum.FIREPLACE to 24_192uL,     //  4.0%
            ),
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
        val ambientSeconds = (64_800L + seq * 900L).toULong()
        val warmWhiteSeconds = (32_400L + seq * 450L).toULong()
        val gradientSeconds = (18_000L + seq * 300L).toULong()
        val sunsetSeconds = (10_800L + seq * 150L).toULong()
        val standbySeconds = (28_800L + seq * 300L).toULong()
        val offSeconds = upTimeSeconds - (
            ambientSeconds + warmWhiteSeconds + gradientSeconds + sunsetSeconds + standbySeconds
        )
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
            modeDurations = listOf(
                LightModeEnum.OFF to offSeconds,
                LightModeEnum.STANDBY to standbySeconds,
                LightModeEnum.AMBIENT to ambientSeconds,
                LightModeEnum.WARM_WHITE to warmWhiteSeconds,
                LightModeEnum.GRADIENT to gradientSeconds,
                LightModeEnum.SUNSET to sunsetSeconds,
            ),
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
