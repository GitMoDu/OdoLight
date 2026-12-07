package com.dogecoding.homelight.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface HomeLightDao {

    @Query("SELECT * FROM lamps WHERE isDeleted = 0 ORDER BY createdAtEpochMs ASC")
    fun observeActiveLamps(): Flow<List<LampEntity>>

    @Query("SELECT * FROM lamps WHERE id = :lampId AND isDeleted = 0")
    fun observeLamp(lampId: String): Flow<LampEntity?>

    @Query("SELECT * FROM lamps WHERE id = :lampId")
    suspend fun getLampById(lampId: String): LampEntity?

    @Query("SELECT * FROM lamps WHERE installationId = :installationId AND isDeleted = 0 LIMIT 1")
    suspend fun findActiveLampByInstallationId(installationId: Long): LampEntity?

    @Query("SELECT * FROM lamps WHERE installationId = :installationId LIMIT 1")
    suspend fun findAnyLampByInstallationId(installationId: Long): LampEntity?

    @Query("SELECT * FROM lamps WHERE LOWER(name) = LOWER(:name) AND isDeleted = 0 LIMIT 1")
    suspend fun findActiveLampByName(name: String): LampEntity?

    @Query("SELECT * FROM lamps")
    suspend fun getAllLampsIncludingDeleted(): List<LampEntity>

    @Query("SELECT COUNT(*) FROM lamps")
    suspend fun getTotalLampRowCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLamp(lamp: LampEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLamps(lamps: List<LampEntity>)

    @Query("UPDATE lamps SET isDeleted = 1, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :lampId")
    suspend fun softDeleteLamp(lampId: String, updatedAtEpochMs: Long)

    @Query("SELECT * FROM odometry_captures ORDER BY capturedAtEpochMs DESC")
    fun observeAllCaptures(): Flow<List<OdometryCaptureEntity>>

    @Query("SELECT * FROM odometry_captures WHERE lampId = :lampId ORDER BY capturedAtEpochMs DESC")
    fun observeCapturesForLamp(lampId: String): Flow<List<OdometryCaptureEntity>>

    @Query("SELECT * FROM odometry_captures WHERE lampId = :lampId ORDER BY capturedAtEpochMs DESC")
    suspend fun getCapturesForLamp(lampId: String): List<OdometryCaptureEntity>

    @Query("SELECT * FROM odometry_captures ORDER BY capturedAtEpochMs DESC")
    suspend fun getAllCaptures(): List<OdometryCaptureEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCapture(capture: OdometryCaptureEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCaptures(captures: List<OdometryCaptureEntity>)

    @Query("DELETE FROM odometry_captures WHERE lampId = :lampId")
    suspend fun deleteCapturesForLamp(lampId: String)

    @Query("DELETE FROM odometry_captures WHERE lampId = :lampId AND isDemo = 0 AND capturedAtEpochMs <= :clearedAtEpochMs")
    suspend fun deleteNonDemoCapturesClearedAtOrBefore(lampId: String, clearedAtEpochMs: Long)

    @Query("UPDATE odometry_captures SET syncedToCloud = 1 WHERE lampId = :lampId")
    suspend fun markLampCapturesSynced(lampId: String)
}
