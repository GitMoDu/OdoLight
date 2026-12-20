package com.dogecoding.homelight.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LampEntity::class,
        OdometryCaptureEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class HomeLightDatabase : RoomDatabase() {
    abstract fun homeLightDao(): HomeLightDao

    companion object {
        @Volatile
        private var instance: HomeLightDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE lamps ADD COLUMN installationId INTEGER")
                db.execSQL("ALTER TABLE odometry_captures ADD COLUMN opticalInstallationId INTEGER")
                db.execSQL("ALTER TABLE odometry_captures ADD COLUMN opticalInstallationName TEXT")
                db.execSQL("ALTER TABLE odometry_captures ADD COLUMN recordFormat INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE odometry_captures ADD COLUMN errorCode INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE odometry_captures ADD COLUMN errorLog TEXT")
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE lamps ADD COLUMN historyClearedAtEpochMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE lamps ADD COLUMN fixtureName TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("ALTER TABLE lamps ADD COLUMN layoutName TEXT NOT NULL DEFAULT 'SINGLE'")
                db.execSQL("ALTER TABLE lamps ADD COLUMN placeContextName TEXT NOT NULL DEFAULT 'UNSPECIFIED'")
            }
        }

        fun getInstance(context: Context): HomeLightDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    HomeLightDatabase::class.java,
                    "homelight.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
