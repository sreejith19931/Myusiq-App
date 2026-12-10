package com.music.myusiq.service

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.music.myusiq.DatabaseProvider
import com.music.myusiq.data.AppDatabase
import com.music.myusiq.data.MusicRepository
import com.music.myusiq.data.platform.AndroidMusicScanner
import com.music.myusiq.domain.usecase.MoodEngine
import com.music.myusiq.utils.CloudMetadataResolver
import java.util.concurrent.TimeUnit

/**
 * One-shot background job for the Mood Engine:
 * classifies library tracks (audio + tags + capped online genre enrichment)
 * and re-learns playlist profiles. Safe to re-run at any time; tracks with
 * an existing fresh profile are skipped.
 *
 * The worker never retries forever: a failing run is retried at most
 * [MAX_RETRIES] times, and the follow-up chain stops after [MAX_PASSES]
 * passes, so a library that can never be fully classified does not keep a
 * job and the CPU alive for good.
 */
class MoodClassificationWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): ListenableWorker.Result {
        val pass = inputData.getInt(KEY_PASS, 0)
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
            scheduleFollowUpIfNeeded(db, songs, pass)
            ListenableWorker.Result.success()
        } catch (e: Exception) {
            val attempt = runAttemptCount + 1
            if (MoodWorkPolicy.shouldRetry(runAttemptCount)) {
                Log.w(TAG, "Mood classification pass $pass failed (attempt $attempt of ${MoodWorkPolicy.MAX_RETRIES}); will retry", e)
                ListenableWorker.Result.retry()
            } else {
                Log.e(TAG, "Mood classification pass $pass failed after $attempt attempts; giving up", e)
                ListenableWorker.Result.failure()
            }
        }
    }

    /**
     * Large first-time libraries would otherwise classify everything in one
     * CPU-heavy run. Continue in a delayed, battery-friendly follow-up pass
     * until every track has a profile. The chain is capped at [MAX_PASSES]
     * passes: a track that can never be classified must not schedule work
     * forever.
     */
    private suspend fun scheduleFollowUpIfNeeded(
        db: AppDatabase,
        songs: List<com.music.myusiq.domain.models.Song>,
        pass: Int,
    ) {
        try {
            val profiled = db.moodDao().getAllMoodProfiles()
                .mapTo(HashSet()) { it.trackId }
            val remaining = songs.count { it.id.toString() !in profiled }
            if (remaining <= 0) return

            val nextPass = MoodWorkPolicy.nextPass(pass)
            if (nextPass == null) {
                Log.i(
                    TAG,
                    "Follow-up chain stopped after ${MoodWorkPolicy.MAX_PASSES} passes; " +
                        "$remaining tracks still have no mood profile",
                )
                return
            }

            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                .build()
            val request = OneTimeWorkRequestBuilder<MoodClassificationWorker>()
                .setInputData(
                    workDataOf(
                        KEY_ENRICH_ONLINE to false,
                        KEY_ONLINE_LIMIT to 0,
                        KEY_PASS to nextPass,
                    )
                )
                .setConstraints(constraints)
                .setInitialDelay(FOLLOW_UP_DELAY_MINUTES, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                "mood_classification_follow_up",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        } catch (e: Exception) {
            // The next library pass re-schedules classification anyway.
            Log.w(TAG, "Could not schedule the mood classification follow-up", e)
        }
    }

    companion object {
        private const val TAG = "MoodClassification"

        const val KEY_ENRICH_ONLINE = "enrich_online"
        const val KEY_ONLINE_LIMIT = "online_limit"

        /** Pass number inside the follow-up chain (0 for a fresh run). */
        const val KEY_PASS = "pass"

        private const val MAX_TRACKS_PER_RUN = 250
        private const val FOLLOW_UP_DELAY_MINUTES = 15L
    }
}

/**
 * Retry and follow-up limits for [MoodClassificationWorker], kept pure so a
 * plain JVM test can prove the caps without the WorkManager test runtime.
 */
internal object MoodWorkPolicy {

    /** Total attempts allowed for one pass before the worker gives up. */
    const val MAX_RETRIES = 4

    /** Total passes in the follow-up chain, the first pass included. */
    const val MAX_PASSES = 6

    /** True while the current run may ask WorkManager for another attempt. */
    fun shouldRetry(runAttemptCount: Int): Boolean = runAttemptCount < MAX_RETRIES

    /** The pass number to schedule next, or null when the chain must stop. */
    fun nextPass(pass: Int): Int? {
        val next = pass + 1
        return if (next < MAX_PASSES) next else null
    }
}
