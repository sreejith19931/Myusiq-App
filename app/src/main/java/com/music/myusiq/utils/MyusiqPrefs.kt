package com.music.myusiq.utils

import android.content.Context
import android.content.SharedPreferences

/**
 * Typed facade over the shared "app_prefs" preferences.
 *
 * Every audio/playback setting lives here as a named constant and typed
 * accessor, so playback code never touches raw string keys. Settings screens
 * can keep writing the same keys — both sides go through this file's constants.
 */
object MyusiqPrefs {

    const val PREFS_NAME = "app_prefs"

    // --- Keys (single source of truth) ---
    const val KEY_CROSSFADE_ENABLED = "crossfade_enabled"
    const val KEY_CROSSFADE_DURATION = "crossfade_duration" // float seconds
    const val KEY_FADE_IN = "audio_fade_in"
    const val KEY_REPLAY_GAIN = "replaygain_enabled"
    const val KEY_AUTO_DJ = "auto_dj_enabled"
    const val KEY_FILTER_SHORT_AUDIO = "filter_short_audio"
    const val KEY_REVERB_PRESET = "audio_reverb_preset"
    const val KEY_PLAYBACK_SPEED = "playback_speed"
    const val KEY_BLUETOOTH_RESUME = "bluetooth_resume_on_connect"
    const val KEY_BLUETOOTH_STOP = "bluetooth_stop_on_unplug"
    const val KEY_TRACK_SORT_ORDER = "track_sort_order"
    const val KEY_TRACK_SORT_DIRECTION = "track_sort_direction"
    const val KEY_ALBUM_SORT_ORDER = "album_sort_order"
    const val KEY_ALBUM_SORT_DIRECTION = "album_sort_direction"

    fun get(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // --- Typed read helpers (escape hatch for keys not yet modeled) ---
    fun bool(prefs: SharedPreferences, key: String, def: Boolean = false): Boolean = prefs.getBoolean(key, def)
    fun int(prefs: SharedPreferences, key: String, def: Int = 0): Int = prefs.getInt(key, def)
    fun float(prefs: SharedPreferences, key: String, def: Float = 0f): Float = prefs.getFloat(key, def)
    fun string(prefs: SharedPreferences, key: String, def: String = ""): String = prefs.getString(key, def) ?: def

    // --- Audio settings ---
    fun isCrossfadeEnabled(context: Context): Boolean =
        bool(get(context), KEY_CROSSFADE_ENABLED)

    /** Stored as float by settings UI, but historically also as int - read either. */
    fun crossfadeDurationSeconds(context: Context): Float {
        val prefs = get(context)
        return try {
            prefs.getFloat(KEY_CROSSFADE_DURATION, 2.0f)
        } catch (_: ClassCastException) {
            try {
                prefs.getInt(KEY_CROSSFADE_DURATION, 2).toFloat()
            } catch (_: Exception) {
                2.0f
            }
        } catch (_: Exception) {
            2.0f
        }
    }

    fun isFadeInEnabled(context: Context): Boolean =
        bool(get(context), KEY_FADE_IN)

    fun isReplayGainEnabled(context: Context): Boolean =
        bool(get(context), KEY_REPLAY_GAIN)

    fun isAutoDjEnabled(context: Context): Boolean =
        bool(get(context), KEY_AUTO_DJ, true)

    fun isFilterShortAudioEnabled(context: Context): Boolean =
        bool(get(context), KEY_FILTER_SHORT_AUDIO, true)

    fun reverbPreset(context: Context, def: Int = 0): Int =
        int(get(context), KEY_REVERB_PRESET, def)

    fun playbackSpeed(context: Context, def: Float = 1.0f): Float =
        float(get(context), KEY_PLAYBACK_SPEED, def)

    fun resumeOnBluetoothConnect(context: Context): Boolean =
        bool(get(context), KEY_BLUETOOTH_RESUME)

    fun stopOnBluetoothUnplug(context: Context): Boolean =
        bool(get(context), KEY_BLUETOOTH_STOP, true)
}
