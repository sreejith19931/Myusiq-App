package com.music.myusiq.ui

import android.content.ContentUris
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.net.toUri
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bumptech.glide.Glide
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.R

class DrivingModeFragment : Fragment(R.layout.fragment_driving_mode) {
    private val viewModel: PlaybackViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val ivArt = view.findViewById<ImageView>(R.id.ivDrivingArt)
        val tvTitle = view.findViewById<TextView>(R.id.tvDrivingTitle)
        val tvArtist = view.findViewById<TextView>(R.id.tvDrivingArtist)
        val btnPrev = view.findViewById<MaterialButton>(R.id.btnDrivingPrev)
        val btnPlayPause = view.findViewById<FloatingActionButton>(R.id.btnDrivingPlayPause)
        val btnNext = view.findViewById<MaterialButton>(R.id.btnDrivingNext)
        val btnExit = view.findViewById<MaterialButton>(R.id.btnExitDriving)
        val tvElapsed = view.findViewById<TextView>(R.id.tvDrivingTimeElapsed)
        val tvTotal = view.findViewById<TextView>(R.id.tvDrivingTimeTotal)
        val progress = view.findViewById<android.widget.ProgressBar>(R.id.progressDriving)
        val btnOpenLibrary = view.findViewById<MaterialButton>(R.id.btnDrivingOpenLibrary)

        // Huge tap zones over the artwork: left = previous, right = next
        view.findViewById<View>(R.id.viewTapPrev).setOnClickListener { viewModel.playPreviousSong() }
        view.findViewById<View>(R.id.viewTapNext).setOnClickListener { viewModel.playNextSong() }

        btnPlayPause.setOnClickListener { viewModel.togglePlayPause() }
        btnPrev.setOnClickListener { viewModel.playPreviousSong() }
        btnNext.setOnClickListener { viewModel.playNextSong() }
        btnExit.setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        // UI 16: a way out of the empty screen.
        btnOpenLibrary.setOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
            viewModel.navigateToTab(R.id.dest_tracks)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.currentPlayingSong.collectLatest { song ->
                        btnOpenLibrary.visibility = if (song == null) View.VISIBLE else View.GONE
                        if (song == null) {
                            tvTitle.text = getString(R.string.driving_nothing_playing)
                            tvTitle.isSelected = false
                            tvArtist.text = ""
                            ivArt.setImageResource(R.drawable.ic_music_note_2)
                        } else {
                            tvTitle.text = song.title
                            tvArtist.text = song.artist
                            val artworkUri = ContentUris.withAppendedId(
                                "content://media/external/audio/albumart".toUri(),
                                song.albumId,
                            )
                            Glide.with(this@DrivingModeFragment)
                                .load(artworkUri)
                                .placeholder(R.drawable.ic_music_note_2)
                                .error(R.drawable.ic_music_note_2)
                                .into(ivArt)
                            
                            tvTitle.isSelected = true
                        }
                    }
                }

                launch {
                    viewModel.isPlaying.collectLatest { isPlaying ->
                        btnPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                    }
                }

                launch {
                    // Glanceable position readout for drivers
                    viewModel.currentPositionThrottled.collectLatest { pos ->
                        val dur = viewModel.currentPlayingSong.value?.duration ?: 0
                        tvElapsed.text = formatTime(pos)
                        tvTotal.text = formatTime(dur)
                        progress.progress = if (dur > 0) (pos * 1000 / dur) else 0
                    }
                }
            }
        }
    }

    private fun formatTime(ms: Int): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }
}
