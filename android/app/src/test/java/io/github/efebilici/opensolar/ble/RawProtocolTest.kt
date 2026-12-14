package io.github.efebilici.opensolar.ble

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
        assertEquals(
            "6F BE 70 0B 00 03 03 08 00 F1 53 65 10 FF 53 65 8F",
            RawProtocol.sleepData(start, end).hex(),
        )
        assertEquals(
            "6F BE 70 0B 00 04 04 08 00 F1 53 65 10 FF 53 65 8F",
            RawProtocol.heartRateHistory(start, end).hex(),
        )
        assertEquals(
            "6F BE 70 0B 00 05 05 08 00 F1 53 65 10 FF 53 65 8F",
            RawProtocol.stressData(start, end).hex(),
        )
        assertEquals(
            "6F BE 70 0B 00 06 06 08 00 F1 53 65 10 FF 53 65 8F",
            RawProtocol.spo2Data(start, end).hex(),
        )
    }

    @Test
    fun countParse() {
        assertEquals(1, RawProtocol.parseCount(hex("03 02 01 00"), 3))
        assertEquals(5, RawProtocol.parseCount(hex("01 02 05 00"), 1))
        assertEquals(null, RawProtocol.parseCount(hex("01 02 05 00"), 4))
    }

    @Test
    fun sportStepsParse() {
        // record 1: t=1000, 20 steps; record 2: +60s, 30 steps, 10 calories
        val payload = hex("00 E8 07 03 14 01 3C 03 1E 04 0A")
        val points = RawProtocol.parseSportPoints(payload)
        assertEquals(2, points.size)
        assertEquals(20L, points[0].steps)
        assertEquals(30L, points[1].steps)
        assertEquals(10L, points[1].calories)
        assertEquals(50L, RawProtocol.sumSportSteps(payload))
    }

    @Test
    fun sleepParse() {
        val points = RawProtocol.parseSleep(hex("00 E8 07 0D 02 01 AC 02 0D 00"))
        assertEquals(2, points.size)
        assertEquals(1_000L, points[0].timeSeconds)
        assertEquals(2, points[0].state)
        assertEquals(1_300L, points[1].timeSeconds)
        assertEquals(0, points[1].state)
    }

    @Test
    fun heartRateHistoryParse() {
        val points = RawProtocol.parseHeartRates(hex("00 E8 07 07 48 58 01 01 3C 07 4B"))
        assertEquals(2, points.size)
        assertEquals(72, points[0].bpm)
        assertTrue(points[0].resting)
        assertEquals(1_060L, points[1].timeSeconds)
        assertEquals(75, points[1].bpm)
    }

    @Test
    fun stressParse() {
        val points = RawProtocol.parseStress(hex("00 E8 07 0A 2D"))
        assertEquals(1, points.size)
        assertEquals(45, points[0].stress)
    }

    @Test
    fun spo2Parse() {
        val points = RawProtocol.parseSpo2(hex("00 E8 07 0B 61"))
        assertEquals(1, points.size)
        assertEquals(97, points[0].spo2)
    }

    @Test
    fun firmwareParse() {
        val payload = hex(
            "08 01 03 01 00 00 02 02 00 08 03 02 00 05 04 02 00 00 05 01 02 " +
                "07 04 00 16 50 01 0A 04 01 00 01 13 0B 04 01 00 01 13 " +
                "0C 04 00 68 3D 18 0D 04 00 00 00 01 0E 04 01 00 00 00 " +
                "08 04 02 D0 06 00 09 04 01 B0 16 00",
        )
        assertEquals("V1.0.0R0.8T0.5H0.0B02", RawProtocol.parseFirmware(payload))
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

    @Test
    fun notificationFrameCarriesTypeTitleContentAndTime() {
        val frame = RawProtocol.notification(
            RawProtocol.WatchMessage(
                id = 7,
                type = RawProtocol.SocialType.WHATSAPP,
                title = "Alice",
                content = "Hello",
                timeMillis = 1_700_000_000_000L,
            ),
        )
        assertEquals(0x6F, frame[0].toInt() and 0xFF)
        assertEquals(0x79, frame[1].toInt() and 0xFF)
        assertEquals(0x71, frame[2].toInt() and 0xFF)
        assertEquals(0x8F, frame.last().toInt() and 0xFF)

        val payloadLength = (frame[3].toInt() and 0xFF) or ((frame[4].toInt() and 0xFF) shl 8)
        assertEquals(frame.size - 6, payloadLength)
        val innerLength = (frame[5].toInt() and 0xFF) or ((frame[6].toInt() and 0xFF) shl 8)
        assertEquals(payloadLength - 2, innerLength)
        val id = (frame[7].toInt() and 0xFF) or
            ((frame[8].toInt() and 0xFF) shl 8) or
            ((frame[9].toInt() and 0xFF) shl 16) or
            ((frame[10].toInt() and 0xFF) shl 24)
        assertEquals(7, id)
        assertEquals(0, frame[11].toInt())

        val tlvs = parseNotificationTlvs(frame)
        assertEquals(RawProtocol.SocialType.WHATSAPP, tlvs[1]?.first()?.toInt()?.and(0xFF))
        assertEquals("Alice", tlvs[2]?.toString(Charsets.UTF_8))
        assertEquals("Hello", tlvs[3]?.toString(Charsets.UTF_8))
        assertEquals(15, tlvs[4]?.size)
        assertTrue(tlvs[5] == null)
    }

    @Test
    fun incomingCallAddsPhoneTlvAndHangUpDoesNot() {
        val incoming = RawProtocol.incomingCall(
            id = 3,
            name = "Alice",
            phone = "+905551112233",
            timeMillis = 1_700_000_000_000L,
        )
        val incomingTlvs = parseNotificationTlvs(incoming)
        assertEquals(RawProtocol.SocialType.INCOMING_CALL, incomingTlvs[1]?.first()?.toInt()?.and(0xFF))
        assertEquals("+905551112233", incomingTlvs[5]?.toString(Charsets.UTF_8))
        assertEquals("+905551112233", incomingTlvs[3]?.toString(Charsets.UTF_8))

        val ended = RawProtocol.hangUpCall(
            id = 4,
            name = "Alice",
            phone = "+905551112233",
            timeMillis = 1_700_000_000_000L,
        )
        val endedTlvs = parseNotificationTlvs(ended)
        assertEquals(RawProtocol.SocialType.OFF_CALL, endedTlvs[1]?.first()?.toInt()?.and(0xFF))
        assertTrue(endedTlvs[5] == null)
    }

    @Test
    fun utf8TruncationKeepsCodePointsWhole() {
        assertEquals("Ağa", RawProtocol.truncateUtf8("Ağaç", 4))
        assertEquals("A", RawProtocol.truncateUtf8("A😀", 4))
        assertEquals("A😀", RawProtocol.truncateUtf8("A😀", 5))
    }

    @Test
    fun musicInfoMatchesVendorSample() {
        val frame = RawProtocol.musicInfo(
            title = "OpenSolar",
            playback = RawProtocol.MusicPlayback.PLAYING,
            volume = 50,
            durationMillis = 180_000,
            positionMillis = 0,
        )
        assertEquals(
            "6F D0 80 1E 00 03 00 01 00 01 09 4F 70 65 6E 53 6F 6C 61 72 " +
                "02 01 32 03 04 20 BF 02 00 04 04 00 00 00 00 8F",
            frame.hex(),
        )
    }

    @Test
    fun clearMusicMatchesVendorFrame() {
        assertEquals("6F D0 80 03 00 03 FF 00 8F", RawProtocol.clearMusic().hex())
    }

    @Test
    fun settingsFramesMatchReadAndRestorePaths() {
        assertEquals("6F 9E 70 01 00 00 8F", RawProtocol.socialSwitches().hex())
        assertEquals("6F 9E 70 01 00 01 8F", RawProtocol.supportedSocialTypes().hex())
        assertEquals("6F 90 70 01 00 00 8F", RawProtocol.featureSwitches().hex())
        assertEquals(
            "6F 9E 71 22 00 00 00 " + "00 ".repeat(32).trim() + " 8F",
            RawProtocol.setSocialSwitches(ByteArray(32)).hex(),
        )
        assertEquals(
            "6F 90 71 05 00 00 01 00 00 00 8F",
            RawProtocol.setFeatureSwitches(1).hex(),
        )
        assertEquals("6F 91 71 02 00 01 01 8F", RawProtocol.btSwitch(true).hex())
        assertEquals("6F 91 71 02 00 01 00 8F", RawProtocol.btSwitch(false).hex())
        assertEquals("6F 19 70 01 00 02 8F", RawProtocol.btConnectionState().hex())
    }

    @Test
    fun inboundEventParsers() {
        assertEquals(3, RawProtocol.musicOperation(hex("6F D0 80 01 00 03 8F")))
        assertEquals(0, RawProtocol.musicOperation(hex("6F D0 80 01 00 00 8F")))
        assertEquals(RawProtocol.MUSIC_ENTER, RawProtocol.musicOperation(hex("6F D0 70 00 00 8F")))
        assertTrue(RawProtocol.isRingOff(hex("6F DC 80 01 00 01 8F")))
        assertTrue(!RawProtocol.isRingOff(hex("6F DC 80 01 00 00 8F")))
    }

    private fun parseNotificationTlvs(frame: ByteArray): Map<Int, ByteArray> {
        val payloadLength = (frame[3].toInt() and 0xFF) or ((frame[4].toInt() and 0xFF) shl 8)
        val end = 5 + payloadLength
        var index = 12
        val result = HashMap<Int, ByteArray>()
        while (index + 2 < end) {
            val length = (frame[index].toInt() and 0xFF) or
                ((frame[index + 1].toInt() and 0xFF) shl 8)
            if (length < 1) break
            val tag = frame[index + 2].toInt() and 0xFF
            val valueStart = index + 3
            val valueEnd = valueStart + length - 1
            if (valueEnd > frame.size - 1) break
            result[tag] = frame.copyOfRange(valueStart, valueEnd)
            index += 2 + length
        }
        return result
    }
}
