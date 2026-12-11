package com.music.myusiq.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.utils.BackupManager
import com.music.myusiq.utils.BackupMessages
import com.music.myusiq.R

class MaintenanceSettingsFragment : Fragment(R.layout.fragment_settings_maintenance) {
    private val viewModel: PlaybackViewModel by activityViewModels()

    private val createBackupLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            lifecycleScope.launch {
                val outputStream = requireContext().contentResolver.openOutputStream(it)
                if (outputStream != null) {
                    val success = BackupManager.exportBackup(requireContext(), outputStream)
                    val resId = if (success) R.string.backup_created else R.string.backup_failed
                    Toast.makeText(requireContext(), resId, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private var pendingRestoreMode = BackupManager.RestoreMode.REPLACE

    private val restoreBackupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            lifecycleScope.launch {
                val inputStream = requireContext().contentResolver.openInputStream(it)
                if (inputStream == null) {
                    Toast.makeText(requireContext(), R.string.restore_failed, Toast.LENGTH_LONG).show()
                    return@launch
                }
                val result = BackupManager.restoreBackup(
                    requireContext(),
                    inputStream,
                    mode = pendingRestoreMode,
                )
                Toast.makeText(requireContext(), BackupMessages.of(requireContext(), result), Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        val header = view.findViewById<View>(R.id.maintenanceHeader)
        header.findViewById<TextView>(R.id.tvHeaderTitle).text = getString(R.string.backup_and_maintenance)
        header.findViewById<TextView>(R.id.tvHeaderSubtitle).visibility = View.GONE
        header.findViewById<View>(R.id.btnBack).apply {
            visibility = View.VISIBLE
            setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        }

        view.findViewById<View>(R.id.rowExportData).setOnClickListener {
            createBackupLauncher.launch("myusiq_backup.json")
        }

        view.findViewById<View>(R.id.rowRestoreData).setOnClickListener {
            showRestoreModeDialog()
        }

        view.findViewById<View>(R.id.rowClearHistory).setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.clear_history_title)
                .setMessage(R.string.clear_history_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear) { _, _ ->
                    viewModel.clearPlaybackHistory()
                    Toast.makeText(requireContext(), R.string.playback_history_cleared, Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        view.findViewById<View>(R.id.rowClearLyrics)?.setOnClickListener {
            showClearLyricsOptionsDialog()
        }

        updateAppLanguageSummary()
        view.findViewById<View>(R.id.rowAppLanguage).setOnClickListener { showLanguagePicker() }

        // The Play build has no updater, so the entry is not shown there.
        view.findViewById<View>(R.id.rowCheckForUpdates)?.apply {
            if (resources.getBoolean(R.bool.updater_enabled)) {
                setOnClickListener { (activity as? MainActivity)?.inAppUpdates?.checkManually() }
            } else {
                visibility = View.GONE
            }
        }

        view.findViewById<View>(R.id.rowResetApp).setOnClickListener { showResetConfirmationDialog() }
    }

    private fun showRestoreModeDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.restore_mode_title)
            .setMessage(R.string.restore_mode_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.restore_mode_replace) { _, _ -> startRestore(BackupManager.RestoreMode.REPLACE) }
            .setNeutralButton(R.string.restore_mode_merge) { _, _ -> startRestore(BackupManager.RestoreMode.MERGE) }
            .show()
    }

    private fun startRestore(mode: BackupManager.RestoreMode) {
        pendingRestoreMode = mode
        restoreBackupLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
    }

    private fun showLanguagePicker() {
        val tags = arrayOf("", "en", "hi", "ta", "ml")
        val labels = arrayOf(
            getString(R.string.language_system_default),
            getString(R.string.language_english),
            getString(R.string.language_hindi),
            getString(R.string.language_tamil),
            getString(R.string.language_malayalam),
        )
        val checked = tags.indexOf(currentLanguageTag()).coerceAtLeast(0)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.app_language)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                // Dismiss first: AppCompat recreates the activity to apply the locale.
                dialog.dismiss()
                val tag = tags[which]
                AppCompatDelegate.setApplicationLocales(
                    if (tag.isEmpty()) {
                        LocaleListCompat.getEmptyLocaleList()
                    } else {
                        LocaleListCompat.forLanguageTags(tag)
                    }
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun currentLanguageTag(): String {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return ""
        return locales.get(0)?.language?.lowercase() ?: ""
    }

    private fun updateAppLanguageSummary() {
        val value = view?.findViewById<TextView>(R.id.tvAppLanguageValue) ?: return
        value.text = when (currentLanguageTag()) {
            "" -> getString(R.string.language_system_default)
            "en" -> getString(R.string.language_english)
            "hi" -> getString(R.string.language_hindi)
            "ta" -> getString(R.string.language_tamil)
            "ml" -> getString(R.string.language_malayalam)
            else -> getString(R.string.language_system_default)
        }
    }

    private fun showClearLyricsOptionsDialog() {
        val options = arrayOf(
            getString(R.string.clear_lyrics_option_all),
            getString(R.string.clear_lyrics_option_select),
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_row_clear_lyrics_files)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> confirmClearAllLyrics()
                    1 -> showSelectLyricsToRemoveDialog()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmClearAllLyrics() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clear_all_lyrics_title)
            .setMessage(R.string.clear_all_lyrics_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.clear_all_lyrics_button) { _, _ ->
                lifecycleScope.launch {
                    viewModel.clearAllLyrics()
                    Toast.makeText(requireContext(), R.string.local_lyrics_cleared, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun showSelectLyricsToRemoveDialog() {
        lifecycleScope.launch {
            val songsWithLyrics = viewModel.getSongsWithLyrics()
            if (songsWithLyrics.isEmpty()) {
                Toast.makeText(requireContext(), R.string.no_local_lyrics_found, Toast.LENGTH_SHORT).show()
                return@launch
            }

            val items = songsWithLyrics.map { "${it.title} - ${it.artist}" }.toTypedArray()
            val checked = BooleanArray(songsWithLyrics.size) { true }

            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.select_lyrics_to_remove)
                .setMultiChoiceItems(items, checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setPositiveButton(R.string.remove_selected) { _, _ ->
                    val selected = songsWithLyrics.filterIndexed { index, _ -> checked[index] }
                    if (selected.isNotEmpty()) {
                        lifecycleScope.launch {
                            viewModel.deleteLyricsForSongs(selected)
                            Toast.makeText(
                                requireContext(),
                                getString(R.string.lyrics_removed_count, selected.size),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun showResetConfirmationDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.reset_app_title)
            .setMessage(R.string.reset_app_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.reset_app_button) { _, _ -> executeFactoryReset() }
            .show()
    }

    private fun executeFactoryReset() {
        try {
            val activityManager = requireContext().getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            activityManager.clearApplicationUserData()
        } catch (_: Exception) {
            activity?.finishAffinity()
        }
    }
}
