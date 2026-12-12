package com.cse317.haylou.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RawProtocolTest {

    private fun hex(value: String): ByteArray =
        value.split(" ").filter { it.isNotBlank() }.map { it.toInt(16).toByte() }.toByteArray()

    private fun ByteArray.hex(): String = joinToString(" ") { "%02X".format(it) }

    @Test
    fun batteryFrame() {
        assertEquals("6F 08 70 01 00 00 8F", RawProtocol.battery().hex())
    }

    @Test
    fun bindStateFrame() {
        assertEquals("6F 94 71 01 00 00 8F", RawProtocol.bindState().hex())
    }

    @Test
    fun heartRateFrame() {
        assertEquals("6F 62 70 01 00 01 8F", RawProtocol.newestHeartRate().hex())
    }

    @Test
    fun sportRequestFrames() {
        val start = 1_700_000_000_000L
        val end = 1_700_003_600_000L
        assertEquals(
            "6F BE 70 0B 00 00 01 08 00 F1 53 65 10 FF 53 65 8F",
            RawProtocol.sportCount(start, end).hex(),
        )
        assertEquals(
            "6F BE 70 0B 00 01 01 08 00 F1 53 65 10 FF 53 65 8F",
            RawProtocol.sportData(start, end).hex(),
        )
    }

    @Test
    fun sportCountsParse() {
        val counts = RawProtocol.sportCounts(hex("01 02 05 00 02 02 07 00"))
        assertEquals(5, counts?.first)
        assertEquals(7, counts?.second)
    }

    @Test
    fun sportStepsParse() {
        // pairs: (key=0, time=1000), (key=3, steps=20), (key=3, steps=30), (key=4, calories=10)
        val payload = hex("00 E8 07 03 14 03 1E 04 0A")
        assertEquals(50L, RawProtocol.sumSportSteps(payload))
    }

    @Test
    fun extractRawFrame() {
        val frame = RawProtocol.battery()
        val result = RawProtocol.extractFrames(frame)
        assertEquals(1, result.frames.size)
        assertTrue(result.remainder.isEmpty())
        assertTrue(result.frames[0].contentEquals(frame))
    }

    @Test
    fun splitRawFrameIsBuffered() {
        val frame = RawProtocol.battery()
        val first = RawProtocol.extractFrames(frame.copyOfRange(0, 3))
        assertTrue(first.frames.isEmpty())
        assertEquals(3, first.remainder.size)
        val second = RawProtocol.extractFrames(first.remainder + frame.copyOfRange(3, frame.size))
        assertEquals(1, second.frames.size)
    }

    @Test
    fun describeRawFrame() {
        val description = RawProtocol.describe(hex("6F 08 80 02 00 01 4E 8F"))
        assertTrue(description.contains("08 80"))
        assertTrue(description.contains("01 4E"))
    }

    @Test
    fun batteryPercentHeuristic() {
        assertEquals(78, RawProtocol.batteryPercent(hex("6F 08 70 02 00 01 4E 8F")))
    }
}
