package com.labmate.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room database for experiment module persistence.
 *
 * Intentionally does NOT use [RoomDatabase.Builder.fallbackToDestructiveMigration]:
 * schema changes must go through explicit [Migration] objects so existing rows are preserved.
 */
@Database(
    entities = [ExperimentEntity::class],
    version = 1,
    exportSchema = false
)
abstract class LabMateDatabase : RoomDatabase() {
    abstract fun experimentDao(): ExperimentDao

    companion object {
        private const val DB_NAME = "labmate_experiments.db"

        /**
         * Example migration template — extend when bumping [version].
         * Never drop tables; only additive / non-destructive ALTER statements.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // db.execSQL("ALTER TABLE experiments ADD COLUMN new_column TEXT DEFAULT ''")
            }
        }

        @Volatile
        private var instance: LabMateDatabase? = null

        fun getInstance(context: Context): LabMateDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LabMateDatabase::class.java,
                    DB_NAME
                )
                    // .addMigrations(MIGRATION_1_2) — enable when version > 1
                    .build()
                    .also { instance = it }
            }
        }
    }
}
