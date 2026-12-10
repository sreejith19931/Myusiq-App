package com.music.myusiq.data.dao

import androidx.room.*
import com.music.myusiq.domain.models.Playlist
import com.music.myusiq.domain.models.PlaylistTrackCrossRef
import com.music.myusiq.domain.models.PlaylistWithTracks
import com.music.myusiq.domain.models.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM library_tracks WHERE isFavorite = 1")
    fun getFavoriteTracks(): Flow<List<TrackEntity>>

    @Query("SELECT id FROM library_tracks WHERE isFavorite = 1")
    suspend fun getFavoriteTrackIds(): List<String>
    @Query("UPDATE library_tracks SET isFavorite = :isFav WHERE id = :trackId")
    suspend fun updateFavoriteStatus(trackId: String, isFav: Boolean)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrack(track: TrackEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM library_tracks WHERE id = :trackId AND isFavorite = 1)")
    suspend fun isTrackFavorite(trackId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun createPlaylist(playlist: Playlist): Long
    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTrackToPlaylist(crossRef: PlaylistTrackCrossRef)

    @Query("SELECT * FROM playlist_track_cross_ref WHERE playlistId = :playlistId AND trackId = :trackId LIMIT 1")
    suspend fun getCrossRef(playlistId: Long, trackId: String): PlaylistTrackCrossRef?

    /**
     * Reads the next position and inserts as one transaction. Two adds at the
     * same time can no longer take the same position and scramble the order.
     */
    @Transaction
    suspend fun addTrackAtEnd(crossRef: PlaylistTrackCrossRef): Boolean {
        if (getCrossRef(crossRef.playlistId, crossRef.trackId) != null) return false
        val position = getNextPlaylistPosition(crossRef.playlistId)
        addTrackToPlaylist(crossRef.copy(position = position))
        return true
    }

    /** Bulk form of [addTrackAtEnd]: one transaction, one position range. */
    @Transaction
    suspend fun addTracksAtEnd(refs: List<PlaylistTrackCrossRef>): Int {
        if (refs.isEmpty()) return 0
        var position = getNextPlaylistPosition(refs.first().playlistId)
        var added = 0
        for (ref in refs) {
            if (getCrossRef(ref.playlistId, ref.trackId) != null) continue
            addTrackToPlaylist(ref.copy(position = position))
            position++
            added++
        }
        return added
    }

    @Query("DELETE FROM playlist_track_cross_ref WHERE playlistId = :playlistId")
    suspend fun deletePlaylistCrossRefs(playlistId: Long)

    /** The mood profile for a playlist is stored under "playlist:<id>". */
    @Query("DELETE FROM playlist_profiles WHERE profileKey = 'playlist:' || :playlistId OR profileKey = CAST(:playlistId AS TEXT)")
    suspend fun deletePlaylistMoodProfile(playlistId: Long)

    /** Removes the playlist, its rows and its mood profile together. */
    @Transaction
    suspend fun deletePlaylistCompletely(playlistId: Long) {
        deletePlaylistCrossRefs(playlistId)
        deletePlaylistMoodProfile(playlistId)
        deletePlaylist(playlistId)
    }

    /** Playlist tracks in their manual order (drag-reorder aware). */
    @Query("SELECT t.* FROM library_tracks t INNER JOIN playlist_track_cross_ref r ON t.id = r.trackId WHERE r.playlistId = :playlistId ORDER BY r.position")
    fun getOrderedPlaylistTracks(playlistId: Long): Flow<List<TrackEntity>>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_track_cross_ref WHERE playlistId = :playlistId")
    suspend fun getNextPlaylistPosition(playlistId: Long): Int

    @Query("UPDATE playlist_track_cross_ref SET position = :position WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun setPlaylistTrackPosition(playlistId: Long, trackId: String, position: Int)

    /** Persists a full manual ordering (indices become positions). */
    @Transaction
    suspend fun reorderPlaylistTracks(playlistId: Long, trackIds: List<String>) {
        trackIds.forEachIndexed { index, trackId ->
            setPlaylistTrackPosition(playlistId, trackId, index)
        }
    }
    @Query("DELETE FROM playlist_track_cross_ref WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String)
    @Query("DELETE FROM playlist_track_cross_ref WHERE trackId = :trackId")
    suspend fun removeTrackFromAllPlaylists(trackId: String)
    @Query("DELETE FROM library_tracks WHERE id = :trackId")
    suspend fun deleteLibraryTrack(trackId: String)
    @Query("SELECT * FROM playlists ORDER BY name ASC")
    fun getAllPlaylists(): Flow<List<Playlist>>

    @Transaction
    @Query("SELECT * FROM playlists")
    fun getPlaylistsWithTracks(): Flow<List<PlaylistWithTracks>>

    @Query("SELECT * FROM library_tracks WHERE id = :trackId")
    suspend fun getTrackByIdSync(trackId: String): TrackEntity?

    @Transaction
    @Query("SELECT * FROM playlists WHERE id = :playlistId")
    fun getPlaylistWithTracks(playlistId: Long): Flow<PlaylistWithTracks?>

    @Transaction
    @Query("SELECT * FROM playlists")
    suspend fun getAllPlaylistsWithTracksSync(): List<PlaylistWithTracks>

    @Query("SELECT * FROM library_tracks")
    suspend fun getAllLibraryTracksSync(): List<TrackEntity>

    @Query("SELECT * FROM library_tracks")
    fun getAllLibraryTracks(): Flow<List<TrackEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLibraryTracks(tracks: List<TrackEntity>)

    @Query("SELECT * FROM library_tracks WHERE isFavorite = 1")
    suspend fun getFavoriteTracksSync(): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylists(playlists: List<Playlist>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrackCrossRefs(refs: List<PlaylistTrackCrossRef>)

    // --- Backup / restore support ---
    @Query("SELECT * FROM playlist_track_cross_ref")
    suspend fun getAllCrossRefsSync(): List<PlaylistTrackCrossRef>

    @Query("DELETE FROM playlists")
    suspend fun deleteAllPlaylists()

    @Query("DELETE FROM playlist_track_cross_ref")
    suspend fun deleteAllCrossRefs()

    @Query("UPDATE library_tracks SET isFavorite = 0 WHERE isFavorite = 1")
    suspend fun clearAllFavorites()
}
