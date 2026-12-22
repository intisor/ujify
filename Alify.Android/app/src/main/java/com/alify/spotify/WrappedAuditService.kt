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
 * Policy-compliant Lyric & Playlist Ethos Auditor (Zero Scraping).
 * Supports:
 * 1. Official Spotify Web API (when user is connected via OAuth)
 * 2. Manual tracklist paste (one track per line: "Artist - Track" or "Track")
 * 3. Local Tazun listening history audit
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

        return null
    }

    fun parseManualTracklist(input: String): List<WrappedPlaylistTrack> {
        return input.lines()
            .map { it.trim().replace(Regex("""^\d+[\.\)]\s*"""), "") }
            .filter { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }
            .mapNotNull { line ->
                val separators = listOf(" - ", " — ", " – ", " by ")
                var title = line
                var artist = "Unknown Artist"
                for (sep in separators) {
                    val idx = line.indexOf(sep, ignoreCase = true)
                    if (idx > 0 && idx + sep.length < line.length) {
                        if (sep.trim().equals("by", ignoreCase = true)) {
                            title = line.substring(0, idx).trim()
                            artist = line.substring(idx + sep.length).trim()
                        } else {
                            artist = line.substring(0, idx).trim()
                            title = line.substring(idx + sep.length).trim()
                        }
                        break
                    }
                }
                if (title.isNotBlank()) WrappedPlaylistTrack(title, artist, false) else null
            }
    }

    suspend fun auditPlaylistOrTracklist(
        context: Context,
        input: String,
        spotifyToken: String?,
        onProgress: (current: Int, total: Int, trackLabel: String) -> Unit
    ): Result<WrappedAuditResult> = withContext(Dispatchers.IO) {
        try {
            val playlistId = extractPlaylistId(input)
            val fetched: Pair<String, List<WrappedPlaylistTrack>> = if (playlistId != null) {
                if (spotifyToken.isNullOrBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Connect Spotify in Settings to audit a Spotify playlist link via the official API — or paste track names (e.g. Artist - Song) below with zero login."
                        )
                    )
                }
                onProgress(0, 1, "Fetching playlist via Spotify API...")
                fetchViaSpotifyApi(playlistId, spotifyToken)
                    ?: return@withContext Result.failure(
                        IllegalStateException("Could not load playlist via Spotify API. Check that your Spotify account has access to this playlist.")
                    )
            } else {
                val manualTracks = parseManualTracklist(input)
                if (manualTracks.isEmpty()) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Paste a Spotify playlist link (when connected) or enter songs (one per line: Artist - Song).")
                    )
                }
                Pair("2026 Wrapped Audit", manualTracks)
            }

            auditTracks(context, fetched.first, fetched.second, onProgress)
        } catch (e: Exception) {
            Log.e(TAG, "Wrapped audit failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun auditRecentHistory(
        context: Context,
        onProgress: (current: Int, total: Int, trackLabel: String) -> Unit
    ): Result<WrappedAuditResult> = withContext(Dispatchers.IO) {
        val recent = DashboardStatsManager.getRecentTracks(context)
        if (recent.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No local listening history yet. Play a few songs with Tazun active first, or paste a tracklist above.")
            )
        }
        val tracks = recent.map { WrappedPlaylistTrack(it.title, it.artist, false) }
        auditTracks(context, "Recent Listening Audit", tracks, onProgress)
    }

    private suspend fun auditTracks(
        context: Context,
        playlistName: String,
        allTracks: List<WrappedPlaylistTrack>,
        onProgress: (current: Int, total: Int, trackLabel: String) -> Unit
    ): Result<WrappedAuditResult> {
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

        return Result.success(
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
