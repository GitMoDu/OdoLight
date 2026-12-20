package com.dogecoding.homelight.data

import com.dogecoding.android_embedded.inertia.components.date_time.TextDate
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.OpticalProtocol
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.vision.BlobLayoutPreset
import com.dogecoding.homelight.data.db.LampEntity
import com.dogecoding.homelight.data.db.OdometryCaptureEntity
import com.dogecoding.homelight.protocol.AutoSensorEnum
import com.dogecoding.homelight.protocol.CapturedInstallationReport
import com.dogecoding.homelight.protocol.ColorCapabilityEnum
import com.dogecoding.homelight.protocol.ControlModeEnum
import com.dogecoding.homelight.protocol.DecodedInstallationMetrics
import com.dogecoding.homelight.protocol.HomeLightCfsReportEncoder
import com.dogecoding.homelight.protocol.InstallationReportCodec
import com.dogecoding.homelight.protocol.LampFixtureEnum
import com.dogecoding.homelight.protocol.LampLayoutEnum
import com.dogecoding.homelight.protocol.LampType
import com.dogecoding.homelight.protocol.PlaceContextEnum
import com.dogecoding.homelight.protocol.PowerLifecycleEnum
import java.util.Base64

/**
 * Ships a single generic local-only Demo Lamp so the app is immediately explorable out of the
 * box, plus a wire-exact simulated optical scan generator so users can test lamp discovery,
 * report decoding, icon selection, and cloud sync without physical hardware.
 */
object DemoLampSeeder {
    const val DEMO_LAMP_ID = "demo-lamp"
    const val BUNDLED_DEMO_LAMP = "${LampEntity.BUNDLED_PREFIX}demo_lamp"

    /** Deterministic synthetic InstallationId emitted by the "Simulate Scan" feature. */
    const val SIMULATED_INSTALLATION_ID = 0xDE000001L

    fun createDemoLamps(nowEpochMs: Long): List<LampEntity> = listOf(
        LampEntity(
            id = DEMO_LAMP_ID,
            name = "Demo Lamp",
            location = "Showcase",
            lampType = LampType.GENERIC_LAMP.name,
            fixtureName = LampFixtureEnum.SHELF_STRIP_LIGHT.name,
            layoutName = LampLayoutEnum.SINGLE.name,
            placeContextName = PlaceContextEnum.LIVING_ROOM.name,
            hardwareSummary = "Sample HomeLight optical installation",
            notes = "Local-only demo lamp. Scan a real HomeLight lamp or use Simulate Scan to add lamps to your fleet.",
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
        val samplePayload = InstallationReportCodec.encode(
            DecodedInstallationMetrics.BaseLampMetrics(
                onSeconds = 118_440uL,
                offSeconds = 486_360uL,
            ),
        )
        val encoder = Base64.getEncoder()
        return listOf(
            OdometryCaptureEntity(
                id = "demo-capture-1",
                lampId = DEMO_LAMP_ID,
                capturedAtEpochMs = nowEpochMs - 86_400_000L,
                recordVersion = 1,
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

        val payloadBytes = HomeLightCfsReportEncoder.encodeCfsReport(
            installationId = SIMULATED_INSTALLATION_ID,
            installationName = "Simulated Lamp",
            bootCounter = bootCounter,
            upTimeSeconds = upTimeSeconds,
            startDate = TextDate(2026, 10, 31),
            fixture = LampFixtureEnum.COVE_LIGHT,
            layout = LampLayoutEnum.DUAL_CORNER_L,
            placeContext = PlaceContextEnum.LOUNGE_OR_MEDIA_ROOM,
            colorCapability = ColorCapabilityEnum.RGBW,
            powerLifecycle = PowerLifecycleEnum.ALWAYS_POWERED,
            controlMode = ControlModeEnum.MANUAL_AND_AUTOMATIC,
            autoSensor = AutoSensorEnum.RADAR_PRESENCE,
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
