package com.music.myusiq.utils

import android.content.Context
import android.content.SharedPreferences
import com.music.myusiq.DatabaseProvider
import com.music.myusiq.domain.models.Playlist
import com.music.myusiq.domain.models.PlaylistTrackCrossRef
import com.music.myusiq.utils.backup.BackupCodec
import com.music.myusiq.utils.backup.BackupCrypto
import com.music.myusiq.utils.backup.BackupMapper
import com.music.myusiq.utils.backup.BackupPayload
import com.music.myusiq.utils.backup.BackupPlaylist
import com.music.myusiq.utils.backup.BackupPlaylistTrack
import com.music.myusiq.utils.backup.BackupPref
import com.music.myusiq.utils.backup.NotABackupException
import com.music.myusiq.utils.backup.WrongPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

/**
 * Reads and writes Myusiq backup files.
 *
 * A backup holds every piece of user data the app keeps: playlists and their
 * manual order, favorites, play history, tag edits, custom lyrics, smart
 * playlists, mood profiles and the app preferences (EQ, playback, folders).
 */
object BackupManager {

    /** REPLACE clears the current user data first; MERGE adds to it. */
    enum class RestoreMode { REPLACE, MERGE }

    sealed interface RestoreResult {
        data class Success(
            val playlists: Int,
            val favorites: Int,
            val historyEntries: Int,
            val mode: RestoreMode,
        ) : RestoreResult

        /** The file is encrypted and no password was given. */
        data object PasswordRequired : RestoreResult

        /** The password did not open the file. */
        data object WrongPassword : RestoreResult

        /** The file is not a Myusiq backup. */
        data object NotABackup : RestoreResult

        data class Failed(val message: String) : RestoreResult
    }

    private const val PREFS_APP = "app_prefs"
    private const val PREFS_FOLDERS = "music_player_folders"
    private const val STRING_SET_SEPARATOR = "\n"

    // ---------------------------------------------------------------- export

    suspend fun exportBackup(
        context: Context,
        outputStream: OutputStream,
        password: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val json = BackupCodec.encode(collect(context.applicationContext))
            val bytes = json.toByteArray(Charsets.UTF_8)
            val body = if (password.isNullOrEmpty()) bytes else BackupCrypto.encrypt(bytes, password)
            outputStream.use { it.write(body) }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private suspend fun collect(context: Context): BackupPayload {
        val db = DatabaseProvider.getDatabase(context)
        val playlistDao = db.playlistDao()

        val crossRefs = playlistDao.getAllCrossRefsSync().groupBy { it.playlistId }
        val playlists = playlistDao.getAllPlaylistsWithTracksSync().map { pwt ->
            BackupPlaylist(
                name = pwt.playlist.name,
                createdAt = pwt.playlist.createdAt,
                tracks = crossRefs[pwt.playlist.id]
                    .orEmpty()
                    .sortedBy { it.position }
                    .map { BackupPlaylistTrack(trackId = it.trackId, position = it.position) },
            )
        }

        return BackupPayload(
            formatVersion = BackupPayload.FORMAT_VERSION,
            appVersion = appVersion(context),
            createdAt = System.currentTimeMillis(),
            playlists = playlists,
            tracks = playlistDao.getFavoriteTracksSync().map(BackupMapper::track),
            history = db.songHistoryDao().getAllHistorySync().map(BackupMapper::history),
            overrides = db.songDao().getAllOverrides().map(BackupMapper::override),
            lyrics = db.songDao().getAllLyricsOverridesSync().map(BackupMapper::lyrics),
            smartPlaylists = db.customSmartPlaylistDao().getAllSync().map(BackupMapper::smartPlaylist),
            moodProfiles = db.moodDao().getAllMoodProfiles().map(BackupMapper::moodProfile),
            playlistProfiles = db.moodDao().getAllPlaylistProfiles().map(BackupMapper::playlistProfile),
            prefs = readPrefs(context, PREFS_APP),
            folders = readPrefs(context, PREFS_FOLDERS),
        )
    }

    // --------------------------------------------------------------- restore

    suspend fun restoreBackup(
        context: Context,
        inputStream: InputStream,
        password: String? = null,
        mode: RestoreMode = RestoreMode.REPLACE,
    ): RestoreResult = withContext(Dispatchers.IO) {
        try {
            val bytes = inputStream.use { it.readBytes() }
            if (bytes.isEmpty()) return@withContext RestoreResult.NotABackup

            val text = readText(bytes, password) ?: return@withContext when {
                BackupCrypto.isEncrypted(bytes) -> RestoreResult.PasswordRequired
                else -> RestoreResult.NotABackup
            }

            val payload = BackupCodec.decode(text)
            apply(context.applicationContext, payload, mode)
        } catch (e: WrongPasswordException) {
            RestoreResult.WrongPassword
        } catch (e: NotABackupException) {
            RestoreResult.NotABackup
        } catch (e: Exception) {
            e.printStackTrace()
            RestoreResult.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Returns the JSON body as text, or null when a password must be given. */
    private fun readText(bytes: ByteArray, password: String?): String? {
        val hasPassword = !password.isNullOrEmpty()
        if (BackupCrypto.isEncrypted(bytes)) {
            if (!hasPassword) return null
            return String(BackupCrypto.decrypt(bytes, password!!), Charsets.UTF_8)
        }
        if (!hasPassword) return String(bytes, Charsets.UTF_8)

        // A password was given but the file has no tag: either an encrypted
        // file from 1.8.2 or older, or a plain file.
        return try {
            String(BackupCrypto.decryptLegacy(bytes, password!!), Charsets.UTF_8)
        } catch (e: WrongPasswordException) {
            String(bytes, Charsets.UTF_8)
        }
    }

    private suspend fun apply(
        context: Context,
        payload: BackupPayload,
        mode: RestoreMode,
    ): RestoreResult {
        val db = DatabaseProvider.getDatabase(context)
        val playlistDao = db.playlistDao()
        val songDao = db.songDao()
        val historyDao = db.songHistoryDao()
        val smartDao = db.customSmartPlaylistDao()
        val moodDao = db.moodDao()

        val favorites = payload.tracks.orEmpty().mapNotNull(BackupMapper::track)
        val history = payload.history.orEmpty().mapNotNull(BackupMapper::history)
        val overrides = payload.overrides.orEmpty().mapNotNull(BackupMapper::override)
        val lyrics = payload.lyrics.orEmpty().mapNotNull(BackupMapper::lyrics)
        val smart = payload.smartPlaylists.orEmpty().mapNotNull(BackupMapper::smartPlaylist)

        var playlistCount = 0

        if (mode == RestoreMode.REPLACE) {
            playlistDao.deleteAllCrossRefs()
            playlistDao.deleteAllPlaylists()
            playlistDao.clearAllFavorites()
            historyDao.deleteAllHistory()
            songDao.deleteAllOverrides()
            songDao.deleteAllLyricsOverrides()
            smartDao.deleteAll()
            moodDao.clearMoodProfiles()
            moodDao.clearPlaylistProfiles()
        } else {
            smart.forEach { entry ->
                val existing = smartDao.getAllSync().any { it.name.equals(entry.name, ignoreCase = true) }
                if (existing) return@forEach
                smartDao.insert(entry.copy(id = 0))
            }
        }

        if (favorites.isNotEmpty()) playlistDao.insertLibraryTracks(favorites)

        // Only the favorite flag matters here; a scan owns the other columns.
        payload.tracks.orEmpty().filter { it.isFavorite }.forEach { track ->
            track.id?.let { playlistDao.updateFavoriteStatus(it, true) }
        }

        if (history.isNotEmpty()) {
            historyDao.insertHistory(history.map { it.copy(id = 0) })
        }
        if (overrides.isNotEmpty()) songDao.insertSongOverrides(overrides)
        if (lyrics.isNotEmpty()) songDao.insertLyricsOverrides(lyrics)

        if (mode == RestoreMode.REPLACE) {
            if (smart.isNotEmpty()) smart.forEach { smartDao.insert(it.copy(id = 0)) }
            payload.moodProfiles.orEmpty().mapNotNull(BackupMapper::moodProfile)
                .forEach { moodDao.upsertMoodProfile(it) }
            payload.playlistProfiles.orEmpty().mapNotNull(BackupMapper::playlistProfile)
                .forEach { moodDao.upsertPlaylistProfile(it) }
        }

        payload.playlists.orEmpty().forEach { entry ->
            val name = entry.name?.takeIf { it.isNotBlank() } ?: return@forEach
            val newId = playlistDao.createPlaylist(
                Playlist(id = 0, name = name, createdAt = entry.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis()),
            )
            val refs = entry.tracks.orEmpty().mapNotNull { track ->
                val id = track.trackId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                PlaylistTrackCrossRef(playlistId = newId, trackId = id, position = track.position)
            }
            if (refs.isNotEmpty()) playlistDao.insertPlaylistTrackCrossRefs(refs)
            playlistCount++
        }

        if (mode == RestoreMode.REPLACE) {
            applyPrefs(context, PREFS_APP, payload.prefs.orEmpty())
            applyPrefs(context, PREFS_FOLDERS, payload.folders.orEmpty())
        }

        return RestoreResult.Success(
            playlists = playlistCount,
            favorites = payload.tracks.orEmpty().count { it.isFavorite },
            historyEntries = history.size,
            mode = mode,
        )
    }

    // ----------------------------------------------------------------- prefs

    private fun readPrefs(context: Context, name: String): List<BackupPref> {
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        return prefs.all.mapNotNull { (key, value) ->
            when (value) {
                is Boolean -> BackupPref(key, BackupPref.TYPE_BOOLEAN, value.toString())
                is Int -> BackupPref(key, BackupPref.TYPE_INT, value.toString())
                is Long -> BackupPref(key, BackupPref.TYPE_LONG, value.toString())
                is Float -> BackupPref(key, BackupPref.TYPE_FLOAT, value.toString())
                is String -> BackupPref(key, BackupPref.TYPE_STRING, value)
                is Set<*> -> BackupPref(
                    key,
                    BackupPref.TYPE_STRING_SET,
                    value.filterIsInstance<String>().joinToString(STRING_SET_SEPARATOR),
                )
                else -> null
            }
        }
    }

    private fun applyPrefs(context: Context, name: String, entries: List<BackupPref>) {
        if (entries.isEmpty()) return
        val prefs: SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        entries.forEach { entry ->
            val key = entry.key?.takeIf { it.isNotBlank() } ?: return@forEach
            val value = entry.value ?: return@forEach
            try {
                when (entry.type) {
                    BackupPref.TYPE_BOOLEAN -> editor.putBoolean(key, value.toBooleanStrictOrNull() ?: return@forEach)
                    BackupPref.TYPE_INT -> editor.putInt(key, value.toIntOrNull() ?: return@forEach)
                    BackupPref.TYPE_LONG -> editor.putLong(key, value.toLongOrNull() ?: return@forEach)
                    BackupPref.TYPE_FLOAT -> editor.putFloat(key, value.toFloatOrNull() ?: return@forEach)
                    BackupPref.TYPE_STRING -> editor.putString(key, value)
                    BackupPref.TYPE_STRING_SET -> editor.putStringSet(
                        key,
                        value.split(STRING_SET_SEPARATOR).filter { it.isNotEmpty() }.toSet(),
                    )
                    else -> Unit
                }
            } catch (e: Exception) {
                // A key that changed type must not stop the rest of the restore.
                e.printStackTrace()
            }
        }
        editor.apply()
    }

    private fun appVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }
}
