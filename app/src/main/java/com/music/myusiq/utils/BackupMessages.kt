package com.music.myusiq.utils

import android.content.Context
import com.music.myusiq.R

/** One place that turns a restore result into text for the user. */
object BackupMessages {

    fun of(context: Context, result: BackupManager.RestoreResult): String = when (result) {
        is BackupManager.RestoreResult.Success -> context.getString(
            R.string.restore_successful_count,
            result.playlists,
            result.favorites,
            result.historyEntries,
        )
        BackupManager.RestoreResult.PasswordRequired -> context.getString(R.string.restore_password_required)
        BackupManager.RestoreResult.WrongPassword -> context.getString(R.string.restore_wrong_password)
        BackupManager.RestoreResult.NotABackup -> context.getString(R.string.restore_not_a_backup)
        is BackupManager.RestoreResult.Failed -> context.getString(R.string.restore_failed_with_reason, result.message)
    }
}
