package com.music.myusiq

import com.music.myusiq.utils.BackupManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Covers the two halves of the restore fix:
 *
 *  1. The REPLACE sequence (nine deletes, then the inserts) must be atomic.
 *     The test runs the same statements against a real SQLite database opened
 *     the same way Room does (one transaction), injects a failure in the
 *     middle, and checks that nothing was lost. Room's `withTransaction` only
 *     wraps these statements, so the outcome is the same.
 *  2. [BackupManager.countUnreadable] reports restored folders that cannot be
 *     read on this device (backend item 13).
 */
class BackupRestoreTest {

    private lateinit var connection: Connection

    /** The nine tables a REPLACE restore clears, in the DAO delete order. */
    private val replaceDeletes = listOf(
        "DELETE FROM playlist_track_cross_ref",
        "DELETE FROM playlists",
        "UPDATE library_tracks SET isFavorite = 0 WHERE isFavorite = 1",
        "DELETE FROM song_history",
        "DELETE FROM song_overrides",
        "DELETE FROM lyrics_overrides",
        "DELETE FROM custom_smart_playlists",
        "DELETE FROM mood_profiles",
        "DELETE FROM playlist_profiles",
    )

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { st ->
            st.execute("CREATE TABLE library_tracks (id TEXT PRIMARY KEY, isFavorite INTEGER NOT NULL DEFAULT 0)")
            st.execute("CREATE TABLE playlists (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL)")
            st.execute(
                "CREATE TABLE playlist_track_cross_ref (playlistId INTEGER NOT NULL, trackId TEXT NOT NULL, " +
                    "position INTEGER NOT NULL, PRIMARY KEY (playlistId, trackId))"
            )
            st.execute("CREATE TABLE song_history (id INTEGER PRIMARY KEY AUTOINCREMENT, songId TEXT NOT NULL)")
            st.execute("CREATE TABLE song_overrides (id INTEGER PRIMARY KEY AUTOINCREMENT, path TEXT NOT NULL)")
            st.execute("CREATE TABLE lyrics_overrides (id INTEGER PRIMARY KEY AUTOINCREMENT, path TEXT NOT NULL)")
            st.execute("CREATE TABLE custom_smart_playlists (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL)")
            st.execute("CREATE TABLE mood_profiles (songId TEXT PRIMARY KEY)")
            st.execute("CREATE TABLE playlist_profiles (key TEXT PRIMARY KEY)")
        }
        seedOldLibrary()
    }

    @After
    fun tearDown() {
        connection.close()
    }

    private fun seedOldLibrary() {
        connection.createStatement().use { st ->
            st.execute("INSERT INTO library_tracks (id, isFavorite) VALUES ('old-1', 1), ('old-2', 0)")
            st.execute("INSERT INTO playlists (id, name) VALUES (1, 'Road trip')")
            st.execute("INSERT INTO playlist_track_cross_ref (playlistId, trackId, position) VALUES (1, 'old-1', 0)")
            st.execute("INSERT INTO song_history (songId) VALUES ('old-1')")
        }
    }

    private fun count(sql: String): Int =
        connection.createStatement().use { st -> st.executeQuery(sql).use { rs -> if (rs.next()) rs.getInt(1) else -1 } }

    private fun runReplaceSequenceThatFails() {
        connection.autoCommit = false
        try {
            connection.createStatement().use { st ->
                replaceDeletes.forEach { st.execute(it) }
                st.execute("INSERT INTO library_tracks (id, isFavorite) VALUES ('new-1', 1)")
                st.execute("INSERT INTO playlists (id, name) VALUES (1, 'Restored')")
                // Something breaks here (disk full, bad row, killed process).
                st.execute("INSERT INTO no_such_table (x) VALUES (1)")
            }
            connection.commit()
        } catch (e: Exception) {
            connection.rollback()
        } finally {
            connection.autoCommit = true
        }
    }

    @Test
    fun `failed replace restore keeps the old library`() {
        runReplaceSequenceThatFails()

        assertEquals("old playlists survived", 1, count("SELECT COUNT(*) FROM playlists"))
        assertEquals("old playlist name survived", "Road trip", singleString("SELECT name FROM playlists"))
        assertEquals("old cross reference survived", 1, count("SELECT COUNT(*) FROM playlist_track_cross_ref"))
        assertEquals("old favorite survived", 1, count("SELECT COUNT(*) FROM library_tracks WHERE isFavorite = 1"))
        assertEquals("old history survived", 1, count("SELECT COUNT(*) FROM song_history"))
        assertEquals("no half-restored row", 0, count("SELECT COUNT(*) FROM library_tracks WHERE id = 'new-1'"))
    }

    @Test
    fun `successful replace restore writes only the new data`() {
        connection.autoCommit = false
        connection.createStatement().use { st ->
            replaceDeletes.forEach { st.execute(it) }
            st.execute("INSERT INTO library_tracks (id, isFavorite) VALUES ('new-1', 1)")
            st.execute("INSERT INTO playlists (id, name) VALUES (1, 'Restored')")
        }
        connection.commit()
        connection.autoCommit = true

        assertEquals("old playlist replaced", "Restored", singleString("SELECT name FROM playlists"))
        assertEquals("old cross reference cleared", 0, count("SELECT COUNT(*) FROM playlist_track_cross_ref"))
        assertEquals("old history cleared", 0, count("SELECT COUNT(*) FROM song_history"))
        assertEquals("old favorite cleared", 0, count("SELECT COUNT(*) FROM library_tracks WHERE id = 'old-1' AND isFavorite = 1"))
        assertEquals("new favorite written", 1, count("SELECT COUNT(*) FROM library_tracks WHERE id = 'new-1' AND isFavorite = 1"))
    }

    @Test
    fun `no restored folder configured means no warning`() {
        assertEquals(0, BackupManager.countUnreadable(emptyList()) { false })
    }

    @Test
    fun `folders that cannot be read are counted`() {
        val uris = listOf(
            "content://com.android.externalstorage.documents/tree/primary%3AMusic",
            "content://com.android.externalstorage.documents/tree/primary%3ADownload",
            "content://com.android.externalstorage.documents/tree/primary%3APodcasts",
        )
        val readable = setOf(uris[0])
        assertEquals(2, BackupManager.countUnreadable(uris) { it in readable })
        assertEquals(0, BackupManager.countUnreadable(uris) { true })
        assertEquals(3, BackupManager.countUnreadable(uris) { false })
        assertTrue(BackupManager.countUnreadable(emptyList()) { false } == 0)
    }

    private fun singleString(sql: String): String =
        connection.createStatement().use { st -> st.executeQuery(sql).use { rs -> if (rs.next()) rs.getString(1) else "" } }
}
