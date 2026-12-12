package io.github.efebilici.opensolar.ble

import java.io.ByteArrayOutputStream
import java.util.TimeZone
import java.util.UUID

/**
 * Wire protocol for the Haylou Solar Pro (LS18), recovered from Haylou Fun 4.0.10.
 *
 * Outer frame:
 *   7E 6D <hint> <payloadLen LE16> <crc16 LE16> <headerSum LE16> <protobuf>
 *
 * Protobuf: PbApi.hl_cmds. Only the fields needed by this app are implemented.
 */
object Protocol {

    val WRITE_SERVICE: UUID = UUID.fromString("000001ff-3c17-d293-8e48-14fe2e4da212")
    val WRITE_CHARACTERISTIC: UUID = UUID.fromString("000002ff-3c17-d293-8e48-14fe2e4da212")
    val NOTIFY_CHARACTERISTICS: List<UUID> = listOf(
        UUID.fromString("000003ff-3c17-d293-8e48-14fe2e4da212"),
        UUID.fromString("000005ff-3c17-d293-8e48-14fe2e4da212"),
    )
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val CMD_GET_POWER_VALUE = 21
    const val CMD_GET_REALTIME_HR = 35
    const val CMD_SYNC_STEP_COUNT = 40

    private const val F_CMD = 1
    private const val F_RESPONSE = 2
    private const val F_SECONDS = 3
    private const val F_R_GET_POWER = 25
    private const val F_SET_HR_DUR = 36
    private const val F_R_GET_STEP_COUNT = 40
    private const val F_TIMEZONE = 45
    private const val F_R_GET_UI_HRS = 47

    private const val HEADER_0 = 0x7E
    private const val HEADER_1 = 0x6D
    private const val FRAME_OVERHEAD = 9

    data class FrameResult(val frames: List<ByteArray>, val remainder: ByteArray)

    data class Steps(
        val count: Int,
        val timeSecond: Int,
        val calorie: Int,
        val distance: Int,
        val activeDuration: Int,
        val activeCount: Int,
    )

    data class HeartRate(
        val active: Int,
        val max: Int,
        val min: Int,
        val last: Int,
        val lastTimestamp: Int,
        val detectType: Int,
        val activeTimestamp: Int,
    )

    data class Decoded(
        val cmd: Int,
        val response: Boolean,
        val batteryPercent: Int? = null,
        val steps: Steps? = null,
        val heartRate: HeartRate? = null,
    )

    // ------------------------------------------------------------------
    // Frame
    // ------------------------------------------------------------------

    fun crc16CcittFalse(data: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in data) {
            crc = crc xor ((byte.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) {
                    ((crc shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return crc
    }

    fun buildFrame(payload: ByteArray, mtu: Int = 20): ByteArray {
        val length = payload.size
        val hint = if (length < 2048) 3 else (((length / mtu) + 1) * 200 / 1000) + 3
        val header = ByteArray(7)
        header[0] = HEADER_0.toByte()
        header[1] = HEADER_1.toByte()
        header[2] = hint.toByte()
        header[3] = (length and 0xFF).toByte()
        header[4] = ((length shr 8) and 0xFF).toByte()
        val crc = crc16CcittFalse(payload)
        header[5] = (crc and 0xFF).toByte()
        header[6] = ((crc shr 8) and 0xFF).toByte()
        val sum = header.sumOf { it.toInt() and 0xFF } and 0xFFFF

        val out = ByteArray(FRAME_OVERHEAD + payload.size)
        header.copyInto(out, 0)
        out[7] = (sum and 0xFF).toByte()
        out[8] = ((sum shr 8) and 0xFF).toByte()
        payload.copyInto(out, FRAME_OVERHEAD)
        return out
    }

    fun extractFrames(buffer: ByteArray): FrameResult {
        val frames = ArrayList<ByteArray>()
        var pos = 0
        while (true) {
            var start = -1
            var index = pos
            while (index + 1 < buffer.size) {
                if (buffer[index] == HEADER_0.toByte() && buffer[index + 1] == HEADER_1.toByte()) {
                    start = index
                    break
                }
                index++
            }
            if (start < 0) return FrameResult(frames, ByteArray(0))
            if (buffer.size - start < FRAME_OVERHEAD) {
                return FrameResult(frames, buffer.copyOfRange(start, buffer.size))
            }

            val payloadLength = (buffer[start + 3].toInt() and 0xFF) or
                ((buffer[start + 4].toInt() and 0xFF) shl 8)
            val total = FRAME_OVERHEAD + payloadLength
            if (buffer.size - start < total) {
                return FrameResult(frames, buffer.copyOfRange(start, buffer.size))
            }

            val raw = buffer.copyOfRange(start, start + total)
            val expectedSum = (raw[7].toInt() and 0xFF) or ((raw[8].toInt() and 0xFF) shl 8)
            val actualSum = (0..6).sumOf { raw[it].toInt() and 0xFF } and 0xFFFF
            val expectedCrc = (raw[5].toInt() and 0xFF) or ((raw[6].toInt() and 0xFF) shl 8)
            val payload = raw.copyOfRange(FRAME_OVERHEAD, total)

            if (expectedSum == actualSum && expectedCrc == crc16CcittFalse(payload)) {
                frames.add(payload)
                pos = start + total
            } else {
                pos = start + 1
            }
        }
    }

    // ------------------------------------------------------------------
    // Minimal protobuf writer
    // ------------------------------------------------------------------

    private fun key(field: Int, wireType: Int): ByteArray =
        varint(((field shl 3) or wireType).toLong())

    private fun varint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var current = value
        while (true) {
            if ((current and 0x7FL.inv()) == 0L) {
                out.write(current.toInt())
                return out.toByteArray()
            }
            out.write(((current and 0x7F) or 0x80).toInt())
            current = current ushr 7
        }
    }

    private fun fieldVarint(field: Int, value: Long): ByteArray =
        key(field, 0) + varint(value)

    private fun fieldBytes(field: Int, value: ByteArray): ByteArray =
        key(field, 2) + varint(value.size.toLong()) + value

    fun buildHlCmds(
        cmd: Int,
        seconds: Long = System.currentTimeMillis() / 1000L,
        timezoneHours: Int = defaultTimezoneHours(),
        hrDuration: Int? = null,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(fieldVarint(F_CMD, cmd.toLong()))
        out.write(fieldVarint(F_RESPONSE, 0))
        out.write(fieldVarint(F_SECONDS, seconds))
        if (hrDuration != null) {
            out.write(fieldBytes(F_SET_HR_DUR, fieldVarint(1, hrDuration.toLong())))
        }
        out.write(fieldVarint(F_TIMEZONE, timezoneHours.toLong()))
        return out.toByteArray()
    }

    fun buildBatteryRequest(): ByteArray = buildHlCmds(CMD_GET_POWER_VALUE)

    fun buildStepsRequest(): ByteArray = buildHlCmds(CMD_SYNC_STEP_COUNT)

    fun buildHeartRateRequest(duration: Int = 10): ByteArray =
        buildHlCmds(CMD_GET_REALTIME_HR, hrDuration = duration)

    private fun defaultTimezoneHours(): Int =
        TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 3_600_000

    // ------------------------------------------------------------------
    // Minimal protobuf reader
    // ------------------------------------------------------------------

    private data class Field(val number: Int, val wireType: Int, val value: Any)

    private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int> {
        var value = 0L
        var shift = 0
        var pos = start
        while (true) {
            require(pos < data.size) { "truncated varint" }
            val byte = data[pos].toInt() and 0xFF
            pos++
            value = value or ((byte and 0x7F).toLong() shl shift)
            if ((byte and 0x80) == 0) return value to pos
            shift += 7
            require(shift <= 70) { "varint too long" }
        }
    }

    private fun parseFields(data: ByteArray): List<Field> {
        val fields = ArrayList<Field>()
        var pos = 0
        while (pos < data.size) {
            val (key, afterKey) = readVarint(data, pos)
            pos = afterKey
            val number = (key ushr 3).toInt()
            when (val wireType = (key and 7L).toInt()) {
                0 -> {
                    val (value, afterValue) = readVarint(data, pos)
                    pos = afterValue
                    fields.add(Field(number, wireType, value))
                }
                2 -> {
                    val (length, afterLength) = readVarint(data, pos)
                    pos = afterLength
                    val end = pos + length.toInt()
                    require(end <= data.size) { "truncated bytes field" }
                    fields.add(Field(number, wireType, data.copyOfRange(pos, end)))
                    pos = end
                }
                1 -> {
                    require(pos + 8 <= data.size)
                    fields.add(Field(number, wireType, data.copyOfRange(pos, pos + 8)))
                    pos += 8
                }
                5 -> {
                    require(pos + 4 <= data.size)
                    fields.add(Field(number, wireType, data.copyOfRange(pos, pos + 4)))
                    pos += 4
                }
                else -> error("unsupported wire type $wireType")
            }
        }
        return fields
    }

    private fun intValue(fields: List<Field>, number: Int): Int {
        val field = fields.firstOrNull { it.number == number && it.wireType == 0 } ?: return 0
        return (field.value as Long).toInt()
    }

    private fun bytesValue(fields: List<Field>, number: Int): ByteArray? =
        fields.firstOrNull { it.number == number && it.wireType == 2 }?.value as? ByteArray

    fun decode(payload: ByteArray): Decoded {
        val fields = parseFields(payload)
        var cmd = 0
        var response = false
        var battery: Int? = null
        var steps: Steps? = null
        var heartRate: HeartRate? = null

        for (field in fields) {
            when (field.number) {
                F_CMD -> if (field.wireType == 0) cmd = (field.value as Long).toInt()
                F_RESPONSE -> if (field.wireType == 0) response = (field.value as Long) != 0L
                F_R_GET_POWER -> {
                    val nested = bytesValue(fields, F_R_GET_POWER) ?: continue
                    battery = intValue(parseFields(nested), 2)
                }
                F_R_GET_STEP_COUNT -> {
                    val nested = bytesValue(fields, F_R_GET_STEP_COUNT) ?: continue
                    val nestedFields = parseFields(nested)
                    steps = Steps(
                        count = intValue(nestedFields, 1),
                        timeSecond = intValue(nestedFields, 2),
                        calorie = intValue(nestedFields, 3),
                        distance = intValue(nestedFields, 4),
                        activeDuration = intValue(nestedFields, 5),
                        activeCount = intValue(nestedFields, 6),
                    )
                }
                F_R_GET_UI_HRS -> {
                    val nested = bytesValue(fields, F_R_GET_UI_HRS) ?: continue
                    val nestedFields = parseFields(nested)
                    heartRate = HeartRate(
                        active = intValue(nestedFields, 1),
                        max = intValue(nestedFields, 2),
                        min = intValue(nestedFields, 3),
                        last = intValue(nestedFields, 4),
                        lastTimestamp = intValue(nestedFields, 5),
                        detectType = intValue(nestedFields, 6),
                        activeTimestamp = intValue(nestedFields, 7),
                    )
                }
            }
        }
        return Decoded(cmd, response, battery, steps, heartRate)
    }
}
