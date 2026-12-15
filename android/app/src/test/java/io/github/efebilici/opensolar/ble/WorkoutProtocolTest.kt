package io.github.efebilici.opensolar.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class WorkoutProtocolTest {

    private val startSeconds = 1_797_033_600L
    private val endSeconds = 1_797_120_000L
    private val startMillis = startSeconds * 1000L
    private val endMillis = endSeconds * 1000L

    private fun hex(value: String): ByteArray =
        value.split(" ").filter { it.isNotBlank() }.map { it.toInt(16).toByte() }.toByteArray()

    private fun ByteArray.hex(): String = joinToString(" ") { "%02X".format(it) }

    private fun varints(vararg pairs: Pair<Int, Long>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((key, value) in pairs) {
            writeVarint(out, key.toLong())
            writeVarint(out, value)
        }
        return out.toByteArray()
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var remaining = value
        while (remaining >= 0x80L) {
            out.write(((remaining and 0x7FL) or 0x80L).toInt())
            remaining = remaining ushr 7
        }
        out.write(remaining.toInt())
    }

    @Test
    fun requestFramesMatchCapturedShape() {
        assertEquals(
            "6F BE 70 15 00 00 07 08 80 8E 1C 6B 00 E0 1D 6B " +
                "08 08 80 8E 1C 6B 00 E0 1D 6B 8F",
            WorkoutProtocol.countRequest(startMillis, endMillis).hex(),
        )
        assertEquals(
            "6F BE 70 0B 00 07 07 08 80 8E 1C 6B 00 E0 1D 6B 8F",
            WorkoutProtocol.sessionsRequest(startMillis, endMillis).hex(),
        )
        assertEquals(
            "6F BE 70 0B 00 08 08 08 80 8E 1C 6B 00 E0 1D 6B 8F",
            WorkoutProtocol.pointsRequest(startMillis, endMillis).hex(),
        )
    }

    @Test
    fun countParserReadsBothFrameCounts() {
        assertEquals(
            WorkoutProtocol.WorkoutCount(sessionFrames = 3, pointFrames = 5),
            WorkoutProtocol.parseCount(hex("07 02 03 00 08 02 05 00")),
        )
        assertEquals(
            WorkoutProtocol.WorkoutCount(sessionFrames = 305_419_896, pointFrames = 2),
            WorkoutProtocol.parseCount(hex("07 04 78 56 34 12 08 01 02")),
        )
        assertEquals(
            WorkoutProtocol.WorkoutCount(sessionFrames = 0, pointFrames = 5),
            WorkoutProtocol.parseCount(hex("08 02 05 00")),
        )
        assertNull(WorkoutProtocol.parseCount(hex("01 02 00 00")))
        assertNull(WorkoutProtocol.parseCount(hex("07 02 03")))
    }

    @Test
    fun sessionParserReadsSummaryKeysAndMultipleSessions() {
        val first = varints(
            16 to startSeconds,
            17 to 1_797_034_200L,
            18 to 2L,
            19 to 1200L,
            20 to 45_000L,
            21 to 2000L,
            22 to 600L,
            23 to 145L,
            24 to 170L,
            25 to 330L,
            26 to 12L,
            33 to 178L,
            34 to 120L,
            42 to 5L,
            43 to 100L,
            44 to 20L,
            45 to 3L,
            46 to 55L,
            47 to 30L,
            67 to 10L,
            68 to 12L,
            69 to 4L,
            70 to 1L,
            71 to 30L,
            72 to 20L,
            73 to 10L,
            74 to 95L,
            75 to 3L,
            76 to 1L,
            77 to 600L,
            78 to 172L,
            79 to 25L,
            80 to 4500L,
            82 to 120L,
            83 to 80L,
            87 to 1L,
            99 to 123L,
        )
        val second = varints(
            16 to 1_797_040_000L,
            17 to 1_797_040_300L,
            18 to 9L,
            19 to 300L,
            22 to 300L,
            23 to 110L,
            33 to 130L,
            34 to 95L,
            87 to 0L,
        )
        val records = WorkoutProtocol.parseSessionPayload(first + second)
        assertEquals(2, records.size)

        val a = records[0]
        assertEquals(startMillis, a.startTimeMillis)
        assertEquals(1_797_034_200_000L, a.endTimeMillis)
        assertEquals(2, a.typeCode)
        assertEquals(1200L, a.steps)
        assertEquals(45_000L, a.caloriesMilliKcal)
        assertEquals(2000L, a.distanceMeters)
        assertEquals(600L, a.durationSeconds)
        assertEquals(145, a.avgBpm)
        assertEquals(172, a.cadence)
        assertEquals(330L, a.paceRaw)
        assertEquals(12L, a.speedRaw)
        assertEquals(178, a.maxBpm)
        assertEquals(120, a.minBpm)
        assertEquals(5, a.laps)
        assertEquals(100, a.actionCount)
        assertEquals(20, a.maxConsecutiveActionCount)
        assertEquals(3, a.interruptActionCount)
        assertEquals(55, a.actionRate)
        assertEquals(30, a.swolf)
        assertEquals(10, a.elevationNow)
        assertEquals(12, a.elevationGain)
        assertEquals(4, a.elevationLoss)
        assertEquals(1, a.actionPosture)
        assertEquals(30, a.actualDuration1)
        assertEquals(20, a.actualDuration2)
        assertEquals(10, a.actualDuration3)
        assertEquals(95, a.strike)
        assertEquals(3, a.aerobicTrainingEffect)
        assertEquals(1, a.anaerobicTrainingEffect)
        assertEquals(600, a.recoveryTime)
        assertEquals(25, a.poolLength)
        assertEquals(4500, a.vo2maxRaw)
        assertEquals(120, a.maxPressure)
        assertEquals(80, a.minPressure)
        assertTrue(a.supportedNav)

        val b = records[1]
        assertEquals(1_797_040_000_000L, b.startTimeMillis)
        assertEquals(1_797_040_300_000L, b.endTimeMillis)
        assertEquals(9, b.typeCode)
        assertEquals(300L, b.steps)
        assertEquals(300L, b.durationSeconds)
        assertEquals(110, b.avgBpm)
        assertEquals(130, b.maxBpm)
        assertEquals(95, b.minBpm)
        assertFalse(b.supportedNav)
    }

    @Test
    fun sessionsAreSortedByEndTimeAcrossFrames() {
        val first = varints(
            16 to startSeconds,
            17 to 1_797_034_200L,
            18 to 2L,
        )
        val second = varints(
            16 to 1_797_039_000L,
            17 to 1_797_039_300L,
            18 to 9L,
        )
        val sorted = WorkoutProtocol.parseSessions(listOf(second, first))
        assertEquals(2, sorted.size)
        assertEquals(2, sorted[0].typeCode)
        assertEquals(9, sorted[1].typeCode)
    }

    @Test
    fun sessionKeysBeforeFirstRecordAreIgnored() {
        val payload = varints(
            19 to 99L,
            99 to 1L,
            16 to startSeconds,
            17 to 1_797_034_200L,
            18 to 2L,
        )
        val records = WorkoutProtocol.parseSessionPayload(payload)
        assertEquals(1, records.size)
        assertEquals(startMillis, records[0].startTimeMillis)
        assertEquals(0L, records[0].steps)
        assertEquals(2, records[0].typeCode)
    }

    @Test
    fun pointParserHandlesDeltasMetricsAndDefaults() {
        val payload = varints(
            0 to startSeconds,
            3 to 10L,
            4 to 2000L,
            5 to 100L,
            6 to 60L,
            7 to 120L,
            8 to 330L,
            9 to 300L,
            57 to 1L,
            58 to 30L,
            59 to 2L,
            60 to 60L,
            61 to 20L,
            62 to 25L,
            63 to 340L,
            64 to 3L,
            1 to 5L,
            3 to 20L,
            7 to 130L,
            2 to 3L,
            3 to 5L,
            7 to 110L,
        )
        val points = WorkoutProtocol.parsePointPayload(payload)
        assertEquals(3, points.size)

        val first = points[0]
        assertEquals(startMillis, first.timeMillis)
        assertEquals(10L, first.steps)
        assertEquals(2000L, first.calories)
        assertEquals(100L, first.distance)
        assertEquals(60L, first.duration)
        assertEquals(120, first.bpm)
        assertEquals(330, first.pace)
        assertEquals(300, first.speed)
        assertEquals(1, first.actionPosture)
        assertEquals(30, first.currentSwolf)
        assertEquals(2, first.actionCount)
        assertEquals(60, first.currentDuration)
        assertEquals(20, first.avgActionRate)
        assertEquals(25, first.maxActionRate)
        assertEquals(340, first.currentAvgPace)
        assertEquals(3, first.consecutiveActionCount)

        val second = points[1]
        assertEquals(startMillis + 5000L, second.timeMillis)
        assertEquals(20L, second.steps)
        assertEquals(130, second.bpm)
        assertEquals(-255L, second.calories)
        assertEquals(-255L, second.distance)
        assertEquals(-255L, second.duration)
        assertEquals(-255, second.pace)
        assertEquals(-255, second.speed)

        val third = points[2]
        assertEquals(startMillis - 3000L, third.timeMillis)
        assertEquals(5L, third.steps)
        assertEquals(110, third.bpm)
    }

    @Test
    fun pointsAreSortedByTimeAcrossFrames() {
        val later = varints(0 to startSeconds, 7 to 120L)
        val earlier = varints(0 to startSeconds - 60L, 7 to 100L)
        val sorted = WorkoutProtocol.parsePoints(listOf(later, earlier))
        assertEquals(2, sorted.size)
        assertEquals(startMillis - 60_000L, sorted[0].timeMillis)
        assertEquals(100, sorted[0].bpm)
        assertEquals(startMillis, sorted[1].timeMillis)
    }

    @Test
    fun gpsMarkerDiscardsPairedWorkoutPoint() {
        val payload = varints(
            0 to startSeconds,
            3 to 10L,
            7 to 120L,
            36 to 1L,
            37 to 40_000_000L,
            38 to 32_000_000L,
            1 to 5L,
            3 to 20L,
            7 to 130L,
        )
        val points = WorkoutProtocol.parsePointPayload(payload)
        assertEquals(1, points.size)
        assertEquals(startMillis + 5000L, points[0].timeMillis)
        assertEquals(20L, points[0].steps)
        assertEquals(130, points[0].bpm)
    }

    @Test
    fun parserPreservesRawBpmSentinelAndTruncatedInputIsSafe() {
        val payload = varints(0 to startSeconds, 7 to 255L)
        val points = WorkoutProtocol.parsePointPayload(payload)
        assertEquals(1, points.size)
        assertEquals(255, points[0].bpm)

        assertTrue(WorkoutProtocol.parsePointPayload(byteArrayOf(0x80.toByte())).isEmpty())
        assertTrue(WorkoutProtocol.parseSessionPayload(byteArrayOf(0x80.toByte())).isEmpty())
    }

    @Test
    fun capturedLs18WorkoutParsesAndMergesByTime() {
        assertEquals(
            WorkoutProtocol.WorkoutCount(sessionFrames = 1, pointFrames = 4),
            WorkoutProtocol.parseCount(hex("07 02 01 00 08 02 04 00")),
        )

        val sessionPayload = hex(
            "00 80 FD 81 D9 06 10 80 FD 81 D9 06 11 85 FF 81 D9 06 12 0D 13 3A " +
                "14 A8 C3 01 15 48 16 83 02 17 63 18 0D 19 8D 1C 1A 64 1B 10 " +
                "1C 00 1D 00 1E 00 1F 00 20 08 21 72 22 44",
        )
        val sessions = WorkoutProtocol.parseSessionPayload(sessionPayload)
        assertEquals(1, sessions.size)
        val s = sessions[0]
        assertEquals(1_797_291_648_000L, s.startTimeMillis)
        assertEquals(1_797_291_909_000L, s.endTimeMillis)
        assertEquals(13, s.typeCode)
        assertEquals(58L, s.steps)
        assertEquals(25_000L, s.caloriesMilliKcal)
        assertEquals(72L, s.distanceMeters)
        assertEquals(259L, s.durationSeconds)
        assertEquals(99, s.avgBpm)
        assertEquals(13, s.cadence)
        assertEquals(3597L, s.paceRaw)
        assertEquals(100L, s.speedRaw)
        assertEquals(16L, s.warmupDuration)
        assertEquals(8L, s.restingDuration)
        assertEquals(114, s.maxBpm)
        assertEquals(68, s.minBpm)

        val pointPayloads = listOf(
            hex(
                "00 80 E8 F4 D8 06 07 00 01 0A 07 5B 01 14 07 61 01 25 07 00 " +
                    "01 2F 07 5F 01 39 07 60 01 43 07 5C 01 8A 95 0D 07 00 01 94 95 0D " +
                    "07 44 01 9E 95 0D 07 4D 01 A8 95 0D 07 4D 01 B2 95 0D 07 53 " +
                    "01 BC 95 0D 07 62 01 C6 95 0D 07 64 01 D0 95 0D 07 66 01 DA 95 0D " +
                    "07 69 01 E4 95 0D 07 72 01 EE 95 0D 07 72 01 F8 95 0D 07 6F " +
                    "01 82 96 0D 07 6C",
            ),
            hex(
                "00 8C FE 81 D9 06 07 67 01 0A 07 61 01 14 07 59 01 1E 07 68 " +
                    "01 28 07 65 01 32 07 69 01 3C 07 69 01 46 07 6A 01 50 07 6F " +
                    "01 5A 07 67 01 64 07 67 01 6E 07 60 02 8C 96 0D 08 00 02 82 96 0D " +
                    "08 00 02 F8 95 0D 08 00 02 E7 95 0D 08 E3 03 02 DD 95 0D 08 E3 03 " +
                    "02 D3 95 0D 08 B7 06 02 C9 95 0D 08 9C 08 02 82 01 08 DF 03",
            ),
            hex(
                "00 94 FD 81 D9 06 08 F3 04 01 0A 08 F3 04 01 14 08 B5 05 01 1E " +
                    "08 89 04 01 28 08 89 04 01 32 08 00 01 3C 08 00 01 46 08 00 01 50 " +
                    "08 00 01 5A 08 00 01 64 08 00 01 6E 08 00 01 78 08 00 01 82 01 " +
                    "08 00 01 8C 01 08 00 01 96 01 08 00 01 A0 01 08 00 01 AA 01 " +
                    "08 00 01 B4 01 08 00 01 BE 01 08 00",
            ),
            hex("00 DC FE 81 D9 06 08 00 01 0A 08 00 01 14 08 00 01 1E 08 00"),
        )

        val raw = WorkoutProtocol.parsePoints(pointPayloads)
        assertEquals(64, raw.size)
        val merged = WorkoutProtocol.mergePointsByTime(raw)
        assertEquals(32, merged.size)

        val inSession = merged.filter {
            it.timeMillis in s.startTimeMillis..s.endTimeMillis
        }
        assertEquals(25, inSession.size)
        assertEquals(7, merged.size - inSession.size)

        val first = inSession[0]
        assertEquals(1_797_291_658_000L, first.timeMillis)
        assertEquals(0, first.bpm)
        assertEquals(479, first.pace)

        val second = inSession[1]
        assertEquals(1_797_291_668_000L, second.timeMillis)
        assertEquals(68, second.bpm)
        assertEquals(627, second.pace)

        val peak = inSession.first { it.timeMillis == 1_797_291_748_000L }
        assertEquals(114, peak.bpm)
        assertEquals(0, peak.pace)
    }
}
