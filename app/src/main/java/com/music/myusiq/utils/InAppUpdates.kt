package com.music.myusiq.utils

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.music.myusiq.R
import kotlinx.coroutines.launch

/**
 * Play In-App Updates integration.
 *
 * The app ships both through Google Play and as a sideloaded build, so every
 * entry point is gated on the install source: Play builds get the flexible
 * update flow and the "restart to install" prompt, while sideloaded builds
 * report that updates come from the store instead of failing silently.
 *
 * The check runs at most once per version per [AUTO_CHECK_INTERVAL_MS] so a
 * cold start does not pop the Play update sheet on every launch.
 */
class InAppUpdates(private val activity: AppCompatActivity) {

    private val manager: AppUpdateManager = AppUpdateManagerFactory.create(activity)
    private val prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var listenerRegistered = false
    private var restartPromptShown = false
    private var updateFlowStarted = false

    private val installStateListener = InstallStateUpdatedListener { state ->
        when (state.installStatus()) {
            InstallStatus.DOWNLOADED -> showRestartPrompt()
            InstallStatus.FAILED -> toast(R.string.update_failed)
            InstallStatus.CANCELED -> updateFlowStarted = false
            else -> Unit
        }
    }

    /** Called once from Activity.onCreate: auto-check for a new version. */
    fun onLaunch() {
        val now = System.currentTimeMillis()
        val versionCode = currentVersionCode()
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
        val lastVersion = prefs.getInt(KEY_LAST_VERSION, -1)
        val alreadyCheckedForThisVersion = lastVersion == versionCode
        if (alreadyCheckedForThisVersion && now - lastCheck < AUTO_CHECK_INTERVAL_MS) return

        prefs.edit {
            putLong(KEY_LAST_CHECK, now)
            putInt(KEY_LAST_VERSION, versionCode)
        }
        if (isPlayInstall()) {
            check(automatic = true)
        } else {
            checkGitHub(automatic = true)
        }
    }

    /**
     * Called from Activity.onResume: resumes an interrupted immediate update and
     * restores the restart prompt if a flexible update finished while away.
     */
    fun onResume() {
        if (!isPlayInstall()) return
        registerListener()
        manager.appUpdateInfo.addOnSuccessListener { info ->
            when {
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS ->
                    startUpdate(info, AppUpdateType.IMMEDIATE)
                info.installStatus() == InstallStatus.DOWNLOADED -> showRestartPrompt()
            }
        }.addOnFailureListener { /* Play services unavailable; stay silent on resume. */ }
    }

    /** Called from Activity.onDestroy to release the Play Core listener. */
    fun onDestroy() {
        if (listenerRegistered) {
            manager.unregisterListener(installStateListener)
            listenerRegistered = false
        }
    }

    /** Called from Activity.onActivityResult for the update flow request code. */
    fun onActivityResult(requestCode: Int, resultCode: Int) {
        if (requestCode != UPDATE_REQUEST_CODE) return
        if (resultCode != Activity.RESULT_OK) {
            updateFlowStarted = false
            toast(R.string.update_postponed)
        }
    }

    /** Settings entry: check now and start the flexible update flow when available. */
    fun checkManually() {
        if (isPlayInstall()) {
            check(automatic = false)
        } else {
            checkGitHub(automatic = false)
        }
    }

    /**
     * Sideloaded builds: fetch the latest GitHub release and offer an in-place
     * update streamed through the system PackageInstaller.
     */
    private fun checkGitHub(automatic: Boolean) {
        val context = activity
        activity.lifecycleScope.launch {
            if (!automatic) toast(R.string.update_checking)
            val release = GitHubUpdates.fetchLatestRelease()
            if (release == null) {
                if (!automatic) toast(R.string.update_check_failed)
                return@launch
            }
            if (!GitHubUpdates.isNewerVersion(currentVersionName(), release.versionName)) {
                if (!automatic) toast(R.string.update_up_to_date)
                return@launch
            }
            if (updateFlowStarted) return@launch
            updateFlowStarted = true
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.update_available_title)
                .setMessage(context.getString(R.string.update_available_message, release.versionName, release.sizeBytes / (1024L * 1024L)))
                .setPositiveButton(R.string.update_download) { _, _ ->
                    toast(R.string.update_installing)
                    context.lifecycleScope.launch {
                        val ok = GitHubUpdates.downloadAndInstall(context, release)
                        updateFlowStarted = false
                        if (!ok) toast(R.string.update_failed)
                    }
                }
                .setNegativeButton(R.string.update_later) { _, _ -> updateFlowStarted = false }
                .setOnDismissListener { updateFlowStarted = false }
                .show()
        }
    }

    private fun check(automatic: Boolean) {
        registerListener()
        manager.appUpdateInfo.addOnSuccessListener { info ->
            val updateAvailable =
                info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                    info.availableVersionCode() > currentVersionCode()
            when {
                updateAvailable && info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) ->
                    startUpdate(info, AppUpdateType.FLEXIBLE)
                updateAvailable && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) ->
                    startUpdate(info, AppUpdateType.IMMEDIATE)
                updateAvailable -> toast(R.string.update_unavailable)
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS ->
                    startUpdate(info, AppUpdateType.IMMEDIATE)
                automatic -> Unit // Silent when nothing to install on launch.
                else -> toast(R.string.update_up_to_date)
            }
        }.addOnFailureListener {
            if (!automatic) toast(R.string.update_check_failed)
        }
    }

    private fun startUpdate(
        info: com.google.android.play.core.appupdate.AppUpdateInfo,
        updateType: Int,
    ) {
        if (updateFlowStarted) return
        updateFlowStarted = true
        val options = AppUpdateOptions.newBuilder(updateType)
            .setAllowAssetPackDeletion(true)
            .build()
        try {
            manager.startUpdateFlowForResult(info, activity, options, UPDATE_REQUEST_CODE)
        } catch (_: Exception) {
            updateFlowStarted = false
            toast(R.string.update_failed)
        }
    }

    private fun showRestartPrompt() {
        if (restartPromptShown || activity.isFinishing || activity.isDestroyed) return
        restartPromptShown = true
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.update_downloaded_title)
            .setMessage(R.string.update_downloaded_message)
            .setPositiveButton(R.string.update_restart_now) { _, _ ->
                manager.completeUpdate()
            }
            .setNegativeButton(R.string.update_later, null)
            .setOnDismissListener { restartPromptShown = false }
            .show()
    }

    private fun registerListener() {
        if (listenerRegistered) return
        manager.registerListener(installStateListener)
        listenerRegistered = true
    }

    private fun isPlayInstall(): Boolean {
        val installer = try {
            val pm: PackageManager = activity.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(activity.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(activity.packageName)
            }
        } catch (_: Exception) {
            null
        }
        return installer == PLAY_STORE_PACKAGE
    }

    @Suppress("DEPRECATION")
    private fun currentVersionCode(): Int = try {
        val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            info.versionCode
        }
    } catch (_: Exception) {
        0
    }

    private fun currentVersionName(): String = try {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(activity, messageRes, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val UPDATE_REQUEST_CODE = 4401
        private const val PLAY_STORE_PACKAGE = "com.android.vending"
        private const val PREFS_NAME = "app_update_prefs"
        private const val KEY_LAST_CHECK = "last_check_ms"
        private const val KEY_LAST_VERSION = "last_version_code"
        private const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    }
}
