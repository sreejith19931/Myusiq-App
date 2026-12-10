package com.music.myusiq.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.music.myusiq.DatabaseProvider
import com.music.myusiq.data.AppDatabase
import com.music.myusiq.data.MusicRepository
import com.music.myusiq.data.platform.AndroidMusicScanner
import com.music.myusiq.domain.usecase.MoodEngine
import com.music.myusiq.utils.CloudMetadataResolver

/**
 * One-shot background job for the Mood Engine:
 * classifies library tracks (audio + tags + capped online genre enrichment)
 * and re-learns playlist profiles. Safe to re-run at any time; tracks with
 * an existing fresh profile are skipped.
 */
class MoodClassificationWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): ListenableWorker.Result {
        return try {
            val db = DatabaseProvider.getDatabase(applicationContext)
            val repository = MusicRepository(
                songDao = db.songDao(),
                playlistDao = db.playlistDao(),
                songHistoryDao = db.songHistoryDao(),
                musicScanner = AndroidMusicScanner(applicationContext),
            )
            val songs = repository.getSongs(filterShortAudio = true)
            if (songs.isEmpty()) return ListenableWorker.Result.success()

            val engine = MoodEngine(
                repository = repository,
                moodDao = db.moodDao(),
                metadataResolver = CloudMetadataResolver,
            )
            engine.organize(
                songs = songs,
                enrichOnline = inputData.getBoolean(KEY_ENRICH_ONLINE, true),
                onlineLimit = inputData.getInt(KEY_ONLINE_LIMIT, 25),
                maxClassify = MAX_TRACKS_PER_RUN,
            )
            scheduleFollowUpIfNeeded(db, songs)
            ListenableWorker.Result.success()
        } catch (e: Exception) {
            ListenableWorker.Result.retry()
        }
    }

    /**
     * Large first-time libraries would otherwise classify everything in one
     * CPU-heavy run. Continue in a delayed, battery-friendly follow-up pass
     * until every track has a profile.
     */
    private suspend fun scheduleFollowUpIfNeeded(db: AppDatabase, songs: List<com.music.myusiq.domain.models.Song>) {
        try {
            val profiled = db.moodDao().getAllMoodProfiles()
                .mapTo(HashSet()) { it.trackId }
            val remaining = songs.count { it.id.toString() !in profiled }
            if (remaining <= 0) return

            val constraints = androidx.work.Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiredNetworkType(androidx.work.NetworkType.NOT_REQUIRED)
                .build()
            val request = androidx.work.OneTimeWorkRequestBuilder<MoodClassificationWorker>()
                .setInputData(
                    androidx.work.workDataOf(
                        KEY_ENRICH_ONLINE to false,
                        KEY_ONLINE_LIMIT to 0,
                    )
                )
                .setConstraints(constraints)
                .setInitialDelay(FOLLOW_UP_DELAY_MINUTES, java.util.concurrent.TimeUnit.MINUTES)
                .build()
            androidx.work.WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                "mood_classification_follow_up",
                androidx.work.ExistingWorkPolicy.REPLACE,
                request,
            )
        } catch (_: Exception) {
            // The next library pass re-schedules classification anyway.
        }
    }

    companion object {
        const val KEY_ENRICH_ONLINE = "enrich_online"
        const val KEY_ONLINE_LIMIT = "online_limit"

        private const val MAX_TRACKS_PER_RUN = 250
        private const val FOLLOW_UP_DELAY_MINUTES = 15L
    }
}
