package io.github.efebilici.opensolar.domain

/**
 * Friendly groups for the watch's canonical sport ids (session key 18).
 * Unknown or unset codes fall back to [OTHER]. Codes mirror the vendor
 * `WorkoutType` enum; only type 13 (IndoorWalking) has been confirmed on an
 * LS18 capture so far.
 */
enum class WorkoutType(val codes: Set<Int>) {
    OUTDOOR_WALKING(setOf(1)),
    OUTDOOR_RUNNING(setOf(2)),
    INDOOR_WALKING(setOf(13, 273)),
    INDOOR_RUNNING(setOf(14, 40, 272)),
    OUTDOOR_CYCLING(setOf(5)),
    INDOOR_CYCLING(setOf(10, 271)),
    SWIMMING(setOf(4, 145, 146, 202, 203, 204, 205, 260, 261, 265)),
    HIKING(setOf(7, 23)),
    YOGA(setOf(15)),
    STRENGTH_TRAINING(setOf(11, 16, 172, 173, 182, 183, 184, 186, 190)),
    ELLIPTICAL(setOf(17, 266)),
    ROWING(setOf(25, 105, 157)),
    JUMP_ROPE(setOf(45, 268)),
    HIIT(setOf(109)),
    CORE_TRAINING(setOf(110)),
    PILATES(setOf(34)),
    DANCE(setOf(19, 35, 70, 71, 72, 73, 76, 77, 78, 79, 80, 81, 131, 132, 133, 134, 135, 136, 218)),
    BADMINTON(setOf(20)),
    BASKETBALL(setOf(21)),
    FOOTBALL(setOf(27, 130, 208)),
    TENNIS(setOf(30)),
    TABLE_TENNIS(setOf(28)),
    VOLLEYBALL(setOf(31, 128, 209)),
    BOXING(setOf(33, 82, 83, 84, 85, 86, 87, 88)),
    MARTIAL_ARTS(setOf(44, 48, 49, 89, 90, 91, 92, 93, 137)),
    GOLF(setOf(36)),
    CLIMBING(setOf(26)),
    SKATING(setOf(39, 56, 121, 122, 123, 206)),
    SKIING(setOf(24, 160, 161, 162, 163, 164, 165, 166, 262, 263)),
    MEDITATION(setOf(115, 194)),
    AEROBIC(setOf(111, 112, 113, 187, 196, 197)),
    STEPPER(setOf(18, 117, 198)),
    OTHER(emptySet());

    companion object {
        private val byCode: Map<Int, WorkoutType> = entries
            .flatMap { type -> type.codes.map { it to type } }
            .toMap()

        fun fromCode(code: Int?): WorkoutType = code?.let(byCode::get) ?: OTHER
    }
}
