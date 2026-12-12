package com.cse317.haylou

import android.Manifest
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.cse317.haylou.ble.HaylouBleClient
import com.cse317.haylou.databinding.ActivityMainBinding
import com.cse317.haylou.model.WatchMetrics
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), HaylouBleClient.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var client: HaylouBleClient
    private val logBuilder = StringBuilder()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val numberFormat = NumberFormat.getIntegerInstance()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.all { it }) {
            client.startScan()
        } else {
            log(getString(R.string.permission_denied))
            toast(getString(R.string.permission_denied))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        client = HaylouBleClient(this, this)

        binding.scanButton.setOnClickListener {
            if (client.hasPermissions()) {
                client.startScan()
            } else {
                permissionLauncher.launch(requiredPermissions())
            }
        }
        binding.refreshButton.setOnClickListener { client.refreshAll() }
        binding.disconnectButton.setOnClickListener { client.disconnect() }

        binding.statusDot.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, R.color.muted))
        log("Ready. Press Scan & connect, then keep the watch nearby.")
    }

    override fun onDestroy() {
        client.close()
        super.onDestroy()
    }

    override fun onState(state: HaylouBleClient.State, message: String) {
        runOnUiThread {
            binding.statusText.text = message
            val color = when (state) {
                HaylouBleClient.State.READY -> R.color.success
                HaylouBleClient.State.SCANNING,
                HaylouBleClient.State.CONNECTING,
                HaylouBleClient.State.DISCOVERING,
                -> R.color.warning
                HaylouBleClient.State.ERROR -> R.color.danger
                else -> R.color.muted
            }
            binding.statusDot.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, color))

            val active = state == HaylouBleClient.State.READY ||
                state == HaylouBleClient.State.CONNECTING ||
                state == HaylouBleClient.State.DISCOVERING
            binding.refreshButton.isEnabled = active
            binding.disconnectButton.isEnabled = active
            binding.scanButton.isEnabled = state != HaylouBleClient.State.SCANNING

            log("$state: $message")
        }
    }

    override fun onMetrics(metrics: WatchMetrics) {
        runOnUiThread {
            binding.batteryValue.text = metrics.batteryPercent?.let { "$it%" } ?: getString(R.string.placeholder)
            binding.stepsValue.text = metrics.steps?.let { numberFormat.format(it) } ?: getString(R.string.placeholder)
            binding.hrValue.text = metrics.heartRate?.takeIf { it > 0 }?.let { "$it bpm" }
                ?: getString(R.string.placeholder)

            val updated = timeFormat.format(Date(metrics.lastUpdatedMillis))
            binding.deviceText.text = "Last update $updated"
        }
    }

    override fun onLog(message: String) {
        runOnUiThread { log(message) }
    }

    private fun log(message: String) {
        val line = "[${timeFormat.format(Date())}] $message\n"
        logBuilder.append(line)
        if (logBuilder.length > MAX_LOG_CHARS) {
            logBuilder.delete(0, logBuilder.length - KEEP_LOG_CHARS)
        }
        binding.logText.text = logBuilder
        binding.logScroll.post {
            binding.logScroll.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    companion object {
        private const val MAX_LOG_CHARS = 80_000
        private const val KEEP_LOG_CHARS = 70_000
    }
}
