package com.music.myusiq.utils

import android.content.Context
import androidx.core.content.edit
import com.music.myusiq.data.platform.ScannerCache

class FolderPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("music_player_folders", Context.MODE_PRIVATE)

    /**
     * Every folder choice changes what a scan returns, so the 10 second scan
     * cache must go with it. Without this the user adds a folder and still
     * sees the old library until the cache expires.
     */
    private fun invalidateScanCache() {
        ScannerCache.invalidate()
    }

    companion object {
        private const val KEY_ALLOWED_URIS = "scannable_folder_uris"
        private const val KEY_BLACKLISTED_PATHS = "blacklisted_folder_paths"
        private const val KEY_SCAN_MODE = "folder_scan_mode"
        private const val KEY_EXCLUDE_VOICE_NOTES = "exclude_voice_notes"
        private const val KEY_EXCLUDE_MESSAGING = "exclude_messaging"
        private const val KEY_EXCLUDE_RINGTONES = "exclude_ringtones"
        private const val KEY_SETUP_FOLDERS_INITIALIZED = "setup_folders_initialized"
        private const val KEY_SCANALL_COMMITTED = "scanall_selection_committed"

        const val SCAN_MODE_ALL = "SCAN_ALL"
        const val SCAN_MODE_WHITELIST = "WHITELIST_ONLY"
    }

    fun isSetupFoldersInitialized(): Boolean {
        return prefs.getBoolean(KEY_SETUP_FOLDERS_INITIALIZED, false)
    }

    fun setSetupFoldersInitialized(initialized: Boolean) {
        prefs.edit { putBoolean(KEY_SETUP_FOLDERS_INITIALIZED, initialized) }
    }

    fun getScanMode(): String {
        return prefs.getString(KEY_SCAN_MODE, SCAN_MODE_ALL) ?: SCAN_MODE_ALL
    }

    /** True once a scan-all selection snapshot has been committed to prefs. */
    fun isScanAllCommitted(): Boolean {
        return prefs.getBoolean(KEY_SCANALL_COMMITTED, false)
    }

    fun setScanAllCommitted() {
        prefs.edit { putBoolean(KEY_SCANALL_COMMITTED, true) }
    }

    /**
     * True when the user has ever configured folder inclusion: an explicit
     * scan-mode choice, whitelist entries, blacklist exclusions, or a
     * committed scan-all selection. Untouched installs return false, which
     * drives the "everything deselected" setup default.
     */
    fun hasAnyFolderConfiguration(): Boolean {
        return prefs.contains(KEY_SCAN_MODE) ||
            getAllowedFolderUris().isNotEmpty() ||
            getBlacklistedFolderPaths().isNotEmpty() ||
            isScanAllCommitted()
    }

    fun setScanMode(mode: String) {
        prefs.edit { putString(KEY_SCAN_MODE, mode) }
        invalidateScanCache()
    }

    fun isExcludeVoiceNotesEnabled(): Boolean {
        return prefs.getBoolean(KEY_EXCLUDE_VOICE_NOTES, false)
    }

    fun setExcludeVoiceNotesEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_EXCLUDE_VOICE_NOTES, enabled) }
        invalidateScanCache()
    }

    fun isExcludeMessagingEnabled(): Boolean {
        return prefs.getBoolean(KEY_EXCLUDE_MESSAGING, false)
    }

    fun setExcludeMessagingEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_EXCLUDE_MESSAGING, enabled) }
        invalidateScanCache()
    }

    fun isExcludeRingtonesEnabled(): Boolean {
        return prefs.getBoolean(KEY_EXCLUDE_RINGTONES, false)
    }

    fun setExcludeRingtonesEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_EXCLUDE_RINGTONES, enabled) }
        invalidateScanCache()
    }

    fun getAllowedFolderUris(): Set<String> {
        return prefs.getStringSet(KEY_ALLOWED_URIS, emptySet()) ?: emptySet()
    }

    fun addAllowedFolderUri(uriString: String) {
        val current = getAllowedFolderUris().toMutableSet()
        current.add(uriString)
        prefs.edit { putStringSet(KEY_ALLOWED_URIS, current) }
        invalidateScanCache()
    }

    fun removeAllowedFolderUri(uriString: String) {
        val current = getAllowedFolderUris().toMutableSet()
        current.remove(uriString)
        prefs.edit { putStringSet(KEY_ALLOWED_URIS, current) }
        invalidateScanCache()
    }

    fun clearAllowedFolderUris() {
        prefs.edit { remove(KEY_ALLOWED_URIS) }
        invalidateScanCache()
    }

    fun getBlacklistedFolderPaths(): Set<String> {
        return prefs.getStringSet(KEY_BLACKLISTED_PATHS, emptySet()) ?: emptySet()
    }

    fun setBlacklistedFolderPaths(paths: Set<String>) {
        prefs.edit { putStringSet(KEY_BLACKLISTED_PATHS, paths) }
        invalidateScanCache()
    }

    fun toggleFolderBlacklist(absolutePath: String, isIncluded: Boolean) {
        val current = getBlacklistedFolderPaths().toMutableSet()
        if (isIncluded) {
            current.remove(absolutePath) // If included, remove from blacklist
        } else {
            current.add(absolutePath)    // If excluded, add to blacklist
        }
        prefs.edit { putStringSet(KEY_BLACKLISTED_PATHS, current) }
        invalidateScanCache()
    }
}
