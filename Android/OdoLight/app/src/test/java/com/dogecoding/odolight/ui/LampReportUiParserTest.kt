package com.dogecoding.odolight.ui

import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsConcept
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CfsNumeric
import com.dogecoding.android_embedded.inertia.components.compact_field_stream.CompactFieldStreamEncoder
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

        // Common Odometry KPIs
        val common = ui.commonOdometry!!
        assertThat(common.hasParsedBase).isTrue()
        assertThat(common.uptimeText).isEqualTo("7d 0h")
        assertThat(common.bootsText).isEqualTo("12")
        assertThat(common.startDateText).isEqualTo("2026-10-31")
        assertThat(common.fourthTileLabel).isEqualTo("AVG / BOOT")
        assertThat(common.fourthTileValue).isEqualTo("14h 0m")
        assertThat(common.fourthTileIcon).isEqualTo(MetricIcon.UPTIME)
        assertThat(common.statusBadgeText).isEqualTo("DEMO SAMPLE")

        // Common Installation Profile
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
        assertThat(profileBadges["Place"]).isEqualTo(SpecRowBadge.Place(PlaceContextEnum.LIVING_ROOM))
        assertThat(profileBadges["Fixture"]).isEqualTo(SpecRowBadge.Fixture(LampFixtureEnum.LED_STRIP))
        assertThat(profileBadges["Layout"]).isEqualTo(SpecRowBadge.Layout(LampLayoutEnum.SINGLE))
        assertThat(profileIcons["Color"]).isEqualTo(MetricIcon.COLOR)
        assertThat(profileIcons["Sensors"]).isEqualTo(MetricIcon.SENSOR)
        assertThat(profileIcons["Control"]).isEqualTo(MetricIcon.CONTROL)
        assertThat(profileIcons["Firmware"]).isEqualTo(MetricIcon.HARDWARE)

        // Installation-Specific Metrics (split Light Activity and Sensor without duplicating common base fields)
        assertThat(ui.specificGroups).hasSize(2)
        val lightGroup = ui.specificGroups[0]
        assertThat(lightGroup.title).isEqualTo("Light Activity")
        assertThat(lightGroup.icon).isEqualTo(MetricIcon.LIGHT)
        assertThat(lightGroup.items).hasSize(1)
        assertThat(lightGroup.items[0].label).isEqualTo("Active Time")
        assertThat(lightGroup.items[0].value).isEqualTo("1d 8h 54m")
        assertThat(lightGroup.items[0].icon).isEqualTo(MetricIcon.UPTIME)
        assertThat(lightGroup.items[0].secondaryNote).isEqualTo("19.6% of total uptime")
        assertThat(lightGroup.items[0].progressRatio).isWithin(0.01f).of(0.196f)

        val sensorGroup = ui.specificGroups[1]
        assertThat(sensorGroup.title).isEqualTo("Sensor")
        assertThat(sensorGroup.icon).isEqualTo(MetricIcon.SENSOR)
        assertThat(sensorGroup.items).hasSize(1)
        assertThat(sensorGroup.items[0].label).isEqualTo("Detections")
        assertThat(sensorGroup.items[0].value).isEqualTo("148")
        assertThat(sensorGroup.items[0].icon).isEqualTo(MetricIcon.SENSOR)

        // Capture history summary line is human-readable
        val decoded = InstallationReportCodec.decode(captures.first().installationPayloadBytes())
        val summary = LampReportUiParser.summarizeCaptureSpecifics(captures.first(), decoded)
        assertThat(summary).isEqualTo("Light Activity — Active Time: 1d 8h 54m • +1 more")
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
}
