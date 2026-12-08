package com.music.myusiq.utils

import android.content.Context
import android.net.Uri
import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Scrobbling to ListenBrainz (token-based, no signup key needed) and
 * Last.fm (API key + secret + browser auth flow).
 *
 * Submission policy follows the audioscrobbler standard: a listen counts
 * once the user has played half the track or 4 minutes, whichever is
 * shorter. The service decides eligibility; this class only ships.
 */
object ScrobbleManager {

    private const val TAG = "ScrobbleManager"
    private const val LB_URL = "https://api.listenbrainz.org/1/submit-listens"
    private const val LF_API = "https://ws.audioscrobbler.com/2.0/"
    private const val LF_AUTH_URL = "https://www.last.fm/api/auth/"

    data class ScrobbleMeta(
        val title: String,
        val artist: String,
        val album: String = "",
        val durationMs: Long = 0L,
    )

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // ---- prefs helpers ----

    // Scrobble credentials live in a dedicated prefs file that is excluded
    // from cloud backup / device transfer (see data_extraction_rules.xml), so
    // tokens and session keys never leave the device unencrypted.
    private const val PREFS_NAME = "scrobble_prefs"
    private const val LEGACY_PREFS_NAME = "app_prefs"
    private val migrated = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun prefs(context: Context): android.content.SharedPreferences {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (migrated.compareAndSet(false, true)) {
            migrateLegacySecrets(context, sp)
        }
        return sp
    }

    /** One-time move of scrobble keys out of the backed-up app_prefs file. */
    private fun migrateLegacySecrets(context: Context, target: android.content.SharedPreferences) {
        val legacy = context.applicationContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        val keys = listOf(
            "scrobble_lb_enabled", "scrobble_lb_token", "scrobble_lf_enabled",
            "scrobble_lf_api_key", "scrobble_lf_secret", "scrobble_lf_session_key",
            "scrobble_lf_pending_token", "scrobble_lf_username",
        )
        val edit = target.edit()
        var moved = false
        for (key in keys) {
            // Never overwrite values the new file already holds (e.g. the UI
            // wrote a token before this migration first ran).
            if (target.contains(key)) continue
            when (val value = legacy.all[key]) {
                is Boolean -> { edit.putBoolean(key, value); moved = true }
                is String -> { edit.putString(key, value); moved = true }
            }
        }
        if (moved) {
            edit.apply()
            legacy.edit().apply { keys.forEach { remove(it) } }.apply()
        }
    }

    fun isListenBrainzEnabled(context: Context) = prefs(context).getBoolean("scrobble_lb_enabled", false)
    fun listenBrainzToken(context: Context) = prefs(context).getString("scrobble_lb_token", "") ?: ""
    fun isLastFmEnabled(context: Context) = prefs(context).getBoolean("scrobble_lf_enabled", false)
    fun lastFmApiKey(context: Context) = prefs(context).getString("scrobble_lf_api_key", "") ?: ""
    fun lastFmSecret(context: Context) = prefs(context).getString("scrobble_lf_secret", "") ?: ""
    fun lastFmSessionKey(context: Context) = prefs(context).getString("scrobble_lf_session_key", "") ?: ""

    fun setPendingLastFmToken(context: Context, token: String?) {
        prefs(context).edit().apply {
            if (token == null) remove("scrobble_lf_pending_token") else putString("scrobble_lf_pending_token", token)
        }.apply()
    }

    fun pendingLastFmToken(context: Context) = prefs(context).getString("scrobble_lf_pending_token", null)

    fun saveLastFmSession(context: Context, sessionKey: String, username: String?) {
        prefs(context).edit()
            .putString("scrobble_lf_session_key", sessionKey)
            .putString("scrobble_lf_username", username ?: "")
            .putBoolean("scrobble_lf_enabled", true)
            .apply()
    }

    fun lastFmUsername(context: Context) = prefs(context).getString("scrobble_lf_username", "") ?: ""

    fun anyProviderEnabled(context: Context): Boolean =
        (isListenBrainzEnabled(context) && listenBrainzToken(context).isNotBlank()) ||
            (isLastFmEnabled(context) && lastFmSessionKey(context).isNotBlank())

    // ---- public API (called from PlaybackService on background scope) ----

    fun submitNowPlaying(context: Context, meta: ScrobbleMeta) {
        if (isListenBrainzEnabled(context) && listenBrainzToken(context).isNotBlank()) {
            submitListenBrainz(context, meta, listenType = "playing_now")
        }
    }

    fun submitScrobble(context: Context, meta: ScrobbleMeta) {
        if (isListenBrainzEnabled(context) && listenBrainzToken(context).isNotBlank()) {
            submitListenBrainz(context, meta, listenType = "single")
        }
        if (isLastFmEnabled(context)) {
            submitLastFm(context, meta)
        }
    }

    fun validateListenBrainzToken(token: String): Boolean {
        if (token.isBlank()) return false
        return try {
            val connection = URL("https://api.listenbrainz.org/1/validate-token").openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Authorization", "Token $token")
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            val ok = connection.responseCode == 200
            connection.disconnect()
            ok
        } catch (e: Exception) {
            Log.w(TAG, "ListenBrainz token validation failed: ${e.message}")
            false
        }
    }

    // ---- ListenBrainz ----

    private fun submitListenBrainz(context: Context, meta: ScrobbleMeta, listenType: String) {
        try {
            val payload = JSONObject().apply {
                put("track_metadata", JSONObject().apply {
                    put("track_name", meta.title)
                    put("artist_name", meta.artist)
                    if (meta.album.isNotBlank()) put("release_name", meta.album)
                    val extra = JSONObject()
                    if (meta.durationMs > 0) extra.put("duration_ms", meta.durationMs)
                    extra.put("submission_client", "Myusiq")
                    extra.put("submission_client_version", "1.0")
                    put("additional_info", extra)
                })
            }
            val body = JSONObject().apply {
                put("listen_type", listenType)
                put("payload", org.json.JSONArray().put(payload))
            }.toString().toRequestBody("application/json; charset=utf-8".toMediaType())

            val request = Request.Builder()
                .url(LB_URL)
                .header("Authorization", "Token ${listenBrainzToken(context)}")
                .header("User-Agent", "Myusiq/1.0 (scrobbler)")
                .post(body)
                .build()

            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "ListenBrainz $listenType rejected: ${response.code}")
                } else {
                    Log.d(TAG, "ListenBrainz $listenType ok: ${meta.title}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "ListenBrainz submit failed: ${e.message}")
        }
    }

    // ---- Last.fm ----

    private fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun signedParams(params: Map<String, String>, secret: String): String =
        params.toSortedMap().entries.joinToString("") { it.key + it.value } + secret

    private fun postSigned(context: Context, params: Map<String, String>): JSONObject? {
        val apiKey = lastFmApiKey(context)
        val secret = lastFmSecret(context)
        val withSig = params.toMutableMap()
        withSig["api_key"] = apiKey
        withSig["api_sig"] = md5Hex(signedParams(withSig, secret))
        val postData = withSig.entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }
        return try {
            val connection = URL(LF_API).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.outputStream.use { it.write(postData.toByteArray(Charsets.UTF_8)) }
            val response = connection.inputStream.bufferedReader().readText()
            connection.disconnect()
            JSONObject(response)
        } catch (e: Exception) {
            Log.w(TAG, "Last.fm POST failed: ${e.message}")
            null
        }
    }

    /** Step 1 of the browser auth flow: fetch a request token. */
    fun beginLastFmAuth(context: Context): Uri? {
        val apiKey = lastFmApiKey(context)
        if (apiKey.isBlank() || lastFmSecret(context).isBlank()) return null
        val response = postSigned(context, mapOf("method" to "auth.gettoken", "format" to "json"))
        val token = response?.optString("token").takeIf { !it.isNullOrBlank() && it != "null" }
        if (token == null) {
            Log.w(TAG, "auth.gettoken failed: ${response?.optString("message")}")
            return null
        }
        setPendingLastFmToken(context, token)
        return Uri.parse(LF_AUTH_URL).buildUpon()
            .appendQueryParameter("api_key", apiKey)
            .appendQueryParameter("token", token)
            .build()
    }

    /** Step 2: after the user approves in the browser, exchange for a session key. */
    fun completeLastFmAuth(context: Context): Boolean {
        val token = pendingLastFmToken(context) ?: return false
        val response = postSigned(
            context,
            mapOf("method" to "auth.getsession", "token" to token, "format" to "json")
        ) ?: return false
        val session = response.optJSONObject("session")
        val sessionKey = session?.optString("key")
        val username = session?.optString("name")
        if (sessionKey.isNullOrBlank() || sessionKey == "null") {
            Log.w(TAG, "auth.getsession failed: ${response.optString("message")}")
            return false
        }
        saveLastFmSession(context, sessionKey, username)
        setPendingLastFmToken(context, null)
        return true
    }

    private fun submitLastFm(context: Context, meta: ScrobbleMeta) {
        val sessionKey = lastFmSessionKey(context)
        if (sessionKey.isBlank() || meta.title.isBlank() || meta.artist.isBlank()) return
        val params = mutableMapOf(
            "method" to "track.scrobble",
            "sk" to sessionKey,
            "artist" to meta.artist,
            "track" to meta.title,
            "timestamp" to (System.currentTimeMillis() / 1000L).toString(),
            "format" to "json",
        )
        if (meta.album.isNotBlank()) params["album"] = meta.album
        if (meta.durationMs > 0) params["duration"] = (meta.durationMs / 1000L).toString()
        val response = postSigned(context, params)
        if (response != null && response.optInt("scrobbles", -1) < 0) {
            Log.w(TAG, "Last.fm scrobble issue: ${response.optString("message")}")
        } else if (response != null) {
            Log.d(TAG, "Last.fm scrobble ok: ${meta.title}")
        }
    }
}
