package io.github.efebilici.opensolar.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.GolfCourse
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pool
import androidx.compose.material.icons.rounded.Rowing
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsBasketball
import androidx.compose.material.icons.rounded.SportsMartialArts
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.SportsTennis
import androidx.compose.material.icons.rounded.SportsVolleyball
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.domain.WorkoutType
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToLong

@Composable
fun workoutTypeLabel(type: WorkoutType): String = when (type) {
    WorkoutType.OUTDOOR_WALKING -> stringResource(R.string.workout_type_outdoor_walking)
    WorkoutType.OUTDOOR_RUNNING -> stringResource(R.string.workout_type_outdoor_running)
    WorkoutType.INDOOR_WALKING -> stringResource(R.string.workout_type_indoor_walking)
    WorkoutType.INDOOR_RUNNING -> stringResource(R.string.workout_type_indoor_running)
    WorkoutType.OUTDOOR_CYCLING -> stringResource(R.string.workout_type_outdoor_cycling)
    WorkoutType.INDOOR_CYCLING -> stringResource(R.string.workout_type_indoor_cycling)
    WorkoutType.SWIMMING -> stringResource(R.string.workout_type_swimming)
    WorkoutType.HIKING -> stringResource(R.string.workout_type_hiking)
    WorkoutType.YOGA -> stringResource(R.string.workout_type_yoga)
    WorkoutType.STRENGTH_TRAINING -> stringResource(R.string.workout_type_strength_training)
    WorkoutType.ELLIPTICAL -> stringResource(R.string.workout_type_elliptical)
    WorkoutType.ROWING -> stringResource(R.string.workout_type_rowing)
    WorkoutType.JUMP_ROPE -> stringResource(R.string.workout_type_jump_rope)
    WorkoutType.HIIT -> stringResource(R.string.workout_type_hiit)
    WorkoutType.CORE_TRAINING -> stringResource(R.string.workout_type_core_training)
    WorkoutType.PILATES -> stringResource(R.string.workout_type_pilates)
    WorkoutType.DANCE -> stringResource(R.string.workout_type_dance)
    WorkoutType.BADMINTON -> stringResource(R.string.workout_type_badminton)
    WorkoutType.BASKETBALL -> stringResource(R.string.workout_type_basketball)
    WorkoutType.FOOTBALL -> stringResource(R.string.workout_type_football)
    WorkoutType.TENNIS -> stringResource(R.string.workout_type_tennis)
    WorkoutType.TABLE_TENNIS -> stringResource(R.string.workout_type_table_tennis)
    WorkoutType.VOLLEYBALL -> stringResource(R.string.workout_type_volleyball)
    WorkoutType.BOXING -> stringResource(R.string.workout_type_boxing)
    WorkoutType.MARTIAL_ARTS -> stringResource(R.string.workout_type_martial_arts)
    WorkoutType.GOLF -> stringResource(R.string.workout_type_golf)
    WorkoutType.CLIMBING -> stringResource(R.string.workout_type_climbing)
    WorkoutType.SKATING -> stringResource(R.string.workout_type_skating)
    WorkoutType.SKIING -> stringResource(R.string.workout_type_skiing)
    WorkoutType.MEDITATION -> stringResource(R.string.workout_type_meditation)
    WorkoutType.AEROBIC -> stringResource(R.string.workout_type_aerobic)
    WorkoutType.STEPPER -> stringResource(R.string.workout_type_stepper)
    WorkoutType.OTHER -> stringResource(R.string.workout_type_other)
}

fun workoutTypeIcon(type: WorkoutType): ImageVector = when (type) {
    WorkoutType.OUTDOOR_WALKING, WorkoutType.INDOOR_WALKING -> Icons.Rounded.DirectionsWalk
    WorkoutType.OUTDOOR_RUNNING, WorkoutType.INDOOR_RUNNING -> Icons.AutoMirrored.Rounded.DirectionsRun
    WorkoutType.OUTDOOR_CYCLING, WorkoutType.INDOOR_CYCLING -> Icons.AutoMirrored.Rounded.DirectionsBike
    WorkoutType.SWIMMING -> Icons.Rounded.Pool
    WorkoutType.HIKING -> Icons.Rounded.Hiking
    WorkoutType.YOGA, WorkoutType.MEDITATION -> Icons.Rounded.SelfImprovement
    WorkoutType.STRENGTH_TRAINING, WorkoutType.CORE_TRAINING,
    WorkoutType.ELLIPTICAL, WorkoutType.PILATES, WorkoutType.STEPPER,
    WorkoutType.OTHER -> Icons.Rounded.FitnessCenter
    WorkoutType.ROWING -> Icons.Rounded.Rowing
    WorkoutType.JUMP_ROPE -> Icons.Rounded.FitnessCenter
    WorkoutType.HIIT -> Icons.Rounded.LocalFireDepartment
    WorkoutType.AEROBIC -> Icons.Rounded.Spa
    WorkoutType.DANCE -> Icons.Rounded.MusicNote
    WorkoutType.BADMINTON, WorkoutType.TENNIS, WorkoutType.TABLE_TENNIS -> Icons.Rounded.SportsTennis
    WorkoutType.BASKETBALL -> Icons.Rounded.SportsBasketball
    WorkoutType.FOOTBALL -> Icons.Rounded.SportsSoccer
    WorkoutType.VOLLEYBALL -> Icons.Rounded.SportsVolleyball
    WorkoutType.BOXING, WorkoutType.MARTIAL_ARTS -> Icons.Rounded.SportsMartialArts
    WorkoutType.GOLF -> Icons.Rounded.GolfCourse
    WorkoutType.CLIMBING, WorkoutType.SKATING, WorkoutType.SKIING -> Icons.Rounded.Terrain
}

fun formatWorkoutDuration(seconds: Long): String {
    val total = seconds.coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val secs = total % 60
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, secs)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, secs)
    }
}

fun formatWorkoutPace(secondsPerKm: Long): String {
    val total = secondsPerKm.coerceAtLeast(0)
    return String.format(Locale.ROOT, "%d:%02d /km", total / 60, total % 60)
}

fun formatWorkoutPaceValue(value: Float): String =
    formatWorkoutPace(value.roundToLong())

fun formatWorkoutSpeed(value: Float, locale: Locale): String =
    String.format(locale, "%.2f km/h", value)

fun formatWorkoutDistance(meters: Long, locale: Locale): String {
    val safe = meters.coerceAtLeast(0)
    return if (safe >= 1000) {
        String.format(locale, "%.2f km", safe / 1000.0)
    } else {
        "${formatWorkoutCount(safe, locale)} m"
    }
}

fun formatWorkoutCalories(caloriesMilliKcal: Long, locale: Locale): String {
    val format = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 1
    }
    val kcal = caloriesMilliKcal.coerceAtLeast(0) / 1000.0
    return "${format.format(kcal)} kcal"
}

fun formatWorkoutCount(value: Long, locale: Locale): String =
    NumberFormat.getIntegerInstance(locale).format(value)
