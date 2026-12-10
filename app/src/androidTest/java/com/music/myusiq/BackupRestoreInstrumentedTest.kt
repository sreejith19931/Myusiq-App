package com.music.myusiq

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.myusiq.utils.BackupManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Restores a legacy backup file through the app's own path, on a device. */
@RunWith(AndroidJUnit4::class)
class BackupRestoreInstrumentedTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val assets get() = InstrumentationRegistry.getInstrumentation().context.assets

    @Test
    fun legacyBackupRestores() = runBlocking {
        val bytes = assets.open("legacy_backup.json").use { it.readBytes() }

        val result = BackupManager.restoreBackup(
            context,
            bytes.inputStream(),
            mode = BackupManager.RestoreMode.REPLACE,
        )
        println("LEGACY RESTORE RESULT: $result")

        assertTrue("restore failed: $result", result is BackupManager.RestoreResult.Success)
        result as BackupManager.RestoreResult.Success
        assertEquals(1, result.playlists)
        assertEquals(1, result.favorites)
        assertEquals(2, result.historyEntries)
    }

    @Test
    fun newFormatBackupRestores() = runBlocking {
        val payload = com.music.myusiq.utils.backup.BackupPayload(
            appVersion = "test",
            playlists = listOf(
                com.music.myusiq.utils.backup.BackupPlaylist(
                    name = "Round Trip",
                    tracks = listOf(com.music.myusiq.utils.backup.BackupPlaylistTrack("7848", 0)),
                )
            ),
            tracks = listOf(
                com.music.myusiq.utils.backup.BackupTrack(id = "7848", title = "First Song", isFavorite = true)
            ),
            history = listOf(
                com.music.myusiq.utils.backup.BackupHistory(songId = "7848", title = "First Song", timestamp = 1L)
            ),
            prefs = listOf(
                com.music.myusiq.utils.backup.BackupPref("track_sort_order", "string", "ALPHABETICAL")
            ),
        )
        val json = com.music.myusiq.utils.backup.BackupCodec.encode(payload)

        val result = BackupManager.restoreBackup(
            context,
            json.byteInputStream(),
            mode = BackupManager.RestoreMode.REPLACE,
        )
        println("NEW FORMAT RESTORE RESULT: $result")
        assertTrue("restore failed: $result", result is BackupManager.RestoreResult.Success)
        result as BackupManager.RestoreResult.Success
        assertEquals(1, result.playlists)
        assertEquals(1, result.favorites)
    }

    @Test
    fun badFileGivesAMessageNotACrash() = runBlocking {
        val result = BackupManager.restoreBackup(
            context,
            "this is not a backup".byteInputStream(),
            mode = BackupManager.RestoreMode.REPLACE,
        )
        println("BAD FILE RESULT: $result")
        assertTrue("wrong result: $result", result is BackupManager.RestoreResult.NotABackup)
    }

    @Test
    fun legacyBackupRestoresTwiceInARow() = runBlocking {
        val bytes = assets.open("legacy_backup.json").use { it.readBytes() }
        val first = BackupManager.restoreBackup(context, bytes.inputStream(), mode = BackupManager.RestoreMode.REPLACE)
        println("FIRST RESTORE: $first")
        val second = BackupManager.restoreBackup(context, bytes.inputStream(), mode = BackupManager.RestoreMode.REPLACE)
        println("SECOND RESTORE: $second")
        assertTrue("second restore failed: $second", second is BackupManager.RestoreResult.Success)
    }
}
