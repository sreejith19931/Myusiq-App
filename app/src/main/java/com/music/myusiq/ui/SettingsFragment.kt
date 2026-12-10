package com.music.myusiq.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.transition.MaterialSharedAxis
import com.music.myusiq.R
import com.music.myusiq.utils.performHapticClick

class SettingsFragment : Fragment(R.layout.fragment_settings) {

    @SuppressLint("SetTextI18n")
    private fun setUpSettingsSearch(view: View) {
        val input = view.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etSettingsSearch)
        val rows = listOf(
            view.findViewById<View>(R.id.hubAudio),
            view.findViewById<View>(R.id.hubAppearance),
            view.findViewById<View>(R.id.hubLyrics),
            view.findViewById<View>(R.id.hubLibrary),
            view.findViewById<View>(R.id.hubMaintenance),
            view.findViewById<View>(R.id.hubAbout),
            view.findViewById<View>(R.id.hubWhatsNew),
        )
        val section1 = view.findViewById<View>(R.id.sectionSound)
        val card1 = rows[0].parent.parent as android.view.ViewGroup // card containing rows 0..2
        val section2 = view.findViewById<View>(R.id.sectionLibrary)
        val card2 = rows[3].parent.parent as android.view.ViewGroup // card containing rows 3..4
        val section3 = view.findViewById<View>(R.id.sectionAbout)
        // The About card hosts its row directly (no inner LinearLayout like
        // the other two cards), so one parent step reaches the card itself
        val card3 = rows[5].parent as android.view.ViewGroup
        val card4 = rows[6].parent as android.view.ViewGroup
        val divAudioAppearance = view.findViewById<View>(R.id.divAudioAppearance)
        val divAppearanceLyrics = view.findViewById<View>(R.id.divAppearanceLyrics)
        val divLibraryMaintenance = view.findViewById<View>(R.id.divLibraryMaintenance)

        fun applyFilter(query: String) {
            val q = query.trim()
            fun matches(row: View): Boolean {
                if (q.isEmpty()) return true
                val title = row.findViewById<TextView>(R.id.tvHubTitle).text.toString()
                val subtitle = row.findViewById<TextView>(R.id.tvHubSubtitle).text.toString()
                return title.contains(q, ignoreCase = true) || subtitle.contains(q, ignoreCase = true)
            }
            val vis1 = rows.take(3).map { matches(it) }
            rows.take(3).forEachIndexed { i, row -> row.visibility = if (vis1[i]) View.VISIBLE else View.GONE }
            val vis2 = rows.drop(3).take(2).map { matches(it) }
            rows.drop(3).take(2).forEachIndexed { i, row -> row.visibility = if (vis2[i]) View.VISIBLE else View.GONE }
            val vis3 = matches(rows[5])
            rows[5].visibility = if (vis3) View.VISIBLE else View.GONE
            val vis4 = matches(rows[6])
            rows[6].visibility = if (vis4) View.VISIBLE else View.GONE

            val showS1 = q.isEmpty() || vis1.any { it }
            section1.visibility = if (showS1) View.VISIBLE else View.GONE
            card1.visibility = if (showS1) View.VISIBLE else View.GONE
            divAudioAppearance.visibility = if (vis1[0] && vis1[1]) View.VISIBLE else View.GONE
            divAppearanceLyrics.visibility = if (vis1[1] && vis1[2]) View.VISIBLE else View.GONE
            val showS2 = q.isEmpty() || vis2.any { it }
            section2.visibility = if (showS2) View.VISIBLE else View.GONE
            card2.visibility = if (showS2) View.VISIBLE else View.GONE
            divLibraryMaintenance.visibility = if (vis2[0] && vis2[1]) View.VISIBLE else View.GONE
            val showS3 = q.isEmpty() || vis3 || vis4
            section3.visibility = if (showS3) View.VISIBLE else View.GONE
            card3.visibility = if (showS3) View.VISIBLE else View.GONE
            card4.visibility = if (q.isEmpty() || vis4) View.VISIBLE else View.GONE
        }

        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                applyFilter(s?.toString() ?: "")
                // Filtered content is shorter; a stale scroll offset would
                // otherwise leave the viewport past the end (blank screen)
                val sv = view.findViewById<android.widget.ScrollView>(R.id.svSettings)
                sv.scrollTo(0, 0)
            }
        })
    }

    override fun onDestroyView() {
        android.util.Log.d("SettingsLifecycle", "onDestroyView ${hashCode()}")
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {

        super.onViewCreated(view, savedInstanceState)
        
        setUpSettingsSearch(view)
        val header = view.findViewById<View>(R.id.settingsHeader)
        header.visibility = View.VISIBLE
        header.findViewById<TextView>(R.id.tvHeaderTitle).text = "Settings"
        header.findViewById<TextView>(R.id.tvHeaderSubtitle).visibility = View.GONE
        header.findViewById<View>(R.id.btnBack).visibility = View.GONE

        view.findViewById<View>(R.id.hubAudio).performHapticClick {
            navigateTo(R.id.dest_settings_audio)
        }
        view.findViewById<View>(R.id.hubAppearance).performHapticClick {
            navigateTo(R.id.dest_settings_appearance)
        }
        view.findViewById<View>(R.id.hubLyrics).performHapticClick {
            navigateTo(R.id.dest_settings_lyrics)
        }
        view.findViewById<View>(R.id.hubLibrary).performHapticClick {
            navigateTo(R.id.dest_settings_library)
        }
        view.findViewById<View>(R.id.hubMaintenance).performHapticClick {
            navigateTo(R.id.dest_settings_maintenance)
        }
        view.findViewById<View>(R.id.hubAbout).performHapticClick {
            navigateTo(R.id.dest_about)
        }
        view.findViewById<View>(R.id.hubWhatsNew).performHapticClick {
            com.music.myusiq.utils.ChangelogManager.showChangelog(requireActivity())
        }
    }

    private fun navigateTo(destinationId: Int) {
        val fragment = createFragment(destinationId)

        exitTransition = MaterialSharedAxis(MaterialSharedAxis.X, true)
        reenterTransition = MaterialSharedAxis(MaterialSharedAxis.X, false)
        fragment.enterTransition = MaterialSharedAxis(MaterialSharedAxis.X, true)
        fragment.returnTransition = MaterialSharedAxis(MaterialSharedAxis.X, false)

        requireActivity().supportFragmentManager.beginTransaction()
            .add(R.id.navHostFragment, fragment)
            .hide(this)
            .addToBackStack(null)
            .commit()
    }


    private fun createFragment(id: Int): Fragment {
        return when (id) {
            R.id.dest_settings_audio -> AudioSettingsFragment()
            R.id.dest_settings_appearance -> AppearanceSettingsFragment()
            R.id.dest_settings_lyrics -> LyricsSettingsFragment()
            R.id.dest_settings_library -> LibrarySettingsFragment()
            R.id.dest_settings_maintenance -> MaintenanceSettingsFragment()
            R.id.dest_about -> AboutFragment()
            else -> AudioSettingsFragment()
        }
    }
}
