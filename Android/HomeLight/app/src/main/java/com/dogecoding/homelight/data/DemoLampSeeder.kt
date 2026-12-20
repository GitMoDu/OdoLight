package com.dogecoding.homelight.data

import com.dogecoding.android_embedded.inertia.components.date_time.TextDate
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.OpticalProtocol
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.vision.BlobLayoutPreset
import com.dogecoding.homelight.data.db.LampEntity
import com.dogecoding.homelight.data.db.OdometryCaptureEntity
import com.dogecoding.homelight.protocol.CapturedOdometryDump
import com.dogecoding.homelight.protocol.DecodedInstallationMetrics
import com.dogecoding.homelight.protocol.HomeLightCfsOdometryEncoder
import com.dogecoding.homelight.protocol.InstallationOdometryCodec
import com.dogecoding.homelight.protocol.LampType
import java.util.Base64

/**
 * Ships a single generic local-only Demo Lamp so the app is immediately explorable out of the
 * box, plus a wire-exact simulated optical scan generator so users can test lamp discovery,
 * odometry decoding, icon selection, and cloud sync without physical hardware.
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
            lampType = LampType.CUSTOM.name,
            hardwareSummary = "Sample HomeLight optical odometry installation",
            notes = "Local-only demo lamp. Scan a real HomeLight lamp or use Simulate Scan to add lamps to your fleet.",
            preferredBlobLayout = BlobLayoutPreset.HORIZONTAL_STRIP.name,
            iconRef = BUNDLED_DEMO_LAMP,
            accentColorHex = LampType.CUSTOM.defaultAccentHex,
            isShippedDemo = true,
            createdAtEpochMs = nowEpochMs - 1_000L,
            updatedAtEpochMs = nowEpochMs - 1_000L,
            isDeleted = false,
        ),
    )

    fun createDemoCaptures(nowEpochMs: Long): List<OdometryCaptureEntity> {
        val samplePayload = InstallationOdometryCodec.encode(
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
     * Generates an auto-descriptive CompactFieldStream (CFS) simulated optical odometry packet over
     * SmokeSignals optical transport and decodes it through [CapturedOdometryDump.fromOpticalPacket].
     */
    fun createSimulatedScanDump(
        nowEpochMs: Long = System.currentTimeMillis(),
        scanSequence: Int = 1,
    ): CapturedOdometryDump {
        val seq = scanSequence.coerceAtLeast(1)
        val bootCounter = (10 + seq).toULong()
        val upTimeSeconds = (86_400L * 7L + seq * 3_600L).toULong()
        val activeSeconds = (14_400L + seq * 900L).toULong()
        val presenceCount = (120L + seq * 7L).toULong()

        val payloadBytes = HomeLightCfsOdometryEncoder.encodeCfsOdometry(
            installationId = SIMULATED_INSTALLATION_ID,
            installationName = "Simulated Lamp",
            bootCounter = bootCounter,
            upTimeSeconds = upTimeSeconds,
            startDate = TextDate(2026, 10, 31),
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
        return CapturedOdometryDump.fromOpticalPacket(packet)
    }
}
