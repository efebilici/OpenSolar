package com.cse317.haylou.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.cse317.haylou.model.WatchMetrics
import java.util.ArrayDeque
import java.util.Locale

class HaylouBleClient(
    private val context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onState(state: State, message: String)
        fun onMetrics(metrics: WatchMetrics)
        fun onLog(message: String)
    }

    enum class State {
        IDLE,
        SCANNING,
        CONNECTING,
        DISCOVERING,
        READY,
        DISCONNECTED,
        ERROR,
    }

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter

    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private val notifyCharacteristics = ArrayList<BluetoothGattCharacteristic>()
    private val descriptorQueue = ArrayDeque<BluetoothGattCharacteristic>()
    private val writeQueue = ArrayDeque<ByteArray>()
    private var descriptorWriteInProgress = false
    private var characteristicWriteInProgress = false
    private var ready = false
    private var manualDisconnect = false
    private var reconnectAttempts = 0
    private var lastDevice: BluetoothDevice? = null
    private var metrics = WatchMetrics()
    private var rxBuffer = ByteArray(0)
    private var pollTick = 0
    private var polling = false

    private val scanTimeout = Runnable {
        stopScan()
        if (!ready) {
            listener.onState(
                State.ERROR,
                "No Haylou watch found. Make sure the watch is awake and disconnected from the phone.",
            )
        }
    }

    private val descriptorTimeout = Runnable {
        if (descriptorWriteInProgress) {
            descriptorWriteInProgress = false
            listener.onLog("descriptor write timeout")
            writeNextDescriptor()
        }
    }

    private val writeTimeout = Runnable {
        if (characteristicWriteInProgress) {
            characteristicWriteInProgress = false
            listener.onLog("characteristic write timeout")
            drainWriteQueue()
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!ready) return
            pollTick++
            send(Protocol.buildHeartRateRequest())
            if (pollTick % 6 == 0) send(Protocol.buildBatteryRequest())
            if (pollTick % 12 == 0) send(Protocol.buildStepsRequest())
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name
            listener.onLog(
                String.format(
                    Locale.US,
                    "scan %s  %s  rssi=%d",
                    result.device.address,
                    name ?: "(no name)",
                    result.rssi,
                ),
            )
            if (isWatchName(name)) {
                listener.onLog("found watch: ${name ?: result.device.address}")
                stopScan()
                connect(result.device)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            listener.onState(State.ERROR, "BLE scan failed: $errorCode")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                listener.onState(State.DISCOVERING, "Connected, discovering services...")
                @SuppressLint("MissingPermission")
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                ready = false
                stopPolling()
                closeGatt()
                listener.onState(State.DISCONNECTED, "Disconnected (status $status)")
                if (!manualDisconnect && reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
                    scheduleReconnect()
                }
            } else if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onState(State.ERROR, "GATT error: $status")
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onState(State.ERROR, "Service discovery failed: $status")
                return
            }
            val service = gatt.getService(Protocol.WRITE_SERVICE)
            if (service == null) {
                listener.onState(
                    State.ERROR,
                    "Realtek 0x01FF service not found. This firmware may use the 0x6006 protocol.",
                )
                dumpServices(gatt)
                return
            }
            writeCharacteristic = service.getCharacteristic(Protocol.WRITE_CHARACTERISTIC)
            notifyCharacteristics.clear()
            // Notify characteristics may live in a different service, so search all
            // discovered services by UUID instead of assuming they share 0x01FF.
            for (candidateService in gatt.services) {
                for (uuid in Protocol.NOTIFY_CHARACTERISTICS) {
                    candidateService.getCharacteristic(uuid)?.let { characteristic ->
                        if (notifyCharacteristics.none { it.uuid == characteristic.uuid }) {
                            notifyCharacteristics.add(characteristic)
                        }
                    }
                }
            }
            if (writeCharacteristic == null) {
                listener.onState(State.ERROR, "Write characteristic 0x02FF not found.")
                return
            }
            if (notifyCharacteristics.isEmpty()) {
                listener.onState(State.ERROR, "No notify characteristic (0x03FF/0x05FF) found.")
                return
            }
            listener.onLog("write=${writeCharacteristic?.uuid}")
            notifyCharacteristics.forEach { listener.onLog("notify=${it.uuid}") }

            listener.onState(State.DISCOVERING, "Requesting MTU...")
            if (!gatt.requestMtu(247)) {
                listener.onLog("requestMtu returned false; continuing with default MTU")
                enableNotifications()
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            listener.onLog("mtu=$mtu (status $status)")
            enableNotifications()
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            @Suppress("DEPRECATION")
            handleNotification(characteristic.uuid, characteristic.value ?: return)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleNotification(characteristic.uuid, value)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            handler.removeCallbacks(writeTimeout)
            characteristicWriteInProgress = false
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onLog("write failed: status $status")
            }
            drainWriteQueue()
        }

        @Deprecated("Deprecated in API 33")
        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            handler.removeCallbacks(descriptorTimeout)
            descriptorWriteInProgress = false
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onLog("descriptor write failed: status $status")
            }
            writeNextDescriptor()
        }
    }

    fun startScan() {
        if (!hasPermissions()) {
            listener.onState(State.ERROR, "Bluetooth permissions are missing.")
            return
        }
        val localAdapter = adapter
        if (localAdapter == null || !localAdapter.isEnabled) {
            listener.onState(State.ERROR, "Bluetooth is off. Turn it on and try again.")
            return
        }
        manualDisconnect = false
        reconnectAttempts = 0
        ready = false
        scanner = localAdapter.bluetoothLeScanner
        if (scanner == null) {
            listener.onState(State.ERROR, "BLE scanner unavailable.")
            return
        }
        listener.onState(State.SCANNING, "Scanning for Haylou Solar Pro...")
        @SuppressLint("MissingPermission")
        scanner?.startScan(scanCallback)
        handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS)
    }

    fun stopScan() {
        handler.removeCallbacks(scanTimeout)
        if (hasPermissions()) {
            @SuppressLint("MissingPermission")
            scanner?.stopScan(scanCallback)
        }
        scanner = null
    }

    fun refreshAll() {
        if (!ready) {
            listener.onLog("not ready")
            return
        }
        send(Protocol.buildBatteryRequest())
        send(Protocol.buildStepsRequest())
        send(Protocol.buildHeartRateRequest())
    }

    fun disconnect() {
        manualDisconnect = true
        handler.removeCallbacksAndMessages(null)
        stopScan()
        stopPolling()
        ready = false
        @SuppressLint("MissingPermission")
        gatt?.disconnect()
        closeGatt()
        listener.onState(State.DISCONNECTED, "Disconnected")
    }

    fun close() {
        manualDisconnect = true
        handler.removeCallbacksAndMessages(null)
        stopScan()
        stopPolling()
        closeGatt()
    }

    fun hasPermissions(): Boolean {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return required.all {
            ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    private fun connect(device: BluetoothDevice) {
        lastDevice = device
        listener.onState(State.CONNECTING, "Connecting to ${device.name ?: device.address}...")
        gatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications() {
        val localGatt = gatt ?: return
        descriptorQueue.clear()
        for (characteristic in notifyCharacteristics) {
            if (!localGatt.setCharacteristicNotification(characteristic, true)) {
                listener.onLog("setCharacteristicNotification failed for ${characteristic.uuid}")
                continue
            }
            val descriptor = characteristic.getDescriptor(Protocol.CCCD)
            if (descriptor == null) {
                listener.onLog("CCCD missing for ${characteristic.uuid}")
                continue
            }
            descriptorQueue.add(characteristic)
        }
        if (descriptorQueue.isEmpty()) {
            onReady()
            return
        }
        writeNextDescriptor()
    }

    @SuppressLint("MissingPermission")
    private fun writeNextDescriptor() {
        val localGatt = gatt ?: return
        if (descriptorWriteInProgress) return
        val characteristic = descriptorQueue.poll() ?: run {
            onReady()
            return
        }
        val descriptor = characteristic.getDescriptor(Protocol.CCCD) ?: run {
            writeNextDescriptor()
            return
        }
        val enable = if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        descriptorWriteInProgress = true
        handler.postDelayed(descriptorTimeout, 3_000L)
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            localGatt.writeDescriptor(descriptor, enable) == 0
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = enable
            @Suppress("DEPRECATION")
            localGatt.writeDescriptor(descriptor)
        }
        if (!started) {
            handler.removeCallbacks(descriptorTimeout)
            descriptorWriteInProgress = false
            listener.onLog("writeDescriptor failed for ${characteristic.uuid}")
            writeNextDescriptor()
        }
    }

    private fun onReady() {
        if (ready) return
        ready = true
        reconnectAttempts = 0
        listener.onState(State.READY, "Ready")
        // Initial snapshot, then the periodic poll loop.
        send(Protocol.buildBatteryRequest())
        send(Protocol.buildStepsRequest())
        send(Protocol.buildHeartRateRequest())
        startPolling()
    }

    private fun startPolling() {
        if (polling) return
        polling = true
        pollTick = 0
        handler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
    }

    private fun stopPolling() {
        polling = false
        handler.removeCallbacks(pollRunnable)
    }

    private fun scheduleReconnect() {
        reconnectAttempts++
        val delay = 2_000L * reconnectAttempts
        listener.onLog("reconnect attempt $reconnectAttempts in ${delay}ms")
        handler.postDelayed({
            val device = lastDevice
            if (!manualDisconnect && device != null && reconnectAttempts <= MAX_RECONNECT_ATTEMPTS) {
                connect(device)
            }
        }, delay)
    }

    private fun send(payload: ByteArray) {
        if (!ready) return
        val frame = Protocol.buildFrame(payload)
        writeQueue.add(frame)
        listener.onLog("-> ${frame.toHex()}")
        drainWriteQueue()
    }

    @SuppressLint("MissingPermission")
    private fun drainWriteQueue() {
        val localGatt = gatt ?: return
        val characteristic = writeCharacteristic ?: return
        if (characteristicWriteInProgress) return
        val frame = writeQueue.poll() ?: return
        val type = if (
            characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
        ) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        characteristicWriteInProgress = true
        handler.postDelayed(writeTimeout, 3_000L)
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            localGatt.writeCharacteristic(characteristic, frame, type) == 0
        } else {
            @Suppress("DEPRECATION")
            characteristic.writeType = type
            @Suppress("DEPRECATION")
            characteristic.value = frame
            @Suppress("DEPRECATION")
            localGatt.writeCharacteristic(characteristic)
        }
        if (!started) {
            handler.removeCallbacks(writeTimeout)
            characteristicWriteInProgress = false
            listener.onLog("writeCharacteristic failed")
        } else if (type == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
            // No onCharacteristicWrite callback is guaranteed for a
            // write-without-response, so pace the next frame ourselves.
            handler.removeCallbacks(writeTimeout)
            characteristicWriteInProgress = false
            handler.postDelayed({ drainWriteQueue() }, 80L)
        }
    }

    private fun handleNotification(uuid: java.util.UUID, value: ByteArray) {
        listener.onLog("<- $uuid ${value.toHex()}")
        rxBuffer += value
        val result = Protocol.extractFrames(rxBuffer)
        rxBuffer = result.remainder
        for (payload in result.frames) {
            try {
                val decoded = Protocol.decode(payload)
                applyDecoded(decoded, payload)
            } catch (exception: Exception) {
                listener.onLog("decode failed: ${exception.message}")
            }
        }
    }

    private fun applyDecoded(decoded: Protocol.Decoded, payload: ByteArray) {
        var changed = false
        decoded.batteryPercent?.let {
            metrics = metrics.copy(batteryPercent = it, lastUpdatedMillis = System.currentTimeMillis())
            changed = true
        }
        decoded.steps?.let {
            metrics = metrics.copy(
                steps = it.count,
                calories = it.calorie,
                distanceMeters = it.distance,
                activeMinutes = it.activeDuration,
                lastUpdatedMillis = System.currentTimeMillis(),
            )
            changed = true
        }
        decoded.heartRate?.let {
            val current = if (it.last > 0) it.last else it.active
            metrics = metrics.copy(
                heartRate = current,
                heartRateMin = it.min,
                heartRateMax = it.max,
                lastUpdatedMillis = System.currentTimeMillis(),
            )
            changed = true
        }
        listener.onLog(
            "decoded cmd=${decoded.cmd} battery=${decoded.batteryPercent} " +
                "steps=${decoded.steps?.count} hr=${decoded.heartRate?.last}",
        )
        if (changed) listener.onMetrics(metrics)
        if (resultIsEmpty(decoded)) listener.onLog("payload=${payload.toHex()}")
    }

    private fun resultIsEmpty(decoded: Protocol.Decoded): Boolean =
        decoded.batteryPercent == null && decoded.steps == null && decoded.heartRate == null

    private fun closeGatt() {
        handler.removeCallbacks(descriptorTimeout)
        handler.removeCallbacks(writeTimeout)
        gatt?.close()
        gatt = null
        writeCharacteristic = null
        notifyCharacteristics.clear()
        descriptorQueue.clear()
        writeQueue.clear()
        descriptorWriteInProgress = false
        characteristicWriteInProgress = false
        rxBuffer = ByteArray(0)
    }

    @SuppressLint("MissingPermission")
    private fun dumpServices(gatt: BluetoothGatt) {
        for (service in gatt.services) {
            listener.onLog("service ${service.uuid}")
            for (characteristic in service.characteristics) {
                listener.onLog("  char ${characteristic.uuid} ${characteristic.properties}")
            }
        }
    }

    private fun isWatchName(name: String?): Boolean {
        val lower = name?.lowercase(Locale.US) ?: return false
        return lower.contains("haylou") || lower.contains("solar") || lower.contains("ls18")
    }

    private fun ByteArray.toHex(): String = joinToString(" ") { String.format("%02X", it) }

    companion object {
        private const val SCAN_TIMEOUT_MS = 15_000L
        private const val POLL_INTERVAL_MS = 3_000L
        private const val MAX_RECONNECT_ATTEMPTS = 5
    }
}
