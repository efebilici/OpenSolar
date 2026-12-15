package io.github.efebilici.opensolar.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ExportDevice(
    val name: String?,
    val address: String?,
    val firmware: String?,
)

object ExportData {
    const val SCHEMA_VERSION = 2

    fun json(
        device: ExportDevice,
        sport: List<SportRecordEntity>,
        heartRate: List<HeartRateEntity>,
        sleep: List<SleepRecordEntity>,
        stress: List<StressEntity>,
        spo2: List<Spo2Entity>,
        workouts: List<WorkoutEntity> = emptyList(),
        workoutPoints: List<WorkoutPointEntity> = emptyList(),
        exportedAtMillis: Long = System.currentTimeMillis(),
    ): String {
        val root = JSONObject()
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("exportedAt", Instant.ofEpochMilli(exportedAtMillis).toString())
        root.put("device", JSONObject().apply {
            put("name", device.name ?: JSONObject.NULL)
            put("address", device.address ?: JSONObject.NULL)
            put("firmware", device.firmware ?: JSONObject.NULL)
        })
        root.put("sport", JSONArray().apply {
            sport.sortedBy { it.timeSeconds }.forEach { record ->
                put(JSONObject().apply {
                    put("timeSeconds", record.timeSeconds)
                    put("timeIso", Instant.ofEpochSecond(record.timeSeconds).toString())
                    put("steps", record.steps)
                    put("calories", record.calories)
                    put("distanceMeters", record.distanceMeters)
                    put("durationSeconds", record.durationSeconds)
                })
            }
        })
        root.put("heartRate", JSONArray().apply {
            heartRate.sortedBy { it.timeSeconds }.forEach { record ->
                put(JSONObject().apply {
                    put("timeSeconds", record.timeSeconds)
                    put("timeIso", Instant.ofEpochSecond(record.timeSeconds).toString())
                    put("bpm", record.bpm)
                    put("resting", record.resting)
                })
            }
        })
        root.put("sleep", JSONArray().apply {
            sleep.sortedBy { it.timeSeconds }.forEach { record ->
                put(JSONObject().apply {
                    put("timeSeconds", record.timeSeconds)
                    put("timeIso", Instant.ofEpochSecond(record.timeSeconds).toString())
                    put("state", record.state)
                })
            }
        })
        root.put("stress", JSONArray().apply {
            stress.sortedBy { it.timeSeconds }.forEach { record ->
                put(JSONObject().apply {
                    put("timeSeconds", record.timeSeconds)
                    put("timeIso", Instant.ofEpochSecond(record.timeSeconds).toString())
                    put("stress", record.stress)
                })
            }
        })
        root.put("spo2", JSONArray().apply {
            spo2.sortedBy { it.timeSeconds }.forEach { record ->
                put(JSONObject().apply {
                    put("timeSeconds", record.timeSeconds)
                    put("timeIso", Instant.ofEpochSecond(record.timeSeconds).toString())
                    put("spo2", record.spo2)
                })
            }
        })
        root.put("workouts", JSONArray().apply {
            workouts.sortedBy { it.startTimeMillis }.forEach { record ->
                put(JSONObject().apply {
                    put("startTimeMillis", record.startTimeMillis)
                    put("startTimeIso", Instant.ofEpochMilli(record.startTimeMillis).toString())
                    put("endTimeMillis", record.endTimeMillis)
                    put("endTimeIso", Instant.ofEpochMilli(record.endTimeMillis).toString())
                    put("typeCode", record.typeCode ?: JSONObject.NULL)
                    put("steps", record.steps)
                    put("caloriesMilliKcal", record.caloriesMilliKcal)
                    put("distanceMeters", record.distanceMeters)
                    put("durationSeconds", record.durationSeconds)
                    put("avgBpm", record.avgBpm)
                    put("cadence", record.cadence)
                    put("paceRaw", record.paceRaw)
                    put("speedRaw", record.speedRaw)
                    put("warmupDuration", record.warmupDuration)
                    put("burningDuration", record.burningDuration)
                    put("aerobicDuration", record.aerobicDuration)
                    put("anaerobicDuration", record.anaerobicDuration)
                    put("limitDuration", record.limitDuration)
                    put("restingDuration", record.restingDuration)
                    put("maxBpm", record.maxBpm)
                    put("minBpm", record.minBpm)
                    put("laps", record.laps)
                    put("actionCount", record.actionCount)
                    put("maxConsecutiveActionCount", record.maxConsecutiveActionCount)
                    put("interruptActionCount", record.interruptActionCount)
                    put("actionRate", record.actionRate)
                    put("swolf", record.swolf)
                    put("elevationNow", record.elevationNow)
                    put("elevationGain", record.elevationGain)
                    put("elevationLoss", record.elevationLoss)
                    put("actionPosture", record.actionPosture)
                    put("actualDuration1", record.actualDuration1)
                    put("actualDuration2", record.actualDuration2)
                    put("actualDuration3", record.actualDuration3)
                    put("strike", record.strike)
                    put("aerobicTrainingEffect", record.aerobicTrainingEffect)
                    put("anaerobicTrainingEffect", record.anaerobicTrainingEffect)
                    put("recoveryTime", record.recoveryTime)
                    put("poolLength", record.poolLength)
                    put("vo2maxRaw", record.vo2maxRaw)
                    put("maxPressure", record.maxPressure)
                    put("minPressure", record.minPressure)
                    put("supportedNav", record.supportedNav)
                    put("syncedAtMillis", record.syncedAtMillis)
                })
            }
        })
        root.put("workoutPoints", JSONArray().apply {
            workoutPoints.sortedWith(compareBy({ it.workoutStartTimeMillis }, { it.timeMillis }))
                .forEach { point ->
                    put(JSONObject().apply {
                        put("workoutStartTimeMillis", point.workoutStartTimeMillis)
                        put("timeMillis", point.timeMillis)
                        put("timeIso", Instant.ofEpochMilli(point.timeMillis).toString())
                        put("steps", point.steps)
                        put("calories", point.calories)
                        put("distance", point.distance)
                        put("duration", point.duration)
                        put("bpm", point.bpm)
                        put("pace", point.pace)
                        put("speed", point.speed)
                        put("actionPosture", point.actionPosture)
                        put("currentSwolf", point.currentSwolf)
                        put("actionCount", point.actionCount)
                        put("currentDuration", point.currentDuration)
                        put("avgActionRate", point.avgActionRate)
                        put("maxActionRate", point.maxActionRate)
                        put("currentAvgPace", point.currentAvgPace)
                        put("consecutiveActionCount", point.consecutiveActionCount)
                    })
                }
        })
        root.put("counts", JSONObject().apply {
            put("sport", sport.size)
            put("heartRate", heartRate.size)
            put("sleep", sleep.size)
            put("stress", stress.size)
            put("spo2", spo2.size)
            put("workouts", workouts.size)
            put("workoutPoints", workoutPoints.size)
        })
        return root.toString(2)
    }

    fun csvZip(
        device: ExportDevice,
        sport: List<SportRecordEntity>,
        heartRate: List<HeartRateEntity>,
        sleep: List<SleepRecordEntity>,
        stress: List<StressEntity>,
        spo2: List<Spo2Entity>,
        workouts: List<WorkoutEntity> = emptyList(),
        workoutPoints: List<WorkoutPointEntity> = emptyList(),
        exportedAtMillis: Long = System.currentTimeMillis(),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun add(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(StandardCharsets.UTF_8))
                zip.closeEntry()
            }

            add(
                "metadata.csv",
                buildString {
                    appendLine("key,value")
                    appendLine("schema_version,$SCHEMA_VERSION")
                    appendLine("exported_at,${csv(Instant.ofEpochMilli(exportedAtMillis).toString())}")
                    appendLine("device_name,${csv(device.name.orEmpty())}")
                    appendLine("device_address,${csv(device.address.orEmpty())}")
                    appendLine("firmware,${csv(device.firmware.orEmpty())}")
                },
            )
            add(
                "sport.csv",
                buildString {
                    appendLine("time_seconds,time_iso,steps,calories,distance_meters,duration_seconds")
                    sport.sortedBy { it.timeSeconds }.forEach { record ->
                        appendLine(
                            "${record.timeSeconds},${Instant.ofEpochSecond(record.timeSeconds)}," +
                                "${record.steps},${record.calories},${record.distanceMeters}," +
                                "${record.durationSeconds}",
                        )
                    }
                },
            )
            add(
                "heart_rate.csv",
                buildString {
                    appendLine("time_seconds,time_iso,bpm,resting")
                    heartRate.sortedBy { it.timeSeconds }.forEach { record ->
                        appendLine(
                            "${record.timeSeconds},${Instant.ofEpochSecond(record.timeSeconds)}," +
                                "${record.bpm},${record.resting}",
                        )
                    }
                },
            )
            add(
                "sleep.csv",
                buildString {
                    appendLine("time_seconds,time_iso,state")
                    sleep.sortedBy { it.timeSeconds }.forEach { record ->
                        appendLine(
                            "${record.timeSeconds},${Instant.ofEpochSecond(record.timeSeconds)}," +
                                record.state,
                        )
                    }
                },
            )
            add(
                "stress.csv",
                buildString {
                    appendLine("time_seconds,time_iso,stress")
                    stress.sortedBy { it.timeSeconds }.forEach { record ->
                        appendLine(
                            "${record.timeSeconds},${Instant.ofEpochSecond(record.timeSeconds)}," +
                                record.stress,
                        )
                    }
                },
            )
            add(
                "spo2.csv",
                buildString {
                    appendLine("time_seconds,time_iso,spo2")
                    spo2.sortedBy { it.timeSeconds }.forEach { record ->
                        appendLine(
                            "${record.timeSeconds},${Instant.ofEpochSecond(record.timeSeconds)}," +
                                record.spo2,
                        )
                    }
                },
            )
            add(
                "workouts.csv",
                buildString {
                    appendLine(
                        "start_time_millis,start_time_iso,end_time_millis,end_time_iso," +
                            "type_code,steps,calories_milli_kcal,distance_meters,duration_seconds," +
                            "avg_bpm,cadence,pace_raw,speed_raw,warmup_duration,burning_duration," +
                            "aerobic_duration,anaerobic_duration,limit_duration,resting_duration," +
                            "max_bpm,min_bpm,laps,action_count,max_consecutive_action_count," +
                            "interrupt_action_count,action_rate,swolf,elevation_now,elevation_gain," +
                            "elevation_loss,action_posture,actual_duration_1,actual_duration_2," +
                            "actual_duration_3,strike,aerobic_training_effect," +
                            "anaerobic_training_effect,recovery_time,pool_length,vo2max_raw," +
                            "max_pressure,min_pressure,supported_nav,synced_at_millis",
                    )
                    workouts.sortedBy { it.startTimeMillis }.forEach { record ->
                        appendLine(
                            csvLine(
                                record.startTimeMillis,
                                Instant.ofEpochMilli(record.startTimeMillis),
                                record.endTimeMillis,
                                Instant.ofEpochMilli(record.endTimeMillis),
                                record.typeCode,
                                record.steps,
                                record.caloriesMilliKcal,
                                record.distanceMeters,
                                record.durationSeconds,
                                record.avgBpm,
                                record.cadence,
                                record.paceRaw,
                                record.speedRaw,
                                record.warmupDuration,
                                record.burningDuration,
                                record.aerobicDuration,
                                record.anaerobicDuration,
                                record.limitDuration,
                                record.restingDuration,
                                record.maxBpm,
                                record.minBpm,
                                record.laps,
                                record.actionCount,
                                record.maxConsecutiveActionCount,
                                record.interruptActionCount,
                                record.actionRate,
                                record.swolf,
                                record.elevationNow,
                                record.elevationGain,
                                record.elevationLoss,
                                record.actionPosture,
                                record.actualDuration1,
                                record.actualDuration2,
                                record.actualDuration3,
                                record.strike,
                                record.aerobicTrainingEffect,
                                record.anaerobicTrainingEffect,
                                record.recoveryTime,
                                record.poolLength,
                                record.vo2maxRaw,
                                record.maxPressure,
                                record.minPressure,
                                record.supportedNav,
                                record.syncedAtMillis,
                            ),
                        )
                    }
                },
            )
            add(
                "workout_points.csv",
                buildString {
                    appendLine(
                        "workout_start_time_millis,workout_start_time_iso,time_millis,time_iso," +
                            "steps,calories,distance,duration,bpm,pace,speed,action_posture," +
                            "current_swolf,action_count,current_duration,avg_action_rate," +
                            "max_action_rate,current_avg_pace,consecutive_action_count",
                    )
                    workoutPoints
                        .sortedWith(compareBy({ it.workoutStartTimeMillis }, { it.timeMillis }))
                        .forEach { point ->
                            appendLine(
                                csvLine(
                                    point.workoutStartTimeMillis,
                                    Instant.ofEpochMilli(point.workoutStartTimeMillis),
                                    point.timeMillis,
                                    Instant.ofEpochMilli(point.timeMillis),
                                    point.steps,
                                    point.calories,
                                    point.distance,
                                    point.duration,
                                    point.bpm,
                                    point.pace,
                                    point.speed,
                                    point.actionPosture,
                                    point.currentSwolf,
                                    point.actionCount,
                                    point.currentDuration,
                                    point.avgActionRate,
                                    point.maxActionRate,
                                    point.currentAvgPace,
                                    point.consecutiveActionCount,
                                ),
                            )
                        }
                },
            )
        }
        return out.toByteArray()
    }

    fun csv(value: String): String {
        if (value.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    private fun csvLine(vararg values: Any?): String =
        values.joinToString(",") { value -> if (value == null) "" else csv(value.toString()) }
}
