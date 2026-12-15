package io.github.efebilici.opensolar.ble

/**
 * Recorded-workout history protocol for the LS18 (Huawo V1 0xBE path).
 *
 * Count -> sessions -> points, all read-only (`dir = 0x70`):
 * - count:   6F BE 70 15 00 00 07 08 <s4><e4> 08 08 <s4><e4> 8F
 * - sessions:6F BE 70 0B 00 07 07 08 <s4><e4> 8F
 * - points:  6F BE 70 0B 00 08 08 08 <s4><e4> 8F
 *
 * The count response is a TLV stream (type 7 = session frame count, type 8 =
 * point frame count). Sessions and points are alternating unsigned LEB128
 * key/value streams; one request makes the watch stream all expected frames.
 */
object WorkoutProtocol {

    private const val OP = 0xBE
    private const val REQUEST_DIR = 0x70

    data class WorkoutCount(
        val sessionFrames: Int,
        val pointFrames: Int,
    )

    data class WorkoutHistory(
        val count: WorkoutCount,
        val sessions: List<WorkoutRecord>,
        val points: List<WorkoutPointRecord>,
        val complete: Boolean = true,
    )

    data class WorkoutRecord(
        val startTimeMillis: Long,
        val endTimeMillis: Long = 0L,
        val typeCode: Int? = null,
        val steps: Long = 0L,
        val caloriesMilliKcal: Long = 0L,
        val distanceMeters: Long = 0L,
        val durationSeconds: Long = 0L,
        val avgBpm: Int = 0,
        val cadence: Int = 0,
        val paceRaw: Long = 0L,
        val speedRaw: Long = 0L,
        val warmupDuration: Long = 0L,
        val burningDuration: Long = 0L,
        val aerobicDuration: Long = 0L,
        val anaerobicDuration: Long = 0L,
        val limitDuration: Long = 0L,
        val restingDuration: Long = 0L,
        val maxBpm: Int = 0,
        val minBpm: Int = 0,
        val laps: Int = 0,
        val actionCount: Int = 0,
        val maxConsecutiveActionCount: Int = 0,
        val interruptActionCount: Int = 0,
        val actionRate: Int = 0,
        val swolf: Int = 0,
        val elevationNow: Int = 0,
        val elevationGain: Int = 0,
        val elevationLoss: Int = 0,
        val actionPosture: Int = 0,
        val actualDuration1: Int = 0,
        val actualDuration2: Int = 0,
        val actualDuration3: Int = 0,
        val strike: Int = 0,
        val aerobicTrainingEffect: Int = 0,
        val anaerobicTrainingEffect: Int = 0,
        val recoveryTime: Int = 0,
        val poolLength: Int = 0,
        val vo2maxRaw: Int = 0,
        val maxPressure: Int = 0,
        val minPressure: Int = 0,
        val supportedNav: Boolean = false,
    )

    data class WorkoutPointRecord(
        val timeMillis: Long,
        val steps: Long = -255L,
        val calories: Long = -255L,
        val distance: Long = -255L,
        val duration: Long = -255L,
        val bpm: Int = -255,
        val pace: Int = -255,
        val speed: Int = -255,
        val actionPosture: Int = 0,
        val currentSwolf: Int = 0,
        val actionCount: Int = 0,
        val currentDuration: Int = 0,
        val avgActionRate: Int = 0,
        val maxActionRate: Int = 0,
        val currentAvgPace: Int = 0,
        val consecutiveActionCount: Int = 0,
    )

    fun countRequest(startMillis: Long, endMillis: Long): ByteArray {
        val range = rangeBytes(startMillis, endMillis)
        val payload = byteArrayOf(0x00, 0x07, 0x08) + range +
            byteArrayOf(0x08, 0x08) + range
        return frame(payload)
    }

    fun sessionsRequest(startMillis: Long, endMillis: Long): ByteArray {
        val payload = byteArrayOf(0x07, 0x07, 0x08) + rangeBytes(startMillis, endMillis)
        return frame(payload)
    }

    fun pointsRequest(startMillis: Long, endMillis: Long): ByteArray {
        val payload = byteArrayOf(0x08, 0x08, 0x08) + rangeBytes(startMillis, endMillis)
        return frame(payload)
    }

    /** Parse the TLV payload of a count response. Null when no count TLV exists. */
    fun parseCount(payload: ByteArray): WorkoutCount? {
        var sessions = 0
        var points = 0
        var found = false
        var index = 0
        while (index < payload.size) {
            if (index + 2 > payload.size) return null
            val type = payload[index].toInt() and 0xFF
            val length = payload[index + 1].toInt() and 0xFF
            val start = index + 2
            val end = start + length
            if (end > payload.size) return null
            if (type == 7 || type == 8) {
                val value = leInt(payload, start, length) ?: return null
                if (type == 7) sessions = value.toInt() else points = value.toInt()
                found = true
            }
            index = end
        }
        return if (found) WorkoutCount(sessions, points) else null
    }

    /** Parse one session-summary frame payload (may contain multiple sessions). */
    fun parseSessionPayload(payload: ByteArray): List<WorkoutRecord> {
        val result = ArrayList<WorkoutRecord>()
        var current: SessionBuilder? = null
        var index = 0
        while (true) {
            val key = readVarint(payload, index) ?: break
            val value = readVarint(payload, key.second) ?: break
            index = value.second
            val keyInt = key.first.toInt()
            val valueLong = value.first
            if (keyInt == 16) {
                current?.let { result.add(it.build()) }
                current = SessionBuilder(valueLong * 1000L)
                continue
            }
            val builder = current ?: continue
            when (keyInt) {
                17 -> builder.endTimeMillis = valueLong * 1000L
                18 -> builder.typeCode = valueLong.toInt()
                19 -> builder.steps = valueLong
                20 -> builder.caloriesMilliKcal = valueLong
                21 -> builder.distanceMeters = valueLong
                22 -> builder.durationSeconds = valueLong
                23 -> builder.avgBpm = valueLong.toInt()
                24, 78 -> builder.cadence = valueLong.toInt()
                25 -> builder.paceRaw = valueLong
                26 -> builder.speedRaw = valueLong
                27 -> builder.warmupDuration = valueLong
                28 -> builder.burningDuration = valueLong
                29 -> builder.aerobicDuration = valueLong
                30 -> builder.anaerobicDuration = valueLong
                31 -> builder.limitDuration = valueLong
                32 -> builder.restingDuration = valueLong
                33 -> builder.maxBpm = valueLong.toInt()
                34 -> builder.minBpm = valueLong.toInt()
                42 -> builder.laps = valueLong.toInt()
                43 -> builder.actionCount = valueLong.toInt()
                44 -> builder.maxConsecutiveActionCount = valueLong.toInt()
                45 -> builder.interruptActionCount = valueLong.toInt()
                46 -> builder.actionRate = valueLong.toInt()
                47 -> builder.swolf = valueLong.toInt()
                67 -> builder.elevationNow = valueLong.toInt()
                68 -> builder.elevationGain = valueLong.toInt()
                69 -> builder.elevationLoss = valueLong.toInt()
                70 -> builder.actionPosture = valueLong.toInt()
                71 -> builder.actualDuration1 = valueLong.toInt()
                72 -> builder.actualDuration2 = valueLong.toInt()
                73 -> builder.actualDuration3 = valueLong.toInt()
                74 -> builder.strike = valueLong.toInt()
                75 -> builder.aerobicTrainingEffect = valueLong.toInt()
                76 -> builder.anaerobicTrainingEffect = valueLong.toInt()
                77 -> builder.recoveryTime = valueLong.toInt()
                79 -> builder.poolLength = valueLong.toInt()
                80 -> builder.vo2maxRaw = valueLong.toInt()
                82 -> builder.maxPressure = valueLong.toInt()
                83 -> builder.minPressure = valueLong.toInt()
                87 -> builder.supportedNav = (valueLong and 0xFFL) != 0L
            }
        }
        current?.let { result.add(it.build()) }
        return result
    }

    fun parseSessions(frames: List<ByteArray>): List<WorkoutRecord> =
        frames.flatMap { parseSessionPayload(it) }.sortedBy { it.endTimeMillis }

    /** Parse one point-series frame payload. GPS-only keys are ignored. */
    fun parsePointPayload(payload: ByteArray): List<WorkoutPointRecord> {
        val result = ArrayList<WorkoutPointRecord>()
        var current: PointBuilder? = null
        var baseMillis = 0L

        fun flush() {
            current?.let { result.add(it.build()) }
            current = null
        }

        var index = 0
        while (true) {
            val key = readVarint(payload, index) ?: break
            val value = readVarint(payload, key.second) ?: break
            index = value.second
            val keyInt = key.first.toInt()
            val valueLong = value.first
            when (keyInt) {
                0 -> {
                    flush()
                    baseMillis = valueLong * 1000L
                    current = PointBuilder(baseMillis)
                }

                1 -> {
                    flush()
                    current = PointBuilder(baseMillis + valueLong * 1000L)
                }

                2 -> {
                    flush()
                    current = PointBuilder(baseMillis - valueLong * 1000L)
                }

                36 -> {
                    // GPS marker: the vendor removes the paired workout point.
                    current = null
                }

                3 -> current?.steps = valueLong
                4 -> current?.calories = valueLong
                5 -> current?.distance = valueLong
                6 -> current?.duration = valueLong
                7 -> current?.bpm = valueLong.toInt()
                8 -> current?.pace = valueLong.toInt()
                9 -> current?.speed = valueLong.toInt()
                57 -> current?.actionPosture = valueLong.toInt()
                58 -> current?.currentSwolf = valueLong.toInt()
                59 -> current?.actionCount = valueLong.toInt()
                60 -> current?.currentDuration = valueLong.toInt()
                61 -> current?.avgActionRate = valueLong.toInt()
                62 -> current?.maxActionRate = valueLong.toInt()
                63 -> current?.currentAvgPace = valueLong.toInt()
                64 -> current?.consecutiveActionCount = valueLong.toInt()
            }
        }
        flush()
        return result
    }

    fun parsePoints(frames: List<ByteArray>): List<WorkoutPointRecord> =
        frames.flatMap { parsePointPayload(it) }.sortedBy { it.timeMillis }

    /**
     * The watch can send HR and pace samples as separate points at the same
     * timestamp (in different frames). Merge them into one record per time.
     */
    fun mergePointsByTime(points: List<WorkoutPointRecord>): List<WorkoutPointRecord> {
        if (points.isEmpty()) return emptyList()
        val byTime = LinkedHashMap<Long, WorkoutPointRecord>()
        for (point in points) {
            val existing = byTime[point.timeMillis]
            byTime[point.timeMillis] = if (existing == null) point else mergePoint(existing, point)
        }
        return byTime.values.sortedBy { it.timeMillis }
    }

    private fun mergePoint(a: WorkoutPointRecord, b: WorkoutPointRecord) = WorkoutPointRecord(
        timeMillis = a.timeMillis,
        steps = chooseLong(a.steps, b.steps),
        calories = chooseLong(a.calories, b.calories),
        distance = chooseLong(a.distance, b.distance),
        duration = chooseLong(a.duration, b.duration),
        bpm = chooseInt(a.bpm, b.bpm),
        pace = chooseInt(a.pace, b.pace),
        speed = chooseInt(a.speed, b.speed),
        actionPosture = chooseInt(a.actionPosture, b.actionPosture),
        currentSwolf = chooseInt(a.currentSwolf, b.currentSwolf),
        actionCount = chooseInt(a.actionCount, b.actionCount),
        currentDuration = chooseInt(a.currentDuration, b.currentDuration),
        avgActionRate = chooseInt(a.avgActionRate, b.avgActionRate),
        maxActionRate = chooseInt(a.maxActionRate, b.maxActionRate),
        currentAvgPace = chooseInt(a.currentAvgPace, b.currentAvgPace),
        consecutiveActionCount = chooseInt(a.consecutiveActionCount, b.consecutiveActionCount),
    )

    private fun chooseLong(a: Long, b: Long): Long = when {
        a != -255L && a != 0L -> a
        b != -255L && b != 0L -> b
        a != -255L -> a
        else -> b
    }

    private fun chooseInt(a: Int, b: Int): Int = when {
        a > 0 -> a
        b > 0 -> b
        a != -255 -> a
        else -> b
    }

    private fun frame(payload: ByteArray): ByteArray =
        RawProtocol.frame(byteArrayOf(OP.toByte(), REQUEST_DIR.toByte()), payload)

    private fun rangeBytes(startMillis: Long, endMillis: Long): ByteArray {
        val out = ByteArray(8)
        writeLe32(out, 0, startMillis / 1000L)
        writeLe32(out, 4, endMillis / 1000L)
        return out
    }

    private fun writeLe32(out: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 4) {
            out[offset + i] = ((value ushr (8 * i)) and 0xFFL).toByte()
        }
    }

    private fun leInt(data: ByteArray, offset: Int, size: Int): Long? {
        if (size > 8 || offset < 0 || offset + size > data.size) return null
        var value = 0L
        for (i in 0 until size) {
            value = value or ((data[offset + i].toLong() and 0xFFL) shl (8 * i))
        }
        return value
    }

    private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int>? {
        var value = 0L
        var shift = 0
        var index = start
        while (index < data.size && shift <= 63) {
            val byte = data[index].toInt() and 0xFF
            index++
            value = value or ((byte and 0x7F).toLong() shl shift)
            if (byte and 0x80 == 0) return value to index
            shift += 7
        }
        return null
    }

    private class SessionBuilder(val startTimeMillis: Long) {
        var endTimeMillis = 0L
        var typeCode: Int? = null
        var steps = 0L
        var caloriesMilliKcal = 0L
        var distanceMeters = 0L
        var durationSeconds = 0L
        var avgBpm = 0
        var cadence = 0
        var paceRaw = 0L
        var speedRaw = 0L
        var warmupDuration = 0L
        var burningDuration = 0L
        var aerobicDuration = 0L
        var anaerobicDuration = 0L
        var limitDuration = 0L
        var restingDuration = 0L
        var maxBpm = 0
        var minBpm = 0
        var laps = 0
        var actionCount = 0
        var maxConsecutiveActionCount = 0
        var interruptActionCount = 0
        var actionRate = 0
        var swolf = 0
        var elevationNow = 0
        var elevationGain = 0
        var elevationLoss = 0
        var actionPosture = 0
        var actualDuration1 = 0
        var actualDuration2 = 0
        var actualDuration3 = 0
        var strike = 0
        var aerobicTrainingEffect = 0
        var anaerobicTrainingEffect = 0
        var recoveryTime = 0
        var poolLength = 0
        var vo2maxRaw = 0
        var maxPressure = 0
        var minPressure = 0
        var supportedNav = false

        fun build() = WorkoutRecord(
            startTimeMillis = startTimeMillis,
            endTimeMillis = endTimeMillis,
            typeCode = typeCode,
            steps = steps,
            caloriesMilliKcal = caloriesMilliKcal,
            distanceMeters = distanceMeters,
            durationSeconds = durationSeconds,
            avgBpm = avgBpm,
            cadence = cadence,
            paceRaw = paceRaw,
            speedRaw = speedRaw,
            warmupDuration = warmupDuration,
            burningDuration = burningDuration,
            aerobicDuration = aerobicDuration,
            anaerobicDuration = anaerobicDuration,
            limitDuration = limitDuration,
            restingDuration = restingDuration,
            maxBpm = maxBpm,
            minBpm = minBpm,
            laps = laps,
            actionCount = actionCount,
            maxConsecutiveActionCount = maxConsecutiveActionCount,
            interruptActionCount = interruptActionCount,
            actionRate = actionRate,
            swolf = swolf,
            elevationNow = elevationNow,
            elevationGain = elevationGain,
            elevationLoss = elevationLoss,
            actionPosture = actionPosture,
            actualDuration1 = actualDuration1,
            actualDuration2 = actualDuration2,
            actualDuration3 = actualDuration3,
            strike = strike,
            aerobicTrainingEffect = aerobicTrainingEffect,
            anaerobicTrainingEffect = anaerobicTrainingEffect,
            recoveryTime = recoveryTime,
            poolLength = poolLength,
            vo2maxRaw = vo2maxRaw,
            maxPressure = maxPressure,
            minPressure = minPressure,
            supportedNav = supportedNav,
        )
    }

    private class PointBuilder(val timeMillis: Long) {
        var steps = -255L
        var calories = -255L
        var distance = -255L
        var duration = -255L
        var bpm = -255
        var pace = -255
        var speed = -255
        var actionPosture = 0
        var currentSwolf = 0
        var actionCount = 0
        var currentDuration = 0
        var avgActionRate = 0
        var maxActionRate = 0
        var currentAvgPace = 0
        var consecutiveActionCount = 0

        fun build() = WorkoutPointRecord(
            timeMillis = timeMillis,
            steps = steps,
            calories = calories,
            distance = distance,
            duration = duration,
            bpm = bpm,
            pace = pace,
            speed = speed,
            actionPosture = actionPosture,
            currentSwolf = currentSwolf,
            actionCount = actionCount,
            currentDuration = currentDuration,
            avgActionRate = avgActionRate,
            maxActionRate = maxActionRate,
            currentAvgPace = currentAvgPace,
            consecutiveActionCount = consecutiveActionCount,
        )
    }
}
