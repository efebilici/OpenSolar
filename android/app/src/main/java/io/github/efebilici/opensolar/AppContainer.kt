package io.github.efebilici.opensolar

import android.content.Context
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.data.ExportManager
import io.github.efebilici.opensolar.data.OpenSolarDatabase
import io.github.efebilici.opensolar.data.SettingsStore
import io.github.efebilici.opensolar.data.WatchRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val session = WatchSession(context)
    private val settings = SettingsStore(context)
    private val database = OpenSolarDatabase.build(context)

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
}
