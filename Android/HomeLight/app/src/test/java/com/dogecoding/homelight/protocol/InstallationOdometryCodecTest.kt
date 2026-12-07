package com.dogecoding.homelight.protocol

import com.dogecoding.android_embedded.inertia.components.core.checksum.Fletcher32
import com.dogecoding.android_embedded.inertia.components.date_time.TextDate
import com.dogecoding.android_embedded.inertia.components.odometry.OdometryBase
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.optical_output.protocol.OpticalOutputProtocol
import com.dogecoding.android_embedded.inertia.components.storage.versioned_record.VersionedRecordHeader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class InstallationOdometryCodecTest {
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
    fun unknownRecordFormatAlwaysRemainsOpaqueEvenWhenPayloadSizeMatchesKnownSchema() {
        val hallEncoded = InstallationOdometryCodec.encode(
            DecodedInstallationMetrics.HallLampMetrics(
                activeSeconds = 123_456uL,
                presenceDetectionCount = 789uL,
            ),
        )
        val couchEncoded = InstallationOdometryCodec.encode(
            DecodedInstallationMetrics.CouchLightMetrics(
                buttonPressCount = 42uL,
                offSeconds = 10_000uL,
                coloredDimSeconds = 2_000uL,
                coloredBrightSeconds = 1_500uL,
                whiteLightingSeconds = 3_500uL,
            ),
        )

        for (unknownFormat in intArrayOf(0x0000, 0x0001, 0x0102, 0x0201, 0xFFFF)) {
            val decodedHallBytes = InstallationOdometryCodec.decode(unknownFormat, hallEncoded)
            assertTrue(decodedHallBytes is DecodedInstallationMetrics.RawPayload)
            assertArrayEquals(hallEncoded, (decodedHallBytes as DecodedInstallationMetrics.RawPayload).bytes)

            val decodedCouchBytes = InstallationOdometryCodec.decode(unknownFormat, couchEncoded)
            assertTrue(decodedCouchBytes is DecodedInstallationMetrics.RawPayload)
            assertArrayEquals(couchEncoded, (decodedCouchBytes as DecodedInstallationMetrics.RawPayload).bytes)

            // Real captures (isDemo = false) must NEVER decode by LampType fallback!
            val realStoredHall = InstallationOdometryCodec.decodeForStoredCapture(
                recordFormat = unknownFormat,
                payload = hallEncoded,
                isDemo = false,
                demoLampType = LampType.HALL_LAMP,
            )
            assertTrue(realStoredHall is DecodedInstallationMetrics.RawPayload)

            val realStoredCouch = InstallationOdometryCodec.decodeForStoredCapture(
                recordFormat = unknownFormat,
                payload = couchEncoded,
                isDemo = false,
                demoLampType = LampType.COUCH_LIGHT,
            )
            assertTrue(realStoredCouch is DecodedInstallationMetrics.RawPayload)
        }
    }

    @Test
    fun demoShowcaseCapturesWithZeroFormatDecodeByDemoLampType() {
        val couchOriginal = DecodedInstallationMetrics.CouchLightMetrics(
            buttonPressCount = 42uL,
            offSeconds = 10_000uL,
            coloredDimSeconds = 2_000uL,
            coloredBrightSeconds = 1_500uL,
            whiteLightingSeconds = 3_500uL,
        )
        val couchEncoded = InstallationOdometryCodec.encode(couchOriginal)
        val couchDecoded = InstallationOdometryCodec.decodeForStoredCapture(
            recordFormat = 0,
            payload = couchEncoded,
            isDemo = true,
            demoLampType = LampType.COUCH_LIGHT,
        )
        assertEquals(couchOriginal, couchDecoded)
        assertEquals(17_000uL, (couchDecoded as DecodedInstallationMetrics.CouchLightMetrics).totalTrackedSeconds)

        val baseOriginal = DecodedInstallationMetrics.BaseLampMetrics(
            onSeconds = 54_321uL,
            offSeconds = 98_765uL,
        )
        val baseEncoded = InstallationOdometryCodec.encode(baseOriginal)
        assertEquals(
            baseOriginal,
            InstallationOdometryCodec.decodeForStoredCapture(
                recordFormat = 0,
                payload = baseEncoded,
                isDemo = true,
                demoLampType = LampType.KITCHEN_LAMP,
            ),
        )
    }

    @Test
    fun wrongLengthOrEmptyPayloadFallsBackToRawPayload() {
        val shortBytes = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val decodedShort = InstallationOdometryCodec.decode(OpticalRecordFormats.HALL_LAMP_V1, shortBytes)
        assertTrue(decodedShort is DecodedInstallationMetrics.RawPayload)
        assertArrayEquals(shortBytes, (decodedShort as DecodedInstallationMetrics.RawPayload).bytes)

        val extraBytes = ByteArray(DecodedInstallationMetrics.HallLampMetrics.BYTE_SIZE + 1)
        val decodedExtra = InstallationOdometryCodec.decode(OpticalRecordFormats.HALL_LAMP_V1, extraBytes)
        assertTrue(decodedExtra is DecodedInstallationMetrics.RawPayload)

        val decodedEmpty = InstallationOdometryCodec.decode(OpticalRecordFormats.HALL_LAMP_V1, ByteArray(0))
        assertTrue(decodedEmpty is DecodedInstallationMetrics.RawPayload)
    }

    @Test
    fun formatDurationSecondsFormatsRangesCleanly() {
        assertEquals("0s", formatDurationSeconds(0uL))
        assertEquals("45s", formatDurationSeconds(45uL))
        assertEquals("2m 5s", formatDurationSeconds(125uL))
        assertEquals("1h 1m", formatDurationSeconds(3_660uL))
        assertEquals("2d 3h 4m", formatDurationSeconds(2uL * 86_400uL + 3uL * 3_600uL + 4uL * 60uL))
    }

    @Test
    fun fromOpticalPacket_decodesHallLampV1AndKeepsUnknownFormatOpaque() {
        val hallRecord = buildHallLampVersionedRecord(
            year = 2026,
            month = 12,
            day = 1,
            bootCounter = 12uL,
            upTimeSeconds = 7_200uL,
            activeSeconds = 1_800uL,
            presenceDetectionCount = 19uL,
        )

        fun makePacket(
            recordFormat: Int = OpticalRecordFormats.HALL_LAMP_V1,
            recordBytes: ByteArray = hallRecord,
            name: String = "Hall Lamp",
            errorCode: Int = 0,
            errorLog: String = "",
        ): CapturedOpticalPacket {
            val payload = HomeLightOpticalReportBuilder.buildPayload(
                installationId = 0xCAFEBABEL,
                installationName = name,
                recordFormat = recordFormat,
                errorCode = errorCode,
                errorLog = errorLog,
                recordBytes = recordBytes,
            )
            return CapturedOpticalPacket(
                payloadBytes = payload,
                rawFrameBytes = OpticalOutputProtocol.encodeFrameBytes(payload),
                linkCrcValid = true,
                capturedAtEpochMs = 1_700_000_000_000L,
            )
        }

        val dump = CapturedOdometryDump.fromOpticalPacket(makePacket())
        assertTrue(dump.isValidPacket)
        assertTrue(dump.hasRecord)
        assertTrue(dump.recordChecksumValid)
        assertNull(dump.parseNote)
        assertEquals(0xCAFEBABEL, dump.metadata?.installationId)
        assertEquals("Hall Lamp", dump.metadata?.installationName)
        assertEquals(OdometryBase(TextDate(2026, 12, 1), 12uL, 7_200uL), dump.base)
        assertEquals(
            DecodedInstallationMetrics.HallLampMetrics(1_800uL, 19uL),
            InstallationOdometryCodec.decode(OpticalRecordFormats.HALL_LAMP_V1, dump.installationPayload),
        )

        // Same bytes with unknown recordFormat MUST remain opaque!
        val opaqueDump = CapturedOdometryDump.fromOpticalPacket(makePacket(recordFormat = 0x0201))
        assertTrue(opaqueDump.isValidPacket)
        assertTrue(opaqueDump.hasRecord)
        assertNull(opaqueDump.header)
        assertNull(opaqueDump.base)
        assertArrayEquals(hallRecord, opaqueDump.installationPayload)

        // Diagnostic-only packet (empty recordBytes)
        val diagDump = CapturedOdometryDump.fromOpticalPacket(makePacket(recordBytes = ByteArray(0)))
        assertTrue(diagDump.isValidPacket)
        assertFalse(diagDump.hasRecord)
        assertNull(diagDump.base)

        // Corrupted HallLamp record flags recordChecksumValid = false with parseNote
        val corruptRecord = hallRecord.copyOf().also { it[10] = (it[10].toInt() xor 0xFF).toByte() }
        val corruptDump = CapturedOdometryDump.fromOpticalPacket(makePacket(recordBytes = corruptRecord))
        assertFalse(corruptDump.isValidPacket)
        assertFalse(corruptDump.recordChecksumValid)
        assertNull(corruptDump.base)
        assertTrue(corruptDump.parseNote != null)

        // Malformed UTF-8 in report name is rejected by HomeLightOpticalReportParser
        val badUtf8Payload = HomeLightOpticalReportBuilder.buildPayload(
            installationId = 0xCAFEBABEL,
            installationName = "Hall",
        ).also { it[HomeLightOpticalReportProtocol.BODY_HEADER_SIZE + 1] = 0xFF.toByte() }
        val badUtf8Dump = CapturedOdometryDump.fromOpticalPacket(
            CapturedOpticalPacket(
                payloadBytes = badUtf8Payload,
                rawFrameBytes = OpticalOutputProtocol.encodeFrameBytes(badUtf8Payload),
                linkCrcValid = true,
                capturedAtEpochMs = 1_700_000_000_000L,
            ),
        )
        assertFalse(badUtf8Dump.isValidPacket)
        assertNull(badUtf8Dump.metadata)
        assertTrue(badUtf8Dump.parseNote?.contains("UTF-8") == true)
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
