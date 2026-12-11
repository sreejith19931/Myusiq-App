package com.music.myusiq.utils

import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.music.myusiq.R
import kotlinx.coroutines.launch

/**
 * Sideload channel only: fetches the latest GitHub release and offers an in-place
 * update. Play builds compile the stub in `src/play` instead, so no updater code,
 * no dialog and no install permission ship in the store build.
 */
object SideloadUpdates {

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
                    toast(activity, R.string.update_installing)
                    activity.lifecycleScope.launch {
                        val ok = GitHubUpdates.downloadAndInstall(activity, release)
                        dialogOpen = false
                        if (!ok) toast(activity, R.string.update_failed)
                    }
                }
                .setNegativeButton(R.string.update_later) { _, _ -> dialogOpen = false }
                .setOnDismissListener { dialogOpen = false }
                .show()
        }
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
