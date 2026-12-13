package io.github.efebilici.opensolar.companion

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import io.github.efebilici.opensolar.R
import io.github.efebilici.opensolar.ble.RawProtocol
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.data.CompanionSettings
import io.github.efebilici.opensolar.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sends call alerts over BLE and turns the watch's 0xDC reject event into a
 * phone-side endCall. Call audio is the system HFP link; this class never
 * touches audio routing.
 */
class CallRelay(
    context: Context,
    private val session: WatchSession,
    private val settings: SettingsStore,
) {
    private val appContext = context.applicationContext
    private var relayScope: CoroutineScope? = null
    @Volatile
    private var active = false
    @Volatile
    private var settingsState = CompanionSettings()
    @Volatile
    private var ready = false
    @Volatile
    private var phoneListenerRegistered = false
    private var telephonyManager: TelephonyManager? = null
    @Volatile
    private var ringing = false
    @Volatile
    private var answered = false
    @Volatile
    private var endedFromWatch = false
    private val messageId = AtomicInteger(0)
    @Suppress("DEPRECATION")
    private val phoneStateListener = object : PhoneStateListener() {
        override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            handleCallState(state)
        }
    }

    fun start() {
        if (relayScope != null) return
        active = true
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        relayScope = scope
        scope.launch {
            settings.companion.collectLatest { current ->
                settingsState = current
                updateRegistration()
            }
        }
        scope.launch {
            session.status.collectLatest { status ->
                ready = status.state == WatchSession.State.READY
                if (!ready) resetCallState()
            }
        }
        scope.launch {
            session.events.collectLatest { event ->
                if (event is WatchSession.WatchEvent.RingOff) endCallFromWatch()
            }
        }
    }

    fun stop() {
        active = false
        relayScope?.cancel()
        relayScope = null
        unregisterTelephony()
        ready = false
        resetCallState()
    }

    /** Re-check permissions after the user grants READ_PHONE_STATE. */
    fun refresh() {
        updateRegistration()
    }

    private fun updateRegistration() {
        val enabled = active &&
            settingsState.backgroundEnabled &&
            settingsState.callsEnabled &&
            !settingsState.relayPaused
        if (enabled) registerTelephony() else unregisterTelephony()
    }

    @Suppress("DEPRECATION")
    private fun registerTelephony() {
        if (phoneListenerRegistered) return
        if (ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.READ_PHONE_STATE,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = appContext.getSystemService(TelephonyManager::class.java) ?: return
        runCatching {
            manager.listen(phoneStateListener, PhoneStateListener.LISTEN_CALL_STATE)
            telephonyManager = manager
            phoneListenerRegistered = true
        }
    }

    @Suppress("DEPRECATION")
    private fun unregisterTelephony() {
        if (!phoneListenerRegistered) return
        runCatching {
            telephonyManager?.listen(phoneStateListener, PhoneStateListener.LISTEN_NONE)
        }
        phoneListenerRegistered = false
        telephonyManager = null
    }

    private fun handleCallState(state: Int) {
        if (
            !active ||
            !ready ||
            !settingsState.backgroundEnabled ||
            !settingsState.callsEnabled ||
            settingsState.relayPaused
        ) {
            return
        }
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                if (ringing) return
                ringing = true
                answered = false
                send(
                    RawProtocol.incomingCall(
                        id = nextMessageId(),
                        name = appContext.getString(R.string.call_incoming),
                    ),
                )
            }

            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (ringing) answered = true
            }

            TelephonyManager.CALL_STATE_IDLE -> {
                if (!ringing) return
                val wasAnswered = answered
                val rejected = endedFromWatch
                ringing = false
                answered = false
                endedFromWatch = false
                if (!wasAnswered && !rejected) {
                    send(
                        RawProtocol.missedCall(
                            id = nextMessageId(),
                            name = appContext.getString(R.string.call_missed),
                        ),
                    )
                } else {
                    send(
                        RawProtocol.hangUpCall(
                            id = nextMessageId(),
                            name = appContext.getString(R.string.call_ended),
                        ),
                    )
                }
            }
        }
    }

    private fun endCallFromWatch() {
        if (
            !active ||
            !settingsState.backgroundEnabled ||
            !settingsState.callsEnabled ||
            settingsState.relayPaused
        ) {
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ANSWER_PHONE_CALLS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val telecom = appContext.getSystemService(TelecomManager::class.java) ?: return
        val ended = runCatching { telecom.endCall() }.getOrDefault(false)
        if (ended) endedFromWatch = true
    }

    private fun send(frame: ByteArray) {
        val scope = relayScope ?: return
        if (!ready) return
        scope.launch { session.sendMessage(frame) }
    }

    private fun resetCallState() {
        ringing = false
        answered = false
        endedFromWatch = false
    }

    private fun nextMessageId(): Int =
        messageId.updateAndGet { current -> if (current >= 0xFFFE) 1 else current + 1 }
}
