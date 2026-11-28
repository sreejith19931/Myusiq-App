package com.music.myusiq.ui.viewmodels

import android.util.Log
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.music.myusiq.domain.models.Song
import com.music.myusiq.utils.toMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Mood Auto-DJ: keeps a mood playlist's queue flowing. As the player
 * approaches the end of the queue, more tracks from the same mood mix are
 * appended, skipping queued/recently-appended and penalized (repeatedly
 * skipped) tracks. Feedback learning keeps steering which tracks surface
 * over time.
 */
class MoodAutoDjManager(
    private val scope: kotlinx.coroutines.CoroutineScope,
    /** Live mood mix for the armed mood (engine-ranked). */
    private val getMoodMix: suspend (mood: String) -> List<Song>,
    /** Track ids the learning engine penalized (repeatedly skipped). */
    private val penalizedIds: suspend () -> Collection<String>,
    /** Whether the user enabled Auto-DJ in settings. */
    private val isEnabled: () -> Boolean,
) {
    @Volatile private var mood: String? = null
    private val playedIds = LinkedHashSet<String>()
    private val recentAppends = LinkedHashSet<String>()
    private var extendJob: Job? = null

    /** Non-null while Auto-DJ is armed for a mood playlist. */
    val activeMood: String?
        get() = mood

    /** Called on track transitions so Auto-DJ knows what just played and
     *  avoids re-appending it right away (wrap-around reshuffles instead). */
    fun trackPlayed(mediaId: String?) {
        if (mediaId.isNullOrBlank()) return
        synchronized(playedIds) {
            playedIds.add(mediaId)
            while (playedIds.size > 10) {
                val first = playedIds.firstOrNull() ?: break
                playedIds.remove(first)
            }
        }
    }

    /** Arms Auto-DJ for a mood playlist (call AFTER the playback request). */
    fun arm(newMood: String?) {
        mood = newMood
        if (newMood != null) maybeExtend()
    }

    /** Disarms Auto-DJ (a fresh non-mood playback request replaces the queue). */
    fun disarm() {
        mood = null
    }

    fun maybeExtend(controller: MediaController? = null) {
        val controller = controller ?: return
        val currentMood = mood ?: return
        if (!isEnabled()) return
        // Repeat One loops a single track; no extension needed
        if (controller.repeatMode == Player.REPEAT_MODE_ONE) return
        val remaining = controller.mediaItemCount - (controller.currentMediaItemIndex + 1)
        if (remaining > 2) return
        if (extendJob?.isActive == true) return

        extendJob = scope.launch(Dispatchers.Main) {
            try {
                // MediaController must only be touched on the application's
                // main thread; DB/mix work runs off it below.
                val queuedIds = (0 until controller.mediaItemCount)
                    .map { controller.getMediaItemAt(it).mediaId }
                    .toSet()
                val penalized = withContext(Dispatchers.IO) { penalizedIds() }
                val mix = withContext(Dispatchers.IO) { getMoodMix(currentMood) }
                if (mix.isEmpty()) return@launch

                // Items right after the current one are already lined up;
                // duplicating them immediately would play them twice.
                val tailIds = ((controller.currentMediaItemIndex + 1) until controller.mediaItemCount)
                    .take(3)
                    .map { controller.getMediaItemAt(it).mediaId }
                    .toSet()
                val playedRecent = synchronized(playedIds) { playedIds.toSet() }
                val recentAppendIds = synchronized(recentAppends) { recentAppends.toSet() }

                fun candidates(preferNeverQueued: Boolean, excludeAppends: Boolean): List<Song> {
                    val excluded = buildSet {
                        addAll(penalized)
                        addAll(tailIds)
                        addAll(playedRecent)
                        if (excludeAppends) addAll(recentAppendIds)
                    }
                    return mix.filter { song ->
                        val id = song.id.toString()
                        id !in excluded && (!preferNeverQueued || id !in queuedIds)
                    }
                }

                // Prefer tracks not already in the queue; when the mix is
                // already fully queued (e.g. queue restored from a previous
                // session), wrap around: reshuffle everything except what
                // just played and what is about to play.
                val batch = candidates(true, true)
                    .ifEmpty { candidates(false, true) }
                    .ifEmpty { candidates(false, false) }
                    .shuffled().take(10)
                if (batch.isEmpty()) return@launch

                controller.addMediaItems(batch.map { it.toMediaItem() })
                synchronized(recentAppends) {
                    batch.forEach { recentAppends.add(it.id.toString()) }
                    while (recentAppends.size > 60) {
                        val first = recentAppends.firstOrNull() ?: break
                        recentAppends.remove(first)
                    }
                }
                Log.d(TAG, "Auto-DJ appended ${batch.size} tracks for mood $currentMood")
            } catch (t: Throwable) {
                Log.w(TAG, "Auto-DJ extension failed", t)
            }
        }
    }

    private companion object {
        const val TAG = "PlaybackViewModel"
    }
}
