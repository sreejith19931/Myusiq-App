package com.music.myusiq.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.R

class AudioSettingsFragment : Fragment(R.layout.fragment_settings_audio) {
    private val viewModel: PlaybackViewModel by activityViewModels()

    @SuppressLint("UnsafeImplicitIntentLaunch")
    override fun onResume() {
        super.onResume()
        // Returning from the Last.fm browser approval: exchange the pending
        // request token for a session key.
        val root = view ?: return
        val prefs = requireContext().getSharedPreferences("scrobble_prefs", Context.MODE_PRIVATE)
        if (com.music.myusiq.utils.ScrobbleManager.pendingLastFmToken(requireContext()) != null) {
            val connected = java.util.concurrent.CompletableFuture.supplyAsync {
                com.music.myusiq.utils.ScrobbleManager.completeLastFmAuth(requireContext())
            }.get()
            if (connected) {
                updateLastFmStatus(root, prefs)
                root.findViewById<MaterialSwitch>(R.id.switchScrobbleLf).isChecked = true
            } else {
                android.widget.Toast.makeText(
                    requireContext(), R.string.scrobble_lf_login_fail, android.widget.Toast.LENGTH_LONG
                ).show()
            }
        } else {
            updateLastFmStatus(root, prefs)
        }
    }

    private fun updateLastFmStatus(root: View, prefs: android.content.SharedPreferences) {
        val status = root.findViewById<TextView>(R.id.tvLfStatus)
        val session = com.music.myusiq.utils.ScrobbleManager.lastFmSessionKey(requireContext())
        status.text = if (session.isNotBlank()) {
            getString(R.string.scrobble_lf_logged, com.music.myusiq.utils.ScrobbleManager.lastFmUsername(requireContext()))
        } else {
            getString(R.string.scrobble_lf_not_connected)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        val header = view.findViewById<View>(R.id.audioHeader)
        header.findViewById<TextView>(R.id.tvHeaderTitle).text = "Playback & Audio"
        header.findViewById<TextView>(R.id.tvHeaderSubtitle).visibility = View.GONE
        header.findViewById<View>(R.id.btnBack).apply {
            visibility = View.VISIBLE
            setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        }

        val sharedPreferences = requireContext().getSharedPreferences("scrobble_prefs", Context.MODE_PRIVATE)

        // Equalizer
        view.findViewById<View>(R.id.rowSettingsEqualizer).setOnClickListener {
            parentFragmentManager.beginTransaction()
                .setCustomAnimations(R.anim.slide_in_right, R.anim.slide_out_left, R.anim.slide_in_left, R.anim.slide_out_right)
                .add(R.id.navHostFragment, EqualizerFragment())
                .hide(this)
                .addToBackStack(null)
                .commit()
        }

        // Crossfade
        val switchCrossfade = view.findViewById<MaterialSwitch>(R.id.switchCrossfade)
        val sliderCrossfade = view.findViewById<Slider>(R.id.sliderCrossfade)
        val tvCrossfadeDesc = view.findViewById<TextView>(R.id.tvCrossfadeDesc)
        
        val isCfEnabled = sharedPreferences.getBoolean("crossfade_enabled", false)
        val cfDuration = sharedPreferences.getFloat("crossfade_duration", 2.0f)
        
        switchCrossfade.isChecked = isCfEnabled
        sliderCrossfade.visibility = if (isCfEnabled) View.VISIBLE else View.GONE
        sliderCrossfade.value = cfDuration
        tvCrossfadeDesc.text = getString(R.string.crossfade_desc, cfDuration.toInt())

        switchCrossfade.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("crossfade_enabled", isChecked) }
            sliderCrossfade.visibility = if (isChecked) View.VISIBLE else View.GONE
            viewModel.refreshAudioSettings()
        }
        
        sliderCrossfade.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                sharedPreferences.edit { putFloat("crossfade_duration", value) }
                tvCrossfadeDesc.text = getString(R.string.crossfade_desc, value.toInt())
                viewModel.refreshAudioSettings()
            }
        }

        // Bluetooth Auto-Actions
        val switchBtResume = view.findViewById<MaterialSwitch>(R.id.switchBtResume)
        switchBtResume.isChecked = sharedPreferences.getBoolean("bluetooth_resume_on_connect", false)
        switchBtResume.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("bluetooth_resume_on_connect", isChecked) }
            viewModel.notifySettingsChanged()
        }

        val switchUnplugPause = view.findViewById<MaterialSwitch>(R.id.switchUnplugPause)
        switchUnplugPause.isChecked = sharedPreferences.getBoolean("bluetooth_stop_on_unplug", true)
        switchUnplugPause.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("bluetooth_stop_on_unplug", isChecked) }
            viewModel.notifySettingsChanged()
        }


        // Fade In
        val switchFadeIn = view.findViewById<MaterialSwitch>(R.id.switchFadeIn)
        switchFadeIn.isChecked = sharedPreferences.getBoolean("audio_fade_in", false)
        switchFadeIn.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("audio_fade_in", isChecked) }
            viewModel.notifySettingsChanged()
        }

        // Mood Auto-DJ (endless mood queue)
        val switchAutoDj = view.findViewById<MaterialSwitch>(R.id.switchAutoDj)
        switchAutoDj.isChecked = sharedPreferences.getBoolean("auto_dj_enabled", true)
        switchAutoDj.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("auto_dj_enabled", isChecked) }
        }

        // Ducking
        val switchDucking = view.findViewById<MaterialSwitch>(R.id.switchDucking)
        switchDucking.isChecked = sharedPreferences.getBoolean("audio_ducking", true)
        switchDucking.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("audio_ducking", isChecked) }
            viewModel.notifySettingsChanged()
        }

        // Shake to Shuffle
        val switchShakeToShuffle = view.findViewById<MaterialSwitch>(R.id.switchShakeToShuffle)
        switchShakeToShuffle.isChecked = sharedPreferences.getBoolean("shake_to_shuffle", false)
        switchShakeToShuffle.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("shake_to_shuffle", isChecked) }
        }

        // Audio Quality Badge
        val switchQualityBadge = view.findViewById<MaterialSwitch>(R.id.switchAudioQualityBadge)
        switchQualityBadge.isChecked = sharedPreferences.getBoolean("show_audio_quality_badge", true)
        switchQualityBadge.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("show_audio_quality_badge", isChecked) }
        }

        // ReplayGain
        val switchReplayGain = view.findViewById<MaterialSwitch>(R.id.switchReplayGain)
        switchReplayGain.isChecked = sharedPreferences.getBoolean("replaygain_enabled", false)
        switchReplayGain.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("replaygain_enabled", isChecked) }
            com.music.myusiq.utils.ReplayGainUtil.clearCache()
            viewModel.notifySettingsChanged()
        }

        // Autoplay Song Radio
        val switchAutoplay = view.findViewById<MaterialSwitch>(R.id.switchAutoplayRadio)
        switchAutoplay?.isChecked = sharedPreferences.getBoolean("autoplay_song_radio", true)
        switchAutoplay?.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("autoplay_song_radio", isChecked) }
            viewModel.notifySettingsChanged()
        }

        // Player Guide
        view.findViewById<View>(R.id.rowPlayerGuide).setOnClickListener {
            val dialogView = android.view.LayoutInflater.from(requireContext()).inflate(R.layout.dialog_player_guide, null)
            com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setView(dialogView)
                .setPositiveButton(R.string.got_it) { dialog, _ -> dialog.dismiss() }
                .show()
        }

        // ---- Scrobbling ----
        val switchLb = view.findViewById<MaterialSwitch>(R.id.switchScrobbleLb)
        val panelLb = view.findViewById<View>(R.id.panelListenBrainz)
        val etLbToken = view.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etListenBrainzToken)
        val tvLbStatus = view.findViewById<TextView>(R.id.tvLbStatus)

        switchLb.isChecked = com.music.myusiq.utils.ScrobbleManager.isListenBrainzEnabled(requireContext())
        etLbToken.setText(com.music.myusiq.utils.ScrobbleManager.listenBrainzToken(requireContext()))
        panelLb.visibility = if (switchLb.isChecked) View.VISIBLE else View.GONE

        switchLb.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("scrobble_lb_enabled", isChecked) }
            panelLb.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        etLbToken.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                val token = etLbToken.text?.toString()?.trim().orEmpty()
                val changed = token != com.music.myusiq.utils.ScrobbleManager.listenBrainzToken(requireContext())
                sharedPreferences.edit { putString("scrobble_lb_token", token) }
                if (changed && token.isNotBlank()) validateListenBrainzToken(etLbToken, tvLbStatus)
                if (!changed && token.isBlank()) tvLbStatus.text = ""
            }
        }

        etLbToken.setOnEditorActionListener { _, _, _ ->
            sharedPreferences.edit { putString("scrobble_lb_token", etLbToken.text?.toString()?.trim().orEmpty()) }
            validateListenBrainzToken(etLbToken, tvLbStatus)
            false
        }

        val switchLf = view.findViewById<MaterialSwitch>(R.id.switchScrobbleLf)
        val panelLf = view.findViewById<View>(R.id.panelLastFm)
        val etLfKey = view.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etLastFmApiKey)
        val etLfSecret = view.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etLastFmSecret)

        switchLf.isChecked = com.music.myusiq.utils.ScrobbleManager.isLastFmEnabled(requireContext()) &&
            com.music.myusiq.utils.ScrobbleManager.lastFmSessionKey(requireContext()).isNotBlank()
        etLfKey.setText(com.music.myusiq.utils.ScrobbleManager.lastFmApiKey(requireContext()))
        etLfSecret.setText(com.music.myusiq.utils.ScrobbleManager.lastFmSecret(requireContext()))
        panelLf.visibility = if (switchLf.isChecked) View.VISIBLE else View.GONE

        switchLf.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit { putBoolean("scrobble_lf_enabled", isChecked) }
            panelLf.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        etLfKey.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) sharedPreferences.edit { putString("scrobble_lf_api_key", etLfKey.text?.toString()?.trim().orEmpty()) }
        }
        etLfSecret.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) sharedPreferences.edit { putString("scrobble_lf_secret", etLfSecret.text?.toString()?.trim().orEmpty()) }
        }

        view.findViewById<View>(R.id.btnLastFmLogin).setOnClickListener {
            val apiKey = etLfKey.text?.toString()?.trim().orEmpty()
            val secret = etLfSecret.text?.toString()?.trim().orEmpty()
            if (apiKey.isBlank() || secret.isBlank()) {
                android.widget.Toast.makeText(requireContext(), R.string.scrobble_lf_needs_keys, android.widget.Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            sharedPreferences.edit {
                putString("scrobble_lf_api_key", apiKey)
                putString("scrobble_lf_secret", secret)
            }
            val authUri = java.util.concurrent.CompletableFuture.supplyAsync {
                com.music.myusiq.utils.ScrobbleManager.beginLastFmAuth(requireContext())
            }.get()
            if (authUri != null) {
                try {
                    startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, authUri))
                } catch (_: Exception) {
                    android.widget.Toast.makeText(requireContext(), R.string.scrobble_lf_login_fail, android.widget.Toast.LENGTH_LONG).show()
                }
            } else {
                android.widget.Toast.makeText(requireContext(), R.string.scrobble_lf_login_fail, android.widget.Toast.LENGTH_LONG).show()
            }
        }

        updateLastFmStatus(view, sharedPreferences)
    }

    private fun validateListenBrainzToken(
        etToken: com.google.android.material.textfield.TextInputEditText,
        tvStatus: TextView,
    ) {
        val token = etToken.text?.toString()?.trim().orEmpty()
        if (token.isBlank()) return
        tvStatus.setText(R.string.scrobble_lb_fail)
        java.util.concurrent.CompletableFuture.supplyAsync {
            com.music.myusiq.utils.ScrobbleManager.validateListenBrainzToken(token)
        }.thenAccept { ok ->
            val activity = this.activity ?: return@thenAccept
            activity.runOnUiThread {
                tvStatus.setText(if (ok) R.string.scrobble_lb_ok else R.string.scrobble_lb_fail)
            }
        }
    }
}

