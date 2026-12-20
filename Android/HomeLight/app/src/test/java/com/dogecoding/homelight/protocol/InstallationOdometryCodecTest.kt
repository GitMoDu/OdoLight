package com.dogecoding.homelight.protocol

import com.dogecoding.android_embedded.inertia.components.date_time.TextDate
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.OpticalProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallationOdometryCodecTest {

    @Test
    fun cfsDocumentOdometryRoundTrip() {
        val payload = HomeLightCfsOdometryEncoder.encodeCfsOdometry(
            installationId = 0xDE000001L,
            installationName = "Living Room Lamp",
            bootCounter = 42uL,
            upTimeSeconds = 86_400uL,
            startDate = TextDate(2026, 11, 1),
            activeSeconds = 12_000uL,
            presenceCount = 35uL,
        )

        val packet = CapturedOpticalPacket(
            payloadBytes = payload,
            rawFrameBytes = OpticalProtocol.encodeFrameBytes(payload),
            linkCrcValid = true,
            capturedAtEpochMs = 1_700_000_000_000L,
        )

        val dump = CapturedOdometryDump.fromOpticalPacket(packet)
        assertTrue(dump.isValidPacket)
        assertTrue(dump.hasRecord)
        assertNotNull(dump.cfsDocument)
        assertEquals(0xDE000001L, dump.metadata?.installationId)
        assertEquals("Living Room Lamp", dump.metadata?.installationName)
        assertEquals(42uL, dump.base?.bootCounter)
        assertEquals(86_400uL, dump.base?.upTimeSeconds)
        assertEquals(2026, dump.base?.startDate?.year)

        val decodedMetrics = InstallationOdometryCodec.decode(0, payload)
        assertTrue(decodedMetrics is DecodedInstallationMetrics.CfsDocumentMetrics)
    }

    @Test
    fun hallLampFormatV1MetricsRoundTrip() {
        val original = DecodedInstallationMetrics.HallLampMetrics(
            activeSeconds = 123_456uL,
            presenceDetectionCount = 789uL,
        )
        val encoded = InstallationOdometryCodec.encode(original)
        assertEquals(DecodedInstallationMetrics.HallLampMetrics.BYTE_SIZE, encoded.size)

        val decoded = InstallationOdometryCodec.decode(OpticalRecordFormats.HALL_LAMP_V1, encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun formatDurationSecondsFormatsRangesCleanly() {
        assertEquals("0s", formatDurationSeconds(0uL))
        assertEquals("45s", formatDurationSeconds(45uL))
        assertEquals("2m 5s", formatDurationSeconds(125uL))
        assertEquals("1h 1m", formatDurationSeconds(3_660uL))
        assertEquals("2d 3h 4m", formatDurationSeconds(2uL * 86_400uL + 3uL * 3_600uL + 4uL * 60uL))
    }
}
