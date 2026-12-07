package com.dogecoding.homelight.protocol

import com.dogecoding.android_embedded.inertia.components.odometry.OdometryBase
import com.dogecoding.android_embedded.inertia.components.storage.versioned_record.VersionedRecordHeader
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class LampType(
    val displayName: String,
    val description: String,
    val defaultAccentHex: Long,
) {
    HALL_LAMP(
        displayName = "Hall Lamp",
        description = "Presence-controlled single-strip lamp",
        defaultAccentHex = 0xFFFF8A50,
    ),
    COUCH_LIGHT(
        displayName = "Couch Light",
        description = "Dual-strip capacitive touch lamp",
        defaultAccentHex = 0xFF9C7CFF,
    ),
    KITCHEN_LAMP(
        displayName = "Kitchen Lamp",
        description = "Under-cabinet neutral white lighting strip",
        defaultAccentHex = 0xFF29B6F6,
    ),
    CUSTOM(
        displayName = "Custom Lamp",
        description = "Custom HomeLight installation",
        defaultAccentHex = 0xFF00E676,
    );

    companion object {
        fun fromStoredName(raw: String?): LampType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CUSTOM
    }
}

sealed interface DecodedInstallationMetrics {
    /** Mirrors `HallLamp::Odometry::Metrics` (16 bytes LE). */
    data class HallLampMetrics(
        val activeSeconds: ULong,
        val presenceDetectionCount: ULong,
    ) : DecodedInstallationMetrics {
        companion object {
            const val BYTE_SIZE = 16
        }
    }

    /** Mirrors `CouchLight::OdometryMetrics` (40 bytes LE). */
    data class CouchLightMetrics(
        val buttonPressCount: ULong,
        val offSeconds: ULong,
        val coloredDimSeconds: ULong,
        val coloredBrightSeconds: ULong,
        val whiteLightingSeconds: ULong,
    ) : DecodedInstallationMetrics {
        val totalTrackedSeconds: ULong
            get() = offSeconds + coloredDimSeconds + coloredBrightSeconds + whiteLightingSeconds

        companion object {
            const val BYTE_SIZE = 40
        }
    }

    /** Mirrors `HomeLight::Odometry::BaseOdometryLampStruct` (16 bytes LE). */
    data class BaseLampMetrics(
        val onSeconds: ULong,
        val offSeconds: ULong,
    ) : DecodedInstallationMetrics {
        companion object {
            const val BYTE_SIZE = 16
        }
    }

    /** Fallback when installation payload is empty or unknown format. */
    data class RawPayload(
        val bytes: ByteArray,
    ) : DecodedInstallationMetrics {
        override fun equals(other: Any?): Boolean =
            this === other || (other is RawPayload && bytes.contentEquals(other.bytes))

        override fun hashCode(): Int = bytes.contentHashCode()
    }
}

/**
 * Known `HomeLight::OpticalOutput` `recordFormat` schema IDs (`uint16_t`).
 *
 * Unknown format IDs MUST remain opaque ([DecodedInstallationMetrics.RawPayload]) and MUST NOT
 * be parsed as a versioned odometry storage record or coerced into a known installation schema.
 */
object OpticalRecordFormats {
    /**
     * `HallLamp::Odometry::OpticalRecord::Format` (`examples/HallLamp/Odometry/OpticalRecord.h`):
     * 44-byte packed v1 Fletcher32 versioned record containing 20-byte `OdometryBase` +
     * 16-byte `HallLampMetrics` (`activeSeconds`, `presenceDetectionCount`).
     */
    const val HALL_LAMP_V1: Int = 0x0101
    const val HALL_LAMP_V1_RECORD_SIZE: Int =
        VersionedRecordHeader.BYTE_SIZE +
            OdometryBase.PACKED_BYTE_SIZE +
            DecodedInstallationMetrics.HallLampMetrics.BYTE_SIZE

    fun formatHex(recordFormat: Int): String =
        "0x%04X".format(recordFormat and 0xFFFF)
}

object InstallationOdometryCodec {
    /**
     * Strictly decodes an installation payload by wire [recordFormat].
     *
     * Any unknown [recordFormat] or size mismatch remains opaque as
     * [DecodedInstallationMetrics.RawPayload].
     */
    fun decode(recordFormat: Int, payload: ByteArray): DecodedInstallationMetrics {
        if (payload.isEmpty()) return DecodedInstallationMetrics.RawPayload(payload)

        return when (recordFormat) {
            OpticalRecordFormats.HALL_LAMP_V1 -> {
                if (payload.size == DecodedInstallationMetrics.HallLampMetrics.BYTE_SIZE) {
                    val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    DecodedInstallationMetrics.HallLampMetrics(
                        activeSeconds = buf.long.toULong(),
                        presenceDetectionCount = buf.long.toULong(),
                    )
                } else {
                    DecodedInstallationMetrics.RawPayload(payload)
                }
            }

            else -> DecodedInstallationMetrics.RawPayload(payload)
        }
    }

    /**
     * Decodes a stored capture's installation payload. Real captures (`isDemo == false`) always
     * dispatch strictly by [recordFormat] and leave unknown formats opaque. Shipped local demo
     * samples (`isDemo == true` with `recordFormat == 0`) may decode their bundled showcase
     * metrics via [demoLampType].
     */
    fun decodeForStoredCapture(
        recordFormat: Int,
        payload: ByteArray,
        isDemo: Boolean = false,
        demoLampType: LampType? = null,
    ): DecodedInstallationMetrics {
        val byFormat = decode(recordFormat, payload)
        if (byFormat !is DecodedInstallationMetrics.RawPayload) return byFormat
        if (!isDemo || recordFormat != 0 || payload.isEmpty() || demoLampType == null) {
            return byFormat
        }

        return when (demoLampType) {
            LampType.HALL_LAMP -> decode(OpticalRecordFormats.HALL_LAMP_V1, payload)

            LampType.COUCH_LIGHT -> {
                if (payload.size == DecodedInstallationMetrics.CouchLightMetrics.BYTE_SIZE) {
                    val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    DecodedInstallationMetrics.CouchLightMetrics(
                        buttonPressCount = buf.long.toULong(),
                        offSeconds = buf.long.toULong(),
                        coloredDimSeconds = buf.long.toULong(),
                        coloredBrightSeconds = buf.long.toULong(),
                        whiteLightingSeconds = buf.long.toULong(),
                    )
                } else {
                    DecodedInstallationMetrics.RawPayload(payload)
                }
            }

            LampType.KITCHEN_LAMP, LampType.CUSTOM -> {
                if (payload.size == DecodedInstallationMetrics.BaseLampMetrics.BYTE_SIZE) {
                    val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    DecodedInstallationMetrics.BaseLampMetrics(
                        onSeconds = buf.long.toULong(),
                        offSeconds = buf.long.toULong(),
                    )
                } else {
                    DecodedInstallationMetrics.RawPayload(payload)
                }
            }
        }
    }

    fun encode(metrics: DecodedInstallationMetrics): ByteArray = when (metrics) {
        is DecodedInstallationMetrics.HallLampMetrics -> {
            ByteBuffer.allocate(DecodedInstallationMetrics.HallLampMetrics.BYTE_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putLong(metrics.activeSeconds.toLong())
                .putLong(metrics.presenceDetectionCount.toLong())
                .array()
        }

        is DecodedInstallationMetrics.CouchLightMetrics -> {
            ByteBuffer.allocate(DecodedInstallationMetrics.CouchLightMetrics.BYTE_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putLong(metrics.buttonPressCount.toLong())
                .putLong(metrics.offSeconds.toLong())
                .putLong(metrics.coloredDimSeconds.toLong())
                .putLong(metrics.coloredBrightSeconds.toLong())
                .putLong(metrics.whiteLightingSeconds.toLong())
                .array()
        }

        is DecodedInstallationMetrics.BaseLampMetrics -> {
            ByteBuffer.allocate(DecodedInstallationMetrics.BaseLampMetrics.BYTE_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putLong(metrics.onSeconds.toLong())
                .putLong(metrics.offSeconds.toLong())
                .array()
        }

        is DecodedInstallationMetrics.RawPayload -> metrics.bytes.copyOf()
    }
}

fun formatDurationSeconds(totalSeconds: ULong): String {
    if (totalSeconds == 0uL) return "0s"
    val days = totalSeconds / 86_400uL
    val hours = (totalSeconds % 86_400uL) / 3_600uL
    val minutes = (totalSeconds % 3_600uL) / 60uL
    val seconds = totalSeconds % 60uL

    return buildString {
        if (days > 0uL) append("${days}d ")
        if (hours > 0uL || days > 0uL) append("${hours}h ")
        if (minutes > 0uL || (days == 0uL && hours > 0uL)) append("${minutes}m")
        if (days == 0uL && hours == 0uL) {
            if (minutes > 0uL) append(" ")
            append("${seconds}s")
        }
    }.trim()
}
