package com.music.myusiq.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import kotlin.time.Duration.Companion.milliseconds
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.music.myusiq.domain.models.Song
import com.music.myusiq.domain.models.Playlist
import com.music.myusiq.R
import com.music.myusiq.ui.adapters.TrackAdapter
import com.music.myusiq.ui.adapters.TrackUiModel
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.ui.viewmodels.PendingTrackEdit
import com.music.myusiq.ui.components.TrackInfoBottomSheet
import com.music.myusiq.utils.*
import com.music.myusiq.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

class TracksFragment : Fragment(), BackPressHandler {
    private val viewModel: PlaybackViewModel by activityViewModels()
    private var trackAdapter: TrackAdapter? = null
    private var rvTracks: RecyclerView? = null
    private var etSearch: TextInputEditText? = null
    private var layoutEmptyState: View? = null
    private var btnEmptyAction: View? = null
    private var swipeRefresh: SwipeRefreshLayout? = null
    private var tvHeaderTitle: TextView? = null
    private var tvHeaderSubtitle: TextView? = null
    private var btnSort: MaterialButton? = null
    private var btnBatchEdit: MaterialButton? = null
    private var fabShuffleAll: ExtendedFloatingActionButton? = null
    private var fabGoToTop: View? = null
    private var layoutShimmer: View? = null
    private var btnBack: View? = null
    private var isSelectionMode = false
    private var activeAlphabetMap: Map<Char, Int> = emptyMap()
    private val selectedSongs = MutableStateFlow<Set<Long>>(emptySet())

    private var lastSortOrder: PlaybackViewModel.TrackSortOrder? = null
    private var lastSortDirection: PlaybackViewModel.SortDirection? = null
    private var currentTrackList: List<Song> = emptyList()

    override fun onBackPressed(): Boolean {
        if (isSelectionMode || selectedSongs.value.isNotEmpty()) {
            isSelectionMode = false
            selectedSongs.value = emptySet()
            btnBatchEdit?.visibility = View.GONE
            return true
        }
        if (!etSearch?.text.isNullOrEmpty() || viewModel.lastSearchQuery.isNotBlank()) {
            etSearch?.setText("")
            etSearch?.clearFocus()
            viewModel.applyFilterAndSearch("")
            return true
        }
        return false
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        return inflater.inflate(R.layout.fragment_tracks, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        rvTracks = view.findViewById(R.id.rvTracks)
        etSearch = view.findViewById(R.id.etSearch)
        layoutEmptyState = view.findViewById(R.id.layoutEmptyState)
        btnEmptyAction = view.findViewById(R.id.btnEmptyAction)
        
        swipeRefresh = view.findViewById(R.id.swipeRefreshTracks)
        val header = view.findViewById<View>(R.id.tracksHeader)
        tvHeaderTitle = header.findViewById(R.id.tvHeaderTitle)
        tvHeaderSubtitle = header.findViewById(R.id.tvHeaderSubtitle)
        btnBack = header.findViewById(R.id.btnBack)
        
        val folderPath = arguments?.getString("folder_path")
        val folderName = arguments?.getString("folder_name")
        
        if (folderPath != null) {
            tvHeaderTitle?.text = folderName ?: getString(R.string.folder_chip)
            btnBack?.visibility = View.VISIBLE
            btnBack?.setOnClickListener { parentFragmentManager.popBackStack() }
        } else {
            tvHeaderTitle?.text = getString(R.string.nav_tracks)
            btnBack?.visibility = View.GONE
        }
        
        btnSort = view.findViewById(R.id.btnSort)
        btnBatchEdit = view.findViewById(R.id.btnBatchEdit)
        fabShuffleAll = view.findViewById(R.id.fabShuffleAll)
        fabGoToTop = view.findViewById(R.id.fabGoToTop)
        layoutShimmer = view.findViewById(R.id.layoutShimmer)

        setupRecyclerView()
        setupObservers()
        setupSearch()

        swipeRefresh?.setOnRefreshListener { viewModel.forceScanMediaLibrary() }
        btnEmptyAction?.setOnClickListener { viewModel.forceScanMediaLibrary() }
        fabShuffleAll?.setOnClickListener {
            if (currentTrackList.isNotEmpty()) {
                viewModel.shuffleAllTracks(currentTrackList)
            }
        }
        
        fabGoToTop?.setOnClickListener {
            rvTracks?.smoothScrollToPosition(0)
        }
        
        btnBatchEdit?.setOnClickListener { toggleSelectionMode() }

        // Sorting dialog logic
        btnSort?.setOnClickListener { showSortPopup() }

        context?.let { ctx ->
            PageGuideManager.showGuideIfNeeded(
                ctx,
                pageKey = "tracks",
                pageTitle = "Tracks Page Guide",
                headerIconRes = R.drawable.ic_tracks,
                features = listOf(
                    GuideFeatureItem(R.drawable.ic_fast_forward, "A-Z FastScroller", "Drag the vertical thumb handle on the right edge to jump alphabetically through tracks."),
                    GuideFeatureItem(R.drawable.ic_edit, "Batch Selection Mode", "Long-press any track to enter multi-select mode for editing, deleting, or adding multiple songs to playlists."),
                    GuideFeatureItem(R.drawable.ic_shuffle, "Shuffle All FAB", "Tap the floating shuffle button to start a random mix of all local tracks instantly.")
                )
            )
        }
    }

    private fun toggleSelectionMode() {
        if (isSelectionMode) {
            showBatchActionsDialog()
            return
        }
        isSelectionMode = true
        btnBatchEdit?.visibility = View.VISIBLE
    }

    private fun showBatchActionsDialog() {
        val options = arrayOf(
            getString(R.string.tracks_option_edit_metadata),
            getString(R.string.add_to_playlist),
            getString(R.string.tracks_option_delete_device),
            getString(R.string.tracks_clear_selection),
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.tracks_batch_actions, selectedSongs.value.size))
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showBatchEditDialog()
                    1 -> showBatchAddToPlaylistDialog()
                    2 -> showBatchDeleteDialog()
                    3 -> {
                        isSelectionMode = false
                        selectedSongs.value = emptySet()
                        btnBatchEdit?.visibility = View.GONE
                    }
                }
            }
            .show()
    }

    private fun showBatchEditDialog() {
        val dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_batch_edit, null)
        val etArtist = dialogView.findViewById<TextInputEditText>(R.id.etBatchArtist)
        val etAlbum = dialogView.findViewById<TextInputEditText>(R.id.etBatchAlbum)
        val etGenre = dialogView.findViewById<TextInputEditText>(R.id.etBatchGenre)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.tracks_batch_edit, selectedSongs.value.size))
            .setView(dialogView)
            .setPositiveButton("Save") { _, _ ->
                val artist = etArtist.text?.toString().orEmpty()
                val album = etAlbum.text?.toString().orEmpty()
                val genre = etGenre.text?.toString().orEmpty()

                val updates = viewModel.songsLibrary.value.asSequence()
                    .filter { selectedSongs.value.contains(it.id) }
                    .map { song ->
                        PendingTrackEdit(
                            songId = song.id,
                            title = song.title,
                            artist = artist.ifBlank { song.artist },
                            album = album.ifBlank { song.album },
                            genre = genre,
                            path = song.path
                        )
                    }
                    .toList()
                viewModel.requestBulkMetadataUpdate(requireContext(), updates)
                toggleSelectionMode()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showBatchAddToPlaylistDialog() {
        viewLifecycleOwner.lifecycleScope.launch {
            val playlists = viewModel.allPlaylists.first()
            val names = playlists.map { it.name }.toTypedArray()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.add_to_playlist)
                .setItems(names) { _, which ->
                    // The message waits for the writes and reports the real count.
                    val playlistId = playlists[which].id
                    val playlistLabel = playlists[which].name
                    val ids = selectedSongs.value.toList()
                    var done = 0
                    ids.forEachIndexed { index, id ->
                        viewModel.addTrackToPlaylist(id.toString(), playlistId) { added ->
                            if (added) done++
                            if (index == ids.lastIndex) {
                                val message = if (done > 0) {
                                    getString(R.string.tracks_added_to_playlist, done, playlistLabel)
                                } else {
                                    getString(R.string.add_to_playlist_failed)
                                }
                                Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    toggleSelectionMode()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun showBatchDeleteDialog() {
        val count = selectedSongs.value.size
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.tracks_delete_title)
            .setMessage(getString(R.string.tracks_delete_message, count))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                val songsToDelete = viewModel.songsLibrary.value.filter { selectedSongs.value.contains(it.id) }
                viewModel.deleteTracksFromStorage(requireContext(), songsToDelete)
                isSelectionMode = false
                selectedSongs.value = emptySet()
                btnBatchEdit?.visibility = View.GONE
            }
            .show()
    }

    private fun setupRecyclerView() {
        trackAdapter = TrackAdapter(
            onTrackClicked = { song, imageView, position -> 
                if (isSelectionMode) {
                    toggleSongSelection(song.id)
                } else {
                    // Close keyboard if open when selecting a track to play
                    try {
                        val imm = requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                        etSearch?.windowToken?.let { token ->
                            imm.hideSoftInputFromWindow(token, 0)
                        }
                        etSearch?.clearFocus()
                    } catch (_: Exception) {}

                    val list = trackAdapter?.currentList?.map { it.song }.orEmpty()
                    if (position in list.indices) {
                        (activity as? MainActivity)?.playFromView(list, position, imageView)
                    }
                }
            },
            onTrackLongClicked = { song ->
                if (!isSelectionMode) {
                    isSelectionMode = true
                    btnBatchEdit?.visibility = View.VISIBLE
                    btnBatchEdit?.setIconResource(R.drawable.ic_edit)
                }
                toggleSongSelection(song.id)
            },
            onOptionSelected = { song, id -> 
                when (id) {
                    R.id.action_play_next -> viewModel.insertIntoQueueNext(song)
                    R.id.action_add_to_queue -> viewModel.appendToQueue(song)
                    R.id.action_start_radio -> viewModel.playMoreLikeThis(song)
                    R.id.action_add_to_playlist -> showAddToPlaylistDialog(song)
                    R.id.action_make_ringtone -> viewModel.setAsRingtone(requireContext(), song)
                    R.id.action_edit_tags -> showTrackInfo(song, startEdit = true)
                    R.id.action_track_info -> showTrackInfo(song, startEdit = false)
                    R.id.action_trim_audio -> navigateToTrimmer(song)
                    R.id.action_delete -> viewModel.deleteTrackFromStorage(requireContext(), song)
                }
            },
            menuCustomizer = { _, menu ->
                menu.findItem(R.id.action_remove_from_playlist)?.isVisible = false
            }
        )

        rvTracks?.apply {
            adapter = trackAdapter
            layoutManager = LinearLayoutManager(requireContext())
            layoutAnimation = AnimationUtils.loadLayoutAnimation(context, R.anim.layout_animation_fall_down)
            
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    super.onScrolled(recyclerView, dx, dy)
                    val firstVisible = (layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: 0
                    if (firstVisible > 0) {
                        if (fabShuffleAll?.visibility == View.VISIBLE) fabShuffleAll?.hide()
                        if (fabGoToTop?.visibility != View.VISIBLE) fabGoToTop?.visibility = View.VISIBLE
                    } else {
                        if (fabShuffleAll?.visibility != View.VISIBLE) fabShuffleAll?.show()
                        if (fabGoToTop?.visibility == View.VISIBLE) fabGoToTop?.visibility = View.GONE
                    }

                    val currentList = trackAdapter?.currentList
                    if (currentList != null && firstVisible in currentList.indices) {
                        val currentSong = currentList[firstVisible].song
                        val initial = currentSong.title.trim().firstOrNull() ?: '#'
                        
                        val indexBar = view?.findViewById<com.music.myusiq.ui.components.AlphabetIndexBar>(R.id.alphabetIndexBar)
                        if (indexBar != null) {
                            val targetChar = if (initial.isLetter()) initial.uppercaseChar() else '#'
                            val charIndex = indexBar.alphabet.indexOf(targetChar)
                            if (charIndex != -1) {
                                val firstView = (layoutManager as? LinearLayoutManager)?.findViewByPosition(firstVisible)
                                val itemOffsetFraction = if (firstView != null && firstView.height > 0) {
                                    (-firstView.top.toFloat() / firstView.height.toFloat()).coerceIn(0f, 1f)
                                } else 0f

                                val activeEntries = indexBar.alphabet.mapNotNull { ch -> activeAlphabetMap[ch]?.let { pos -> ch to pos } }
                                val currentEntryIdx = activeEntries.indexOfFirst { it.first == targetChar }

                                val sectionFraction = if (currentEntryIdx != -1 && currentEntryIdx < activeEntries.size - 1) {
                                    val startPos = activeEntries[currentEntryIdx].second
                                    val nextPos = activeEntries[currentEntryIdx + 1].second
                                    if (nextPos > startPos) {
                                        ((firstVisible.toFloat() + itemOffsetFraction - startPos.toFloat()) / (nextPos - startPos).toFloat()).coerceIn(0f, 1f)
                                    } else itemOffsetFraction * 0.3f
                                } else itemOffsetFraction * 0.3f
                                
                                val floatIndex = charIndex + sectionFraction
                                indexBar.setSelectedFloatIndex(floatIndex)
                            }
                        }
                    }
                }
            })
        }

        val alphabetIndexBar = view?.findViewById<com.music.myusiq.ui.components.AlphabetIndexBar>(R.id.alphabetIndexBar)
        val cardAlphabetBubble = view?.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardAlphabetBubble)
        val tvAlphabetBubbleText = view?.findViewById<TextView>(R.id.tvAlphabetBubbleText)

        if (alphabetIndexBar != null && cardAlphabetBubble != null && tvAlphabetBubbleText != null) {
            alphabetIndexBar.attachBubbleViews(cardAlphabetBubble, tvAlphabetBubbleText)
            alphabetIndexBar.onLetterSelectedListener = { pos, _ ->
                (rvTracks?.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(pos, 0)
            }
        }
    }

    private fun updateActiveAlphabetIndexes(songs: List<Song>) {
        val map = mutableMapOf<Char, Int>()
        for (i in songs.indices) {
            val title = songs[i].title.trim()
            val initial = if (title.isNotEmpty() && title.first().isLetter()) {
                title.first().uppercaseChar()
            } else {
                '#'
            }
            if (!map.containsKey(initial)) {
                map[initial] = i
            }
        }
        activeAlphabetMap = map
        view?.findViewById<com.music.myusiq.ui.components.AlphabetIndexBar>(R.id.alphabetIndexBar)?.updateActivePositions(map)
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

    private fun toggleSongSelection(id: Long) {
        val current = selectedSongs.value.toMutableSet()
        if (current.contains(id)) current.remove(id)
        else current.add(id)
        selectedSongs.value = current
        
        if (current.isEmpty()) {
            isSelectionMode = false
            btnBatchEdit?.visibility = View.GONE
        } else {
            btnBatchEdit?.visibility = View.VISIBLE
        }
    }

    private fun showTrackInfo(song: Song, startEdit: Boolean = false) {
        TrackInfoBottomSheet.newInstance(song.id, startEdit).show(childFragmentManager, "track_info")
    }

    private fun showAddToPlaylistDialog(song: Song) {
        // Shared with Album details (fix list item UI 25).
        PlaylistPicker.show(this, viewModel, song)
    }

    override fun onResume() {
        super.onResume()
        if (etSearch?.text.isNullOrEmpty()) {
            viewModel.applyFilterAndSearch("")
        }
    }

    private fun setupObservers() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        viewModel.displayedSongs,
                        viewModel.currentPlayingSong,
                        viewModel.isPlaying,
                        viewModel.favoriteTrackIds,
                        viewModel.artworkRefreshSignatures,
                        selectedSongs
                    ) { args: Array<Any?> ->
                        withContext(Dispatchers.Default) {
                            @Suppress("UNCHECKED_CAST")
                            val allSongs = args[0] as? List<Song> ?: emptyList()
                            val currentSong = args[1] as? Song
                            val isPlaying = args[2] as? Boolean ?: false
                            val favorites = args[3] as? Set<String> ?: emptySet()
                            val signatures = args[4] as? Map<String, Long> ?: emptyMap()
                            val selected = args[5] as? Set<Long> ?: emptySet()
                            val position = viewModel.currentPositionThrottled.value

                            val folderPath = arguments?.getString("folder_path")
                            val songs = if (folderPath != null) {
                                allSongs.filter { PathMatch.isUnder(it.path.lowercase(), folderPath.lowercase()) }
                            } else {
                                allSongs
                            }

                            songs.map { song ->
                                val normPath = PlatformUtils.normalizePath(song.path)
                                val isActive = song.id == currentSong?.id
                                TrackUiModel(
                                    song = song,
                                    isFavorite = favorites.contains(song.id.toString()),
                                    isActive = isActive,
                                    isPlaying = isActive && isPlaying,
                                    isSelected = selected.contains(song.id),
                                    progress = if (isActive && (song.duration > 0)) position.toFloat() / song.duration.toFloat() else 0f,
                                    artworkSignature = signatures[normPath] ?: signatures[song.id.toString()] ?: 0L
                                )
                            }
                        }
                    }.collectLatest { uiModels ->
                        currentTrackList = uiModels.map { it.song }
                        val currentOrder = viewModel.currentSortOrder
                        val currentDir = viewModel.currentSortDirection
                        val hasSortChanged = lastSortOrder != currentOrder || lastSortDirection != currentDir
                        
                        trackAdapter?.submitList(uiModels) {
                            if (hasSortChanged && lastSortOrder != null) {
                                rvTracks?.scrollToPosition(0)
                            }
                        }
                        updateActiveAlphabetIndexes(uiModels.map { it.song })
                        
                        lastSortOrder = currentOrder
                        lastSortDirection = currentDir

                        // Counters are translatable plurals (fix list item UI 11).
                        val selectedCount = selectedSongs.value.size
                        val query = viewModel.lastSearchQuery.trim()
                        tvHeaderSubtitle?.text = when {
                            isSelectionMode -> resources.getQuantityString(
                                R.plurals.tracks_selected_count, selectedCount, selectedCount
                            )
                            query.isNotEmpty() -> resources.getQuantityString(
                                R.plurals.search_match_count, uiModels.size, uiModels.size
                            )
                            else -> resources.getQuantityString(
                                R.plurals.tracks_count, uiModels.size, uiModels.size
                            )
                        }

                        updateEmptyState(uiModels.isEmpty(), query)
                    }
                }

                launch {
                    viewModel.currentPositionThrottled.collectLatest { position ->
                        val adapter = trackAdapter ?: return@collectLatest
                        val currentSong = viewModel.currentPlayingSong.value ?: return@collectLatest
                        if (currentSong.duration <= 0) return@collectLatest
                        val list = adapter.currentList
                        val index = list.indexOfFirst { it.song.id == currentSong.id }
                        if (index in list.indices) {
                            val progress = position.toFloat() / currentSong.duration.toFloat()
                            adapter.notifyItemChanged(index, progress)
                        }
                    }
                }

                launch { viewModel.isLibraryLoading.collectLatest { isLoading -> 
                    swipeRefresh?.isRefreshing = isLoading
                    layoutShimmer?.visibility = if (isLoading) View.VISIBLE else View.GONE
                    rvTracks?.visibility = if (isLoading) View.GONE else View.VISIBLE
                    btnBatchEdit?.visibility = if (isLoading || !isSelectionMode) View.GONE else View.VISIBLE
                } }

            }
        }
    }


    /**
     * Two empty states: a real empty library (rescan) and a search with no
     * match (clear the query). Fix list item UI 7.
     */
    private fun updateEmptyState(isEmpty: Boolean, query: String) {
        val container = layoutEmptyState ?: return
        if (!isEmpty || viewModel.isLibraryLoading.value) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        val searching = query.isNotEmpty()
        view?.findViewById<TextView>(R.id.tvEmptyTitle)?.text = if (searching) {
            getString(R.string.no_tracks_match_query, query)
        } else {
            getString(R.string.no_songs_found)
        }
        (btnEmptyAction as? MaterialButton)?.apply {
            text = getString(if (searching) R.string.clear_search else R.string.refresh)
            setOnClickListener {
                if (searching) {
                    etSearch?.setText("")
                    viewModel.applyFilterAndSearch("")
                } else {
                    viewModel.forceScanMediaLibrary()
                }
            }
        }
    }

    private fun setupSearch() {
        etSearch?.hint = getString(R.string.search)
        etSearch?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                etSearch?.hint = null
            } else {
                if (etSearch?.text.isNullOrEmpty()) {
                    etSearch?.hint = getString(R.string.search)
                }
            }
        }
        
        etSearch?.setOnClickListener {
            etSearch?.hint = null
        }

        etSearch?.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                viewModel.applyFilterAndSearch(s.toString())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        etSearch?.setOnEditorActionListener { v, _, _ ->
            val query = v.text.toString()
            if (query.isNotBlank()) {
                viewModel.saveSearchQuery(query)
                // Hide keyboard on search action
                val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(v.windowToken, 0)
            }
            false
        }
    }

    private fun showSortPopup() {
        val btnSort = btnSort ?: return
        val popupView = LayoutInflater.from(requireContext()).inflate(R.layout.layout_sort_popup, btnSort.parent as? ViewGroup, false)
        val width = (180 * resources.displayMetrics.density).toInt()
        val popupWindow = PopupWindow(
            popupView,
            width,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            elevation = 10f
            overlapAnchor = false
        }

        var order = viewModel.trackSortOrder.value
        var direction = viewModel.trackSortDirection.value

        val btnAsc = popupView.findViewById<ImageView>(R.id.btnGlobalAsc)
        val btnDesc = popupView.findViewById<ImageView>(R.id.btnGlobalDesc)

        val btnSortName = popupView.findViewById<TextView>(R.id.btnSortName)
        val btnSortDate = popupView.findViewById<TextView>(R.id.btnSortDate)
        val btnSortSize = popupView.findViewById<TextView>(R.id.btnSortSize)
        val btnSortPopular = popupView.findViewById<TextView>(R.id.btnSortPopular)
        val btnSortArtist = popupView.findViewById<TextView>(R.id.btnSortArtist)
        val btnSortAlbum = popupView.findViewById<TextView>(R.id.btnSortAlbum)
        val btnSortRecentlyPlayed = popupView.findViewById<TextView>(R.id.btnSortRecentlyPlayed)
        val btnSortYearNewest = popupView.findViewById<TextView>(R.id.btnSortYearNewest)
        val btnSortYearOldest = popupView.findViewById<TextView>(R.id.btnSortYearOldest)
        val btnSortGenre = popupView.findViewById<TextView>(R.id.btnSortGenre)

        fun updateUI() {
            styleDirectionButton(btnAsc, direction == PlaybackViewModel.SortDirection.ASCENDING)
            styleDirectionButton(btnDesc, direction == PlaybackViewModel.SortDirection.DESCENDING)

            styleSortOptionItem(btnSortName, order == PlaybackViewModel.TrackSortOrder.ALPHABETICAL)
            styleSortOptionItem(btnSortDate, order == PlaybackViewModel.TrackSortOrder.LAST_ADDED)
            styleSortOptionItem(btnSortSize, order == PlaybackViewModel.TrackSortOrder.SIZE)
            styleSortOptionItem(btnSortPopular, order == PlaybackViewModel.TrackSortOrder.MOST_POPULAR)
            styleSortOptionItem(btnSortArtist, order == PlaybackViewModel.TrackSortOrder.ARTIST)
            styleSortOptionItem(btnSortAlbum, order == PlaybackViewModel.TrackSortOrder.ALBUM)
            styleSortOptionItem(btnSortRecentlyPlayed, order == PlaybackViewModel.TrackSortOrder.RECENTLY_PLAYED)
            styleSortOptionItem(btnSortYearNewest, order == PlaybackViewModel.TrackSortOrder.YEAR_NEWEST)
            styleSortOptionItem(btnSortYearOldest, order == PlaybackViewModel.TrackSortOrder.YEAR_OLDEST)
            styleSortOptionItem(btnSortGenre, order == PlaybackViewModel.TrackSortOrder.GENRE)
        }

        updateUI()

        btnAsc.setOnClickListener {
            direction = PlaybackViewModel.SortDirection.ASCENDING
            updateUI()
            viewModel.sortTracks(order, direction)
        }

        btnDesc.setOnClickListener {
            direction = PlaybackViewModel.SortDirection.DESCENDING
            updateUI()
            viewModel.sortTracks(order, direction)
        }

        btnSortName.setOnClickListener {
            order = PlaybackViewModel.TrackSortOrder.ALPHABETICAL
            viewModel.sortTracks(order, direction)
            popupWindow.dismiss()
        }
        btnSortDate.setOnClickListener {
            order = PlaybackViewModel.TrackSortOrder.LAST_ADDED
            viewModel.sortTracks(order, direction)
            popupWindow.dismiss()
        }
        btnSortSize.setOnClickListener {
            order = PlaybackViewModel.TrackSortOrder.SIZE
            viewModel.sortTracks(order, direction)
            popupWindow.dismiss()
        }
        btnSortPopular.setOnClickListener {
            order = PlaybackViewModel.TrackSortOrder.MOST_POPULAR
            viewModel.sortTracks(order, direction)
            popupWindow.dismiss()
        }
        btnSortArtist.setOnClickListener {
            order = PlaybackViewModel.TrackSortOrder.ARTIST
            viewModel.sortTracks(order, direction)
            popupWindow.dismiss()
        }
        btnSortAlbum.setOnClickListener {
            order = PlaybackViewModel.TrackSortOrder.ALBUM
            viewModel.sortTracks(order, direction)
            popupWindow.dismiss()
        }
        btnSortRecentlyPlayed.setOnClickListener {
            order = PlaybackViewModel.TrackSortOrder.RECENTLY_PLAYED
            viewModel.sortTracks(order, direction)
            popupWindow.dismiss()
        }
        // The year pairs carry their own direction: newest first and oldest
        // first are two separate choices, so the arrow buttons do not fight them.
        btnSortYearNewest.setOnClickListener {
            order = PlaybackViewModel.TrackSortOrder.YEAR_NEWEST
            viewModel.sortTracks(order, PlaybackViewModel.SortDirection.DESCENDING)
            popupWindow.dismiss()
        }
        btnSortYearOldest.setOnClickListener {
            order = PlaybackViewModel.TrackSortOrder.YEAR_OLDEST
            viewModel.sortTracks(order, PlaybackViewModel.SortDirection.ASCENDING)
            popupWindow.dismiss()
        }
        btnSortGenre.setOnClickListener {
            order = PlaybackViewModel.TrackSortOrder.GENRE
            viewModel.sortTracks(order, direction)
            popupWindow.dismiss()
        }

        popupWindow.showAsDropDown(btnSort, 0, 10, Gravity.END)
    }

    private fun styleSortOptionItem(textView: TextView, isSelected: Boolean) {
        val context = textView.context
        if (isSelected) {
            val primaryColor = ThemeUtils.getThemeColor(context, android.R.attr.colorPrimary)
            val secondaryContainer = ThemeUtils.getThemeColor(context, com.google.android.material.R.attr.colorSecondaryContainer)

            textView.setTextColor(primaryColor)
            textView.setTypeface(null, Typeface.BOLD)

            val checkDrawable = ContextCompat.getDrawable(context, R.drawable.ic_check)?.mutate()
            checkDrawable?.setTint(primaryColor)
            textView.setCompoundDrawablesWithIntrinsicBounds(null, null, checkDrawable, null)

            val shape = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * context.resources.displayMetrics.density
                setColor(secondaryContainer)
            }
            textView.background = shape
        } else {
            val onSurfaceColor = ThemeUtils.getThemeColor(context, com.google.android.material.R.attr.colorOnSurface)
            textView.setTextColor(onSurfaceColor)
            textView.setTypeface(null, Typeface.NORMAL)
            textView.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null)
            textView.background = null
        }
    }

    private fun styleDirectionButton(button: ImageView, isActive: Boolean) {
        val context = button.context
        if (isActive) {
            val primaryContainer = ThemeUtils.getThemeColor(context, com.google.android.material.R.attr.colorPrimaryContainer)
            val onPrimaryContainer = ThemeUtils.getThemeColor(context, com.google.android.material.R.attr.colorOnPrimaryContainer)
            button.alpha = 1.0f
            button.backgroundTintList = ColorStateList.valueOf(primaryContainer)
            button.imageTintList = ColorStateList.valueOf(onPrimaryContainer)
        } else {
            val onSurface = ThemeUtils.getThemeColor(context, com.google.android.material.R.attr.colorOnSurface)
            button.alpha = 0.4f
            button.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            button.imageTintList = ColorStateList.valueOf(onSurface)
        }
    }

    override fun onDestroyView() {
        rvTracks = null
        etSearch = null
        layoutEmptyState = null
        btnEmptyAction = null
        swipeRefresh = null
        tvHeaderTitle = null
        tvHeaderSubtitle = null
        btnSort = null
        btnBatchEdit = null
        fabShuffleAll = null
        fabGoToTop = null
        layoutShimmer = null
        trackAdapter = null
        super.onDestroyView()
    }
}
