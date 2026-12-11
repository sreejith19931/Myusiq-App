package com.music.myusiq.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-update channel for builds installed outside Google Play (the GitHub
 * releases distribution). Fetches the latest tagged release, compares semantic
 * versions, and streams the APK straight into a PackageInstaller session so the
 * OS handles signature verification and the one-tap update confirmation. The
 * APK never touches shared storage and the app never writes it to disk.
 *
 * Builds installed by Play never reach this object: [InAppUpdates] routes those
 * to the Play update API, keeping the Play-distributed app inside Google's own
 * update mechanism (Play policy) while sideloaded builds update in place.
 */
object GitHubUpdates {
    private const val TAG = "GitHubUpdates"
    const val REPO = "sreejith19931/Myusiq-App"
    private const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"

    data class LatestRelease(
        val tagName: String,
        val versionName: String,
        val apkUrl: String,
        val sizeBytes: Long,
    )

    /**
     * True when [latest] (a "vX.Y.Z" tag) describes a version strictly newer
     * than the [current] versionName. Pure logic, unit-tested.
     */
    fun isNewerVersion(current: String, latest: String): Boolean {
        val a = versionComponents(current) ?: return false
        val b = versionComponents(latest) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val l = a.getOrElse(i) { 0 }
            val r = b.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    /** "v1.9.1" / "1.9.1" -> [1, 9, 1]; null when it is not a clean version. */
    private fun versionComponents(version: String): List<Int>? {
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
        if (cleaned.isEmpty() || !Regex("""^\d+(\.\d+)*$""").matches(cleaned)) return null
        return cleaned.split('.').map { it.toInt() }
    }

    /** Fetches the latest non-prerelease GitHub release, or null on any failure. */
    suspend fun fetchLatestRelease(): LatestRelease? = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            if (connection.responseCode != 200) return@withContext null
            connection.inputStream.bufferedReader().use { reader ->
                val root = com.google.gson.JsonParser.parseReader(reader).asJsonObject
                val tag = root.get("tag_name")?.asString ?: return@withContext null
                val assets = root.getAsJsonArray("assets") ?: return@withContext null
                val apk = assets.firstOrNull { asset ->
                    val name = asset.asJsonObject.get("name")?.asString ?: ""
                    name.endsWith(".apk", ignoreCase = true) &&
                        !name.contains("wear", ignoreCase = true)
                }?.asJsonObject ?: return@withContext null
                val url = apk.get("browser_download_url")?.asString ?: return@withContext null
                val size = apk.get("size")?.asLong ?: 0L
                LatestRelease(tag, tag.removePrefix("v"), url, size)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Release check failed: ${e.message}")
            null
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Streams [release]'s APK into a PackageInstaller session and hands the
     * install confirmation to the user. Returns false when the download or the
     * session could not be started.
     */
    suspend fun downloadAndInstall(
        context: Context,
        release: LatestRelease,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Boolean = withContext(Dispatchers.IO) {
        var session: PackageInstaller.Session? = null
        var connection: HttpURLConnection? = null
        try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            )
            val sessionId = installer.createSession(params)
            session = installer.openSession(sessionId)

            connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            connection.inputStream.use { input ->
                session.openWrite("myusiq_update", 0, release.sizeBytes).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        total += read
                        onProgress(total, release.sizeBytes)
                    }
                    session.fsync(output)
                }
            }

            val intent = Intent(context, UpdateStatusReceiver::class.java)
            // PackageInstaller fills the status extras, and the confirm intent for
            // STATUS_PENDING_USER_ACTION, into this PendingIntent. It must be mutable:
            // an immutable receiver drops those extras on Android 12-14 and makes
            // commit() throw on Android 15+ (targetSdk 37).
            val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntentHelper.FLAG_MUTABLE
            } else 0
            val pending = android.app.PendingIntent.getBroadcast(
                context,
                sessionId,
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or flag,
            )
            session.commit(pending.intentSender)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Update install failed: ${e.message}", e)
            runCatching { session?.abandon() }
            false
        } finally {
            connection?.disconnect()
        }
    }

    /** Relays the session result to the user; registered only while pending. */
    class UpdateStatusReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    confirm?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    confirm?.let { context.startActivity(it) }
                }
                else -> Unit // Failure surfaces from the system install UI.
            }
        }
    }
}

/** Kept separate so the receiver code stays compile-clean across API levels. */
private object PendingIntentHelper {
    const val FLAG_MUTABLE = android.app.PendingIntent.FLAG_MUTABLE
}
