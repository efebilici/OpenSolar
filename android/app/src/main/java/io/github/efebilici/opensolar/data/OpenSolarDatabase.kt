package io.github.efebilici.opensolar.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SportRecordEntity::class,
        HeartRateEntity::class,
        SleepRecordEntity::class,
        StressEntity::class,
        Spo2Entity::class,
        SyncStateEntity::class,
        WorkoutEntity::class,
        WorkoutPointEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class OpenSolarDatabase : RoomDatabase() {
    abstract fun healthDao(): HealthDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `workouts` (
                        `startTimeMillis` INTEGER NOT NULL,
                        `endTimeMillis` INTEGER NOT NULL,
                        `typeCode` INTEGER,
                        `steps` INTEGER NOT NULL,
                        `caloriesMilliKcal` INTEGER NOT NULL,
                        `distanceMeters` INTEGER NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `avgBpm` INTEGER NOT NULL,
                        `cadence` INTEGER NOT NULL,
                        `paceRaw` INTEGER NOT NULL,
                        `speedRaw` INTEGER NOT NULL,
                        `warmupDuration` INTEGER NOT NULL,
                        `burningDuration` INTEGER NOT NULL,
                        `aerobicDuration` INTEGER NOT NULL,
                        `anaerobicDuration` INTEGER NOT NULL,
                        `limitDuration` INTEGER NOT NULL,
                        `restingDuration` INTEGER NOT NULL,
                        `maxBpm` INTEGER NOT NULL,
                        `minBpm` INTEGER NOT NULL,
                        `laps` INTEGER NOT NULL,
                        `actionCount` INTEGER NOT NULL,
                        `maxConsecutiveActionCount` INTEGER NOT NULL,
                        `interruptActionCount` INTEGER NOT NULL,
                        `actionRate` INTEGER NOT NULL,
                        `swolf` INTEGER NOT NULL,
                        `elevationNow` INTEGER NOT NULL,
                        `elevationGain` INTEGER NOT NULL,
                        `elevationLoss` INTEGER NOT NULL,
                        `actionPosture` INTEGER NOT NULL,
                        `actualDuration1` INTEGER NOT NULL,
                        `actualDuration2` INTEGER NOT NULL,
                        `actualDuration3` INTEGER NOT NULL,
                        `strike` INTEGER NOT NULL,
                        `aerobicTrainingEffect` INTEGER NOT NULL,
                        `anaerobicTrainingEffect` INTEGER NOT NULL,
                        `recoveryTime` INTEGER NOT NULL,
                        `poolLength` INTEGER NOT NULL,
                        `vo2maxRaw` INTEGER NOT NULL,
                        `maxPressure` INTEGER NOT NULL,
                        `minPressure` INTEGER NOT NULL,
                        `supportedNav` INTEGER NOT NULL,
                        `syncedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`startTimeMillis`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `workout_points` (
                        `workoutStartTimeMillis` INTEGER NOT NULL,
                        `timeMillis` INTEGER NOT NULL,
                        `steps` INTEGER NOT NULL,
                        `calories` INTEGER NOT NULL,
                        `distance` INTEGER NOT NULL,
                        `duration` INTEGER NOT NULL,
                        `bpm` INTEGER NOT NULL,
                        `pace` INTEGER NOT NULL,
                        `speed` INTEGER NOT NULL,
                        `actionPosture` INTEGER NOT NULL,
                        `currentSwolf` INTEGER NOT NULL,
                        `actionCount` INTEGER NOT NULL,
                        `currentDuration` INTEGER NOT NULL,
                        `avgActionRate` INTEGER NOT NULL,
                        `maxActionRate` INTEGER NOT NULL,
                        `currentAvgPace` INTEGER NOT NULL,
                        `consecutiveActionCount` INTEGER NOT NULL,
                        PRIMARY KEY(`workoutStartTimeMillis`, `timeMillis`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_workout_points_workoutStartTimeMillis` " +
                        "ON `workout_points` (`workoutStartTimeMillis`)",
                )
            }
        }

        fun build(context: Context): OpenSolarDatabase =
            Room.databaseBuilder(context, OpenSolarDatabase::class.java, "opensolar.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
