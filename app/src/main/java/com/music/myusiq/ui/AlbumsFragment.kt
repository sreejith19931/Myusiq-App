package com.music.myusiq.ui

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
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.search.SearchBar
import com.google.android.material.search.SearchView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.music.myusiq.domain.models.Song
import com.music.myusiq.R
import com.music.myusiq.ui.adapters.AlbumsAdapter
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.utils.*

data class AlbumUIModel(
    val name: String,
    val artist: String,
    val tracksCount: Int,
    val firstTrack: Song?,
    val dateAdded: Long = 0L,
    /** Newest usable year among the album's tracks; null when no track carries one. */
    val year: Int? = null,
    /** Most common genre of the album's tracks, already normalised. */
    val genre: String? = null,
)

class AlbumsFragment : Fragment(), BackPressHandler {
    override fun onBackPressed(): Boolean {
        if (searchView?.isShowing == true || !searchBar?.text.isNullOrEmpty() || !searchView?.editText?.text.isNullOrEmpty() || viewModel.lastSearchQuery.isNotBlank()) {
            searchView?.hide()
            searchBar?.setText("")
            searchView?.setText("")
            viewModel.applyFilterAndSearch("")
            return true
        }
        return false
    }
    private lateinit var recyclerView: RecyclerView
    private lateinit var albumsAdapter: AlbumsAdapter
    private lateinit var searchAlbumsAdapter: AlbumsAdapter
    private lateinit var tvHeaderSubtitle: TextView
    private var searchBar: SearchBar? = null
    private var searchView: SearchView? = null
    private var rvSearchResults: RecyclerView? = null
    private var layoutSearchEmptyState: View? = null
    private var layoutEmptyState: View? = null
    private var tvAlbumsEmptyText: TextView? = null
    private var btnAlbumsEmptyAction: View? = null
    private var btnSort: MaterialButton? = null
    private val viewModel: PlaybackViewModel by activityViewModels()
    private var isAlbumGridView = true
    private var albumCount = 0

    /**
     * Year and genre orders live in this fragment: [PlaybackViewModel.AlbumSortOrder]
     * stays untouched, so the four existing orders keep working as before.
     */
    private enum class ExtraAlbumSort { NONE, YEAR_NEWEST, YEAR_OLDEST, GENRE }

    private var extraSort = ExtraAlbumSort.NONE

    private companion object {
        const val UI_PREFS = "ui_prefs"
        const val KEY_ALBUM_GRID = "albums_grid_view"
        const val KEY_ALBUM_EXTRA_SORT = "albums_extra_sort"
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        return inflater.inflate(R.layout.fragment_albums, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        recyclerView = view.findViewById(R.id.albumsRecyclerView)
        val header = view.findViewById<View>(R.id.albumsHeader)
        header.findViewById<TextView>(R.id.tvHeaderTitle).text = getString(R.string.nav_albums)
        tvHeaderSubtitle = header.findViewById(R.id.tvHeaderSubtitle)
        
        searchBar = view.findViewById(R.id.searchBar)
        searchView = view.findViewById(R.id.searchView)
        rvSearchResults = view.findViewById(R.id.rvSearchResults)
        layoutSearchEmptyState = view.findViewById(R.id.layoutSearchEmptyState)
        layoutEmptyState = view.findViewById(R.id.layoutEmptyState)
        tvAlbumsEmptyText = view.findViewById(R.id.tvAlbumsEmptyText)
        btnAlbumsEmptyAction = view.findViewById(R.id.btnAlbumsEmptyAction)
        btnSort = view.findViewById(R.id.btnSort)

        val btnToggleView = view.findViewById<ImageView>(R.id.btnToggleView)

        // The grid/list choice survives rotation and tab switches (item UI 22).
        val prefs = requireContext().getSharedPreferences(UI_PREFS, android.content.Context.MODE_PRIVATE)
        isAlbumGridView = savedInstanceState?.getBoolean(KEY_ALBUM_GRID)
            ?: prefs.getBoolean(KEY_ALBUM_GRID, true)
        extraSort = runCatching {
            ExtraAlbumSort.valueOf(prefs.getString(KEY_ALBUM_EXTRA_SORT, null) ?: ExtraAlbumSort.NONE.name)
        }.getOrDefault(ExtraAlbumSort.NONE)

        setupAdapter()
        updateLayout(btnToggleView)

        btnToggleView?.setOnClickListener {
            isAlbumGridView = !isAlbumGridView
            prefs.edit().putBoolean(KEY_ALBUM_GRID, isAlbumGridView).apply()
            updateLayout(btnToggleView)
        }

        btnAlbumsEmptyAction?.setOnClickListener {
            viewModel.navigateToTab(R.id.dest_folders)
        }

        btnSort?.setOnClickListener { showAlbumSortPopup() }

        setupSearch()

        context?.let { ctx ->
            PageGuideManager.showGuideIfNeeded(
                ctx,
                pageKey = "albums",
                pageTitle = "Albums Page Guide",
                headerIconRes = R.drawable.ic_album,
                features = listOf(
                    GuideFeatureItem(R.drawable.ic_grid_view, "Grid & List Toggle", "Tap the top layout icon to toggle between visual grid cards and detailed album list mode."),
                    GuideFeatureItem(R.drawable.ic_palette, "Adaptive Album Colors", "Tap any album card to open its tracks with dynamic palette background colors."),
                    GuideFeatureItem(R.drawable.ic_sort, "Album Sorting", "Sort albums alphabetically, by artist, track count, or recently added.")
                )
            )
        }

        searchBar?.setOnMenuItemClickListener { menuItem ->
            if (menuItem.itemId == R.id.action_clear) {
                searchBar?.setText("")
                searchView?.setText("")
                viewModel.applyFilterAndSearch("")
            }
            true
        }
        // Start hidden — there is nothing to clear before the user types
        searchBar?.menu?.findItem(R.id.action_clear)?.isVisible = false

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    viewModel.songsLibrary,
                    viewModel.albumSortOrder,
                    viewModel.albumSortDirection
                ) { songs, order, direction ->
                    Triple(songs, order, direction)
                }.collectLatest { (songs, order, direction) ->
                    updateAlbums(songs, order, direction)
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.isLibraryLoading.collectLatest { isLoading ->
                    updateEmptyState(albumCount == 0, isLoading)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_ALBUM_GRID, isAlbumGridView)
    }

    /**
     * No "no albums" page during the first scan, and the empty page offers a
     * way forward. Fix list item UI 17.
     */
    private fun updateEmptyState(isEmpty: Boolean, isLoading: Boolean) {
        val container = layoutEmptyState ?: return
        if (!isEmpty) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        tvAlbumsEmptyText?.setText(if (isLoading) R.string.scanning_music else R.string.no_albums_found)
        btnAlbumsEmptyAction?.visibility = if (isLoading) View.GONE else View.VISIBLE
    }

    private fun setupAdapter() {
        albumsAdapter = AlbumsAdapter(emptyList()) { albumName, sharedView ->
            val fragment = AlbumDetailsFragment().apply {
                arguments = Bundle().apply {
                    putString(AlbumDetailsFragment.ARG_ALBUM_NAME, albumName)
                    putString("transition_name", sharedView.transitionName)
                }
            }
            parentFragmentManager.beginTransaction()
                .setReorderingAllowed(true)
                .addSharedElement(sharedView, sharedView.transitionName)
                .add(R.id.navHostFragment, fragment)
                .hide(this)
                .addToBackStack(null)
                .commit()
        }
        recyclerView.adapter = albumsAdapter
        recyclerView.layoutAnimation = AnimationUtils.loadLayoutAnimation(context, R.anim.layout_animation_fall_down)
        
        searchAlbumsAdapter = AlbumsAdapter(emptyList()) { albumName, sharedView ->
            val fragment = AlbumDetailsFragment().apply {
                arguments = Bundle().apply {
                    putString(AlbumDetailsFragment.ARG_ALBUM_NAME, albumName)
                    putString("transition_name", sharedView.transitionName)
                }
            }
            parentFragmentManager.beginTransaction()
                .setReorderingAllowed(true)
                .addSharedElement(sharedView, sharedView.transitionName)
                .add(R.id.navHostFragment, fragment)
                .hide(this)
                .addToBackStack(null)
                .commit()
            searchView?.hide()
        }
        val spanCount = resources.getInteger(R.integer.album_grid_span)
        rvSearchResults?.layoutManager = GridLayoutManager(requireContext(), spanCount)
        rvSearchResults?.adapter = searchAlbumsAdapter
    }

    private fun updateLayout(btn: ImageView?) {
        val spanCount = resources.getInteger(R.integer.album_grid_span)
        albumsAdapter.isGridView = isAlbumGridView
        recyclerView.layoutManager = if (isAlbumGridView) GridLayoutManager(requireContext(), spanCount) else LinearLayoutManager(requireContext())
        btn?.setImageResource(if (isAlbumGridView) R.drawable.ic_view_list else R.drawable.ic_grid_view)
    }

    private fun updateAlbums(
        songs: List<Song>,
        order: PlaybackViewModel.AlbumSortOrder,
        direction: PlaybackViewModel.SortDirection
    ) {
        lifecycleScope.launch(Dispatchers.Default) {
            val albums = groupAndSortAlbums(songs, order, direction)
            withContext(Dispatchers.Main) {
                albumCount = albums.size
                albumsAdapter.updateAlbums(albums)
                tvHeaderSubtitle.text = resources.getQuantityString(R.plurals.number_of_albums, albums.size, albums.size)
                updateEmptyState(albums.isEmpty(), viewModel.isLibraryLoading.value)
            }
        }
    }

    private fun groupAndSortAlbums(
        songs: List<Song>,
        order: PlaybackViewModel.AlbumSortOrder,
        direction: PlaybackViewModel.SortDirection
    ): List<AlbumUIModel> {
        val albumGroups = songs.asSequence()
            .groupBy { AlbumUtils.getGroupingKey(it.album).lowercase() }
            .map { (_, list) ->
                val first = list.first()
                val albumName = AlbumUtils.getGroupingKey(first.album)
                val distinctArtists = list.map { it.artist.trim() }
                    .filter { it.isNotBlank() }
                    .distinctBy { it.lowercase() }
                val artistName = when {
                    distinctArtists.isEmpty() -> "Unknown Artist"
                    distinctArtists.size == 1 -> distinctArtists.first()
                    else -> "Various Artists"
                }
                val maxDate = list.maxOfOrNull { it.dateAdded } ?: 0L
                // Newest usable year in the album, and the genre most of its
                // tracks agree on. Both stay null when nothing usable exists.
                val newestYear = list.mapNotNull { YearParser.parse(it.year) }.maxOrNull()
                val albumGenre = list.mapNotNull { GenreNormalizer.normalize(it.genre) }
                    .groupingBy { it }
                    .eachCount()
                    .entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    .firstOrNull()
                    ?.key
                AlbumUIModel(
                    name = albumName,
                    artist = artistName,
                    tracksCount = list.size,
                    firstTrack = first,
                    dateAdded = maxDate,
                    year = newestYear,
                    genre = albumGenre
                )
            }
            .toList()

        // Year and genre orders come first: an album without a year or a genre
        // always goes last, in either direction, so the empty ones never lead.
        when (extraSort) {
            ExtraAlbumSort.YEAR_NEWEST -> return sortAlbumsByYear(albumGroups, newestFirst = true)
            ExtraAlbumSort.YEAR_OLDEST -> return sortAlbumsByYear(albumGroups, newestFirst = false)
            ExtraAlbumSort.GENRE -> return sortAlbumsByGenre(albumGroups, direction)
            ExtraAlbumSort.NONE -> Unit
        }

        val sorted = when (order) {
            PlaybackViewModel.AlbumSortOrder.ALPHABETICAL ->
                albumGroups.sortedBy { AlbumUtils.getSortKey(it.name) }
            PlaybackViewModel.AlbumSortOrder.ARTIST ->
                albumGroups.sortedWith(compareBy({ AlbumUtils.getSortKey(it.artist) }, { AlbumUtils.getSortKey(it.name) }))
            PlaybackViewModel.AlbumSortOrder.TRACK_COUNT ->
                albumGroups.sortedWith(compareBy({ it.tracksCount }, { AlbumUtils.getSortKey(it.name) }))
            PlaybackViewModel.AlbumSortOrder.LAST_ADDED ->
                albumGroups.sortedWith(compareBy({ it.dateAdded }, { AlbumUtils.getSortKey(it.name) }))
        }

        return if (direction == PlaybackViewModel.SortDirection.DESCENDING) sorted.reversed() else sorted
    }

    private fun sortAlbumsByYear(albums: List<AlbumUIModel>, newestFirst: Boolean): List<AlbumUIModel> {
        val dated = albums.filter { it.year != null }
        val undated = albums.filter { it.year == null }.sortedBy { AlbumUtils.getSortKey(it.name) }
        val ordered = if (newestFirst) {
            dated.sortedWith(compareByDescending<AlbumUIModel> { it.year }.thenBy { AlbumUtils.getSortKey(it.name) })
        } else {
            dated.sortedWith(compareBy<AlbumUIModel> { it.year }.thenBy { AlbumUtils.getSortKey(it.name) })
        }
        return ordered + undated
    }

    private fun sortAlbumsByGenre(
        albums: List<AlbumUIModel>,
        direction: PlaybackViewModel.SortDirection
    ): List<AlbumUIModel> {
        val withGenre = albums.filter { it.genre != null }
        val withoutGenre = albums.filter { it.genre == null }.sortedBy { AlbumUtils.getSortKey(it.name) }
        val ordered = if (direction == PlaybackViewModel.SortDirection.DESCENDING) {
            withGenre.sortedWith(
                compareByDescending<AlbumUIModel> { it.genre?.lowercase() ?: "" }
                    .thenBy { AlbumUtils.getSortKey(it.name) }
            )
        } else {
            withGenre.sortedWith(
                compareBy<AlbumUIModel> { it.genre?.lowercase() ?: "" }
                    .thenBy { AlbumUtils.getSortKey(it.name) }
            )
        }
        return ordered + withoutGenre
    }

    /** Re-renders with the current lists after a sort choice that does not come from the view model. */
    private fun refreshAlbums() {
        if (!isAdded) return
        updateAlbums(
            viewModel.songsLibrary.value,
            viewModel.albumSortOrder.value,
            viewModel.albumSortDirection.value
        )
    }

    private fun showAlbumSortPopup() {
        val btnSort = btnSort ?: return
        val popupView = LayoutInflater.from(requireContext()).inflate(R.layout.layout_sort_album_popup, btnSort.parent as? ViewGroup, false)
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

        var currentOrder = viewModel.albumSortOrder.value
        var currentDir = viewModel.albumSortDirection.value

        val btnAsc = popupView.findViewById<ImageView>(R.id.btnGlobalAsc)
        val btnDesc = popupView.findViewById<ImageView>(R.id.btnGlobalDesc)
        val btnSortName = popupView.findViewById<TextView>(R.id.btnSortName)
        val btnSortArtist = popupView.findViewById<TextView>(R.id.btnSortArtist)
        val btnSortTrackCount = popupView.findViewById<TextView>(R.id.btnSortTrackCount)
        val btnSortDate = popupView.findViewById<TextView>(R.id.btnSortDate)
        val btnSortYearNewest = popupView.findViewById<TextView>(R.id.btnSortYearNewest)
        val btnSortYearOldest = popupView.findViewById<TextView>(R.id.btnSortYearOldest)
        val btnSortGenre = popupView.findViewById<TextView>(R.id.btnSortGenre)

        fun updateSortUI() {
            // The ascending/descending pair only drives the name, artist, count,
            // date and genre orders; the two year orders carry their own direction.
            val directionActive = extraSort != ExtraAlbumSort.YEAR_NEWEST && extraSort != ExtraAlbumSort.YEAR_OLDEST
            styleDirectionButton(btnAsc, directionActive && currentDir == PlaybackViewModel.SortDirection.ASCENDING)
            styleDirectionButton(btnDesc, directionActive && currentDir == PlaybackViewModel.SortDirection.DESCENDING)

            val plainOrder = extraSort == ExtraAlbumSort.NONE
            styleSortOptionItem(btnSortName, plainOrder && currentOrder == PlaybackViewModel.AlbumSortOrder.ALPHABETICAL)
            styleSortOptionItem(btnSortArtist, plainOrder && currentOrder == PlaybackViewModel.AlbumSortOrder.ARTIST)
            styleSortOptionItem(btnSortTrackCount, plainOrder && currentOrder == PlaybackViewModel.AlbumSortOrder.TRACK_COUNT)
            styleSortOptionItem(btnSortDate, plainOrder && currentOrder == PlaybackViewModel.AlbumSortOrder.LAST_ADDED)
            styleSortOptionItem(btnSortYearNewest, extraSort == ExtraAlbumSort.YEAR_NEWEST)
            styleSortOptionItem(btnSortYearOldest, extraSort == ExtraAlbumSort.YEAR_OLDEST)
            styleSortOptionItem(btnSortGenre, extraSort == ExtraAlbumSort.GENRE)
        }

        fun chooseExtraSort(sort: ExtraAlbumSort) {
            extraSort = sort
            requireContext().getSharedPreferences(UI_PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putString(KEY_ALBUM_EXTRA_SORT, sort.name).apply()
            refreshAlbums()
        }

        fun choosePlainSort(order: PlaybackViewModel.AlbumSortOrder) {
            extraSort = ExtraAlbumSort.NONE
            requireContext().getSharedPreferences(UI_PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putString(KEY_ALBUM_EXTRA_SORT, ExtraAlbumSort.NONE.name).apply()
            viewModel.sortAlbums(order, currentDir)
        }

        updateSortUI()

        btnAsc.setOnClickListener {
            currentDir = PlaybackViewModel.SortDirection.ASCENDING
            updateSortUI()
            viewModel.sortAlbums(currentOrder, currentDir)
        }

        btnDesc.setOnClickListener {
            currentDir = PlaybackViewModel.SortDirection.DESCENDING
            updateSortUI()
            viewModel.sortAlbums(currentOrder, currentDir)
        }

        btnSortName.setOnClickListener {
            currentOrder = PlaybackViewModel.AlbumSortOrder.ALPHABETICAL
            choosePlainSort(currentOrder)
            popupWindow.dismiss()
        }
        btnSortArtist.setOnClickListener {
            currentOrder = PlaybackViewModel.AlbumSortOrder.ARTIST
            choosePlainSort(currentOrder)
            popupWindow.dismiss()
        }
        btnSortTrackCount.setOnClickListener {
            currentOrder = PlaybackViewModel.AlbumSortOrder.TRACK_COUNT
            choosePlainSort(currentOrder)
            popupWindow.dismiss()
        }
        btnSortDate.setOnClickListener {
            currentOrder = PlaybackViewModel.AlbumSortOrder.LAST_ADDED
            choosePlainSort(currentOrder)
            popupWindow.dismiss()
        }
        btnSortYearNewest.setOnClickListener {
            chooseExtraSort(ExtraAlbumSort.YEAR_NEWEST)
            popupWindow.dismiss()
        }
        btnSortYearOldest.setOnClickListener {
            chooseExtraSort(ExtraAlbumSort.YEAR_OLDEST)
            popupWindow.dismiss()
        }
        btnSortGenre.setOnClickListener {
            chooseExtraSort(ExtraAlbumSort.GENRE)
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

    private fun setupSearch() {
        searchView?.editText?.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s.toString()
                viewModel.applyFilterAndSearch(query)
                // Clear (✕) only makes sense with something to clear
                searchBar?.menu?.findItem(R.id.action_clear)?.isVisible = query.isNotEmpty()
                if (query.isEmpty()) {
                    searchBar?.setText("")
                    searchAlbumsAdapter.updateAlbums(emptyList())
                    layoutSearchEmptyState?.visibility = View.GONE
                    return
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    val allSongs = viewModel.songsLibrary.value
                    val currentOrder = viewModel.albumSortOrder.value
                    val currentDir = viewModel.albumSortDirection.value

                    val filteredSongs = allSongs.filter { song ->
                        AlbumUtils.getGroupingKey(song.album).contains(query, ignoreCase = true) ||
                                song.artist.contains(query, ignoreCase = true)
                    }
                    val filteredAlbums = groupAndSortAlbums(filteredSongs, currentOrder, currentDir)

                    searchAlbumsAdapter.updateAlbums(filteredAlbums)
                    layoutSearchEmptyState?.visibility = if (filteredAlbums.isEmpty()) View.VISIBLE else View.GONE
                }
            }
            
            override fun afterTextChanged(s: Editable?) {}
        })

        searchView?.editText?.setOnEditorActionListener { v, _, _ ->
            val query = v.text.toString()
            if (query.isNotBlank()) {
                viewModel.saveSearchQuery(query)
                searchBar?.setText(query)
                searchView?.hide()
            }
            false
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        btnSort = null
    }
}
