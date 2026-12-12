package io.github.efebilici.opensolar

import android.app.Application

class OpenSolarApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
