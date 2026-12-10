@file:Suppress("DEPRECATION", "NewApi")

package com.music.myusiq.service

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.widget.Toast
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.PlaybackParams
import android.media.audiofx.PresetReverb
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.provider.MediaStore
import android.util.Log
import java.util.concurrent.Executor
import androidx.annotation.OptIn
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastState
import com.google.android.gms.cast.framework.CastStateListener
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.ref.WeakReference
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import androidx.core.net.toUri
import androidx.media3.common.AuxEffectInfo
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.music.myusiq.MainApplication
import com.music.myusiq.ui.MainActivity
import com.music.myusiq.R
import com.music.myusiq.DatabaseProvider
import com.music.myusiq.data.MusicRepository
import com.music.myusiq.data.platform.AndroidMusicScanner
import com.music.myusiq.domain.models.*
import com.music.myusiq.domain.usecase.SmartPlaylistEvaluator
import com.music.myusiq.data.dao.SongHistoryDao
import com.music.myusiq.utils.*
import kotlinx.coroutines.Job

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    companion object {
        const val ACTION_WEAR_COMMAND = "com.music.myusiq.ACTION_WEAR_COMMAND"
        const val EXTRA_WEAR_COMMAND_PATH = "wear_command_path"
        const val EXTRA_WEAR_COMMAND_PAYLOAD = "wear_command_payload"

        private var activeInstance: WeakReference<PlaybackService>? = null

        fun getInstance(): PlaybackService? = activeInstance?.get()
    }

    enum class RepeatState { OFF, ALL, ONE }

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var persistence: PlaybackPersistence
    private lateinit var songHistoryDao: SongHistoryDao
    private lateinit var musicRepository: MusicRepository
    private lateinit var audioManager: AudioManager
    private var presetReverb: PresetReverb? = null

    lateinit var playerA: ExoPlayer
        private set
    lateinit var playerB: ExoPlayer
        private set
    
    private var activePlayerReference: WeakReference<ExoPlayer>? = null
    
    val exoPlayer: ExoPlayer
        get() = activePlayerReference?.get() ?: playerA
        
    private val inactivePlayer: ExoPlayer
        get() = if (exoPlayer === playerA) playerB else playerA

    internal var mediaSession: MediaLibrarySession? = null

    // Cast support: while a Cast session is connected the media session is
    // backed by CastPlayer and playback happens on the remote device; the
    // local dual-player crossfade machinery is untouched and dormant.
    private val castDelegate by lazy {
        CastDelegate(
            applicationContext,
            serviceScope,
            engineProvider = { exoPlayer },
            sessionPlayerSetter = { player -> mediaSession?.player = player },
        )
    }

    private val wearSync by lazy {
        WearSyncDelegate(applicationContext, serviceScope, object : WearSyncDelegate.Bridge {
            override fun player(): Player = exoPlayer
            override fun playOrPause() {
                if (exoPlayer.isPlaying || exoPlayer.playWhenReady) {
                    exoPlayer.pause()
                } else if (requestAudioFocus()) {
                    exoPlayer.play()
                }
            }
            override fun next() {
                if (requestAudioFocus()) {
                    exoPlayer.seekToNext()
                    if (!exoPlayer.isPlaying) exoPlayer.play()
                }
            }
            override fun prev() {
                if (requestAudioFocus()) {
                    exoPlayer.seekToPrevious()
                    if (!exoPlayer.isPlaying) exoPlayer.play()
                }
            }
            override fun playIndex(index: Int) {
                if (index >= 0 && index < exoPlayer.mediaItemCount && requestAudioFocus()) {
                    exoPlayer.seekToDefaultPosition(index)
                    exoPlayer.play()
                }
            }
        })
    }
    
    var isUpdatingMetadataInPlace = false
    private var lastBluetoothConnectionTime: Long = 0L
    private var consecutiveErrorCount = 0
    private var lastHistoryPrune = 0L
    
    var stopAfterCurrentTrack: Boolean = false
    private var isFadingForSleep = false
    private var isFadingForStopAfterTrack = false
    // Set while the gapless-fallback tail pre-fade is running (see the
    // playback monitor): the outgoing track fades to silence so the next
    // item — which starts on the SAME player via ExoPlayer's own gapless
    // transition — never renders its first frames at full volume before the
    // async fade-in listener dispatch lands.
    private var isFadingOutForGapless = false

    var currentRepeatState: RepeatState
        get() = when (exoPlayer.repeatMode) {
            Player.REPEAT_MODE_ONE -> RepeatState.ONE
            Player.REPEAT_MODE_ALL -> RepeatState.ALL
            else -> RepeatState.OFF
        }
        set(value) {
            val mode = when (value) {
                RepeatState.ONE -> Player.REPEAT_MODE_ONE
                RepeatState.ALL -> Player.REPEAT_MODE_ALL
                else -> Player.REPEAT_MODE_OFF
            }
            playerA.repeatMode = mode
            playerB.repeatMode = mode
            updateWidgets()
        }

    private var volumeAnimatorA: ValueAnimator? = null
    private var volumeAnimatorB: ValueAnimator? = null
    private var crossfadeAnimator: ValueAnimator? = null

    private var audioFocusRequest: AudioFocusRequest? = null
    private var duckingFactor = 1.0f
    // Per-player ReplayGain factors: during a crossfade the outgoing and
    // incoming tracks have different normalization gains, so a single shared
    // value is wrong — it made the outgoing track jump to unity when the
    // crossfade animator took over, and dropped normalization for the
    // incoming track entirely.
    private var replayGainA = 1.0f
    private var replayGainB = 1.0f

    private fun replayGainOf(player: ExoPlayer): Float =
        if (player === playerA) replayGainA else replayGainB

    private fun setReplayGain(player: ExoPlayer, factor: Float) {
        if (player === playerA) replayGainA = factor else replayGainB = factor
    }
    private var wasPlayingBeforeFocusLoss = false
    private var lastMediaCommandTime = 0L
    /** True while this service holds an audio-focus request. */
    private var hasAudioFocus = false
    /** Position restored from the last session, applied once the player is ready. */
    private var pendingStartPositionMs = 0L
    private var positionSaveJob: Job? = null

    /** The player the user is hearing: the Cast player while casting, else the local one. */
    private fun sessionPlayer(): Player = mediaSession?.player ?: exoPlayer

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                duckingFactor = 1.0f
                updateAllPlayersVolume()
                if (wasPlayingBeforeFocusLoss) {
                    exoPlayer.play()
                    wasPlayingBeforeFocusLoss = false
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                wasPlayingBeforeFocusLoss = false
                // Act on the session player so a cast session pauses too.
                sessionPlayer().pause()
                hasAudioFocus = false
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val player = sessionPlayer()
                wasPlayingBeforeFocusLoss = player.isPlaying
                player.pause()
                hasAudioFocus = false
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                duckingFactor = 0.2f
                updateAllPlayersVolume()
            }
        }
    }

    private fun updateAllPlayersVolume() {
        if ((volumeAnimatorA?.isRunning != true) && (crossfadeAnimator?.isRunning != true)) {
            playerA.volume = 1.0f * duckingFactor * replayGainA
        }
        if ((volumeAnimatorB?.isRunning != true) && (crossfadeAnimator?.isRunning != true)) {
            playerB.volume = 1.0f * duckingFactor * replayGainB
        }
    }

    /**
     * Requests audio focus once for the life of the service. Every later call
     * is a no-op while focus is held, so play, next, previous and a Bluetooth
     * resume no longer build a new request each time.
     */
    private fun requestAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        val attr = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        if (audioFocusRequest == null) {
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attr)
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
        }
        val res = audioManager.requestAudioFocus(audioFocusRequest!!)

        if (res == AudioManager.AUDIOFOCUS_REQUEST_DELAYED) {
            wasPlayingBeforeFocusLoss = true
            hasAudioFocus = true
            return true
        }
        hasAudioFocus = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasAudioFocus
    }

    /** Gives focus back once, so other apps can resume after Myusiq stops. */
    private fun abandonAudioFocus() {
        val request = audioFocusRequest ?: return
        if (!hasAudioFocus) return
        try {
            audioManager.abandonAudioFocusRequest(request)
        } catch (e: Exception) {
            Log.w("PlaybackService", "Audio focus was already abandoned", e)
        }
        hasAudioFocus = false
    }

    /**
     * Saves the position every 15 s while a track plays, so a kill from the
     * recents list returns to the right place. Pausing and a track change
     * still save at once through savePlaybackState().
     */
    private fun startPositionSaveLoop() {
        positionSaveJob?.cancel()
        positionSaveJob = serviceScope.launch {
            while (isActive) {
                delay(15_000)
                val playing = withContext(Dispatchers.Main) { exoPlayer.isPlaying }
                if (playing) savePlaybackState()
            }
        }
    }
    
    private fun fadeIn(player: ExoPlayer, duration: Long = 1000L) {
        if (player === playerA) volumeAnimatorA?.cancel() else volumeAnimatorB?.cancel()
        player.volume = 0f
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            addUpdateListener { 
                val v = it.animatedValue as Float
                // Less aggressive curve for crossfade: v * (2-v) is a smooth arch
                player.volume = v * (2f - v) * duckingFactor * replayGainOf(player)
            }
            start()
        }
        if (player === playerA) volumeAnimatorA = animator else volumeAnimatorB = animator
    }

    private fun fadeOut(player: ExoPlayer, duration: Long = 1000L) {
        if (player === playerA) volumeAnimatorA?.cancel() else volumeAnimatorB?.cancel()
        val currentVol = player.volume
        val animator = ValueAnimator.ofFloat(currentVol, 0f).apply {
            this.duration = duration
            addUpdateListener { 
                val v = it.animatedValue as Float
                player.volume = v * v * duckingFactor * replayGainOf(player)
            }
            start()
        }
        if (player === playerA) volumeAnimatorA = animator else volumeAnimatorB = animator
    }

    // MediaMetadataRetriever is disk I/O and must never run on the main
    // dispatcher; the crossfade monitor polls on Dispatchers.Main, so the
    // fallback lookup is offloaded and cached per path.
    private val durationLookupCache = mutableMapOf<String, Long>()

    private suspend fun getSongDuration(player: ExoPlayer): Long {
        val d = player.duration
        if (d > 0 && d != C.TIME_UNSET) return d
        
        val cd = player.contentDuration
        if (cd > 0 && cd != C.TIME_UNSET) return cd
        
        val extra = player.currentMediaItem?.mediaMetadata?.extras
        val extraDur = extra?.getInt("duration", 0)?.toLong() ?: 0L
        if (extraDur > 0) return extraDur
        
        val uri = player.currentMediaItem?.localConfiguration?.uri
        val path = extra?.getString("path") ?: uri?.path
        if (!path.isNullOrBlank()) {
            durationLookupCache[path]?.let { if (it > 0) return it }
            val looked = withContext(Dispatchers.IO) {
                try {
                    val retriever = android.media.MediaMetadataRetriever()
                    retriever.setDataSource(path)
                    val timeStr = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                    retriever.release()
                    timeStr?.toLongOrNull() ?: 0L
                } catch (_: Exception) { 0L }
            }
            durationLookupCache[path] = looked
            if (looked > 0) return looked
            if (durationLookupCache.size > 64) durationLookupCache.clear()
        }
        
        return 0L
    }

    private var playbackMonitorJob: Job? = null
    private fun startPlaybackMonitoring() {
        playbackMonitorJob?.cancel()
        val crossfadeEnabled = MyusiqPrefs.isCrossfadeEnabled(this)
        // Keep monitoring when fade-in is on even with crossfade off: the
        // gapless fallback still needs the tail pre-fade so the next item
        // never starts at full volume.
        if (!crossfadeEnabled && !MyusiqPrefs.isFadeInEnabled(this) && !stopAfterCurrentTrack) {
            volumeAnimatorA?.cancel()
            volumeAnimatorB?.cancel()
            if (!isFadingForSleep && !isFadingForStopAfterTrack) {
                exoPlayer.volume = 1.0f * duckingFactor * replayGainOf(exoPlayer)
            }
            return
        }
        
        val crossfadeDurationMs = MyusiqPrefs.crossfadeDurationSeconds(this).toLong() * 1000L
        
        playbackMonitorJob = serviceScope.launch {
            while (true) {
                val current = exoPlayer
                // Skip crossfade if Repeat One is enabled, as the song will loop back rather than transitioning to the next item
                val shouldSkipCrossfade = current.repeatMode == Player.REPEAT_MODE_ONE
                
                if (current.isPlaying) {
                    val duration = getSongDuration(current)
                    
                    if (duration > 0) {
                        val remaining = duration - current.currentPosition
                        Log.d("PlaybackService", "Crossfade Monitor: pos=${current.currentPosition}, dur=$duration, remaining=$remaining, threshold=$crossfadeDurationMs, hasNext=${current.hasNextMediaItem()}")
                        
                        if (stopAfterCurrentTrack) {
                            if ((remaining <= 8000L) && (!isFadingForStopAfterTrack) && (!isFadingForSleep)) {
                                isFadingForStopAfterTrack = true
                                fadeOut(current, remaining.coerceAtLeast(1000L))
                            }
                            delay(500.milliseconds)
                            continue
                        }
                        
                        if (crossfadeEnabled && !shouldSkipCrossfade) {
                            if (remaining in (0..crossfadeDurationMs) && current.hasNextMediaItem()) {
                                Log.i("PlaybackService", "Triggering crossfade at remaining=$remaining ms")
                                performCrossfade(crossfadeDurationMs)
                                break
                            }
                            // High-precision check: poll every 50ms when within 10 seconds of track end
                            val nextCheck = if (remaining <= 10000L) {
                                50L
                            } else {
                                (remaining - crossfadeDurationMs).coerceIn(100, 1000)
                            }
                            delay(nextCheck)
                        } else {
                            // Gapless fallback: the next transition will happen
                            // on this same player without performCrossfade —
                            // either crossfade is off, or it can't run (Repeat
                            // One, or no next item). Pre-fade the tail so the
                            // next item starts from silence: its first frames
                            // would otherwise render at full volume for a few
                            // frames before the async fade-in listener lands
                            // (the "loud millisecond" pop).
                            val wantsFadeIn = MyusiqPrefs.isFadeInEnabled(this@PlaybackService) ||
                                (crossfadeEnabled && (shouldSkipCrossfade || !current.hasNextMediaItem()))
                            val fadeWindowMs = if (crossfadeEnabled) crossfadeDurationMs else 1000L
                            if (wantsFadeIn && remaining in (0..fadeWindowMs) &&
                                !isFadingOutForGapless && !isFadingForSleep && !isFadingForStopAfterTrack
                            ) {
                                isFadingOutForGapless = true
                                fadeOut(current, remaining.coerceAtLeast(100L))
                            }
                            delay(500.milliseconds)
                        }
                    } else {
                        delay(500.milliseconds)
                    }
                } else {
                    // Paused/idle: the monitor re-arms instantly from
                    // onIsPlayingChanged, so there is no need to keep polling
                    // at 500ms while paused.
                    delay(2500.milliseconds)
                }
            }
        }
    }

    private fun performCrossfade(durationMs: Long) {
        val current = exoPlayer
        val next = inactivePlayer
        
        if (!current.hasNextMediaItem()) return
        
        Log.d("PlaybackService", "Starting synchronized crossfade sequence")
        
        val nextIndex = current.nextMediaItemIndex
        val items = mutableListOf<MediaItem>()
        for (i in 0 until current.mediaItemCount) {
            items.add(current.getMediaItemAt(i))
        }
        
        // Immediately make next the active session player so Android routes audio output and focus correctly
        updateLocalEngine(next)
        
        // Prepare next player
        next.stop()
        next.clearMediaItems()
        next.setMediaItems(items, nextIndex, 0L)
        
        // Sync player states for seamless transition
        next.repeatMode = current.repeatMode
        next.shuffleModeEnabled = current.shuffleModeEnabled
        
        next.volume = 0f
        next.prepare()
        next.playWhenReady = true

        startCrossfadeAnimation(current, next, durationMs)
    }

    private fun startCrossfadeAnimation(current: ExoPlayer, next: ExoPlayer, durationMs: Long) {
        crossfadeAnimator?.cancel()
        volumeAnimatorA?.cancel()
        volumeAnimatorB?.cancel()

        crossfadeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                // Professional Equal-Power Cosine Crossfade Curves
                val fadeOutVal = kotlin.math.cos(v * kotlin.math.PI / 2.0).toFloat()
                val fadeInVal = kotlin.math.sin(v * kotlin.math.PI / 2.0).toFloat()

                // Each side keeps its own normalization gain: the outgoing
                // track starts the fade exactly where it was playing, and the
                // incoming track stays normalized through the whole crossfade.
                current.volume = fadeOutVal * duckingFactor * replayGainOf(current)
                next.volume = fadeInVal * duckingFactor * replayGainOf(next)
            }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (current !== exoPlayer) {
                            current.pause()
                            current.stop()
                            current.clearMediaItems()
                            current.volume = 1.0f * replayGainOf(current)
                        }
                    }
                },
            )
            start()
        }
        
        // Swap active player reference so UI updates immediately
        updateLocalEngine(next)
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            EqualizerManager.handleAudioDeviceRouting(applicationContext, audioManager)
            
            val hasBluetooth = addedDevices?.any { d ->
                d.isSink && (d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                             d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                             d.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                             d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
            } == true

            if (hasBluetooth) {
                lastBluetoothConnectionTime = System.currentTimeMillis()
                if (MyusiqPrefs.resumeOnBluetoothConnect(applicationContext)) {
                    serviceScope.launch(Dispatchers.Main) {
                        if (requestAudioFocus()) {
                            if (exoPlayer.mediaItemCount == 0) {
                                val restoredData = loadSavedQueueData()
                                if (restoredData != null) {
                                    playerA.setMediaItems(restoredData.mediaItems, restoredData.startIndex, restoredData.startPositionMs)
                                    updateLocalEngine(playerA)
                                    playerA.prepare()
                                }
                            }
                            if (exoPlayer.mediaItemCount > 0 && !exoPlayer.isPlaying) {
                                exoPlayer.prepare()
                                exoPlayer.play()
                            }
                        }
                    }
                }
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            EqualizerManager.handleAudioDeviceRouting(applicationContext, audioManager)
            val hasBluetoothRemoved = removedDevices?.any { d ->
                d.isSink && (d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                             d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                             d.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                             d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
            } == true

            if (hasBluetoothRemoved) {
                if (MyusiqPrefs.stopOnBluetoothUnplug(applicationContext)) {
                    exoPlayer.pause()
                } else if (!exoPlayer.isPlaying && exoPlayer.mediaItemCount > 0) {
                    serviceScope.launch(Dispatchers.Main) {
                        if (requestAudioFocus()) exoPlayer.play()
                    }
                }
            }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            EqualizerManager.handleAudioDeviceRouting(applicationContext, audioManager)
            
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    lastBluetoothConnectionTime = System.currentTimeMillis()
                    if (MyusiqPrefs.resumeOnBluetoothConnect(applicationContext)) {
                        serviceScope.launch(Dispatchers.Main) {
                            if (requestAudioFocus()) {
                                if (exoPlayer.mediaItemCount == 0) {
                                    val restoredData = loadSavedQueueData()
                                    if (restoredData != null) {
                                        playerA.setMediaItems(restoredData.mediaItems, restoredData.startIndex, restoredData.startPositionMs)
                                        updateLocalEngine(playerA)
                                        playerA.prepare()
                                    }
                                }
                                if (exoPlayer.mediaItemCount > 0 && !exoPlayer.isPlaying) {
                                    exoPlayer.prepare()
                                    exoPlayer.play()
                                }
                            }
                        }
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    if (MyusiqPrefs.stopOnBluetoothUnplug(applicationContext)) {
                        exoPlayer.pause()
                    } else if (!exoPlayer.isPlaying && exoPlayer.mediaItemCount > 0) {
                        serviceScope.launch(Dispatchers.Main) {
                            if (requestAudioFocus()) exoPlayer.play()
                        }
                    }
                }
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> {
                    if (MyusiqPrefs.stopOnBluetoothUnplug(applicationContext)) {
                        exoPlayer.pause()
                    } else if (!exoPlayer.isPlaying && exoPlayer.mediaItemCount > 0) {
                        serviceScope.launch(Dispatchers.Main) {
                            if (requestAudioFocus()) exoPlayer.play()
                        }
                    }
                }
                Intent.ACTION_HEADSET_PLUG -> {
                    val state = intent.getIntExtra("state", -1)
                    if (state == 0) { // Unplugged
                        if (MyusiqPrefs.stopOnBluetoothUnplug(applicationContext)) {
                            exoPlayer.pause()
                        } else if (!exoPlayer.isPlaying && exoPlayer.mediaItemCount > 0) {
                            serviceScope.launch(Dispatchers.Main) {
                                if (requestAudioFocus()) exoPlayer.play()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = WeakReference(this)
        Log.d("PlaybackService", "onCreate started")

        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(Intent.ACTION_HEADSET_PLUG)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(bluetoothReceiver, filter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(bluetoothReceiver, filter)
        }

        persistence = (applicationContext as MainApplication).playbackPersistence
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, android.os.Handler(android.os.Looper.getMainLooper()))
        EqualizerManager.handleAudioDeviceRouting(applicationContext, audioManager)
        val db = (applicationContext as MainApplication).database
        songHistoryDao = db.songHistoryDao()
        musicRepository = MusicRepository(
            songDao = db.songDao(),
            playlistDao = db.playlistDao(),
            songHistoryDao = db.songHistoryDao(),
            musicScanner = AndroidMusicScanner(this),
        )
        
        // Parametric EQ DSP chain (fed from ParametricEqStore; no-op unless enabled).
        // Each sink gets its own processor instance; the shared store keeps them in sync.
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(com.music.myusiq.audio.ParametricEqProcessor()))
                    .build()
            }
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                1500,  // minBufferMs
                15000, // maxBufferMs
                500,   // bufferForPlaybackMs
                1000   // bufferForPlaybackAfterRebufferMs
            )
            .build()
        
        playerA = ExoPlayer.Builder(this, renderersFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(), false) // handleAudioFocus = false
            .setHandleAudioBecomingNoisy(false)
            .setSeekBackIncrementMs(5000)
            .setSeekForwardIncrementMs(5000)
            .setPauseAtEndOfMediaItems(false)
            .build()

        val loadControlB = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                1500,  // minBufferMs
                15000, // maxBufferMs
                500,   // bufferForPlaybackMs
                1000   // bufferForPlaybackAfterRebufferMs
            )
            .build()

        playerB = ExoPlayer.Builder(this, renderersFactory)
            .setLoadControl(loadControlB)
            .setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(), false) // handleAudioFocus = false
            .setHandleAudioBecomingNoisy(false)
            .setSeekBackIncrementMs(5000)
            .setSeekForwardIncrementMs(5000)
            .setPauseAtEndOfMediaItems(false)
            .build()
            
        activePlayerReference = WeakReference(playerA)
        updateAllPlayersVolume()
            
        refreshAudioSettings()
        startWidgetUpdateTimer()
        
        setupPlayer(playerA)
        setupPlayer(playerB)
        EqualizerManager.initEqualizer(applicationContext, playerA.audioSessionId)

        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)

        val callback = object : MediaLibrarySession.Callback {
            override fun onGetLibraryRoot(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                params: LibraryParams?,
            ): ListenableFuture<LibraryResult<MediaItem>> {
                val rootItem = createBrowsableMediaItem("ROOT", "Library", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                val rootExtras = Bundle().apply {
                    putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
                    putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
                    putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1)
                    putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
                }
                val rootParams = params?.let {
                    LibraryParams.Builder()
                        .setExtras(Bundle(it.extras).apply { putAll(rootExtras) })
                        .build()
                } ?: LibraryParams.Builder().setExtras(rootExtras).build()
                return Futures.immediateFuture(LibraryResult.ofItem(rootItem, rootParams))
            }

            override fun onSubscribe(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<Void>> {
                val rootParams = params ?: LibraryParams.Builder().build()
                return Futures.immediateFuture(LibraryResult.ofVoid(rootParams))
            }

            override fun onGetChildren(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                page: Int,
                pageSize: Int,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
                val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
                serviceScope.launch(Dispatchers.IO) {
                    try {
                        val allSongs = getSongsForAuto()
                        var resultParams = params

                        val items = when (parentId.uppercase()) {
                            "ROOT", "" -> {
                                if (allSongs.isEmpty()) {
                                    listOf(
                                        createPlayableMediaItem(
                                            "NO_SONGS_FOUND",
                                            "No Local Music Found",
                                            "Open Myusiq on phone to scan storage or grant permissions"
                                        )
                                    )
                                } else {
                                    val distinctArtists = allSongs.map { it.artist }.distinct()
                                    val distinctAlbums = allSongs.groupBy { it.albumId }
                                    val playlists = musicRepository.getPlaylistsWithTracks().firstOrNull() ?: emptyList()
                                    val distinctFolders = allSongs.mapNotNull { song ->
                                        File(song.path).parentFile?.absolutePath
                                    }.distinct()

                                    val activeEqPreset = EqualizerManager.getActivePresetForProfile(applicationContext)
                                    val shuffleIconUri = Uri.parse("android.resource://$packageName/${R.drawable.ic_shuffle_on}")
                                    listOf(
                                        createPlayableMediaItem("SHUFFLE_ALL", "Shuffle All", "${allSongs.size} tracks • Tap to play randomly", artworkUri = shuffleIconUri),
                                        createBrowsableMediaItem("TRACKS", "All Tracks", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, subtitle = "${allSongs.size} tracks"),
                                        createBrowsableMediaItem("ARTISTS", "Artists", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, subtitle = "${distinctArtists.size} artists"),
                                        createBrowsableMediaItem("ALBUMS", "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, subtitle = "${distinctAlbums.size} albums"),
                                        createBrowsableMediaItem("PLAYLISTS", "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, subtitle = "${playlists.size} playlists"),
                                        createBrowsableMediaItem("FAVORITES", "Favorites", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, subtitle = "Your hearted tracks"),
                                        createBrowsableMediaItem("RECENTLY_PLAYED", "Recently Played", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, subtitle = "Recent play history"),
                                        createBrowsableMediaItem("FOLDERS", "Folders", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, subtitle = "${distinctFolders.size} directories"),
                                        createBrowsableMediaItem("AUDIO_PRESETS", "Audio Presets", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, subtitle = "EQ: $activeEqPreset • Sound Profiles")
                                    )
                                }
                            }
                            "AUDIO_PRESETS" -> {
                                val activePreset = EqualizerManager.getActivePresetForProfile(applicationContext)
                                val presets = listOf("Flat", "Bass Boost", "Vocal", "Rock", "Pop", "Jazz", "Classical", "Club")
                                // Playable (not browsable): tapping routes through onAddMediaItems
                                // which applies the preset; browsable items would open an empty folder.
                                presets.map { preset ->
                                    val isActive = preset.equals(activePreset, ignoreCase = true)
                                    createPlayableMediaItem(
                                        id = "EQ_${preset}",
                                        title = preset,
                                        subtitle = if (isActive) "✓ Active EQ Profile" else "Tap to apply EQ profile"
                                    )
                                }
                            }
                            "TRACKS" -> {
                                val shuffleIconUri = Uri.parse("android.resource://$packageName/${R.drawable.ic_shuffle_on}")
                                val shuffleItem = createPlayableMediaItem(
                                    id = "SHUFFLE_ALL",
                                    title = "Shuffle All Tracks",
                                    subtitle = "Tap to play all ${allSongs.size} tracks randomly",
                                    artworkUri = shuffleIconUri
                                )
                                listOf(shuffleItem) + allSongs.map { it.toMediaItem(parentId = "TRACKS") }
                            }
                            "ARTISTS" -> {
                                val listExtras = Bundle().apply {
                                    putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 2)
                                    putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
                                }
                                resultParams = params?.let {
                                    LibraryParams.Builder().setExtras(Bundle(it.extras).apply { putAll(listExtras) }).build()
                                } ?: LibraryParams.Builder().setExtras(listExtras).build()

                                allSongs.groupBy { it.artist }.map { (artistName, artistSongs) ->
                                    val first = artistSongs.firstOrNull()
                                    val artworkUri = first?.albumId?.let { albumId ->
                                        ContentUris.withAppendedId("content://media/external/audio/albumart".toUri(), albumId)
                                    }
                                    createBrowsableMediaItem(
                                        id = "ARTIST_${artistName}",
                                        title = artistName,
                                        type = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS,
                                        artworkUri = artworkUri,
                                        subtitle = "${artistSongs.size} tracks"
                                    )
                                }
                            }
                            "ALBUMS" -> {
                                val listExtras = Bundle().apply {
                                    putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 2)
                                    putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
                                }
                                resultParams = params?.let {
                                    LibraryParams.Builder().setExtras(Bundle(it.extras).apply { putAll(listExtras) }).build()
                                } ?: LibraryParams.Builder().setExtras(listExtras).build()

                                allSongs.groupBy { it.albumId }.mapNotNull { (id, albumSongs) ->
                                    val first = albumSongs.firstOrNull() ?: return@mapNotNull null
                                    val artworkUri = ContentUris.withAppendedId("content://media/external/audio/albumart".toUri(), id)
                                    createBrowsableMediaItem(
                                        id = "ALBUM_$id",
                                        title = first.album,
                                        type = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS,
                                        artworkUri = artworkUri,
                                        subtitle = "${first.artist} • ${albumSongs.size} tracks"
                                    )
                                }
                            }
                            "PLAYLISTS" -> {
                                val playlists = musicRepository.getPlaylistsWithTracks().firstOrNull() ?: emptyList()
                                val smartPlaylists = loadCustomSmartPlaylists()
                                playlists.map { playlist ->
                                    createBrowsableMediaItem(
                                        id = "PLAYLIST_${playlist.playlist.id}",
                                        title = playlist.playlist.name,
                                        type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                                        subtitle = "${playlist.tracks.size} tracks"
                                    )
                                } + smartPlaylists.map { smart ->
                                    createBrowsableMediaItem(
                                        id = "SMART_${smart.id}",
                                        title = smart.name,
                                        type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                                        subtitle = "Smart playlist"
                                    )
                                }
                            }
                            "FAVORITES" -> {
                                val favTracks = musicRepository.getFavoriteTracks().firstOrNull() ?: emptyList()
                                favTracks.mapNotNull { track ->
                                    allSongs.find { it.id.toString() == track.id }?.toMediaItem(parentId = "FAVORITES")
                                }
                            }
                            "RECENTLY_PLAYED" -> {
                                val recentInfo = songHistoryDao.getLastPlayedTimestamps().sortedByDescending { it.lastPlayed }
                                val recentSongs = recentInfo.mapNotNull { info ->
                                    allSongs.find { it.id.toString() == info.songId }
                                }
                                recentSongs.map { it.toMediaItem(parentId = "RECENTLY_PLAYED") }
                            }
                            "FOLDERS" -> {
                                val folderListExtras = Bundle().apply {
                                    putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 2)
                                    putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
                                }
                                resultParams = params?.let {
                                    LibraryParams.Builder().setExtras(Bundle(it.extras).apply { putAll(folderListExtras) }).build()
                                } ?: LibraryParams.Builder().setExtras(folderListExtras).build()
                                allSongs.groupBy { song ->
                                    File(song.path).parentFile?.absolutePath ?: "Unknown"
                                }.map { (folderPath, folderSongs) ->
                                    val folderName = File(folderPath).name.ifBlank { "Folder" }
                                    createBrowsableMediaItem(
                                        id = "FOLDER_${folderPath}",
                                        title = folderName,
                                        type = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                                        subtitle = "${folderSongs.size} tracks • $folderPath"
                                    )
                                }
                            }
                            else -> {
                                when {
                                    parentId.startsWith("ARTIST_", ignoreCase = true) -> {
                                        val artistName = parentId.substring("ARTIST_".length)
                                        allSongs.filter { it.artist.equals(artistName, ignoreCase = true) }.map { it.toMediaItem(parentId = parentId) }
                                    }
                                    parentId.startsWith("ALBUM_", ignoreCase = true) -> {
                                        val id = parentId.substring("ALBUM_".length).toLongOrNull() ?: -1L
                                        allSongs.filter { it.albumId == id }.map { it.toMediaItem(parentId = parentId) }
                                    }
                                    parentId.startsWith("PLAYLIST_", ignoreCase = true) -> {
                                        val id = parentId.substring("PLAYLIST_".length).toLongOrNull() ?: -1L
                                        val playlistWithTracks = musicRepository.getPlaylistWithTracks(id).firstOrNull()
                                        playlistWithTracks?.tracks?.mapNotNull { track ->
                                            allSongs.find { it.id.toString() == track.id }?.toMediaItem(parentId = parentId)
                                        } ?: emptyList()
                                    }
                                    parentId.startsWith("SMART_", ignoreCase = true) -> {
                                        val id = parentId.substring("SMART_".length).toLongOrNull() ?: -1L
                                        evaluateCustomSmart(id, allSongs).map { it.toMediaItem(parentId = parentId) }
                                    }
                                    parentId.startsWith("FOLDER_", ignoreCase = true) -> {
                                        val folderPath = parentId.substring("FOLDER_".length)
                                        allSongs.filter { song ->
                                            // Null-parent songs are grouped as "Unknown" above; match them.
                                            val songParent = File(song.path).parentFile?.absolutePath ?: "Unknown"
                                            songParent.equals(folderPath, ignoreCase = true) ||
                                                PathMatch.isUnder(song.path.lowercase(), folderPath.lowercase())
                                        }.map { it.toMediaItem(parentId = parentId) }
                                    }
                                    else -> emptyList()
                                }
                            }
                        }
                        future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), resultParams))
                    } catch (e: Exception) {
                        Log.e("PlaybackService", "Error in onGetChildren for parentId: $parentId", e)
                        future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
                    }
                }
                return future
            }

            override fun onGetItem(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                mediaId: String
            ): ListenableFuture<LibraryResult<MediaItem>> {
                val future = SettableFuture.create<LibraryResult<MediaItem>>()
                serviceScope.launch(Dispatchers.IO) {
                    try {
                        val allSongs = getSongsForAuto()
                        val item = when (mediaId.uppercase()) {
                            "ROOT", "" -> createBrowsableMediaItem("ROOT", "Library", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                            "SHUFFLE_ALL" -> createPlayableMediaItem("SHUFFLE_ALL", "Shuffle All", "${allSongs.size} tracks • Tap to play randomly")
                            "TRACKS" -> createBrowsableMediaItem("TRACKS", "All Tracks", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, subtitle = "${allSongs.size} tracks")
                            "ARTISTS" -> createBrowsableMediaItem("ARTISTS", "Artists", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS)
                            "ALBUMS" -> createBrowsableMediaItem("ALBUMS", "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS)
                            "PLAYLISTS" -> createBrowsableMediaItem("PLAYLISTS", "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                            "RECENTLY_PLAYED" -> createBrowsableMediaItem("RECENTLY_PLAYED", "Recently Played", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, subtitle = "Recent play history")
                            "FAVORITES" -> createBrowsableMediaItem("FAVORITES", "Favorites", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, subtitle = "Your hearted tracks")
                            "FOLDERS" -> createBrowsableMediaItem("FOLDERS", "Folders", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                            "AUDIO_PRESETS" -> createBrowsableMediaItem("AUDIO_PRESETS", "Audio Presets", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, subtitle = "Equalizer & Sound Profiles")
                            else -> {
                                when {
                                    mediaId.startsWith("EQ_", ignoreCase = true) -> {
                                        val presetName = mediaId.substring("EQ_".length)
                                        val activePreset = EqualizerManager.getActivePresetForProfile(applicationContext)
                                        val isActive = presetName.equals(activePreset, ignoreCase = true)
                                        createPlayableMediaItem(mediaId, presetName, subtitle = if (isActive) "✓ Active EQ Profile" else "Tap to apply EQ profile")
                                    }
                                    mediaId.startsWith("ARTIST_", ignoreCase = true) -> {
                                        val artistName = mediaId.substring("ARTIST_".length)
                                        val artistSongs = allSongs.filter { it.artist.equals(artistName, ignoreCase = true) }
                                        val first = artistSongs.firstOrNull()
                                        val artworkUri = first?.albumId?.let { albumId ->
                                            ContentUris.withAppendedId("content://media/external/audio/albumart".toUri(), albumId)
                                        }
                                        createBrowsableMediaItem(mediaId, artistName, MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, artworkUri, subtitle = "${artistSongs.size} tracks")
                                    }
                                    mediaId.startsWith("ALBUM_", ignoreCase = true) -> {
                                        val id = mediaId.substring("ALBUM_".length).toLongOrNull() ?: -1L
                                        val albumSongs = allSongs.filter { it.albumId == id }
                                        val first = albumSongs.firstOrNull()
                                        val artworkUri = ContentUris.withAppendedId("content://media/external/audio/albumart".toUri(), id)
                                        if (first != null) createBrowsableMediaItem(mediaId, first.album, MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, artworkUri, subtitle = "${first.artist} • ${albumSongs.size} tracks") else null
                                    }
                                    mediaId.startsWith("PLAYLIST_", ignoreCase = true) -> {
                                        val id = mediaId.substring("PLAYLIST_".length).toLongOrNull() ?: -1L
                                        val playlistWithTracks = musicRepository.getPlaylistWithTracks(id).firstOrNull()
                                        if (playlistWithTracks != null) createBrowsableMediaItem(mediaId, playlistWithTracks.playlist.name, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, subtitle = "${playlistWithTracks.tracks.size} tracks") else null
                                    }
                                    mediaId.startsWith("SMART_", ignoreCase = true) -> {
                                        val id = mediaId.substring("SMART_".length).toLongOrNull() ?: -1L
                                        loadCustomSmartPlaylists().find { it.id == id }?.let { smart ->
                                            val count = evaluateCustomSmart(id, allSongs).size
                                            createBrowsableMediaItem(mediaId, smart.name, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, subtitle = "Smart playlist • $count tracks")
                                        }
                                    }
                                    mediaId.startsWith("FOLDER_", ignoreCase = true) -> {
                                        val folderPath = mediaId.substring("FOLDER_".length)
                                        val folderName = File(folderPath).name.ifBlank { "Folder" }
                                        val folderSongs = allSongs.filter { song ->
                                            val songParent = File(song.path).parentFile?.absolutePath ?: "Unknown"
                                            songParent.equals(folderPath, ignoreCase = true) ||
                                                PathMatch.isUnder(song.path.lowercase(), folderPath.lowercase())
                                        }
                                        createBrowsableMediaItem(mediaId, folderName, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, subtitle = "${folderSongs.size} tracks • $folderPath")
                                    }
                                    else -> {
                                        allSongs.find { it.id.toString() == mediaId }?.toMediaItem()
                                    }
                                }
                            }
                        }
                        if (item != null) {
                            future.set(LibraryResult.ofItem(item, null))
                        } else {
                            future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
                        }
                    } catch (e: Exception) {
                        Log.e("PlaybackService", "Error in onGetItem for mediaId: $mediaId", e)
                        future.set(LibraryResult.ofError(SessionError.ERROR_UNKNOWN))
                    }
                }
                return future
            }

            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: List<MediaItem>
            ): ListenableFuture<List<MediaItem>> {
                val future = SettableFuture.create<List<MediaItem>>()
                serviceScope.launch(Dispatchers.IO) {
                    try {
                        val resolvedItems = mutableListOf<MediaItem>()
                        val allSongs = getSongsForAuto()

                        for (item in mediaItems) {
                            val id = item.mediaId
                            if (item.localConfiguration != null && 
                                !id.startsWith("ALBUM_", ignoreCase = true) && 
                                !id.startsWith("ARTIST_", ignoreCase = true) && 
                                !id.startsWith("PLAYLIST_", ignoreCase = true) && 
                                !id.startsWith("SMART_", ignoreCase = true) && 
                                !id.startsWith("FOLDER_", ignoreCase = true) && 
                                !id.startsWith("EQ_", ignoreCase = true) && 
                                !id.equals("SHUFFLE_ALL", ignoreCase = true) && 
                                !id.equals("ROOT", ignoreCase = true) && 
                                !id.equals("TRACKS", ignoreCase = true) && 
                                !id.equals("RECENTLY_PLAYED", ignoreCase = true) &&
                                !id.equals("FAVORITES", ignoreCase = true)
                            ) {
                                resolvedItems.add(item)
                                continue
                            }

                            val reqMeta = item.requestMetadata
                            val searchQuery = reqMeta.searchQuery
                            val parentId = item.mediaMetadata.extras?.getString("parent_id")
                                ?: reqMeta.extras?.getString("parent_id")
                            val mediaFocus = reqMeta.extras?.getString(MediaStore.EXTRA_MEDIA_FOCUS)
                            val reqArtist = reqMeta.extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST)
                                ?: reqMeta.extras?.getString("android.intent.extra.artist")
                            val reqAlbum = reqMeta.extras?.getString(MediaStore.EXTRA_MEDIA_ALBUM)
                                ?: reqMeta.extras?.getString("android.intent.extra.album")
                            val reqTitle = reqMeta.extras?.getString(MediaStore.EXTRA_MEDIA_TITLE)
                                ?: reqMeta.extras?.getString("android.intent.extra.title")

                            when {
                                !searchQuery.isNullOrBlank() || !reqArtist.isNullOrBlank() || !reqAlbum.isNullOrBlank() || !reqTitle.isNullOrBlank() || !mediaFocus.isNullOrBlank() -> {
                                    val query = searchQuery ?: id
                                    val voiceResults = performSmartVoiceSearch(query, reqArtist, reqAlbum, reqTitle, mediaFocus, allSongs)
                                    // No fuzzy fallback: if the query matches nothing, return an
                                    // empty result so the assistant says "track not found" instead
                                    // of blasting a random shuffle queue.
                                    if (voiceResults.isNotEmpty()) {
                                        resolvedItems.addAll(voiceResults.map { it.toMediaItem() })
                                    }
                                }
                                id.equals("SHUFFLE_ALL", ignoreCase = true) -> {
                                    resolvedItems.addAll(allSongs.shuffled().map { it.toMediaItem() })
                                }
                                id.equals("ROOT", ignoreCase = true) || id.equals("TRACKS", ignoreCase = true) || id.equals("ARTISTS", ignoreCase = true) || id.equals("ALBUMS", ignoreCase = true) || id.equals("PLAYLISTS", ignoreCase = true) || id.equals("FOLDERS", ignoreCase = true) || id.equals("AUDIO_PRESETS", ignoreCase = true) -> {
                                    resolvedItems.addAll(allSongs.map { it.toMediaItem() })
                                }
                                id.startsWith("EQ_", ignoreCase = true) -> {
                                    val presetName = id.substring("EQ_".length)
                                    val success = EqualizerManager.applyPresetToHardware(applicationContext, presetName)
                                    serviceScope.launch(Dispatchers.Main) {
                                        if (success) {
                                            Toast.makeText(applicationContext, getString(R.string.eq_set_to, presetName), Toast.LENGTH_SHORT).show()
                                            // Auto clients cache the "✓ Active" subtitle — push the change
                                            try {
                                                // The callback parameter shadows the service field —
                                                // qualify to reach the MediaLibrarySession
                                                this@PlaybackService.mediaSession?.notifyChildrenChanged("AUDIO_PRESETS", 0, null)
                                            } catch (_: Exception) { }
                                        }
                                    }
                                    val currentItem = withContext(Dispatchers.Main) { exoPlayer.currentMediaItem }
                                    if (currentItem != null) {
                                        resolvedItems.add(currentItem)
                                    } else {
                                        resolvedItems.addAll(allSongs.map { it.toMediaItem() })
                                    }
                                }
                                id.equals("RECENTLY_PLAYED", ignoreCase = true) || parentId.equals("RECENTLY_PLAYED", ignoreCase = true) -> {
                                    val recentInfo = songHistoryDao.getLastPlayedTimestamps().sortedByDescending { it.lastPlayed }
                                    val recentSongs = recentInfo.mapNotNull { info ->
                                        allSongs.find { it.id.toString() == info.songId }
                                    }
                                    resolvedItems.addAll(recentSongs.map { it.toMediaItem(parentId = "RECENTLY_PLAYED") })
                                }
                                id.equals("FAVORITES", ignoreCase = true) || parentId.equals("FAVORITES", ignoreCase = true) -> {
                                    val favTracks = musicRepository.getFavoriteTracks().firstOrNull() ?: emptyList()
                                    resolvedItems.addAll(favTracks.mapNotNull { track ->
                                        allSongs.find { it.id.toString() == track.id }?.toMediaItem(parentId = "FAVORITES")
                                    })
                                }
                                id.startsWith("ARTIST_", ignoreCase = true) || parentId?.startsWith("ARTIST_", ignoreCase = true) == true -> {
                                    val pId = if (id.startsWith("ARTIST_", ignoreCase = true)) id else parentId!!
                                    val artistName = pId.substring("ARTIST_".length)
                                    val artistSongs = allSongs.filter { it.artist.equals(artistName, ignoreCase = true) }
                                    resolvedItems.addAll(artistSongs.map { it.toMediaItem(parentId = pId) })
                                }
                                id.startsWith("ALBUM_", ignoreCase = true) || parentId?.startsWith("ALBUM_", ignoreCase = true) == true -> {
                                    val pId = if (id.startsWith("ALBUM_", ignoreCase = true)) id else parentId!!
                                    val albumId = pId.substring("ALBUM_".length).toLongOrNull() ?: -1L
                                    val albumSongs = allSongs.filter { it.albumId == albumId }
                                    resolvedItems.addAll(albumSongs.map { it.toMediaItem(parentId = pId) })
                                }
                                id.startsWith("PLAYLIST_", ignoreCase = true) || parentId?.startsWith("PLAYLIST_", ignoreCase = true) == true -> {
                                    val pId = if (id.startsWith("PLAYLIST_", ignoreCase = true)) id else parentId!!
                                    val playlistId = pId.substring("PLAYLIST_".length).toLongOrNull() ?: -1L
                                    val playlistWithTracks = musicRepository.getPlaylistWithTracks(playlistId).firstOrNull()
                                    playlistWithTracks?.tracks?.forEach { track ->
                                        allSongs.find { it.id.toString() == track.id }?.let {
                                            resolvedItems.add(it.toMediaItem(parentId = pId))
                                        }
                                    }
                                }
                                id.startsWith("SMART_", ignoreCase = true) || parentId?.startsWith("SMART_", ignoreCase = true) == true -> {
                                    val pId = if (id.startsWith("SMART_", ignoreCase = true)) id else parentId!!
                                    val smartId = pId.substring("SMART_".length).toLongOrNull() ?: -1L
                                    resolvedItems.addAll(evaluateCustomSmart(smartId, allSongs).map { it.toMediaItem(parentId = pId) })
                                }
                                id.startsWith("FOLDER_", ignoreCase = true) || parentId?.startsWith("FOLDER_", ignoreCase = true) == true -> {
                                    val pId = if (id.startsWith("FOLDER_", ignoreCase = true)) id else parentId!!
                                    val folderPath = pId.substring("FOLDER_".length)
                                    val folderSongs = allSongs.filter { song ->
                                        val songParent = File(song.path).parentFile?.absolutePath ?: "Unknown"
                                        songParent.equals(folderPath, ignoreCase = true) ||
                                            PathMatch.isUnder(song.path.lowercase(), folderPath.lowercase())
                                    }
                                    resolvedItems.addAll(folderSongs.map { it.toMediaItem(parentId = pId) })
                                }
                                parentId.equals("TRACKS", ignoreCase = true) -> {
                                    resolvedItems.addAll(allSongs.map { it.toMediaItem(parentId = "TRACKS") })
                                }
                                else -> {
                                    val currentQueueCount = withContext(Dispatchers.Main) { exoPlayer.mediaItemCount }
                                    val currentQueueIds = withContext(Dispatchers.Main) {
                                        (0 until currentQueueCount).map { exoPlayer.getMediaItemAt(it).mediaId }
                                    }
                                    if (currentQueueIds.contains(id)) {
                                        val existingQueue = withContext(Dispatchers.Main) {
                                            (0 until currentQueueCount).map { exoPlayer.getMediaItemAt(it) }
                                        }
                                        resolvedItems.addAll(existingQueue)
                                    } else {
                                        val foundSong = allSongs.find { it.id.toString() == id }
                                        if (foundSong != null) {
                                            resolvedItems.add(foundSong.toMediaItem())
                                        } else {
                                            val voiceResults = performSmartVoiceSearch(id, allSongs = allSongs)
                                            if (voiceResults.isNotEmpty()) {
                                                resolvedItems.addAll(voiceResults.map { it.toMediaItem() })
                                            } else if (item.localConfiguration != null) {
                                                resolvedItems.add(item)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        val targetId = mediaItems.firstOrNull()?.mediaId
                        val finalResolved = windowMediaItems(resolvedItems, targetId)
                        future.set(finalResolved)
                    } catch (e: Exception) {
                        Log.e("PlaybackService", "Error in onAddMediaItems", e)
                        future.set(emptyList())
                    }
                }
                return future
            }

            private fun windowMediaItems(items: List<MediaItem>, targetMediaId: String? = null, maxQueueSize: Int = 1000): List<MediaItem> {
                if (items.size <= maxQueueSize) return items
                var targetIndex = 0
                if (!targetMediaId.isNullOrBlank()) {
                    val idx = items.indexOfFirst { it.mediaId == targetMediaId }
                    if (idx != -1) targetIndex = idx
                }
                val halfWindow = maxQueueSize / 2
                val winStart = (targetIndex - halfWindow).coerceAtLeast(0)
                val winEnd = (targetIndex + halfWindow).coerceAtMost(items.size)
                return items.subList(winStart, winEnd)
            }

            override fun onSearch(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                query: String,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<Void>> {
                val future = SettableFuture.create<LibraryResult<Void>>()
                serviceScope.launch(Dispatchers.IO) {
                    try {
                        val allSongs = getSongsForAuto()
                        val results = performSmartVoiceSearch(query = query, allSongs = allSongs)
                        session.notifySearchResultChanged(browser, query, results.size, params)
                        future.set(LibraryResult.ofVoid(params))
                    } catch (e: Exception) {
                        Log.e("PlaybackService", "Error in onSearch for query: $query", e)
                        future.set(LibraryResult.ofError(SessionError.ERROR_UNKNOWN))
                    }
                }
                return future
            }

            override fun onGetSearchResult(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                query: String,
                page: Int,
                pageSize: Int,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
                val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
                serviceScope.launch(Dispatchers.IO) {
                    try {
                        val allSongs = getSongsForAuto()
                        val matchingSongs = performSmartVoiceSearch(query = query, allSongs = allSongs).map { it.toMediaItem() }

                        val fromIndex = (page * pageSize).coerceAtMost(matchingSongs.size)
                        val toIndex = ((page + 1) * pageSize).coerceAtMost(matchingSongs.size)
                        val pagedItems = if (fromIndex < matchingSongs.size) matchingSongs.subList(fromIndex, toIndex) else emptyList()

                        future.set(LibraryResult.ofItemList(ImmutableList.copyOf(pagedItems), params))
                    } catch (e: Exception) {
                        Log.e("PlaybackService", "Error in onGetSearchResult for query: $query", e)
                        future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
                    }
                }
                return future
            }

            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                val availableSessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(SessionCommand.COMMAND_CODE_LIBRARY_GET_LIBRARY_ROOT)
                    .add(SessionCommand.COMMAND_CODE_LIBRARY_GET_CHILDREN)
                    .add(SessionCommand.COMMAND_CODE_LIBRARY_GET_ITEM)
                    .add(SessionCommand.COMMAND_CODE_LIBRARY_SUBSCRIBE)
                    .add(SessionCommand.COMMAND_CODE_LIBRARY_UNSUBSCRIBE)
                    .add(SessionCommand.COMMAND_CODE_LIBRARY_SEARCH)
                    .add(SessionCommand.COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT)
                    .add(SessionCommand("ACTION_TOGGLE_FAVORITE", Bundle.EMPTY))
                    .add(SessionCommand("ACTION_TOGGLE_SHUFFLE", Bundle.EMPTY))
                    .add(SessionCommand("ACTION_TOGGLE_REPEAT", Bundle.EMPTY))
                    .add(SessionCommand("ACTION_CYCLE_EQ", Bundle.EMPTY))
                    .add(SessionCommand("GET_AUDIO_SESSION_ID", Bundle.EMPTY))
                    .add(SessionCommand("SET_REVERB", Bundle.EMPTY))
                    .add(SessionCommand("SET_STOP_AFTER_CURRENT", Bundle.EMPTY))
                    .add(SessionCommand("SET_METADATA_UPDATING", Bundle.EMPTY))
                    .add(SessionCommand("REFRESH_CURRENT_METADATA", Bundle.EMPTY))
                    .build()
                
                val availablePlayerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                    .add(Player.COMMAND_PLAY_PAUSE)
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_DEFAULT_POSITION)
                    .add(Player.COMMAND_SEEK_BACK)
                    .add(Player.COMMAND_SEEK_FORWARD)
                    .add(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                    .add(Player.COMMAND_SET_SHUFFLE_MODE)
                    .add(Player.COMMAND_SET_REPEAT_MODE)
                    .add(Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)
                    .add(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS)
                    .build()

                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(availableSessionCommands)
                    .setAvailablePlayerCommands(availablePlayerCommands)
                    .build()
            }

            override fun onPlaybackResumption(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                isForPlayback: Boolean
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
                serviceScope.launch {
                    try {
                        val restoredData = loadSavedQueueData()
                        if (restoredData != null) {
                            future.set(restoredData)
                        } else {
                            future.setException(UnsupportedOperationException("No playback state to resume"))
                        }
                    } catch (e: Exception) {
                        future.setException(e)
                    }
                }
                return future
            }

            @Deprecated("Use Player.Listener#onAvailableCommandsChanged instead")
            override fun onPlayerCommandRequest(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                playerCommand: Int
            ): Int {
                val now = System.currentTimeMillis()
                if (playerCommand in listOf(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)) {
                    if (now - lastMediaCommandTime < 250) {
                        Log.d("PlaybackService", "Debouncing rapid seek command: $playerCommand")
                        return SessionResult.RESULT_INFO_SKIPPED
                    }
                    lastMediaCommandTime = now
                }

                if (playerCommand == Player.COMMAND_PLAY_PAUSE) {
                    val isRecentBtConnection = now - lastBluetoothConnectionTime < 2000 // 2 seconds window
                    val autoResumeEnabled = MyusiqPrefs.resumeOnBluetoothConnect(this@PlaybackService)

                    // If it's a recent Bluetooth connection and auto-resume is OFF, block play commands from external controllers
                    // but ONLY if the player is currently paused (otherwise it might be a pause command).
                    if (isRecentBtConnection && !autoResumeEnabled && controller.packageName != packageName && !exoPlayer.playWhenReady) {
                        Log.d("PlaybackService", "Blocking automatic play command from ${controller.packageName} due to bluetooth_resume_on_connect=false")
                        return SessionResult.RESULT_INFO_SKIPPED
                    }

                    // Check if we are about to start playing
                    if (!exoPlayer.playWhenReady) {
                        if (!requestAudioFocus()) {
                            return SessionResult.RESULT_ERROR_PERMISSION_DENIED
                        }
                    }
                }
                return super.onPlayerCommandRequest(session, controller, playerCommand)
            }

            override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                when (customCommand.customAction) {
                    "ACTION_TOGGLE_FAVORITE" -> {
                        serviceScope.launch(Dispatchers.IO) {
                            val currentItem = withContext(Dispatchers.Main) { exoPlayer.currentMediaItem }
                            val trackId = currentItem?.mediaId
                            if (trackId != null) {
                                val isFav = musicRepository.isTrackFavorite(trackId)
                                val nextFav = !isFav
                                musicRepository.updateFavoriteStatus(trackId, nextFav)

                                val playlists = musicRepository.getPlaylistsWithTracks().firstOrNull() ?: emptyList()
                                val favPlaylist = playlists.find { it.playlist.name == "Favorites" }
                                val pId = favPlaylist?.playlist?.id ?: musicRepository.createPlaylist(
                                    Playlist(name = "Favorites")
                                )
                                if (nextFav) {
                                    musicRepository.addTrackToPlaylist(PlaylistTrackCrossRef(pId, trackId))
                                } else {
                                    musicRepository.removeTrackFromPlaylist(pId, trackId)
                                }
                                updateMediaSessionCustomLayout()
                            }
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    "ACTION_TOGGLE_SHUFFLE" -> {
                        serviceScope.launch(Dispatchers.Main) {
                            val nextMode = !exoPlayer.shuffleModeEnabled
                            exoPlayer.shuffleModeEnabled = nextMode
                            inactivePlayer.shuffleModeEnabled = nextMode
                            updateMediaSessionCustomLayout()
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    "ACTION_TOGGLE_REPEAT" -> {
                        serviceScope.launch(Dispatchers.Main) {
                            val nextMode = when (exoPlayer.repeatMode) {
                                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                else -> Player.REPEAT_MODE_OFF
                            }
                            exoPlayer.repeatMode = nextMode
                            inactivePlayer.repeatMode = nextMode
                            updateMediaSessionCustomLayout()
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    "ACTION_CYCLE_EQ" -> {
                        serviceScope.launch(Dispatchers.Main) {
                            val presets = listOf("Flat", "Bass Boost", "Vocal", "Rock", "Pop", "Jazz", "Classical", "Club")
                            val current = EqualizerManager.getActivePresetForProfile(applicationContext)
                            val currIndex = presets.indexOfFirst { it.equals(current, ignoreCase = true) }
                            val nextIndex = if (currIndex != -1) (currIndex + 1) % presets.size else 0
                            val nextPreset = presets[nextIndex]
                            EqualizerManager.applyPresetToHardware(applicationContext, nextPreset)
                            Toast.makeText(applicationContext, getString(R.string.eq_prefix, nextPreset), Toast.LENGTH_SHORT).show()
                            updateMediaSessionCustomLayout()
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    "GET_AUDIO_SESSION_ID" -> {
                        val sessionId = exoPlayer.audioSessionId
                        if (sessionId > 0) {
                            EqualizerManager.initEqualizer(applicationContext, sessionId)
                        }
                        val resultBundle = Bundle()
                        resultBundle.putInt("AUDIO_SESSION_ID", sessionId)
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, resultBundle))
                    }
                    "SET_REVERB" -> {
                        val preset = args.getInt("PRESET", 0)
                        applyReverbPreset(preset)
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    "REFRESH_SETTINGS" -> {
                        refreshAudioSettings()
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    "SET_STOP_AFTER_CURRENT" -> {
                        val enabled = args.getBoolean("ENABLED", false)
                        if (stopAfterCurrentTrack && !enabled) {
                            cancelStopAfterTrackFade()
                        }
                        stopAfterCurrentTrack = enabled
                        if (stopAfterCurrentTrack) {
                            isFadingForStopAfterTrack = false
                            startPlaybackMonitoring()
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    "START_SLEEP_FADE" -> {
                        startSleepFade()
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    "CANCEL_SLEEP_FADE" -> {
                        cancelSleepFade()
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    "SET_METADATA_UPDATING" -> {
                        isUpdatingMetadataInPlace = args.getBoolean("ENABLED", false)
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    "REFRESH_CURRENT_METADATA" -> {
                        refreshCurrentMediaItemMetadata()
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        setupCast()
        mediaSession = MediaLibrarySession.Builder(this, exoPlayer, callback)
            .setSessionActivity(pendingIntent)
            .build()

        updateMediaSessionCustomLayout()

        createNotificationChannel()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val status = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            Log.d("PlaybackService", "POST_NOTIFICATIONS permission status: $status (0 is granted)")
        }
        restorePlaybackState()
        startPositionSaveLoop()
        syncStateToWearables()
    }

    private fun updateMediaSessionCustomLayout() {
        serviceScope.launch(Dispatchers.IO) {
            val currentItem = withContext(Dispatchers.Main) { exoPlayer.currentMediaItem }
            val trackId = currentItem?.mediaId
            val isFav = if (trackId != null) musicRepository.isTrackFavorite(trackId) else false
            val isShuffle = withContext(Dispatchers.Main) { exoPlayer.shuffleModeEnabled }
            val repeatMode = withContext(Dispatchers.Main) { exoPlayer.repeatMode }

            val favButton = CommandButton.Builder()
                .setDisplayName(if (isFav) "Remove Favorite" else "Favorite")
                .setIconResId(if (isFav) R.drawable.ic_heart_filled else R.drawable.ic_heart_border)
                .setSessionCommand(SessionCommand("ACTION_TOGGLE_FAVORITE", Bundle.EMPTY))
                .setEnabled(true)
                .build()

            val shuffleButton = CommandButton.Builder()
                .setDisplayName(if (isShuffle) "Shuffle On" else "Shuffle Off")
                .setIconResId(if (isShuffle) R.drawable.ic_shuffle_on else R.drawable.ic_shuffle)
                .setSessionCommand(SessionCommand("ACTION_TOGGLE_SHUFFLE", Bundle.EMPTY))
                .setEnabled(true)
                .build()

            val repeatIcon = when (repeatMode) {
                Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one_on
                Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat_on
                else -> R.drawable.ic_repeat
            }
            val repeatLabel = when (repeatMode) {
                Player.REPEAT_MODE_ONE -> "Repeat One"
                Player.REPEAT_MODE_ALL -> "Repeat All"
                else -> "Repeat Off"
            }

            val repeatButton = CommandButton.Builder()
                .setDisplayName(repeatLabel)
                .setIconResId(repeatIcon)
                .setSessionCommand(SessionCommand("ACTION_TOGGLE_REPEAT", Bundle.EMPTY))
                .setEnabled(true)
                .build()

            val activeEqPreset = EqualizerManager.getActivePresetForProfile(applicationContext)
            val eqButton = CommandButton.Builder()
                .setDisplayName("EQ: $activeEqPreset")
                .setIconResId(R.drawable.ic_equalizer)
                .setSessionCommand(SessionCommand("ACTION_CYCLE_EQ", Bundle.EMPTY))
                .setEnabled(true)
                .build()

            val customLayout = listOf(favButton, shuffleButton, repeatButton, eqButton)

            withContext(Dispatchers.Main) {
                mediaSession?.setCustomLayout(customLayout)
            }
        }
    }

    private fun setupCast() {
        castDelegate.setup()
    }

    /**
     * Points the session's local playback at the given engine. Skipped
     * while casting so the session keeps routing to the remote player.
     */
    private fun updateLocalEngine(next: ExoPlayer) {
        activePlayerReference = WeakReference(next)
        if (!castDelegate.isCasting) {
            mediaSession?.player = next
        }
    }

    private fun setupPlayer(player: ExoPlayer) {
        player.addListener(
            object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (isUpdatingMetadataInPlace) return
                if (exoPlayer !== player) return // Only handle active player transitions
                
                isFadingForStopAfterTrack = false
                isFadingOutForGapless = false
                
                if (stopAfterCurrentTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    stopAfterCurrentTrack = false; player.pause()
                }
                
                val fadeInEnabled = MyusiqPrefs.isFadeInEnabled(applicationContext)
                val crossfadeEnabled = MyusiqPrefs.isCrossfadeEnabled(applicationContext)
                val isReplayGainEnabled = MyusiqPrefs.isReplayGainEnabled(applicationContext)
                
                val currentPath = mediaItem?.mediaMetadata?.extras?.getString("path") ?: ""
                val currentSongId = mediaItem?.mediaMetadata?.extras?.getLong("id") ?: 0L
                if (isReplayGainEnabled && currentPath.isNotBlank()) {
                    serviceScope.launch(Dispatchers.IO) {
                        // No ReplayGain tag in the file? Fall back to the Mood
                        // Engine's cached RMS waveform so normalization still
                        // works for tag-less (converted/downloaded) tracks.
                        val factor = ReplayGainUtil.getVolumeFactorForFile(currentPath, true) {
                            if (currentSongId > 0L) {
                                try {
                                    musicRepository.getTrackByIdSync(currentSongId.toString())?.waveformAmplitudes
                                } catch (_: Exception) { null }
                            } else null
                        }
                        withContext(Dispatchers.Main) {
                            setReplayGain(player, factor)
                            if (exoPlayer === player && crossfadeAnimator?.isRunning != true) {
                                player.volume = 1.0f * duckingFactor * factor
                            }
                        }
                    }
                } else {
                    setReplayGain(player, 1.0f)
                }
                // Building an AudioEffect chain is not UI work: keep it off
                // the main thread so the transition does not stutter.
                val sessionId = player.audioSessionId
                serviceScope.launch(Dispatchers.Default) {
                    EqualizerManager.initEqualizer(applicationContext, sessionId)
                }

                if (crossfadeAnimator?.isRunning != true) {
                    if (fadeInEnabled || (crossfadeEnabled && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)) {
                        val fadeDuration = if (crossfadeEnabled) (MyusiqPrefs.crossfadeDurationSeconds(applicationContext) * 1000L).toLong() else 1000L
                        fadeIn(player, fadeDuration)
                    } else {
                        if (player === playerA) volumeAnimatorA?.cancel() else volumeAnimatorB?.cancel()
                        player.volume = 1.0f * duckingFactor * replayGainOf(player)
                    }
                }
                
                mediaItem?.mediaMetadata?.extras?.getString("path")?.let { path ->
                    serviceScope.launch(Dispatchers.IO) {
                        persistence.saveLastSongPath(path)
                    }
                }
                savePlaybackState()

                updateWidgets()
                updateMediaSessionCustomLayout()
                startTrackingJob()
                startPlaybackMonitoring()
            }
            
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (exoPlayer !== player) return
                savePlaybackState()
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    // A seek invalidates any running gapless tail pre-fade:
                    // restore full volume for this player immediately.
                    if (isFadingOutForGapless) {
                        isFadingOutForGapless = false
                        if (player === playerA) volumeAnimatorA?.cancel() else volumeAnimatorB?.cancel()
                        player.volume = 1.0f * duckingFactor * replayGainOf(player)
                    }
                    startPlaybackMonitoring()
                }
            }
            
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (exoPlayer !== player) return
                if (playbackState == Player.STATE_READY) {
                    consecutiveErrorCount = 0
                    // A restored track can report 0:00 before the buffer is
                    // ready. Apply the saved place once, when it is.
                    if (pendingStartPositionMs > 0L) {
                        val target = pendingStartPositionMs
                        pendingStartPositionMs = 0L
                        if (player.currentPosition < 1_500L) player.seekTo(target)
                    }
                    if (exoPlayer.isPlaying) {
                        startPlaybackMonitoring()
                    }
                }
                Log.d("PlaybackService", "onPlaybackStateChanged: $playbackState")
                updateWidgets()
            }
            
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (exoPlayer !== player) return
                if (isPlaying) {
                    consecutiveErrorCount = 0
                    startPlaybackMonitoring()
                }
                Log.d("PlaybackService", "onIsPlayingChanged: $isPlaying")
                updateWidgets() 
                if (!isPlaying) {
                    savePlaybackState()
                    playbackMonitorJob?.cancel()
                }
            }
            
            override fun onRepeatModeChanged(repeatMode: Int) {
                if (exoPlayer !== player) return
                // Sync to the other player to ensure gapless/crossfade consistency
                inactivePlayer.repeatMode = repeatMode
                updateWidgets()
                updateMediaSessionCustomLayout()
            }
            
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (exoPlayer !== player) return
                // Sync to the other player
                inactivePlayer.shuffleModeEnabled = shuffleModeEnabled
                updateWidgets()
                updateMediaSessionCustomLayout()
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (exoPlayer !== player) return
                updateWidgets()
                savePlaybackState()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (exoPlayer !== player) return
                Log.e("PlaybackService", "Player error code: ${error.errorCode}", error)
                consecutiveErrorCount++
                
                serviceScope.launch {
                    withContext(Dispatchers.Main) {
                        // Stop on the first error instead of skipping five
                        // tracks. The user decides whether to go on: Next is
                        // in the player and in the notification.
                        player.pause()
                        val message = when (error.errorCode) {
                            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> getString(R.string.playback_err_not_found)
                            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> getString(R.string.playback_err_network)
                            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> getString(R.string.playback_err_codec)
                            else -> getString(R.string.playback_err_generic)
                        }
                        Toast.makeText(
                            applicationContext,
                            getString(R.string.playback_err_stopped, message),
                            Toast.LENGTH_LONG,
                        ).show()
                        consecutiveErrorCount = 0
                    }
                }
            }
        })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        Log.d("PlaybackService", "onGetSession called from: ${controllerInfo.packageName}, session is null: ${mediaSession == null}")
        return mediaSession
    }

    override fun onUpdateNotification(session: MediaSession, startForeground: Boolean) {
        Log.d("PlaybackService", "onUpdateNotification startForeground: $startForeground")
        super.onUpdateNotification(session, startForeground)
    }

    // Browse clients (Android Auto / wear) re-query the library for every node
    // they open; a short TTL cache avoids re-scanning MediaStore per item.
    // Janitor edits stay fresh within 15s.
    private var autoSongsCache: List<Song>? = null
    private var autoSongsCacheAt = 0L
    private suspend fun getSongsForAuto(): List<Song> {
        val cached = autoSongsCache
        if (cached != null && System.currentTimeMillis() - autoSongsCacheAt < 15_000) return cached
        return musicRepository.getSongs(filterShortAudio = false).also {
            autoSongsCache = it
            autoSongsCacheAt = System.currentTimeMillis()
        }
    }

    private suspend fun loadCustomSmartPlaylists(): List<com.music.myusiq.domain.models.CustomSmartPlaylist> {
        return runCatching {
            DatabaseProvider.getDatabase(applicationContext).customSmartPlaylistDao().getAll()
        }.getOrDefault(emptyList())
    }

    private suspend fun evaluateCustomSmart(id: Long, allSongs: List<Song>): List<Song> {
        val rules = runCatching {
            DatabaseProvider.getDatabase(applicationContext).customSmartPlaylistDao().getById(id)
        }.getOrNull() ?: return emptyList()
        val plays = runCatching {
            musicRepository.getAllPlayCounts().associateBy({ it.songId }, { it.playCount })
        }.getOrDefault(emptyMap())
        return SmartPlaylistEvaluator.evaluate(rules, allSongs, plays)
    }

    private fun createBrowsableMediaItem(
        id: String,
        title: String,
        type: Int,
        artworkUri: Uri? = null,
        subtitle: String? = null,
        extras: Bundle? = null
    ): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setMediaType(type)
            .setIsBrowsable(true)
            .setIsPlayable(false)

        artworkUri?.let { metadata.setArtworkUri(it) }
        extras?.let { metadata.setExtras(it) }

        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun createPlayableMediaItem(
        id: String,
        title: String,
        subtitle: String? = null,
        artworkUri: Uri? = null,
        extras: Bundle? = null
    ): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)

        artworkUri?.let { metadata.setArtworkUri(it) }
        extras?.let { metadata.setExtras(it) }

        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private suspend fun performSmartVoiceSearch(
        query: String,
        artist: String? = null,
        album: String? = null,
        title: String? = null,
        mediaFocus: String? = null,
        allSongs: List<Song>
    ): List<Song> {
        if (allSongs.isEmpty()) return emptyList()

        if (mediaFocus == MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE && !artist.isNullOrBlank()) {
            val artistMatches = allSongs.filter { it.artist.contains(artist, ignoreCase = true) }
            if (artistMatches.isNotEmpty()) return artistMatches
        }
        if (mediaFocus == MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE && !album.isNullOrBlank()) {
            val albumMatches = allSongs.filter { it.album.contains(album, ignoreCase = true) }
            if (albumMatches.isNotEmpty()) return albumMatches
        }
        if (mediaFocus == MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE && query.isNotBlank()) {
            val playlists = musicRepository.getPlaylistsWithTracks().firstOrNull() ?: emptyList()
            val match = playlists.find { it.playlist.name.contains(query, ignoreCase = true) }
            if (match != null) {
                val trackIds = match.tracks.map { it.id }.toSet()
                val playlistSongs = allSongs.filter { trackIds.contains(it.id.toString()) }
                if (playlistSongs.isNotEmpty()) return playlistSongs
            }
        }

        if (!artist.isNullOrBlank() || !album.isNullOrBlank() || !title.isNullOrBlank()) {
            val filtered = allSongs.filter { song ->
                val matchArtist = artist.isNullOrBlank() || song.artist.contains(artist, ignoreCase = true)
                val matchAlbum = album.isNullOrBlank() || song.album.contains(album, ignoreCase = true)
                val matchTitle = title.isNullOrBlank() || song.title.contains(title, ignoreCase = true)
                matchArtist && matchAlbum && matchTitle
            }
            if (filtered.isNotEmpty()) return filtered
        }

        val q = query.trim().lowercase()
        if (q.isBlank()) return allSongs

        if (q.contains("favorite")) {
            val favTracks = musicRepository.getFavoriteTracks().firstOrNull() ?: emptyList()
            val favIds = favTracks.map { it.id }.toSet()
            val favSongs = allSongs.filter { favIds.contains(it.id.toString()) }
            if (favSongs.isNotEmpty()) return favSongs
        }

        val exactTitleMatch = allSongs.filter { it.title.equals(q, ignoreCase = true) }
        if (exactTitleMatch.isNotEmpty()) return exactTitleMatch

        val exactArtistMatch = allSongs.filter { it.artist.equals(q, ignoreCase = true) }
        if (exactArtistMatch.isNotEmpty()) return exactArtistMatch

        val exactAlbumMatch = allSongs.filter { it.album.equals(q, ignoreCase = true) }
        if (exactAlbumMatch.isNotEmpty()) return exactAlbumMatch

        val cleanedQuery = q.replace(Regex("\\b(play|song|music|by|artist|album|on|myusiq|the|a|an)\\b"), "")
            .trim()
            .replace(Regex("\\s+"), " ")

        val targetQuery = if (cleanedQuery.isNotBlank()) cleanedQuery else q

        val substringMatches = allSongs.filter { song ->
            song.title.lowercase().contains(targetQuery) ||
            song.artist.lowercase().contains(targetQuery) ||
            song.album.lowercase().contains(targetQuery)
        }
        if (substringMatches.isNotEmpty()) return substringMatches

        val tokens = targetQuery.split(" ").filter { it.length > 2 }
        if (tokens.isNotEmpty()) {
            val tokenMatches = allSongs.filter { song ->
                tokens.any { token ->
                    song.title.lowercase().contains(token) ||
                    song.artist.lowercase().contains(token) ||
                    song.album.lowercase().contains(token)
                }
            }
            if (tokenMatches.isNotEmpty()) return tokenMatches
        }

        return emptyList()
    }

    private fun startWidgetUpdateTimer() {
        serviceScope.launch {
            while (true) {
                if (exoPlayer.isPlaying) {
                    updateWidgets()
                    // 1s cadence keeps the widget seekbar smooth while playing
                    delay(1000.milliseconds)
                } else {
                    // Idle: nothing to update; state changes re-trigger
                    // updateWidgets() directly from the player listeners.
                    delay(5000.milliseconds)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        Log.d("PlaybackService", "onStartCommand: action=$action")

        if (action == ACTION_WEAR_COMMAND) {
            val path = intent.getStringExtra(EXTRA_WEAR_COMMAND_PATH)
            val payload = intent.getByteArrayExtra(EXTRA_WEAR_COMMAND_PAYLOAD)
            if (!path.isNullOrEmpty()) {
                handleWearCommand(path, payload)
            }
        }

        if (action == "android.media.action.MEDIA_PLAY_FROM_SEARCH") {
            handlePlayFromSearch(intent)
        }

        // Explicitly start foreground for widget/wear actions to avoid ForegroundServiceDidNotStartInTimeException
        // when the service is started via Context.startForegroundService() but playback is paused.
        // Use the SAME notification id as Media3's DefaultMediaNotificationProvider (1001) so this
        // placeholder is REPLACED by the real media notification instead of lingering forever as a
        // stale "Syncing..." entry next to it.
        if (action == "TOGGLE_PLAY_PAUSE" || action == "NEXT" || action == "PREV" || action == "UPDATE_WIDGET" || action == "SHUFFLE" || action == "REPEAT" || action == ACTION_WEAR_COMMAND) {
            val currentItem = try { exoPlayer.currentMediaItem } catch (_: Exception) { null }
            val notification = NotificationCompat.Builder(this, "PLAYBACK_CHANNEL")
                .setSmallIcon(R.drawable.ic_music_note_2)
                .setContentTitle(currentItem?.mediaMetadata?.title?.toString() ?: getString(R.string.app_name))
                .setContentText(currentItem?.mediaMetadata?.artist?.toString() ?: "")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID, notification)
            }
        }

        handleIntent(action)
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onBind(intent: Intent?): IBinder? {
        return super.onBind(intent)
    }

    private fun updateWidgets() {
        // Widget state must follow the SESSION player (CastPlayer while casting,
        // local engine otherwise) so the widget never goes stale during Cast
        val sessionPlayer = mediaSession?.player ?: exoPlayer
        val currentItem = sessionPlayer.currentMediaItem
        val isPlaying = sessionPlayer.isPlaying
        val position = sessionPlayer.currentPosition
        
        Log.d("PlaybackService", "updateWidgets: item=${currentItem?.mediaId}, isPlaying=$isPlaying")

        val song = currentItem?.let { item ->
            val metadata = item.mediaMetadata
            val extras = metadata.extras
            if (extras != null && extras.containsKey("id")) {
                Song(
                    id = extras.getLong("id"),
                    title = metadata.title?.toString() ?: "",
                    artist = metadata.artist?.toString() ?: "",
                    path = extras.getString("path") ?: "",
                    duration = extras.getInt("duration"),
                    albumId = extras.getLong("albumId"),
                    album = metadata.albumTitle?.toString() ?: ""
                )
            } else {
                Log.w("PlaybackService", "updateWidgets: item has no extras or ID")
                null
            }
        }
        
        val shuffleOn = sessionPlayer.shuffleModeEnabled
        MyusiqWidgetProvider.updateAllWidgets(applicationContext, song, isPlaying, position, shuffleOn)
        MyusiqSolidWidgetProvider.updateAllWidgets(applicationContext, song, isPlaying, position, shuffleOn)
        syncStateToWearables()
    }

    private fun refreshAudioSettings() {
        applyReverbPreset(MyusiqPrefs.reverbPreset(this))
    }

    private fun applyReverbPreset(preset: Int) {
        try {
            if (presetReverb == null) {
                presetReverb = PresetReverb(1, 0)
            }
            presetReverb?.preset = preset.toShort()
            presetReverb?.enabled = preset != 0
            
            playerA.setAuxEffectInfo(PlaybackParams().let {
                AuxEffectInfo(presetReverb?.id ?: 0, 1.0f)
            })
            playerB.setAuxEffectInfo(PlaybackParams().let {
                AuxEffectInfo(presetReverb?.id ?: 0, 1.0f)
           })
        } catch (e: Exception) {
            Log.e("PlaybackService", "Error applying reverb", e)
        }
    }
    
    private fun cancelStopAfterTrackFade() {
        if (playerA === exoPlayer) volumeAnimatorA?.cancel() else volumeAnimatorB?.cancel()
        exoPlayer.volume = 1.0f * duckingFactor * replayGainOf(exoPlayer)
    }
    
    private fun startSleepFade() {
        isFadingForSleep = true
        fadeOut(exoPlayer, 60000L) // 1 minute fade out
    }
    
    private fun cancelSleepFade() {
        isFadingForSleep = false
        if (playerA === exoPlayer) volumeAnimatorA?.cancel() else volumeAnimatorB?.cancel()
        exoPlayer.volume = 1.0f * duckingFactor * replayGainOf(exoPlayer)
    }

    private fun refreshCurrentMediaItemMetadata() {
        if (exoPlayer.currentMediaItem == null) return
            
        // Trigger a fake transition or metadata update
        isUpdatingMetadataInPlace = true
        // ... update session metadata ...
        isUpdatingMetadataInPlace = false
    }

    private var trackingJob: Job? = null
    private fun startTrackingJob() {
        trackingJob?.cancel()
        trackingJob = serviceScope.launch {
            // Player access MUST be on main thread
            val item = withContext(Dispatchers.Main) { exoPlayer.currentMediaItem }
            val duration = withContext(Dispatchers.Main) { exoPlayer.duration }

            // "Now playing" submission for connected scrobbling services
            val scrobbleMeta = item?.mediaMetadata?.let { md ->
                val title = md.title?.toString().orEmpty()
                val artist = md.artist?.toString().orEmpty()
                if (title.isNotBlank() && artist.isNotBlank()) {
                    com.music.myusiq.utils.ScrobbleManager.ScrobbleMeta(
                        title = title,
                        artist = artist,
                        album = md.albumTitle?.toString().orEmpty(),
                        durationMs = if (duration > 0) duration else 0L,
                    )
                } else null
            }
            if (scrobbleMeta != null) {
                withContext(Dispatchers.IO) {
                    com.music.myusiq.utils.ScrobbleManager.submitNowPlaying(applicationContext, scrobbleMeta)
                }
            }

            // A play is counted at half the track or 30 s, whichever comes
            // first. Ten seconds counted a skip as a play and skewed the
            // mixes. The wait uses the real position, so a paused track does
            // not age into a play.
            val currentSong = withContext(Dispatchers.IO) {
                item?.mediaId?.let { musicRepository.getTrackByIdSync(it) }
            }
            if (currentSong != null) {
                val playThresholdMs = if (duration > 0) minOf(30_000L, duration / 2) else 30_000L
                while (trackingJob?.isActive == true) {
                    delay(1_000)
                    val position = withContext(Dispatchers.Main) {
                        if (exoPlayer.isPlaying) exoPlayer.currentPosition else -1L
                    }
                    if (position >= playThresholdMs) {
                        withContext(Dispatchers.IO) {
                            songHistoryDao.insertPlayEvent(SongHistory(
                                songId = currentSong.id,
                                title = currentSong.title,
                                artist = currentSong.artist,
                                durationMs = if (duration > 0) duration else 0L,
                                timestamp = System.currentTimeMillis()
                            ))
                            // Keep the history table small, at most once a day.
                            val now = System.currentTimeMillis()
                            if (now - lastHistoryPrune > 24L * 60 * 60 * 1000) {
                                lastHistoryPrune = now
                                songHistoryDao.pruneBefore(now - 365L * 24 * 60 * 60 * 1000)
                            }
                        }
                        break
                    }
                }
            }

            // Scrobble once the audioscrobbler threshold is met: half the
            // track or 4 minutes, whichever is shorter. Skips/pauses before
            // the threshold leave the loop (cancelled on transition).
            if (scrobbleMeta != null &&
                com.music.myusiq.utils.ScrobbleManager.anyProviderEnabled(applicationContext)
            ) {
                val thresholdMs = if (duration > 0) minOf(240_000L, duration / 2) else 240_000L
                while (trackingJob?.isActive == true) {
                    delay(2_000)
                    val position = withContext(Dispatchers.Main) {
                        if (exoPlayer.isPlaying) exoPlayer.currentPosition else -1L
                    }
                    if (position >= thresholdMs) {
                        withContext(Dispatchers.IO) {
                            com.music.myusiq.utils.ScrobbleManager.submitScrobble(applicationContext, scrobbleMeta)
                        }
                        break
                    }
                }
            }
        }
    }

    private suspend fun loadSavedQueueData(): MediaSession.MediaItemsWithStartPosition? {
        val savedQueuePaths = persistence.getSavedQueuePaths()
        val lastPath = persistence.lastSongPath.firstOrNull()
        val lastPos = persistence.lastPosition.firstOrNull() ?: 0L

        val allSongs = musicRepository.getSongs(filterShortAudio = false)
        if (allSongs.isEmpty()) return null

        val restoredQueue = mutableListOf<MediaItem>()

        if (savedQueuePaths.isNotEmpty()) {
            for (path in savedQueuePaths) {
                val normSaved = PlatformUtils.normalizePath(path)
                var found = allSongs.find { PlatformUtils.normalizePath(it.path) == normSaved }

                if (found == null) {
                    val fileName = File(path).name
                    found = allSongs.find { File(it.path).name == fileName }
                }

                found?.let { restoredQueue.add(it.toMediaItem()) }
            }
        }

        var startIndex = 0
        if (lastPath != null && restoredQueue.isNotEmpty()) {
            val normLast = PlatformUtils.normalizePath(lastPath)
            val idx = restoredQueue.indexOfFirst {
                it.mediaMetadata.extras?.getString("path")?.let { p -> PlatformUtils.normalizePath(p) } == normLast
            }
            if (idx != -1) {
                startIndex = idx
            } else {
                val lastFileName = File(lastPath).name
                val idx2 = restoredQueue.indexOfFirst {
                    it.mediaMetadata.extras?.getString("path")?.let { p -> File(p).name } == lastFileName
                }
                if (idx2 != -1) startIndex = idx2
            }
        }

        // Fallback: If saved queue was empty or unmatched, but we have allSongs
        if (restoredQueue.isEmpty() && allSongs.isNotEmpty()) {
            allSongs.forEach { restoredQueue.add(it.toMediaItem()) }
            if (lastPath != null) {
                val normLast = PlatformUtils.normalizePath(lastPath)
                val idx = restoredQueue.indexOfFirst {
                    it.mediaMetadata.extras?.getString("path")?.let { p -> PlatformUtils.normalizePath(p) } == normLast
                }
                if (idx != -1) {
                    startIndex = idx
                } else {
                    val lastFileName = File(lastPath).name
                    val idx2 = restoredQueue.indexOfFirst {
                        it.mediaMetadata.extras?.getString("path")?.let { p -> File(p).name } == lastFileName
                    }
                    if (idx2 != -1) startIndex = idx2
                }
            }
        }

        // Window large queues to prevent OutOfMemoryError in ExoPlayer & MediaSession
        val maxQueueSize = 1000
        val finalQueue: List<MediaItem>
        val finalStartIndex: Int

        if (restoredQueue.size > maxQueueSize) {
            val halfWindow = maxQueueSize / 2
            val winStart = (startIndex - halfWindow).coerceAtLeast(0)
            val winEnd = (startIndex + halfWindow).coerceAtMost(restoredQueue.size)
            finalQueue = restoredQueue.subList(winStart, winEnd)
            finalStartIndex = startIndex - winStart
        } else {
            finalQueue = restoredQueue
            finalStartIndex = startIndex
        }

        return if (finalQueue.isNotEmpty()) {
            MediaSession.MediaItemsWithStartPosition(finalQueue, finalStartIndex, lastPos)
        } else null
    }

    private fun savePlaybackState() {
        serviceScope.launch(Dispatchers.Main) {
            val song = exoPlayer.currentMediaItem
            val pos = exoPlayer.currentPosition
            val queueCount = exoPlayer.mediaItemCount
            val queuePaths = mutableListOf<String>()
            for (i in 0 until queueCount) {
                val item = exoPlayer.getMediaItemAt(i)
                val path = item.mediaMetadata.extras?.getString("path")
                    ?: item.requestMetadata.mediaUri?.path
                    ?: item.localConfiguration?.uri?.path
                if (!path.isNullOrBlank()) {
                    queuePaths.add(path)
                }
            }

            val currentPath = song?.mediaMetadata?.extras?.getString("path")
                ?: song?.requestMetadata?.mediaUri?.path
                ?: song?.localConfiguration?.uri?.path

            withContext(Dispatchers.IO) {
                if (!currentPath.isNullOrBlank()) {
                    persistence.saveLastSongPath(currentPath)
                    persistence.saveLastPosition(pos)
                }
                if (queuePaths.isNotEmpty()) {
                    persistence.saveCurrentQueue(queuePaths)
                }
            }
        }
    }

    /** Same data as savePlaybackState(), awaited, for onDestroy(). */
    private suspend fun savePlaybackStateNow() {
        val item = withContext(Dispatchers.Main) { exoPlayer.currentMediaItem }
        val pos = withContext(Dispatchers.Main) { exoPlayer.currentPosition.toLong() }
        val count = withContext(Dispatchers.Main) { exoPlayer.mediaItemCount }
        val paths = mutableListOf<String>()
        for (i in 0 until count) {
            val mediaItem = withContext(Dispatchers.Main) { exoPlayer.getMediaItemAt(i) }
            val path = mediaItem.mediaMetadata.extras?.getString("path")
                ?: mediaItem.requestMetadata.mediaUri?.path
                ?: mediaItem.localConfiguration?.uri?.path
            if (!path.isNullOrBlank()) paths.add(path)
        }
        val currentPath = item?.mediaMetadata?.extras?.getString("path")
            ?: item?.requestMetadata?.mediaUri?.path
            ?: item?.localConfiguration?.uri?.path
        if (currentPath.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            persistence.saveLastSongPath(currentPath)
            persistence.saveLastPosition(pos)
            if (paths.isNotEmpty()) persistence.saveCurrentQueue(paths)
        }
    }

    private fun restorePlaybackState() {
        serviceScope.launch {
            val restoredData = loadSavedQueueData()
            if (restoredData != null) {
                withContext(Dispatchers.Main) {
                    if (playerA.mediaItemCount == 0 && playerB.mediaItemCount == 0) {
                        pendingStartPositionMs = restoredData.startPositionMs.coerceAtLeast(0L)
                        playerA.setMediaItems(restoredData.mediaItems, restoredData.startIndex, restoredData.startPositionMs)
                        playerA.playWhenReady = false
                        playerA.prepare()
                        activePlayerReference = WeakReference(playerA)
                        updateLocalEngine(playerA)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (activeInstance?.get() === this) activeInstance = null
        // Save the place before the scope dies, then give focus back.
        try {
            kotlinx.coroutines.runBlocking { withTimeoutOrNull(2_000) { savePlaybackStateNow() } }
        } catch (e: Exception) {
            Log.w("PlaybackService", "Could not save the position on destroy", e)
        }
        abandonAudioFocus()
        positionSaveJob?.cancel()
        serviceScope.cancel()
        trackingJob?.cancel()
        playbackMonitorJob?.cancel()
        playerA.release()
        playerB.release()
        // The effects chain belongs to the service, not to a screen, so it
        // is released here and not only in the ViewModel.
        EqualizerManager.release()
        mediaSession?.release()
        try {
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        } catch (e: Exception) {
            Log.w("PlaybackService", "AudioDeviceCallback not registered or already unregistered", e)
        }
        try {
            unregisterReceiver(bluetoothReceiver)
        } catch (e: Exception) {
            Log.w("PlaybackService", "Bluetooth receiver not registered or already unregistered", e)
        }
        super.onDestroy()
    }

    fun handleWearCommand(path: String, payload: ByteArray? = null) {
        wearSync.handleCommand(path, payload)
    }

    fun syncStateToWearables() {
        wearSync.syncState()
    }

    fun syncPlaylistsToWearables() {
        wearSync.syncPlaylists()
    }

    // Direct controls for other components. Route to the SESSION player so
    // widget/external commands follow CastPlayer while casting.
    fun togglePlayPause() {
        val player = mediaSession?.player ?: exoPlayer
        if (player.isPlaying) {
            player.pause()
        } else {
            if (requestAudioFocus()) {
                player.play()
            }
        }
    }
    
    fun playNextSong() {
        val player = mediaSession?.player ?: exoPlayer
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.prepare()
            if (requestAudioFocus()) {
                player.play()
            }
        }
    }
    
    fun playPreviousSong() {
        val player = mediaSession?.player ?: exoPlayer
        if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
            player.prepare()
            if (requestAudioFocus()) {
                player.play()
            }
        }
    }

    fun handleIntent(action: String?) {
        Log.d("PlaybackService", "handleIntent: $action, hasNext=${exoPlayer.hasNextMediaItem()}, hasPrev=${exoPlayer.hasPreviousMediaItem()}")
        when (action) {
            "TOGGLE_PLAY_PAUSE" -> {
                togglePlayPause()
            }
            "NEXT" -> {
                playNextSong()
            }
            "PREV" -> {
                playPreviousSong()
            }
            "REPEAT" -> {
                val next = when (currentRepeatState) {
                    RepeatState.OFF -> RepeatState.ALL
                    RepeatState.ALL -> RepeatState.ONE
                    else -> RepeatState.OFF
                }
                currentRepeatState = next
            }
            "SHUFFLE" -> {
                val enabled = !exoPlayer.shuffleModeEnabled
                playerA.shuffleModeEnabled = enabled
                playerB.shuffleModeEnabled = enabled
            }
        }
        updateWidgets()
    }

    /** Handles assistants that send a raw service intent instead of going
     *  through the MediaSession (Media3 covers the session path via
     *  onAddMediaItems; this covers the rest). */
    private fun handlePlayFromSearch(intent: Intent?) {
        val extras = intent?.extras ?: return
        val query = extras.getString("query")
            ?: extras.getString(android.app.SearchManager.QUERY).orEmpty()
        val focus = extras.getString(MediaStore.EXTRA_MEDIA_FOCUS)
        if (query.isBlank() && focus.isNullOrBlank()) return
        serviceScope.launch(Dispatchers.IO) {
            try {
                val allSongs = getSongsForAuto()
                val results = performSmartVoiceSearch(
                    query = query,
                    artist = extras.getString(MediaStore.EXTRA_MEDIA_ARTIST),
                    album = extras.getString(MediaStore.EXTRA_MEDIA_ALBUM),
                    title = extras.getString(MediaStore.EXTRA_MEDIA_TITLE),
                    mediaFocus = focus,
                    allSongs = allSongs
                )
                if (results.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        if (requestAudioFocus()) {
                            val items = results.map { it.toMediaItem() }
                            playerA.stop()
                            playerA.clearMediaItems()
                            playerA.setMediaItems(items, 0, 0)
                            updateLocalEngine(playerA)
                            playerA.prepare()
                            playerA.play()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("PlaybackService", "MEDIA_PLAY_FROM_SEARCH failed", e)
            }
        }
    }

    private fun createNotificationChannel() {
        // DEFAULT, not LOW: several phone brands (Xiaomi, HyperOS) leave a LOW
        // importance media notification out of the shade and the lock screen,
        // so no media card appeared even though the session was correct.
        val importance = NotificationManager.IMPORTANCE_DEFAULT
        val channel = NotificationChannel(
            "PLAYBACK_CHANNEL",
            getString(R.string.playback_channel_name),
            importance,
        ).apply {
            description = getString(R.string.playback_channel_description)
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        val notificationManager: NotificationManager =
            getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(channel)
    }
}
