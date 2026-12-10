package com.music.myusiq.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs the real migration SQL from [LibrarySchema] against an in-memory SQLite
 * database. This is the part of the migration that used to be untested: the
 * SQL itself, not just the version numbers of the Room [androidx.room.migration.Migration]
 * wrappers.
 */
class LibraryMigrationTest {

    private lateinit var connection: Connection
    private lateinit var session: JdbcSchemaSession

    private class JdbcSchemaSession(private val connection: Connection) : SchemaSession {
        override fun exec(sql: String) {
            connection.createStatement().use { it.execute(sql) }
        }

        override fun tableExists(table: String): Boolean =
            connection.prepareStatement("SELECT name FROM sqlite_master WHERE type='table' AND name=?").use { ps ->
                ps.setString(1, table)
                ps.executeQuery().use { it.next() }
            }

        override fun columnExists(table: String, column: String): Boolean {
            connection.createStatement().use { st ->
                st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                    while (rs.next()) {
                        if (rs.getString("name") == column) return true
                    }
                }
            }
            return false
        }
    }

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        session = JdbcSchemaSession(connection)
    }

    @After
    fun tearDown() {
        connection.close()
    }

    private fun queryInt(sql: String): Int =
        connection.createStatement().use { st -> st.executeQuery(sql).use { rs -> if (rs.next()) rs.getInt(1) else -1 } }

    private fun queryString(sql: String): String? =
        connection.createStatement().use { st -> st.executeQuery(sql).use { rs -> if (rs.next()) rs.getString(1) else null } }

    /** A v13 database: no mood tables, no playlist order, no manual-artwork flag. */
    private fun createV13Schema() {
        session.exec(
            "CREATE TABLE `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
        session.exec(
            "CREATE TABLE `library_tracks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        session.exec(
            "CREATE TABLE `playlist_track_cross_ref` (`playlistId` INTEGER NOT NULL, " +
                "`trackId` TEXT NOT NULL, PRIMARY KEY(`playlistId`, `trackId`))",
        )
        session.exec(
            "CREATE TABLE `song_overrides` (`path` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, `album` TEXT NOT NULL, `year` TEXT NOT NULL, " +
                "`genre` TEXT NOT NULL, PRIMARY KEY(`path`))",
        )
    }

    @Test
    fun `migrateTo18 creates every owned table on an empty database`() {
        LibrarySchema.migrateTo18(session)

        listOf(
            "songs", "playlists", "song_history", "library_tracks", "playlist_track_cross_ref",
            "song_overrides", "lyrics_overrides", "search_history", "mood_profiles",
            "playlist_profiles", "custom_smart_playlists",
        ).forEach { table ->
            assertTrue("missing table: $table", session.tableExists(table))
        }
    }

    @Test
    fun `migrateTo18 adds the columns later versions need`() {
        createV13Schema()
        LibrarySchema.migrateTo18(session)

        assertTrue(session.columnExists("playlist_track_cross_ref", "position"))
        assertTrue(session.columnExists("song_overrides", "hasManualArtwork"))
        assertTrue(session.columnExists("library_tracks", "waveformAmplitudes"))
        assertTrue(session.columnExists("library_tracks", "energyScore"))
        assertTrue(session.columnExists("mood_profiles", "listenFeedback"))
        assertTrue(session.columnExists("mood_profiles", "listenSamples"))
        assertTrue(session.columnExists("songs", "year"))
    }

    @Test
    fun `migrateTo18 keeps user rows and backfills playlist order`() {
        createV13Schema()
        session.exec("INSERT INTO playlists (name, createdAt) VALUES ('Road trip', 1000)")
        session.exec("INSERT INTO library_tracks (id, title, artist, isFavorite) VALUES ('1', 'A', 'X', 1)")
        session.exec("INSERT INTO library_tracks (id, title, artist, isFavorite) VALUES ('2', 'B', 'Y', 0)")
        session.exec("INSERT INTO library_tracks (id, title, artist, isFavorite) VALUES ('3', 'C', 'Z', 0)")
        // Insertion order: 3, then 1, then 2
        session.exec("INSERT INTO playlist_track_cross_ref (playlistId, trackId) VALUES (1, '3')")
        session.exec("INSERT INTO playlist_track_cross_ref (playlistId, trackId) VALUES (1, '1')")
        session.exec("INSERT INTO playlist_track_cross_ref (playlistId, trackId) VALUES (1, '2')")
        session.exec(
            "INSERT INTO song_overrides (path, title, artist, album, year, genre) " +
                "VALUES ('/m/a.mp3', 'A', 'X', 'Alb', '2020', 'Pop')",
        )

        LibrarySchema.migrateTo18(session)

        assertEquals("playlists must survive", 1, queryInt("SELECT COUNT(*) FROM playlists"))
        assertEquals("tracks must survive", 3, queryInt("SELECT COUNT(*) FROM library_tracks"))
        assertEquals("favorite must survive", 1, queryInt("SELECT COUNT(*) FROM library_tracks WHERE isFavorite = 1"))
        assertEquals("edits must survive", 1, queryInt("SELECT COUNT(*) FROM song_overrides"))
        assertEquals("2020", queryString("SELECT year FROM song_overrides WHERE path = '/m/a.mp3'"))
        assertEquals(0, queryInt("SELECT hasManualArtwork FROM song_overrides WHERE path = '/m/a.mp3'"))

        // rowid order → 3 = 0, 1 = 1, 2 = 2
        assertEquals(0, queryInt("SELECT position FROM playlist_track_cross_ref WHERE trackId = '3'"))
        assertEquals(1, queryInt("SELECT position FROM playlist_track_cross_ref WHERE trackId = '1'"))
        assertEquals(2, queryInt("SELECT position FROM playlist_track_cross_ref WHERE trackId = '2'"))
    }

    @Test
    fun `migrateTo18 can run twice without losing data or throwing`() {
        createV13Schema()
        session.exec("INSERT INTO playlists (name, createdAt) VALUES ('Mix', 1)")
        session.exec("INSERT INTO library_tracks (id, title, artist, isFavorite) VALUES ('1', 'A', 'X', 0)")
        session.exec("INSERT INTO playlist_track_cross_ref (playlistId, trackId) VALUES (1, '1')")

        LibrarySchema.migrateTo18(session)
        LibrarySchema.migrateTo18(session)

        assertEquals(1, queryInt("SELECT COUNT(*) FROM playlists"))
        assertEquals(1, queryInt("SELECT COUNT(*) FROM playlist_track_cross_ref"))
    }

    @Test
    fun `migrate16to17 does not rewrite an order the user already set`() {
        LibrarySchema.ensureSchemaIntegrity(session)
        session.exec("ALTER TABLE playlist_track_cross_ref ADD COLUMN position INTEGER NOT NULL DEFAULT 0")
        session.exec("INSERT INTO playlist_track_cross_ref (playlistId, trackId, position) VALUES (1, 'a', 2)")
        session.exec("INSERT INTO playlist_track_cross_ref (playlistId, trackId, position) VALUES (1, 'b', 0)")
        session.exec("INSERT INTO playlist_track_cross_ref (playlistId, trackId, position) VALUES (1, 'c', 1)")

        LibrarySchema.migrate16to17(session)

        assertEquals(2, queryInt("SELECT position FROM playlist_track_cross_ref WHERE trackId = 'a'"))
        assertEquals(0, queryInt("SELECT position FROM playlist_track_cross_ref WHERE trackId = 'b'"))
        assertEquals(1, queryInt("SELECT position FROM playlist_track_cross_ref WHERE trackId = 'c'"))
    }

    @Test
    fun `ensureSchemaIntegrity does not add a duplicate column`() {
        LibrarySchema.ensureSchemaIntegrity(session)
        LibrarySchema.ensureSchemaIntegrity(session)

        assertEquals(1, queryInt("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='playlist_track_cross_ref'"))
        assertFalse(session.tableExists("not_a_real_table"))
    }
}
