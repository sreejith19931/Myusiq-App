package com.music.myusiq.domain.models

import androidx.room.*
import com.music.myusiq.utils.PlatformUtils

@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = PlatformUtils.getCurrentTimeMillis(),
)

@Entity(
    tableName = "playlist_track_cross_ref",
    primaryKeys = ["playlistId", "trackId"],
    indices = [Index(value = ["trackId"])]
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackId: String, // Matches your track/media ID type
    val position: Int = 0 // manual sort order within the playlist
)

data class PlaylistWithTracks(
    @Embedded val playlist: Playlist,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            PlaylistTrackCrossRef::class,
            parentColumn = "playlistId",
            entityColumn = "trackId"
        )
    )
    val tracks: List<TrackEntity>
)

/**
 * User-defined smart playlist: a saved rule set evaluated against the live
 * library whenever it is opened. Blank patterns / zero thresholds are ignored.
 */
@Entity(tableName = "custom_smart_playlists")
data class CustomSmartPlaylist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val genrePattern: String = "",
    val artistPattern: String = "",
    val minPlayCount: Int = 0,
    val addedWithinDays: Int = 0,
    val limitCount: Int = 0,
    val sortMode: String = "random" // random | plays | recent
)
