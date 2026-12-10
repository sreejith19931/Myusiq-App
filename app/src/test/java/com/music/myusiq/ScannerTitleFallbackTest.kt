package com.music.myusiq

import com.music.myusiq.data.platform.ScanTitles
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The scanner used to keep a MediaStore title that was only a space, which
 * drew a row with art and artist and no title. These cases pin the fallback
 * order: MediaStore title, display name, path file name, "Unknown Title".
 */
class ScannerTitleFallbackTest {

    @Test
    fun `a real title is kept`() {
        assertEquals(
            "Aahista Aahista",
            ScanTitles.resolve("Aahista Aahista", "01 aahista.mp3", "/storage/emulated/0/Music/a.mp3")
        )
    }

    @Test
    fun `a whitespace title is replaced by the display name`() {
        assertEquals(
            "Song One",
            ScanTitles.resolve("   ", "Song One.mp3", "/storage/emulated/0/Music/x.mp3")
        )
    }

    @Test
    fun `a blank title falls back to the display name without its extension`() {
        assertEquals(
            "Dhurandhar - Title Track",
            ScanTitles.resolve("", "Dhurandhar - Title Track.flac", "/storage/emulated/0/Music/a/b.flac")
        )
    }

    @Test
    fun `a generic track title is replaced`() {
        assertEquals(
            "Run It Up",
            ScanTitles.resolve("track", "Run It Up.m4a", "/storage/emulated/0/Music/run.m4a")
        )
    }

    @Test
    fun `with no display name the path file name is used`() {
        assertEquals(
            "Aaja Raja",
            ScanTitles.resolve(null, null, "/storage/emulated/0/Music/Aaja Raja.mp3")
        )
    }

    @Test
    fun `an unreadable path still gives a title from its last segment`() {
        assertEquals(
            "primary%3AMusic%2Fsong",
            ScanTitles.resolve(" ", null, "content://com.android.externalstorage.documents/tree/primary%3AMusic%2Fsong.mp3")
        )
    }

    @Test
    fun `nothing usable gives the unknown title, never a blank`() {
        assertEquals("Unknown Title", ScanTitles.resolve(null, null, null))
        assertEquals("Unknown Title", ScanTitles.resolve(" ", "", ""))
    }

    @Test
    fun `a display name without an extension is kept whole`() {
        assertEquals("No Extension", ScanTitles.resolve(null, "No Extension", "/x/y.mp3"))
    }
}
