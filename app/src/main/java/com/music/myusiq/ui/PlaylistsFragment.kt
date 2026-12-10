package com.music.myusiq.ui

import android.animation.Animator
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.res.ColorStateList
import android.os.Bundle
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.widget.EditText
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import android.view.Menu
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.music.myusiq.domain.models.Song
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.music.myusiq.domain.models.*
import com.music.myusiq.data.AppDatabase
import com.music.myusiq.data.dao.PlaylistDao
import com.music.myusiq.domain.usecase.MoodClassifier
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.utils.*
import com.music.myusiq.DatabaseProvider
import com.music.myusiq.MainApplication
import com.music.myusiq.R
import java.util.Locale

class PlaylistsFragment : Fragment(R.layout.fragment_playlists) {
    private val viewModel: PlaybackViewModel by activityViewModels()
    private lateinit var adapter: PlaylistsAdapter
    private lateinit var tvHeaderSubtitle: TextView

    companion object {
        private const val SUGGEST_TRACKS_ID = 11
        private const val TYPE_INSIGHTS = 0
        private const val TYPE_REPLAY = 1
        private const val TYPE_SMART = 2
        private const val TYPE_USER = 3
        private const val TYPE_HEADER = 4
    }

    data class SmartPlaylist(val name: String, val iconResId: Int, val customId: Long = -1)

    /** Layered artwork load mirroring TrackAdapter: cache file first, then
     *  MediaStore thumb, then the audio file itself. */
    private fun bindTrackArtInto(context: android.content.Context, song: Song?, imageView: ImageView) {
        val songId = song?.id ?: -1L
        if (songId <= 0) {
            imageView.setImageResource(R.drawable.ic_playlist)
            return
        }
        val cachedArtFile = com.music.myusiq.utils.ArtworkUtils.getQuickArtworkFile(
            context, songId, song?.path ?: "", song?.album ?: ""
        )
        if (cachedArtFile != null) {
            Glide.with(context)
                .asBitmap()
                .load(cachedArtFile)
                .placeholder(R.drawable.ic_playlist)
                .error(R.drawable.ic_playlist)
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .override(120, 120)
                .into(imageView)
            return
        }
        val trackUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId)
        val fileError = Glide.with(context)
            .asBitmap()
            .load(File(song?.path ?: ""))
            .error(R.drawable.ic_playlist)
        Glide.with(context)
            .asBitmap()
            .load(trackUri)
            .placeholder(R.drawable.ic_playlist)
            .error(fileError)
            .into(imageView)
    }

    private fun showSmartPlaylistBuilderDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_smart_playlist_rules, null)
        val etName = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etSmartName)
        val etGenre = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etSmartGenre)
        val etArtist = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etSmartArtist)
        val etPlays = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etSmartPlays)
        val etDays = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etSmartDays)
        val etLimit = dialogView.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etSmartLimit)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.create_smart_playlist)
            .setView(dialogView)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = etName.text?.toString()?.trim().orEmpty()
                if (name.isEmpty()) {
                    Toast.makeText(requireContext(), R.string.playlist_name_required, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                viewModel.saveCustomSmartPlaylist(
                    com.music.myusiq.domain.models.CustomSmartPlaylist(
                        name = name,
                        genrePattern = etGenre.text?.toString()?.trim().orEmpty(),
                        artistPattern = etArtist.text?.toString()?.trim().orEmpty(),
                        minPlayCount = etPlays.text?.toString()?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        addedWithinDays = etDays.text?.toString()?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        limitCount = etLimit.text?.toString()?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        sortMode = when {
                            dialogView.findViewById<RadioButton>(R.id.rbSmartPlays).isChecked -> "plays"
                            dialogView.findViewById<RadioButton>(R.id.rbSmartRecent).isChecked -> "recent"
                            else -> "random"
                        }
                    )
                )
            }
            .show()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val rvPlaylists = view.findViewById<RecyclerView>(R.id.rvPlaylists)
        val fabAddPlaylist = view.findViewById<FloatingActionButton>(R.id.fabAddPlaylist)
        val header = view.findViewById<View>(R.id.playlistsHeader)
        header.findViewById<TextView>(R.id.tvHeaderTitle).text = getString(R.string.playlists)
        tvHeaderSubtitle = header.findViewById(R.id.tvHeaderSubtitle)

        context?.let { ctx ->
            PageGuideManager.showGuideIfNeeded(
                ctx,
                pageKey = "playlists",
                pageTitle = getString(R.string.playlists_guide_title),
                headerIconRes = R.drawable.ic_playlist,
                features = listOf(
                    GuideFeatureItem(R.drawable.ic_speed, getString(R.string.playlists_guide_mixes_title), getString(R.string.playlists_guide_mixes_desc)),
                    GuideFeatureItem(R.drawable.ic_heart_filled, getString(R.string.playlists_guide_moods_title), getString(R.string.playlists_guide_moods_desc)),
                    GuideFeatureItem(R.drawable.ic_add, getString(R.string.playlists_guide_custom_title), getString(R.string.playlists_guide_custom_desc))
                )
            )
        }

        adapter = PlaylistsAdapter(
            onPlaylistClick = { item, transitionView, position ->
                when (item) {
                    is ReplayInfo -> {
                        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                            val songHistoryDao = (requireContext().applicationContext as MainApplication).database.songHistoryDao()
                            val topTracks = songHistoryDao.getTopTracksInRange(item.startTime, item.endTime, 15)
                            withContext(Dispatchers.Main) {
                                if (topTracks.isNotEmpty()) {
                                    val mediaItems = topTracks.mapNotNull { track ->
                                        viewModel.originalTrackList.find { it.id.toString() == track.songId }
                                    }
                                    if (mediaItems.isNotEmpty()) {
                                        viewModel.playSong(mediaItems, 0, shouldExpand = true)
                                        Toast.makeText(requireContext(), getString(R.string.playing_mix_toast, item.title), Toast.LENGTH_SHORT).show()
                                        viewModel.navigateToTab(R.id.dest_queue)
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        val fragment = PlaylistDetailsFragment().apply {
                            arguments = Bundle().apply {
                                putInt("position", position)
                                when (item) {
                                    is PlaylistWithTracks -> {
                                        putLong("playlistId", item.playlist.id)
                                        putString("playlistName", item.playlist.name)
                                    }
                                    is String -> {
                                        putLong("playlistId", -1L)
                                        putString("playlistName", item)
                                    }
                                    is SmartPlaylist -> {
                                        putLong("playlistId", -1L)
                                        putString("playlistName", item.name)
                                        if (item.customId >= 0) putLong("customSmartId", item.customId)
                                    }
                                }
                            }
                        }
                        parentFragmentManager.beginTransaction()
                            .setReorderingAllowed(true)
                            .addSharedElement(transitionView, transitionView.transitionName)
                            .setCustomAnimations(R.anim.slide_in_up, 0, 0, R.anim.slide_out_down)
                            .add(R.id.navHostFragment, fragment)
                            .hide(this@PlaylistsFragment)
                            .addToBackStack(null)
                            .commit()
                    }
                }
            },
            onPlaylistOptions = { playlist, itemView ->
                showPlaylistOptions(playlist, itemView)
            },
        )

        val spanCount = resources.getInteger(R.integer.album_grid_span)
        val layoutManager = GridLayoutManager(requireContext(), spanCount)
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int {
                return if (adapter.getItemViewType(position) == TYPE_SMART) 1 else spanCount
            }
        }
        rvPlaylists.layoutManager = layoutManager
        rvPlaylists.adapter = adapter
        rvPlaylists.layoutAnimation = AnimationUtils.loadLayoutAnimation(context, R.anim.layout_animation_fall_down)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(viewModel.playlistsWithTracks, viewModel.customSmartPlaylists) { playlists, customSmart ->
                    playlists to customSmart
                }.collectLatest { (playlists, customSmart) ->
                    // Fetch Insights
                    val appContext = requireContext().applicationContext
                    val insights = withContext(Dispatchers.IO) {
                        val db = DatabaseProvider.getDatabase(appContext)
                        val dao = db.songHistoryDao()
                        val totalMs = dao.getTotalListeningTimeAllTime() ?: 0L
                        val totalPlays = dao.getTotalPlaysAllTime()
                        val topArtist = dao.getMostPlayedArtist()
                        val topTrack = dao.getMostPlayedTrack()

                        val formattedTime = when {
                            totalMs >= 3600000 -> appContext.getString(R.string.hours_format, totalMs / 3600000)
                            totalMs >= 60000 -> appContext.getString(R.string.minutes_format, totalMs / 60000)
                            else -> appContext.getString(R.string.seconds_format, totalMs / 1000)
                        }
                        val noneYet = appContext.getString(R.string.none_yet)

                        mapOf(
                            "totalTime" to formattedTime,
                            "totalPlays" to String.format(Locale.getDefault(), "%,d", totalPlays),
                            "topArtist" to (topArtist?.artist ?: noneYet),
                            "topTrack" to (topTrack?.title ?: noneYet),
                        )
                    }

                    if (!isAdded) return@collectLatest

                    val allItems = mutableListOf<Any>()
                    allItems.add(insights)

                    val activeReplays = ReplayManager.getActiveReplays()
                    if (activeReplays.isNotEmpty()) {
                        allItems.add(getString(R.string.section_weekly_recaps))
                        allItems.addAll(activeReplays)
                    }

                    allItems.add(getString(R.string.section_made_for_you))
                    allItems.add(SmartPlaylist(getString(R.string.recently_added), R.drawable.ic_refresh))
                    allItems.add(SmartPlaylist(getString(R.string.most_popular), R.drawable.ic_heart_filled))
                    allItems.add(SmartPlaylist(getString(R.string.morning_mix), R.drawable.ic_light_mode))
                    allItems.add(SmartPlaylist(getString(R.string.mix_evening_chill), R.drawable.ic_dark_mode))
                    allItems.add(SmartPlaylist(getString(R.string.top_artists_mix), R.drawable.ic_playlist))
                    allItems.add(SmartPlaylist(getString(R.string.forgotten_favorites), R.drawable.ic_featured_playlist))
                    allItems.add(SmartPlaylist(getString(R.string.discover), R.drawable.ic_music_note_2))
                    customSmart.forEach { entity ->
                        // Distinct icon: ic_featured_playlist is already used by
                        // "Forgotten Favorites" right above this entry
                        allItems.add(SmartPlaylist(entity.name, R.drawable.ic_party, entity.id))
                    }

                    if (playlists.isNotEmpty()) {
                        allItems.add(getString(R.string.section_your_playlists))
                        allItems.addAll(playlists)
                    }

                    adapter.submitList(allItems)
                    val count = playlists.size
                    tvHeaderSubtitle.text = resources.getQuantityString(R.plurals.number_of_playlists, count, count)
                }
            }
        }

        fabAddPlaylist.setOnClickListener { view ->
            val menu = PopupMenu(requireContext(), view)
            menu.menu.add(0, Menu.FIRST + 1, Menu.NONE, R.string.create_playlist)
            menu.menu.add(0, Menu.FIRST + 2, Menu.NONE, R.string.import_m3u)
            menu.menu.add(0, Menu.FIRST + 3, Menu.NONE, R.string.create_smart_playlist)
            menu.setOnMenuItemClickListener {
                when (it.itemId) {
                    Menu.FIRST + 2 -> { importM3ULauncher.launch(arrayOf("*/*")); true }
                    Menu.FIRST + 3 -> { showSmartPlaylistBuilderDialog(); true }
                    else -> { showCreatePlaylistDialog(); true }
                }
            }
            menu.show()
        }

        setupMoodChips(view)
    }

    private fun setupMoodChips(view: View) {
        // chipId -> (engine mood key, display name)
        val moods = mapOf(
            R.id.chipEnergize to MoodChip(MoodClassifier.MOOD_ENERGIZE, getString(R.string.mood_energize)),
            R.id.chipRelax to MoodChip(MoodClassifier.MOOD_RELAX, getString(R.string.mood_relax)),
            R.id.chipParty to MoodChip(MoodClassifier.MOOD_PARTY, getString(R.string.mood_party)),
            R.id.chipFocus to MoodChip(MoodClassifier.MOOD_FOCUS, getString(R.string.mood_focus)),
            R.id.chipRomance to MoodChip(MoodClassifier.MOOD_ROMANCE, getString(R.string.mood_romance)),
            R.id.chipDrive to MoodChip(MoodClassifier.MOOD_DRIVE, getString(R.string.mood_drive))
        )

        view.findViewById<ChipGroup?>(R.id.moodChipGroup)?.applyAppTypographyToChildren()

        moods.forEach { (chipId, chip) ->
            view.findViewById<Chip?>(chipId)?.apply {
                // Tap: open the Mood Engine-powered playlist page for this mood.
                // Long-press: instantly start playing the mix (legacy behavior).
                // While the engine is still organizing the library, taps show a
                // "preparing" toast instead of an empty playlist.
                setOnClickListener {
                    if (viewModel.isMoodEngineReady()) {
                        openMoodPlaylist(chip.key, chip.displayName)
                    } else {
                        Toast.makeText(requireContext(), R.string.mood_preparing, Toast.LENGTH_SHORT).show()
                    }
                }
                setOnLongClickListener {
                    if (viewModel.isMoodEngineReady()) {
                        startMoodPlaylist(chip.key, chip.displayName)
                    } else {
                        Toast.makeText(requireContext(), R.string.mood_preparing, Toast.LENGTH_SHORT).show()
                    }
                    true
                }
            }
        }

        // Pulse the chips while the engine organizes the library; restore full alpha once ready.
        viewModel.moodEngineReady.observe(viewLifecycleOwner) { ready ->
            moods.keys.forEach { id ->
                val chip = view.findViewById<Chip?>(id) ?: return@forEach
                (chip.tag as? Animator)?.cancel()
                if (ready == true) {
                    chip.alpha = 1f
                } else {
                    chip.tag = ObjectAnimator.ofFloat(chip, View.ALPHA, 0.4f, 0.85f).apply {
                        duration = 900
                        repeatMode = ObjectAnimator.REVERSE
                        repeatCount = ObjectAnimator.INFINITE
                        start()
                    }
                }
            }
        }
    }

    private data class MoodChip(val key: String, val displayName: String)

    /** Opens the mood playlist page with the engine-ranked track list. */
    private fun openMoodPlaylist(moodKey: String, displayName: String) {
        val fragment = PlaylistDetailsFragment().apply {
            arguments = Bundle().apply {
                putLong("playlistId", -1L)
                putString("playlistName", displayName)
                putString("moodKey", moodKey)
            }
        }
        parentFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .setCustomAnimations(R.anim.slide_in_up, 0, 0, R.anim.slide_out_down)
            .add(R.id.navHostFragment, fragment)
            .hide(this@PlaylistsFragment)
            .addToBackStack(null)
            .commit()
    }

    private fun startMoodPlaylist(moodKey: String, displayName: String) {
        val allTracks = viewModel.originalTrackList
        if (allTracks.isEmpty()) {
            Toast.makeText(requireContext(), R.string.library_loading, Toast.LENGTH_SHORT).show()
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val songs = viewModel.getMoodMix(moodKey)

            if (songs.isNotEmpty()) {
                viewModel.playSong(songs, 0, true)
                val msg = getString(R.string.playing_mood_mix, displayName)
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                viewModel.navigateToTab(R.id.dest_queue)
            } else {
                val msg = getString(R.string.no_mood_tracks_found, displayName)
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showCreatePlaylistDialog() {
        val editText = EditText(requireContext())
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.create_playlist)
            .setView(editText)
            .setPositiveButton(R.string.create) { _, _ ->
                val name = editText.text.toString()
                if (name.isNotBlank()) {
                    viewModel.createNewPlaylist(name)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private var pendingM3UExport: Pair<String, List<Song>>? = null

    private val exportM3ULauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        val pending = pendingM3UExport ?: return@registerForActivityResult
        pendingM3UExport = null
        uri ?: return@registerForActivityResult
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = try {
                requireContext().contentResolver.openOutputStream(uri)?.let {
                    com.music.myusiq.utils.M3UUtils.write(pending.first, pending.second, it)
                } ?: false
            } catch (_: Exception) { false }
            withContext(Dispatchers.Main) {
                val resId = if (ok) R.string.m3u_exported else R.string.backup_failed
                Toast.makeText(requireContext(), resId, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val importM3ULauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@registerForActivityResult
        lifecycleScope.launch(Dispatchers.IO) {
            val parsed = try {
                requireContext().contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                    com.music.myusiq.utils.M3UUtils.parse(it.readText())
                }
            } catch (_: Exception) { null }
            if (parsed == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(requireContext(), R.string.m3u_import_failed, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            viewModel.importM3U(parsed.name, parsed.paths) { matched, missing ->
                val msg = getString(R.string.m3u_imported, matched, missing)
                Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showPlaylistOptions(playlist: PlaylistWithTracks, view: View) {
        val popup = PopupMenu(requireContext(), view)
        popup.menu.add(SUGGEST_TRACKS_ID, Menu.FIRST + 1, Menu.NONE, R.string.mood_suggest_menu)
        popup.menu.add(SUGGEST_TRACKS_ID, Menu.FIRST + 2, Menu.NONE, R.string.export_m3u)
        popup.menu.add(R.string.delete)
        popup.setOnMenuItemClickListener {
            when (it.itemId) {
                SUGGEST_TRACKS_ID -> {
                    showTrackSuggestions(playlist)
                    true
                }
                Menu.FIRST + 2 -> {
                    exportPlaylistM3U(playlist)
                    true
                }
                else -> {
                    // Deleting a playlist is destructive and irreversible -
                    // always confirm first.
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle(playlist.playlist.name)
                        .setMessage(R.string.delete_playlist_message)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.delete) { _, _ ->
                            viewModel.deletePlaylist(playlist.playlist.id)
                        }
                        .show()
                    true
                }
            }
        }
        popup.show()
    }

    /** UI 13: one confirm dialog, used by the overflow menu and the long press. */
    private fun confirmDeleteSmartPlaylist(context: android.content.Context, name: String, customId: Long) {
        MaterialAlertDialogBuilder(context)
            .setTitle(name)
            .setMessage(R.string.delete_smart_playlist_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ -> viewModel.deleteCustomSmartPlaylist(customId) }
            .show()
    }

    /** Resolves the playlist's songs, then opens the SAF file picker for
     *  the .m3u destination. */
    private fun exportPlaylistM3U(playlist: PlaylistWithTracks) {
        viewModel.exportPlaylistM3U(playlist.playlist.id) { name, songs ->
            if (songs.isEmpty()) {
                Toast.makeText(requireContext(), R.string.m3u_empty_playlist, Toast.LENGTH_SHORT).show()
                return@exportPlaylistM3U
            }
            pendingM3UExport = name to songs
            try {
                val safeName = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                exportM3ULauncher.launch("$safeName.m3u")
            } catch (_: Exception) {}
        }
    }

    /**
     * Mood Engine suggestions: ranks library tracks that are not in the
     * playlist by similarity to its learned profile; the user picks which
     * ones to add.
     */
    private fun showTrackSuggestions(playlist: PlaylistWithTracks) {
        viewLifecycleOwner.lifecycleScope.launch {
            val existingIds = playlist.tracks.map { it.id }.toSet()
            val suggestions = viewModel.suggestTracksForPlaylist(playlist.playlist.id, existingIds)
            if (suggestions.isEmpty()) {
                Toast.makeText(requireContext(), R.string.mood_suggest_none, Toast.LENGTH_LONG).show()
                return@launch
            }
            val labels = suggestions.map { "${it.title} — ${it.artist}" }.toTypedArray()
            val checked = BooleanArray(labels.size) { false }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.mood_suggest_title, playlist.playlist.name))
                .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
                .setPositiveButton(R.string.mood_suggest_add) { _, _ ->
                    val selected = suggestions.filterIndexed { i, _ -> checked[i] }
                    selected.forEach { song ->
                        viewModel.addTrackToPlaylist(song.id.toString(), playlist.playlist.id)
                    }
                    if (selected.isNotEmpty()) {
                        Toast.makeText(requireContext(), R.string.mood_suggest_added, Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private inner class PlaylistsAdapter(
        private val onPlaylistClick: (Any, View, Int) -> Unit,
        private val onPlaylistOptions: (PlaylistWithTracks, View) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items = emptyList<Any>()

        fun submitList(newItems: List<Any>) {
            val oldItems = items
            items = newItems

            DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                
                override fun getOldListSize() = oldItems.size
                override fun getNewListSize() = items.size
                override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean {
                    val old = oldItems[oldPos]
                    val new = items[newPos]
                    return when (old) {
                        is Map<*, *> -> new is Map<*, *>
                        is ReplayInfo -> new is ReplayInfo && old.startTime == new.startTime
                        is SmartPlaylist -> new is SmartPlaylist &&
                            (if (old.customId >= 0 || new.customId >= 0) old.customId == new.customId else old.name == new.name)
                        is PlaylistWithTracks -> new is PlaylistWithTracks && old.playlist.id == new.playlist.id
                        is String -> new is String && old == new
                        else -> false
                    }
                }
                override fun areContentsTheSame(oldPos: Int, newPos: Int) = oldItems[oldPos] == items[newPos]
            }).dispatchUpdatesTo(this)
        }

        override fun getItemViewType(position: Int): Int {
            return when (items[position]) {
                is Map<*, *> -> TYPE_INSIGHTS
                is ReplayInfo -> TYPE_REPLAY
                is SmartPlaylist -> TYPE_SMART
                is String -> TYPE_HEADER
                else -> TYPE_USER
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                TYPE_INSIGHTS -> InsightsViewHolder(inflater.inflate(R.layout.layout_listening_insights, parent, false))
                TYPE_REPLAY -> ReplayViewHolder(inflater.inflate(R.layout.layout_replay_banner, parent, false))
                TYPE_SMART -> ViewHolder(inflater.inflate(R.layout.item_playlist_grid, parent, false))
                TYPE_HEADER -> HeaderViewHolder(inflater.inflate(R.layout.item_playlist_header, parent, false))
                else -> ViewHolder(inflater.inflate(R.layout.item_playlist, parent, false))
            }
        }

        @SuppressLint("SetTextI18n")
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val item = items[position]
            if (holder is HeaderViewHolder && item is String) {
                holder.tvTitle.text = item
            } else if (holder is InsightsViewHolder && item is Map<*, *>) {
                holder.tvTotalTime.text = item["totalTime"] as? String ?: getString(R.string.insights_zero_hours)
                holder.tvTotalPlays.text = item["totalPlays"] as? String ?: getString(R.string.insights_zero)
                holder.tvTopArtist.text = item["topArtist"] as? String ?: getString(R.string.insights_none_yet)
                holder.tvTopTrack.text = item["topTrack"] as? String ?: getString(R.string.insights_none_yet)

                holder.itemView.setOnClickListener {
                    if (!holder.layoutExpanded.isVisible) {
                        val totalTime = item["totalTime"] as? String ?: getString(R.string.insights_zero_hours)
                        val totalPlays = item["totalPlays"] as? String ?: getString(R.string.insights_zero)
                        val topArtist = item["topArtist"] as? String ?: getString(R.string.insights_none_yet)
                        val topTrack = item["topTrack"] as? String ?: getString(R.string.insights_none_yet)
                        holder.tvDetailedStats.text = getString(R.string.stats_all_time) + "\n\n" +
                            "• " + getString(R.string.stats_total_listening, totalTime) + "\n" +
                            "• " + getString(R.string.stats_total_plays, totalPlays.toString()) + "\n" +
                            "• " + getString(R.string.stats_top_artist, topArtist) + "\n" +
                            "• " + getString(R.string.stats_top_track, topTrack) + "\n\n" +
                            getString(R.string.stats_keep_listening)
                        
                        holder.layoutExpanded.visibility = View.VISIBLE
                        holder.layoutExpanded.alpha = 0f
                        holder.layoutExpanded.animate().alpha(1f).setDuration(300).start()
                    } else {
                        holder.layoutExpanded.animate().alpha(0f).setDuration(200).withEndAction {
                            holder.layoutExpanded.visibility = View.GONE
                        }.start()
                    }
                }
            } else if (holder is ReplayViewHolder && item is ReplayInfo) {
                val params = holder.itemView.layoutParams as? ViewGroup.MarginLayoutParams
                params?.setMargins(16, 8, 16, 24)
                holder.itemView.layoutParams = params

                holder.tvTitle.text = item.title
                holder.tvSubtitle.text = item.subtitle
                holder.btnDismiss.visibility = View.GONE
                holder.itemView.setOnClickListener { onPlaylistClick(item, holder.tvTitle, position) }
                holder.btnPlay.setOnClickListener { onPlaylistClick(item, it, position) }
            } else if (holder is ViewHolder) {
                if (item is SmartPlaylist) {
                    holder.tvName.text = item.name
                    holder.tvCount.visibility = View.GONE
                    if (item.customId >= 0) {
                        // UI 13: the card now carries a visible overflow menu.
                        // A long press keeps working for people who learned it.
                        holder.btnOptions.visibility = View.VISIBLE
                        holder.btnOptions.setOnClickListener {
                            confirmDeleteSmartPlaylist(holder.itemView.context, item.name, item.customId)
                        }
                        holder.itemView.setOnLongClickListener {
                            confirmDeleteSmartPlaylist(holder.itemView.context, item.name, item.customId)
                            true
                        }
                    } else {
                        holder.btnOptions.visibility = View.GONE
                        holder.btnOptions.setOnClickListener(null)
                        holder.itemView.setOnLongClickListener(null)
                    }
                    holder.ivArt.setImageResource(item.iconResId)
                    holder.ivArt.imageTintList = ColorStateList.valueOf(ThemeUtils.getThemeColor(holder.itemView.context, android.R.attr.colorPrimary))
                    holder.ivArt.transitionName = "playlist_art_transition_$position"
                    // Pass the SmartPlaylist item itself (not item.name): the
                    // custom id must reach PlaylistDetailsFragment or custom
                    // smart playlists would always evaluate to empty.
                    holder.itemView.setOnClickListener { onPlaylistClick(item, holder.ivArt, position) }
                } else if (item is PlaylistWithTracks) {
                    holder.tvName.text = item.playlist.name
                    holder.tvCount.visibility = View.VISIBLE
                    holder.tvCount.text = holder.itemView.context.resources.getQuantityString(R.plurals.number_of_tracks, item.tracks.size, item.tracks.size)
                    holder.btnOptions.visibility = View.VISIBLE
                    holder.ivArt.transitionName = "playlist_art_transition_${item.playlist.id}"

                    // 2x2 album-art collage when there are at least four tracks.
                    // Art is resolved through the full library Songs (Janitor-healed
                    // tracks keep artwork in cache files, not in the audio tags)
                    val songsById = viewModel.originalTrackList.associateBy { it.id.toString() }
                    if (item.tracks.size >= 4 && holder.layoutCollage != null) {
                        holder.layoutCollage.visibility = View.VISIBLE
                        // INVISIBLE (not GONE): keeps the 52dp slot so the name
                        // row's start_toEndOf constraint still resolves
                        holder.ivArt.visibility = View.INVISIBLE
                        holder.collageCells.forEachIndexed { idx, cell ->
                            bindTrackArtInto(
                                holder.itemView.context,
                                songsById[item.tracks[idx].id],
                                cell
                            )
                        }
                    } else {
                        holder.layoutCollage?.visibility = View.GONE
                        holder.ivArt.visibility = View.VISIBLE
                        holder.ivArt.alpha = 1f
                        if (item.tracks.isNotEmpty()) {
                            bindTrackArtInto(
                                holder.itemView.context,
                                songsById[item.tracks[0].id],
                                holder.ivArt
                            )
                        } else {
                            holder.ivArt.setImageResource(R.drawable.ic_playlist)
                        }
                    }

                    holder.itemView.setOnClickListener { onPlaylistClick(item, holder.ivArt, position) }
                    holder.btnOptions.setOnClickListener { onPlaylistOptions(item, it) }
                }
            }
        }

        override fun getItemCount() = items.size

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            // Collage views only exist in item_playlist.xml; the smart-playlist
            // grid item inflates this same ViewHolder without them
            val ivArt: ImageView = view.findViewById(R.id.ivPlaylistArt)
            val layoutCollage: View? = view.findViewById(R.id.layoutPlaylistCollage)
            val collageCells: List<ImageView> = listOfNotNull(
                view.findViewById<ImageView?>(R.id.ivCollage1),
                view.findViewById<ImageView?>(R.id.ivCollage2),
                view.findViewById<ImageView?>(R.id.ivCollage3),
                view.findViewById<ImageView?>(R.id.ivCollage4)
            )
            val tvName: TextView = view.findViewById(R.id.tvPlaylistName)
            val tvCount: TextView = view.findViewById(R.id.tvPlaylistTrackCount)
            val btnOptions: View = view.findViewById(R.id.btnPlaylistOptions)
        }

        inner class InsightsViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvTotalTime: TextView = view.findViewById(R.id.tvTotalTime)
            val tvTotalPlays: TextView = view.findViewById(R.id.tvTotalPlays)
            val tvTopArtist: TextView = view.findViewById(R.id.tvTopArtist)
            val tvTopTrack: TextView = view.findViewById(R.id.tvTopTrack)
            val layoutExpanded: View = view.findViewById(R.id.layoutExpandedInsights)
            val tvDetailedStats: TextView = view.findViewById(R.id.tvDetailedStats)
        }

        inner class ReplayViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvTitle: TextView = view.findViewById(R.id.tvReplayTitle)
            val tvSubtitle: TextView = view.findViewById(R.id.tvReplaySubtitle)
            val btnPlay: View = view.findViewById(R.id.btnPlayReplay)
            val btnDismiss: View = view.findViewById(R.id.btnDismissReplay)
        }
        
        inner class HeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvTitle: TextView = view.findViewById(R.id.tvHeaderTitle)
        }
    }
}
