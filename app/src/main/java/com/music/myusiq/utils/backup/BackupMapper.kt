package com.music.myusiq.utils.backup

import com.music.myusiq.domain.models.CustomSmartPlaylist
import com.music.myusiq.domain.models.LyricsOverride
import com.music.myusiq.domain.models.MoodProfile
import com.music.myusiq.domain.models.PlaylistProfile
import com.music.myusiq.domain.models.SongHistory
import com.music.myusiq.domain.models.SongOverride
import com.music.myusiq.domain.models.TrackEntity

/** Converts database rows to the backup file shape and back. Pure Kotlin. */
object BackupMapper {

    fun track(entity: TrackEntity) = BackupTrack(
        id = entity.id,
        title = entity.title,
        artist = entity.artist,
        isFavorite = entity.isFavorite,
        waveformAmplitudes = entity.waveformAmplitudes,
        energyScore = entity.energyScore,
    )

    /** Null id means the row cannot be restored, so it is dropped. */
    fun track(payload: BackupTrack): TrackEntity? =
        payload.id?.let { id ->
            TrackEntity(
                id = id,
                title = payload.title ?: "",
                artist = payload.artist ?: "",
                isFavorite = payload.isFavorite,
                waveformAmplitudes = payload.waveformAmplitudes,
                energyScore = payload.energyScore,
            )
        }

    fun history(entity: SongHistory) = BackupHistory(
        songId = entity.songId,
        title = entity.title,
        artist = entity.artist,
        durationMs = entity.durationMs,
        timestamp = entity.timestamp,
    )

    fun history(payload: BackupHistory): SongHistory? =
        payload.songId?.let { songId ->
            SongHistory(
                songId = songId,
                title = payload.title ?: "",
                artist = payload.artist ?: "",
                durationMs = payload.durationMs,
                timestamp = payload.timestamp,
            )
        }

    fun override(entity: SongOverride) = BackupOverride(
        path = entity.path,
        title = entity.title,
        artist = entity.artist,
        album = entity.album,
        year = entity.year,
        genre = entity.genre,
        hasManualArtwork = entity.hasManualArtwork,
    )

    fun override(payload: BackupOverride): SongOverride? =
        payload.path?.let { path ->
            SongOverride(
                path = path,
                title = payload.title ?: "",
                artist = payload.artist ?: "",
                album = payload.album ?: "",
                year = payload.year ?: "",
                genre = payload.genre ?: "",
                hasManualArtwork = payload.hasManualArtwork,
            )
        }

    fun lyrics(entity: LyricsOverride) = BackupLyrics(
        songPath = entity.songPath,
        rawLyrics = entity.rawLyrics,
    )

    fun lyrics(payload: BackupLyrics): LyricsOverride? =
        payload.songPath?.let { path ->
            LyricsOverride(songPath = path, rawLyrics = payload.rawLyrics ?: "")
        }

    fun smartPlaylist(entity: CustomSmartPlaylist) = BackupSmartPlaylist(
        name = entity.name,
        genrePattern = entity.genrePattern,
        artistPattern = entity.artistPattern,
        minPlayCount = entity.minPlayCount,
        addedWithinDays = entity.addedWithinDays,
        limitCount = entity.limitCount,
        sortMode = entity.sortMode,
    )

    fun smartPlaylist(payload: BackupSmartPlaylist): CustomSmartPlaylist? =
        payload.name?.takeIf { it.isNotBlank() }?.let { name ->
            CustomSmartPlaylist(
                name = name,
                genrePattern = payload.genrePattern ?: "",
                artistPattern = payload.artistPattern ?: "",
                minPlayCount = payload.minPlayCount,
                addedWithinDays = payload.addedWithinDays,
                limitCount = payload.limitCount,
                sortMode = payload.sortMode ?: "random",
            )
        }

    fun moodProfile(entity: MoodProfile) = BackupMoodProfile(
        trackId = entity.trackId,
        energyScore = entity.energyScore,
        bpm = entity.bpm,
        primaryMood = entity.primaryMood,
        moodScores = entity.moodScores,
        genreTags = entity.genreTags,
        keywords = entity.keywords,
        sources = entity.sources,
        listenFeedback = entity.listenFeedback,
        listenSamples = entity.listenSamples,
        updatedAt = entity.updatedAt,
    )

    fun moodProfile(payload: BackupMoodProfile): MoodProfile? =
        payload.trackId?.let { trackId ->
            MoodProfile(
                trackId = trackId,
                energyScore = payload.energyScore,
                bpm = payload.bpm,
                primaryMood = payload.primaryMood ?: "",
                moodScores = payload.moodScores ?: "",
                genreTags = payload.genreTags ?: "",
                keywords = payload.keywords ?: "",
                sources = payload.sources ?: "",
                listenFeedback = payload.listenFeedback,
                listenSamples = payload.listenSamples,
                updatedAt = payload.updatedAt,
            )
        }

    fun playlistProfile(entity: PlaylistProfile) = BackupPlaylistProfile(
        profileKey = entity.profileKey,
        meanEnergy = entity.meanEnergy,
        meanBpm = entity.meanBpm,
        genreTokens = entity.genreTokens,
        keywordTokens = entity.keywordTokens,
        sampleSize = entity.sampleSize,
        updatedAt = entity.updatedAt,
    )

    fun playlistProfile(payload: BackupPlaylistProfile): PlaylistProfile? =
        payload.profileKey?.let { key ->
            PlaylistProfile(
                profileKey = key,
                meanEnergy = payload.meanEnergy,
                meanBpm = payload.meanBpm,
                genreTokens = payload.genreTokens ?: "",
                keywordTokens = payload.keywordTokens ?: "",
                sampleSize = payload.sampleSize,
                updatedAt = payload.updatedAt,
            )
        }
}
