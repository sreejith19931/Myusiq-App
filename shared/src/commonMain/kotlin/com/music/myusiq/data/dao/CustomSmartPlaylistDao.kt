package com.music.myusiq.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.music.myusiq.domain.models.CustomSmartPlaylist

@Dao
interface CustomSmartPlaylistDao {
    @Query("SELECT * FROM custom_smart_playlists ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<CustomSmartPlaylist>

    @Query("SELECT * FROM custom_smart_playlists WHERE id = :id")
    suspend fun getById(id: Long): CustomSmartPlaylist?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(playlist: CustomSmartPlaylist): Long

    @Query("SELECT * FROM custom_smart_playlists")
    suspend fun getAllSync(): List<CustomSmartPlaylist>

    @Query("DELETE FROM custom_smart_playlists")
    suspend fun deleteAll()

    @Query("DELETE FROM custom_smart_playlists WHERE id = :id")
    suspend fun deleteById(id: Long)
}
