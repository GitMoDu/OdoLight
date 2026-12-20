package com.dogecoding.homelight.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.dogecoding.android_embedded.inertia.components.smoke_signals.optical.vision.BlobLayoutPreset
import com.dogecoding.homelight.protocol.LampFixtureEnum
import com.dogecoding.homelight.protocol.LampLayoutEnum
import com.dogecoding.homelight.protocol.LampType
import com.dogecoding.homelight.protocol.PlaceContextEnum

@Entity(tableName = "lamps")
data class LampEntity(
    @PrimaryKey
    val id: String,
    /**
     * Optional unsigned 32-bit installation ID from the HomeLight optical report.
     * Used by the optical scanner to match incoming packets to the right lamp automatically.
     */
    val installationId: Long? = null,
    val name: String,
    val location: String,
    val lampType: String = LampType.CUSTOM.name,
    val hardwareSummary: String = "",
    val notes: String = "",
    val preferredBlobLayout: String = BlobLayoutPreset.HORIZONTAL_STRIP.name,
    /**
     * Self-describing hardware attributes for dynamic layerable icon rendering.
     */
    val fixtureName: String = LampFixtureEnum.UNKNOWN.name,
    val layoutName: String = LampLayoutEnum.SINGLE.name,
    val placeContextName: String = PlaceContextEnum.UNSPECIFIED.name,
    /**
     * Icon reference:
     * - `null`: default dynamic layerable lamp icon
     * - `"bundled:demo_lamp"`: shipped demo artwork
     * - `"file:<filename>.jpg"`: user-selected or camera-captured photo stored in `filesDir/lamp_icons/`
     */
    val iconRef: String? = null,
    val accentColorHex: Long = LampType.CUSTOM.defaultAccentHex,
    val isShippedDemo: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    /** Soft-delete tombstone so removals sync reliably across devices via cloud storage. */
    val isDeleted: Boolean = false,
    /**
     * Monotonic watermark recording when capture history for this lamp was last cleared.
     * Cloud sync merges this with `maxOf(...)` and drops/prunes any non-demo capture with
     * `capturedAtEpochMs <= historyClearedAtEpochMs` so cleared history never resurrects.
     */
    val historyClearedAtEpochMs: Long = 0L,
) {
    fun resolvedLampType(): LampType = LampType.fromStoredName(lampType)

    fun resolvedFixture(): LampFixtureEnum = LampFixtureEnum.fromStoredName(fixtureName)

    fun resolvedLayout(): LampLayoutEnum = LampLayoutEnum.fromStoredName(layoutName)

    fun resolvedPlaceContext(): PlaceContextEnum = PlaceContextEnum.fromStoredName(placeContextName)

    fun resolvedBlobLayout(): BlobLayoutPreset =
        BlobLayoutPreset.entries.firstOrNull { it.name.equals(preferredBlobLayout, ignoreCase = true) }
            ?: BlobLayoutPreset.HORIZONTAL_STRIP

    fun localIconFileName(): String? =
        iconRef?.takeIf { it.startsWith(FILE_PREFIX) }?.removePrefix(FILE_PREFIX)

    fun formattedInstallationId(): String? =
        installationId?.let { canonicalIdForInstallation(it) }

    /**
     * Stable identifier used as the zip filename inside `HomeLight/Lamps/<key>.zip` and
     * in `HomeLight/homelight_config.json`'s `installationIds` list.
     *
     * Shipped demo lamps without a hardware `installationId` remain local-only (`null`).
     */
    fun cloudInstallationKey(): String? =
        installationId?.let { canonicalIdForInstallation(it) }
            ?: if (!isShippedDemo) id else null

    companion object {
        const val BUNDLED_PREFIX = "bundled:"
        const val FILE_PREFIX = "file:"

        fun canonicalIdForInstallation(installationId: Long): String =
            "0x%08X".format(installationId and 0xFFFF_FFFFL)
    }
}
