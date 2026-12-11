package com.music.myusiq.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.music.myusiq.R

/**
 * Downloads the GitHub APK and hands it to the system installer.
 *
 * WorkManager owns the job, so leaving the app, closing the dialog or losing the
 * activity no longer cancels the download. The APK still goes straight into a
 * PackageInstaller session and never touches storage.
 */
class UpdateDownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val size = inputData.getLong(KEY_SIZE, 0L)
        val handedToInstaller = GitHubUpdates.downloadAndInstall(applicationContext, url, size)
        if (!handedToInstaller) toast(R.string.update_failed)
        return if (handedToInstaller) Result.success() else Result.failure()
    }

    private fun toast(messageRes: Int) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(applicationContext, messageRes, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val KEY_URL = "apk_url"
        const val KEY_SIZE = "apk_size"
        const val WORK_NAME = "myusiq_update_download"
    }
}
