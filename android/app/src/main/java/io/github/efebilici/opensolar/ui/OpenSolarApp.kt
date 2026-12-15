package io.github.efebilici.opensolar.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.efebilici.opensolar.MainViewModel
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.ui.charts.ChartMetric
import io.github.efebilici.opensolar.ui.screens.DeviceScreen
import io.github.efebilici.opensolar.ui.screens.MetricDetailScreen
import io.github.efebilici.opensolar.ui.screens.SleepScreen
import io.github.efebilici.opensolar.ui.screens.SportsScreen
import io.github.efebilici.opensolar.ui.screens.TodayScreen
import io.github.efebilici.opensolar.ui.screens.TrendsScreen
import io.github.efebilici.opensolar.ui.screens.WorkoutDetailScreen

private data class BottomDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
)

private val Destinations = listOf(
    BottomDestination("today", R.string.nav_today, Icons.Rounded.WbSunny),
    BottomDestination("sports", R.string.nav_sports, Icons.Rounded.FitnessCenter),
    BottomDestination("trends", R.string.nav_trends, Icons.Rounded.ShowChart),
    BottomDestination("device", R.string.nav_device, Icons.Rounded.Watch),
)

private val TabRoutes = Destinations.map { it.route }.toSet()

@Composable
fun OpenSolarApp(vm: MainViewModel) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = currentRoute == null || currentRoute in TabRoutes

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    Destinations.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(destination.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "today",
            modifier = Modifier.padding(padding),
        ) {
            composable("today") {
                TodayScreen(
                    vm = vm,
                    onOpenMetric = { metric ->
                        navController.navigate("metric/${metric.routeName()}")
                    },
                    onOpenSleep = { navController.navigate("sleep") },
                )
            }
            composable("sports") {
                SportsScreen(
                    vm = vm,
                    onOpenWorkout = { startTimeMillis ->
                        navController.navigate("workout/$startTimeMillis")
                    },
                )
            }
            composable("trends") { TrendsScreen(vm) }
            composable("device") { DeviceScreen(vm) }
            composable("sleep") {
                SleepScreen(vm, onBack = { navController.popBackStack() })
            }
            composable("workout/{startTimeMillis}") { entry ->
                val startTimeMillis = entry.arguments
                    ?.getString("startTimeMillis")
                    ?.toLongOrNull()
                if (startTimeMillis != null) {
                    WorkoutDetailScreen(
                        vm = vm,
                        startTimeMillis = startTimeMillis,
                        onBack = { navController.popBackStack() },
                    )
                }
            }
            composable("metric/{metric}") { entry ->
                val metric = when (entry.arguments?.getString("metric")) {
                    "steps" -> ChartMetric.STEPS
                    "heart_rate" -> ChartMetric.HEART_RATE
                    "spo2" -> ChartMetric.SPO2
                    "stress" -> ChartMetric.STRESS
                    else -> ChartMetric.STEPS
                }
                MetricDetailScreen(
                    vm = vm,
                    metric = metric,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

private fun ChartMetric.routeName(): String = when (this) {
    ChartMetric.STEPS -> "steps"
    ChartMetric.HEART_RATE -> "heart_rate"
    ChartMetric.SPO2 -> "spo2"
    ChartMetric.SLEEP -> "sleep"
    ChartMetric.STRESS -> "stress"
}
