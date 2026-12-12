package io.github.efebilici.opensolar.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    private fun hex(value: String): ByteArray =
        value.split(" ").filter { it.isNotBlank() }.map { it.toInt(16).toByte() }.toByteArray()

    private fun ByteArray.hex(): String = joinToString(" ") { "%02X".format(it) }

    @Test
    fun crcKnownVector() {
        assertEquals(0x29B1, Protocol.crc16CcittFalse("123456789".toByteArray()))
    }

    @Test
    fun batteryPayloadMatchesGeneratedJava() {
        val payload = Protocol.buildHlCmds(
            Protocol.CMD_GET_POWER_VALUE,
            seconds = 1700000000L,
            timezoneHours = 3,
        )
        assertEquals("08 15 10 00 18 80 E2 CF AA 06 E8 02 03", payload.hex())
    }

    @Test
    fun heartRatePayloadMatchesGeneratedJava() {
        val payload = Protocol.buildHlCmds(
            Protocol.CMD_GET_REALTIME_HR,
            seconds = 1700000000L,
            timezoneHours = 3,
            hrDuration = 10,
        )
        assertEquals("08 23 10 00 18 80 E2 CF AA 06 A2 02 02 08 0A E8 02 03", payload.hex())
    }

    @Test
    fun stepsPayloadMatchesGeneratedJava() {
        val payload = Protocol.buildHlCmds(
            Protocol.CMD_SYNC_STEP_COUNT,
            seconds = 1700000000L,
            timezoneHours = 3,
        )
        assertEquals("08 28 10 00 18 80 E2 CF AA 06 E8 02 03", payload.hex())
    }

    @Test
    fun frameRoundTrip() {
        val payload = Protocol.buildBatteryRequest()
        val frame = Protocol.buildFrame(payload)
        assertEquals(0x7E, frame[0].toInt() and 0xFF)
        assertEquals(0x6D, frame[1].toInt() and 0xFF)
        assertEquals(payload.size, (frame[3].toInt() and 0xFF) or ((frame[4].toInt() and 0xFF) shl 8))
        assertTrue(frame.copyOfRange(9, frame.size).contentEquals(payload))

        val result = Protocol.extractFrames(frame)
        assertEquals(1, result.frames.size)
        assertTrue(result.remainder.isEmpty())
        assertTrue(result.frames[0].contentEquals(payload))
    }

    @Test
    fun splitFrameIsBuffered() {
        val frame = Protocol.buildFrame(Protocol.buildBatteryRequest())
        val first = Protocol.extractFrames(frame.copyOfRange(0, 6))
        assertTrue(first.frames.isEmpty())
        assertEquals(6, first.remainder.size)
        val second = Protocol.extractFrames(first.remainder + frame.copyOfRange(6, frame.size))
        assertEquals(1, second.frames.size)
    }

    @Test
    fun decodeBatteryResponse() {
        val payload = hex("08 15 CA 01 02 10 4E")
        val decoded = Protocol.decode(payload)
        assertEquals(Protocol.CMD_GET_POWER_VALUE, decoded.cmd)
        assertEquals(78, decoded.batteryPercent)
    }

    @Test
    fun decodeStepsResponse() {
        val payload = hex("08 28 C2 02 0C 08 D2 09 18 38 20 95 06 28 2A 30 07")
        val decoded = Protocol.decode(payload)
        assertNotNull(decoded.steps)
        assertEquals(1234, decoded.steps?.count)
        assertEquals(56, decoded.steps?.calorie)
        assertEquals(789, decoded.steps?.distance)
        assertEquals(42, decoded.steps?.activeDuration)
        assertEquals(7, decoded.steps?.activeCount)
    }

    @Test
    fun decodeHeartRateResponse() {
        val payload = hex("08 23 FA 02 0E 08 58 10 78 18 3C 20 58 28 80 E2 CF AA 06")
        val decoded = Protocol.decode(payload)
        assertNotNull(decoded.heartRate)
        assertEquals(88, decoded.heartRate?.active)
        assertEquals(120, decoded.heartRate?.max)
        assertEquals(60, decoded.heartRate?.min)
        assertEquals(88, decoded.heartRate?.last)
    }
}
