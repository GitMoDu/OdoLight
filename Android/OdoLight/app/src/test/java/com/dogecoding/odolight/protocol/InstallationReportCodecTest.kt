package com.dogecoding.odolight.protocol

import com.dogecoding.android_embedded.inertia.components.date_time.TextDate
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.OpticalProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallationReportCodecTest {

    @Test
    fun cfsDocumentInstallationReportRoundTrip() {
        val payload = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0xDE000001L,
            installationName = "Living Room Lamp",
            bootCounter = 42uL,
            upTimeSeconds = 86_400uL,
            startDate = TextDate(2026, 11, 1),
            fixture = LampFixtureEnum.LED_STRIP_OR_TAPE,
            layout = LampLayoutEnum.SINGLE,
            placeContext = PlaceContextEnum.LIVING_ROOM,
            activeSeconds = 12_000uL,
            presenceCount = 35uL,
        )

        val directReport = CapturedInstallationReport.fromPayloadBytes(payload)
        assertTrue(directReport.isValidPacket)
        assertEquals(InstallationReportMetadata.DEFAULT_DOCUMENT_ID, directReport.metadata?.documentId)
        assertEquals(0xDE000001L, directReport.metadata?.installationId)

        val packet = CapturedOpticalPacket(
            payloadBytes = payload,
            rawFrameBytes = OpticalProtocol.encodeFrameBytes(payload),
            linkCrcValid = true,
            capturedAtEpochMs = 1_700_000_000_000L,
        )

        val report = CapturedInstallationReport.fromOpticalPacket(packet)
        assertTrue(report.isValidPacket)
        assertTrue(report.hasRecord)
        assertNotNull(report.cfsDocument)
        assertEquals(InstallationReportMetadata.DEFAULT_DOCUMENT_ID, report.metadata?.documentId)
        assertEquals(0xDE000001L, report.metadata?.installationId)
        assertEquals("Living Room Lamp", report.metadata?.installationName)
        assertEquals(LampFixtureEnum.LED_STRIP_OR_TAPE, report.metadata?.fixture)
        assertEquals(LampLayoutEnum.SINGLE, report.metadata?.layout)
        assertEquals(PlaceContextEnum.LIVING_ROOM, report.metadata?.placeContext)
        assertEquals(42uL, report.base?.bootCounter)
        assertEquals(86_400uL, report.base?.upTimeSeconds)
        assertEquals(2026, report.base?.startDate?.year)

        val decodedMetrics = InstallationReportCodec.decode(payload)
        assertTrue(decodedMetrics is DecodedInstallationMetrics.CfsDocumentMetrics)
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
