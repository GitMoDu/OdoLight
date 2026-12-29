package com.dogecoding.odolight.ui

import com.dogecoding.odolight.data.DemoLampSeeder
import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.protocol.ColorCapabilityEnum
import com.dogecoding.odolight.protocol.ControlFlag
import com.dogecoding.odolight.protocol.DecodedInstallationMetrics
import com.dogecoding.odolight.protocol.InstallationReportCodec
import com.dogecoding.odolight.protocol.LampFixtureEnum
import com.dogecoding.odolight.protocol.LampLayoutEnum
import com.dogecoding.odolight.protocol.OdoLightCfsReportEncoder
import com.dogecoding.odolight.protocol.PlaceContextEnum
import com.dogecoding.odolight.protocol.SensorFlag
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
        assertThat(heroMeta.fixture).isEqualTo(LampFixtureEnum.LED_STRIP)
        assertThat(heroMeta.layout).isEqualTo(LampLayoutEnum.SINGLE)
        assertThat(heroMeta.declaredFeatures).containsAtLeast(
            ColorCapabilityEnum.RGBW.displayName,
            "Dimmable",
            "Multi-Emitter",
            SensorFlag.MOTION.displayName,
            "Manual, Automatic",
            LampFixtureEnum.LED_STRIP.displayName,
            PlaceContextEnum.LIVING_ROOM.displayName,
            "FW v1.0.0",
        ).inOrder()
        assertThat(heroMeta.rotatingPages.size).isAtLeast(2)
        assertThat(heroMeta.rotatingPages.first()).isEqualTo("RGBW • Dimmable • Multi-Emitter")
    }

    @Test
    fun resolve_fallsBackToCfsReportMetadataWhenEntityDefaultsAreUnset() {
        val payload = OdoLightCfsReportEncoder.encodeCfsReport(
            installationId = 0x12345678L,
            installationName = "Living Room Shelf",
            bootCounter = 5uL,
            upTimeSeconds = 12_000uL,
            fixture = LampFixtureEnum.LED_STRIP,
            dimmable = true,
            multiEmitter = false,
            placeContext = PlaceContextEnum.LIVING_ROOM,
            layout = LampLayoutEnum.PARALLEL,
            colorCapability = ColorCapabilityEnum.RGBW,
            controlFlags = ControlFlag.toMask(ControlFlag.AUTOMATIC),
            sensorFlags = SensorFlag.toMask(SensorFlag.MOTION, SensorFlag.PRESENCE),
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
        assertThat(heroMeta.fixture).isEqualTo(LampFixtureEnum.LED_STRIP)
        assertThat(heroMeta.layout).isEqualTo(LampLayoutEnum.PARALLEL)
        assertThat(heroMeta.rotatingPages.first()).isEqualTo("RGBW • Dimmable • Motion, Presence")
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

        assertThat(heroMeta.placeContext).isEqualTo(PlaceContextEnum.UNKNOWN)
        assertThat(heroMeta.fixture).isEqualTo(LampFixtureEnum.UNKNOWN)
        assertThat(heroMeta.declaredFeatures).containsExactly("Workshop")
        assertThat(heroMeta.rotatingPages).containsExactly("Workshop")
    }
}
