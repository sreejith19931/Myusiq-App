package com.music.myusiq.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.gridlayout.widget.GridLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File
import com.music.myusiq.service.EqualizerManager
import com.music.myusiq.service.FftEngineManager
import com.music.myusiq.ui.components.EqualizerSpectrumView
import com.music.myusiq.ui.viewmodels.PlaybackViewModel
import com.music.myusiq.R

class EqualizerFragment : Fragment(R.layout.fragment_equalizer) {

    private val viewModel: PlaybackViewModel by activityViewModels()
    private var glPresetContainer: GridLayout? = null
    private var llBandsContainer: LinearLayout? = null
    private var switchEqualizer: MaterialSwitch? = null
    private var spinnerDeviceProfile: MaterialAutoCompleteTextView? = null
    private var llCustomSlidersWrapper: LinearLayout? = null
    private var equalizerSpectrumView: EqualizerSpectrumView? = null
    private var fftEngineManager: FftEngineManager? = null

    private val profiles = arrayOf("Device Speaker", "Wired Headphones", "Bluetooth Audio")

    private val peqImportLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val ctx = context ?: return@registerForActivityResult
        val bands = try {
            val csv = requireContext().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (csv.isNullOrBlank()) null else com.music.myusiq.audio.ParametricEqStore.parseAutoEqCsv(csv)
        } catch (_: Exception) {
            null
        }
        if (bands == null || bands.first.isEmpty()) {
            android.widget.Toast.makeText(ctx, R.string.peq_import_fail, android.widget.Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        com.music.myusiq.audio.ParametricEqStore.setBands(ctx, bands.first, bands.second)
        view?.findViewById<MaterialSwitch>(R.id.switchPeq)?.isChecked = true
        com.music.myusiq.audio.ParametricEqStore.setEnabled(ctx, true)
        rebuildPeqBands()
        android.widget.Toast.makeText(
            ctx,
            getString(R.string.peq_import_ok, bands.first.size, formatDb(bands.second)),
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    private fun formatDb(value: Double): String = String.format("%.1f", value)

    private fun rebuildPeqBands() {
        val container = view?.findViewById<LinearLayout>(R.id.llPeqBands) ?: return
        val ctx = context ?: return
        container.removeAllViews()
        val bands = com.music.myusiq.audio.ParametricEqStore.bands
        bands.forEachIndexed { index, band ->
            container.addView(buildPeqBandRow(ctx, index, band))
        }
        updatePeqSummary()
    }

    private fun updatePeqSummary() {
        val tv = view?.findViewById<TextView>(R.id.tvPeqSummary) ?: return
        val bands = com.music.myusiq.audio.ParametricEqStore.bands
        tv.text = if (bands.isEmpty()) {
            getString(R.string.peq_summary_empty)
        } else {
            getString(R.string.peq_summary, bands.size, formatDb(com.music.myusiq.audio.ParametricEqStore.preampDb))
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    @SuppressLint("SetTextI18n")
    private fun buildPeqBandRow(ctx: Context, index: Int, band: com.music.myusiq.audio.ParametricEqStore.Band): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val freqInput = android.widget.EditText(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), LinearLayout.LayoutParams.WRAP_CONTENT)
            hint = getString(R.string.peq_band_freq_hint)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(if (band.freqHz == band.freqHz.toLong().toDouble()) band.freqHz.toLong().toString() else "%.1f".format(band.freqHz))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        header.addView(freqInput)

        val gainText = TextView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) }
            text = "%+.1f dB".format(band.gainDb)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        header.addView(gainText)

        val delete = androidx.appcompat.widget.AppCompatImageButton(ctx).apply {
            setImageResource(R.drawable.ic_remove)
            setBackgroundResource(android.R.color.transparent)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = getString(R.string.peq_clear)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        }
        header.addView(delete)
        row.addView(header)

        var currentBand = band

        fun commit() {
            val freq = freqInput.text?.toString()?.toDoubleOrNull() ?: currentBand.freqHz
            com.music.myusiq.audio.ParametricEqStore.bands.toMutableList().apply {
                if (index < size) this[index] = currentBand.copy(freqHz = freq.coerceIn(10.0, 24000.0))
                com.music.myusiq.audio.ParametricEqStore.setBands(ctx, this)
            }
            updatePeqSummary()
        }

        val gainSlider = com.google.android.material.slider.Slider(ctx).apply {
            valueFrom = -12f
            valueTo = 12f
            stepSize = 0.5f
            value = band.gainDb.toFloat()
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                gainText.text = "%+.1f dB".format(value)
                currentBand = currentBand.copy(gainDb = value.toDouble())
                com.music.myusiq.audio.ParametricEqStore.bands.toMutableList().apply {
                    if (index < size) this[index] = currentBand
                    com.music.myusiq.audio.ParametricEqStore.setBands(ctx, this)
                }
                updatePeqSummary()
            }
        }
        row.addView(gainSlider)

        val qSlider = com.google.android.material.slider.Slider(ctx).apply {
            valueFrom = 0.2f
            valueTo = 16f
            stepSize = 0.1f
            value = band.q.toFloat()
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                currentBand = currentBand.copy(q = value.toDouble())
                // Q changes don't update the label text; commit via shared store
                com.music.myusiq.audio.ParametricEqStore.bands.toMutableList().apply {
                    if (index < size) this[index] = currentBand
                    com.music.myusiq.audio.ParametricEqStore.setBands(ctx, this)
                }
            }
        }
        row.addView(qSlider)

        freqInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) commit()
        }

        delete.setOnClickListener {
            val list = com.music.myusiq.audio.ParametricEqStore.bands.toMutableList()
            if (index < list.size) list.removeAt(index)
            com.music.myusiq.audio.ParametricEqStore.setBands(ctx, list)
            rebuildPeqBands()
        }

        return row
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        equalizerSpectrumView = view.findViewById(R.id.equalizerSpectrumView)
        glPresetContainer = view.findViewById(R.id.glPresetContainer)
        llCustomSlidersWrapper = view.findViewById(R.id.llCustomSlidersWrapper)
        llBandsContainer = view.findViewById(R.id.llBandsContainer)
        switchEqualizer = view.findViewById(R.id.switchEqualizer)
        spinnerDeviceProfile = view.findViewById(R.id.spinnerDeviceProfile)

        val context = context ?: return
        val safeAppContext = context.applicationContext
        val adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, profiles)
        spinnerDeviceProfile?.setAdapter(adapter)

        fftEngineManager = FftEngineManager(safeAppContext) { fft ->
            equalizerSpectrumView?.updateFftData(fft)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.audioSessionId.collectLatest { id ->
                        if (id != -1) {
                            fftEngineManager?.attachToSession(id)
                        }
                    }
                }
                launch {
                    EqualizerManager.isEqualizerEnabled.collect { isEnabled ->
                        switchEqualizer?.let {
                            if (it.isChecked != isEnabled) {
                                it.isChecked = isEnabled
                            }
                        }
                        equalizerSpectrumView?.setEqEnabled(isEnabled)
                        togglePresetContainerState(isEnabled)
                    }
                }
                launch {
                    EqualizerManager.activeHardwareRoute.collect { activeRouteIndex ->
                        if (activeRouteIndex in profiles.indices) {
                            spinnerDeviceProfile?.setText(profiles[activeRouteIndex], false)
                            EqualizerManager.switchProfile(safeAppContext, activeRouteIndex)
                            buildPresetInterfaceList()
                        }
                    }
                }
            }
        }

        switchEqualizer?.setOnCheckedChangeListener { _, isChecked ->
            EqualizerManager.toggleEqualizer(safeAppContext, isChecked)
            equalizerSpectrumView?.setEqEnabled(isChecked)
        }

        // Reverb Logic
        val toggleReverb = view.findViewById<MaterialButtonToggleGroup>(R.id.toggleReverb)
        val sharedPreferences = requireContext().getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

        when (sharedPreferences.getInt("reverb_preset", 0)) {
            0 -> toggleReverb.check(R.id.btnReverbNone)
            2 -> toggleReverb.check(R.id.btnReverbRoom)
            5 -> toggleReverb.check(R.id.btnReverbHall)
            6 -> toggleReverb.check(R.id.btnReverbPlate)
        }

        toggleReverb.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val preset = when (checkedId) {
                    R.id.btnReverbRoom -> 2
                    R.id.btnReverbHall -> 5
                    R.id.btnReverbPlate -> 6
                    else -> 0
                }
                sharedPreferences.edit { putInt("reverb_preset", preset) }
                viewModel.setReverbPreset(preset)
                if (preset > 0 && switchEqualizer?.isChecked == false) {
                    switchEqualizer?.isChecked = true
                }
                EqualizerManager.setPresetReverb(safeAppContext, preset.toShort())
            }
        }

        val sbBassBoost = view.findViewById<SeekBar>(R.id.sbBassBoost)
        val tvBassValue = view.findViewById<TextView>(R.id.tvBassValue)
        val sbVirtualizer = view.findViewById<SeekBar>(R.id.sbVirtualizer)
        val tvVirtualizerValue = view.findViewById<TextView>(R.id.tvVirtualizerValue)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    EqualizerManager.bassBoostStrength.collect { strength ->
                        val percent = (strength.toInt() * 100 / 1000)
                        tvBassValue?.text = "$percent%"
                        if (sbBassBoost?.progress != strength.toInt()) {
                            sbBassBoost?.progress = strength.toInt()
                        }
                    }
                }
                launch {
                    EqualizerManager.virtualizerStrength.collect { strength ->
                        val percent = (strength.toInt() * 100 / 1000)
                        tvVirtualizerValue?.text = "$percent%"
                        if (sbVirtualizer?.progress != strength.toInt()) {
                            sbVirtualizer?.progress = strength.toInt()
                        }
                    }
                }
            }
        }

        sbBassBoost?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    tvBassValue?.text = "${progress * 100 / 1000}%"
                    if (progress > 0 && switchEqualizer?.isChecked == false) {
                        switchEqualizer?.isChecked = true
                    }
                    EqualizerManager.setBassBoostStrength(safeAppContext, progress.toShort())
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        sbVirtualizer?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    tvVirtualizerValue?.text = "${progress * 100 / 1000}%"
                    if (progress > 0 && switchEqualizer?.isChecked == false) {
                        switchEqualizer?.isChecked = true
                    }
                    EqualizerManager.setVirtualizerStrength(safeAppContext, progress.toShort())
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        spinnerDeviceProfile?.setOnItemClickListener { _, _, position, _ ->
            EqualizerManager.switchProfile(safeAppContext, position)
            buildPresetInterfaceList()
        }
        buildPresetInterfaceList()

        view.findViewById<MaterialButton>(R.id.btnExportEqPreset)?.setOnClickListener {
            try {
                val numBands = EqualizerManager.getNumberOfBands().toInt()
                val bands = mutableMapOf<Int, Short>()
                for (i in 0 until numBands) {
                    bands[i] = EqualizerManager.getBandLevel(i.toShort())
                }
                val presetJson = """
                    {
                      "profile": "${spinnerDeviceProfile?.text ?: "Custom"}",
                      "bands": $bands,
                      "bassBoost": ${EqualizerManager.bassBoostStrength.value},
                      "virtualizer": ${EqualizerManager.virtualizerStrength.value}
                    }
                """.trimIndent()

                val file = File(requireContext().cacheDir, "myusiq_eq_preset_${System.currentTimeMillis()}.json")
                file.writeText(presetJson)

                val uri = androidx.core.content.FileProvider.getUriForFile(requireContext(), "${requireContext().packageName}.fileprovider", file)
                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(android.content.Intent.createChooser(shareIntent, "Export Equalizer Preset"))
            } catch (e: Exception) {
                android.widget.Toast.makeText(context, "Export failed: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }

        // ---- Parametric EQ ----
        val switchPeq = view.findViewById<MaterialSwitch>(R.id.switchPeq)
        switchPeq.isChecked = com.music.myusiq.audio.ParametricEqStore.enabled
        switchPeq.setOnCheckedChangeListener { _, isChecked ->
            com.music.myusiq.audio.ParametricEqStore.setEnabled(requireContext(), isChecked)
            updatePeqSummary()
        }
        view.findViewById<MaterialButton>(R.id.btnPeqImport)?.setOnClickListener {
            peqImportLauncher.launch(arrayOf("text/*", "text/csv", "application/csv", "text/plain"))
        }
        view.findViewById<MaterialButton>(R.id.btnPeqAddBand)?.setOnClickListener {
            val bands = com.music.myusiq.audio.ParametricEqStore.bands
            if (bands.size >= 16) {
                android.widget.Toast.makeText(requireContext(), R.string.peq_band_limit, android.widget.Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val newBand = com.music.myusiq.audio.ParametricEqStore.Band(1000.0, 0.0, 1.4)
            com.music.myusiq.audio.ParametricEqStore.setBands(requireContext(), bands + newBand)
            rebuildPeqBands()
        }
        view.findViewById<MaterialButton>(R.id.btnPeqClear)?.setOnClickListener {
            com.music.myusiq.audio.ParametricEqStore.setBands(requireContext(), emptyList(), 0.0)
            com.music.myusiq.audio.ParametricEqStore.setEnabled(requireContext(), false)
            switchPeq.isChecked = false
            rebuildPeqBands()
        }
        rebuildPeqBands()

        context?.let { ctx ->
            com.music.myusiq.utils.PageGuideManager.showGuideIfNeeded(
                ctx,
                pageKey = "equalizer",
                pageTitle = "Equalizer Guide",
                headerIconRes = R.drawable.ic_equalizer,
                features = listOf(
                    com.music.myusiq.utils.GuideFeatureItem(R.drawable.ic_equalizer, "Hardware Profile Auto-Switching", "Myusiq remembers separate EQ settings when using Device Speaker, Wired Headphones, or Bluetooth Audio."),
                    com.music.myusiq.utils.GuideFeatureItem(R.drawable.ic_speed, "Sound Profiles & Presets", "Tap sound profile chips (Bass Boost, Vocal Focus, Rock, Classical) to quickly switch frequency balances."),
                    com.music.myusiq.utils.GuideFeatureItem(R.drawable.ic_volume_up, "10-Band Slider Control", "Select Custom to manually adjust individual 10-band frequency sliders with smooth animated controls.")
                )
            )
        }
    }

    private fun updateSpectrumCurve() {
        val numBands = EqualizerManager.getNumberOfBands().toInt()
        val gains = ShortArray(numBands)
        for (i in 0 until numBands) {
            gains[i] = EqualizerManager.getBandLevel(i.toShort())
        }
        equalizerSpectrumView?.setBandLevels(gains)
    }

    @SuppressLint("UseKtx")
    private fun buildPresetInterfaceList() {
        val container = glPresetContainer ?: return
        container.removeAllViews()
        val safeContext = context ?: return
        val safeAppContext = safeContext.applicationContext
        val currentlySavedPreset = EqualizerManager.getActivePresetForProfile(safeAppContext)
        val allPresets = EqualizerManager.getAllPresets(safeAppContext)

        for (presetName in allPresets.keys) {
            val chip = Chip(safeContext).apply {
                text = presetName
                val typedValue = TypedValue()
                safeContext.theme.resolveAttribute(com.google.android.material.R.attr.textAppearanceLabelLarge, typedValue, true)
                if (typedValue.resourceId != 0) {
                    setTextAppearance(typedValue.resourceId)
                } else {
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge)
                }
                isCheckable = true
                isChecked = (presetName == currentlySavedPreset)
                gravity = Gravity.CENTER
                setOnClickListener { view ->
                    val clickedChip = view as Chip
                    for (i in 0 until container.childCount) {
                        val child = container.getChildAt(i) as? Chip
                        child?.isChecked = false
                    }
                    clickedChip.isChecked = true

                    if (presetName == "Custom") {
                        val activeSelection = profiles.indexOf(spinnerDeviceProfile?.text?.toString()).coerceAtLeast(0)
                        EqualizerManager.saveCustomPresetSelection(safeAppContext, activeSelection)
                        handleCustomSlidersVisibility(showSliders = true)
                    } else {
                        EqualizerManager.applyPresetToHardware(safeAppContext, presetName)
                        handleCustomSlidersVisibility(showSliders = false)
                    }
                    updateSpectrumCurve()
                }
            }

            val params = GridLayout.LayoutParams().apply {
                rowSpec = GridLayout.spec(GridLayout.UNDEFINED)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(6, 6, 6, 6)
                width = 0
            }

            chip.layoutParams = params
            container.addView(chip)
        }

        updateSpectrumCurve()
        handleCustomSlidersVisibility(currentlySavedPreset == "Custom")
        switchEqualizer?.let { togglePresetContainerState(it.isChecked) }
    }

    private fun handleCustomSlidersVisibility(showSliders: Boolean) {
        llCustomSlidersWrapper?.visibility = if (showSliders) View.VISIBLE else View.GONE
        if (showSliders) {
            buildVerticalSliders()
        }
    }

    private fun buildVerticalSliders() {
        val bandsContainer = llBandsContainer ?: return
        bandsContainer.removeAllViews()

        val numBands = EqualizerManager.getNumberOfBands().toInt()
        val range = EqualizerManager.getBandLevelRange()

        if (numBands <= 0) return

        val minLevel = range[0].toInt()
        val maxLevel = range[1].toInt()
        val safeContext = context ?: return
        val safeAppContext = safeContext.applicationContext
        val inflater = LayoutInflater.from(safeContext)

        for (band in 0 until numBands) {
            val bandIndex = band.toShort()
            val centerFreq = EqualizerManager.getCenterFrequency(bandIndex)

            val freqLabel = if (centerFreq >= 1000000) {
                "${centerFreq / 1000000} kHz"
            } else {
                "${centerFreq / 1000} Hz"
            }

            val rowView = inflater.inflate(R.layout.item_equalizer_slider, bandsContainer, false)
            val tvLabel = rowView.findViewById<TextView>(R.id.tvBandLabel)
            val tvGain = rowView.findViewById<TextView>(R.id.tvBandGain)
            val seekBar = rowView.findViewById<SeekBar>(R.id.sbBandSlider)

            val currentBandLevel = EqualizerManager.getBandLevel(bandIndex).toInt()
            val targetProgress = currentBandLevel - minLevel
            tvLabel.text = freqLabel

            val dbVal = currentBandLevel / 100f
            tvGain?.text = if (dbVal > 0) "+%.1f dB".format(dbVal) else "%.1f dB".format(dbVal)

            seekBar.max = maxLevel - minLevel

            android.animation.ObjectAnimator.ofInt(seekBar, "progress", 0, targetProgress).apply {
                duration = 300
                start()
            }

            seekBar.setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (fromUser) {
                            if (switchEqualizer?.isChecked == false) {
                                switchEqualizer?.isChecked = true
                            }
                            val finalLevel = (progress + minLevel).toShort()
                            val gainDb = finalLevel / 100f
                            tvGain?.text = if (gainDb > 0) "+%.1f dB".format(gainDb) else "%.1f dB".format(gainDb)

                            EqualizerManager.setBandLevel(safeAppContext, bandIndex, finalLevel)
                            updateSpectrumCurve()
                        }
                    }

                    override fun onStartTrackingTouch(sb: SeekBar?) {}

                    override fun onStopTrackingTouch(sb: SeekBar?) {
                        val activeSelection =
                            profiles.indexOf(spinnerDeviceProfile?.text?.toString()).coerceAtLeast(0)
                        EqualizerManager.saveCustomPresetSelection(safeAppContext, activeSelection)

                        val container = glPresetContainer ?: return
                        for (i in 0 until container.childCount) {
                            val child = container.getChildAt(i) as? Chip
                            child?.isChecked = child.text == "Custom"
                        }
                    }
                },
            )

            bandsContainer.addView(rowView)
        }
    }

    private fun togglePresetContainerState(isEnabled: Boolean) {
        glPresetContainer?.isEnabled = isEnabled
        llCustomSlidersWrapper?.isEnabled = isEnabled

        glPresetContainer?.let { container ->
            for (i in 0 until container.childCount) {
                container.getChildAt(i).isEnabled = isEnabled
            }
        }

        llBandsContainer?.let { bandsContainer ->
            for (i in 0 until bandsContainer.childCount) {
                val child = bandsContainer.getChildAt(i)
                child.findViewById<SeekBar>(R.id.sbBandSlider)?.isEnabled = isEnabled
                child.alpha = if (isEnabled) 1.0f else 0.35f
            }
        }
    }

    override fun onResume() {
        super.onResume()
        fftEngineManager?.setPaused(false)
    }

    override fun onPause() {
        fftEngineManager?.setPaused(true)
        super.onPause()
    }

    override fun onDestroyView() {
        fftEngineManager?.release()
        fftEngineManager = null
        equalizerSpectrumView = null
        glPresetContainer = null
        llBandsContainer = null
        switchEqualizer = null
        spinnerDeviceProfile = null
        llCustomSlidersWrapper = null
        super.onDestroyView()
    }
}