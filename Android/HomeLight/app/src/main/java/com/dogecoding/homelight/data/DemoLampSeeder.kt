package com.dogecoding.homelight.data

import com.dogecoding.android_embedded.inertia.components.core.checksum.Fletcher32
import com.dogecoding.android_embedded.inertia.components.odometry.OdometryBase
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.OpticalOutputProtocol
import com.dogecoding.android_embedded.inertia.components.optical_output.vision.BlobLayoutPreset
import com.dogecoding.android_embedded.inertia.components.storage.versioned_record.VersionedRecordHeader
import com.dogecoding.homelight.data.db.LampEntity
import com.dogecoding.homelight.data.db.OdometryCaptureEntity
import com.dogecoding.homelight.protocol.CapturedOdometryDump
import com.dogecoding.homelight.protocol.DecodedInstallationMetrics
import com.dogecoding.homelight.protocol.HomeLightOpticalReportBuilder
import com.dogecoding.homelight.protocol.InstallationOdometryCodec
import com.dogecoding.homelight.protocol.LampType
import com.dogecoding.homelight.protocol.OpticalRecordFormats
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
     * Generates a wire-exact Layer 1 + Layer 2 simulated optical odometry packet (with valid
     * Fletcher-32 record checksum and Fletcher-16 optical link CRC) and decodes it through the
     * real [CapturedOdometryDump.fromOpticalPacket] parser.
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

        val recordBytes = buildHallLampVersionedRecord(
            year = 2026,
            month = 10,
            day = 31,
            bootCounter = bootCounter,
            upTimeSeconds = upTimeSeconds,
            activeSeconds = activeSeconds,
            presenceDetectionCount = presenceCount,
        )

        val payloadBytes = HomeLightOpticalReportBuilder.buildPayload(
            installationId = SIMULATED_INSTALLATION_ID,
            installationName = "Simulated Lamp",
            recordFormat = OpticalRecordFormats.HALL_LAMP_V1,
            errorCode = 0,
            errorLog = "",
            recordBytes = recordBytes,
        )
        val rawFrameBytes = OpticalOutputProtocol.encodeFrameBytes(payloadBytes)
        val packet = CapturedOpticalPacket(
            payloadBytes = payloadBytes,
            rawFrameBytes = rawFrameBytes,
            linkCrcValid = true,
            capturedAtEpochMs = nowEpochMs,
        )
        return CapturedOdometryDump.fromOpticalPacket(packet)
    }

    private fun buildHallLampVersionedRecord(
        year: Int,
        month: Int,
        day: Int,
        bootCounter: ULong,
        upTimeSeconds: ULong,
        activeSeconds: ULong,
        presenceDetectionCount: ULong,
    ): ByteArray {
        val installationPayload = InstallationOdometryCodec.encode(
            DecodedInstallationMetrics.HallLampMetrics(activeSeconds, presenceDetectionCount),
        )
        val dataSize = OdometryBase.PACKED_BYTE_SIZE + installationPayload.size
        val totalSize = VersionedRecordHeader.BYTE_SIZE + dataSize
        val buffer = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(0)
        buffer.putShort(1)
        buffer.putShort(dataSize.toShort())
        buffer.putShort(year.toShort())
        buffer.put(month.toByte())
        buffer.put(day.toByte())
        buffer.putLong(bootCounter.toLong())
        buffer.putLong(upTimeSeconds.toLong())
        buffer.put(installationPayload)
        val bytes = buffer.array()
        val checksum = Fletcher32.compute(bytes, offset = 4, length = bytes.size - 4)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(0, checksum.toInt())
        return bytes
    }
}
