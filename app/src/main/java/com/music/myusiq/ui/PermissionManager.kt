package com.music.myusiq.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * Asks for the runtime permissions and reports every answer back, so the UI can
 * explain a refusal and offer the app settings page.
 */
class PermissionManager(private val activity: AppCompatActivity) {

    var onStoragePermissionGranted: (() -> Unit)? = null
    var onStoragePermissionDenied: (() -> Unit)? = null
    var onNotificationPermissionResult: ((Boolean) -> Unit)? = null
    var onAudioPermissionResult: ((Boolean) -> Unit)? = null

    val storagePermissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        if (isGranted) onStoragePermissionGranted?.invoke() else onStoragePermissionDenied?.invoke()
    }

    val notificationPermissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        onNotificationPermissionResult?.invoke(isGranted)
    }

    val audioPermissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val granted = results.isNotEmpty() && results.values.all { it }
        onAudioPermissionResult?.invoke(granted)
    }

    fun mediaPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun checkAndRequestStoragePermission() {
        val permission = mediaPermission()
        if (ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED) {
            onStoragePermissionGranted?.invoke()
        } else {
            storagePermissionLauncher.launch(permission)
        }
    }

    fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun checkNotificationPermission() {
        if (hasNotificationPermission()) {
            onNotificationPermissionResult?.invoke(true)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun checkAndRequestAudioPermission() {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            onAudioPermissionResult?.invoke(true)
        } else {
            audioPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    /** False when Android will no longer show the dialog: the user must use Settings. */
    fun canAskAgain(permission: String): Boolean =
        ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)

    fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", activity.packageName, null),
        )
        activity.startActivity(intent)
    }
}
