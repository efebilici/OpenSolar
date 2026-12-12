package com.cse317.haylou.ble

import java.util.UUID

/**
 * Raw 0x6006 protocol used by this LS18 firmware (and the Solar Plus LS16).
 *
 * Huawo SDK frame (from com.huawo.sdk.bluetoothsdk):
 *   6F <cmd0> <cmd1> <lenLo> <lenHi> <payload...> 8F
 *
 * The payload starts at index 5. Total frame size is 6 + payloadLength.
 */
object RawProtocol {
    val SERVICE: UUID = UUID.fromString("00006006-0000-1000-8000-00805f9b34fb")
    val WRITE: UUID = UUID.fromString("00008001-0000-1000-8000-00805f9b34fb")
    val NOTIFY: List<UUID> = listOf(
        UUID.fromString("00008002-0000-1000-8000-00805f9b34fb"),
        UUID.fromString("00008004-0000-1000-8000-00805f9b34fb"),
    )

    private const val HEADER = 0x6F
    private const val TRAILER = 0x8F
    private const val HEADER_SIZE = 5
    private const val OVERHEAD = 6

    data class FrameResult(val frames: List<ByteArray>, val remainder: ByteArray)

    fun frame(command: ByteArray, payload: ByteArray = ByteArray(0)): ByteArray {
        require(command.size == 2) { "command must be two bytes" }
        val out = ByteArray(OVERHEAD + payload.size)
        out[0] = HEADER.toByte()
        out[1] = command[0]
        out[2] = command[1]
        out[3] = (payload.size and 0xFF).toByte()
        out[4] = ((payload.size shr 8) and 0xFF).toByte()
        payload.copyInto(out, HEADER_SIZE)
        out[out.lastIndex] = TRAILER.toByte()
        return out
    }

    /** Read-only bind-state query. Payload is a single zero byte. */
    fun bindState(): ByteArray = frame(byteArrayOf(0x94.toByte(), 0x71), byteArrayOf(0))

    fun battery(): ByteArray = frame(byteArrayOf(0x08, 0x70), byteArrayOf(0))

    fun pulse(): ByteArray = frame(byteArrayOf(0x00, 0x04), byteArrayOf(0))

    /** GetDeviceInfo: read-only device information query. */
    fun deviceInfo(): ByteArray =
        frame(byteArrayOf(0x03, 0x70), byteArrayOf(8))

    /** GetUserInfo: read-only user profile query. */
    fun userInfo(): ByteArray =
        frame(byteArrayOf(0x30, 0x70), byteArrayOf(0))

    /**
     * LS-series activity request: payload byte 0 selects the category
     * (0 = record counts, 1 = sport/step records), followed by one
     * ValueUnit(type=1, length=8) holding the start/end time in seconds.
     */
    private fun sportRequest(category: Int, startMillis: Long, endMillis: Long): ByteArray {
        val start = startMillis / 1000
        val end = endMillis / 1000
        val payload = ByteArray(11)
        payload[0] = category.toByte()
        payload[1] = 1
        payload[2] = 8
        for (index in 0 until 4) {
            payload[3 + index] = ((start shr (8 * index)) and 0xFF).toByte()
            payload[7 + index] = ((end shr (8 * index)) and 0xFF).toByte()
        }
        return frame(byteArrayOf(0xBE.toByte(), 0x70), payload)
    }

    /** GetSportNumForLS: read-only sport/step record counts for a time range. */
    fun sportCount(startMillis: Long, endMillis: Long): ByteArray =
        sportRequest(0, startMillis, endMillis)

    /** GetSportsForLS: read-only sport/step records for a time range. */
    fun sportData(startMillis: Long, endMillis: Long): ByteArray =
        sportRequest(1, startMillis, endMillis)

    /** SetDeviceTime: sync the watch clock to the phone clock. */
    fun setDeviceTime(): ByteArray {
        val calendar = java.util.Calendar.getInstance()
        val year = calendar.get(java.util.Calendar.YEAR)
        val month = calendar.get(java.util.Calendar.MONTH) + 1
        val day = calendar.get(java.util.Calendar.DAY_OF_MONTH)
        val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
        val minute = calendar.get(java.util.Calendar.MINUTE)
        val second = calendar.get(java.util.Calendar.SECOND)
        val offsetSeconds = java.util.TimeZone.getDefault()
            .getOffset(calendar.timeInMillis) / 1000
        val sign = if (offsetSeconds >= 0) 1 else 0
        val absolute = kotlin.math.abs(offsetSeconds)
        val payload = byteArrayOf(
            ((year shr 8) and 0xFF).toByte(),
            (year and 0xFF).toByte(),
            month.toByte(),
            day.toByte(),
            hour.toByte(),
            minute.toByte(),
            second.toByte(),
            1, // 24-hour format
            0,
            sign.toByte(),
            (absolute / 3600).toByte(),
            ((absolute % 3600) / 60).toByte(),
        )
        return frame(byteArrayOf(0x04, 0x71), payload)
    }

    /** GetNewestHeartrate: query the latest heart-rate sample. */
    fun newestHeartRate(): ByteArray =
        frame(byteArrayOf(0x62, 0x70), byteArrayOf(1))

    /** Parse a TLV record-counts response: (sportNum, activeCountNum). */
    fun sportCounts(payload: ByteArray): Pair<Int, Int>? {
        var index = 0
        var sport = -1
        var active = -1
        while (index + 1 < payload.size) {
            val type = payload[index].toInt() and 0xFF
            val length = payload[index + 1].toInt() and 0xFF
            val start = index + 2
            val end = start + length
            if (type !in 1..6 || length == 0 || end > payload.size) return null
            if (type == 1) sport = leInt(payload, start, length).toInt()
            if (type == 2) active = leInt(payload, start, length).toInt()
            index = end
        }
        return if (index == payload.size && sport >= 0) sport to active else null
    }

    /**
     * LS sport responses are alternating LEB128 key/value varints.
     * Key 3 carries the step count of the current record.
     */
    fun sumSportSteps(payload: ByteArray): Long {
        var total = 0L
        var index = 0
        var expectKey = true
        var key = 0
        while (index < payload.size) {
            var value = 0L
            var shift = 0
            var complete = false
            while (index < payload.size && shift <= 63) {
                val byte = payload[index].toInt() and 0xFF
                index++
                value = value or ((byte and 0x7F).toLong() shl shift)
                shift += 7
                if (byte and 0x80 == 0) {
                    complete = true
                    break
                }
            }
            if (!complete) break
            if (expectKey) {
                key = value.toInt()
            } else if (key == 3) {
                total += value
            }
            expectKey = !expectKey
        }
        return total
    }

    fun extractFrames(buffer: ByteArray): FrameResult {
        val frames = ArrayList<ByteArray>()
        var pos = 0
        while (true) {
            var start = -1
            var index = pos
            while (index < buffer.size) {
                if (buffer[index] == HEADER.toByte()) {
                    start = index
                    break
                }
                index++
            }
            if (start < 0) return FrameResult(frames, ByteArray(0))
            if (buffer.size - start < OVERHEAD) {
                return FrameResult(frames, buffer.copyOfRange(start, buffer.size))
            }
            val length = (buffer[start + 3].toInt() and 0xFF) or
                ((buffer[start + 4].toInt() and 0xFF) shl 8)
            val total = OVERHEAD + length
            if (buffer.size - start < total) {
                return FrameResult(frames, buffer.copyOfRange(start, buffer.size))
            }
            val raw = buffer.copyOfRange(start, start + total)
            if (raw.last() == TRAILER.toByte()) {
                frames.add(raw)
                pos = start + total
            } else {
                pos = start + 1
            }
        }
    }

    fun describe(frame: ByteArray): String {
        if (frame.size < OVERHEAD) return "short frame"
        val command = "%02X %02X".format(frame[1], frame[2])
        val length = (frame[3].toInt() and 0xFF) or ((frame[4].toInt() and 0xFF) shl 8)
        val payloadStart = HEADER_SIZE
        val payloadEnd = (payloadStart + length).coerceAtMost(frame.size - 1)
        val payload = frame.copyOfRange(payloadStart, payloadEnd).joinToString(" ") {
            "%02X".format(it)
        }
        return "raw cmd=$command len=$length payload=[$payload]"
    }

    fun leIntPublic(data: ByteArray, offset: Int, size: Int): Long =
        leInt(data, offset, size)

    private fun leInt(data: ByteArray, offset: Int, size: Int): Long {
        var value = 0L
        for (index in 0 until size) {
            if (offset + index >= data.size) break
            value = value or ((data[offset + index].toLong() and 0xFF) shl (8 * index))
        }
        return value
    }

    /** Heuristic battery decode: look for the first plausible 1..100 value. */
    fun batteryPercent(frame: ByteArray): Int? {
        if (frame.size < OVERHEAD) return null
        val cmd0 = frame[1].toInt() and 0xFF
        if (cmd0 != 0x08) return null
        val length = (frame[3].toInt() and 0xFF) or ((frame[4].toInt() and 0xFF) shl 8)
        val payload = frame.copyOfRange(HEADER_SIZE, (HEADER_SIZE + length).coerceAtMost(frame.size - 1))
        return payload.map { it.toInt() and 0xFF }.lastOrNull { it in 1..100 }
    }
}
