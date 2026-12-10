package com.music.myusiq.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.music.myusiq.R
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.ui.viewmodels.PendingTrackEdit
import com.music.myusiq.utils.MetadataBackupUtils
import com.music.myusiq.utils.TrackEditHistoryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MetadataHistoryFragment : Fragment(R.layout.fragment_metadata_history) {
    private val viewModel: PlaybackViewModel by activityViewModels()

    private lateinit var rvHistory: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var btnClearAll: MaterialButton
    private lateinit var btnBack: View

    private var historyItems: MutableList<TrackEditHistoryItem> = mutableListOf()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        rvHistory = view.findViewById(R.id.rvMetadataHistory)
        tvEmpty = view.findViewById(R.id.tvEmptyHistory)
        btnClearAll = view.findViewById(R.id.btnClearAllHistory)
        btnBack = view.findViewById(R.id.btnBackHistory)

        btnBack.setOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }

        btnClearAll.setOnClickListener {
            if (historyItems.isEmpty()) return@setOnClickListener
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.metadata_clear_title)
                .setMessage(R.string.metadata_clear_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.metadata_clear_action) { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            MetadataBackupUtils.clearTrackEditHistory(requireContext())
                        }
                        loadHistory()
                        Toast.makeText(requireContext(), R.string.metadata_cleared, Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        }

        rvHistory.layoutManager = LinearLayoutManager(requireContext())
        loadHistory()
    }

    /** Reads the history file off the UI thread, then fills the list. */
    private fun loadHistory() {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                MetadataBackupUtils.loadTrackEditHistory(appContext)
            }
            historyItems = loaded.toMutableList()
            tvEmpty.isVisible = historyItems.isEmpty()
            rvHistory.isVisible = historyItems.isNotEmpty()
            btnClearAll.isVisible = historyItems.isNotEmpty()

            rvHistory.adapter = MetadataHistoryAdapter(historyItems) { historyItem ->
                rollbackItem(historyItem)
            }
        }
    }

    private fun rollbackItem(item: TrackEditHistoryItem) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.metadata_rollback_title)
            .setMessage(
                getString(
                    R.string.metadata_rollback_message,
                    item.newTitle,
                    item.oldTitle,
                    item.oldArtist,
                )
            )
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.metadata_rollback_action) { _, _ -> performRollback(item) }
            .show()
    }

    /**
     * UI 14: the entry leaves the list only when the library really shows the
     * old title again. A refused or failed write keeps the row and says why.
     */
    private fun performRollback(item: TrackEditHistoryItem) {
        if (!isAdded) return
        Toast.makeText(requireContext(), getString(R.string.metadata_rolling_back, item.oldTitle), Toast.LENGTH_SHORT).show()
        viewModel.permanentUpdateSongMetadata(
            context = requireContext(),
            songId = item.songId,
            title = item.oldTitle,
            artist = item.oldArtist,
            album = item.oldAlbum,
            year = item.oldYear,
            genre = item.oldGenre,
            artUri = null,
            path = item.path
        )
        viewLifecycleOwner.lifecycleScope.launch {
            val applied = awaitTitleChange(item)
            if (!isAdded) return@launch
            if (!applied) {
                loadHistory()
                Toast.makeText(
                    requireContext(),
                    getString(
                        R.string.metadata_rollback_failed,
                        getString(R.string.metadata_rollback_timeout),
                    ),
                    Toast.LENGTH_LONG,
                ).show()
                return@launch
            }
            val ctx = requireContext().applicationContext
            // File read, rewrite and parse all run off the UI thread.
            withContext(Dispatchers.IO) { removeHistoryEntry(ctx, item) }
            loadHistory()
            Toast.makeText(requireContext(), getString(R.string.metadata_rollback_ok, item.oldTitle), Toast.LENGTH_SHORT).show()
        }
    }

    /** Waits up to six seconds for the edited title to appear in the library. */
    private suspend fun awaitTitleChange(item: TrackEditHistoryItem): Boolean {
        repeat(12) {
            kotlinx.coroutines.delay(500)
            val song = viewModel.originalTrackList.find { it.id == item.songId }
            if (song != null && song.title == item.oldTitle) return true
        }
        return false
    }

    private fun removeHistoryEntry(ctx: android.content.Context, item: TrackEditHistoryItem) {
        val current = MetadataBackupUtils.loadTrackEditHistory(ctx).toMutableList()
        current.removeAll { it.songId == item.songId && it.timestamp == item.timestamp }
        MetadataBackupUtils.clearTrackEditHistory(ctx)
        current.forEach { h ->
            val fakeEdit = PendingTrackEdit(h.songId, h.newTitle, h.newArtist, h.newAlbum, h.newYear, h.newGenre, null, h.path)
            val fakeSong = com.music.myusiq.domain.models.Song(h.songId, h.oldTitle, h.oldArtist, h.path, 0, 0L, h.oldAlbum, h.oldGenre, h.oldYear, 0L, 0L)
            MetadataBackupUtils.logTrackEdit(ctx, fakeSong, fakeEdit)
        }
    }
}

class MetadataHistoryAdapter(
    private val items: List<TrackEditHistoryItem>,
    private val onRollback: (TrackEditHistoryItem) -> Unit
) : RecyclerView.Adapter<MetadataHistoryAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvTrackName: TextView = view.findViewById(R.id.tvHistoryTrackName)
        val tvTimestamp: TextView = view.findViewById(R.id.tvHistoryTimestamp)
        val tvArtistAlbum: TextView = view.findViewById(R.id.tvHistoryArtistAlbum)
        val tvOldMeta: TextView = view.findViewById(R.id.tvHistoryOldMeta)
        val tvNewMeta: TextView = view.findViewById(R.id.tvHistoryNewMeta)
        val btnRollback: MaterialButton = view.findViewById(R.id.btnRollbackSingle)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_metadata_history, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.tvTrackName.text = item.newTitle.ifBlank { File(item.path).nameWithoutExtension }
        holder.tvArtistAlbum.text = "${item.newArtist} • ${item.newAlbum}"
        holder.tvOldMeta.text = "${item.oldTitle}\n${item.oldArtist}"
        holder.tvNewMeta.text = "${item.newTitle}\n${item.newArtist}"

        val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
        holder.tvTimestamp.text = sdf.format(Date(item.timestamp))

        holder.btnRollback.setOnClickListener { onRollback(item) }
    }

    override fun getItemCount(): Int = items.size
}
