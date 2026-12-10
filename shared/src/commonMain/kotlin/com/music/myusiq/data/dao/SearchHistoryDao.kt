package com.music.myusiq.data.dao

import androidx.room.*
import com.music.myusiq.domain.models.SearchHistory

@Dao
interface SearchHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearch(search: SearchHistory)

    @Query("SELECT `query` FROM search_history ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentSearches(limit: Int): List<String>

    @Query("DELETE FROM search_history")
    suspend fun clearHistory()

    /** Keeps only the newest [keep] queries, so the table cannot grow for ever. */
    @Query("DELETE FROM search_history WHERE `query` NOT IN (SELECT `query` FROM search_history ORDER BY timestamp DESC LIMIT :keep)")
    suspend fun trimToNewest(keep: Int)
}
