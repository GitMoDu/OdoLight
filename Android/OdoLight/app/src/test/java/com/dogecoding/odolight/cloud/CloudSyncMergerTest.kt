package com.dogecoding.odolight.cloud

import com.dogecoding.odolight.data.db.LampEntity
import com.dogecoding.odolight.data.db.OdometryCaptureEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncMergerTest {
    private fun lamp(
        id: String,
        installationId: Long? = null,
        name: String,
        createdAt: Long,
        updatedAt: Long,
        isDeleted: Boolean = false,
        iconRef: String? = null,
        historyClearedAt: Long = 0L,
    ): LampEntity = LampEntity(
        id = id,
        installationId = installationId,
        name = name,
        location = "Living Room",
        lampType = "CUSTOM",
        hardwareSummary = "ESP32",
        notes = "",
        preferredBlobLayout = "HORIZONTAL_STRIP",
        iconRef = iconRef,
        accentColorHex = 0xFF00E676L,
        isShippedDemo = false,
        createdAtEpochMs = createdAt,
        updatedAtEpochMs = updatedAt,
        isDeleted = isDeleted,
        historyClearedAtEpochMs = historyClearedAt,
    )

    private fun capture(
        id: String,
        lampId: String,
        capturedAt: Long,
        isDemo: Boolean = false,
        synced: Boolean = false,
    ): OdometryCaptureEntity = OdometryCaptureEntity(
        id = id,
        lampId = lampId,
        capturedAtEpochMs = capturedAt,
        recordVersion = 2,
        startDateIso = "2026-10-31",
        bootCounter = 10L,
        upTimeSeconds = 3600L,
        installationPayloadBase64 = "AQIDBA==",
        rawFrameBase64 = "BQYHCA==",
        linkCrcValid = true,
        recordChecksumValid = true,
        isDemo = isDemo,
        syncedToCloud = synced,
    )

    @Test
    fun appConfigJsonRoundTrip_containsOnlyConfigBreadcrumbAndInstallationIds() {
        val config = CloudAppConfigDto(
            schemaVersion = CloudAppConfigDto.CURRENT_SCHEMA_VERSION,
            updatedAtEpochMs = 1_733_062_800_000L,
            cloudStorage = CloudStorageBreadcrumbDto(
                provider = "google_drive",
                providerDisplayName = "Google Drive",
                rootFolder = "OdoLight",
            ),
            appConfig = CloudAppPreferencesDto(autoSyncEnabled = true),
            installationIds = listOf("0x12345678", "0xCAFEBABE"),
        )

        val json = CloudSyncMerger.encodeAppConfig(config)
        // Verify no auth fields and no full lamp payloads leak into the singular config JSON
        assertFalse(json.contains("token", ignoreCase = true))
        assertFalse(json.contains("password", ignoreCase = true))
        assertFalse(json.contains("secret", ignoreCase = true))
        assertTrue(json.contains("google_drive"))
        assertTrue(json.contains("0x12345678"))
        assertTrue(json.contains("0xCAFEBABE"))

        val decoded = CloudSyncMerger.decodeAppConfig(json)
        assertEquals(config, decoded)
    }

    @Test
    fun lampZipRoundTrip_bundlesLampJsonOdometryCapturesAndIconPicture() {
        val targetLamp = lamp(
            id = "0x12345678",
            installationId = 0x12345678L,
            name = "Hall Lamp",
            createdAt = 100L,
            updatedAt = 250L,
            iconRef = "file:lamp_0x12345678.jpg",
        )
        val captures = listOf(
            capture("cap-demo", "0x12345678", capturedAt = 100L, isDemo = true),
            capture("cap-real-1", "0x12345678", capturedAt = 200L, isDemo = false),
            capture("cap-real-2", "0x12345678", capturedAt = 300L, isDemo = false),
        )
        val fakeJpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x11, 0x22, 0x33, 0xFF.toByte(), 0xD9.toByte())

        val zipBytes = CloudSyncMerger.packLampZip(
            installationKey = "0x12345678",
            lamp = targetLamp,
            captures = captures,
            iconJpegBytes = fakeJpegBytes,
            nowEpochMs = 500L,
        )
        assertTrue(zipBytes.isNotEmpty())

        val unpacked = CloudSyncMerger.unpackLampZip(zipBytes)
        assertNotNull(unpacked)
        assertEquals("0x12345678", unpacked!!.installationKey)
        assertEquals(targetLamp, unpacked.lamp)
        assertEquals(listOf("cap-real-2", "cap-real-1"), unpacked.captures.map { it.id })
        assertArrayEquals(fakeJpegBytes, unpacked.iconJpegBytes)
    }

    @Test
    fun lampZipRoundTrip_withoutIcon_omitsIconEntryCleanly() {
        val targetLamp = lamp(
            id = "0xCAFEBABE",
            installationId = 0xCAFEBABEL,
            name = "Couch Light",
            createdAt = 100L,
            updatedAt = 200L,
            iconRef = null,
        )
        val zipBytes = CloudSyncMerger.packLampZip(
            installationKey = "0xCAFEBABE",
            lamp = targetLamp,
            captures = emptyList(),
            iconJpegBytes = null,
            nowEpochMs = 400L,
        )

        val unpacked = CloudSyncMerger.unpackLampZip(zipBytes)
        assertNotNull(unpacked)
        assertEquals(targetLamp, unpacked!!.lamp)
        assertNull(unpacked.iconJpegBytes)
        assertTrue(unpacked.captures.isEmpty())
    }

    @Test
    fun mergeLampsAppliesLastWriteWinsAndPropagatesTombstones() {
        val local = listOf(
            lamp("0x00000001", 1L, "Hall Local Newer", createdAt = 100L, updatedAt = 500L),
            lamp("0x00000002", 2L, "Couch Local Older", createdAt = 200L, updatedAt = 300L),
            lamp("0x00000003", 3L, "Kitchen Local Only", createdAt = 300L, updatedAt = 400L),
        )
        val remote = listOf(
            lamp("0x00000001", 1L, "Hall Remote Older", createdAt = 100L, updatedAt = 400L),
            lamp("0x00000002", 2L, "Couch Deleted Remotely", createdAt = 200L, updatedAt = 600L, isDeleted = true),
            lamp("0x00000004", 4L, "Desk Remote Only", createdAt = 250L, updatedAt = 450L),
        )

        val merged = CloudSyncMerger.mergeLamps(local, remote)
        val byId = merged.associateBy { it.id }

        assertEquals(4, merged.size)
        assertEquals("Hall Local Newer", byId["0x00000001"]?.name)
        assertFalse(byId["0x00000001"]!!.isDeleted)
        assertTrue(byId["0x00000002"]!!.isDeleted)
        assertEquals("Kitchen Local Only", byId["0x00000003"]?.name)
        assertEquals("Desk Remote Only", byId["0x00000004"]?.name)
        assertEquals(listOf("0x00000001", "0x00000002", "0x00000004", "0x00000003"), merged.map { it.id })
    }

    @Test
    fun mergeCapturesUnionsNonDemoCaptures() {
        val local = listOf(
            capture("cap-demo", "0x00000001", capturedAt = 100L, isDemo = true),
            capture("cap-local", "0x00000001", capturedAt = 300L, isDemo = false, synced = false),
            capture("cap-shared", "0x00000001", capturedAt = 200L, isDemo = false, synced = false),
        )
        val remote = listOf(
            capture("cap-shared", "0x00000001", capturedAt = 200L, isDemo = false, synced = true),
            capture("cap-remote", "0x00000001", capturedAt = 400L, isDemo = false, synced = true),
        )

        val merged = CloudSyncMerger.mergeCaptures(local, remote)
        assertEquals(listOf("cap-remote", "cap-local", "cap-shared"), merged.map { it.id })
        assertTrue(merged.all { it.syncedToCloud && !it.isDemo })
    }

    @Test
    fun mergeLampPreservesMaxHistoryClearedWatermarkAcrossConcurrentEdits() {
        val localCleared = lamp(
            id = "0x00000001",
            installationId = 1L,
            name = "Hall Old Name",
            createdAt = 100L,
            updatedAt = 500L,
            historyClearedAt = 500L,
        )
        val remoteRenamedLater = lamp(
            id = "0x00000001",
            installationId = 1L,
            name = "Hall Renamed Remotely",
            createdAt = 100L,
            updatedAt = 700L,
            historyClearedAt = 0L,
        )

        val merged = CloudSyncMerger.mergeLamp(localCleared, remoteRenamedLater)
        assertNotNull(merged)
        assertEquals("Hall Renamed Remotely", merged!!.name)
        assertEquals(500L, merged.historyClearedAtEpochMs)
    }

    @Test
    fun mergeCapturesDropsClearedRemoteAndLocalHistoryWhileKeepingNewerCaptures() {
        val local = listOf(
            capture("cap-old-local", "0x00000001", capturedAt = 400L),
            capture("cap-new-local", "0x00000001", capturedAt = 650L),
        )
        val remote = listOf(
            capture("cap-old-remote-1", "0x00000001", capturedAt = 200L, synced = true),
            capture("cap-at-boundary", "0x00000001", capturedAt = 500L, synced = true),
            capture("cap-new-remote", "0x00000001", capturedAt = 700L, synced = true),
        )

        val merged = CloudSyncMerger.mergeCaptures(local, remote, clearedAtEpochMs = 500L)
        assertEquals(listOf("cap-new-remote", "cap-new-local"), merged.map { it.id })
    }

    @Test
    fun lampZipRoundTripPreservesHistoryClearedWatermark() {
        val targetLamp = lamp(
            id = "0x12345678",
            installationId = 0x12345678L,
            name = "Hall Lamp",
            createdAt = 100L,
            updatedAt = 600L,
            historyClearedAt = 550L,
        )
        val zipBytes = CloudSyncMerger.packLampZip(
            installationKey = "0x12345678",
            lamp = targetLamp,
            captures = emptyList(),
            iconJpegBytes = null,
            nowEpochMs = 600L,
        )

        val unpacked = CloudSyncMerger.unpackLampZip(zipBytes)
        assertNotNull(unpacked)
        assertEquals(550L, unpacked!!.lamp.historyClearedAtEpochMs)
        assertTrue(unpacked.captures.isEmpty())
    }

    @Test
    fun lampZipAndMergePreserveOpticalProfileName() {
        val localWithProfile = lamp(
            id = "0xABCDEF01",
            installationId = 0xABCDEF01L,
            name = "Desk RGB Bar",
            createdAt = 100L,
            updatedAt = 500L,
        ).copy(opticalProfileName = "RGB_4")

        val zipBytes = CloudSyncMerger.packLampZip(
            installationKey = "0xABCDEF01",
            lamp = localWithProfile,
            captures = emptyList(),
            iconJpegBytes = null,
            nowEpochMs = 500L,
        )
        val unpacked = CloudSyncMerger.unpackLampZip(zipBytes)
        assertNotNull(unpacked)
        assertEquals("RGB_4", unpacked!!.lamp.opticalProfileName)

        // Newer remote metadata edit without opticalProfileName should not erase the known profile.
        val remoteEditedWithoutProfile = lamp(
            id = "0xABCDEF01",
            installationId = 0xABCDEF01L,
            name = "Desk RGB Bar (Renamed)",
            createdAt = 100L,
            updatedAt = 800L,
        ).copy(opticalProfileName = null)

        val merged = CloudSyncMerger.mergeLamp(localWithProfile, remoteEditedWithoutProfile)
        assertNotNull(merged)
        assertEquals("Desk RGB Bar (Renamed)", merged!!.name)
        assertEquals("RGB_4", merged.opticalProfileName)
    }
}
