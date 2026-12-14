package io.github.efebilici.opensolar.ble

import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
     * LS-series activity request: payload byte 0 selects the dataset
     * (0 = record counts, 1 = sport/step records, 3 = sleep, 4 = heart rate,
     * 5 = stress, 6 = SpO2), followed by one ValueUnit whose type and length
     * match the data class, holding the start/end time in seconds.
     */
    private fun datasetRequest(
        category: Int,
        unitType: Int,
        startMillis: Long,
        endMillis: Long,
    ): ByteArray {
        val start = startMillis / 1000
        val end = endMillis / 1000
        val payload = ByteArray(11)
        payload[0] = category.toByte()
        payload[1] = unitType.toByte()
        payload[2] = 8
        for (index in 0 until 4) {
            payload[3 + index] = ((start shr (8 * index)) and 0xFF).toByte()
            payload[7 + index] = ((end shr (8 * index)) and 0xFF).toByte()
        }
        return frame(byteArrayOf(0xBE.toByte(), 0x70), payload)
    }

    /** Record-count query for one LS dataset type. */
    fun countRequest(type: Int, startMillis: Long, endMillis: Long): ByteArray =
        datasetRequest(0, type, startMillis, endMillis)

    /** History data query for one LS dataset type. */
    fun historyData(type: Int, startMillis: Long, endMillis: Long): ByteArray =
        datasetRequest(type, type, startMillis, endMillis)

    /** GetSportNumForLS: read-only sport/step record counts for a time range. */
    fun sportCount(startMillis: Long, endMillis: Long): ByteArray =
        countRequest(1, startMillis, endMillis)

    /** GetSportsForLS: read-only sport/step records for a time range. */
    fun sportData(startMillis: Long, endMillis: Long): ByteArray =
        datasetRequest(1, 1, startMillis, endMillis)

    /** GetSleepPointsForLS: read-only sleep records for a time range. */
    fun sleepData(startMillis: Long, endMillis: Long): ByteArray =
        historyData(3, startMillis, endMillis)

    /** GetHeartratesForLS: read-only heart-rate history for a time range. */
    fun heartRateHistory(startMillis: Long, endMillis: Long): ByteArray =
        historyData(4, startMillis, endMillis)

    /** GetStressForLS: read-only stress history for a time range. */
    fun stressData(startMillis: Long, endMillis: Long): ByteArray =
        historyData(5, startMillis, endMillis)

    /** GetSpo2ForLS: read-only SpO2 history for a time range. */
    fun spo2Data(startMillis: Long, endMillis: Long): ByteArray =
        historyData(6, startMillis, endMillis)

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

    /** Watch social/app types used in notification frames. */
    object SocialType {
        const val MISSED_CALL = 0
        const val SMS = 1
        const val EMAIL = 3
        const val CALENDAR = 4
        const val INCOMING_CALL = 5
        const val OFF_CALL = 6
        const val WECHAT = 7
        const val VIBER = 8
        const val SNAPCHAT = 9
        const val WHATSAPP = 10
        const val FACEBOOK = 12
        const val GMAIL = 14
        const val MESSENGER = 15
        const val INSTAGRAM = 16
        const val TWITTER = 17
        const val LINKEDIN = 18
        const val LINE = 20
        const val SKYPE = 21
        const val TELEGRAM = 26
        const val SLACK = 33
        const val YOUTUBE = 37
        const val OTHER = 49
        const val OUTLOOK = 57
        const val DISCORD = 97
        const val CUSTOM = 128
        const val UNKNOWN = 255
    }

    data class WatchMessage(
        val id: Int,
        val type: Int,
        val title: String,
        val content: String,
        val phone: String? = null,
        val timeMillis: Long = System.currentTimeMillis(),
    )

    /**
     * Build the LS18 notification frame used by the vendor `PushMessage` class.
     *
     * The outer length is the payload size (inner length + id + type + TLVs);
     * the inner length excludes its own two bytes.
     */
    fun notification(message: WatchMessage): ByteArray {
        require(message.id in 1..0xFFFE) { "message id must be 1..65534" }
        val title = truncateUtf8(message.title, NOTIFICATION_TITLE_MAX_BYTES)
        val content = truncateUtf8(message.content, NOTIFICATION_CONTENT_MAX_BYTES)
        val phone = message.phone
            ?.takeIf { it.isNotBlank() && message.type == SocialType.INCOMING_CALL }
            ?.let { truncateUtf8(it, NOTIFICATION_PHONE_MAX_BYTES) }

        val tlvs = buildList {
            add(notificationTlv(1, byteArrayOf(message.type.toByte())))
            add(notificationTlv(2, title.toByteArray(StandardCharsets.UTF_8)))
            if (phone != null) {
                add(notificationTlv(5, phone.toByteArray(StandardCharsets.UTF_8)))
            }
            add(notificationTlv(3, content.toByteArray(StandardCharsets.UTF_8)))
            add(notificationTlv(4, notificationTime(message.timeMillis).toByteArray(StandardCharsets.US_ASCII)))
        }.fold(ByteArray(0)) { acc, bytes -> acc + bytes }

        val innerLength = 5 + tlvs.size
        val payload = le16(innerLength) + le32(message.id.toLong()) + byteArrayOf(0) + tlvs
        return frame(byteArrayOf(0x79, 0x71), payload)
    }

    fun incomingCall(
        id: Int,
        name: String,
        phone: String? = null,
        timeMillis: Long = System.currentTimeMillis(),
    ): ByteArray = notification(
        WatchMessage(
            id = id,
            type = SocialType.INCOMING_CALL,
            title = name,
            content = phone.orEmpty(),
            phone = phone,
            timeMillis = timeMillis,
        ),
    )

    fun hangUpCall(
        id: Int,
        name: String,
        phone: String? = null,
        timeMillis: Long = System.currentTimeMillis(),
    ): ByteArray = notification(
        WatchMessage(
            id = id,
            type = SocialType.OFF_CALL,
            title = name,
            content = phone.orEmpty(),
            phone = null,
            timeMillis = timeMillis,
        ),
    )

    fun missedCall(
        id: Int,
        name: String,
        phone: String? = null,
        timeMillis: Long = System.currentTimeMillis(),
    ): ByteArray = notification(
        WatchMessage(
            id = id,
            type = SocialType.MISSED_CALL,
            title = name,
            content = phone.orEmpty(),
            phone = phone,
            timeMillis = timeMillis,
        ),
    )

    private fun notificationTlv(tag: Int, value: ByteArray): ByteArray {
        val length = value.size + 1
        require(length <= 0xFFFF) { "notification TLV too large" }
        return le16(length) + byteArrayOf(tag.toByte()) + value
    }

    private fun notificationTime(millis: Long): String =
        SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US).format(Date(millis))

    /** Truncate on a UTF-8 code-point boundary. */
    fun truncateUtf8(text: String, maxBytes: Int): String {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size <= maxBytes) return text
        val builder = StringBuilder()
        var used = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val chars = String(Character.toChars(codePoint))
            val size = chars.toByteArray(StandardCharsets.UTF_8).size
            if (used + size > maxBytes) break
            builder.append(chars)
            used += size
            index += Character.charCount(codePoint)
        }
        return builder.toString()
    }

    enum class MusicPlayback { PLAYING, PAUSED, NONE }

    /** Build the `SetDeviceMusicInfo` frame (command 0xD0, sub-command 0x03). */
    fun musicInfo(
        title: String?,
        playback: MusicPlayback,
        volume: Int,
        durationMillis: Long,
        positionMillis: Long,
    ): ByteArray {
        if (playback == MusicPlayback.NONE) return clearMusic()
        val state = if (playback == MusicPlayback.PLAYING) 0 else 1
        val tlvs = buildList {
            add(musicTlv(0, byteArrayOf(state.toByte())))
            if (title != null) {
                add(musicTlv(1, truncateUtf8(title, MUSIC_TITLE_MAX_BYTES).toByteArray(StandardCharsets.UTF_8)))
            }
            add(musicTlv(2, byteArrayOf(volume.coerceIn(0, 255).toByte())))
            add(musicTlv(3, le32(durationMillis.coerceAtLeast(0L))))
            add(musicTlv(4, le32(positionMillis.coerceAtLeast(0L))))
        }.fold(ByteArray(0)) { acc, bytes -> acc + bytes }
        return frame(byteArrayOf(0xD0.toByte(), 0x80.toByte()), byteArrayOf(3) + tlvs)
    }

    fun clearMusic(): ByteArray =
        frame(byteArrayOf(0xD0.toByte(), 0x80.toByte()), byteArrayOf(3, 0xFF.toByte(), 0))

    private fun musicTlv(type: Int, value: ByteArray): ByteArray {
        require(value.size <= 0xFF) { "music TLV too large" }
        return byteArrayOf(type.toByte(), value.size.toByte()) + value
    }

    /** Read the watch's 256-bit per-app social bitmap (32 bytes). */
    fun socialSwitches(): ByteArray =
        frame(byteArrayOf(0x9E.toByte(), 0x70), byteArrayOf(0))

    /** Read the social types supported by this watch. */
    fun supportedSocialTypes(): ByteArray =
        frame(byteArrayOf(0x9E.toByte(), 0x70), byteArrayOf(1))

    /** Read the 32-bit feature-reminder bitmap. */
    fun featureSwitches(): ByteArray =
        frame(byteArrayOf(0x90.toByte(), 0x70), byteArrayOf(0))

    /** Official BT-call switch used before classic pairing. */
    fun btSwitch(enabled: Boolean): ByteArray =
        frame(byteArrayOf(0x91.toByte(), 0x71), byteArrayOf(1, if (enabled) 1 else 0))

    /** Read the watch's BT/HFP connection state (read-only). */
    fun btConnectionState(): ByteArray =
        frame(byteArrayOf(0x19, 0x70), byteArrayOf(2))

    /** Restore the full 32-byte social bitmap. Only call with explicit approval. */
    fun setSocialSwitches(bitmap: ByteArray): ByteArray {
        require(bitmap.size == 32) { "social bitmap must be 32 bytes" }
        return frame(byteArrayOf(0x9E.toByte(), 0x71), byteArrayOf(0, 0) + bitmap)
    }

    /** Restore the 32-bit feature bitmap. Only call with explicit approval. */
    fun setFeatureSwitches(bitmap: Long): ByteArray =
        frame(byteArrayOf(0x90.toByte(), 0x71), byteArrayOf(0) + le32(bitmap))

    /** Last 32 bytes of a bitmap response, or null when the payload is short. */
    fun parseSocialBitmap(payload: ByteArray): ByteArray? =
        if (payload.size < 32) null else payload.copyOfRange(payload.size - 32, payload.size)

    fun parseFeatureBitmap(payload: ByteArray): Long? {
        if (payload.size < 4) return null
        return leInt(payload, 0, 4)
    }

    /** Inbound music-key operation; [MUSIC_ENTER] means the music screen opened. */
    fun musicOperation(frame: ByteArray): Int? {
        if (frame.size < 6) return null
        if ((frame[1].toInt() and 0xFF) != 0xD0) return null
        if ((frame[2].toInt() and 0xFF) == 0x70) return MUSIC_ENTER
        val length = (frame[3].toInt() and 0xFF) or ((frame[4].toInt() and 0xFF) shl 8)
        if (length < 1 || frame.size < 6) return null
        return frame[5].toInt() and 0xFF
    }

    /** True when the watch sent its reject/hang-up event (0xDC with payload 0x01). */
    fun isRingOff(frame: ByteArray): Boolean {
        if (frame.size < 6) return false
        if ((frame[1].toInt() and 0xFF) != 0xDC) return false
        val length = (frame[3].toInt() and 0xFF) or ((frame[4].toInt() and 0xFF) shl 8)
        return length >= 1 && (frame[5].toInt() and 0xFF) == 1
    }

    private fun le16(value: Int): ByteArray =
        byteArrayOf((value and 0xFF).toByte(), ((value shr 8) and 0xFF).toByte())

    private fun le32(value: Long): ByteArray =
        ByteArray(4) { index -> ((value shr (8 * index)) and 0xFF).toByte() }

    const val MUSIC_ENTER = 0xFF
    const val NOTIFICATION_TITLE_MAX_BYTES = 90
    const val NOTIFICATION_CONTENT_MAX_BYTES = 237
    const val NOTIFICATION_PHONE_MAX_BYTES = 64
    const val MUSIC_TITLE_MAX_BYTES = 200

    data class SportPoint(
        val timeSeconds: Long,
        val steps: Long,
        val calories: Long,
        val distanceMeters: Long,
        val durationSeconds: Long,
    )

    data class SleepPointRecord(val timeSeconds: Long, val state: Int)
    data class HeartRateRecord(val timeSeconds: Long, val bpm: Int, val resting: Boolean)
    data class StressRecord(val timeSeconds: Long, val stress: Int)
    data class Spo2Record(val timeSeconds: Long, val spo2: Int)

    /** Read the integer value of one TLV unit from a record-count response. */
    fun parseCount(payload: ByteArray, expectedType: Int): Int? {
        var index = 0
        while (index + 1 < payload.size) {
            val type = payload[index].toInt() and 0xFF
            val length = payload[index + 1].toInt() and 0xFF
            val start = index + 2
            val end = start + length
            if (length == 0 || end > payload.size) return null
            if (type == expectedType) return leInt(payload, start, length).toInt()
            index = end
        }
        return null
    }

    /** Iterate the alternating LEB128 key/value pairs used by LS history responses. */
    private inline fun forEachPair(payload: ByteArray, block: (Int, Long) -> Unit) {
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
            if (expectKey) key = value.toInt() else block(key, value)
            expectKey = !expectKey
        }
    }

    /** Parse a sport dataset frame. Keys 3..6 carry steps, calories, distance, duration. */
    fun parseSportPoints(payload: ByteArray): List<SportPoint> {
        val points = ArrayList<SportPoint>()
        var base = 0L
        var current: SportPoint? = null
        fun update(transform: (SportPoint) -> SportPoint) {
            val point = current ?: return
            val updated = transform(point)
            current = updated
            if (points.isNotEmpty()) points[points.lastIndex] = updated
        }
        forEachPair(payload) { key, value ->
            when (key) {
                0 -> {
                    base = value
                    current = SportPoint(value, 0, 0, 0, 0)
                    points.add(current!!)
                }
                1 -> {
                    current = SportPoint(base + value, 0, 0, 0, 0)
                    points.add(current!!)
                }
                2 -> {
                    current = SportPoint(base - value, 0, 0, 0, 0)
                    points.add(current!!)
                }
                3 -> update { it.copy(steps = value) }
                4 -> update { it.copy(calories = value) }
                5 -> update { it.copy(distanceMeters = value) }
                6 -> update { it.copy(durationSeconds = value) }
            }
        }
        return points
    }

    /** Parse a sleep dataset frame. Key 13 carries the sleep state. */
    fun parseSleep(payload: ByteArray): List<SleepPointRecord> {
        val points = ArrayList<SleepPointRecord>()
        var base = 0L
        var current: SleepPointRecord? = null
        fun update(state: Int) {
            val updated = current?.copy(state = state) ?: return
            current = updated
            if (points.isNotEmpty()) points[points.lastIndex] = updated
        }
        forEachPair(payload) { key, value ->
            when (key) {
                0 -> {
                    base = value
                    current = SleepPointRecord(value, -1)
                    points.add(current!!)
                }
                1 -> {
                    current = SleepPointRecord(base + value, -1)
                    points.add(current!!)
                }
                2 -> {
                    current = SleepPointRecord(base - value, -1)
                    points.add(current!!)
                }
                13 -> update(value.toInt())
            }
        }
        return points
    }

    /** Parse a heart-rate history frame. Key 7 = bpm, key 88 = resting flag. */
    fun parseHeartRates(payload: ByteArray): List<HeartRateRecord> {
        val points = ArrayList<HeartRateRecord>()
        var base = 0L
        var current: HeartRateRecord? = null
        fun update(transform: (HeartRateRecord) -> HeartRateRecord) {
            val point = current ?: return
            val updated = transform(point)
            current = updated
            if (points.isNotEmpty()) points[points.lastIndex] = updated
        }
        forEachPair(payload) { key, value ->
            when (key) {
                0 -> {
                    base = value
                    current = HeartRateRecord(value, 0, false)
                    points.add(current!!)
                }
                1 -> {
                    current = HeartRateRecord(base + value, 0, false)
                    points.add(current!!)
                }
                2 -> {
                    current = HeartRateRecord(base - value, 0, false)
                    points.add(current!!)
                }
                7 -> update { it.copy(bpm = value.toInt()) }
                88 -> update { it.copy(resting = value > 0) }
            }
        }
        return points
    }

    /** Parse a stress history frame. Key 10 carries the stress score. */
    fun parseStress(payload: ByteArray): List<StressRecord> {
        val points = ArrayList<StressRecord>()
        var base = 0L
        var current: StressRecord? = null
        fun update(stress: Int) {
            val updated = current?.copy(stress = stress) ?: return
            current = updated
            if (points.isNotEmpty()) points[points.lastIndex] = updated
        }
        forEachPair(payload) { key, value ->
            when (key) {
                0 -> {
                    base = value
                    current = StressRecord(value, -1)
                    points.add(current!!)
                }
                1 -> {
                    current = StressRecord(base + value, -1)
                    points.add(current!!)
                }
                2 -> {
                    current = StressRecord(base - value, -1)
                    points.add(current!!)
                }
                10 -> update(value.toInt())
            }
        }
        return points
    }

    /** Parse an SpO2 history frame. Key 11 carries the percentage. */
    fun parseSpo2(payload: ByteArray): List<Spo2Record> {
        val points = ArrayList<Spo2Record>()
        var base = 0L
        var current: Spo2Record? = null
        fun update(spo2: Int) {
            val updated = current?.copy(spo2 = spo2) ?: return
            current = updated
            if (points.isNotEmpty()) points[points.lastIndex] = updated
        }
        forEachPair(payload) { key, value ->
            when (key) {
                0 -> {
                    base = value
                    current = Spo2Record(value, -1)
                    points.add(current!!)
                }
                1 -> {
                    current = Spo2Record(base + value, -1)
                    points.add(current!!)
                }
                2 -> {
                    current = Spo2Record(base - value, -1)
                    points.add(current!!)
                }
                11 -> update(value.toInt())
            }
        }
        return points
    }

    /** Sum the step counts of a sport dataset frame. */
    fun sumSportSteps(payload: ByteArray): Long =
        parseSportPoints(payload).sumOf { it.steps }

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

    /**
     * Decode the device-info TLV into the official firmware string, e.g.
     * "V1.0.0R0.8T0.5H0.0B02". Mirrors the SDK's GetDeviceInfo parser by
     * dropping the first and last payload byte.
     */
    fun parseFirmware(payload: ByteArray): String? {
        if (payload.size < 4) return null
        val data = payload.copyOfRange(1, payload.size - 1)
        val values = HashMap<Int, ByteArray>()
        var index = 0
        while (index + 1 < data.size) {
            val type = data[index].toInt() and 0xFF
            val length = data[index + 1].toInt() and 0xFF
            val start = index + 2
            val end = start + length
            if (length == 0 || end > data.size) break
            values[type] = data.copyOfRange(start, end)
            index = end
        }
        fun dotted(type: Int): String? =
            values[type]?.joinToString(".") { (it.toInt() and 0xFF).toString() }

        val v = dotted(1) ?: return null
        val r = dotted(2) ?: return null
        val t = dotted(3) ?: return null
        val h = dotted(4) ?: return null
        val b = values[5]?.firstOrNull()?.let { "%02d".format(it.toInt() and 0xFF) } ?: return null
        return "V${v}R${r}T${t}H${h}B${b}"
    }
}
