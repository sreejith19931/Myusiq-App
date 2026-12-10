package com.music.myusiq.data.platform

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri
import com.music.myusiq.R
import com.music.myusiq.data.MusicScanner
import com.music.myusiq.data.RawSong
import com.music.myusiq.utils.FolderPreferences
import com.music.myusiq.utils.PlatformUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "AndroidMusicScanner"

private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "flac", "wav", "aac", "ogg", "opus", "wma")

/**
 * The 10 second scan cache. It lives in its own object so that the folder
 * preference writers can drop it without depending on the scanner.
 */
internal object ScannerCache {
    @Volatile
    var songs: List<RawSong>? = null

    @Volatile
    var lastScanTimestamp = 0L

    const val TTL_MS = 10_000L

    fun invalidate() {
        songs = null
        lastScanTimestamp = 0L
    }
}

/**
 * Picks the title of a scanned row.
 *
 * MediaStore can return an empty title, a single space, or the literal
 * "track". `File(path).exists()` is not a reliable check either: under
 * scoped storage a MediaStore path can be unreadable even when the file is
 * there. So the order is: MediaStore title, MediaStore display name, the
 * file name from the path, the last path segment, then "Unknown title".
 * The result is never blank.
 */
internal object ScanTitles {
    private val junkTitles = setOf("track", "audio", "unknown", "<unknown>", "untitled")

    fun resolve(rawTitle: String?, displayName: String?, path: String?): String {
        val title = rawTitle?.trim().orEmpty()
        if (title.isNotEmpty() && title.lowercase() !in junkTitles) return title

        val fromDisplayName = displayName
            ?.trim()
            .orEmpty()
            .substringAfterLast('/')
            .substringBeforeLast('.')
            .trim()
        if (fromDisplayName.isNotEmpty()) return fromDisplayName

        val fromPath = path
            ?.substringAfterLast('/')
            .orEmpty()
            .substringBeforeLast('.')
            .trim()
        if (fromPath.isNotEmpty()) return fromPath

        return "Unknown Title"
    }
}

class AndroidMusicScanner(private val context: Context) : MusicScanner {
    private val folderPreferences = FolderPreferences(context)

    companion object {
        /** Kept for existing callers; the cache itself lives in [ScannerCache]. */
        fun invalidateCache() = ScannerCache.invalidate()

        /** Set once per process, so a partial scan does not toast on every refresh. */
        @Volatile
        private var partialScanNoticeShown = false
    }

    override suspend fun scanAllSongs(): List<RawSong> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cached = ScannerCache.songs
        if (cached != null && (now - ScannerCache.lastScanTimestamp < ScannerCache.TTL_MS)) {
            return@withContext cached
        }

        val songs = mutableListOf<RawSong>()

        // GENRE only exists in the audio collection on API 30+; including it
        // unconditionally throws 'invalid column' and kills the whole scan on
        // Android 8/9, silently falling back to the slow file scan.
        val projection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.SIZE,
        )
        projection.add(MediaStore.Audio.Media.DISPLAY_NAME)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            projection.add(MediaStore.Audio.Media.GENRE)
        }
        val selection = "${MediaStore.Audio.Media.SIZE} > 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        // One query on the external audio collection. The old code also added
        // getContentUri("external"), which is the same URI, so distinct()
        // always dropped it.
        val targetUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        try {
            context.contentResolver.query(targetUri, projection.toTypedArray(), selection, null, sortOrder)?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val dateAddedColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val displayNameColumn = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val genreColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
                } else -1

                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataColumn) ?: continue
                    val id = cursor.getLong(idColumn)
                    val rawTitle = cursor.getString(titleColumn)
                    val displayName = if (displayNameColumn >= 0) cursor.getString(displayNameColumn) else null
                    var artist = cursor.getString(artistColumn) ?: ""
                    val duration = cursor.getInt(durationColumn)
                    val albumId = cursor.getLong(albumIdColumn)
                    var album = cursor.getString(albumColumn) ?: ""
                    val genre = if (genreColumn >= 0) cursor.getString(genreColumn) ?: "" else ""
                    val dateAdded = cursor.getLong(dateAddedColumn)
                    val size = cursor.getLong(sizeColumn)

                    // Never store a blank title: an empty row shows art and
                    // artist with nothing beside them.
                    val title = ScanTitles.resolve(rawTitle, displayName, path)

                    if (artist.isBlank() || artist.equals("<unknown>", ignoreCase = true)) {
                        artist = "Unknown Artist"
                    }
                    if (album.isBlank() || album.equals("<unknown>", ignoreCase = true)) {
                        album = "Unknown Album"
                    }

                    songs.add(RawSong(id, title, artist, path, duration, albumId, album, genre, dateAdded, size))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error scanning songs via MediaStore URI $targetUri", e)
        }

        val scannedPaths = songs.asSequence()
            .map { PlatformUtils.normalizePath(it.path).lowercase() }
            .toMutableSet()

        // Targeted file walk, only for folders MediaStore knows nothing
        // about: selected document trees and removable volumes often hold
        // audio that the media database does not index. Walking a folder
        // MediaStore already covered doubled the scan time and found nothing.
        try {
            val storageRoots = mutableListOf<java.io.File>()

            val allowedUris = getAllowedFolderUris()
            if (allowedUris.isNotEmpty()) {
                allowedUris.forEach { path ->
                    val f = java.io.File(path)
                    if (f.exists() && f.isDirectory) storageRoots.add(f)
                }
            }

            val extDir = Environment.getExternalStorageDirectory()
            if (extDir != null && extDir.exists()) {
                listOf(
                    Environment.DIRECTORY_MUSIC,
                    Environment.DIRECTORY_DOWNLOADS,
                    Environment.DIRECTORY_PODCASTS,
                    Environment.DIRECTORY_RINGTONES,
                    "Audiobooks",
                    "Music",
                    "Download",
                    "Podcasts",
                    "Ringtones"
                ).forEach { dirName ->
                    try {
                        val dir = java.io.File(extDir, dirName)
                        if (dir.exists() && dir.isDirectory) storageRoots.add(dir)
                    } catch (_: Exception) {}
                }
            }

            for (root in storageRoots.distinct()) {
                val rootPrefix = PlatformUtils.normalizePath(root.absolutePath).lowercase().trimEnd('/') + "/"
                // Skip the walk when MediaStore already returned this folder.
                if (scannedPaths.any { it.startsWith(rootPrefix) }) continue

                root.walkTopDown()
                    .onEnter { dir ->
                        val name = dir.name
                        !name.startsWith(".") && !name.equals("Android", ignoreCase = true)
                    }
                    // No depth cap: Music/Artist/Album/Disc/track.mp3 is
                    // four levels deep and was lost with maxDepth(3).
                    .forEach { file ->
                        try {
                            if (file.isFile && file.length() > 0 && file.extension.lowercase() in AUDIO_EXTENSIONS) {
                                val normPath = PlatformUtils.normalizePath(file.absolutePath)
                                if (normPath.lowercase() !in scannedPaths) {
                                    scannedPaths.add(normPath.lowercase())
                                    val songId = kotlin.math.abs(file.absolutePath.hashCode().toLong())
                                    val title = ScanTitles.resolve(null, file.name, normPath)

                                    val raw = RawSong(
                                        id = songId,
                                        title = title,
                                        artist = "Unknown Artist",
                                        path = normPath,
                                        duration = 0,
                                        albumId = 0L,
                                        album = "Unknown Album",
                                        genre = "",
                                        dateAdded = file.lastModified() / 1000,
                                        size = file.length()
                                    )
                                    songs.add(raw)
                                }
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Cannot read ${file.absolutePath}: ${e.message}")
                        }
                    }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error during targeted file system scan: ${e.message}")
        }

        // Also scan any content URIs (SAF tree URIs) granted via OpenDocumentTree on custom AOSP/Axion ROMs
        val unreadableFolders = mutableSetOf<String>()
        try {
            for (uriString in folderPreferences.getAllowedFolderUris()) {
                if (uriString.startsWith("content://")) {
                    try {
                        val treeUri = uriString.toUri()
                        val docDir = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri)
                        if (docDir != null) {
                            scanDocFileRecursive(docDir, songs, scannedPaths, unreadableFolders)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error scanning content URI tree $uriString", e)
                        unreadableFolders.add(uriString)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error during content URI scan: ${e.message}")
        }

        if (unreadableFolders.isNotEmpty()) {
            Log.w(TAG, "${unreadableFolders.size} folder(s) could not be read: $unreadableFolders")
            noticePartialScan(unreadableFolders.size)
        }

        ScannerCache.songs = songs
        ScannerCache.lastScanTimestamp = System.currentTimeMillis()
        songs
    }

    /** Tells the user once per process that some folders were skipped. */
    private fun noticePartialScan(folderCount: Int) {
        if (partialScanNoticeShown) return
        partialScanNoticeShown = true
        Handler(Looper.getMainLooper()).post {
            try {
                val message = context.resources.getQuantityString(
                    R.plurals.scan_unreadable_folders,
                    folderCount,
                    folderCount
                )
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
                // A missing activity or a destroyed context must not break the scan.
            }
        }
    }

    private fun scanDocFileRecursive(
        dir: androidx.documentfile.provider.DocumentFile,
        songs: MutableList<RawSong>,
        scannedPaths: MutableSet<String>,
        unreadableFolders: MutableSet<String>
    ) {
        val entries = try {
            dir.listFiles()
        } catch (e: Exception) {
            // One unreadable folder used to end the whole walk.
            Log.w(TAG, "Cannot list folder ${dir.uri}", e)
            unreadableFolders.add(dir.uri.toString())
            return
        }

        for (file in entries) {
            try {
                if (file.isDirectory) {
                    scanDocFileRecursive(file, songs, scannedPaths, unreadableFolders)
                    continue
                }
                if (!file.isFile) continue

                val name = file.name ?: ""
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in AUDIO_EXTENSIONS) continue

                val length = try {
                    file.length()
                } catch (_: Exception) {
                    0L
                }
                if (length <= 0L) continue

                val uri = file.uri
                val path = uri.toString()
                val normPath = PlatformUtils.normalizePath(path)
                if (normPath.lowercase() !in scannedPaths) {
                    scannedPaths.add(normPath.lowercase())
                    val songId = kotlin.math.abs(path.hashCode().toLong())
                    val raw = RawSong(
                        id = songId,
                        title = ScanTitles.resolve(null, name, normPath),
                        artist = "Unknown Artist",
                        path = path,
                        duration = 0,
                        albumId = 0L,
                        album = "Unknown Album",
                        genre = "",
                        dateAdded = file.lastModified() / 1000,
                        size = length
                    )
                    songs.add(raw)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Cannot read entry in ${dir.uri}", e)
                unreadableFolders.add(dir.uri.toString())
            }
        }
    }

    override fun getBlacklistedFolderPaths(): Set<String> {
        val paths = folderPreferences.getBlacklistedFolderPaths()
            .asSequence()
            // Normalize case: stored entries keep the original discovered-path
            // casing while the repository filters against lowercased parents,
            // so "/storage/emulated/0/Music" would silently never match
            // "/storage/emulated/0/music".
            .map { PlatformUtils.normalizePath(it).trimEnd('/').lowercase() }
            .toMutableSet()
        if (folderPreferences.isExcludeVoiceNotesEnabled()) {
            paths.addAll(listOf("voice recorder", "sound recorder", "voice notes", "recordings"))
        }
        if (folderPreferences.isExcludeMessagingEnabled()) {
            paths.addAll(listOf("whatsapp audio", "whatsapp voice notes", "telegram audio", "telegram documents"))
        }
        if (folderPreferences.isExcludeRingtonesEnabled()) {
            paths.addAll(listOf("ringtones", "notifications", "alarms"))
        }
        return paths
    }

    override fun getAllowedFolderUris(): Set<String> {
        val allowedFolderUris = folderPreferences.getAllowedFolderUris()
        return allowedFolderUris.asSequence().mapNotNull { uriString ->
            try {
                if (uriString.startsWith("/") || uriString.startsWith("file:") || !uriString.contains(":")) {
                    val allowedPath = if (uriString.startsWith("file:")) {
                        uriString.toUri().path ?: ""
                    } else {
                        uriString
                    }
                    PlatformUtils.normalizePath(allowedPath).lowercase()
                } else {
                    val uri = uriString.toUri()
                    if (DocumentsContract.isTreeUri(uri)) {
                        val treeId = DocumentsContract.getTreeDocumentId(uri)
                        val relativePath = if (treeId.contains(":")) treeId.substringAfter(":").trim() else treeId
                        val basePrimary = Environment.getExternalStorageDirectory().absolutePath
                        val resolvedPath = if (relativePath.isBlank()) basePrimary else "$basePrimary/$relativePath"

                        val f = java.io.File(resolvedPath)
                        if (f.exists()) {
                            PlatformUtils.normalizePath(f.absolutePath).lowercase()
                        } else {
                            var foundPath: String? = null
                            val storageParent = java.io.File("/storage")
                            if (storageParent.exists() && storageParent.isDirectory) {
                                storageParent.listFiles()?.forEach { vol ->
                                    if (vol.isDirectory && !vol.name.equals("self", true)) {
                                        val candidate = java.io.File(vol, relativePath)
                                        if (candidate.exists()) {
                                            foundPath = PlatformUtils.normalizePath(candidate.absolutePath).lowercase()
                                        }
                                    }
                                }
                            }
                            foundPath ?: PlatformUtils.normalizePath(resolvedPath).lowercase()
                        }
                    } else {
                        val path = uri.path
                        if (path != null) PlatformUtils.normalizePath(path).lowercase() else null
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error pre-processing allowed folder: $uriString", e)
                null
            }
        }.toSet()
    }

    override fun toggleFolderBlacklist(path: String, isIncluded: Boolean) {
        folderPreferences.toggleFolderBlacklist(path, isIncluded)
    }

    override fun addAllowedFolderUri(path: String) {
        folderPreferences.addAllowedFolderUri(path)
    }
}
