package com.dogecoding.odolight.ui

import com.dogecoding.odolight.data.DemoLampSeeder
import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.protocol.AutoSensorEnum
import com.dogecoding.odolight.protocol.ColorCapabilityEnum
import com.dogecoding.odolight.protocol.ControlModeEnum
import com.dogecoding.odolight.protocol.DecodedInstallationMetrics
import com.dogecoding.odolight.protocol.InstallationReportCodec
import com.dogecoding.odolight.protocol.LampFixtureEnum
import com.dogecoding.odolight.protocol.LampLayoutEnum
import com.dogecoding.odolight.protocol.OdoLightCfsReportEncoder
import com.dogecoding.odolight.protocol.PlaceContextEnum
import com.dogecoding.odolight.protocol.PowerLifecycleEnum
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LampMetaFeaturesFormatterTest {

    @Test
    fun resolve_extractsDeclaredMetaFeaturesAndGroupsIntoRotatingPages() {
        val now = 1_700_000_000_000L
        val demoLamp = DemoLampSeeder.createDemoLamps(now).first()
        val demoCapture = DemoLampSeeder.createDemoCaptures(now).first()
        val decoded = InstallationReportCodec.decode(demoCapture.installationPayloadBytes())

        val heroMeta = LampMetaFeaturesFormatter.resolve(demoLamp, decoded)

        assertThat(heroMeta.placeContext).isEqualTo(PlaceContextEnum.LIVING_ROOM)
        assertThat(heroMeta.fixture).isEqualTo(LampFixtureEnum.SHELF_STRIP_LIGHT)
        assertThat(heroMeta.layout).isEqualTo(LampLayoutEnum.SINGLE)
        assertThat(heroMeta.declaredFeatures).containsAtLeast(
            ColorCapabilityEnum.RGBW.displayName,
            AutoSensorEnum.PIR.displayName,
            PowerLifecycleEnum.ALWAYS_POWERED.displayName,
            ControlModeEnum.MANUAL_AND_AUTOMATIC.displayName,
            LampFixtureEnum.SHELF_STRIP_LIGHT.displayName,
            PlaceContextEnum.LIVING_ROOM.displayName,
        ).inOrder()
        assertThat(heroMeta.rotatingPages.size).isAtLeast(2)
        assertThat(heroMeta.rotatingPages.first()).isEqualTo("RGBW • PIR Motion • Always Powered")
    }

    @Test
    fun resolve_fallsBackToCfsReportMetadataWhenEntityDefaultsAreUnset() {
        val payload = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0x12345678L,
            installationName = "Living Room Shelf",
            bootCounter = 5uL,
            upTimeSeconds = 12_000uL,
            fixture = LampFixtureEnum.SHELF_STRIP_LIGHT,
            layout = LampLayoutEnum.DUAL_PARALLEL,
            placeContext = PlaceContextEnum.LIVING_ROOM,
            colorCapability = ColorCapabilityEnum.RGBW,
            powerLifecycle = PowerLifecycleEnum.ALWAYS_POWERED,
            controlMode = ControlModeEnum.AUTOMATIC_ONLY,
            autoSensor = AutoSensorEnum.PIR_AND_RADAR,
        )
        val decoded = InstallationReportCodec.decode(payload) as DecodedInstallationMetrics.CfsDocumentMetrics
        val bareEntity = LampEntity(
            id = "0x12345678",
            name = "Living Room Shelf",
            location = "",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )

        val heroMeta = LampMetaFeaturesFormatter.resolve(bareEntity, decoded)

        assertThat(heroMeta.placeContext).isEqualTo(PlaceContextEnum.LIVING_ROOM)
        assertThat(heroMeta.fixture).isEqualTo(LampFixtureEnum.SHELF_STRIP_LIGHT)
        assertThat(heroMeta.layout).isEqualTo(LampLayoutEnum.DUAL_PARALLEL)
        assertThat(heroMeta.rotatingPages.first()).isEqualTo("RGBW • PIR & Radar • Always Powered")
    }

    @Test
    fun resolve_fallsBackGracefullyWhenNoCapturesOrMetadataExist() {
        val lamp = LampEntity(
            id = "manual-1",
            name = "Custom Bench",
            location = "Workshop",
            hardwareSummary = "ESP32 • WS2812B",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )

        val heroMeta = LampMetaFeaturesFormatter.resolve(lamp, decodedLatestMetrics = null)

        assertThat(heroMeta.placeContext).isEqualTo(PlaceContextEnum.UNSPECIFIED)
        assertThat(heroMeta.fixture).isEqualTo(LampFixtureEnum.UNKNOWN)
        assertThat(heroMeta.declaredFeatures).containsExactly("Workshop")
        assertThat(heroMeta.rotatingPages).containsExactly("Workshop")
    }
}
