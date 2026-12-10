package com.music.myusiq.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.card.MaterialCardView
import com.music.myusiq.R
import com.music.myusiq.databinding.FragmentSetupPermissionBinding
import com.music.myusiq.utils.ThemeUtils

class SetupPermissionFragment : Fragment(R.layout.fragment_setup_permission) {
    private var _binding: FragmentSetupPermissionBinding? = null
    private val binding get() = _binding!!

    /**
     * Android shows no dialog once the user refuses twice. This flag tells a
     * "never asked" refusal apart from a "don't ask again" one, so the screen
     * can offer the app settings page instead of a dead button.
     */
    private val setupPrefs by lazy {
        requireContext().getSharedPreferences("setup_permissions", android.content.Context.MODE_PRIVATE)
    }

    private var hasAskedOnce: Boolean
        get() = setupPrefs.getBoolean("asked_once", false)
        set(value) {
            setupPrefs.edit().putBoolean("asked_once", value).apply()
        }

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(requireContext(), permission) == PackageManager.PERMISSION_GRANTED

    /** True only after a refusal that Android will not show again. */
    private fun isBlocked(permission: String): Boolean =
        !isGranted(permission) &&
            hasAskedOnce &&
            !ActivityCompat.shouldShowRequestPermissionRationale(requireActivity(), permission)

    private fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", requireContext().packageName, null),
        )
        startActivity(intent)
    }

    private fun getMediaPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun getAllPermissions(): Array<String> {
        val permissions = mutableListOf(getMediaPermission())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        return permissions.toTypedArray()
    }

    private val requestMultiplePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        refreshAndNotify()
    }

    private val requestMediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        refreshAndNotify()
    }

    private val requestNotifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        refreshAndNotify()
    }

    private val requestBtPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        refreshAndNotify()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentSetupPermissionBinding.bind(view)

        binding.cardMedia.setOnClickListener {
            if (!checkStoragePermission()) {
                if (isBlocked(getMediaPermission())) {
                    openAppSettings()
                } else {
                    hasAskedOnce = true
                    requestMediaPermissionLauncher.launch(getMediaPermission())
                }
            }
        }

        binding.cardNotif.setOnClickListener {
            if (!checkNotificationPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (isBlocked(Manifest.permission.POST_NOTIFICATIONS)) {
                    openAppSettings()
                } else {
                    hasAskedOnce = true
                    requestNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

        binding.cardBluetooth.setOnClickListener {
            if (!checkBluetoothPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (isBlocked(Manifest.permission.BLUETOOTH_CONNECT)) {
                    openAppSettings()
                } else {
                    hasAskedOnce = true
                    requestBtPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }
            }
        }

        binding.btnOpenSettings.setOnClickListener { openAppSettings() }

        binding.btnGrantPermission.setOnClickListener {
            val ungranted = getAllPermissions().filter { perm ->
                ContextCompat.checkSelfPermission(requireContext(), perm) != PackageManager.PERMISSION_GRANTED
            }
            if (ungranted.isEmpty()) {
                refreshAndNotify()
                return@setOnClickListener
            }
            val anyBlocked = ungranted.any { isBlocked(it) }
            if (anyBlocked) {
                openAppSettings()
                return@setOnClickListener
            }
            hasAskedOnce = true
            requestMultiplePermissionsLauncher.launch(ungranted.toTypedArray())
        }

        refreshAndNotify()
    }

    override fun onResume() {
        super.onResume()
        refreshAndNotify()
    }

    private fun checkStoragePermission(): Boolean {
        return ContextCompat.checkSelfPermission(requireContext(), getMediaPermission()) == PackageManager.PERMISSION_GRANTED
    }

    private fun checkNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun checkBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun checkCorePermissions(): Boolean {
        return checkStoragePermission() && checkNotificationPermission()
    }

    private fun refreshAndNotify() {
        val storageGranted = checkStoragePermission()
        val notifGranted = checkNotificationPermission()
        val btGranted = checkBluetoothPermission()
        val coreGranted = checkCorePermissions()

        updateCardStatus(binding.cardMedia, binding.tvMediaTitle, binding.tvMediaDesc, binding.tvStatusMedia, storageGranted)
        updateCardStatus(binding.cardNotif, binding.tvNotifTitle, binding.tvNotifDesc, binding.tvStatusNotif, notifGranted)
        updateCardStatus(binding.cardBluetooth, binding.tvBtTitle, binding.tvBtDesc, binding.tvStatusBt, btGranted)

        val storageBlocked = isBlocked(getMediaPermission())
        val anyBlocked = storageBlocked ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && isBlocked(Manifest.permission.POST_NOTIFICATIONS)) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isBlocked(Manifest.permission.BLUETOOTH_CONNECT))

        // A blocked permission has no dialog left, so the screen shows the way
        // out instead of a button that does nothing.
        binding.btnOpenSettings.visibility = if (anyBlocked) View.VISIBLE else View.GONE
        binding.tvPermissionHint.visibility = if (anyBlocked) View.VISIBLE else View.GONE
        binding.btnGrantPermission.isEnabled = !storageBlocked

        if (coreGranted) {
            val primaryContainer = ThemeUtils.getThemeColor(
                requireContext(),
                com.google.android.material.R.attr.colorPrimaryContainer,
            )
            val onPrimaryContainer = ThemeUtils.getThemeColor(
                requireContext(),
                com.google.android.material.R.attr.colorOnPrimaryContainer,
            )
            val strokeGreen = ThemeUtils.getThemeColor(requireContext(), androidx.appcompat.R.attr.colorPrimary)

            binding.btnGrantPermission.text = getString(R.string.permission_verified)
            binding.btnGrantPermission.setIconResource(R.drawable.ic_check)
            binding.btnGrantPermission.backgroundTintList = ColorStateList.valueOf(primaryContainer)
            binding.btnGrantPermission.setTextColor(onPrimaryContainer)
            binding.btnGrantPermission.iconTint = ColorStateList.valueOf(onPrimaryContainer)
            binding.btnGrantPermission.setStrokeColor(ColorStateList.valueOf(strokeGreen))
            binding.btnGrantPermission.strokeWidth = 2
        } else {
            val primaryColor = ThemeUtils.getThemeColor(requireContext(), androidx.appcompat.R.attr.colorPrimary)
            val onPrimaryColor = ThemeUtils.getThemeColor(requireContext(), com.google.android.material.R.attr.colorOnPrimary)

            binding.btnGrantPermission.text = getString(R.string.grant_access)
            binding.btnGrantPermission.setIconResource(0)
            binding.btnGrantPermission.backgroundTintList = ColorStateList.valueOf(primaryColor)
            binding.btnGrantPermission.setTextColor(if (onPrimaryColor != 0) onPrimaryColor else Color.WHITE)
            binding.btnGrantPermission.iconTint = null
            binding.btnGrantPermission.strokeWidth = 0
            if (storageBlocked) {
                binding.btnGrantPermission.text = getString(R.string.perm_status_blocked)
            }
        }

        (activity as? SetupActivity)?.onPermissionChanged(coreGranted)
    }

    private fun updateCardStatus(
        card: MaterialCardView,
        titleTv: TextView,
        descTv: TextView,
        statusTv: TextView,
        isGranted: Boolean
    ) {
        val ctx = requireContext()
        // Theme colours, not literals: the old palette ignored the selected
        // theme and 55 % text failed the contrast check in both modes.
        val primary = ThemeUtils.getThemeColor(ctx, androidx.appcompat.R.attr.colorPrimary)
        val primaryContainer = ThemeUtils.getThemeColor(ctx, com.google.android.material.R.attr.colorPrimaryContainer)
        val onPrimaryContainer = ThemeUtils.getThemeColor(ctx, com.google.android.material.R.attr.colorOnPrimaryContainer)
        val surfaceVariant = ThemeUtils.getThemeColor(ctx, com.google.android.material.R.attr.colorSurfaceVariant)
        val onSurface = ThemeUtils.getThemeColor(ctx, com.google.android.material.R.attr.colorOnSurface)
        val onSurfaceVariant = ThemeUtils.getThemeColor(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant)
        val outline = ThemeUtils.getThemeColor(ctx, com.google.android.material.R.attr.colorOutline)

        card.alpha = 1.0f
        if (isGranted) {
            card.setCardBackgroundColor(primaryContainer)
            card.strokeColor = primary
            titleTv.setTextColor(onPrimaryContainer)
            descTv.setTextColor(onPrimaryContainer)
            statusTv.setTextColor(onPrimaryContainer)
            statusTv.text = getString(R.string.perm_status_granted)
            titleTv.setTypeface(null, Typeface.BOLD)
            descTv.setTypeface(null, Typeface.NORMAL)
        } else {
            card.setCardBackgroundColor(surfaceVariant)
            card.strokeColor = outline
            titleTv.setTextColor(onSurface)
            descTv.setTextColor(onSurfaceVariant)
            statusTv.setTextColor(onSurfaceVariant)
            statusTv.text = getString(R.string.perm_status_denied)
            titleTv.setTypeface(null, Typeface.NORMAL)
            descTv.setTypeface(null, Typeface.NORMAL)
        }
        statusTv.visibility = View.VISIBLE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
