package io.github.efebilici.opensolar.ble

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
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.efebilici.opensolar.BuildConfig
import io.github.efebilici.opensolar.model.WatchMetrics
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Owns the BLE connection to the LS18 and exposes its state as flows.
 *
 * All public methods must be called on the main thread. [queryHistory] switches
 * to the main dispatcher internally.
 */
class WatchSession(context: Context) {

    enum class State {
        IDLE,
        SCANNING,
        CONNECTING,
        DISCOVERING,
        READY,
        DISCONNECTED,
        ERROR,
    }

    data class Status(val state: State, val message: String)

    data class ScanDevice(
        val address: String,
        val name: String?,
        val rssi: Int,
        val isWatch: Boolean,
    )

    data class DeviceDetails(
        val name: String? = null,
        val address: String? = null,
        val firmware: String? = null,
    )

    sealed interface WatchEvent {
        data class MusicOperation(val operation: Int) : WatchEvent
        data object RingOff : WatchEvent
    }

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val bluetoothManager =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val _status = MutableStateFlow(Status(State.IDLE, ""))
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _metrics = MutableStateFlow(WatchMetrics())
    val metrics: StateFlow<WatchMetrics> = _metrics.asStateFlow()

    private val _events = MutableSharedFlow<WatchEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<WatchEvent> = _events.asSharedFlow()

    private val _scanResults = MutableStateFlow<List<ScanDevice>>(emptyList())
    val scanResults: StateFlow<List<ScanDevice>> = _scanResults.asStateFlow()

    private val _device = MutableStateFlow(DeviceDetails())
    val device: StateFlow<DeviceDetails> = _device.asStateFlow()

    private val devicePreferences =
        appContext.getSharedPreferences("opensolar_device", Context.MODE_PRIVATE)

    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
            if (state == BluetoothAdapter.STATE_ON && autoReconnect && !ready && !manualDisconnect) {
                connectLastDevice()
            }
        }
    }

    init {
        _device.value = DeviceDetails(
            name = devicePreferences.getString("name", null),
            address = devicePreferences.getString("address", null),
            firmware = devicePreferences.getString("firmware", null),
        )
        ContextCompat.registerReceiver(
            appContext,
            bluetoothStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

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
    @Volatile
    private var ready = false
    @Volatile
    private var manualDisconnect = false
    @Volatile
    private var autoReconnect = false
    private var reconnectAttempts = 0
    private var lastDevice: BluetoothDevice? = null
    private var rxBuffer = ByteArray(0)
    @Volatile
    private var pendingMessageAck: CompletableDeferred<Boolean>? = null
    @Volatile
    private var pendingAckCommand = 0x79
    private val messageMutex = Mutex()

    private var pollTick = 0
    private var polling = false
    private var syncing = false
    private var historyChannel: Channel<ByteArray>? = null

    private var sportPollActive = false
    private var awaitingSportCount = false
    private var sportStepsTotal = 0L
    private var sportStartMillis = 0L
    private var sportEndMillis = 0L

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val scanTimeout = Runnable {
        stopScanInternal()
        if (_status.value.state == State.SCANNING) {
            setState(State.IDLE, "Scan finished")
        }
    }

    private val descriptorTimeout = Runnable {
        if (descriptorWriteInProgress) {
            descriptorWriteInProgress = false
            log("descriptor write timeout")
            writeNextDescriptor()
        }
    }

    private val writeTimeout = Runnable {
        if (characteristicWriteInProgress) {
            characteristicWriteInProgress = false
            log("characteristic write timeout")
            drainWriteQueue()
        }
    }

    private val sportDataFallback = Runnable {
        if (ready && sportPollActive && awaitingSportCount) {
            log("sport count timed out; requesting data anyway")
            sendSportDataRequest()
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!ready) return
            if (syncing) {
                handler.postDelayed(this, POLL_INTERVAL_MS)
                return
            }
            pollTick++
            if (pollTick % 3 == 0) sendRaw(RawProtocol.battery())
            sendRaw(RawProtocol.newestHeartRate())
            if (pollTick % 6 == 0) requestSteps()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name
            log(
                String.format(
                    Locale.US,
                    "scan %s  %s  rssi=%d",
                    result.device.address,
                    name ?: "(no name)",
                    result.rssi,
                ),
            )
            if (name.isNullOrBlank()) return
            val item = ScanDevice(
                address = result.device.address,
                name = name,
                rssi = result.rssi,
                isWatch = isWatchName(name),
            )
            _scanResults.value = (
                _scanResults.value.filterNot { it.address == item.address } + item
                ).sortedWith(
                compareByDescending<ScanDevice> { it.isWatch }
                    .thenByDescending { it.rssi },
            )
        }

        override fun onScanFailed(errorCode: Int) {
            setState(State.ERROR, "BLE scan failed: $errorCode")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                setState(State.DISCOVERING, "Connected, discovering services")
                @SuppressLint("MissingPermission")
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                ready = false
                stopPolling()
                closeGatt()
                setState(State.DISCONNECTED, "Disconnected (status $status)")
                if (!manualDisconnect && (autoReconnect || reconnectAttempts < MAX_RECONNECT_ATTEMPTS)) {
                    scheduleReconnect()
                }
            } else if (status != BluetoothGatt.GATT_SUCCESS) {
                setState(State.ERROR, "GATT error: $status")
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                setState(State.ERROR, "Service discovery failed: $status")
                return
            }
            val rawService = gatt.getService(RawProtocol.SERVICE)
            if (rawService == null) {
                setState(State.ERROR, "0x6006 service not found. Is this watch an LS18?")
                dumpServices(gatt)
                return
            }
            writeCharacteristic = rawService.getCharacteristic(RawProtocol.WRITE)
            if (writeCharacteristic == null) {
                setState(State.ERROR, "0x8001 write characteristic not found")
                return
            }
            notifyCharacteristics.clear()
            for (candidateService in gatt.services) {
                for (uuid in RawProtocol.NOTIFY) {
                    candidateService.getCharacteristic(uuid)?.let { characteristic ->
                        if (notifyCharacteristics.none { it.uuid == characteristic.uuid }) {
                            notifyCharacteristics.add(characteristic)
                        }
                    }
                }
            }
            if (notifyCharacteristics.isEmpty()) {
                setState(State.ERROR, "No notify characteristics found")
                return
            }
            log("write=${writeCharacteristic?.uuid}")
            notifyCharacteristics.forEach { log("notify=${it.uuid}") }
            setState(State.DISCOVERING, "Enabling notifications")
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
                log("write failed: status $status")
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
                log("descriptor write failed: status $status")
            }
            writeNextDescriptor()
        }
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

    fun isBluetoothEnabled(): Boolean = adapter?.isEnabled == true

    fun startScan() {
        if (!hasPermissions()) {
            setState(State.ERROR, "Bluetooth permissions are missing")
            return
        }
        val localAdapter = adapter
        if (localAdapter == null || !localAdapter.isEnabled) {
            setState(State.ERROR, "Bluetooth is off")
            return
        }
        manualDisconnect = false
        reconnectAttempts = 0
        ready = false
        _scanResults.value = emptyList()
        scanner = localAdapter.bluetoothLeScanner
        if (scanner == null) {
            setState(State.ERROR, "BLE scanner unavailable")
            return
        }
        setState(State.SCANNING, "Scanning for devices")
        @SuppressLint("MissingPermission")
        scanner?.startScan(scanCallback)
        handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS)
    }

    fun stopScan() {
        stopScanInternal()
    }

    private fun stopScanInternal() {
        handler.removeCallbacks(scanTimeout)
        if (hasPermissions()) {
            @SuppressLint("MissingPermission")
            scanner?.stopScan(scanCallback)
        }
        scanner = null
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String) {
        if (!hasPermissions()) {
            setState(State.ERROR, "Bluetooth permissions are missing")
            return
        }
        val localAdapter = adapter
        if (localAdapter == null || !localAdapter.isEnabled) {
            setState(State.ERROR, "Bluetooth is off")
            return
        }
        stopScanInternal()
        manualDisconnect = false
        val device = localAdapter.getRemoteDevice(address)
        lastDevice = device
        val scanName = _scanResults.value.firstOrNull { it.address == address }?.name
        val name = scanName ?: device.name ?: _device.value.name
        val sameDevice = devicePreferences.getString("address", null) == address
        if (!sameDevice) {
            _device.value = DeviceDetails(name = name, address = address, firmware = null)
            devicePreferences.edit().clear().apply()
        } else {
            _device.value = _device.value.copy(name = name, address = address)
        }
        devicePreferences.edit()
            .putString("name", name)
            .putString("address", address)
            .apply()
        setState(State.CONNECTING, "Connecting to ${device.name ?: address}")
        gatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        autoReconnect = false
        manualDisconnect = true
        handler.removeCallbacksAndMessages(null)
        stopScanInternal()
        stopPolling()
        ready = false
        @SuppressLint("MissingPermission")
        gatt?.disconnect()
        closeGatt()
        setState(State.DISCONNECTED, "Disconnected")
    }

    fun close() {
        autoReconnect = false
        manualDisconnect = true
        handler.removeCallbacksAndMessages(null)
        stopScanInternal()
        stopPolling()
        closeGatt()
        runCatching { appContext.unregisterReceiver(bluetoothStateReceiver) }
    }

    fun hasSavedDevice(): Boolean =
        !devicePreferences.getString("address", null).isNullOrBlank()

    /** Reconnect to the last selected watch without scanning. */
    fun connectLastDevice() {
        if (ready) return
        val address = devicePreferences.getString("address", null)
        if (address.isNullOrBlank()) {
            log("no saved watch address")
            return
        }
        runCatching { connect(address) }
            .onFailure { log("connect last failed: ${it.message}") }
    }

    /**
     * Keep the BLE link alive across disconnects with a 5s..60s backoff.
     * The foreground service enables this; manual use keeps the old 5-try cap.
     */
    fun setAutoReconnect(enabled: Boolean) {
        autoReconnect = enabled
        if (!enabled || ready || manualDisconnect) return
        val state = _status.value.state
        if (state == State.IDLE || state == State.DISCONNECTED || state == State.ERROR) {
            connectLastDevice()
        }
    }

    /**
     * Send one logical notification/call frame in 20-byte chunks, matching
     * the vendor SDK, and wait for the 0x79 acknowledgement.
     *
     * Returns false when the watch is not ready or the ack times out. Callers
     * must not retry blindly; a late ack can still mean the message arrived.
     */
    suspend fun sendMessage(frame: ByteArray): Boolean = messageMutex.withLock {
        sendChunkedWithAck(frame, 0x79)
    }

    /** Send a command that uses a non-0x79 acknowledgement (e.g. BT switch). */
    suspend fun sendCommandWithAck(frame: ByteArray, ackCommand: Int): Boolean =
        messageMutex.withLock {
            sendChunkedWithAck(frame, ackCommand)
        }

    private suspend fun sendChunkedWithAck(frame: ByteArray, ackCommand: Int): Boolean =
        withContext(Dispatchers.Main.immediate) {
            if (!ready) return@withContext false
            val ack = CompletableDeferred<Boolean>()
            pendingMessageAck = ack
            pendingAckCommand = ackCommand
            try {
                log("send frame len=${frame.size} ack=${"%02X".format(ackCommand)}")
                enqueueChunks(frame)
                withTimeoutOrNull(MESSAGE_ACK_TIMEOUT_MS) { ack.await() } ?: false
            } finally {
                pendingMessageAck = null
                pendingAckCommand = 0x79
            }
        }

    /** Send a whole read-only query frame (no 0x79 ack expected). */
    suspend fun sendQuery(frame: ByteArray): Boolean = withContext(Dispatchers.Main.immediate) {
        if (!ready) return@withContext false
        sendRaw(frame)
        true
    }

    /** Send music info; SetDeviceMusicInfo is a VoidTask, so no 0x79 ack. */
    suspend fun sendMusicFrame(frame: ByteArray): Boolean = withContext(Dispatchers.Main.immediate) {
        if (!ready) return@withContext false
        log("send music len=${frame.size}")
        enqueueChunks(frame)
        true
    }

    /** Reload the current live snapshot. */
    fun refreshMetrics() {
        if (!ready) return
        sendRaw(RawProtocol.battery())
        sendRaw(RawProtocol.newestHeartRate())
        requestSteps()
    }

    /**
     * Pauses live polling while the repository syncs history. Must be called on
     * the main thread.
     */
    fun setSyncing(active: Boolean) {
        syncing = active
        if (active) {
            sportPollActive = false
            awaitingSportCount = false
            handler.removeCallbacks(sportDataFallback)
        } else if (ready) {
            sendRaw(RawProtocol.battery())
            sendRaw(RawProtocol.newestHeartRate())
            requestSteps()
        }
    }

    /** True while a history sync or workout capture owns the 0xBE response channel. */
    fun isHistoryQueryActive(): Boolean = historyChannel != null || syncing

    /** Append a line to the in-memory debug log. */
    fun logMessage(message: String) = log(message)

    /**
     * Query one LS history dataset. The watch replies with one count frame
     * followed by `count` data frames. Must be called with [setSyncing] active.
     */
    suspend fun queryHistory(type: Int, startMillis: Long, endMillis: Long): List<ByteArray> =
        withContext(Dispatchers.Main.immediate) {
            check(ready) { "Watch is not connected" }
            val channel = Channel<ByteArray>(Channel.UNLIMITED)
            historyChannel = channel
            try {
                sendRaw(RawProtocol.countRequest(type, startMillis, endMillis))
                val count = awaitCount(channel, type) ?: return@withContext emptyList()
                if (count <= 0) return@withContext emptyList()
                val expected = count.coerceAtMost(MAX_HISTORY_FRAMES)
                sendRaw(RawProtocol.historyData(type, startMillis, endMillis))
                val frames = ArrayList<ByteArray>(expected)
                repeat(expected) {
                    val frame = withTimeoutOrNull(HISTORY_FRAME_TIMEOUT_MS) { channel.receive() }
                        ?: return@withContext frames
                    frames.add(frame)
                }
                frames
            } finally {
                historyChannel = null
            }
        }

    private suspend fun awaitCount(channel: Channel<ByteArray>, type: Int): Int? {
        val deadline = System.currentTimeMillis() + HISTORY_COUNT_TIMEOUT_MS
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) return null
            val payload = withTimeoutOrNull(remaining) { channel.receive() } ?: return null
            RawProtocol.parseCount(payload, type)?.let { return it }
        }
    }

    /**
     * Read-only recorded-workout capture: count -> sessions -> points.
     * Must be called with [setSyncing] active and no other history query running.
     */
    suspend fun queryWorkoutHistory(
        startMillis: Long,
        endMillis: Long,
    ): WorkoutProtocol.WorkoutHistory? = withContext(Dispatchers.Main.immediate) {
        check(ready) { "Watch is not connected" }
        check(historyChannel == null) { "Another history query is active" }
        val channel = Channel<ByteArray>(Channel.UNLIMITED)
        historyChannel = channel
        try {
            sendRaw(WorkoutProtocol.countRequest(startMillis, endMillis))
            val count = awaitWorkoutCount(channel) ?: run {
                log("workout count timeout")
                return@withContext null
            }
            log("workout count sessions=${count.sessionFrames} points=${count.pointFrames}")
            if (count.sessionFrames <= 0) {
                return@withContext WorkoutProtocol.WorkoutHistory(count, emptyList(), emptyList())
            }

            val sessionFrames = count.sessionFrames.coerceAtMost(MAX_WORKOUT_FRAMES)
            if (count.sessionFrames > MAX_WORKOUT_FRAMES) {
                log("workout session frames capped at $MAX_WORKOUT_FRAMES")
            }
            sendRaw(WorkoutProtocol.sessionsRequest(startMillis, endMillis))
            val sessionPayloads = collectWorkoutFrames(channel, sessionFrames)
            val sessions = WorkoutProtocol.parseSessions(sessionPayloads)
            log("workout sessions=${sessions.size} frames=${sessionPayloads.size}/${count.sessionFrames}")
            sessions.take(3).forEach { s ->
                log(
                    "workout start=${s.startTimeMillis} end=${s.endTimeMillis} type=${s.typeCode} " +
                        "dur=${s.durationSeconds} dist=${s.distanceMeters} cal=${s.caloriesMilliKcal} " +
                        "steps=${s.steps} bpm=${s.avgBpm} max=${s.maxBpm} min=${s.minBpm} " +
                        "pace=${s.paceRaw} speed=${s.speedRaw} cadence=${s.cadence} " +
                        "vo2=${s.vo2maxRaw} te=${s.aerobicTrainingEffect}/${s.anaerobicTrainingEffect}",
                )
            }
            val sessionsComplete =
                count.sessionFrames <= MAX_WORKOUT_FRAMES && sessionPayloads.size == sessionFrames
            if (!sessionsComplete) {
                log("workout sessions incomplete; skipping points")
                return@withContext WorkoutProtocol.WorkoutHistory(
                    count,
                    sessions,
                    emptyList(),
                    complete = false,
                )
            }
            if (count.pointFrames <= 0) {
                return@withContext WorkoutProtocol.WorkoutHistory(
                    count,
                    sessions,
                    emptyList(),
                    complete = true,
                )
            }

            val pointFrames = count.pointFrames.coerceAtMost(MAX_WORKOUT_FRAMES)
            if (count.pointFrames > MAX_WORKOUT_FRAMES) {
                log("workout point frames capped at $MAX_WORKOUT_FRAMES")
            }
            sendRaw(WorkoutProtocol.pointsRequest(startMillis, endMillis))
            val pointPayloads = collectWorkoutFrames(channel, pointFrames)
            val points = WorkoutProtocol.parsePoints(pointPayloads)
            log("workout points=${points.size} frames=${pointPayloads.size}/${count.pointFrames}")
            points.take(5).forEach { p ->
                log(
                    "workout point t=${p.timeMillis} bpm=${p.bpm} pace=${p.pace} speed=${p.speed} " +
                        "step=${p.steps} cal=${p.calories} dist=${p.distance} dur=${p.duration}",
                )
            }
            val pointsComplete =
                count.pointFrames <= MAX_WORKOUT_FRAMES && pointPayloads.size == pointFrames
            WorkoutProtocol.WorkoutHistory(count, sessions, points, complete = pointsComplete)
        } finally {
            historyChannel = null
        }
    }

    private suspend fun awaitWorkoutCount(channel: Channel<ByteArray>): WorkoutProtocol.WorkoutCount? {
        val deadline = System.currentTimeMillis() + WORKOUT_COUNT_TIMEOUT_MS
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) return null
            val payload = withTimeoutOrNull(remaining) { channel.receive() } ?: return null
            WorkoutProtocol.parseCount(payload)?.let { return it }
        }
    }

    private suspend fun collectWorkoutFrames(
        channel: Channel<ByteArray>,
        count: Int,
    ): List<ByteArray> {
        val frames = ArrayList<ByteArray>(count)
        repeat(count) {
            val payload = withTimeoutOrNull(WORKOUT_FRAME_TIMEOUT_MS) { channel.receive() }
                ?: return frames
            frames.add(payload)
        }
        return frames
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications() {
        val localGatt = gatt ?: return
        descriptorQueue.clear()
        for (characteristic in notifyCharacteristics) {
            if (!localGatt.setCharacteristicNotification(characteristic, true)) {
                log("setCharacteristicNotification failed for ${characteristic.uuid}")
                continue
            }
            val descriptor = characteristic.getDescriptor(Protocol.CCCD)
            if (descriptor == null) {
                log("CCCD missing for ${characteristic.uuid}")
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
            localGatt.writeDescriptor(descriptor, enable) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = enable
            @Suppress("DEPRECATION")
            localGatt.writeDescriptor(descriptor)
        }
        if (!started) {
            handler.removeCallbacks(descriptorTimeout)
            descriptorWriteInProgress = false
            log("writeDescriptor failed for ${characteristic.uuid}")
            writeNextDescriptor()
        }
    }

    private fun onReady() {
        if (ready) return
        ready = true
        reconnectAttempts = 0
        setState(State.READY, "Ready")
        sendRaw(RawProtocol.setDeviceTime())
        sendRaw(RawProtocol.deviceInfo())
        sendRaw(RawProtocol.userInfo())
        sendRaw(RawProtocol.bindState())
        handler.postDelayed({
            if (!ready) return@postDelayed
            sendRaw(RawProtocol.battery())
            sendRaw(RawProtocol.newestHeartRate())
            requestSteps()
        }, 1_200L)
        startPolling()
        @SuppressLint("MissingPermission")
        gatt?.requestMtu(247)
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
        if (manualDisconnect) return
        val auto = autoReconnect
        if (!auto && reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) return
        val attempt = reconnectAttempts++
        val delay = if (auto) {
            (AUTO_RECONNECT_BASE_MS shl attempt.coerceAtMost(4))
                .coerceAtMost(AUTO_RECONNECT_MAX_DELAY_MS)
        } else {
            2_000L * (attempt + 1)
        }
        log("reconnect attempt ${attempt + 1} in ${delay}ms")
        handler.postDelayed({
            if (manualDisconnect || ready) return@postDelayed
            if (auto && !autoReconnect) return@postDelayed
            val device = lastDevice
            if (device == null) {
                connectLastDevice()
            } else {
                @SuppressLint("MissingPermission")
                gatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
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

    private fun sendRaw(frame: ByteArray) {
        if (!ready) return
        writeQueue.add(frame)
        log("-> ${frame.toHex()}")
        drainWriteQueue()
    }

    /** Queue a logical frame as 20-byte BLE writes, matching the vendor SDK. */
    private fun enqueueChunks(frame: ByteArray) {
        var offset = 0
        while (offset < frame.size) {
            val end = (offset + MESSAGE_CHUNK_SIZE).coerceAtMost(frame.size)
            writeQueue.add(frame.copyOfRange(offset, end))
            offset = end
        }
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
            localGatt.writeCharacteristic(characteristic, frame, type) == BluetoothStatusCodes.SUCCESS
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
                log("write busy; retry $writeRetries")
                handler.postDelayed({
                    writeCooldown = false
                    drainWriteQueue()
                }, 120L)
            } else {
                writeRetries = 0
                log("write failed permanently")
                handler.postDelayed({
                    writeCooldown = false
                    drainWriteQueue()
                }, 120L)
            }
        } else {
            writeRetries = 0
            if (type == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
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
        log("<- $uuid ${value.toHex()}")
        rxBuffer += value
        val result = RawProtocol.extractFrames(rxBuffer)
        rxBuffer = result.remainder
        for (frame in result.frames) {
            log("frame ${RawProtocol.describe(frame)}")
            applyRawFrame(frame)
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

        if (cmd0 == 0x01 && cmd1 == 0x81 && payload.size >= 2) {
            val ackCommand = payload[0].toInt() and 0xFF
            if (ackCommand == pendingAckCommand) {
                pendingMessageAck?.complete((payload[1].toInt() and 0xFF) == 0)
                return
            }
        }

        RawProtocol.musicOperation(frame)?.let { operation ->
            _events.tryEmit(WatchEvent.MusicOperation(operation))
        }
        if (RawProtocol.isRingOff(frame)) {
            _events.tryEmit(WatchEvent.RingOff)
        }

        when {
            cmd0 == 0x08 -> {
                val battery = RawProtocol.batteryPercent(frame)
                    ?: values.lastOrNull { it in 1..100 }
                if (battery != null) {
                    _metrics.value = _metrics.value.copy(
                        batteryPercent = battery,
                        lastUpdatedMillis = System.currentTimeMillis(),
                    )
                }
            }

            cmd0 == 0x62 && cmd1 == 0x80 -> {
                val hr = values.getOrNull(6)?.takeIf { it in 30..220 }
                if (hr != null) {
                    _metrics.value = _metrics.value.copy(
                        heartRate = hr,
                        lastUpdatedMillis = System.currentTimeMillis(),
                    )
                }
            }

            cmd0 == 0x03 && cmd1 == 0x80 -> {
                RawProtocol.parseFirmware(payload)?.let { firmware ->
                    _device.value = _device.value.copy(firmware = firmware)
                    devicePreferences.edit().putString("firmware", firmware).apply()
                    log("firmware=$firmware")
                }
            }

            cmd0 == 0x30 && cmd1 == 0x80 -> {
                log("user info payload=${payload.toHex()}")
            }

            cmd0 == 0xBE -> {
                val channel = historyChannel
                when {
                    syncing && channel != null -> channel.trySend(payload)
                    !sportPollActive -> log("history frame ignored cmd1=$cmd1 len=${payload.size}")
                    awaitingSportCount -> {
                        val count = RawProtocol.parseCount(payload, 1)
                        log("sport count=${count ?: "?"}")
                        if (count == null || count <= 0) {
                            sportPollActive = false
                        } else {
                            sendSportDataRequest()
                        }
                    }

                    else -> {
                        val points = RawProtocol.parseSportPoints(payload)
                        val steps = points.sumOf { it.steps }
                        sportStepsTotal += steps
                        val calories = points.sumOf { it.calories } / 1000
                        val distance = points.sumOf { it.distanceMeters }
                        val duration = points.sumOf { it.durationSeconds }
                        log(
                            "sport frame cmd1=$cmd1 len=${payload.size} " +
                                "records=${points.size} steps+=$steps total=$sportStepsTotal",
                        )
                        _metrics.value = _metrics.value.copy(
                            steps = sportStepsTotal.toInt(),
                            calories = calories.toInt(),
                            distanceMeters = distance.toInt(),
                            activeMinutes = (duration / 60).toInt(),
                            lastUpdatedMillis = System.currentTimeMillis(),
                        )
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        handler.removeCallbacks(descriptorTimeout)
        handler.removeCallbacks(writeTimeout)
        handler.removeCallbacks(sportDataFallback)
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
        syncing = false
        historyChannel = null
        sportPollActive = false
        awaitingSportCount = false
        sportStepsTotal = 0
        pendingMessageAck?.complete(false)
        pendingMessageAck = null
    }

    @SuppressLint("MissingPermission")
    private fun dumpServices(gatt: BluetoothGatt) {
        for (service in gatt.services) {
            log("service ${service.uuid}")
            for (characteristic in service.characteristics) {
                log("  char ${characteristic.uuid} ${characteristic.properties}")
            }
        }
    }

    private fun isWatchName(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return lower.contains("haylou") || lower.contains("solar") || lower.contains("ls18")
    }

    private fun setState(state: State, message: String) {
        _status.value = Status(state, message)
        if (message.isNotBlank()) log("$state: $message")
    }

    private fun log(message: String) {
        val line = "[${timeFormat.format(Date())}] $message"
        _logs.value = (_logs.value + line).takeLast(MAX_LOG_LINES)
        if (BuildConfig.DEBUG) Log.d("OpenSolar", line)
    }

    private fun ByteArray.toHex(): String = joinToString(" ") { String.format("%02X", it) }

    companion object {
        private const val SCAN_TIMEOUT_MS = 15_000L
        private const val POLL_INTERVAL_MS = 3_000L
        private const val SPORT_COUNT_TIMEOUT_MS = 500L
        private const val HISTORY_COUNT_TIMEOUT_MS = 2_000L
        private const val HISTORY_FRAME_TIMEOUT_MS = 3_000L
        private const val MAX_HISTORY_FRAMES = 32
        private const val MAX_WORKOUT_FRAMES = 512
        private const val WORKOUT_COUNT_TIMEOUT_MS = 5_000L
        private const val WORKOUT_FRAME_TIMEOUT_MS = 5_000L
        private const val MAX_LOG_LINES = 400
        private const val MAX_RECONNECT_ATTEMPTS = 5
        private const val MESSAGE_CHUNK_SIZE = 20
        private const val MESSAGE_ACK_TIMEOUT_MS = 5_000L
        private const val AUTO_RECONNECT_BASE_MS = 5_000L
        private const val AUTO_RECONNECT_MAX_DELAY_MS = 60_000L
    }
}
