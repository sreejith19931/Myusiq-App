package com.music.myusiq.service

import android.content.Context
import android.media.AudioManager
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Player
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.music.myusiq.DatabaseProvider
import com.music.myusiq.utils.ArtworkUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Wear OS bridge: pushes the current playback state (track, queue, artwork)
 * and the playlist list to paired wearables, and interprets the commands the
 * wearable app sends back. Playback actions are delegated to [Bridge] so the
 * service keeps its focus/audio-focus rules in one place.
 */
class WearSyncDelegate(
    private val context: Context,
    private val scope: CoroutineScope,
    private val bridge: Bridge,
) {
    interface Bridge {
        fun player(): Player
        fun playOrPause()
        fun next()
        fun prev()
        fun playIndex(index: Int)
    }

    fun handleCommand(path: String, payload: ByteArray? = null) {
        scope.launch(Dispatchers.Main) {
            when (path) {
                "/myusiq/play_pause", "/play_pause" -> bridge.playOrPause()
                "/myusiq/next", "/next" -> bridge.next()
                "/myusiq/prev", "/prev" -> bridge.prev()
                "/myusiq/vol_up", "/vol_up" -> context.getSystemService(AudioManager::class.java)?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI
                )
                "/myusiq/vol_down", "/vol_down" -> context.getSystemService(AudioManager::class.java)?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI
                )
                "/myusiq/play_index", "/play_index" -> {
                    payload?.let { bytes ->
                        String(bytes).toIntOrNull()?.let { bridge.playIndex(it) }
                    }
                }
                "/myusiq/request_sync", "/request_sync" -> syncState()
            }
            syncState()
        }
    }

    fun syncState() {
        scope.launch(Dispatchers.IO) {
            try {
                val player = withContext(Dispatchers.Main) { bridge.player() }
                val isPlaying = withContext(Dispatchers.Main) {
                    (player.isPlaying || player.playWhenReady) &&
                        player.playbackState != Player.STATE_ENDED &&
                        player.playbackState != Player.STATE_IDLE
                }
                val currentItem = withContext(Dispatchers.Main) { player.currentMediaItem }
                val metadata = currentItem?.mediaMetadata
                val title = metadata?.title?.toString() ?: "No Track Playing"
                val artist = metadata?.artist?.toString() ?: "Myusiq"

                val queueCount = withContext(Dispatchers.Main) { player.mediaItemCount }
                val currentIndex = withContext(Dispatchers.Main) { player.currentMediaItemIndex }
                val positionMs = withContext(Dispatchers.Main) { player.currentPosition }
                val rawDuration = withContext(Dispatchers.Main) { player.duration }
                val durationMs = if (rawDuration == C.TIME_UNSET) 0L else rawDuration.coerceAtLeast(0L)
                val queueTitles = mutableListOf<String>()
                val queueArtists = mutableListOf<String>()
                withContext(Dispatchers.Main) {
                    for (i in 0 until queueCount) {
                        val item = player.getMediaItemAt(i)
                        queueTitles.add(item.mediaMetadata.title?.toString() ?: "Track $i")
                        queueArtists.add(item.mediaMetadata.artist?.toString() ?: "Unknown")
                    }
                }

                val artworkData = metadata?.artworkData
                val artworkUri = metadata?.artworkUri

                var artBytes: ByteArray? = if (artworkData != null && artworkData.isNotEmpty()) {
                    artworkData
                } else if (artworkUri != null) {
                    try {
                        context.contentResolver.openInputStream(artworkUri)?.use { stream ->
                            stream.readBytes()
                        }
                    } catch (e: Exception) {
                        Log.e("PlaybackService", "Error reading artwork uri for wear", e)
                        null
                    }
                } else {
                    null
                }

                if (artBytes == null && currentItem != null) {
                    val extras = metadata?.extras
                    val songId = extras?.getLong("id") ?: -1L
                    val songPath = extras?.getString("path") ?: ""
                    if (songId != -1L || songPath.isNotEmpty()) {
                        val artFile = ArtworkUtils.getArtworkFile(context, songId, songPath)
                        if (artFile != null && artFile.exists()) {
                            try {
                                artBytes = artFile.readBytes()
                            } catch (e: Exception) {
                                Log.e("PlaybackService", "Error reading artwork file for wear", e)
                            }
                        }
                    }
                }

                val putDataMapReq = PutDataMapRequest.create("/myusiq/state").apply {
                    dataMap.putBoolean("isPlaying", isPlaying)
                    dataMap.putString("title", title)
                    dataMap.putString("artist", artist)
                    dataMap.putLong("timestamp", System.currentTimeMillis())
                    dataMap.putStringArrayList("queueTitles", ArrayList(queueTitles))
                    dataMap.putStringArrayList("queueArtists", ArrayList(queueArtists))
                    // Watch-side progress + active queue highlight (interpolated locally,
                    // anchored to the watch's own clock at event receipt).
                    dataMap.putInt("currentIndex", currentIndex)
                    dataMap.putLong("position", positionMs)
                    dataMap.putLong("duration", durationMs)
                    if (artBytes != null && artBytes.isNotEmpty()) {
                        dataMap.putAsset("artwork", Asset.createFromBytes(artBytes))
                    }
                }
                val request = putDataMapReq.asPutDataRequest().setUrgent()
                Wearable.getDataClient(context).putDataItem(request)
            } catch (e: Exception) {
                Log.e("PlaybackService", "Error syncing state to wearables", e)
            }
        }
    }

    fun syncPlaylists() {
        scope.launch(Dispatchers.IO) {
            try {
                val db = DatabaseProvider.getDatabase(context)
                val playlists = db.playlistDao().getAllPlaylistsWithTracksSync()
                val playlistNames = ArrayList<String>()
                val playlistSizes = ArrayList<Int>()
                playlists.forEach { pwt ->
                    playlistNames.add(pwt.playlist.name)
                    playlistSizes.add(pwt.tracks.size)
                }

                val putDataMapReq = PutDataMapRequest.create("/myusiq/playlists_sync").apply {
                    dataMap.putStringArrayList("playlistNames", playlistNames)
                    dataMap.putIntegerArrayList("playlistSizes", playlistSizes)
                    dataMap.putLong("timestamp", System.currentTimeMillis())
                }
                val request = putDataMapReq.asPutDataRequest().setUrgent()
                Wearable.getDataClient(context).putDataItem(request)
            } catch (e: Exception) {
                Log.e("PlaybackService", "Error syncing playlists to wearables", e)
            }
        }
    }
}
