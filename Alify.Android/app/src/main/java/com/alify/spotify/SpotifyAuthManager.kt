package com.alify.spotify

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

class SpotifyAuthManager(private val context: Context) {

    private val httpClient = OkHttpClient()
    private val prefs = context.getSharedPreferences("alify_spotify_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val SPOTIFY_PREFS = "alify_spotify_prefs"
        const val REDIRECT_URI = "tazun://callback"
        const val SCOPES = "user-read-playback-state user-modify-playback-state user-read-currently-playing playlist-read-private playlist-read-collaborative playlist-modify-public playlist-modify-private user-read-private"

        fun isSpotifyOnlyMode(context: Context): Boolean {
            val prefs = context.getSharedPreferences(SPOTIFY_PREFS, Context.MODE_PRIVATE)
            val hasId = !prefs.getString("custom_client_id", null).isNullOrBlank()
            return prefs.getBoolean("pref_spotify_mode_enabled", hasId)
        }
    }

    var isSpotifyModeEnabled: Boolean
        get() = prefs.getBoolean("pref_spotify_mode_enabled", hasClientId)
        set(value) = prefs.edit().putBoolean("pref_spotify_mode_enabled", value).apply()

    var customClientId: String?
        get() = prefs.getString("custom_client_id", null)
        set(value) {
            prefs.edit().putString("custom_client_id", value).apply()
            if (!value.isNullOrBlank()) {
                isSpotifyModeEnabled = true
            }
        }

    val hasClientId: Boolean
        get() = !customClientId.isNullOrBlank()

    val isSpotifyOnlyMode: Boolean
        get() = isSpotifyModeEnabled

    val clientId: String?
        get() = customClientId?.takeIf { it.isNotBlank() }

    private var codeVerifier: String?
        get() = prefs.getString("code_verifier", null)
        set(value) = prefs.edit().putString("code_verifier", value).apply()

    var accessToken: String?
        get() = prefs.getString("access_token", null)
        private set(value) = prefs.edit().putString("access_token", value).apply()

    var refreshToken: String?
        get() = prefs.getString("refresh_token", null)
        private set(value) = prefs.edit().putString("refresh_token", value).apply()

    private var expiresAt: Long
        get() = prefs.getLong("expires_at", 0)
        set(value) = prefs.edit().putLong("expires_at", value).apply()

    fun isConnected(): Boolean {
        return !refreshToken.isNullOrEmpty()
    }

    fun buildAuthIntent(): Intent? {
        val currentClientId = clientId ?: return null
        val verifier = generateCodeVerifier()
        codeVerifier = verifier
        val challenge = generateCodeChallenge(verifier)

        val uri = Uri.parse("https://accounts.spotify.com/authorize")
            .buildUpon()
            .appendQueryParameter("client_id", currentClientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("scope", SCOPES)
            .build()

        return Intent(Intent.ACTION_VIEW, uri)
    }

    suspend fun handleCallback(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val currentClientId = clientId ?: return@withContext false
        val code = uri.getQueryParameter("code") ?: return@withContext false
        val verifier = codeVerifier ?: return@withContext false

        // Match exact callback scheme and host from incoming Spotify redirect (e.g. hujjify://callback or alify://callback)
        val actualRedirectUri = "${uri.scheme}://${uri.host}"

        val formBody = FormBody.Builder()
            .add("client_id", currentClientId)
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", actualRedirectUri)
            .add("code_verifier", verifier)
            .build()

        val request = Request.Builder()
            .url("https://accounts.spotify.com/api/token")
            .post(formBody)
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body?.string() ?: ""
                    android.util.Log.e("SpotifyAuthManager", "Token exchange failed HTTP ${response.code}: $errBody")
                    return@withContext false
                }
                val body = response.body?.string() ?: return@withContext false
                val json = JSONObject(body)

                accessToken = json.optString("access_token")
                val newRefresh = json.optString("refresh_token")
                if (newRefresh.isNotEmpty()) {
                    refreshToken = newRefresh
                }
                val expiresIn = json.optLong("expires_in", 3600)
                expiresAt = System.currentTimeMillis() + (expiresIn * 1000)
                codeVerifier = null // Consume one-time verifier
                PersistentVaultManager.saveVault(context)
                return@withContext true
            }
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext false
        }
    }

    suspend fun getValidAccessToken(): String? = withContext(Dispatchers.IO) {
        val currentToken = accessToken
        if (!currentToken.isNullOrEmpty() && System.currentTimeMillis() < expiresAt - 60000) {
            return@withContext currentToken
        }

        val currentClientId = clientId ?: return@withContext null
        val refToken = refreshToken ?: return@withContext null

        val formBody = FormBody.Builder()
            .add("client_id", currentClientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refToken)
            .build()

        val request = Request.Builder()
            .url("https://accounts.spotify.com/api/token")
            .post(formBody)
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                val json = JSONObject(body)

                accessToken = json.optString("access_token")
                val newRefresh = json.optString("refresh_token")
                if (newRefresh.isNotEmpty()) {
                    refreshToken = newRefresh
                }
                val expiresIn = json.optLong("expires_in", 3600)
                expiresAt = System.currentTimeMillis() + (expiresIn * 1000)
                PersistentVaultManager.saveVault(context)
                return@withContext accessToken
            }
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext null
        }
    }

    /**
     * Disconnects Spotify and immediately deletes all local Spotify tokens, cached playback metadata,
     * and disk backups (complies with Spotify's 5-day data deletion requirement on disconnect).
     */
    fun disconnect(deleteAllLocalSpotifyData: Boolean = true) {
        val savedCustomClientId = if (deleteAllLocalSpotifyData) null else customClientId
        prefs.edit().clear().apply()
        if (!savedCustomClientId.isNullOrBlank()) {
            customClientId = savedCustomClientId
        }
        if (deleteAllLocalSpotifyData) {
            AlifyMonitorService.auditCache.clear()
            QueueSyncManager.reset()
            DashboardStatsManager.resetStats(context)
            context.getSharedPreferences("hujjify_sanctuary_memory", Context.MODE_PRIVATE).edit().clear().apply()
            PersistentVaultManager.deleteVault(context)
        }
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(64)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(hash, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }
}
