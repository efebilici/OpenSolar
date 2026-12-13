package io.github.efebilici.opensolar

import android.content.Context
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.companion.CallRelay
import io.github.efebilici.opensolar.companion.CompanionController
import io.github.efebilici.opensolar.companion.MusicRelay
import io.github.efebilici.opensolar.companion.NotificationRelay
import io.github.efebilici.opensolar.data.ExportManager
import io.github.efebilici.opensolar.data.OpenSolarDatabase
import io.github.efebilici.opensolar.data.SettingsStore
import io.github.efebilici.opensolar.data.WatchRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val database = OpenSolarDatabase.build(context)

    val session = WatchSession(context)
    val settings = SettingsStore(context)

    val exporter = ExportManager(
        context = context,
        dao = database.healthDao(),
        session = session,
    )

    val repository = WatchRepository(
        session = session,
        dao = database.healthDao(),
        settings = settings,
        scope = scope,
    )

    val notificationRelay = NotificationRelay(
        context = context,
        session = session,
        settings = settings,
    )

    val callRelay = CallRelay(
        context = context,
        session = session,
        settings = settings,
    )

    val musicRelay = MusicRelay(
        context = context,
        session = session,
        settings = settings,
    )

    val companion = CompanionController(
        context = context,
        session = session,
        settings = settings,
        callRelay = callRelay,
    )
}
