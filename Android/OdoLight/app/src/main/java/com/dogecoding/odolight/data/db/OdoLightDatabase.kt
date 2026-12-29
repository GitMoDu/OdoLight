package com.dogecoding.odolight.data.db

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
    version = 5,
    exportSchema = false,
)
abstract class OdoLightDatabase : RoomDatabase() {
    abstract fun odoLightDao(): OdoLightDao

    companion object {
        @Volatile
        private var instance: OdoLightDatabase? = null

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

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE lamps ADD COLUMN opticalProfileName TEXT")
            }
        }

        fun getInstance(context: Context): OdoLightDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    OdoLightDatabase::class.java,
                    "odolight.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
