package com.dogecoding.odolight.protocol

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsConcept
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsNumeric
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamDocument
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.documents.CfsErrorReport
import com.dogecoding.android_embedded.inertia.components.date_time.TextDate
import com.dogecoding.android_embedded.inertia.components.log.model.LogEntry
import com.dogecoding.android_embedded.inertia.components.log.model.LogType
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.CapturedOpticalPacket
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.OpticalProfile
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.protocol.OpticalProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallationReportCodecTest {

    @Test
    fun hardwareDescriptorPacksAndUnpacksWireExactBytes() {
        // HallLamp: LedStrip (11) | Dimmable (0x40) | MultiEmitter (0x80) = 0xCB
        // Entryway (9) = 0x09
        // Single (1) | Rgbw (4 << 4 = 0x40) = 0x41
        val packed = HardwareDescriptorCodec.pack(
            fixture = LampFixtureEnum.LED_STRIP,
            dimmable = true,
            multiEmitter = true,
            placeContext = PlaceContextEnum.ENTRYWAY,
            layout = LampLayoutEnum.SINGLE,
            colorCapability = ColorCapabilityEnum.RGBW,
        )
        assertArrayEquals(byteArrayOf(0xCB.toByte(), 0x09, 0x41), packed)

        val decoded = HardwareDescriptorCodec.unpack(packed)
        assertNotNull(decoded)
        assertEquals(LampFixtureEnum.LED_STRIP, decoded!!.fixture)
        assertTrue(decoded.dimmable)
        assertTrue(decoded.multiEmitter)
        assertEquals(PlaceContextEnum.ENTRYWAY, decoded.placeContext)
        assertEquals(LampLayoutEnum.SINGLE, decoded.layout)
        assertEquals(ColorCapabilityEnum.RGBW, decoded.colorCapability)
    }

    @Test
    fun cfsDocumentInstallationReportRoundTrip() {
        val controlMask = ControlFlag.toMask(ControlFlag.MANUAL, ControlFlag.AUTOMATIC, ControlFlag.BLE)
        val sensorMask = SensorFlag.toMask(SensorFlag.MOTION, SensorFlag.AMBIENT_LIGHT)
        val expectedFirmware = CfsErrorReport.FirmwareVersion(2uL, 2uL, 1uL)
        val payload = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0xDE000001L,
            installationName = "Living Room Lamp",
            firmwareVersion = expectedFirmware,
            bootCounter = 42uL,
            upTimeSeconds = 86_400uL,
            startDate = TextDate(2026, 11, 1),
            fixture = LampFixtureEnum.LED_STRIP,
            dimmable = true,
            multiEmitter = true,
            placeContext = PlaceContextEnum.LIVING_ROOM,
            layout = LampLayoutEnum.SINGLE,
            colorCapability = ColorCapabilityEnum.RGBW,
            controlFlags = controlMask,
            sensorFlags = sensorMask,
            activeSeconds = 12_000uL,
            presenceCount = 35uL,
        )

        val directReport = CapturedInstallationReport.fromPayloadBytes(payload)
        assertTrue(directReport.isValidPacket)
        assertEquals(InstallationReportMetadata.DEFAULT_DOCUMENT_ID, directReport.metadata?.documentId)
        assertEquals(0xDE000001L, directReport.metadata?.installationId)
        assertEquals(expectedFirmware, directReport.metadata?.firmwareVersion)
        assertEquals("v2.2.1", directReport.metadata?.firmwareVersionLabel)

        val packet = CapturedOpticalPacket(
            payloadBytes = payload,
            rawFrameBytes = OpticalProtocol.encodeFrameBytes(payload),
            profile = OpticalProfile.RGB_4,
            linkCrcValid = true,
            capturedAtEpochMs = 1_700_000_000_000L,
        )

        val report = CapturedInstallationReport.fromOpticalPacket(packet)
        assertTrue(report.isValidPacket)
        assertTrue(report.hasRecord)
        assertNotNull(report.cfsDocument)
        assertEquals(OpticalProfile.RGB_4, report.opticalProfile)
        assertEquals(InstallationReportMetadata.DEFAULT_DOCUMENT_ID, report.metadata?.documentId)
        assertEquals(0xDE000001L, report.metadata?.installationId)
        assertEquals("Living Room Lamp", report.metadata?.installationName)
        assertEquals(expectedFirmware, report.metadata?.firmwareVersion)
        assertEquals("v2.2.1", report.metadata?.firmwareVersionLabel)
        assertEquals(LampFixtureEnum.LED_STRIP, report.metadata?.fixture)
        assertEquals(true, report.metadata?.dimmable)
        assertEquals(true, report.metadata?.multiEmitter)
        assertEquals(LampLayoutEnum.SINGLE, report.metadata?.layout)
        assertEquals(PlaceContextEnum.LIVING_ROOM, report.metadata?.placeContext)
        assertEquals(ColorCapabilityEnum.RGBW, report.metadata?.colorCapability)
        assertEquals(controlMask, report.metadata?.controlFlags)
        assertEquals(sensorMask, report.metadata?.sensorFlags)
        assertEquals(setOf(ControlFlag.MANUAL, ControlFlag.AUTOMATIC, ControlFlag.BLE), report.metadata?.controls)
        assertEquals(setOf(SensorFlag.MOTION, SensorFlag.AMBIENT_LIGHT), report.metadata?.sensors)
        assertEquals(42uL, report.base?.bootCounter)
        assertEquals(86_400uL, report.base?.upTimeSeconds)
        assertEquals(2026, report.base?.startDate?.year)

        val decodedMetrics = InstallationReportCodec.decode(payload)
        assertTrue(decodedMetrics is DecodedInstallationMetrics.CfsDocumentMetrics)
    }

    @Test
    fun emptyControlAndSensorFlagsAreOmittedOnWireAndDoNotCollideWithOdometerSensor() {
        val payload = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0x11223344L,
            installationName = "Simple Bulb",
            bootCounter = 5uL,
            upTimeSeconds = 1_000uL,
            fixture = LampFixtureEnum.BULB,
            dimmable = false,
            multiEmitter = false,
            placeContext = PlaceContextEnum.BEDROOM,
            layout = LampLayoutEnum.SINGLE,
            colorCapability = ColorCapabilityEnum.MONO,
            controlFlags = ControlFlag.NONE,
            sensorFlags = SensorFlag.NONE,
            presenceCount = 7uL,
        )

        val report = CapturedInstallationReport.fromPayloadBytes(payload)
        assertTrue(report.isValidPacket)
        val doc = report.cfsDocument!!
        val rootConcepts = doc.children
            .filterIsInstance<CompactFieldStreamDocument.CfsNode.Structure>()
            .map { it.concept }
        assertFalse(CfsConcept.CONTROLLER in rootConcepts)
        assertFalse(CfsConcept.SENSOR in rootConcepts)
        assertTrue(CfsConcept.HARDWARE in rootConcepts)
        assertEquals(3, doc.findFirstStructure(CfsConcept.HARDWARE)?.findFirstBytes()?.data?.size)
        assertNull(doc.children.filterIsInstance<CompactFieldStreamDocument.CfsNode.Structure>()
            .firstOrNull { it.concept == CfsConcept.SENSOR })

        val meta = report.metadata!!
        assertEquals(LampFixtureEnum.BULB, meta.fixture)
        assertFalse(meta.dimmable)
        assertFalse(meta.multiEmitter)
        assertEquals(ControlFlag.NONE, meta.controlFlags)
        assertEquals(SensorFlag.NONE, meta.sensorFlags)
        assertEquals(
            7uL,
            doc.findFirstStructure(CfsConcept.ODOMETER)
                ?.findFirstStructure(CfsConcept.SENSOR)
                ?.findFirstNumeric(CfsNumeric.COUNTER)
                ?.asUnsigned(),
        )
    }

    @Test
    fun controllerExtraHookRoundTripsWithAndWithoutControlFlags() {
        val macBytes = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte())
        val controlMask = ControlFlag.toMask(ControlFlag.MANUAL, ControlFlag.BLE)

        val payloadWithFlags = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0x55667788L,
            installationName = "BLE Desk Lamp",
            bootCounter = 3uL,
            upTimeSeconds = 600uL,
            fixture = LampFixtureEnum.DESK_LAMP,
            controlFlags = controlMask,
            controllerExtraWriter = {
                beginStructure(CfsConcept.BLE)
                writeText("OdoLight-Desk")
                writeByteArray(macBytes)
                endStructure()
            },
        )

        val reportWithFlags = CapturedInstallationReport.fromPayloadBytes(payloadWithFlags)
        assertTrue(reportWithFlags.isValidPacket)
        val metaWithFlags = reportWithFlags.metadata!!
        assertEquals(controlMask, metaWithFlags.controlFlags)
        assertEquals(1, metaWithFlags.controllerExtras.size)
        val bleNode = metaWithFlags.controllerExtras.single() as CompactFieldStreamDocument.CfsNode.Structure
        assertEquals(CfsConcept.BLE, bleNode.concept)
        assertEquals("OdoLight-Desk", bleNode.findFirstText()?.text)
        assertArrayEquals(macBytes, bleNode.findFirstBytes()?.data)

        // When ControlFlags is NONE but controllerExtraWriter is provided, Controller still emits without Flags
        val payloadExtrasOnly = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0x55667789L,
            installationName = "Custom Controller Lamp",
            bootCounter = 1uL,
            upTimeSeconds = 60uL,
            controlFlags = ControlFlag.NONE,
            controllerExtraWriter = {
                beginStructure(CfsConcept.WIFI)
                writeText("192.168.1.42")
                endStructure()
            },
        )

        val reportExtrasOnly = CapturedInstallationReport.fromPayloadBytes(payloadExtrasOnly)
        assertTrue(reportExtrasOnly.isValidPacket)
        val metaExtrasOnly = reportExtrasOnly.metadata!!
        assertEquals(ControlFlag.NONE, metaExtrasOnly.controlFlags)
        assertEquals(1, metaExtrasOnly.controllerExtras.size)
        val wifiNode = metaExtrasOnly.controllerExtras.single() as CompactFieldStreamDocument.CfsNode.Structure
        assertEquals(CfsConcept.WIFI, wifiNode.concept)
        assertEquals("192.168.1.42", wifiNode.findFirstText()?.text)
        assertNull(
            reportExtrasOnly.cfsDocument!!
                .findFirstStructure(CfsConcept.CONTROLLER)
                ?.findFirstNumeric(CfsNumeric.FLAGS),
        )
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
    fun decodesCfsErrorReportSeparatelyFromOdometry() {
        val logEntries = listOf(
            LogEntry(
                tag = 0x1A2B3C4Du,
                instance = 0u,
                type = LogType.Error,
                code = 12u,
                value = 3u,
            ),
            LogEntry(
                tag = 0xCAFEBABEu,
                instance = 1u,
                type = LogType.Warning,
                code = 7u,
                value = 0u,
            ),
        )
        val payload = CfsErrorReport.encode(
            entries = logEntries,
            deviceId = 0xDE000001u,
            firmwareVersion = CfsErrorReport.FirmwareVersion(1uL, 2uL, 3uL),
            errorInfo = CfsErrorReport.ErrorInfo.of(
                boot = CfsErrorReport.BootError.STORAGE_INIT_FAILED,
                reset = CfsErrorReport.ResetCause.BROWN_OUT,
            ),
        )

        val report = CapturedInstallationReport.fromPayloadBytes(payload)
        assertTrue(report.isValidPacket)
        assertTrue(report.isErrorReport)
        assertNull(report.base)
        assertNotNull(report.errorReport)

        val meta = report.metadata!!
        assertEquals(InstallationRecordFormats.CFS_ERROR_REPORT_V1, meta.recordFormat)
        assertEquals(0xDE000001L, meta.installationId)
        assertNull(meta.installationName)
        assertEquals("v1.2.3", meta.firmwareVersionLabel)

        val decoded = InstallationReportCodec.decode(payload)
        assertTrue(decoded is DecodedInstallationMetrics.CfsErrorReportMetrics)
        val errorReport = (decoded as DecodedInstallationMetrics.CfsErrorReportMetrics).report
        assertEquals(CfsErrorReport.BootError.STORAGE_INIT_FAILED, errorReport.errorInfo?.bootError)
        assertEquals(CfsErrorReport.ResetCause.BROWN_OUT, errorReport.errorInfo?.resetCause)
        assertEquals(2, errorReport.entries.size)

        assertEquals("Storage init failed", CfsErrorReportFormatter.headline(errorReport))
        assertEquals(
            "Storage init failed • Reset: Brown-out • 2 log entries",
            CfsErrorReportFormatter.formatOneLineSummary(errorReport),
        )
        assertEquals(
            "[ERROR] [0x1A2B3C4D:0] Code(12) Val(3)",
            CfsErrorReportFormatter.formatLogEntry(logEntries[0]),
        )
        val copyText = CfsErrorReportFormatter.formatCopyableDiagnostic(
            report = errorReport,
            lampName = "Demo Lamp",
        )
        assertTrue(copyText.contains("Lamp: Demo Lamp"))
        assertTrue(copyText.contains("Device ID: 0xDE000001"))
        assertTrue(copyText.contains("Boot Error: Storage init failed (#12)"))
        assertTrue(copyText.contains("Reset Cause: Brown-out (#3)"))
    }

    @Test
    fun decodesAnonymousCfsErrorReportWithNullInstallationId() {
        val payload = CfsErrorReport.encode(
            deviceId = 0u,
            errorInfo = CfsErrorReport.ErrorInfo.of(
                boot = CfsErrorReport.BootError.NONE,
                reset = CfsErrorReport.ResetCause.WATCHDOG,
            ),
        )
        val report = CapturedInstallationReport.fromPayloadBytes(payload)
        assertTrue(report.isValidPacket)
        assertTrue(report.isErrorReport)
        assertNull(report.metadata?.installationId)
        assertEquals(InstallationRecordFormats.CFS_ERROR_REPORT_V1, report.metadata?.recordFormat)
        assertEquals("Reset: Watchdog", CfsErrorReportFormatter.headline(report.errorReport!!))
    }
}
