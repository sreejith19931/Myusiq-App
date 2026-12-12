package com.music.myusiq.utils

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.music.myusiq.R
import kotlinx.coroutines.launch

/**
 * Sideload channel only: fetches the latest GitHub release and offers an in-place
 * update. Play builds compile the stub in `src/play` instead, so no updater code,
 * no dialog and no install permission ship in the store build.
 */
object SideloadUpdates {

    private const val TAG = "SideloadUpdates"

    private var dialogOpen = false

    /** Called from [InAppUpdates] on launch and from the Settings entry. */
    fun check(activity: AppCompatActivity, automatic: Boolean) {
        activity.lifecycleScope.launch {
            if (!automatic) toast(activity, R.string.update_checking)
            val release = GitHubUpdates.fetchLatestRelease()
            if (release == null) {
                if (!automatic) toast(activity, R.string.update_check_failed)
                return@launch
            }
            if (!GitHubUpdates.isNewerVersion(versionName(activity), release.versionName)) {
                if (!automatic) toast(activity, R.string.update_up_to_date)
                return@launch
            }
            if (dialogOpen) return@launch
            dialogOpen = true
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.update_available_title)
                .setMessage(
                    activity.getString(
                        R.string.update_available_message,
                        release.versionName,
                        release.sizeBytes / (1024L * 1024L),
                    )
                )
                .setPositiveButton(R.string.update_download) { _, _ ->
                    dialogOpen = false
                    enqueueDownload(activity, release)
                }
                .setNeutralButton(R.string.update_view_releases) { _, _ ->
                    dialogOpen = false
                    openReleasesPage(activity)
                }
                .setNegativeButton(R.string.update_later) { _, _ -> dialogOpen = false }
                .setOnDismissListener { dialogOpen = false }
                .show()
        }
    }

    /**
     * Opens the public GitHub releases page in the phone's browser. A plain
     * ACTION_VIEW intent hands the page to the browser, never to a web view.
     */
    private fun openReleasesPage(activity: AppCompatActivity) {
        try {
            activity.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(GitHubUpdates.RELEASES_URL))
            )
        } catch (e: Exception) {
            Log.w(TAG, "No browser for the releases page: ${e.message}")
            toast(activity, R.string.update_check_failed)
        }
    }

    /**
     * The download runs as WorkManager work, not in the activity scope, so closing
     * the app does not cancel it.
     */
    private fun enqueueDownload(activity: AppCompatActivity, release: GitHubUpdates.LatestRelease) {
        val request = OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                workDataOf(
                    UpdateDownloadWorker.KEY_URL to release.apkUrl,
                    UpdateDownloadWorker.KEY_SIZE to release.sizeBytes,
                )
            )
            .build()
        WorkManager.getInstance(activity.applicationContext)
            .enqueueUniqueWork(UpdateDownloadWorker.WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        toast(activity, R.string.update_installing)
    }

    private fun versionName(activity: AppCompatActivity): String = try {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    private fun toast(activity: AppCompatActivity, messageRes: Int) {
        Toast.makeText(activity, messageRes, Toast.LENGTH_SHORT).show()
    }
}
