package com.music.myusiq.utils.backup

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** This text is not a Myusiq backup file. */
class NotABackupException(message: String) : Exception(message)

/** Reads and writes the JSON body of a backup file. Nothing here needs Android. */
object BackupCodec {

    private val gson: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    fun encode(payload: BackupPayload): String = gson.toJson(payload)

    /** @throws NotABackupException when the text is not a backup file. */
    fun decode(text: String): BackupPayload {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) throw NotABackupException("Not a JSON object")

        val root: JsonObject = try {
            JsonParser.parseString(trimmed).asJsonObject
        } catch (e: Exception) {
            throw NotABackupException("Bad JSON: ${e.message}")
        }

        val format = root.get("format")?.takeIf { !it.isJsonNull }?.asString
        if (format != null && format != BackupPayload.FORMAT_NAME) {
            throw NotABackupException("Unknown backup format: $format")
        }
        if (format == null && !looksLikeLegacyBackup(root)) {
            throw NotABackupException("No backup data in file")
        }

        // Legacy files hold playlist tracks as bare strings. Take that key out
        // of the body the object pass reads, and rebuild it from the raw tree.
        val body = if (format == null) {
            val copy = root.deepCopy()
            copy.remove("playlists")
            copy.toString()
        } else {
            trimmed
        }

        val payload = try {
            gson.fromJson(body, BackupPayload::class.java)
        } catch (e: Exception) {
            throw NotABackupException("Bad backup body: ${e.message}")
        } ?: throw NotABackupException("Empty backup body")

        if (format == null) {
            payload.formatVersion = BackupPayload.LEGACY_FORMAT_VERSION
            applyLegacyShape(root, payload)
        }
        return payload
    }

    /**
     * 1.8.2 and older wrote a different shape: favorites under `library_tracks`
     * and playlist tracks as a plain list of ids in playlist order. Convert it
     * so old backups still restore.
     */
    private fun applyLegacyShape(root: JsonObject, payload: BackupPayload) {
        if (payload.tracks == null) {
            val favorites = root.getAsJsonArray("library_tracks") ?: null
            if (favorites != null) {
                payload.tracks = favorites.mapNotNull { element ->
                    val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    BackupTrack(
                        id = item.stringOrNull("id"),
                        title = item.stringOrNull("title"),
                        artist = item.stringOrNull("artist"),
                        isFavorite = item.get("isFavorite")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                    )
                }
            }
        }

        val rawPlaylists = root.getAsJsonArray("playlists") ?: return
        payload.playlists = rawPlaylists.mapNotNull { element ->
            val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val name = item.stringOrNull("name") ?: return@mapNotNull null
            val tracks = item.getAsJsonArray("tracks")?.mapIndexedNotNull { index, track ->
                val id = if (track.isJsonPrimitive) track.asString else null
                id?.let { BackupPlaylistTrack(trackId = it, position = index) }
            }
            BackupPlaylist(
                name = name,
                createdAt = item.get("createdAt")?.takeIf { !it.isJsonNull }?.asLong ?: 0L,
                tracks = tracks ?: emptyList(),
            )
        }
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull }?.asString


    private fun looksLikeLegacyBackup(root: JsonObject): Boolean =
        LEGACY_KEYS.any { root.has(it) }

    private val LEGACY_KEYS = listOf(
        "playlists",
        "library_tracks",
        "history",
        "overrides",
        "lyrics",
    )
}
