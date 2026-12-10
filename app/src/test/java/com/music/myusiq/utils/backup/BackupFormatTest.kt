package com.music.myusiq.utils.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupFormatTest {

    private fun samplePayload() = BackupPayload(
        appVersion = "1.8.2",
        createdAt = 1700000000000L,
        playlists = listOf(
            BackupPlaylist(
                name = "Road trip",
                createdAt = 1600000000000L,
                tracks = listOf(
                    BackupPlaylistTrack("track-c", 0),
                    BackupPlaylistTrack("track-a", 1),
                    BackupPlaylistTrack("track-b", 2),
                ),
            ),
        ),
        tracks = listOf(BackupTrack("track-a", "A", "Artist", isFavorite = true)),
        history = listOf(BackupHistory("track-a", "A", "Artist", 180000, 1690000000000L)),
        overrides = listOf(BackupOverride("/m/a.mp3", "A", "Artist", "Album", "1999", "Rock", true)),
        lyrics = listOf(BackupLyrics("/m/a.mp3", "la la")),
        smartPlaylists = listOf(BackupSmartPlaylist("Rock", "rock", "", 2, 0, 25, "plays")),
        moodProfiles = listOf(BackupMoodProfile("track-a", 7, 128, "energize", "energize:0.7", "", "", "AUDIO", 0.4, 3, 5L)),
        playlistProfiles = listOf(BackupPlaylistProfile("learned:energize", 7.5, 130.0, "rock:2", "", 2, 5L)),
        prefs = listOf(
            BackupPref("crossfade_enabled", BackupPref.TYPE_BOOLEAN, "true"),
            BackupPref("playback_speed", BackupPref.TYPE_FLOAT, "1.25"),
            BackupPref("peq_bands_json", BackupPref.TYPE_STRING, """[{"f":60,"g":3.0,"q":1.4}]"""),
        ),
        folders = listOf(BackupPref("scannable_folder_uris", BackupPref.TYPE_STRING_SET, "content://a\ncontent://b")),
    )

    @Test
    fun `encode then decode keeps every field`() {
        val decoded = BackupCodec.decode(BackupCodec.encode(samplePayload()))

        assertEquals(BackupPayload.FORMAT_NAME, decoded.format)
        assertEquals(BackupPayload.FORMAT_VERSION, decoded.formatVersion)
        assertEquals("1.8.2", decoded.appVersion)

        val playlist = decoded.playlists!!.single()
        assertEquals("Road trip", playlist.name)
        assertEquals(listOf("track-c", "track-a", "track-b"), playlist.tracks!!.map { it.trackId })
        assertEquals(listOf(0, 1, 2), playlist.tracks!!.map { it.position })

        val override = decoded.overrides!!.single()
        assertEquals("1999", override.year)
        assertEquals("Rock", override.genre)
        assertTrue(override.hasManualArtwork)

        assertTrue(decoded.tracks!!.single().isFavorite)
        assertEquals(180000L, decoded.history!!.single().durationMs)
        assertEquals("la la", decoded.lyrics!!.single().rawLyrics)
        assertEquals(25, decoded.smartPlaylists!!.single().limitCount)
        assertEquals(0.4, decoded.moodProfiles!!.single().listenFeedback, 0.0001)
        assertEquals("learned:energize", decoded.playlistProfiles!!.single().profileKey)
        assertEquals(3, decoded.prefs!!.size)
        assertEquals(
            "content://a\ncontent://b",
            decoded.folders!!.single().value,
        )
    }

    @Test
    fun `a backup written by version 1_8_2 still restores`() {
        val legacy = """
            {
              "playlists": [
                { "id": 1, "name": "Old mix", "tracks": ["a", "b", "c"] }
              ],
              "library_tracks": [
                { "id": "a", "title": "A", "artist": "X", "isFavorite": true }
              ],
              "history": [
                { "songId": "a", "title": "A", "artist": "X", "durationMs": 1000, "timestamp": 5 }
              ],
              "overrides": [
                { "path": "/m/a.mp3", "title": "A", "artist": "X", "album": "L" }
              ]
            }
        """.trimIndent()

        val payload = BackupCodec.decode(legacy)

        assertEquals(BackupPayload.LEGACY_FORMAT_VERSION, payload.formatVersion)
        assertEquals(listOf("a", "b", "c"), payload.playlists!!.single().tracks!!.map { it.trackId })
        assertEquals(listOf(0, 1, 2), payload.playlists!!.single().tracks!!.map { it.position })
        assertTrue(payload.tracks!!.single().isFavorite)
        // Absent fields stay null; the mapper turns null into an empty string.
        assertNull(payload.overrides!!.single().year)
        assertEquals("", BackupMapper.override(payload.overrides!!.single())!!.year)
    }

    @Test
    fun `a file that is not a backup is rejected`() {
        assertNotBackup("hello world")
        assertNotBackup("{\"something\": 1}")
        assertNotBackup("{\"format\": \"other-app\", \"playlists\": []}")
    }

    private fun assertNotBackup(text: String) {
        try {
            BackupCodec.decode(text)
            fail("expected NotABackupException for: $text")
        } catch (expected: NotABackupException) {
            // pass
        }
    }

    @Test
    fun `encrypted backup needs the right password`() {
        val plain = BackupCodec.encode(samplePayload()).toByteArray()
        val encrypted = BackupCrypto.encrypt(plain, "hunter2")

        assertTrue(BackupCrypto.isEncrypted(encrypted))
        assertFalse(BackupCrypto.isEncrypted(plain))

        val opened = String(BackupCrypto.decrypt(encrypted, "hunter2"), Charsets.UTF_8)
        assertEquals(BackupPayload.FORMAT_NAME, BackupCodec.decode(opened).format)

        try {
            BackupCrypto.decrypt(encrypted, "wrong")
            fail("expected WrongPasswordException")
        } catch (expected: WrongPasswordException) {
            // pass
        }
    }

    @Test
    fun `mapper drops rows that cannot be restored and keeps the rest`() {
        assertNull(BackupMapper.track(BackupTrack(id = null)))
        assertNull(BackupMapper.override(BackupOverride(path = null)))
        assertNull(BackupMapper.smartPlaylist(BackupSmartPlaylist(name = "  ")))

        val entity = BackupMapper.override(
            BackupOverride("/m/a.mp3", "A", "X", "L", year = "2001", genre = "Jazz", hasManualArtwork = true),
        )!!
        assertEquals("2001", entity.year)
        assertEquals("Jazz", entity.genre)
        assertTrue(entity.hasManualArtwork)
    }
}
