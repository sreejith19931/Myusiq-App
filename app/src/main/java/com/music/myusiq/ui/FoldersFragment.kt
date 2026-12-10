package com.music.myusiq.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.animation.AnimationUtils
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.search.SearchBar
import com.google.android.material.search.SearchView
import kotlinx.coroutines.launch
import java.io.File
import com.music.myusiq.domain.models.FolderItem
import com.music.myusiq.R
import com.music.myusiq.ui.adapters.FolderAdapter
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.utils.*

class FoldersFragment : Fragment(R.layout.fragment_folders), BackPressHandler {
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
    private val viewModel: PlaybackViewModel by activityViewModels()
    private var rvFolders: RecyclerView? = null
    private var swipeRefresh: SwipeRefreshLayout? = null
    private lateinit var folderAdapter: FolderAdapter
    private lateinit var searchFolderAdapter: FolderAdapter
    private lateinit var tvHeaderSubtitle: TextView
    private var searchBar: SearchBar? = null
    private var searchView: SearchView? = null
    private var rvSearchResults: RecyclerView? = null
    private var layoutSearchEmptyState: View? = null
    private var layoutEmptyState: View? = null
    private var tvFoldersEmptyText: TextView? = null
    private var btnFoldersEmptyAction: View? = null
    private var isFolderGridView = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        rvFolders = view.findViewById(R.id.rvFolders)
        swipeRefresh = view.findViewById(R.id.swipeRefreshFolders)
        val header = view.findViewById<View>(R.id.foldersHeader)
        header.findViewById<TextView>(R.id.tvHeaderTitle).setText(R.string.nav_folders)
        tvHeaderSubtitle = header.findViewById(R.id.tvHeaderSubtitle)
        
        searchBar = view.findViewById(R.id.searchBar)
        searchView = view.findViewById(R.id.searchView)
        rvSearchResults = view.findViewById(R.id.rvSearchResults)
        layoutSearchEmptyState = view.findViewById(R.id.layoutSearchEmptyState)
        layoutEmptyState = view.findViewById(R.id.layoutEmptyState)
        tvFoldersEmptyText = view.findViewById(R.id.tvFoldersEmptyText)
        btnFoldersEmptyAction = view.findViewById(R.id.btnFoldersEmptyAction)
        btnFoldersEmptyAction?.setOnClickListener { viewModel.forceScanMediaLibrary() }

        context?.let { ctx ->
            PageGuideManager.showGuideIfNeeded(
                ctx,
                pageKey = "folders",
                pageTitle = ctx.getString(R.string.folders_guide_title),
                headerIconRes = R.drawable.ic_folder,
                features = listOf(
                    GuideFeatureItem(
                        R.drawable.ic_folder,
                        ctx.getString(R.string.folders_guide_browse_title),
                        ctx.getString(R.string.folders_guide_browse_desc),
                    ),
                    GuideFeatureItem(
                        R.drawable.ic_edit,
                        ctx.getString(R.string.folders_guide_include_title),
                        ctx.getString(R.string.folders_guide_include_desc),
                    ),
                    GuideFeatureItem(
                        R.drawable.ic_play,
                        ctx.getString(R.string.folders_guide_rescan_title),
                        ctx.getString(R.string.folders_guide_rescan_desc),
                    ),
                )
            )
        }
        
        val btnToggleView = view.findViewById<ImageView>(R.id.btnToggleView)

        folderAdapter = FolderAdapter(
            onToggleFolder = { folder, isChecked ->
                viewModel.toggleFolderBlacklist(folder.absolutePath, isChecked)
            },
            onFolderClicked = { folder ->
                navigateToFolderDetails(folder)
            },
            onPlayFolderRequested = { folder ->
                val currentTrackLibrary = viewModel.originalTrackList
                val folderSongs = currentTrackLibrary.filter { song ->
                    PathMatch.isUnder(song.path.lowercase(), folder.absolutePath.lowercase())
                }
                if (folderSongs.isNotEmpty()) {
                    viewModel.playSong(folderSongs, index = 0)
                    Toast.makeText(requireContext(), R.string.folder_playing_contents, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(requireContext(), R.string.folder_no_audio, Toast.LENGTH_SHORT).show()
                }
            },
        )
        rvFolders?.adapter = folderAdapter
        rvFolders?.layoutAnimation = AnimationUtils.loadLayoutAnimation(context, R.anim.layout_animation_fall_down)
        updateLayoutConfiguration(btnToggleView)
        btnToggleView?.setOnClickListener {
            isFolderGridView = !isFolderGridView
            updateLayoutConfiguration(btnToggleView)
        }

        searchFolderAdapter = FolderAdapter(
            onToggleFolder = { folder, isChecked -> viewModel.toggleFolderBlacklist(folder.absolutePath, isChecked) },
            onFolderClicked = { folder -> navigateToFolderDetails(folder); searchView?.hide() },
            onPlayFolderRequested = { folder ->
                // Play logic
                val folderSongs = viewModel.originalTrackList.filter { s ->
                    PathMatch.isUnder(s.path.lowercase(), folder.absolutePath.lowercase())
                }
                if (folderSongs.isNotEmpty()) {
                    viewModel.playSong(folderSongs, 0)
                    searchView?.hide()
                }
            }
        )
        rvSearchResults?.layoutManager = LinearLayoutManager(requireContext())
        rvSearchResults?.adapter = searchFolderAdapter

        setupSearch()

        searchBar?.setOnMenuItemClickListener { menuItem ->
            if (menuItem.itemId == R.id.action_clear) {
                searchBar?.setText("")
                searchView?.setText("")
                viewModel.applyFilterAndSearch("")
            }
            true
        }

        swipeRefresh?.setOnRefreshListener {
            viewModel.forceScanMediaLibrary()
        }
        
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiFolderItems.collect { items ->
                        folderAdapter.submitList(items)
                        val count = items.size
                        tvHeaderSubtitle.text = resources.getQuantityString(R.plurals.number_of_folders, count, count)
                        updateEmptyState(items.isEmpty(), viewModel.isLibraryLoading.value)
                    }
                }

                launch {
                    viewModel.isLibraryLoading.collect { isLoading ->
                        swipeRefresh?.isRefreshing = isLoading
                        updateEmptyState(viewModel.uiFolderItems.value.isEmpty(), isLoading)
                    }
                }
            }
        }

        if (viewModel.uiFolderItems.value.isEmpty()) {
            viewModel.loadFolders()
        }
    }
    /**
     * During the first scan the page says it is scanning, not that the library
     * is empty, and the empty state offers a rescan. Fix list items UI 6, 29.
     */
    private fun updateEmptyState(isEmpty: Boolean, isLoading: Boolean) {
        val container = layoutEmptyState ?: return
        if (!isEmpty) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        tvFoldersEmptyText?.setText(if (isLoading) R.string.scanning_music else R.string.no_folders_found)
        btnFoldersEmptyAction?.visibility = if (isLoading) View.GONE else View.VISIBLE
    }

    private fun updateLayoutConfiguration(btnToggleView: ImageView?) {
        folderAdapter.isGridView = isFolderGridView

        if (isFolderGridView) {
            val spanCount = resources.getInteger(R.integer.album_grid_span)
            rvFolders?.layoutManager = GridLayoutManager(requireContext(), spanCount)
            btnToggleView?.setImageResource(R.drawable.ic_view_list)
        } else {
            rvFolders?.layoutManager = LinearLayoutManager(requireContext())
            btnToggleView?.setImageResource(R.drawable.ic_grid_view)
        }

        rvFolders?.invalidateItemDecorations()
    }
    private fun navigateToFolderDetails(folder: FolderItem) {
        val fragment = TracksFragment().apply {
            arguments = Bundle().apply {
                putString("folder_path", folder.absolutePath)
                putString("folder_name", folder.folderName)
            }
        }
        parentFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.slide_in_right, R.anim.slide_out_left, R.anim.slide_in_left, R.anim.slide_out_right)
            .add(R.id.navHostFragment, fragment)
            .hide(this)
            .addToBackStack(null)
            .commit()
    }

    private fun setupSearch() {
        searchView?.editText?.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s.toString()
                viewModel.applyFilterAndSearch(query)
                if (query.isEmpty()) {
                    searchBar?.setText("")
                    searchFolderAdapter.submitList(emptyList())
                    layoutSearchEmptyState?.visibility = View.GONE
                    return
                }
                val filtered = viewModel.uiFolderItems.value.filter { it.folderName.contains(query, ignoreCase = true) }
                searchFolderAdapter.submitList(filtered)
                layoutSearchEmptyState?.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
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
        rvFolders?.adapter = null
        rvFolders = null
        swipeRefresh = null
        super.onDestroyView()
    }
}
