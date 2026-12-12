package com.music.myusiq

import android.content.Context
import com.music.myusiq.domain.models.Song
import com.music.myusiq.ui.viewmodels.SearchUseCase
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchYearGenreTest {

    private val useCase = SearchUseCase(mockk<Context>(relaxed = true))

    private fun song(id: Long, title: String, year: String?, genre: String) = Song(
        id = id,
        title = title,
        artist = "A Band",
        path = "/music/$title.mp3",
        duration = 200,
        albumId = 1L,
        album = "Great Album",
        genre = genre,
        year = year,
    )

    private val songs = listOf(
        song(1, "Golden Light", "1999", "Rock"),
        song(2, "Blue Hour", "2004", "Hip-Hop"),
        song(3, "No Year", null, ""),
    )

    @Test
    fun `a four-digit query finds the exact year`() {
        assertEquals(listOf(1L), useCase.filterSongs(songs, "1999").map { it.id })
        assertEquals(listOf(2L), useCase.filterSongs(songs, "2004").map { it.id })
    }

    @Test
    fun `a shorter number matches a year prefix`() {
        assertEquals(listOf(1L), useCase.filterSongs(songs, "199").map { it.id })
        assertTrue(useCase.filterSongs(songs, "20").map { it.id }.containsAll(listOf(2L)))
    }

    @Test
    fun `a word finds the genre`() {
        assertEquals(listOf(1L), useCase.filterSongs(songs, "rock").map { it.id })
        assertEquals(listOf(2L), useCase.filterSongs(songs, "hip-hop").map { it.id })
    }

    @Test
    fun `a blank query keeps the whole library`() {
        assertEquals(3, useCase.filterSongs(songs, "  ").size)
    }
}
