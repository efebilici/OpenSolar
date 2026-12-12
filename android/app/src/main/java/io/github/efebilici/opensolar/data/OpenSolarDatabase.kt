package io.github.efebilici.opensolar.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SportRecordEntity::class,
        HeartRateEntity::class,
        SleepRecordEntity::class,
        StressEntity::class,
        Spo2Entity::class,
        SyncStateEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class OpenSolarDatabase : RoomDatabase() {
    abstract fun healthDao(): HealthDao

    companion object {
        fun build(context: Context): OpenSolarDatabase =
            Room.databaseBuilder(context, OpenSolarDatabase::class.java, "opensolar.db")
                .build()
    }
}
