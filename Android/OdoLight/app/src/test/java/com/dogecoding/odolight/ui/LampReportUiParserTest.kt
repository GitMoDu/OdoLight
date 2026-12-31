package com.dogecoding.odolight.ui

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsConcept
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsNumeric
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamEncoder
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.documents.CfsErrorReport
import com.dogecoding.android_embedded.inertia.components.log.model.LogEntry
import com.dogecoding.android_embedded.inertia.components.log.model.LogType
import com.dogecoding.odolight.data.DemoLampSeeder
import com.dogecoding.odolight.data.LampDetail
import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.data.db.OdometryCaptureEntity
import com.dogecoding.odolight.protocol.ColorCapabilityEnum
import com.dogecoding.odolight.protocol.ControlFlag
import com.dogecoding.odolight.protocol.HardwareDescriptorCodec
import com.dogecoding.odolight.protocol.InstallationRecordFormats
import com.dogecoding.odolight.protocol.InstallationReportCodec
import com.dogecoding.odolight.protocol.LampFixtureEnum
import com.dogecoding.odolight.protocol.LampLayoutEnum
import com.dogecoding.odolight.protocol.LightModeEnum
import com.dogecoding.odolight.protocol.OdoLightCfsReportEncoder
import com.dogecoding.odolight.protocol.PlaceContextEnum
import com.dogecoding.odolight.protocol.SensorFlag
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Base64

class LampReportUiParserTest {

    @Test
    fun buildDetailUi_separatesCommonOdometryProfileAndSpecificLightMetrics() {
        val now = 1_700_000_000_000L
        val lamp = DemoLampSeeder.createDemoLamps(now).first()
        val captures = DemoLampSeeder.createDemoCaptures(now)
        val detail = LampDetail(lamp = lamp, captures = captures)

        val ui = LampReportUiParser.buildDetailUi(detail)

        // Common Odometry KPIs (Uptime + Active/Off split + nested Active Modes; no Avg/Boot)
        val common = ui.commonOdometry!!
        assertThat(common.hasParsedBase).isTrue()
        assertThat(common.uptimeText).isEqualTo("7d 0h")
        assertThat(common.uptimeSubtitle).isEqualTo("Since 2026-10-31")
        assertThat(common.secondaryTileLabel).isEqualTo("ACTIVE")
        assertThat(common.secondaryTileValue).isEqualTo("1d 18h")
        assertThat(common.secondaryTileSubtitle).isEqualTo("25.0% active • 75.0% off")
        assertThat(common.secondaryTileProgress).isWithin(0.001f).of(0.25f)
        assertThat(common.secondaryTileIcon).isEqualTo(MetricIcon.LIGHT)
        assertThat(common.secondaryTileTone).isEqualTo(MetricTone.GREEN)
        assertThat(common.statusBadgeText).isEqualTo("DEMO SAMPLE")

        // Emitting modes nested under Active in Odometry card
        val light = common.lightActivity!!
        assertThat(light.activeModes.map { it.label }).containsExactly(
            "White",
            "Color Dim",
            "Color Bright",
            "Fireplace",
        ).inOrder()
        assertThat(light.activeModes[0].value).isEqualTo("16h 48m")
        assertThat(light.activeModes[0].secondaryNote).isEqualTo("40.0% of active • 10.0% uptime")
        assertThat(light.activeModes[0].progressRatio).isWithin(0.001f).of(0.40f)
        assertThat(light.activeModes[1].secondaryNote).isEqualTo("32.0% of active • 8.0% uptime")
        assertThat(light.activeModes[2].secondaryNote).isEqualTo("12.0% of active • 3.0% uptime")
        assertThat(light.activeModes[3].tone).isEqualTo(MetricTone.AMBER)
        assertThat(light.activeModes[3].secondaryNote).isEqualTo("16.0% of active • 4.0% uptime")
        assertThat(light.inactiveNote).isEqualTo("Off 4d 21h 36m (70.0%) • Standby 8h 24m (5.0%)")

        // Common Installation Profile (Boots downgraded here)
        val profileMap = ui.installationProfile.associate { it.label to it.value }
        val profileIcons = ui.installationProfile.associate { it.label to it.icon }
        val profileBadges = ui.installationProfile.associate { it.label to it.badge }
        assertThat(profileMap["Place"]).isEqualTo("Living Room")
        assertThat(profileMap["Fixture"]).isEqualTo("LED Strip")
        assertThat(profileMap["Layout"]).isEqualTo("Single")
        assertThat(profileMap["Color"]).isEqualTo("RGBW")
        assertThat(profileMap["Output"]).isEqualTo("Dimmable · Multi-Emitter")
        assertThat(profileMap["Sensors"]).isEqualTo("Motion")
        assertThat(profileMap["Control"]).isEqualTo("Manual, Automatic")
        assertThat(profileMap["Firmware"]).isEqualTo("v1.0.0")
        assertThat(profileMap["Boots"]).isEqualTo("12")
        assertThat(profileBadges["Place"]).isEqualTo(SpecRowBadge.Place(PlaceContextEnum.LIVING_ROOM))
        assertThat(profileBadges["Fixture"]).isEqualTo(SpecRowBadge.Fixture(LampFixtureEnum.LED_STRIP))
        assertThat(profileBadges["Layout"]).isEqualTo(SpecRowBadge.Layout(LampLayoutEnum.SINGLE))
        assertThat(profileIcons["Color"]).isEqualTo(MetricIcon.COLOR)
        assertThat(profileIcons["Sensors"]).isEqualTo(MetricIcon.SENSOR)
        assertThat(profileIcons["Control"]).isEqualTo(MetricIcon.CONTROL)
        assertThat(profileIcons["Firmware"]).isEqualTo(MetricIcon.HARDWARE)
        assertThat(profileIcons["Boots"]).isEqualTo(MetricIcon.BOOTS)

        // Installation-Specific Metrics contains only non-promoted telemetry (Sensor)
        assertThat(ui.specificGroups).hasSize(1)
        val sensorGroup = ui.specificGroups.single()
        assertThat(sensorGroup.title).isEqualTo("Sensor")
        assertThat(sensorGroup.icon).isEqualTo(MetricIcon.SENSOR)
        assertThat(sensorGroup.items).hasSize(1)
        assertThat(sensorGroup.items[0].label).isEqualTo("Detections")
        assertThat(sensorGroup.items[0].value).isEqualTo("148")
        assertThat(sensorGroup.items[0].icon).isEqualTo(MetricIcon.SENSOR)

        // Capture history summary line is human-readable
        val decoded = InstallationReportCodec.decode(captures.first().installationPayloadBytes())
        val summary = LampReportUiParser.summarizeCaptureSpecifics(captures.first(), decoded)
        assertThat(summary).isEqualTo("Active 1d 18h (25.0%) • White: 16h 48m • Color Dim: 13h 26m • +1 more")
    }

    @Test
    fun buildDetailUi_rendersSingleModeLightActivityInOdometryCard() {
        val payload = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0x10203040L,
            installationName = "Hall Lamp",
            bootCounter = 12uL,
            upTimeSeconds = 604_800uL,
            fixture = LampFixtureEnum.LED_STRIP,
            placeContext = PlaceContextEnum.HALLWAY,
            sensorFlags = SensorFlag.toMask(SensorFlag.MOTION),
            activeSeconds = 118_440uL,
            presenceCount = 148uL,
        )
        val lamp = LampEntity(
            id = "0x10203040",
            installationId = 0x10203040L,
            name = "Hall Lamp",
            location = "Hallway",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val capture = OdometryCaptureEntity(
            id = "cap-hall-1",
            lampId = lamp.id,
            capturedAtEpochMs = 2L,
            recordVersion = 1,
            recordFormat = InstallationRecordFormats.CFS_DOCUMENT_V1,
            startDateIso = null,
            bootCounter = 12L,
            upTimeSeconds = 604_800L,
            installationPayloadBase64 = Base64.getEncoder().encodeToString(payload),
            rawFrameBase64 = "",
            linkCrcValid = true,
            recordChecksumValid = true,
            isDemo = false,
            syncedToCloud = false,
        )

        val ui = LampReportUiParser.buildDetailUi(LampDetail(lamp, listOf(capture)))
        val common = ui.commonOdometry!!
        assertThat(common.secondaryTileLabel).isEqualTo("ACTIVE")
        assertThat(common.secondaryTileValue).isEqualTo("1d 8h 54m")
        assertThat(common.secondaryTileSubtitle).isEqualTo("19.6% active • 80.4% off")
        assertThat(common.secondaryTileProgress).isWithin(0.01f).of(0.196f)
        val light = common.lightActivity!!
        assertThat(light.activeModes).isEmpty()
        assertThat(light.inactiveNote).isNull()

        // No redundant Light Activity card below; only Sensor remains in Installation Metrics
        assertThat(ui.specificGroups).hasSize(1)
        assertThat(ui.specificGroups.single().title).isEqualTo("Sensor")

        val decoded = InstallationReportCodec.decode(capture.installationPayloadBytes())
        val summary = LampReportUiParser.summarizeCaptureSpecifics(capture, decoded)
        assertThat(summary).isEqualTo("Active 1d 8h 54m (19.6%) • Detections: 148")
    }

    @Test
    fun buildDetailUi_rendersCustomSpecificTelemetryAndSkipsPureMetadataWrappers() {
        val encoder = CompactFieldStreamEncoder()
        encoder.writeVersion(1uL)

        // Compact hardware metadata wrappers (firmware OdoLightReport.h style) -> should NOT duplicate into specificGroups
        encoder.beginStructure(CfsConcept.ID)
        encoder.writeUnsigned(CfsNumeric.CODE, 0x7F3D5EBFL.toULong())
        encoder.writeUnsigned(CfsNumeric.VERSION, 1uL)
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.INSTALLATION)
        encoder.writeUnsigned(CfsNumeric.CODE, 0x11223344uL)
        encoder.writeText("Bench Light")
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.FIRMWARE)
        encoder.writeUnsigned(CfsNumeric.VERSION_MAJOR, 2uL)
        encoder.writeUnsigned(CfsNumeric.VERSION_MINOR, 2uL)
        encoder.writeUnsigned(CfsNumeric.VERSION_PATCH, 0uL)
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.HARDWARE)
        encoder.writeByteArray(
            HardwareDescriptorCodec.pack(
                fixture = LampFixtureEnum.LIGHT_BAR,
                dimmable = true,
                multiEmitter = false,
                placeContext = PlaceContextEnum.WORKSHOP,
                layout = LampLayoutEnum.SINGLE,
                colorCapability = ColorCapabilityEnum.RGBW,
            ),
        )
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.CONTROLLER)
        encoder.writeUnsigned(CfsNumeric.FLAGS, ControlFlag.toMask(ControlFlag.MANUAL).toULong())
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.SENSOR)
        encoder.writeUnsigned(CfsNumeric.FLAGS, SensorFlag.toMask(SensorFlag.TOUCH).toULong())
        encoder.endStructure()

        // Base Odometer
        encoder.beginStructure(CfsConcept.ODOMETER)
        encoder.beginStructure(CfsConcept.BOOT)
        encoder.writeUnsigned(CfsNumeric.COUNTER, 4uL)
        encoder.endStructure()
        encoder.writeUnsigned(CfsNumeric.DURATION_SECONDS, 36_000uL)
        encoder.endStructure()

        // Installation-specific Power & Driver telemetry (real electrical/thermal metrics)
        encoder.beginStructure(CfsConcept.POWER)
        encoder.writeSigned(CfsNumeric.VOLTAGE_MILLIVOLTS, 5020L)
        encoder.writeSigned(CfsNumeric.CURRENT_MILLIAMPS, 1250L)
        encoder.writeSigned(CfsNumeric.POWER_MILLIWATTS, 6280L)
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.DRIVER)
        encoder.writeUnsigned(CfsNumeric.TEMPERATURE_CENTI_KELVIN, 31155uL) // 38.4 °C
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.BUTTON)
        encoder.writeUnsigned(CfsNumeric.COUNTER, 42uL)
        encoder.endStructure()

        encoder.finish()
        val payload = encoder.toByteArray()

        val lamp = LampEntity(
            id = "0x11223344",
            installationId = 0x11223344L,
            name = "Bench Light",
            location = "Workshop",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val capture = OdometryCaptureEntity(
            id = "cap-1",
            lampId = lamp.id,
            capturedAtEpochMs = 2L,
            recordVersion = 1,
            recordFormat = InstallationRecordFormats.CFS_DOCUMENT_V1,
            startDateIso = null,
            bootCounter = 4L,
            upTimeSeconds = 36_000L,
            installationPayloadBase64 = Base64.getEncoder().encodeToString(payload),
            rawFrameBase64 = "",
            linkCrcValid = true,
            recordChecksumValid = true,
            isDemo = false,
            syncedToCloud = false,
        )

        val ui = LampReportUiParser.buildDetailUi(LampDetail(lamp, listOf(capture)))

        val profileMap = ui.installationProfile.associate { it.label to it.value }
        assertThat(profileMap["Firmware"]).isEqualTo("v2.2.0")

        assertThat(ui.specificGroups.map { it.title }).containsExactly("Power", "Driver", "Button").inOrder()

        val powerItems = ui.specificGroups[0].items.associate { it.label to it.value }
        assertThat(ui.specificGroups[0].icon).isEqualTo(MetricIcon.POWER)
        assertThat(powerItems["Voltage"]).isEqualTo("5.02 V")
        assertThat(powerItems["Current"]).isEqualTo("1.25 A")
        assertThat(powerItems["Power"]).isEqualTo("6.28 W")
        assertThat(ui.specificGroups[0].items.map { it.icon }).containsExactly(
            MetricIcon.POWER,
            MetricIcon.POWER,
            MetricIcon.POWER,
        )

        val driverItems = ui.specificGroups[1].items.associate { it.label to it.value }
        assertThat(ui.specificGroups[1].icon).isEqualTo(MetricIcon.LIGHT)
        assertThat(driverItems["Temperature"]).isEqualTo("38.4 °C")
        assertThat(ui.specificGroups[1].items.first().icon).isEqualTo(MetricIcon.TEMPERATURE)

        val buttonItems = ui.specificGroups[2].items.associate { it.label to it.value }
        assertThat(ui.specificGroups[2].icon).isEqualTo(MetricIcon.CONTROL)
        assertThat(buttonItems["Presses"]).isEqualTo("42")
        assertThat(ui.specificGroups[2].items.first().icon).isEqualTo(MetricIcon.CONTROL)
    }

    @Test
    fun buildDetailUi_rendersAppDefinedControllerExtrasWithoutDuplicatingFlags() {
        val payload = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0x22334455L,
            installationName = "BLE Hall Lamp",
            bootCounter = 2uL,
            upTimeSeconds = 1_200uL,
            fixture = LampFixtureEnum.LED_STRIP,
            controlFlags = ControlFlag.toMask(ControlFlag.MANUAL, ControlFlag.BLE),
            controllerExtraWriter = {
                beginStructure(CfsConcept.BLE)
                writeText("HallLamp-BLE")
                writeByteArray(byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte()))
                endStructure()
            },
        )

        val lamp = LampEntity(
            id = "0x22334455",
            installationId = 0x22334455L,
            name = "BLE Hall Lamp",
            location = "Hallway",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val capture = OdometryCaptureEntity(
            id = "cap-ble-1",
            lampId = lamp.id,
            capturedAtEpochMs = 2L,
            recordVersion = 1,
            recordFormat = InstallationRecordFormats.CFS_DOCUMENT_V1,
            startDateIso = null,
            bootCounter = 2L,
            upTimeSeconds = 1_200L,
            installationPayloadBase64 = Base64.getEncoder().encodeToString(payload),
            rawFrameBase64 = "",
            linkCrcValid = true,
            recordChecksumValid = true,
            isDemo = false,
            syncedToCloud = false,
        )

        val ui = LampReportUiParser.buildDetailUi(LampDetail(lamp, listOf(capture)))

        val profileMap = ui.installationProfile.associate { it.label to it.value }
        assertThat(profileMap["Control"]).isEqualTo("Manual, BLE")

        // Flags is omitted from specificGroups; the app-defined BLE section inside Controller is rendered.
        assertThat(ui.specificGroups).hasSize(1)
        val bleGroup = ui.specificGroups.single()
        assertThat(bleGroup.title).isEqualTo("BLE")
        assertThat(bleGroup.items.map { it.value }).contains("HallLamp-BLE")
    }

    @Test
    fun buildDetailUi_collapsesMultiModeLightIntoLightActivityWithDerivedActiveTime() {
        val payload = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0x33445566L,
            installationName = "CouchLight",
            bootCounter = 7uL,
            upTimeSeconds = 36_000uL, // 10h 0m
            fixture = LampFixtureEnum.LED_STRIP,
            dimmable = true,
            multiEmitter = true,
            placeContext = PlaceContextEnum.LIVING_ROOM,
            layout = LampLayoutEnum.SINGLE,
            colorCapability = ColorCapabilityEnum.RGBW,
            controlFlags = ControlFlag.toMask(ControlFlag.MANUAL),
            modeDurations = listOf(
                LightModeEnum.OFF to 14_400uL,          // 40.0%
                LightModeEnum.COLOR_DIM to 9_000uL,     // 25.0%
                LightModeEnum.COLOR_BRIGHT to 5_400uL,  // 15.0%
                LightModeEnum.WHITE to 3_600uL,         // 10.0%
                LightModeEnum.FIREPLACE to 3_600uL,     // 10.0%
            ),
        )

        val lamp = LampEntity(
            id = "0x33445566",
            installationId = 0x33445566L,
            name = "CouchLight",
            location = "Living Room",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val capture = OdometryCaptureEntity(
            id = "cap-couch-1",
            lampId = lamp.id,
            capturedAtEpochMs = 2L,
            recordVersion = 1,
            recordFormat = InstallationRecordFormats.CFS_DOCUMENT_V1,
            startDateIso = null,
            bootCounter = 7L,
            upTimeSeconds = 36_000L,
            installationPayloadBase64 = Base64.getEncoder().encodeToString(payload),
            rawFrameBase64 = "",
            linkCrcValid = true,
            recordChecksumValid = true,
            isDemo = false,
            syncedToCloud = false,
        )

        val ui = LampReportUiParser.buildDetailUi(LampDetail(lamp, listOf(capture)))

        // Promoted into Odometry card; no redundant Installation Metrics group
        assertThat(ui.specificGroups).isEmpty()
        val common = ui.commonOdometry!!
        assertThat(common.secondaryTileLabel).isEqualTo("ACTIVE")
        assertThat(common.secondaryTileValue).isEqualTo("6h 0m")
        assertThat(common.secondaryTileSubtitle).isEqualTo("60.0% active • 40.0% off")
        assertThat(common.secondaryTileProgress).isWithin(0.001f).of(0.60f)

        // Plain Off is covered by "40.0% off" in the headline tile, so only emitting modes list under Active
        val light = common.lightActivity!!
        assertThat(light.inactiveNote).isNull()
        assertThat(light.activeModes.map { it.label }).containsExactly(
            "Color Dim",
            "Color Bright",
            "White",
            "Fireplace",
        ).inOrder()

        val colorDimItem = light.activeModes[0]
        assertThat(colorDimItem.value).isEqualTo("2h 30m")
        assertThat(colorDimItem.secondaryNote).isEqualTo("41.7% of active • 25.0% uptime")
        assertThat(colorDimItem.progressRatio).isWithin(0.001f).of(9_000f / 21_600f)
        assertThat(colorDimItem.tone).isEqualTo(MetricTone.CYAN)
        assertThat(colorDimItem.icon).isEqualTo(MetricIcon.COLOR)

        val whiteItem = light.activeModes[2]
        assertThat(whiteItem.value).isEqualTo("1h 0m")
        assertThat(whiteItem.secondaryNote).isEqualTo("16.7% of active • 10.0% uptime")
        assertThat(whiteItem.tone).isEqualTo(MetricTone.CYAN)
        assertThat(whiteItem.icon).isEqualTo(MetricIcon.LIGHT)

        val fireplaceItem = light.activeModes[3]
        assertThat(fireplaceItem.value).isEqualTo("1h 0m")
        assertThat(fireplaceItem.secondaryNote).isEqualTo("16.7% of active • 10.0% uptime")
        assertThat(fireplaceItem.tone).isEqualTo(MetricTone.AMBER)
        assertThat(fireplaceItem.icon).isEqualTo(MetricIcon.LIGHT)

        val decoded = InstallationReportCodec.decode(capture.installationPayloadBytes())
        val summary = LampReportUiParser.summarizeCaptureSpecifics(capture, decoded)
        assertThat(summary).isEqualTo("Active 6h 0m (60.0%) • Color Dim: 2h 30m • Color Bright: 1h 30m")
    }

    @Test
    fun buildDetailUi_doesNotDuplicateActiveTimeWhenExplicitLightDurationPresent() {
        val payload = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0x44556677L,
            installationName = "Hybrid Lamp",
            bootCounter = 3uL,
            upTimeSeconds = 10_000uL,
            activeSeconds = 5_000uL,
            modeDurations = listOf(
                LightModeEnum.WHITE to 3_000uL,
                LightModeEnum.FIREPLACE to 2_000uL,
            ),
        )

        val lamp = LampEntity(
            id = "0x44556677",
            installationId = 0x44556677L,
            name = "Hybrid Lamp",
            location = "Living Room",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val capture = OdometryCaptureEntity(
            id = "cap-hybrid-1",
            lampId = lamp.id,
            capturedAtEpochMs = 2L,
            recordVersion = 1,
            recordFormat = InstallationRecordFormats.CFS_DOCUMENT_V1,
            startDateIso = null,
            bootCounter = 3L,
            upTimeSeconds = 10_000L,
            installationPayloadBase64 = Base64.getEncoder().encodeToString(payload),
            rawFrameBase64 = "",
            linkCrcValid = true,
            recordChecksumValid = true,
            isDemo = false,
            syncedToCloud = false,
        )

        val ui = LampReportUiParser.buildDetailUi(LampDetail(lamp, listOf(capture)))
        assertThat(ui.specificGroups).isEmpty()
        val common = ui.commonOdometry!!
        assertThat(common.secondaryTileSubtitle).isEqualTo("50.0% active • 50.0% off")
        val modes = common.lightActivity!!.activeModes
        assertThat(modes.map { it.label }).containsExactly("White", "Fireplace").inOrder()
        assertThat(modes[0].secondaryNote).isEqualTo("60.0% of active • 30.0% uptime")
        assertThat(modes[1].secondaryNote).isEqualTo("40.0% of active • 20.0% uptime")
    }

    @Test
    fun buildDetailUi_handlesIndexedAndUnknownFutureLightModes() {
        val encoder = CompactFieldStreamEncoder()
        encoder.writeVersion(1uL)

        encoder.beginStructure(CfsConcept.ID)
        encoder.writeUnsigned(CfsNumeric.CODE, 0x7F3D5EBFL.toULong())
        encoder.writeUnsigned(CfsNumeric.VERSION, 1uL)
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.INSTALLATION)
        encoder.writeUnsigned(CfsNumeric.CODE, 0x55667788uL)
        encoder.writeText("Future Lamp")
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.FIRMWARE)
        encoder.writeUnsigned(CfsNumeric.VERSION_MAJOR, 2uL)
        encoder.writeUnsigned(CfsNumeric.VERSION_MINOR, 0uL)
        encoder.writeUnsigned(CfsNumeric.VERSION_PATCH, 0uL)
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.HARDWARE)
        encoder.writeByteArray(
            HardwareDescriptorCodec.pack(
                fixture = LampFixtureEnum.TABLE_LAMP,
                dimmable = true,
                multiEmitter = false,
                placeContext = PlaceContextEnum.BEDROOM,
                layout = LampLayoutEnum.SINGLE,
                colorCapability = ColorCapabilityEnum.RGB,
            ),
        )
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.ODOMETER)
        encoder.beginStructure(CfsConcept.BOOT)
        encoder.writeUnsigned(CfsNumeric.COUNTER, 2uL)
        encoder.endStructure()
        encoder.writeUnsigned(CfsNumeric.DURATION_SECONDS, 7_200uL) // 2h 0m

        encoder.beginStructure(CfsConcept.LIGHT)
        encoder.beginStructure(CfsConcept.MODE)
        encoder.writeUnsigned(CfsNumeric.CODE, LightModeEnum.COLOR.code.toULong())
        encoder.writeUnsigned(CfsNumeric.INDEX, 2uL)
        encoder.writeUnsigned(CfsNumeric.DURATION_SECONDS, 1_800uL) // 25.0%
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.MODE)
        encoder.writeUnsigned(CfsNumeric.CODE, 99uL) // Future emitting mode (>= 16)
        encoder.writeUnsigned(CfsNumeric.DURATION_SECONDS, 1_800uL) // 25.0%
        encoder.endStructure()

        encoder.beginStructure(CfsConcept.MODE)
        encoder.writeUnsigned(CfsNumeric.CODE, LightModeEnum.STANDBY.code.toULong())
        encoder.writeUnsigned(CfsNumeric.DURATION_SECONDS, 360uL) // 5.0% (non-emitting)
        encoder.endStructure()
        encoder.endStructure()

        encoder.endStructure()
        encoder.finish()
        val payload = encoder.toByteArray()

        val lamp = LampEntity(
            id = "0x55667788",
            installationId = 0x55667788L,
            name = "Future Lamp",
            location = "Bedroom",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val capture = OdometryCaptureEntity(
            id = "cap-future-1",
            lampId = lamp.id,
            capturedAtEpochMs = 2L,
            recordVersion = 1,
            recordFormat = InstallationRecordFormats.CFS_DOCUMENT_V1,
            startDateIso = null,
            bootCounter = 2L,
            upTimeSeconds = 7_200L,
            installationPayloadBase64 = Base64.getEncoder().encodeToString(payload),
            rawFrameBase64 = "",
            linkCrcValid = true,
            recordChecksumValid = true,
            isDemo = false,
            syncedToCloud = false,
        )

        val ui = LampReportUiParser.buildDetailUi(LampDetail(lamp, listOf(capture)))
        assertThat(ui.specificGroups).isEmpty()
        val common = ui.commonOdometry!!
        // Active Time sums Color #2 + Mode #99 (3600s = 50%), excluding non-emitting Standby
        assertThat(common.secondaryTileValue).isEqualTo("1h 0m")
        assertThat(common.secondaryTileSubtitle).isEqualTo("50.0% active • 50.0% off")

        val light = common.lightActivity!!
        assertThat(light.activeModes.map { it.label }).containsExactly("Color #2", "Mode #99").inOrder()
        assertThat(light.activeModes[0].tone).isEqualTo(MetricTone.CYAN)
        assertThat(light.activeModes[0].icon).isEqualTo(MetricIcon.COLOR)
        assertThat(light.activeModes[0].secondaryNote).isEqualTo("50.0% of active • 25.0% uptime")
        assertThat(light.activeModes[1].tone).isEqualTo(MetricTone.CYAN)
        assertThat(light.activeModes[1].icon).isEqualTo(MetricIcon.LIGHT)
        assertThat(light.activeModes[1].secondaryNote).isEqualTo("50.0% of active • 25.0% uptime")
        assertThat(light.inactiveNote).isEqualTo("Standby 6m 0s (5.0%)")
    }

    @Test
    fun buildDetailUi_errorReportNewerThanOdometryShowsBootErrorWithoutClobberingOdometry() {
        val now = 1_700_000_000_000L
        val lamp = DemoLampSeeder.createDemoLamps(now).first()
        val odoCapture = DemoLampSeeder.createDemoCaptures(now).first().copy(
            capturedAtEpochMs = 1_000L,
        )

        val errorPayload = CfsErrorReport.encode(
            entries = listOf(
                LogEntry(
                    tag = 0x1A2B3C4Du,
                    instance = 0u,
                    type = LogType.Error,
                    code = 12u,
                    value = 3u,
                ),
            ),
            deviceId = 0xDE000001u,
            firmwareVersion = CfsErrorReport.FirmwareVersion(1uL, 2uL, 3uL),
            errorInfo = CfsErrorReport.ErrorInfo.of(
                boot = CfsErrorReport.BootError.STORAGE_INIT_FAILED,
                reset = CfsErrorReport.ResetCause.BROWN_OUT,
            ),
        )
        val errorCapture = OdometryCaptureEntity(
            id = "err-cap-1",
            lampId = lamp.id,
            capturedAtEpochMs = 2_000L,
            recordVersion = 0,
            startDateIso = null,
            bootCounter = 0L,
            upTimeSeconds = 0L,
            installationPayloadBase64 = Base64.getEncoder().encodeToString(errorPayload),
            rawFrameBase64 = "",
            linkCrcValid = true,
            recordChecksumValid = true,
            isDemo = false,
            syncedToCloud = false,
            opticalInstallationId = 0xDE000001L,
            recordFormat = InstallationRecordFormats.CFS_ERROR_REPORT_V1,
            errorCode = CfsErrorReport.BootError.STORAGE_INIT_FAILED.code.toInt(),
        )

        // Captures are ordered newest-first as returned by OdoLightDao.observeCapturesForLamp
        val detail = LampDetail(lamp = lamp, captures = listOf(errorCapture, odoCapture))
        assertThat(detail.latestCapture).isEqualTo(odoCapture)
        assertThat(detail.activeErrorCapture).isEqualTo(errorCapture)

        val ui = LampReportUiParser.buildDetailUi(detail)

        // Existing odometry & light modes stay intact (not clobbered by 0-uptime ErrorReport)
        val common = ui.commonOdometry!!
        assertThat(common.uptimeText).isEqualTo("7d 0h")
        assertThat(common.secondaryTileLabel).isEqualTo("ACTIVE")
        assertThat(common.secondaryTileValue).isEqualTo("1d 18h")
        assertThat(common.lightActivity?.activeModes?.map { it.label })
            .containsExactly("White", "Color Dim", "Color Bright", "Fireplace")
            .inOrder()

        // Active boot error banner is populated
        val bootError = ui.activeBootError!!
        assertThat(bootError.headline).isEqualTo("Storage init failed")
        assertThat(bootError.resetCauseLabel).isEqualTo("Reset cause: Brown-out")
        assertThat(bootError.firmwareBadge).isEqualTo("FW v1.2.3")
        assertThat(bootError.logEntriesBlock).isEqualTo("[ERROR] [0x1A2B3C4D:0] Code(12) Val(3)")
        assertThat(bootError.copyableDiagnostic).contains(lamp.name)

        // Capture History summary formats the error capture cleanly
        val decodedError = InstallationReportCodec.decode(errorPayload)
        assertThat(LampReportUiParser.summarizeCaptureSpecifics(errorCapture, decodedError))
            .isEqualTo("Storage init failed • Reset: Brown-out • 1 log entry")
    }

    @Test
    fun buildDetailUi_healthyOdometryNewerThanErrorReportAutoClearsBootErrorBanner() {
        val now = 1_700_000_000_000L
        val lamp = DemoLampSeeder.createDemoLamps(now).first()
        val healthyCapture = DemoLampSeeder.createDemoCaptures(now).first().copy(
            capturedAtEpochMs = 3_000L,
        )
        val errorPayload = CfsErrorReport.encode(
            deviceId = 0xDE000001u,
            errorInfo = CfsErrorReport.ErrorInfo.of(
                boot = CfsErrorReport.BootError.ODOMETRY_FAILED,
            ),
        )
        val olderErrorCapture = OdometryCaptureEntity(
            id = "err-cap-old",
            lampId = lamp.id,
            capturedAtEpochMs = 2_000L,
            recordVersion = 0,
            startDateIso = null,
            bootCounter = 0L,
            upTimeSeconds = 0L,
            installationPayloadBase64 = Base64.getEncoder().encodeToString(errorPayload),
            rawFrameBase64 = "",
            linkCrcValid = true,
            recordChecksumValid = true,
            isDemo = false,
            syncedToCloud = false,
            opticalInstallationId = 0xDE000001L,
            recordFormat = InstallationRecordFormats.CFS_ERROR_REPORT_V1,
            errorCode = CfsErrorReport.BootError.ODOMETRY_FAILED.code.toInt(),
        )

        val detail = LampDetail(lamp = lamp, captures = listOf(healthyCapture, olderErrorCapture))
        assertThat(detail.latestCapture).isEqualTo(healthyCapture)
        assertThat(detail.activeErrorCapture).isNull()

        val ui = LampReportUiParser.buildDetailUi(detail)
        assertThat(ui.activeBootError).isNull()
        assertThat(ui.commonOdometry?.uptimeText).isEqualTo("7d 0h")
    }
}
