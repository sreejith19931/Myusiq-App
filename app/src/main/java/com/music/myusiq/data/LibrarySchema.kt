package com.music.myusiq.data

/**
 * All hand-written schema statements for the library database, expressed
 * against [SchemaSession] instead of `SupportSQLiteDatabase`.
 *
 * The indirection exists so the migrations can be executed by a plain JVM
 * test against real SQLite (see `LibraryMigrationTest`), which is not possible
 * with Room's Android-only types. Production goes through
 * `DatabaseProvider.SupportSchemaSession`.
 *
 * Every step here must be idempotent: a migration can run on a database that
 * a previous catch-up step already brought forward.
 */
interface SchemaSession {
    fun exec(sql: String)
    fun tableExists(table: String): Boolean
    fun columnExists(table: String, column: String): Boolean

    fun addColumnIfMissing(table: String, column: String, definition: String) {
        if (!tableExists(table)) return
        if (columnExists(table, column)) return
        exec("ALTER TABLE `$table` ADD COLUMN `$column` $definition")
    }
}

object LibrarySchema {

    /**
     * Brings any pre-13 database up to the shape the 13→14 migration expects:
     * missing columns added, every owned table and index present.
     */
    fun ensureSchemaIntegrity(session: SchemaSession) {
        // 1. Columns that older schemas did not have
        session.addColumnIfMissing("songs", "year", "TEXT")
        session.addColumnIfMissing("song_overrides", "hasManualArtwork", "INTEGER NOT NULL DEFAULT 0")
        session.addColumnIfMissing("library_tracks", "waveformAmplitudes", "TEXT")
        session.addColumnIfMissing("library_tracks", "energyScore", "INTEGER NOT NULL DEFAULT 0")

        // 2. Tables + indexes Room expects
        session.exec(
            "CREATE TABLE IF NOT EXISTS `songs` (`id` INTEGER NOT NULL, `title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, `path` TEXT NOT NULL, `duration` INTEGER NOT NULL, " +
                "`albumId` INTEGER NOT NULL, `album` TEXT NOT NULL, `genre` TEXT NOT NULL, " +
                "`year` TEXT, `dateAdded` INTEGER NOT NULL, `size` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        session.exec(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
        session.exec(
            "CREATE TABLE IF NOT EXISTS `song_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`songId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, " +
                "`durationMs` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL)",
        )
        session.exec("CREATE INDEX IF NOT EXISTS `index_song_history_timestamp` ON `song_history` (`timestamp`)")
        session.exec("CREATE INDEX IF NOT EXISTS `index_song_history_songId` ON `song_history` (`songId`)")
        session.exec(
            "CREATE TABLE IF NOT EXISTS `library_tracks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `waveformAmplitudes` TEXT, " +
                "`energyScore` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        session.exec(
            "CREATE TABLE IF NOT EXISTS `playlist_track_cross_ref` (`playlistId` INTEGER NOT NULL, " +
                "`trackId` TEXT NOT NULL, PRIMARY KEY(`playlistId`, `trackId`))",
        )
        session.exec("CREATE INDEX IF NOT EXISTS `index_playlist_track_cross_ref_trackId` ON `playlist_track_cross_ref` (`trackId`)")
        session.exec(
            "CREATE TABLE IF NOT EXISTS `song_overrides` (`path` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, `album` TEXT NOT NULL, `year` TEXT NOT NULL, `genre` TEXT NOT NULL, " +
                "`hasManualArtwork` INTEGER NOT NULL, PRIMARY KEY(`path`))",
        )
        session.exec(
            "CREATE TABLE IF NOT EXISTS `lyrics_overrides` (`songPath` TEXT NOT NULL, " +
                "`rawLyrics` TEXT NOT NULL, PRIMARY KEY(`songPath`))",
        )
        session.exec(
            "CREATE TABLE IF NOT EXISTS `search_history` (`query` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                "PRIMARY KEY(`query`))",
        )
    }

    /** 14→15: Mood Engine tables (per-track profile, learned playlist profile). */
    fun migrate14to15(session: SchemaSession) {
        session.exec(
            "CREATE TABLE IF NOT EXISTS `mood_profiles` (`trackId` TEXT NOT NULL, `energyScore` INTEGER NOT NULL, " +
                "`bpm` INTEGER NOT NULL, `primaryMood` TEXT NOT NULL, `moodScores` TEXT NOT NULL, " +
                "`genreTags` TEXT NOT NULL, `keywords` TEXT NOT NULL, `sources` TEXT NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`trackId`))",
        )
        session.exec(
            "CREATE TABLE IF NOT EXISTS `playlist_profiles` (`profileKey` TEXT NOT NULL, `meanEnergy` REAL NOT NULL, " +
                "`meanBpm` REAL NOT NULL, `genreTokens` TEXT NOT NULL, `keywordTokens` TEXT NOT NULL, " +
                "`sampleSize` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`profileKey`))",
        )
    }

    /** 15→16: playback-driven mood learning columns. */
    fun migrate15to16(session: SchemaSession) {
        session.addColumnIfMissing("mood_profiles", "listenFeedback", "REAL NOT NULL DEFAULT 0")
        session.addColumnIfMissing("mood_profiles", "listenSamples", "INTEGER NOT NULL DEFAULT 0")
    }

    /** 16→17: manual playlist ordering, backfilled from insertion order. */
    fun migrate16to17(session: SchemaSession) {
        // If the column is already there, this database has been through the step
        // before and its rows may hold a manual order. Leave them alone.
        if (session.columnExists("playlist_track_cross_ref", "position")) return
        session.exec("ALTER TABLE playlist_track_cross_ref ADD COLUMN position INTEGER NOT NULL DEFAULT 0")
        // First run: number the rows per playlist in insertion order.
        session.exec(
            "UPDATE playlist_track_cross_ref SET position = (" +
                "SELECT COUNT(*) FROM playlist_track_cross_ref AS r2 " +
                "WHERE r2.playlistId = playlist_track_cross_ref.playlistId " +
                "AND r2.rowid <= playlist_track_cross_ref.rowid) - 1",
        )
    }

    /** 17→18: user-defined smart playlists. */
    fun migrate17to18(session: SchemaSession) {
        session.exec(
            "CREATE TABLE IF NOT EXISTS `custom_smart_playlists` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`genrePattern` TEXT NOT NULL, " +
                "`artistPattern` TEXT NOT NULL, " +
                "`minPlayCount` INTEGER NOT NULL, " +
                "`addedWithinDays` INTEGER NOT NULL, " +
                "`limitCount` INTEGER NOT NULL, " +
                "`sortMode` TEXT NOT NULL)",
        )
    }

    /**
     * 18 → 19: the `songs` table is not read or written by any DAO, so it is
     * dropped instead of being carried along in every schema.
     */
    fun migrate18to19(session: SchemaSession) {
        session.exec("DROP TABLE IF EXISTS `songs`")
    }

    /** Full catch-up used by the 1..12 → 18 path and by the migration test. */
    fun migrateTo18(session: SchemaSession) {
        ensureSchemaIntegrity(session)
        migrate14to15(session)
        migrate15to16(session)
        migrate16to17(session)
        migrate17to18(session)
    }
}
