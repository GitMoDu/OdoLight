package com.dogecoding.homelight.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Base64

@Entity(
    tableName = "odometry_captures",
    foreignKeys = [
        ForeignKey(
            entity = LampEntity::class,
            parentColumns = ["id"],
            childColumns = ["lampId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["lampId", "capturedAtEpochMs"]),
    ],
)
data class OdometryCaptureEntity(
    @PrimaryKey
    val id: String,
    val lampId: String,
    val capturedAtEpochMs: Long,
    val recordVersion: Int,
    val startDateIso: String?,
    val bootCounter: Long,
    val upTimeSeconds: Long,
    val installationPayloadBase64: String,
    val rawFrameBase64: String,
    val linkCrcValid: Boolean,
    val recordChecksumValid: Boolean,
    val isDemo: Boolean = false,
    val syncedToCloud: Boolean = false,
    /** Metadata from `HomeLight::OpticalOutput` v1 packet. */
    val opticalInstallationId: Long? = null,
    val opticalInstallationName: String? = null,
    val recordFormat: Int = 0,
    val errorCode: Int = 0,
    val errorLog: String? = null,
) {
    fun installationPayloadBytes(): ByteArray =
        if (installationPayloadBase64.isBlank()) {
            ByteArray(0)
        } else {
            runCatching { Base64.getDecoder().decode(installationPayloadBase64) }
                .getOrDefault(ByteArray(0))
        }

    fun rawFrameBytes(): ByteArray =
        if (rawFrameBase64.isBlank()) {
            ByteArray(0)
        } else {
            runCatching { Base64.getDecoder().decode(rawFrameBase64) }
                .getOrDefault(ByteArray(0))
        }
}
