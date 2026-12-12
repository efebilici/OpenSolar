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
    private var writeCooldown = false
    private var writeRetries = 0
    private var ready = false
    private var manualDisconnect = false
    private var reconnectAttempts = 0
    private var lastDevice: BluetoothDevice? = null
    private var metrics = WatchMetrics()
    private var rxBuffer = ByteArray(0)
    private var rawRxBuffer = ByteArray(0)
    private var rawMode = false
    private var pollTick = 0
    private var polling = false
    private var sportPollActive = false
    private var awaitingSportCount = false
    private var sportStepsTotal = 0L
    private var sportStartMillis = 0L
    private var sportEndMillis = 0L
    private var probeActive = false
    private var probeIndex = 0
    private var probeAwaitingCount = false
    private var probeStartMillis = 0L
    private var probeEndMillis = 0L
    private var probeFrames = 0
    private var probePoints = 0

    private enum class ProbeMetric(val label: String, val type: Int, val lookbackMs: Long) {
        SLEEP("sleep", 3, 30 * 60 * 60 * 1000L),
        HEART_RATE("heart rate", 4, 6 * 60 * 60 * 1000L),
        STRESS("stress", 5, 24 * 60 * 60 * 1000L),
        SPO2("spo2", 6, 48 * 60 * 60 * 1000L),
    }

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
            if (probeActive) {
                handler.postDelayed(this, POLL_INTERVAL_MS)
                return
            }
            pollTick++
            if (rawMode) {
                if (pollTick % 3 == 0) sendRaw(RawProtocol.battery())
                sendRaw(RawProtocol.newestHeartRate())
                if (pollTick % 6 == 0) requestSteps()
            } else {
                send(Protocol.buildHeartRateRequest())
                if (pollTick % 6 == 0) send(Protocol.buildBatteryRequest())
                if (pollTick % 12 == 0) send(Protocol.buildStepsRequest())
            }
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val sportDataFallback = Runnable {
        if (ready && sportPollActive && awaitingSportCount) {
            listener.onLog("sport count timed out; requesting data anyway")
            sendSportDataRequest()
        }
    }

    private val probeTimeFormat =
        java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")

    private val probeCountDone = Runnable {
        if (probeActive && probeAwaitingCount) startProbeData()
    }

    private val probeDataDone = Runnable {
        if (!probeActive) return@Runnable
        val metric = PROBE_METRICS[probeIndex]
        listener.onLog("probe ${metric.label}: frames=$probeFrames points=$probePoints")
        probeIndex++
        beginProbeMetric()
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
            val realtekService = gatt.getService(Protocol.WRITE_SERVICE)
            val rawService = gatt.getService(RawProtocol.SERVICE)
            rawMode = false
            writeCharacteristic = null
            notifyCharacteristics.clear()

            if (realtekService != null) {
                writeCharacteristic = realtekService.getCharacteristic(Protocol.WRITE_CHARACTERISTIC)
                if (writeCharacteristic == null) {
                    listener.onState(State.ERROR, "Realtek write characteristic 0x02FF not found.")
                    return
                }
            } else if (rawService != null) {
                rawMode = true
                writeCharacteristic = rawService.getCharacteristic(RawProtocol.WRITE)
                if (writeCharacteristic == null) {
                    listener.onState(State.ERROR, "0x6006 write characteristic 0x8001 not found.")
                    return
                }
                listener.onLog("using 0x6006 raw protocol")
            } else {
                listener.onState(
                    State.ERROR,
                    "Neither 0x01FF nor 0x6006 service found.",
                )
                dumpServices(gatt)
                return
            }

            // Notify characteristics may live in a different service, so search all
            // discovered services by UUID instead of assuming they share a service.
            val notifyUuids = if (rawMode) RawProtocol.NOTIFY else Protocol.NOTIFY_CHARACTERISTICS
            for (candidateService in gatt.services) {
                for (uuid in notifyUuids) {
                    candidateService.getCharacteristic(uuid)?.let { characteristic ->
                        if (notifyCharacteristics.none { it.uuid == characteristic.uuid }) {
                            notifyCharacteristics.add(characteristic)
                        }
                    }
                }
            }
            if (notifyCharacteristics.isEmpty()) {
                listener.onState(State.ERROR, "No notify characteristics found.")
                return
            }
            listener.onLog("write=${writeCharacteristic?.uuid}")
            notifyCharacteristics.forEach { listener.onLog("notify=${it.uuid}") }

            if (rawMode) {
                // Raw 0x6006 frames are tiny; default MTU is sufficient.
                listener.onState(State.DISCOVERING, "Enabling notifications...")
                enableNotifications()
            } else {
                listener.onState(State.DISCOVERING, "Requesting MTU...")
                if (!gatt.requestMtu(247)) {
                    listener.onLog("requestMtu returned false; continuing with default MTU")
                    enableNotifications()
                }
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
            writeCooldown = true
            writeRetries = 0
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onLog("write failed: status $status")
            }
            handler.postDelayed({
                writeCooldown = false
                drainWriteQueue()
            }, 60L)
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
        if (rawMode) {
            sendRaw(RawProtocol.battery())
            sendRaw(RawProtocol.newestHeartRate())
            requestSteps()
        } else {
            send(Protocol.buildBatteryRequest())
            send(Protocol.buildStepsRequest())
            send(Protocol.buildHeartRateRequest())
        }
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
        if (rawMode) {
            sendRaw(RawProtocol.setDeviceTime())
            sendRaw(RawProtocol.deviceInfo())
            sendRaw(RawProtocol.userInfo())
            sendRaw(RawProtocol.bindState())
            handler.postDelayed({
                if (!ready || !rawMode) return@postDelayed
                sendRaw(RawProtocol.battery())
                sendRaw(RawProtocol.newestHeartRate())
                startHistoryProbe()
            }, 1_500L)
        } else {
            // Initial snapshot, then the periodic poll loop.
            send(Protocol.buildBatteryRequest())
            send(Protocol.buildStepsRequest())
            send(Protocol.buildHeartRateRequest())
        }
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

    private fun requestSteps() {
        if (!ready) return
        sportPollActive = true
        awaitingSportCount = true
        sportStepsTotal = 0
        sportEndMillis = System.currentTimeMillis()
        sportStartMillis = java.time.LocalDate.now()
            .atStartOfDay(java.time.ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        handler.removeCallbacks(sportDataFallback)
        sendRaw(RawProtocol.sportCount(sportStartMillis, sportEndMillis))
        handler.postDelayed(sportDataFallback, SPORT_COUNT_TIMEOUT_MS)
    }

    private fun sendSportDataRequest() {
        if (!ready || !sportPollActive) return
        awaitingSportCount = false
        handler.removeCallbacks(sportDataFallback)
        sendRaw(RawProtocol.sportData(sportStartMillis, sportEndMillis))
    }

    private fun startHistoryProbe() {
        if (!ready || !rawMode || probeActive) return
        probeActive = true
        probeIndex = 0
        listener.onLog("probe: starting read-only history capture")
        beginProbeMetric()
    }

    private fun beginProbeMetric() {
        if (!probeActive) return
        if (probeIndex >= PROBE_METRICS.size) {
            finishHistoryProbe()
            return
        }
        val metric = PROBE_METRICS[probeIndex]
        probeEndMillis = System.currentTimeMillis()
        probeStartMillis = probeEndMillis - metric.lookbackMs
        probeAwaitingCount = true
        probeFrames = 0
        probePoints = 0
        handler.removeCallbacks(probeCountDone)
        handler.removeCallbacks(probeDataDone)
        listener.onLog(
            "probe ${metric.label}: range " +
                "${formatProbeTime(probeStartMillis)}..${formatProbeTime(probeEndMillis)}",
        )
        sendRaw(RawProtocol.countRequest(metric.type, probeStartMillis, probeEndMillis))
        handler.postDelayed(probeCountDone, PROBE_COUNT_WAIT_MS)
    }

    private fun startProbeData() {
        if (!probeActive) return
        handler.removeCallbacks(probeCountDone)
        probeAwaitingCount = false
        val metric = PROBE_METRICS[probeIndex]
        sendRaw(RawProtocol.historyData(metric.type, probeStartMillis, probeEndMillis))
        handler.postDelayed(probeDataDone, PROBE_DATA_WINDOW_MS)
    }

    private fun handleProbeFrame(payload: ByteArray) {
        val metric = PROBE_METRICS[probeIndex]
        probeFrames++
        if (probeAwaitingCount) {
            val count = RawProtocol.parseCount(payload, metric.type)
            listener.onLog("probe ${metric.label}: count=${count ?: "?"}")
            return
        }
        when (metric) {
            ProbeMetric.SLEEP -> {
                val points = RawProtocol.parseSleep(payload)
                probePoints += points.size
                for (point in points.take(12)) {
                    listener.onLog(
                        "probe sleep ${formatProbeTime(point.timeSeconds * 1000)} " +
                            "state=${point.state}",
                    )
                }
            }

            ProbeMetric.HEART_RATE -> {
                val points = RawProtocol.parseHeartRates(payload)
                probePoints += points.size
                val measured = points.filter { it.bpm > 0 }
                if (measured.isNotEmpty()) {
                    listener.onLog(
                        "probe heart rate: ${measured.size} samples, " +
                            "min=${measured.minOf { it.bpm }}, max=${measured.maxOf { it.bpm }}, " +
                            "first=${measured.first().bpm}@" +
                            "${formatProbeTime(measured.first().timeSeconds * 1000)}, " +
                            "last=${measured.last().bpm}@" +
                            "${formatProbeTime(measured.last().timeSeconds * 1000)}",
                    )
                }
            }

            ProbeMetric.STRESS -> {
                val points = RawProtocol.parseStress(payload)
                probePoints += points.size
                val measured = points.filter { it.stress >= 0 }
                if (measured.isNotEmpty()) {
                    listener.onLog(
                        "probe stress: ${measured.size} samples, " +
                            "min=${measured.minOf { it.stress }}, " +
                            "max=${measured.maxOf { it.stress }}, " +
                            "last=${measured.last().stress}",
                    )
                }
            }

            ProbeMetric.SPO2 -> {
                val points = RawProtocol.parseSpo2(payload)
                probePoints += points.size
                val measured = points.filter { it.spo2 > 0 }
                if (measured.isNotEmpty()) {
                    listener.onLog(
                        "probe spo2: ${measured.size} samples, " +
                            "min=${measured.minOf { it.spo2 }}, " +
                            "max=${measured.maxOf { it.spo2 }}, " +
                            "last=${measured.last().spo2}",
                    )
                }
            }
        }
    }

    private fun finishHistoryProbe() {
        probeActive = false
        probeAwaitingCount = false
        handler.removeCallbacks(probeCountDone)
        handler.removeCallbacks(probeDataDone)
        listener.onLog("probe: complete")
        if (ready && rawMode) {
            sendRaw(RawProtocol.battery())
            sendRaw(RawProtocol.newestHeartRate())
            requestSteps()
        }
    }

    private fun formatProbeTime(millis: Long): String =
        probeTimeFormat.format(
            java.time.Instant.ofEpochMilli(millis)
                .atZone(java.time.ZoneId.systemDefault()),
        )

    private fun send(payload: ByteArray) {
        if (!ready) return
        sendRaw(Protocol.buildFrame(payload))
    }

    private fun sendRaw(frame: ByteArray) {
        if (!ready) return
        writeQueue.add(frame)
        listener.onLog("-> ${frame.toHex()}")
        drainWriteQueue()
    }

    @SuppressLint("MissingPermission")
    private fun drainWriteQueue() {
        val localGatt = gatt ?: return
        val characteristic = writeCharacteristic ?: return
        if (characteristicWriteInProgress || writeCooldown) return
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
            writeCooldown = true
            if (writeRetries < 3) {
                writeRetries++
                writeQueue.addFirst(frame)
                listener.onLog("write busy; retry $writeRetries")
                handler.postDelayed({
                    writeCooldown = false
                    drainWriteQueue()
                }, 120L)
            } else {
                writeRetries = 0
                listener.onLog("writeCharacteristic failed permanently")
                handler.postDelayed({
                    writeCooldown = false
                    drainWriteQueue()
                }, 120L)
            }
        } else {
            writeRetries = 0
            if (type == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
                // No onCharacteristicWrite callback is guaranteed for a
                // write-without-response, so pace the next frame ourselves.
                handler.removeCallbacks(writeTimeout)
                characteristicWriteInProgress = false
                writeCooldown = true
                handler.postDelayed({
                    writeCooldown = false
                    drainWriteQueue()
                }, 100L)
            }
        }
    }

    private fun handleNotification(uuid: java.util.UUID, value: ByteArray) {
        listener.onLog("<- $uuid ${value.toHex()}")
        if (rawMode) {
            rawRxBuffer += value
            val result = RawProtocol.extractFrames(rawRxBuffer)
            rawRxBuffer = result.remainder
            for (frame in result.frames) {
                listener.onLog("frame ${RawProtocol.describe(frame)}")
                applyRawFrame(frame)
            }
            return
        }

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

    private fun applyRawFrame(frame: ByteArray) {
        if (frame.size < 6) return
        val cmd0 = frame[1].toInt() and 0xFF
        val cmd1 = frame[2].toInt() and 0xFF
        val length = (frame[3].toInt() and 0xFF) or ((frame[4].toInt() and 0xFF) shl 8)
        val payloadEnd = (5 + length).coerceAtMost(frame.size - 1)
        val payload = frame.copyOfRange(5, payloadEnd)
        val values = payload.map { it.toInt() and 0xFF }

        var changed = false
        when {
            cmd0 == 0x08 -> {
                val battery = RawProtocol.batteryPercent(frame) ?: values.lastOrNull { it in 1..100 }
                if (battery != null) {
                    metrics = metrics.copy(
                        batteryPercent = battery,
                        lastUpdatedMillis = System.currentTimeMillis(),
                    )
                    changed = true
                }
            }

            cmd0 == 0x62 && cmd1 == 0x80 -> {
                val hr = values.getOrNull(6)?.takeIf { it in 30..220 }
                if (hr != null) {
                    metrics = metrics.copy(
                        heartRate = hr,
                        lastUpdatedMillis = System.currentTimeMillis(),
                    )
                    changed = true
                }
            }

            cmd0 == 0x16 && values.size >= 2 -> {
                val hr = values.lastOrNull { it in 30..220 }
                if (hr != null) {
                    metrics = metrics.copy(
                        heartRate = hr,
                        lastUpdatedMillis = System.currentTimeMillis(),
                    )
                    changed = true
                }
            }

            cmd0 == 0xE0 && cmd1 == 0x71 -> {
                var index = 0
                while (index + 2 <= values.size) {
                    val type = values[index]
                    val unitLength = values[index + 1]
                    val start = index + 2
                    val end = start + unitLength
                    if (end > values.size) break
                    if (unitLength == 1) {
                        val value = values[start]
                        if (value in 30..220) {
                            metrics = metrics.copy(
                                heartRate = value,
                                lastUpdatedMillis = System.currentTimeMillis(),
                            )
                            changed = true
                        }
                    } else if (type == 11 && unitLength == 15) {
                        val unit = payload.copyOfRange(start, end)
                        val steps = RawProtocol.leIntPublic(unit, 4, 4)
                        if (steps > 0) {
                            metrics = metrics.copy(
                                steps = steps.toInt(),
                                lastUpdatedMillis = System.currentTimeMillis(),
                            )
                            changed = true
                        }
                    }
                    index = end
                }
            }

            cmd0 == 0x03 && cmd1 == 0x80 -> {
                listener.onLog("device info payload=${payload.joinToString(" ") { "%02X".format(it) }}")
            }

            cmd0 == 0x30 && cmd1 == 0x80 -> {
                listener.onLog("user info payload=${payload.joinToString(" ") { "%02X".format(it) }}")
            }

            cmd0 == 0xBE -> {
                if (probeActive) {
                    handleProbeFrame(payload)
                } else if (!sportPollActive) {
                    listener.onLog("sport frame ignored cmd1=$cmd1 len=${payload.size}")
                } else if (awaitingSportCount) {
                    val count = RawProtocol.parseCount(payload, 1)
                    if (count == null) {
                        listener.onLog("sport count parse failed len=${payload.size}")
                    } else {
                        listener.onLog("sport count=$count")
                    }
                    sendSportDataRequest()
                } else {
                    val frameSteps = RawProtocol.sumSportSteps(payload)
                    sportStepsTotal += frameSteps
                    listener.onLog(
                        "sport frame cmd1=$cmd1 len=${payload.size} " +
                            "steps+=$frameSteps total=$sportStepsTotal",
                    )
                    metrics = metrics.copy(
                        steps = sportStepsTotal.toInt(),
                        lastUpdatedMillis = System.currentTimeMillis(),
                    )
                    changed = true
                }
            }
        }
        if (changed) listener.onMetrics(metrics)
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
        handler.removeCallbacks(sportDataFallback)
        handler.removeCallbacks(probeCountDone)
        handler.removeCallbacks(probeDataDone)
        gatt?.close()
        gatt = null
        writeCharacteristic = null
        notifyCharacteristics.clear()
        descriptorQueue.clear()
        writeQueue.clear()
        descriptorWriteInProgress = false
        characteristicWriteInProgress = false
        writeCooldown = false
        writeRetries = 0
        rxBuffer = ByteArray(0)
        rawRxBuffer = ByteArray(0)
        rawMode = false
        sportPollActive = false
        awaitingSportCount = false
        sportStepsTotal = 0
        probeActive = false
        probeAwaitingCount = false
        probeIndex = 0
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
        private val PROBE_METRICS = ProbeMetric.values().toList()
        private const val SCAN_TIMEOUT_MS = 15_000L
        private const val POLL_INTERVAL_MS = 3_000L
        private const val SPORT_COUNT_TIMEOUT_MS = 500L
        private const val PROBE_COUNT_WAIT_MS = 800L
        private const val PROBE_DATA_WINDOW_MS = 2_500L
        private const val MAX_RECONNECT_ATTEMPTS = 5
    }
}
