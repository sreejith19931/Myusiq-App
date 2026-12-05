package com.music.myusiq.audio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Shared, live-editable configuration for [ParametricEqProcessor], persisted
 * in app_prefs. The processor follows [configVersion] so UI edits apply
 * glitch-free mid-stream.
 */
object ParametricEqStore {

    data class Band(
        val freqHz: Double,
        val gainDb: Double,
        val q: Double,
    )

    @Volatile
    var enabled: Boolean = false
        private set

    @Volatile
    var preampDb: Double = 0.0
        private set

    @Volatile
    var bands: List<Band> = emptyList()
        private set

    @Volatile
    var configVersion: Long = 0L
        private set

    private const val KEY_ENABLED = "peq_enabled"
    private const val KEY_PREAMP = "peq_preamp_db"
    private const val KEY_BANDS = "peq_bands_json"

    fun load(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        enabled = prefs.getBoolean(KEY_ENABLED, false)
        preampDb = Double.fromBits(prefs.getLong(KEY_PREAMP, 0.0.toRawBits()))
        bands = parseBandsJson(prefs.getString(KEY_BANDS, null))
        configVersion++
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
        configVersion++
    }

    fun setBands(context: Context, newBands: List<Band>, newPreampDb: Double = preampDb) {
        bands = newBands.filter { it.freqHz > 0.0 }
        preampDb = newPreampDb
        prefs(context).edit()
            .putString(KEY_BANDS, bandsToJson(bands))
            .putLong(KEY_PREAMP, preampDb.toRawBits())
            .apply()
        configVersion++
    }

    fun setPreamp(context: Context, value: Double) {
        preampDb = value
        prefs(context).edit().putLong(KEY_PREAMP, value.toRawBits()).apply()
        configVersion++
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    private fun bandsToJson(bands: List<Band>): String {
        val array = JSONArray()
        bands.forEach { b ->
            array.put(JSONObject().apply {
                put("f", b.freqHz)
                put("g", b.gainDb)
                put("q", b.q)
            })
        }
        return array.toString()
    }

    private fun parseBandsJson(json: String?): List<Band> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                Band(o.optDouble("f", 0.0), o.optDouble("g", 0.0), o.optDouble("q", 1.4))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Parses an AutoEQ parametric CSV. Accepted shapes:
     *  - optional header row ("frequency (Hz),gain (dB),q" — skipped)
     *  - optional "preamp,X,q" row → global preamp
     *  - data rows: frequency,gain,q (extra columns ignored)
     */
    fun parseAutoEqCsv(csv: String): Pair<List<Band>, Double> {
        val bands = mutableListOf<Band>()
        var preamp = 0.0
        var firstRowIsHeader = true
        csv.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val cols = line.split(',').map { it.trim() }
            if (cols.isEmpty()) return@forEach

            if (cols[0].equals("preamp", ignoreCase = true) || cols[0].equals("preamp (dB)", ignoreCase = true)) {
                preamp = cols.getOrNull(1)?.toDoubleOrNull() ?: 0.0
                return@forEach
            }

            val freq = cols.getOrNull(0)?.toDoubleOrNull()
            val gain = cols.getOrNull(1)?.toDoubleOrNull()
            val q = cols.getOrNull(2)?.toDoubleOrNull()
            if (freq == null || gain == null || q == null) {
                // Header or unsupported row — only treat the very first data-less
                // row as a header; anything else is skipped.
                return@forEach
            }
            if (firstRowIsHeader) firstRowIsHeader = false
            if (freq in 10.0..24000.0) {
                bands.add(Band(freq, gain, q.coerceIn(0.1, 18.0)))
            }
        }
        // Cap the chain at 16 bands to keep CPU sane
        return Pair(bands.take(16), preamp)
    }
}
