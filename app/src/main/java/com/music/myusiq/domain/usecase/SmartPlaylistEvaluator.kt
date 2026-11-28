package com.music.myusiq.domain.usecase

import com.music.myusiq.domain.models.CustomSmartPlaylist
import com.music.myusiq.domain.models.Song

/**
 * Evaluates custom smart playlist rules against a library snapshot.
 * Shared by the UI (PlaybackViewModel) and the service layer
 * (PlaybackService MediaLibrarySession, i.e. Android Auto) so both
 * agree on the rules semantics.
 */
object SmartPlaylistEvaluator {

    fun evaluate(
        rules: CustomSmartPlaylist,
        library: List<Song>,
        playCounts: Map<String, Int>
    ): List<Song> {
        val nowMs = System.currentTimeMillis()
        val dayMs = 24L * 60 * 60 * 1000

        var result = library.asSequence().filter { song ->
            val genreOk = rules.genrePattern.isBlank() ||
                song.genre.contains(rules.genrePattern, ignoreCase = true)
            val artistOk = rules.artistPattern.isBlank() ||
                song.artist.contains(rules.artistPattern, ignoreCase = true)
            val playsOk = rules.minPlayCount <= 0 ||
                (playCounts[song.id.toString()] ?: 0) >= rules.minPlayCount
            val addedOk = rules.addedWithinDays <= 0 ||
                (song.dateAdded > 0 && nowMs - song.dateAdded <= rules.addedWithinDays * dayMs)
            genreOk && artistOk && playsOk && addedOk
        }.toList()

        result = when (rules.sortMode) {
            "plays" -> result.sortedByDescending { playCounts[it.id.toString()] ?: 0 }
            "recent" -> result.sortedByDescending { it.dateAdded }
            else -> result.shuffled()
        }
        if (rules.limitCount > 0) result = result.take(rules.limitCount)
        return result
    }
}
