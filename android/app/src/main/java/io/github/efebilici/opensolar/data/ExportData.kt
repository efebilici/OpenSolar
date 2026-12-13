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
    const val SCHEMA_VERSION = 1

    fun json(
        device: ExportDevice,
        sport: List<SportRecordEntity>,
        heartRate: List<HeartRateEntity>,
        sleep: List<SleepRecordEntity>,
        stress: List<StressEntity>,
        spo2: List<Spo2Entity>,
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
        root.put("counts", JSONObject().apply {
            put("sport", sport.size)
            put("heartRate", heartRate.size)
            put("sleep", sleep.size)
            put("stress", stress.size)
            put("spo2", spo2.size)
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
        }
        return out.toByteArray()
    }

    fun csv(value: String): String {
        if (value.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }
}
