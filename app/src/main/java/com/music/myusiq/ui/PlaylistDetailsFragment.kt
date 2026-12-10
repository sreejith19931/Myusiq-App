package com.music.myusiq.ui

import android.annotation.SuppressLint
import android.content.ContentUris
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.transition.TransitionInflater
import android.util.Size
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.android.material.textfield.TextInputEditText
import com.music.myusiq.domain.models.Song
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.ui.adapters.TrackAdapter
import com.music.myusiq.ui.adapters.TrackUiModel
import com.music.myusiq.ui.components.TrackInfoBottomSheet
import com.music.myusiq.ui.MainActivity
import com.music.myusiq.utils.PlatformUtils
import com.music.myusiq.R
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

class PlaylistDetailsFragment : Fragment(R.layout.fragment_tracks) {
    private val viewModel: PlaybackViewModel by activityViewModels()
    private lateinit var trackAdapter: TrackAdapter
    private var favoriteTrackIds: Set<String> = emptySet()
    private var currentPlaylistSongs: List<Song> = emptyList()
    private var playlistId: Long = -1
    private var playlistName: String = ""
    private var moodKey: String? = null
    private var customSmartId: Long = -1L
    private var moodFullSongs: List<Song> = emptyList()
    private var moodShowingAll = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sharedElementEnterTransition = TransitionInflater.from(requireContext())
            .inflateTransition(android.R.transition.move)
    }

    @SuppressLint("SetTextI18n")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        postponeEnterTransition()
        
        playlistId = arguments?.getLong("playlistId") ?: -1
        playlistName = arguments?.getString("playlistName") ?: ""
        moodKey = arguments?.getString("moodKey")
        customSmartId = arguments?.getLong("customSmartId", -1L) ?: -1L

        val ivHeaderArt = view.findViewById<ImageView>(R.id.ivHeaderArt)
        ivHeaderArt.visibility = View.VISIBLE
        view.findViewById<View>(R.id.layoutShimmer).visibility = View.GONE

        ivHeaderArt.transitionName = if (playlistId == -1L) "playlist_art_transition_${arguments?.getInt("position") ?: 0}" else "playlist_art_transition_$playlistId"
        view.findViewById<TextView>(R.id.tvHeaderTitle).text = playlistName
        view.findViewById<View>(R.id.appBarLayout).visibility = View.GONE
        view.findViewById<View>(R.id.btnSort).visibility = View.GONE

        // Back affordance (hero overlay) — the layout is shared with the Tracks tab,
        // where this button stays hidden
        view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnDetailBack)?.apply {
            visibility = View.VISIBLE
            setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        }

        val fabShuffleAll = view.findViewById<View>(R.id.fabShuffleAll)
        // Visibility managed by togglePlaylistEmptyState() once the list loads
        fabShuffleAll.visibility = View.GONE
        fabShuffleAll.setOnClickListener {
            if (currentPlaylistSongs.isNotEmpty()) {
                viewModel.shuffleAllTracks(currentPlaylistSongs)
                if (moodKey != null) viewModel.setAutoDjMood(moodKey)
            }
        }

        val rvTracks = view.findViewById<RecyclerView>(R.id.rvTracks)
        trackAdapter = TrackAdapter(
            onTrackClicked = { _, imageView, position -> 
                val list = trackAdapter.currentList.map { it.song }
                if (position in list.indices) {
                    (activity as? MainActivity)?.playFromView(list, position, imageView)
                    if (moodKey != null) viewModel.setAutoDjMood(moodKey)
                }
            },
            onOptionSelected = { song, id ->
                when (id) {
                    R.id.action_play_next -> viewModel.insertIntoQueueNext(song)
                    R.id.action_add_to_queue -> viewModel.appendToQueue(song)
                    R.id.action_start_radio -> viewModel.playMoreLikeThis(song)
                    R.id.action_add_to_playlist -> showAddToPlaylistDialog(song)
                    R.id.action_make_ringtone -> viewModel.setAsRingtone(requireContext(), song)
                    R.id.action_trim_audio -> navigateToTrimmer(song)
                    R.id.action_remove_from_playlist -> {
                        viewModel.removeTrackFromPlaylist(playlistId, song.id.toString())
                        Toast.makeText(requireContext(), "Removed from playlist", Toast.LENGTH_SHORT).show()
                        currentPlaylistSongs = currentPlaylistSongs.filter { it.id != song.id }
                        updateAdapterItems()
                        togglePlaylistEmptyState()
                    }
                    R.id.action_delete -> viewModel.deleteTrackFromStorage(requireContext(), song)
                    R.id.action_edit_tags -> showTrackInfo(song, startEdit = true)
                    R.id.action_track_info -> showTrackInfo(song, startEdit = false)
                }
            },
            menuCustomizer = { _, menu ->
                menu.findItem(R.id.action_remove_from_playlist)?.isVisible = (playlistId != -1L)
            }
        )
        rvTracks.layoutManager = LinearLayoutManager(requireContext())
        rvTracks.adapter = trackAdapter
        setupDragReorder(rvTracks)
        view.findViewById<View>(R.id.btnShowAllMood).setOnClickListener { expandMoodMix() }

        // Empty-playlist state: message + CTA that jumps to the Tracks tab.
        // Smart playlists fill themselves from rules, so they get no CTA.
        view.findViewById<View>(R.id.layoutEmptyState)?.let { empty ->
            val isSmartPlaylist = moodKey != null || customSmartId != -1L || playlistId == -1L
            empty.findViewById<TextView>(R.id.tvEmptyTitle).text = getString(
                if (isSmartPlaylist) R.string.empty_smart_playlist_hint else R.string.empty_playlist_hint
            )
            empty.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnEmptyAction).apply {
                isVisible = !isSmartPlaylist
                text = getString(R.string.add_tracks)
                setOnClickListener {
                    parentFragmentManager.popBackStack()
                    (activity as? MainActivity)?.findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(R.id.bottomNavigationView)?.selectedItemId = R.id.dest_tracks
                }
            }
        }

        setupObservers(ivHeaderArt, view.findViewById(R.id.tvHeaderSubtitle))
    }

    private fun showTrackInfo(song: Song, startEdit: Boolean = false) {
        TrackInfoBottomSheet.newInstance(song.id, startEdit).show(childFragmentManager, "track_info")
    }

    private fun navigateToTrimmer(song: Song) {
        val fragment = AudioTrimmerFragment().apply {
            arguments = Bundle().apply {
                putLong("songId", song.id)
            }
        }
        parentFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.slide_in_right, R.anim.slide_out_left, R.anim.slide_in_left, R.anim.slide_out_right)
            .add(R.id.navHostFragment, fragment)
            .hide(this)
            .addToBackStack(null)
            .commit()
    }

    private fun showAddToPlaylistDialog(song: Song) {
        viewLifecycleOwner.lifecycleScope.launch {
            val playlists = viewModel.allPlaylists.first()
            val names = mutableListOf<String>()
            names.add("+ Create New Playlist")
            names.addAll(playlists.map { it.name })
            
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Add to Playlist")
                .setItems(names.toTypedArray()) { _, which ->
                    if (which == 0) {
                        showCreatePlaylistDialog(song)
                    } else {
                        viewModel.addTrackToPlaylist(song.id.toString(), playlists[which - 1].id)
                        Toast.makeText(requireContext(), "Added to ${playlists[which - 1].name}", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun showCreatePlaylistDialog(song: Song? = null) {
        val et = TextInputEditText(requireContext())
        val layout = FrameLayout(requireContext())
        layout.setPadding(45, 20, 45, 0)
        layout.addView(et)
        et.hint = "Playlist Name"
        
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("New Playlist")
            .setView(layout)
            .setPositiveButton("Create") { _, _ ->
                val name = et.text?.toString().orEmpty()
                if (name.isNotBlank()) {
                    viewModel.createNewPlaylist(name)
                    if (song != null) {
                        viewLifecycleOwner.lifecycleScope.launch {
                            delay(500.milliseconds)
                            val p = viewModel.allPlaylists.first().find { it.name == name }
                            p?.let { viewModel.addTrackToPlaylist(song.id.toString(), it.id) }
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Manual drag-reorder for real playlists (not smart/mood mixes). */
    private fun setupDragReorder(rv: RecyclerView) {
        if (playlistId == -1L) return // smart playlists and mood mixes are engine-ordered
        val callback = object : androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(
            androidx.recyclerview.widget.ItemTouchHelper.UP or androidx.recyclerview.widget.ItemTouchHelper.DOWN, 0
        ) {
            private var orderDirty = false

            override fun isLongPressDragEnabled() = true

            override fun onMove(
                rv: RecyclerView,
                vh: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = vh.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                val items = trackAdapter.currentList.toMutableList()
                if (from !in items.indices || to !in items.indices) return false
                items.add(to, items.removeAt(from))
                orderDirty = true
                trackAdapter.submitList(items)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                // No swipe actions on persistent playlists
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                if (!orderDirty) return
                orderDirty = false
                val ids = trackAdapter.currentList.map { it.song.id.toString() }
                viewModel.reorderPlaylistTracks(playlistId, ids)
            }
        }
        androidx.recyclerview.widget.ItemTouchHelper(callback).attachToRecyclerView(rv)
    }

    private fun setupObservers(ivHeaderArt: ImageView, tvSubtitle: TextView) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    if (playlistId == -1L) {
                        val moodKey = arguments?.getString("moodKey")
                        currentPlaylistSongs = withContext(Dispatchers.IO) {
                            when {
                                // Mood Engine playlists (Energize, Relax, Party, Focus, Romance, Drive):
                                // engine-ranked tracks, refined by learned playlist profiles
                                moodKey != null -> viewModel.getMoodMix(moodKey, Int.MAX_VALUE)
                                customSmartId != -1L -> viewModel.evaluateCustomSmartPlaylist(customSmartId)
                                playlistName == "Recently Added" -> viewModel.getRecentlyAddedTracks()
                                playlistName == "Most Popular" -> viewModel.getMostPopularTracks()
                                playlistName == "Morning Mix" -> viewModel.getMorningMix()
                                playlistName == "Evening Chill" -> viewModel.getEveningMix()
                                playlistName == "Top Artists Mix" -> viewModel.getTopArtistsMix()
                                playlistName == "Forgotten Favorites" -> viewModel.getForgottenFavorites()
                                playlistName == "Discover" -> viewModel.getDiscoverMix()
                                else -> emptyList()
                            }
                        }
                        if (moodKey != null && currentPlaylistSongs.isEmpty()) {
                            Toast.makeText(
                                requireContext(),
                                getString(R.string.no_mood_tracks_found, playlistName),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        if (moodKey != null) {
                            moodFullSongs = currentPlaylistSongs
                            if (!moodShowingAll) {
                                currentPlaylistSongs = moodFullSongs.take(MOOD_CURATED_LIMIT)
                            }
                        }
                        updateShowAllMoodButton()
                        updateAdapterItems()
                        togglePlaylistEmptyState()
                        tvSubtitle.text = resources.getQuantityString(R.plurals.number_of_tracks, currentPlaylistSongs.size, currentPlaylistSongs.size)
                        loadHeaderArt(currentPlaylistSongs.firstOrNull(), ivHeaderArt)
                    } else {
                        viewModel.getOrderedPlaylistTracks(playlistId).collectLatest { tracks ->
                            currentPlaylistSongs = tracks.mapNotNull { t -> viewModel.originalTrackList.find { it.id.toString() == t.id } }
                            updateShowAllMoodButton()
                            updateAdapterItems()
                            togglePlaylistEmptyState()
                            tvSubtitle.text = resources.getQuantityString(R.plurals.number_of_tracks, currentPlaylistSongs.size, currentPlaylistSongs.size)
                            loadHeaderArt(currentPlaylistSongs.firstOrNull(), ivHeaderArt)
                        }
                    }
                }
                launch { viewModel.favoriteTrackIds.collect { ids -> favoriteTrackIds = ids; updateAdapterItems() } }
                launch { viewModel.currentPlayingSong.collect { updateAdapterItems() } }
                launch { viewModel.isPlaying.collect { updateAdapterItems() } }
                launch { viewModel.currentPosition.collect { updateAdapterItems() } }
            }
        }
    }

    private fun togglePlaylistEmptyState() {
        view?.findViewById<View>(R.id.layoutEmptyState)?.visibility =
            if (currentPlaylistSongs.isEmpty()) View.VISIBLE else View.GONE
        // Nothing to shuffle on an empty playlist
        view?.findViewById<View>(R.id.fabShuffleAll)?.visibility =
            if (currentPlaylistSongs.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Shows "Show all N" only when a mood mix has more tracks than the curated page. */
    private fun updateShowAllMoodButton() {
        val btn = view?.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnShowAllMood)
            ?: return
        val canExpand = moodKey != null && !moodShowingAll &&
            moodFullSongs.size > currentPlaylistSongs.size
        btn.isVisible = canExpand
        if (canExpand) {
            btn.text = getString(R.string.show_all_tracks, moodFullSongs.size)
        }
    }

    /** Expands the curated 40-track mood page to the full ranked pool. */
    private fun expandMoodMix() {
        if (moodFullSongs.isEmpty()) return
        moodShowingAll = true
        currentPlaylistSongs = moodFullSongs
        updateShowAllMoodButton()
        updateAdapterItems()
        togglePlaylistEmptyState()
        view?.findViewById<TextView>(R.id.tvHeaderSubtitle)?.text =
            resources.getQuantityString(R.plurals.number_of_tracks, currentPlaylistSongs.size, currentPlaylistSongs.size)
    }

    private fun updateAdapterItems() {
        val currentSong = viewModel.currentPlayingSong.value
        val isPlaying = viewModel.isPlaying.value
        val position = viewModel.currentPosition.value
        trackAdapter.submitList(currentPlaylistSongs.map { song ->
            val isActive = song.id == currentSong?.id
            TrackUiModel(
                song = song, 
                isFavorite = favoriteTrackIds.contains(song.id.toString()), 
                isActive = isActive, 
                isPlaying = (isActive && isPlaying),
                progress = if (isActive && (song.duration > 0)) position.toFloat() / song.duration.toFloat() else 0f,
            )
        })
        // Keep the A–Z rail consistent with the list size (hidden on tiny lists)
        val letters = currentPlaylistSongs.mapNotNull { s ->
            val t = s.title.trim(); if (t.isNotEmpty() && t.first().isLetter()) t.first().uppercaseChar() else '#'
        }.toSet()
        view?.findViewById<com.music.myusiq.ui.components.AlphabetIndexBar>(R.id.alphabetIndexBar)
            ?.updateActivePositions(letters.associateWith { 0 })
    }

    private fun loadHeaderArt(song: Song?, imageView: ImageView) {
        if (song == null) {
            // Empty playlist: show a placeholder so the header isn't a blank void
            imageView.setImageResource(R.drawable.ic_playlist)
            imageView.imageTintList = android.content.res.ColorStateList.valueOf(
                com.music.myusiq.utils.ThemeUtils.getThemeColor(requireContext(), android.R.attr.colorPrimary)
            )
            startPostponedEnterTransition(); return
        }
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val bitmap = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)
                    requireContext().contentResolver.loadThumbnail(uri, Size(600, 600), null)
                } else null
            } catch (_: Exception) { null }
            withContext(Dispatchers.Main) {
                if (bitmap != null) {
                    imageView.imageTintList = null
                    imageView.setImageBitmap(bitmap)
                }
                else imageView.setImageResource(R.drawable.ic_playlist)
                startPostponedEnterTransition()
            }
        }
    }

    private companion object {
        /** Mood pages keep this curated length; "Show all N" reveals the rest. */
        const val MOOD_CURATED_LIMIT = 40
    }
}
