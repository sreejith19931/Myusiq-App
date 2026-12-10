package com.music.myusiq.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.music.myusiq.R
import com.music.myusiq.data.platform.AndroidMusicScanner
import com.music.myusiq.domain.models.Song
import com.music.myusiq.domain.usecase.AudioFingerprintingUseCase
import com.music.myusiq.domain.usecase.JanitorScanUseCase
import com.music.myusiq.domain.usecase.MatchSearchUseCase
import com.music.myusiq.domain.usecase.MetadataSanitizerUseCase
import com.music.myusiq.domain.usecase.ScanState
import com.music.myusiq.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class JanitorBackgroundWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): ListenableWorker.Result {
        return try {
            removeStaleTempArt()
            val rawSongs = AndroidMusicScanner(context).scanAllSongs()
            val songs = rawSongs.map { raw ->
                Song(
                    id = raw.id,
                    title = raw.title,
                    artist = raw.artist,
                    path = raw.path,
                    duration = raw.duration,
                    albumId = raw.albumId,
                    album = raw.album,
                    genre = raw.genre,
                    dateAdded = raw.dateAdded,
                    size = raw.size
                )
            }

            if (songs.isEmpty()) return ListenableWorker.Result.success()

            val sanitizer = MetadataSanitizerUseCase()
            val fingerprinting = AudioFingerprintingUseCase()
            val matchSearch = MatchSearchUseCase()
            val scanUseCase = JanitorScanUseCase(
                downloadImage = { ctx, url -> downloadAndCacheImage(ctx, url) },
                metadataSanitizerUseCase = sanitizer,
                fingerprintingUseCase = fingerprinting,
                matchSearchUseCase = matchSearch
            )

            val scanState = scanUseCase.scanTracks(songs, context)
                .filterIsInstance<ScanState.ScanCompleted>()
                .firstOrNull()

            val results = scanState?.results ?: emptyList()
            if (results.isNotEmpty()) {
                // Persist so tapping the notification opens the review sheet
                // directly instead of re-running the entire network scan.
                com.music.myusiq.utils.JanitorResultsCache.save(context, results)
                showJanitorNotification(results.size)
            } else {
                Log.i(TAG, "Background janitor scan finished with nothing to review")
            }

            ListenableWorker.Result.success()
        } catch (e: Exception) {
            // A failure used to vanish without a trace; log it so the reason
            // (no network, unreadable folder, full disk) can be found.
            Log.e(TAG, "Background janitor scan failed", e)
            ListenableWorker.Result.failure()
        }
    }

    /** Deletes artwork files left behind by older versions or a killed run. */
    private fun removeStaleTempArt() {
        try {
            context.cacheDir.listFiles()?.forEach { file ->
                if (file.isFile && (file.name.startsWith(TEMP_ART_PREFIX) || file.name == TEMP_ART_NAME)) {
                    if (!file.delete()) Log.w(TAG, "Could not delete ${file.name}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not clean the artwork cache", e)
        }
    }

    private suspend fun downloadAndCacheImage(context: Context, imageUrl: String): Uri? {
        return withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            // One fixed file instead of one per artwork: a weekly scan used to
            // leave a new temp_art_<timestamp>.jpg in the cache for every hit.
            val tempFile = File(context.cacheDir, TEMP_ART_NAME)
            try {
                val url = URL(imageUrl)
                connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                connection.inputStream.use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                Uri.fromFile(tempFile)
            } catch (e: Exception) {
                Log.w(TAG, "Could not download artwork: $imageUrl", e)
                try {
                    if (tempFile.exists()) tempFile.delete()
                } catch (_: Exception) {
                }
                null
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun showJanitorNotification(count: Int) {
        // Without the permission the post is dropped by the system, so the
        // result would be lost without a trace. The results are already in
        // JanitorResultsCache, which the Library Janitor screen reads, so
        // skipping the notification is safe; log it so the case is visible.
        if (!canPostNotifications()) {
            Log.i(
                TAG,
                "POST_NOTIFICATIONS not granted; $count janitor results kept in the cache for the in-app review sheet",
            )
            return
        }

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = CHANNEL_ID

        val channel = NotificationChannel(
            channelId,
            context.getString(R.string.janitor_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.janitor_channel_desc)
        }
        notificationManager.createNotificationChannel(channel)

        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra("auto_start_janitor", true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_music_note_2)
            .setContentTitle(context.getString(R.string.janitor_notification_title))
            .setContentText(context.getString(R.string.janitor_notification_body, count))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        notificationManager.notify(1001, notification)
    }

    private companion object {
        const val TAG = "JanitorWorker"
        const val CHANNEL_ID = "janitor_background_channel"
        const val TEMP_ART_NAME = "janitor_temp_art.jpg"
        const val TEMP_ART_PREFIX = "temp_art_"
    }
}
