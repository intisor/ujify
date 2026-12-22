package com.alify.spotify

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.alify.spotify.databinding.ActivityWrappedAuditBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WrappedAuditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWrappedAuditBinding
    private lateinit var authManager: SpotifyAuthManager
    private var latestResult: WrappedAuditResult? = null
    private var auditJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWrappedAuditBinding.inflate(layoutInflater)
        setContentView(binding.root)

        authManager = SpotifyAuthManager(this)

        binding.btnBackWrapped.setOnClickListener { finish() }

        binding.btnPasteUrl.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
            if (!text.isNullOrBlank()) {
                binding.etPlaylistUrl.setText(text)
            } else {
                Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnStartAudit.setOnClickListener {
            val url = binding.etPlaylistUrl.text?.toString()?.trim().orEmpty()
            if (url.isBlank()) {
                Toast.makeText(this, "Paste your Spotify Wrapped playlist link first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            runAudit(url)
        }

        binding.btnShareAuditCard.setOnClickListener {
            val result = latestResult ?: return@setOnClickListener
            WrappedShareCardGenerator.shareWrappedAuditCard(this, result)
        }

        binding.btnCancelAudit.setOnClickListener {
            auditJob?.cancel()
            auditJob = null
            binding.btnStartAudit.isEnabled = true
            binding.btnStartAudit.text = "Audit My 2026 Wrapped"
            binding.llAuditProgress.visibility = View.GONE
            Toast.makeText(this, "Audit cancelled", Toast.LENGTH_SHORT).show()
        }
    }

    private fun runAudit(playlistUrl: String) {
        auditJob?.cancel()
        binding.btnStartAudit.isEnabled = false
        binding.btnStartAudit.text = "Auditing..."
        binding.llAuditProgress.visibility = View.VISIBLE
        binding.cardAuditResult.visibility = View.GONE
        binding.progressBarAudit.progress = 0
        binding.tvAuditProgress.text = "Fetching playlist tracks..."

        auditJob = lifecycleScope.launch {
            val token = withContext(Dispatchers.IO) { authManager.getValidAccessToken() }
            val auditOutcome = WrappedAuditService.auditPlaylistOrTracklist(
                context = this@WrappedAuditActivity,
                input = playlistUrl,
                spotifyToken = token
            ) { current, total, label ->
                runOnUiThread {
                    binding.progressBarAudit.max = total.coerceAtLeast(1)
                    binding.progressBarAudit.progress = current
                    binding.tvAuditProgress.text = if (current == 0) label else "Auditing $current/$total: $label"
                }
            }

            binding.btnStartAudit.isEnabled = true
            binding.btnStartAudit.text = "Audit My 2026 Wrapped"
            binding.llAuditProgress.visibility = View.GONE

            auditOutcome.onSuccess { result ->
                latestResult = result
                renderResult(result)
            }.onFailure { err ->
                Toast.makeText(
                    this@WrappedAuditActivity,
                    err.message ?: "Could not audit playlist",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun renderResult(result: WrappedAuditResult) {
        binding.cardAuditResult.visibility = View.VISIBLE
        binding.tvResultPlaylistName.text = "${result.playlistName} (${result.ethosProfileName})"
        binding.tvResultScore.text = "${result.cleanPercentage}% CLEAN"

        val scoreColor = when {
            result.cleanPercentage >= 85 -> Color.parseColor("#1DB954")
            result.cleanPercentage >= 60 -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#EF4444")
        }
        binding.tvResultScore.setTextColor(scoreColor)

        binding.tvResultVerdict.text = when {
            result.cleanPercentage >= 90 -> "Sanctuary Ready — Proud to share!"
            result.cleanPercentage >= 75 -> "Mostly Clean — Tighten Guardrails for 2027"
            result.cleanPercentage >= 50 -> "Needs Guardrails — Let Ujify clean 2027"
            else -> "Cooked — Time to turn on Ujify for 2027!"
        }

        binding.tvResultAudited.text = result.totalAudited.toString()
        binding.tvResultClean.text = result.cleanCount.toString()
        binding.tvResultFlagged.text = result.flaggedCount.toString()

        binding.llFlaggedTracksList.removeAllViews()
        if (result.flaggedTracks.isEmpty()) {
            binding.tvFlaggedHeader.text = "Zero Flagged Tracks!"
            binding.tvFlaggedHeader.setTextColor(Color.parseColor("#1DB954"))
            val tv = TextView(this).apply {
                text = "Every audited track passed your ${result.ethosProfileName} filter."
                setTextColor(Color.parseColor("#B3B3B3"))
                textSize = 13f
            }
            binding.llFlaggedTracksList.addView(tv)
        } else {
            binding.tvFlaggedHeader.text = "Flagged Tracks (${result.flaggedTracks.size})"
            binding.tvFlaggedHeader.setTextColor(Color.parseColor("#EF4444"))
            for (track in result.flaggedTracks) {
                val itemLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, 6, 0, 10)
                }
                val titleView = TextView(this).apply {
                    text = "• ${track.title} — ${track.artist}"
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                }
                val reasonView = TextView(this).apply {
                    text = track.flagReason ?: "Flagged by ethos filter"
                    setTextColor(Color.parseColor("#B3B3B3"))
                    textSize = 12f
                    setPadding(16, 2, 0, 0)
                }
                itemLayout.addView(titleView)
                itemLayout.addView(reasonView)
                binding.llFlaggedTracksList.addView(itemLayout)
            }
        }
    }
}
