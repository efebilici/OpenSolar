package io.github.efebilici.opensolar

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.efebilici.opensolar.ui.OpenSolarApp
import io.github.efebilici.opensolar.ui.theme.OpenSolarTheme

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as OpenSolarApp).container
        setContent {
            val vm: MainViewModel = viewModel(
                factory = MainViewModel.factory(
                    repository = container.repository,
                    exporter = container.exporter,
                    companion = container.companion,
                ),
            )
            val themeMode by vm.theme.collectAsStateWithLifecycle()
            OpenSolarTheme(themeMode = themeMode) {
                OpenSolarApp(vm)
            }
        }
    }
}
