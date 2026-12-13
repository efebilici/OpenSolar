package io.github.efebilici.opensolar.companion

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import io.github.efebilici.opensolar.ble.RawProtocol
import io.github.efebilici.opensolar.ble.WatchSession
import io.github.efebilici.opensolar.data.CompanionSettings
import io.github.efebilici.opensolar.data.SettingsStore
import io.github.efebilici.opensolar.service.SolarNotificationListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Mirrors the active media session to the watch and handles its transport keys.
 * Metadata is kept in memory only; no media history is stored.
 */
class MusicRelay(
    context: Context,
    private val session: WatchSession,
    private val settings: SettingsStore,
) {
    private val appContext = context.applicationContext
    private val listenerComponent = ComponentName(appContext, SolarNotificationListener::class.java)
    private val mediaSessionManager =
        appContext.getSystemService(MediaSessionManager::class.java)
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private var relayScope: CoroutineScope? = null
    private var active = false
    private var settingsState = CompanionSettings()
    private var ready = false
    private var registered = false
    private var controller: MediaController? = null
    private var positionJob: Job? = null
    private var lastSnapshot: Snapshot? = null
    private var cleared = true
    private val messageId = AtomicInteger(0)

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            bind(controllers?.firstOrNull())
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            publish(force = true)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            publish(force = true)
        }

        override fun onSessionDestroyed() {
            bind(null)
        }
    }

    fun start() {
        if (relayScope != null) return
        active = true
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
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
                if (!ready) {
                    cleared = true
                    lastSnapshot = null
                } else {
                    publish(force = true)
                }
            }
        }
        scope.launch {
            session.events.collectLatest { event ->
                if (event is WatchSession.WatchEvent.MusicOperation) {
                    handleOperation(event.operation)
                }
            }
        }
    }

    fun stop() {
        active = false
        positionJob?.cancel()
        positionJob = null
        unregisterSessions()
        relayScope?.cancel()
        relayScope = null
        ready = false
        controller = null
        lastSnapshot = null
        cleared = true
    }

    /** Re-check notification access after the listener is connected/revoked. */
    fun refresh() {
        updateRegistration()
    }

    private fun updateRegistration() {
        val enabled = active &&
            settingsState.backgroundEnabled &&
            settingsState.musicEnabled &&
            !settingsState.relayPaused &&
            hasNotificationAccess()
        if (enabled) {
            registerSessions()
        } else {
            unregisterSessions()
        }
    }

    private fun registerSessions() {
        val manager = mediaSessionManager ?: return
        if (!registered) {
            runCatching {
                manager.addOnActiveSessionsChangedListener(sessionsChangedListener, listenerComponent)
                registered = true
            }
        }
        if (registered) refreshControllers()
    }

    private fun unregisterSessions() {
        if (registered) {
            runCatching {
                mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
            }
            registered = false
        }
        bind(null)
    }

    private fun refreshControllers() {
        val controllers = runCatching {
            mediaSessionManager?.getActiveSessions(listenerComponent)
        }.getOrNull()
        bind(controllers?.firstOrNull())
    }

    @Suppress("DEPRECATION")
    private fun bind(next: MediaController?) {
        if (controller?.sessionToken == next?.sessionToken) {
            if (next != null) publish(force = true)
            return
        }
        positionJob?.cancel()
        positionJob = null
        controller?.unregisterCallback(controllerCallback)
        controller = next
        if (next == null) {
            clearMusic()
            return
        }
        if (runCatching { next.registerCallback(controllerCallback) }.isFailure) {
            controller = null
            clearMusic()
            return
        }
        publish(force = true)
        val scope = relayScope ?: return
        positionJob = scope.launch {
            while (isActive) {
                delay(POSITION_UPDATE_MS)
                publish(force = false)
            }
        }
    }

    private fun publish(force: Boolean) {
        if (!active || !ready) return
        val current = controller ?: return
        val metadata = current.metadata
        val state = current.playbackState
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val playback = when (state?.state) {
            PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> RawProtocol.MusicPlayback.PLAYING
            PlaybackState.STATE_PAUSED, PlaybackState.STATE_STOPPED -> RawProtocol.MusicPlayback.PAUSED
            else -> if (state == null) RawProtocol.MusicPlayback.NONE else RawProtocol.MusicPlayback.PAUSED
        }
        if (playback == RawProtocol.MusicPlayback.NONE && title.isNullOrBlank()) {
            clearMusic()
            return
        }
        val display = listOfNotNull(
            artist?.takeIf { it.isNotBlank() },
            title?.takeIf { it.isNotBlank() },
        ).joinToString(" – ")
        val position = currentPosition(state, duration)
        val volume = currentVolume()
        val snapshot = Snapshot(
            title = display,
            playback = playback,
            duration = duration,
            volume = volume,
            positionBucket = position / POSITION_BUCKET_MS,
        )
        if (!force && snapshot == lastSnapshot) return
        lastSnapshot = snapshot
        cleared = false
        val frame = RawProtocol.musicInfo(
            title = display.ifBlank { null },
            playback = playback,
            volume = volume,
            durationMillis = duration,
            positionMillis = position,
        )
        send(frame)
    }

    private fun currentPosition(state: PlaybackState?, duration: Long): Long {
        if (state == null) return 0L
        var position = state.position
        if (state.state == PlaybackState.STATE_PLAYING) {
            val elapsed = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
            position += (elapsed * state.playbackSpeed).toLong()
        }
        val clamped = position.coerceAtLeast(0L)
        return if (duration > 0) clamped.coerceAtMost(duration) else clamped
    }

    private fun currentVolume(): Int {
        val manager = audioManager ?: return 0
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 0
        return (manager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max).coerceIn(0, 100)
    }

    private fun handleOperation(operation: Int) {
        if (!active || !ready) return
        val controls = controller?.transportControls ?: return
        when (operation) {
            0 -> controls.play()
            1 -> controls.pause()
            2 -> controls.skipToPrevious()
            3 -> controls.skipToNext()
            RawProtocol.MUSIC_ENTER -> publish(force = true)
        }
    }

    private fun clearMusic() {
        if (cleared) return
        cleared = true
        lastSnapshot = null
        if (!ready) return
        send(RawProtocol.clearMusic())
    }

    private fun send(frame: ByteArray) {
        val scope = relayScope ?: return
        if (!ready) return
        scope.launch { session.sendMusicFrame(frame) }
    }

    private fun hasNotificationAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(appContext)
            .contains(appContext.packageName)

    private data class Snapshot(
        val title: String,
        val playback: RawProtocol.MusicPlayback,
        val duration: Long,
        val volume: Int,
        val positionBucket: Long,
    )

    companion object {
        private const val POSITION_UPDATE_MS = 5_000L
        private const val POSITION_BUCKET_MS = 2_000L
    }
}
