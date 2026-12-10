package com.music.myusiq.data

import com.music.myusiq.data.dao.PlaylistDao
import com.music.myusiq.utils.PathMatch
import com.music.myusiq.data.dao.SongDao
import com.music.myusiq.data.dao.SongHistoryDao
import com.music.myusiq.domain.models.*
import com.music.myusiq.utils.PlatformUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MusicRepository(
    private val songDao: SongDao,
    private val playlistDao: PlaylistDao,
    private val songHistoryDao: SongHistoryDao,
    private val musicScanner: MusicScanner,
) {
    suspend fun getSongs(filterShortAudio: Boolean): List<Song> = withContext(Dispatchers.Default) {
        val rawSongs = musicScanner.scanAllSongs()
        val blacklistedPaths = musicScanner.getBlacklistedFolderPaths().asSequence().map { PlatformUtils.normalizePath(it).lowercase() }.toSet()
        val allowedPaths = musicScanner.getAllowedFolderUris()
        
        val effectiveAllowedPaths = if (allowedPaths.isNotEmpty() && rawSongs.none { raw ->
            val normPathLower = PlatformUtils.normalizePath(raw.path).lowercase()
            allowedPaths.any { PathMatch.isUnder(normPathLower, it) }
        }) {
            emptySet()
        } else {
            allowedPaths
        }
        
        val overrides = songDao.getAllOverrides().associateBy { PlatformUtils.normalizePath(it.path).lowercase() }

        // A whitelist entry is explicit user intent, so a stale/auto-seeded
        // blacklist entry that covers the allowed folder itself (an ancestor
        // directory, e.g. setup's initial "deselect all" seeding) must not
        // veto it. Descendant blacklist entries still apply.
        val effectiveBlacklist = blacklistedPaths.filterNot { bl ->
            // Only blacklist entries that are the allowed folder itself or an
            // ancestor of it are vetoed; descendant entries (subfolders) stay
            // effective so users can still exclude parts of a whitelisted tree.
            effectiveAllowedPaths.any { allowed -> bl == allowed || PathMatch.isUnder(allowed, bl) }
        }.toSet()
        
        // The path is normalised once per song and carried to the row builder,
        // instead of being rebuilt in the filter and again in the map.
        rawSongs.asSequence().mapNotNull { raw ->
            val normPath = PlatformUtils.normalizePath(raw.path)
            val normPathLower = normPath.lowercase()

            // Filter short audio
            if (filterShortAudio && (raw.duration in 1..29999)) return@mapNotNull null

            // Check allowed folders
            val isAllowed = effectiveAllowedPaths.isEmpty() || effectiveAllowedPaths.any { PathMatch.isUnder(normPathLower, it) }
            if (!isAllowed) return@mapNotNull null

            // Check blacklist: substring match so keyword entries from the
            // exclusion chips ("whatsapp audio", "voice recorder", ...) also
            // apply, not just absolute directory paths.
            val parentFolder = normPath.substringBeforeLast('/', "").lowercase()
            if (effectiveBlacklist.any { PathMatch.matchesExclusion(parentFolder, it) }) return@mapNotNull null

            Triple(raw, normPath, normPathLower)
        }.map { (raw, normPath, normPathLower) ->
            val override = overrides[normPathLower]
            
            Song(
                id = raw.id,
                title = override?.title ?: raw.title.ifEmpty { "Unknown Title" },
                artist = override?.artist ?: raw.artist.ifEmpty { "Unknown Artist" },
                path = normPath,
                duration = raw.duration,
                albumId = raw.albumId,
                album = override?.album ?: raw.album.ifEmpty { "Unknown Album" },
                genre = override?.genre ?: raw.genre.ifEmpty { "Unknown Genre" },
                dateAdded = raw.dateAdded,
                size = raw.size
            )
        }.toList()
    }

    suspend fun getFolderItems(): List<FolderItem> = withContext(Dispatchers.Default) {
        // Always scan all raw songs so deselected/blacklisted folders remain visible on the folders page
        val songs = musicScanner.scanAllSongs()
        // Defensive lowercase: the Android scanner already normalizes its
        // blacklist output, but keep this consistent with getSongs() so the
        // repository is correct regardless of the scanner implementation
        // (stored entries keep discovered-path casing, e.g. "Music" vs "music").
        val blacklistedPaths = musicScanner.getBlacklistedFolderPaths()
            .asSequence()
            .map { it.trimEnd('/').lowercase() }
            .toSet()
        val allowedPaths = musicScanner.getAllowedFolderUris()

        val effectiveAllowedPaths = if (allowedPaths.isNotEmpty() && songs.none { song ->
            val normPathLower = PlatformUtils.normalizePath(song.path).lowercase()
            allowedPaths.any { PathMatch.isUnder(normPathLower, it) }
        }) {
            emptySet()
        } else {
            allowedPaths
        }

        val folderMap = mutableMapOf<String, Int>()
        songs.forEach { song ->
            val lastSlash = song.path.lastIndexOf('/')
            val parent = if (lastSlash != -1) song.path.substring(0, lastSlash) else ""
            if (parent.isNotEmpty()) {
                folderMap[parent] = (folderMap[parent] ?: 0) + 1
            }
        }

        val effectiveBlacklist = blacklistedPaths.filterNot { bl ->
            effectiveAllowedPaths.any { allowed -> bl == allowed || PathMatch.isUnder(allowed, bl) }
        }.toSet()

        folderMap.map { (path, count) ->
            val isAllowed = effectiveAllowedPaths.isEmpty() || effectiveAllowedPaths.any { PathMatch.isUnder(path.lowercase(), it.lowercase()) }
            val isBlacklisted = effectiveBlacklist.any { PathMatch.matchesExclusion(path.lowercase(), it) }
            FolderItem(path, count, isAllowed && !isBlacklisted)
        }.sortedBy { it.folderName.lowercase() }
    }

    // DAO delegation methods
    suspend fun getAllOverrides() = songDao.getAllOverrides()
    suspend fun deleteOverride(path: String) = songDao.deleteOverride(path)
    suspend fun upsertOverride(override: SongOverride) = songDao.upsertOverride(override)
    suspend fun getLyricsForPath(path: String) = songDao.getLyricsForPath(path)
    suspend fun upsertLyrics(lyrics: LyricsOverride) = songDao.upsertLyrics(lyrics)
    suspend fun deleteLyrics(path: String) = songDao.deleteLyrics(path)
    suspend fun deleteAllLyrics() = songDao.deleteAllLyricsOverrides()
    suspend fun getAllLyricsOverridesSync() = songDao.getAllLyricsOverridesSync()
    suspend fun updateLyricsPath(oldPath: String, newPath: String) = songDao.updateLyricsPath(oldPath, newPath)
    suspend fun upsertTrack(track: TrackEntity) = playlistDao.insertTrack(track)
    fun getFavoriteTracks() = playlistDao.getFavoriteTracks()

    suspend fun getFavoriteTrackIds(): Set<String> = playlistDao.getFavoriteTrackIds().toSet()
    suspend fun getAllLibraryTracksSync() = playlistDao.getAllLibraryTracksSync()

    fun getAllPlaylists() = playlistDao.getAllPlaylists()
    fun getPlaylistsWithTracks() = playlistDao.getPlaylistsWithTracks()
    suspend fun isTrackFavorite(trackId: String) = playlistDao.isTrackFavorite(trackId)
    suspend fun getTrackByIdSync(trackId: String) = playlistDao.getTrackByIdSync(trackId)
    suspend fun updateFavoriteStatus(trackId: String, isFavorite: Boolean) = playlistDao.updateFavoriteStatus(trackId, isFavorite)
    suspend fun createPlaylist(playlist: Playlist) = playlistDao.createPlaylist(playlist)
    /** Position and insert in one transaction; returns false when the row exists. */
    suspend fun addTrackToPlaylist(crossRef: PlaylistTrackCrossRef): Boolean = playlistDao.addTrackAtEnd(crossRef)
    suspend fun addTracksToPlaylist(refs: List<PlaylistTrackCrossRef>): Int = playlistDao.addTracksAtEnd(refs)
    suspend fun getNextPlaylistPosition(playlistId: Long) = playlistDao.getNextPlaylistPosition(playlistId)
    suspend fun reorderPlaylistTracks(playlistId: Long, trackIds: List<String>) = playlistDao.reorderPlaylistTracks(playlistId, trackIds)
    fun getOrderedPlaylistTracks(playlistId: Long) = playlistDao.getOrderedPlaylistTracks(playlistId)
    /** Deletes the playlist, its rows and its mood profile in one transaction. */
    suspend fun deletePlaylist(playlistId: Long) = playlistDao.deletePlaylistCompletely(playlistId)
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String) = playlistDao.removeTrackFromPlaylist(playlistId, trackId)
    suspend fun removeTrackFromAllPlaylists(trackId: String) = playlistDao.removeTrackFromAllPlaylists(trackId)
    suspend fun deleteLibraryTrack(trackId: String) = playlistDao.deleteLibraryTrack(trackId)
    fun getPlaylistWithTracks(playlistId: Long) = playlistDao.getPlaylistWithTracks(playlistId)
    suspend fun getAllPlaylistsWithTracksSync() = playlistDao.getAllPlaylistsWithTracksSync()

    suspend fun getLastPlayedTimestamps() = songHistoryDao.getLastPlayedTimestamps()
    suspend fun getAllPlayCounts() = songHistoryDao.getAllPlayCounts()
    suspend fun getTopArtists(limit: Int): List<TopArtist> = songHistoryDao.getTopArtists(limit)
    suspend fun clearHistory() = songHistoryDao.deleteAllHistory()

    suspend fun getRecentSongsByTimeRange(startHour: Int, endHour: Int, limit: Int = 20): List<String> {
        val s = startHour.toString().padStart(2, '0')
        val e = endHour.toString().padStart(2, '0')
        val since = PlatformUtils.getCurrentTimeMillis() - HISTORY_WINDOW_MS
        return songHistoryDao.getSongIdsByTimeRange(since, s, e, limit).map { it.songId }
    }

    /** Removes play history older than [retentionMs]. */
    suspend fun prunePlayHistory(retentionMs: Long = HISTORY_RETENTION_MS): Int {
        val cutoff = PlatformUtils.getCurrentTimeMillis() - retentionMs
        return songHistoryDao.pruneBefore(cutoff)
    }

    private companion object {
        /** Time-of-day mixes look at the last 90 days of plays. */
        const val HISTORY_WINDOW_MS = 90L * 24 * 60 * 60 * 1000
        /** Play history is kept for 12 months. */
        const val HISTORY_RETENTION_MS = 365L * 24 * 60 * 60 * 1000
    }

    // Folder management
    fun toggleFolderBlacklist(path: String, isIncluded: Boolean) = musicScanner.toggleFolderBlacklist(path, isIncluded)
    fun getAllowedFolderUris() = musicScanner.getAllowedFolderUris()
    fun addAllowedFolderUri(path: String) = musicScanner.addAllowedFolderUri(path)
    fun isPathInAllowedFolders(path: String, allowedUris: Set<String>): Boolean {
        if (allowedUris.isEmpty()) return true
        val normalizedPath = PlatformUtils.normalizePath(path).lowercase()
        return allowedUris.any { PathMatch.isUnder(normalizedPath, it) }
    }
}
