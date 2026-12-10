package com.music.myusiq.ui

import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.music.myusiq.R
import com.music.myusiq.domain.models.Song
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * One "Add to Playlist" flow for every screen that lists tracks, so the
 * copy in Tracks and Album details can never drift apart (fix list item UI 25).
 */
object PlaylistPicker {

    fun show(fragment: Fragment, viewModel: PlaybackViewModel, song: Song) {
        if (!fragment.isAdded) return
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val playlists = viewModel.allPlaylists.first()
            val names = mutableListOf(fragment.getString(R.string.create_new_playlist))
            names.addAll(playlists.map { it.name })
            if (!fragment.isAdded) return@launch

            val dialog = MaterialAlertDialogBuilder(fragment.requireContext())
                .setTitle(R.string.add_to_playlist)
                .setItems(names.toTypedArray()) { _, which ->
                    if (which == 0) {
                        showCreatePlaylist(fragment, viewModel, song)
                    } else {
                        val playlist = playlists[which - 1]
                        // The toast waits for the write and only reports a
                        // real success (fix list item 21).
                        viewModel.addTrackToPlaylist(song.id.toString(), playlist.id) { added ->
                            if (!fragment.isAdded) return@addTrackToPlaylist
                            val message = if (added) {
                                fragment.getString(R.string.added_to_playlist_named, playlist.name)
                            } else {
                                fragment.getString(R.string.add_to_playlist_failed)
                            }
                            Toast.makeText(fragment.requireContext(), message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            dialog
        }
    }

    private fun showCreatePlaylist(fragment: Fragment, viewModel: PlaybackViewModel, song: Song?) {
        if (!fragment.isAdded) return
        val input = TextInputEditText(fragment.requireContext())
        input.hint = fragment.getString(R.string.playlist_name_hint)
        val wrapper = FrameLayout(fragment.requireContext())
        wrapper.setPadding(45, 20, 45, 0)
        wrapper.addView(input)

        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(R.string.new_playlist)
            .setView(wrapper)
            .setPositiveButton(R.string.create) { _, _ ->
                val name = input.text?.toString().orEmpty().trim()
                if (name.isBlank()) return@setPositiveButton
                // The insert id is used directly, so a second playlist with
                // the same name cannot receive the track (fix list item 12).
                viewModel.createPlaylistAndAddTrack(name, song?.id?.toString()) { added ->
                    if (!fragment.isAdded) return@createPlaylistAndAddTrack
                    if (song != null) {
                        val message = if (added) {
                            fragment.getString(R.string.added_to_playlist_named, name)
                        } else {
                            fragment.getString(R.string.add_to_playlist_failed)
                        }
                        Toast.makeText(fragment.requireContext(), message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
