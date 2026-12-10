package com.music.myusiq.service

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import com.music.myusiq.utils.PlatformUtils

val Context.playbackDataStore: DataStore<Preferences> by preferencesDataStore(name = "player_prefs_v4")

/**
 * Encodes the saved queue as a small JSON array of strings, and reads the old
 * "a|b|c" form left by 1.8.x builds. A file name can contain a pipe, so the
 * old form split real paths in two (fix list item 14). Pure Kotlin, so a plain
 * JVM test covers it.
 */
object QueueCodec {

    fun encode(paths: List<String>): String = buildString {
        append('[')
        paths.forEachIndexed { index, path ->
            if (index > 0) append(',')
            append('"')
            path.forEach { ch ->
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    else -> append(ch)
                }
            }
            append('"')
        }
        append(']')
    }

    fun decode(raw: String): List<String> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        if (!text.startsWith("[")) {
            // The old form.
            return text.split("|").filter { it.isNotEmpty() }
        }
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var inString = false
        var escaped = false
        for (ch in text) {
            when {
                escaped -> {
                    current.append(ch)
                    escaped = false
                }
                ch == '\\' && inString -> escaped = true
                ch == '"' -> {
                    if (inString) {
                        out.add(current.toString())
                        current.setLength(0)
                    }
                    inString = !inString
                }
                inString -> current.append(ch)
            }
        }
        return out.filter { it.isNotEmpty() }
    }
}

class PlaybackPersistence(private val context: Context) {

    companion object {
        val KEY_LAST_SONG_PATH = stringPreferencesKey("last_song_path_v4")
        val KEY_LAST_POSITION = longPreferencesKey("last_position_v4")
        val KEY_SAVED_QUEUE_PATHS = stringPreferencesKey("saved_queue_paths_v4")
    }

    suspend fun saveLastSongPath(songPath: String) {
        val normalizedPath = PlatformUtils.normalizePath(songPath)
        context.playbackDataStore.edit { preferences ->
            preferences[KEY_LAST_SONG_PATH] = normalizedPath
        }
    }

    suspend fun saveLastPosition(position: Long) {
        if (position < 0) return
        context.playbackDataStore.edit { preferences ->
            preferences[KEY_LAST_POSITION] = position
        }
    }

    val lastSongPath: Flow<String?> = context.playbackDataStore.data.map { preferences ->
        preferences[KEY_LAST_SONG_PATH]
    }

    val lastPosition: Flow<Long> = context.playbackDataStore.data.map { preferences ->
        preferences[KEY_LAST_POSITION] ?: 0L
    }

    /**
     * The queue is stored as a JSON array. A file name can contain a pipe, so
     * the old "a|b|c" form split real paths in two.
     */
    suspend fun saveCurrentQueue(queuePaths: List<String>) {
        val normalizedPaths = queuePaths.map { PlatformUtils.normalizePath(it) }
        val encoded = QueueCodec.encode(normalizedPaths)
        context.playbackDataStore.edit { preferences ->
            preferences[KEY_SAVED_QUEUE_PATHS] = encoded
        }
    }

    suspend fun getSavedQueuePaths(): List<String> {
        val prefs = context.playbackDataStore.data.firstOrNull() ?: return emptyList()
        val raw = prefs[KEY_SAVED_QUEUE_PATHS] ?: return emptyList()
        if (raw.isEmpty()) return emptyList()
        return QueueCodec.decode(raw)
    }


}
