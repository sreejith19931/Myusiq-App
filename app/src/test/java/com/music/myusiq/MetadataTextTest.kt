package com.music.myusiq

import com.music.myusiq.domain.models.Song
import com.music.myusiq.domain.usecase.MetadataSanitizerUseCase
import com.music.myusiq.utils.DecadeMatcher
import com.music.myusiq.utils.GenreNormalizer
import com.music.myusiq.utils.YearParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YearParserTest {

    @Test
    fun `reads every tag shape`() {
        assertEquals(1999, YearParser.parse("1999"))
        assertEquals(1999, YearParser.parse("1999-05-01"))
        assertEquals(1999, YearParser.parse("05/1999"))
        assertEquals(1999, YearParser.parse("(1999)"))
        assertEquals(1999, YearParser.parse("1999a"))
        assertEquals(1999, YearParser.parse("[1999]"))
        assertEquals(1999, YearParser.parse("  1999  "))
        assertEquals(1999, YearParser.parse("1999/2000"))
        assertEquals(1999, YearParser.parse("1999 - Remastered"))
    }

    @Test
    fun `refuses values that are not a usable year`() {
        assertNull(YearParser.parse(null))
        assertNull(YearParser.parse(""))
        assertNull(YearParser.parse("   "))
        assertNull(YearParser.parse("0"))
        assertNull(YearParser.parse("Unknown"))
        assertNull(YearParser.parse("unknown"))
        assertNull(YearParser.parse("null"))
        assertNull(YearParser.parse("13"))
        assertNull(YearParser.parse("199"))
        assertNull(YearParser.parse("abcd"))
        assertNull(YearParser.parse("1899"))
        assertNull(YearParser.parse("20000"))
        assertNull(YearParser.parse((YearParser.latestPlausibleYear() + 1).toString()))
    }

    @Test
    fun `takes the first usable value`() {
        assertEquals(2004, YearParser.firstOf(null, "Unknown", "2004", "1999"))
        assertNull(YearParser.firstOf(null, "Unknown", "0"))
    }

    @Test
    fun `finds the year in a path, nearest name first`() {
        assertEquals(2001, YearParser.fromPath("/storage/Music/Artist/Great Album (2001)/07 - Song.mp3"))
        assertEquals(1999, YearParser.fromPath("/storage/Music/Great Album (2001)/Song (1999).mp3"))
        assertNull(YearParser.fromPath("/storage/Music/Artist/Album/01 - Song.mp3"))
        assertNull(YearParser.fromPath(null))
    }

    @Test
    fun `isMissing covers the old placeholders`() {
        assertTrue(YearParser.isMissing(""))
        assertTrue(YearParser.isMissing(null))
        assertTrue(YearParser.isMissing("0"))
        assertTrue(YearParser.isMissing("Unknown"))
        assertFalse(YearParser.isMissing("1999"))
    }
}

class GenreNormalizerTest {

    @Test
    fun `maps the common variants onto one name`() {
        listOf("hip hop", "hip-hop", "HipHop", "HIP HOP", "hip_hop").forEach {
            assertEquals("Hip-Hop", GenreNormalizer.normalize(it))
        }
        listOf("r&b", "rnb", "R&B", "Rhythm and Blues").forEach {
            assertEquals("R&B", GenreNormalizer.normalize(it))
        }
        assertEquals("Drum & Bass", GenreNormalizer.normalize("dnb"))
        assertEquals("Lo-Fi", GenreNormalizer.normalize("lofi"))
        assertEquals("EDM", GenreNormalizer.normalize("edm"))
        assertEquals("Soundtrack", GenreNormalizer.normalize("OST"))
    }

    @Test
    fun `fixes the case of a plain genre`() {
        assertEquals("Rock", GenreNormalizer.normalize("rock"))
        assertEquals("Pop", GenreNormalizer.normalize("POP"))
        assertEquals("Progressive Rock", GenreNormalizer.normalize("progressive rock"))
        assertEquals("Jazz", GenreNormalizer.normalize("  jazz  "))
    }

    @Test
    fun `keeps two names from a combined genre`() {
        assertEquals("Rock, Pop", GenreNormalizer.normalize("rock/pop"))
        assertEquals("Soul, Funk", GenreNormalizer.normalize("Soul; Funk"))
    }

    @Test
    fun `drops values that carry no information`() {
        listOf(null, "", "   ", "Unknown", "other", "13", "?", "-", "null", "N/A", "misc").forEach {
            assertNull(GenreNormalizer.normalize(it))
        }
    }

    @Test
    fun `is stable when run twice`() {
        listOf("hip hop", "progressive rock", "rock/pop", "rnb").forEach { raw ->
            val once = GenreNormalizer.normalize(raw)
            assertEquals(once, GenreNormalizer.normalize(once))
        }
    }
}

class DecadeMatcherTest {

    @Test
    fun `matches the year, not the date added`() {
        assertTrue(DecadeMatcher.matches("1999", "199"))
        assertTrue(DecadeMatcher.matches("1999", "1990"))
        assertTrue(DecadeMatcher.matches("1999", "1990s"))
        assertTrue(DecadeMatcher.matches("1990", "1990s"))
        assertFalse(DecadeMatcher.matches("2005", "1990s"))
        assertFalse(DecadeMatcher.matches("1999", "200"))
        assertFalse(DecadeMatcher.matches(null, "1990s"))
        assertFalse(DecadeMatcher.matches("", "1990s"))
        assertFalse(DecadeMatcher.matches("Unknown", "1990s"))
        assertFalse(DecadeMatcher.matches("1999", ""))
        assertFalse(DecadeMatcher.matches("1999", "nineties"))
    }
}

class MetadataSanitizerTest {

    private val sanitizer = MetadataSanitizerUseCase()

    private fun song(year: String?, genre: String) = Song(
        id = 1L,
        title = "Golden Light",
        artist = "A Band",
        path = "/music/golden.mp3",
        duration = 210,
        albumId = 2L,
        album = "Great Album",
        genre = genre,
        year = year,
    )

    @Test
    fun `keeps a usable year instead of writing zero`() {
        assertEquals("1999", sanitizer.sanitize(song("1999-05", ""), "1999-05", null, null, null).year)
        assertEquals("2004", sanitizer.sanitize(song("05/2004", ""), "05/2004", null, null, null).year)
    }

    @Test
    fun `leaves a missing year empty`() {
        assertEquals("", sanitizer.sanitize(song("Unknown", ""), "Unknown", null, null, null).year)
        assertEquals("", sanitizer.sanitize(song("0", ""), "0", null, null, null).year)
        assertEquals("", sanitizer.sanitize(song(null, ""), null, null, null, null).year)
    }

    @Test
    fun `normalises the genre and drops a placeholder`() {
        assertEquals("Hip-Hop", sanitizer.sanitize(song("1999", "hip hop"), "1999", null, null, null).genre)
        assertEquals("", sanitizer.sanitize(song("1999", "Unknown"), "1999", null, null, null).genre)
        assertEquals("", sanitizer.sanitize(song("1999", "13"), "1999", null, null, null).genre)
    }
}
