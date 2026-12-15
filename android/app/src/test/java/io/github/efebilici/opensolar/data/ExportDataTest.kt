package io.github.efebilici.opensolar.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class ExportDataTest {

    private val device = ExportDevice(
        name = "Watch, \"Pro\"",
        address = "AA:BB",
        firmware = "V1.0.0",
    )
    private val sport = listOf(SportRecordEntity(1_700_000_000, 123, 10, 100, 60))
    private val heartRate = listOf(HeartRateEntity(1_700_000_100, 90, false))
    private val sleep = listOf(SleepRecordEntity(1_700_000_200, 1))
    private val stress = listOf(StressEntity(1_700_000_300, 40))
    private val spo2 = listOf(Spo2Entity(1_700_000_400, 98))
    private val workouts = listOf(
        WorkoutEntity(
            startTimeMillis = 1_700_000_000_000,
            endTimeMillis = 1_700_000_259_000,
            typeCode = 13,
            steps = 58,
            caloriesMilliKcal = 25_000,
            distanceMeters = 72,
            durationSeconds = 259,
            avgBpm = 99,
            cadence = 13,
            paceRaw = 3597,
            speedRaw = 100,
            warmupDuration = 16,
            burningDuration = 0,
            aerobicDuration = 0,
            anaerobicDuration = 0,
            limitDuration = 0,
            restingDuration = 8,
            maxBpm = 114,
            minBpm = 68,
            laps = 0,
            actionCount = 0,
            maxConsecutiveActionCount = 0,
            interruptActionCount = 0,
            actionRate = 0,
            swolf = 0,
            elevationNow = 0,
            elevationGain = 0,
            elevationLoss = 0,
            actionPosture = 0,
            actualDuration1 = 0,
            actualDuration2 = 0,
            actualDuration3 = 0,
            strike = 0,
            aerobicTrainingEffect = 0,
            anaerobicTrainingEffect = 0,
            recoveryTime = 0,
            poolLength = 0,
            vo2maxRaw = 0,
            maxPressure = 0,
            minPressure = 0,
            supportedNav = true,
            syncedAtMillis = 1_700_000_300_000,
        ),
    )
    private val workoutPoints = listOf(
        WorkoutPointEntity(
            workoutStartTimeMillis = 1_700_000_000_000,
            timeMillis = 1_700_000_010_000,
            steps = 1,
            calories = 500,
            distance = 2,
            duration = 10,
            bpm = 68,
            pace = 627,
            speed = 80,
            actionPosture = 0,
            currentSwolf = 0,
            actionCount = 0,
            currentDuration = 0,
            avgActionRate = 0,
            maxActionRate = 0,
            currentAvgPace = 0,
            consecutiveActionCount = 0,
        ),
    )

    private fun json(exportedAt: Long = 1_700_000_000_000) = ExportData.json(
        device = device,
        sport = sport,
        heartRate = heartRate,
        sleep = sleep,
        stress = stress,
        spo2 = spo2,
        workouts = workouts,
        workoutPoints = workoutPoints,
        exportedAtMillis = exportedAt,
    )

    private fun zip() = ExportData.csvZip(
        device = device,
        sport = sport,
        heartRate = heartRate,
        sleep = sleep,
        stress = stress,
        spo2 = spo2,
        workouts = workouts,
        workoutPoints = workoutPoints,
        exportedAtMillis = 1_700_000_000_000,
    )

    private fun unzip(bytes: ByteArray): Map<String, String> {
        val entries = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return entries
    }

    @Test
    fun jsonContainsMetadataAndRecords() {
        val root = JSONObject(json())
        assertEquals(2, root.getInt("schemaVersion"))
        assertEquals("2023-11-14T22:13:20Z", root.getString("exportedAt"))
        assertEquals("Watch, \"Pro\"", root.getJSONObject("device").getString("name"))
        assertEquals("V1.0.0", root.getJSONObject("device").getString("firmware"))
        assertEquals(1, root.getJSONObject("counts").getInt("sport"))
        assertEquals(1, root.getJSONObject("counts").getInt("heartRate"))
        assertEquals(1, root.getJSONObject("counts").getInt("workouts"))
        assertEquals(1, root.getJSONObject("counts").getInt("workoutPoints"))
        val sportRecord = root.getJSONArray("sport").getJSONObject(0)
        assertEquals(123L, sportRecord.getLong("steps"))
        assertEquals("2023-11-14T22:13:20Z", sportRecord.getString("timeIso"))
        assertEquals(90, root.getJSONArray("heartRate").getJSONObject(0).getInt("bpm"))
        assertEquals(98, root.getJSONArray("spo2").getJSONObject(0).getInt("spo2"))

        val workout = root.getJSONArray("workouts").getJSONObject(0)
        assertEquals(1_700_000_000_000L, workout.getLong("startTimeMillis"))
        assertEquals("2023-11-14T22:13:20Z", workout.getString("startTimeIso"))
        assertEquals(13, workout.getInt("typeCode"))
        assertEquals(25_000L, workout.getLong("caloriesMilliKcal"))
        assertEquals(99, workout.getInt("avgBpm"))
        assertTrue(workout.getBoolean("supportedNav"))

        val point = root.getJSONArray("workoutPoints").getJSONObject(0)
        assertEquals(1_700_000_000_000L, point.getLong("workoutStartTimeMillis"))
        assertEquals("2023-11-14T22:13:30Z", point.getString("timeIso"))
        assertEquals(68, point.getInt("bpm"))
        assertEquals(627, point.getInt("pace"))
    }

    @Test
    fun csvZipContainsAllDatasets() {
        val entries = unzip(zip())
        assertEquals(
            setOf(
                "metadata.csv",
                "sport.csv",
                "heart_rate.csv",
                "sleep.csv",
                "stress.csv",
                "spo2.csv",
                "workouts.csv",
                "workout_points.csv",
            ),
            entries.keys,
        )
        assertTrue(entries.getValue("metadata.csv").contains("schema_version,2"))
        assertTrue(entries.getValue("metadata.csv").contains("device_name,\"Watch, \"\"Pro\"\"\""))
        assertTrue(
            entries.getValue("sport.csv").contains(
                "time_seconds,time_iso,steps,calories,distance_meters,duration_seconds",
            ),
        )
        assertTrue(
            entries.getValue("sport.csv").contains(
                "1700000000,2023-11-14T22:13:20Z,123,10,100,60",
            ),
        )
        assertTrue(entries.getValue("heart_rate.csv").contains(",90,false"))
        assertTrue(entries.getValue("sleep.csv").contains(",1"))
        assertTrue(entries.getValue("stress.csv").contains(",40"))
        assertTrue(entries.getValue("spo2.csv").contains(",98"))

        val workoutCsv = entries.getValue("workouts.csv")
        assertTrue(
            workoutCsv.contains(
                "start_time_millis,start_time_iso,end_time_millis,end_time_iso,type_code",
            ),
        )
        assertTrue(
            workoutCsv.contains(
                "1700000000000,2023-11-14T22:13:20Z,1700000259000,2023-11-14T22:17:39Z," +
                    "13,58,25000,72,259,99,13,3597,100,16,0,0,0,0,8,114,68,",
            ),
        )
        assertTrue(
            workoutCsv.contains(
                "0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,true,1700000300000",
            ),
        )

        val pointCsv = entries.getValue("workout_points.csv")
        assertTrue(
            pointCsv.contains(
                "workout_start_time_millis,workout_start_time_iso,time_millis,time_iso,",
            ),
        )
        assertTrue(
            pointCsv.contains(
                "1700000000000,2023-11-14T22:13:20Z,1700000010000,2023-11-14T22:13:30Z," +
                    "1,500,2,10,68,627,80,",
            ),
        )
    }

    @Test
    fun csvEscaping() {
        assertEquals("plain", ExportData.csv("plain"))
        assertEquals("\"a,b\"", ExportData.csv("a,b"))
        assertEquals("\"a\"\"b\"", ExportData.csv("a\"b"))
        assertEquals("\"a\nb\"", ExportData.csv("a\nb"))
    }

    @Test
    fun emptyExportIsStillValid() {
        val empty = ExportData.json(
            device = ExportDevice(null, null, null),
            sport = emptyList(),
            heartRate = emptyList(),
            sleep = emptyList(),
            stress = emptyList(),
            spo2 = emptyList(),
        )
        val root = JSONObject(empty)
        assertEquals(0, root.getJSONObject("counts").getInt("sport"))
        assertEquals(0, root.getJSONObject("counts").getInt("workouts"))
        assertEquals(0, root.getJSONObject("counts").getInt("workoutPoints"))
        assertTrue(root.getJSONObject("device").isNull("name"))
    }
}
