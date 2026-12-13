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

    private fun json(exportedAt: Long = 1_700_000_000_000) = ExportData.json(
        device = device,
        sport = sport,
        heartRate = heartRate,
        sleep = sleep,
        stress = stress,
        spo2 = spo2,
        exportedAtMillis = exportedAt,
    )

    private fun zip() = ExportData.csvZip(
        device = device,
        sport = sport,
        heartRate = heartRate,
        sleep = sleep,
        stress = stress,
        spo2 = spo2,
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
        assertEquals(1, root.getInt("schemaVersion"))
        assertEquals("2023-11-14T22:13:20Z", root.getString("exportedAt"))
        assertEquals("Watch, \"Pro\"", root.getJSONObject("device").getString("name"))
        assertEquals("V1.0.0", root.getJSONObject("device").getString("firmware"))
        assertEquals(1, root.getJSONObject("counts").getInt("sport"))
        assertEquals(1, root.getJSONObject("counts").getInt("heartRate"))
        val sportRecord = root.getJSONArray("sport").getJSONObject(0)
        assertEquals(123L, sportRecord.getLong("steps"))
        assertEquals("2023-11-14T22:13:20Z", sportRecord.getString("timeIso"))
        assertEquals(90, root.getJSONArray("heartRate").getJSONObject(0).getInt("bpm"))
        assertEquals(98, root.getJSONArray("spo2").getJSONObject(0).getInt("spo2"))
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
            ),
            entries.keys,
        )
        assertTrue(entries.getValue("metadata.csv").contains("schema_version,1"))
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
        assertTrue(root.getJSONObject("device").isNull("name"))
    }
}
