package com.music.myusiq.ui

import android.content.ContentUris
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.Handler
import android.os.Looper
import android.widget.FrameLayout
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import java.io.File
import com.music.myusiq.domain.models.Song
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.utils.AudioTrimmerUtil
import com.music.myusiq.utils.WaveformExtractor
import com.music.myusiq.ui.components.TrimmerWaveformView
import com.music.myusiq.R

class AudioTrimmerFragment : Fragment(R.layout.fragment_audio_trimmer) {
    private val viewModel: PlaybackViewModel by activityViewModels()
    private var currentSong: Song? = null
    private var localPlayer: ExoPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentStartMs = 0f
    private var currentEndMs = 0f
    private var zoomFromMs = 0f
    private var zoomToMs = 0f
    private var durationMs = 1f

    private val progressRunnable = object : Runnable {
        override fun run() {
            localPlayer?.let { player ->
                val waveformView = view?.findViewById<TrimmerWaveformView>(R.id.trimmerWaveformView)
                if (player.isPlaying) {
                    val currentPos = player.currentPosition
                    waveformView?.setPlaybackPosition(currentPos, durationMs)

                    if (currentPos >= currentEndMs) {
                        player.pause()
                        player.seekTo(currentStartMs.toLong())
                        waveformView?.setPlaybackPosition(-1L, durationMs)
                    }
                } else {
                    waveformView?.setPlaybackPosition(-1L, durationMs)
                }
            }
            mainHandler.postDelayed(this, 100)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.pausePlayback()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val songId = arguments?.getLong("songId") ?: return
        
        val header = view.findViewById<View>(R.id.trimmerHeader)
        header.findViewById<TextView>(R.id.tvHeaderTitle).setText(R.string.trim_audio)
        header.findViewById<TextView>(R.id.tvHeaderSubtitle).visibility = View.GONE
        header.findViewById<View>(R.id.btnBack).setOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }

        val tvTitle = view.findViewById<TextView>(R.id.tvTrimTrackTitle)
        val tvArtist = view.findViewById<TextView>(R.id.tvTrimTrackArtist)
        val tvStart = view.findViewById<TextView>(R.id.tvTrimStart)
        val tvEnd = view.findViewById<TextView>(R.id.tvTrimEnd)
        val tvDuration = view.findViewById<TextView>(R.id.tvSelectionDuration)
        val btnPreview = view.findViewById<FloatingActionButton>(R.id.btnPreviewTrim)
        val btnSave = view.findViewById<MaterialButton>(R.id.btnSaveTrim)
        btnSave.text = getString(R.string.trim_audio)

        val switchFadeIn = view.findViewById<MaterialSwitch>(R.id.switchFadeIn)
        val switchFadeOut = view.findViewById<MaterialSwitch>(R.id.switchFadeOut)
        val waveformView = view.findViewById<TrimmerWaveformView>(R.id.trimmerWaveformView)

        localPlayer = ExoPlayer.Builder(requireContext()).build()

        viewLifecycleOwner.lifecycleScope.launch {
            val songs = viewModel.songsLibrary.first()
            currentSong = songs.find { it.id == songId }
            val song = currentSong ?: return@launch

            tvTitle.text = song.title
            tvArtist.text = song.artist
            
            val mediaItem = MediaItem.fromUri(File(song.path).toUri())
            localPlayer?.setMediaItem(mediaItem)
            localPlayer?.prepare()

            durationMs = song.duration.toFloat()
            currentStartMs = 0f
            currentEndMs = durationMs
            zoomFromMs = 0f
            zoomToMs = durationMs

            updateTimeLabels(currentStartMs, currentEndMs, tvStart, tvEnd, tvDuration)

            waveformView.setSelectionRange(currentStartMs, currentEndMs, durationMs)
            waveformView.setZoomRange(zoomFromMs, zoomToMs, durationMs)

            waveformView.onRangeChangedListener = { start, end ->
                currentStartMs = start
                currentEndMs = end
                updateTimeLabels(start, end, tvStart, tvEnd, tvDuration)
            }

            waveformView.onSeekListener = { seekTime ->
                localPlayer?.pause()
                localPlayer?.seekTo(seekTime.toLong())
                btnPreview.setImageResource(R.drawable.ic_play)
                waveformView.setPlaybackPosition(seekTime.toLong(), durationMs)
            }

            val btnZoomIn = view.findViewById<MaterialButton>(R.id.btnZoomIn)
            val btnZoomOut = view.findViewById<MaterialButton>(R.id.btnZoomOut)
            val btnZoomReset = view.findViewById<MaterialButton>(R.id.btnZoomReset)

            var zoomLevel = 1f
            fun applyZoom() {
                val center = (currentStartMs + currentEndMs) / 2f
                val halfSpan = (durationMs / 2f) / zoomLevel
                zoomFromMs = (center - halfSpan).coerceAtLeast(0f)
                zoomToMs = (center + halfSpan).coerceAtMost(durationMs)
                
                if (zoomToMs - zoomFromMs < 1000f) return

                btnZoomReset.text = "${zoomLevel.toInt()}x"
                waveformView.setZoomRange(zoomFromMs, zoomToMs, durationMs)
            }

            btnZoomIn.setOnClickListener {
                if (zoomLevel < 16f) {
                    zoomLevel *= 2f
                    applyZoom()
                }
            }

            btnZoomOut.setOnClickListener {
                if (zoomLevel > 1f) {
                    zoomLevel /= 2f
                    applyZoom()
                }
            }

            btnZoomReset.setOnClickListener {
                zoomLevel = 1f
                zoomFromMs = 0f
                zoomToMs = durationMs
                btnZoomReset.text = "1x"
                waveformView.setZoomRange(zoomFromMs, zoomToMs, durationMs)
            }

            lifecycleScope.launch(Dispatchers.IO) {
                val waveform = WaveformExtractor.extractWaveform(requireContext(), File(song.path).toUri())
                withContext(Dispatchers.Main) {
                    if (isAdded) {
                        waveformView.setWaveform(waveform)
                    }
                }
            }

            btnPreview.setOnClickListener {
                localPlayer?.let { player ->
                    if (player.isPlaying) {
                        player.pause()
                        btnPreview.setImageResource(R.drawable.ic_play)
                    } else {
                        val startMs = currentStartMs.toLong()
                        if (player.currentPosition < startMs || (player.currentPosition >= currentEndMs.toLong())) {
                            player.seekTo(startMs)
                        }
                        player.play()
                        btnPreview.setImageResource(R.drawable.ic_pause)
                    }
                }
            }

            btnSave.setOnClickListener {
                val isFadeIn = switchFadeIn.isChecked
                val isFadeOut = switchFadeOut.isChecked
                showSaveOptionsDialog(isFadeIn, isFadeOut)
            }
        }
        mainHandler.post(progressRunnable)
    }

    private fun showSaveOptionsDialog(fadeIn: Boolean, fadeOut: Boolean) {
        val song = currentSong ?: return
        val startMs = currentStartMs.toInt()
        val endMs = currentEndMs.toInt()

        val originalFile = File(song.path)
        val defaultName = "trimmed_${originalFile.nameWithoutExtension}"
        
        val container = FrameLayout(requireContext())
        val editText = TextInputEditText(requireContext())
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        val margin = (24 * resources.displayMetrics.density).toInt()
        lp.setMargins(margin, margin / 2, margin, 0)
        editText.layoutParams = lp
        editText.setText(defaultName)
        editText.hint = getString(R.string.trim_file_name_hint)
        container.addView(editText)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.trim_save_title)
            .setMessage(R.string.trim_save_message)
            .setView(container)
            .setNeutralButton(R.string.cancel, null)
            .setNegativeButton(R.string.trim_replace_current) { _, _ ->
                executeTrim(song, startMs, endMs, replace = true, newName = originalFile.nameWithoutExtension, fadeIn, fadeOut)
            }
            .setPositiveButton(R.string.trim_save_new) { _, _ ->
                val enteredName = editText.text?.toString()?.ifBlank { defaultName } ?: defaultName
                executeTrim(song, startMs, endMs, replace = false, newName = enteredName, fadeIn, fadeOut)
            }
            .show()
    }

    // --- UI 10: one plain sentence per cause, plus a way forward -------------

    /** A folder chosen in the "Choose another folder" step, or null for Music/Trimmed. */
    private var outputTreeUri: android.net.Uri? = null
    private var retryTrim: (() -> Unit)? = null

    private val folderPicker = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            outputTreeUri = uri
            try {
                requireContext().contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) {
                // A folder that cannot be persisted still works for this save.
            }
        }
        val run = retryTrim
        retryTrim = null
        run?.invoke()
    }

    private fun showTrimError(
        e: Exception,
        song: Song,
        startMs: Int,
        endMs: Int,
        replace: Boolean,
        newName: String,
        fadeIn: Boolean,
        fadeOut: Boolean,
    ) {
        if (!isAdded) return
        val reason = when {
            isNoSpace(e) -> R.string.trim_error_no_space
            isNoPermission(e) -> R.string.trim_error_no_permission
            isFileInUse(e) -> R.string.trim_error_file_in_use
            else -> R.string.trim_error_unknown
        }
        val run: () -> Unit = {
            executeTrim(song, startMs, endMs, replace, newName, fadeIn, fadeOut)
        }
        val builder = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.trim_error_title)
            .setMessage(reason)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.trim_retry) { _, _ -> run() }
        if (!replace) {
            builder.setNeutralButton(R.string.trim_choose_folder) { _, _ ->
                retryTrim = run
                folderPicker.launch(null)
            }
        }
        builder.show()
    }

    private fun isNoSpace(e: Exception): Boolean {
        val text = (e.message ?: "").lowercase()
        return text.contains("enospc") || text.contains("no space") || text.contains("space left")
    }

    private fun isNoPermission(e: Exception): Boolean {
        val text = (e.message ?: "").lowercase()
        return e is SecurityException || text.contains("eacces") || text.contains("eperm") ||
            text.contains("permission denied") || text.contains("read-only")
    }

    private fun isFileInUse(e: Exception): Boolean {
        val text = (e.message ?: "").lowercase()
        return text.contains("ebusy") || text.contains("in use") || text.contains("being used")
    }

    /** Copies the trimmed temp file to Music/Trimmed, or into the chosen folder. */
    private fun publishTrimmedCopy(temp: File, newName: String, ext: String): File? {
        val safeName = newName.trim().ifBlank { "Trimmed" }
        val tree = outputTreeUri
        if (tree != null) {
            val resolver = requireContext().contentResolver
            val doc = android.provider.DocumentsContract.createDocument(
                resolver, tree, "audio/*", "$safeName.$ext"
            )
            if (doc == null) throw java.io.IOException("permission denied: cannot create $safeName.$ext")
            resolver.openOutputStream(doc)?.use { out ->
                temp.inputStream().use { input -> input.copyTo(out) }
            } ?: throw java.io.IOException("permission denied: cannot write $safeName.$ext")
            return null
        }
        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        val trimmedDir = File(musicDir, "Trimmed")
        if (!trimmedDir.exists() && !trimmedDir.mkdirs()) {
            throw java.io.IOException("permission denied: cannot create ${trimmedDir.absolutePath}")
        }
        val dest = File(trimmedDir, "$safeName.$ext")
        temp.inputStream().use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
        return dest
    }

    private fun executeTrim(song: Song, startMs: Int, endMs: Int, replace: Boolean, newName: String, fadeIn: Boolean, fadeOut: Boolean) {
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            var temp: File? = null
            try {
                val originalFile = File(song.path)
                if (!originalFile.exists()) {
                    withContext(Dispatchers.Main) {
                        if (isAdded) Toast.makeText(requireContext(), R.string.trim_original_missing, Toast.LENGTH_LONG).show()
                    }
                    return@launch
                }

                val ext = if (originalFile.extension.isNotBlank()) originalFile.extension else "mp3"
                val tempFile = File(requireContext().cacheDir, "trim_${System.currentTimeMillis()}.$ext")
                temp = tempFile

                val success = AudioTrimmerUtil.trimAudio(
                    originalFile.absolutePath, tempFile.absolutePath, startMs, endMs, fadeIn, fadeOut
                )
                if (!success || tempFile.length() <= 0L) {
                    throw java.io.IOException("trim failed: output is empty")
                }

                var publishedFile: File? = null
                if (replace) {
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)
                    try {
                        requireContext().contentResolver.openOutputStream(uri, "rwt")?.use { output ->
                            tempFile.inputStream().use { input -> input.copyTo(output) }
                        }
                        tempFile.delete()
                    } catch (e: SecurityException) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            val pendingIntent = MediaStore.createWriteRequest(requireContext().contentResolver, listOf(uri))
                            withContext(Dispatchers.Main) {
                                if (isAdded) {
                                    Toast.makeText(requireContext(), R.string.trim_error_no_permission, Toast.LENGTH_LONG).show()
                                    viewModel.requestEdit(pendingIntent)
                                }
                            }
                        }
                        return@launch
                    }
                } else {
                    publishedFile = publishTrimmedCopy(tempFile, newName, ext)
                    tempFile.delete()
                }

                withContext(Dispatchers.Main) {
                    if (!isAdded) return@withContext
                    val pathToScan = if (replace) song.path else publishedFile?.absolutePath
                    if (pathToScan != null) {
                        MediaScannerConnection.scanFile(requireContext(), arrayOf(pathToScan), null) { _, _ ->
                            viewModel.loadSongs(force = true)
                        }
                    } else {
                        viewModel.loadSongs(force = true)
                    }
                    if (replace) {
                        Toast.makeText(requireContext(), R.string.trim_success_message, Toast.LENGTH_SHORT).show()
                        requireActivity().onBackPressedDispatcher.onBackPressed()
                    } else {
                        showTrimSuccessDialog(publishedFile)
                    }
                }
            } catch (e: Exception) {
                temp?.delete()
                withContext(Dispatchers.Main) {
                    showTrimError(e, song, startMs, endMs, replace, newName, fadeIn, fadeOut)
                }
            }
        }
    }

    private fun showTrimSuccessDialog(outputFile: File?) {
        val ctx = context ?: return
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.trim_success_title)
            .setMessage(R.string.trim_success_message)
            .setPositiveButton(R.string.done) { _, _ ->
                requireActivity().onBackPressedDispatcher.onBackPressed()
            }
        // A file saved through a chosen folder has no local path to share.
        if (outputFile == null) {
            builder.show()
            return
        }
        builder
            .setNeutralButton(R.string.trim_share) { _, _ ->
                try {
                    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outputFile)
                    val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "audio/*"
                        putExtra(android.content.Intent.EXTRA_STREAM, uri)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    ctx.startActivity(android.content.Intent.createChooser(shareIntent, ctx.getString(R.string.trim_share_title)))
                } catch (e: Exception) {
                    Toast.makeText(ctx, R.string.trim_share_failed, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.trim_set_ringtone) { _, _ ->
                try {
                    val values = android.content.ContentValues().apply {
                        put(MediaStore.Audio.Media.DATA, outputFile.absolutePath)
                        put(MediaStore.Audio.Media.TITLE, outputFile.nameWithoutExtension)
                        put(MediaStore.Audio.Media.MIME_TYPE, "audio/*")
                        put(MediaStore.Audio.Media.IS_RINGTONE, true)
                        put(MediaStore.Audio.Media.IS_NOTIFICATION, false)
                        put(MediaStore.Audio.Media.IS_ALARM, false)
                        put(MediaStore.Audio.Media.IS_MUSIC, false)
                    }
                    val uri = ctx.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        android.media.RingtoneManager.setActualDefaultRingtoneUri(ctx, android.media.RingtoneManager.TYPE_RINGTONE, uri)
                        Toast.makeText(ctx, R.string.trim_ringtone_ok, Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(ctx, R.string.trim_ringtone_failed, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        mainHandler.removeCallbacks(progressRunnable)
        localPlayer?.release()
        localPlayer = null
    }

    private fun updateTimeLabels(startMs: Float, endMs: Float, tvStart: TextView, tvEnd: TextView, tvDuration: TextView) {
        tvStart.text = formatTime(startMs.toInt())
        tvEnd.text = formatTime(endMs.toInt())
        val duration = (endMs - startMs).toInt().coerceAtLeast(0)
        tvDuration.text = formatTime(duration)
    }

    private fun formatTime(ms: Int): String {
        val seconds = ms / 1000
        val m = seconds / 60
        val s = seconds % 60
        return String.format(Locale.getDefault(), "%02d:%02d", m, s)
    }
}
