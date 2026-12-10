package com.music.myusiq

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.music.myusiq.data.AppDatabase
import com.music.myusiq.data.LibrarySchema
import com.music.myusiq.data.SchemaSession
import java.io.File

/**
 * Opens the single Room instance.
 *
 * Two rules:
 *  1. Never drop user tables. Room's destructive fallback is deliberately not
 *     registered: a failed migration must not erase playlists, favorites or
 *     edited tags.
 *  2. If Room still cannot open the file (corrupt file, unknown schema hash
 *     from an old internal build), the file is *moved aside* — not deleted —
 *     to `music_player_database.recovery-<timestamp>` and a fresh database is
 *     created. The notice is recorded so the UI can tell the user where the
 *     old copy went.
 */
object DatabaseProvider {

    private const val TAG = "DatabaseProvider"
    const val DATABASE_NAME = "music_player_database"

    private const val RECOVERY_PREFS = "db_recovery_prefs"
    private const val KEY_LAST_RECOVERY_AT = "last_recovery_at"
    private const val KEY_LAST_RECOVERY_FILE = "last_recovery_file"

    @Volatile
    private var INSTANCE: AppDatabase? = null

    /** Adapts Android's [SupportSQLiteDatabase] to the testable [SchemaSession]. */
    internal class SupportSchemaSession(private val db: SupportSQLiteDatabase) : SchemaSession {
        override fun exec(sql: String) = db.execSQL(sql)

        override fun tableExists(table: String): Boolean {
            db.query("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { cursor ->
                return cursor.count > 0
            }
        }

        override fun columnExists(table: String, column: String): Boolean {
            db.query("PRAGMA table_info(`$table`)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                if (nameIndex == -1) return false
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameIndex) == column) return true
                }
            }
            return false
        }
    }

    /** Kept for callers that still pass a raw database (schema repair helper). */
    fun ensureSchemaIntegrity(db: SupportSQLiteDatabase) {
        LibrarySchema.ensureSchemaIntegrity(SupportSchemaSession(db))
    }

    /** 1..12 → 18 catch-up: repair the old shape, then run the real steps. */
    private fun catchUpMigration(startVersion: Int) = object : Migration(startVersion, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            LibrarySchema.migrateTo18(SupportSchemaSession(db))
        }
    }

    val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            LibrarySchema.ensureSchemaIntegrity(SupportSchemaSession(db))
        }
    }

    val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            LibrarySchema.migrate14to15(SupportSchemaSession(db))
        }
    }

    val MIGRATION_15_16 = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            LibrarySchema.migrate15to16(SupportSchemaSession(db))
        }
    }

    val MIGRATION_16_17 = object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            LibrarySchema.migrate16to17(SupportSchemaSession(db))
        }
    }

    val MIGRATION_17_18 = object : Migration(17, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            LibrarySchema.migrate17to18(SupportSchemaSession(db))
        }
    }

    /** 18 → 19 drops the unused `songs` table. */
    val MIGRATION_18_19 = object : Migration(18, 19) {
        override fun migrate(db: SupportSQLiteDatabase) {
            LibrarySchema.migrate18to19(SupportSchemaSession(db))
        }
    }

    private val ORDERED_MIGRATIONS: Array<Migration> by lazy {
        val legacy = (1..12).map { startVersion -> catchUpMigration(startVersion) }
        (legacy + MIGRATION_13_14 + MIGRATION_14_15 + MIGRATION_15_16 + MIGRATION_16_17 + MIGRATION_17_18 + MIGRATION_18_19)
            .toTypedArray()
    }

    fun getDatabase(context: Context): AppDatabase {
        INSTANCE?.let { return it }
        return synchronized(this) {
            INSTANCE ?: openOrRecover(context.applicationContext).also { INSTANCE = it }
        }
    }

    private fun build(context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, DATABASE_NAME)
            .addMigrations(*ORDERED_MIGRATIONS)
            .build()

    /**
     * Opens the database, forcing the migration to run now so a failure is
     * caught here instead of at the first query.
     */
    private fun openOrRecover(context: Context): AppDatabase {
        val first = build(context)
        return try {
            first.openHelper.writableDatabase
            first
        } catch (e: Exception) {
            Log.e(TAG, "Could not open $DATABASE_NAME; keeping the old file for recovery", e)
            runCatching { first.close() }
            val recoveryFile = quarantine(context)
            if (recoveryFile != null) {
                // A stale -wal/-shm without its main file confuses SQLite.
                deleteSidecars(context)
            }
            val fresh = build(context)
            fresh.openHelper.writableDatabase
            fresh
        }
    }

    /**
     * Moves the unreadable database and its journal files next to the original
     * name. Nothing is deleted, so support can still recover playlists.
     */
    private fun quarantine(context: Context): File? {
        val dbFile = context.getDatabasePath(DATABASE_NAME)
        val dir = dbFile.parentFile ?: return null
        val stamp = System.currentTimeMillis()
        var moved: File? = null

        for (suffix in listOf("", "-wal", "-shm", "-journal")) {
            val source = File(dir, DATABASE_NAME + suffix)
            if (!source.exists()) continue
            val target = File(dir, "$DATABASE_NAME.recovery-$stamp$suffix")
            val ok = runCatching { source.renameTo(target) }.getOrDefault(false)
            if (!ok) {
                // Rename can fail across volumes; copy then remove the original.
                runCatching {
                    source.copyTo(target, overwrite = true)
                    source.delete()
                }
            }
            if (suffix.isEmpty()) moved = target
        }

        if (moved != null) {
            context.getSharedPreferences(RECOVERY_PREFS, Context.MODE_PRIVATE).edit()
                .putLong(KEY_LAST_RECOVERY_AT, stamp)
                .putString(KEY_LAST_RECOVERY_FILE, moved!!.absolutePath)
                .apply()
        }
        return moved
    }

    private fun deleteSidecars(context: Context) {
        val dbFile = context.getDatabasePath(DATABASE_NAME)
        val dir = dbFile.parentFile ?: return
        for (suffix in listOf("-wal", "-shm", "-journal")) {
            runCatching { File(dir, DATABASE_NAME + suffix).delete() }
        }
    }

    /**
     * Returns the recovery file path once, then clears the notice. The caller
     * (MainActivity) shows it so a reset is never silent.
     */
    fun consumeRecoveryNotice(context: Context): String? {
        val prefs = context.getSharedPreferences(RECOVERY_PREFS, Context.MODE_PRIVATE)
        val path = prefs.getString(KEY_LAST_RECOVERY_FILE, null) ?: return null
        prefs.edit().remove(KEY_LAST_RECOVERY_FILE).apply()
        return path
    }
}
