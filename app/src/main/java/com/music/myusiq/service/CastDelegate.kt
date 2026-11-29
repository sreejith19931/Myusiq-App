package com.music.myusiq.service

import android.content.Context
import android.util.Log
import androidx.media3.cast.CastPlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.Player
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastState
import com.google.android.gms.cast.framework.CastStateListener
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns every Cast concern: obtaining the CastContext, tracking the session
 * state, copying the queue to/from the remote device and swapping the media
 * session's backing player. The service only checks [isCasting] before
 * touching the session's local engine and calls [setup] once during onCreate.
 */
@UnstableApi
class CastDelegate(
    private val context: Context,
    private val scope: CoroutineScope,
    /** The service's currently-active local engine (dual crossfade player). */
    private val engineProvider: () -> Player,
    /** Sets the player that backs the media session (mediaSession?.player = it). */
    private val sessionPlayerSetter: (Player) -> Unit,
) {
    var castPlayer: CastPlayer? = null
        private set
    var isCasting: Boolean = false
        private set

    fun setup() {
        try {
            val castContext = CastContext.getSharedInstance(context, Executor { it.run() }).result
            castPlayer = CastPlayer.Builder(context).build()
            castContext.addCastStateListener(CastStateListener { state ->
                if (state == CastState.CONNECTED) {
                    isCasting = true
                    scope.launch(Dispatchers.Main) { transferPlaybackToCast() }
                } else if (state == CastState.NOT_CONNECTED && isCasting) {
                    isCasting = false
                    scope.launch(Dispatchers.Main) { restorePlaybackFromCast() }
                }
            })
        } catch (e: Exception) {
            Log.w("PlaybackService", "Cast unavailable (no Play services?): ${e.message}")
            castPlayer = null
            isCasting = false
        }
    }

    /** Copies the current queue onto the Cast device and backs the session with it. */
    suspend fun transferPlaybackToCast() = withContext(Dispatchers.Main) {
        val remote = castPlayer ?: return@withContext
        val local = engineProvider()
        try {
            val items = (0 until local.mediaItemCount).map { local.getMediaItemAt(it) }
            if (items.isEmpty()) return@withContext
            val index = local.currentMediaItemIndex
            val position = local.currentPosition.coerceAtLeast(0L)
            val wasPlaying = local.isPlaying
            local.pause()
            remote.setMediaItems(items, index, position)
            remote.repeatMode = local.repeatMode
            remote.shuffleModeEnabled = local.shuffleModeEnabled
            remote.prepare()
            remote.playWhenReady = wasPlaying
            if (wasPlaying) remote.play()
            sessionPlayerSetter(remote)
        } catch (t: Throwable) {
            Log.w("PlaybackService", "Cast transfer failed", t)
        }
    }

    /** Pulls the (possibly changed) queue back from the Cast device. */
    suspend fun restorePlaybackFromCast() = withContext(Dispatchers.Main) {
        val remote = castPlayer ?: return@withContext
        val local = engineProvider()
        try {
            val items = (0 until remote.mediaItemCount).map { remote.getMediaItemAt(it) }
            if (items.isNotEmpty()) {
                val index = remote.currentMediaItemIndex
                val position = remote.currentPosition.coerceAtLeast(0L)
                val wasPlaying = remote.playWhenReady
                local.setMediaItems(items, index, position)
                local.playWhenReady = wasPlaying
                local.prepare()
            }
            sessionPlayerSetter(local)
        } catch (t: Throwable) {
            Log.w("PlaybackService", "Cast restore failed", t)
        }
    }

}
