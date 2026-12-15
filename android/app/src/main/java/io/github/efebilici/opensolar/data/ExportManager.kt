package io.github.efebilici.opensolar.data

import android.content.Context
import android.net.Uri
import io.github.efebilici.opensolar.ble.WatchSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ExportManager(
    context: Context,
    private val dao: HealthDao,
    private val session: WatchSession,
) {
    private val appContext = context.applicationContext

    suspend fun exportJson(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val device = session.device.value
            val content = ExportData.json(
                device = ExportDevice(device.name, device.address, device.firmware),
                sport = dao.allSport(),
                heartRate = dao.allHeartRate(),
                sleep = dao.allSleep(),
                stress = dao.allStress(),
                spo2 = dao.allSpo2(),
                workouts = dao.allWorkouts(),
                workoutPoints = dao.allWorkoutPoints(),
            )
            write(uri, content.toByteArray(Charsets.UTF_8))
        }
    }

    suspend fun exportCsvZip(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val device = session.device.value
            val content = ExportData.csvZip(
                device = ExportDevice(device.name, device.address, device.firmware),
                sport = dao.allSport(),
                heartRate = dao.allHeartRate(),
                sleep = dao.allSleep(),
                stress = dao.allStress(),
                spo2 = dao.allSpo2(),
                workouts = dao.allWorkouts(),
                workoutPoints = dao.allWorkoutPoints(),
            )
            write(uri, content)
        }
    }

    private fun write(uri: Uri, bytes: ByteArray) {
        val stream = appContext.contentResolver.openOutputStream(uri)
            ?: error("Could not open the selected file")
        stream.use { it.write(bytes) }
    }
}
