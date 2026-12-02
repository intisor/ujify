package com.alify.spotify

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class WrappedPlaylistTrack(
    val title: String,
    val artist: String,
    val isExplicit: Boolean
)

data class AuditedWrappedTrack(
    val title: String,
    val artist: String,
    val isFlagged: Boolean,
    val flagReason: String?
)

data class WrappedAuditResult(
    val playlistName: String,
    val totalAudited: Int,
    val cleanCount: Int,
    val flaggedCount: Int,
    val cleanPercentage: Int,
    val ethosProfileName: String,
    val flaggedTracks: List<AuditedWrappedTrack>
)

/**
 * Zero-friction Spotify Wrapped / Playlist Ethos Auditor.
 * Works WITHOUT a Spotify Developer Client ID for public playlists via Spotify's public embed metadata,
 * and also supports authenticated Spotify API playlists when connected.
 */
object WrappedAuditService {

    private const val TAG = "WrappedAuditService"
    private const val MAX_TRACKS_TO_AUDIT = 20

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    fun extractPlaylistId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return null

        val uriRegex = Regex("""spotify:playlist:([A-Za-z0-9]+)""")
        uriRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }

        val urlRegex = Regex("""open\.spotify\.com/(?:user/[^/]+/)?playlist/([A-Za-z0-9]+)""")
        urlRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }

        if (trimmed.matches(Regex("""^[A-Za-z0-9]{15,30}$"""))) {
            return trimmed
        }
        return null
    }

    suspend fun auditPlaylist(
        context: Context,
        playlistInput: String,
        spotifyToken: String?,
        onProgress: (current: Int, total: Int, trackLabel: String) -> Unit
    ): Result<WrappedAuditResult> = withContext(Dispatchers.IO) {
        try {
            val playlistId = extractPlaylistId(playlistInput)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("Paste a valid Spotify playlist link (e.g., https://open.spotify.com/playlist/...)")
                )

            onProgress(0, 1, "Fetching playlist tracks...")

            // Try authenticated Spotify API first if connected (supports private playlists),
            // otherwise fall back to zero-friction public embed parser (no Spotify Dev account needed!).
            var fetched = if (!spotifyToken.isNullOrBlank()) {
                fetchViaSpotifyApi(playlistId, spotifyToken)
            } else {
                null
            }

            if (fetched == null) {
                fetched = fetchViaPublicEmbed(playlistId)
            }

            if (fetched == null || fetched.second.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Could not load tracks. Make sure the playlist is set to Public in Spotify (or connect Spotify in Settings).")
                )
            }

            val (playlistName, allTracks) = fetched
            val tracksToAudit = allTracks.take(MAX_TRACKS_TO_AUDIT)
            val total = tracksToAudit.size

            val filterEngine = FilterEngine.fromPreferences(context)
            val lrclibClient = LrclibClient()
            val profileName = when (filterEngine.profile) {
                EthosProfile.ISLAMIC -> "Islamic Ethos"
                EthosProfile.CHRISTIAN -> "Christian Ethos"
                EthosProfile.FAMILY_FRIENDLY -> "Family Safe"
                EthosProfile.GENERAL -> "General Safety"
            }

            var cleanCount = 0
            var flaggedCount = 0
            val flaggedTracks = mutableListOf<AuditedWrappedTrack>()

            for ((index, track) in tracksToAudit.withIndex()) {
                onProgress(index + 1, total, "${track.title} — ${track.artist}")

                val lyrics = LrclibClient.getCachedLyrics(track.artist, track.title)
                    ?: lrclibClient.getLyrics(track.artist, track.title, filterEngine.geminiApiKey)

                val eval = filterEngine.evaluate(track.title, track.artist, track.isExplicit, lyrics)
                if (eval.isFlagged) {
                    flaggedCount++
                    flaggedTracks.add(
                        AuditedWrappedTrack(
                            title = track.title,
                            artist = track.artist,
                            isFlagged = true,
                            flagReason = eval.flagReason ?: "Flagged by ethos filter"
                        )
                    )
                } else {
                    cleanCount++
                }
            }

            val cleanPct = if (total > 0) ((cleanCount * 100.0) / total).toInt() else 100

            Result.success(
                WrappedAuditResult(
                    playlistName = playlistName,
                    totalAudited = total,
                    cleanCount = cleanCount,
                    flaggedCount = flaggedCount,
                    cleanPercentage = cleanPct,
                    ethosProfileName = profileName,
                    flaggedTracks = flaggedTracks
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Wrapped audit failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    private fun fetchViaPublicEmbed(playlistId: String): Pair<String, List<WrappedPlaylistTrack>>? {
        return try {
            val url = "https://open.spotify.com/embed/playlist/$playlistId"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val html = resp.body?.string() ?: return null

                val nextDataRegex = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
                val jsonRaw = nextDataRegex.find(html)?.groupValues?.getOrNull(1) ?: return null

                val root = JSONObject(jsonRaw)
                val entity = root.optJSONObject("props")
                    ?.optJSONObject("pageProps")
                    ?.optJSONObject("state")
                    ?.optJSONObject("data")
                    ?.optJSONObject("entity")
                    ?: return null

                val playlistName = entity.optString("name").ifBlank { "Your 2026 Wrapped" }
                val trackList = entity.optJSONArray("trackList") ?: return null

                val tracks = mutableListOf<WrappedPlaylistTrack>()
                for (i in 0 until trackList.length()) {
                    val item = trackList.optJSONObject(i) ?: continue
                    val title = item.optString("title").trim()
                    val artist = item.optString("subtitle").trim().ifBlank { "Unknown Artist" }
                    val isExplicit = item.optBoolean("isExplicit", false)
                    if (title.isNotBlank()) {
                        tracks.add(WrappedPlaylistTrack(title, artist, isExplicit))
                    }
                }
                Pair(playlistName, tracks)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Public embed playlist fetch failed: ${e.message}")
            null
        }
    }

    private fun fetchViaSpotifyApi(playlistId: String, token: String): Pair<String, List<WrappedPlaylistTrack>>? {
        return try {
            val url = "https://api.spotify.com/v1/playlists/$playlistId?fields=name,tracks.items(track(name,explicit,artists(name)))"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val root = JSONObject(body)
                val playlistName = root.optString("name").ifBlank { "Your 2026 Wrapped" }
                val items = root.optJSONObject("tracks")?.optJSONArray("items") ?: return null

                val tracks = mutableListOf<WrappedPlaylistTrack>()
                for (i in 0 until items.length()) {
                    val trackObj = items.optJSONObject(i)?.optJSONObject("track") ?: continue
                    val title = trackObj.optString("name").trim()
                    val isExplicit = trackObj.optBoolean("explicit", false)
                    val artists = trackObj.optJSONArray("artists")
                    val artist = if (artists != null && artists.length() > 0) {
                        artists.getJSONObject(0).optString("name").trim().ifBlank { "Unknown Artist" }
                    } else {
                        "Unknown Artist"
                    }
                    if (title.isNotBlank()) {
                        tracks.add(WrappedPlaylistTrack(title, artist, isExplicit))
                    }
                }
                Pair(playlistName, tracks)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Spotify API playlist fetch failed: ${e.message}")
            null
        }
    }
}
