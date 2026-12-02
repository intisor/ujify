package com.alify.spotify

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Generates high-contrast 1080x1920 dark-mode shareable Story/Status cards for:
 * 1. Ujify Clean Wrapped (live user listening stats + streak)
 * 2. 2026 Spotify Wrapped Ethos Audit (playlist score + top flagged tracks)
 */
object WrappedShareCardGenerator {

    private const val TAG = "WrappedShareCard"
    private const val WIDTH = 1080
    private const val HEIGHT = 1920

    fun shareCleanWrappedCard(
        context: Context,
        stats: DashboardStats,
        streakDays: Int,
        ethosProfileName: String
    ) {
        val total = stats.totalPlayed
        val cleanPct = if (total > 0) ((stats.totalClean * 100.0) / total).toInt() else 100

        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        drawDarkGradientBackground(canvas)
        drawBrandHeader(canvas, "UJIFY CLEAN WRAPPED")

        // Hero Score Card
        val heroRect = RectF(72f, 340f, WIDTH - 72f, 820f)
        drawRoundedCard(canvas, heroRect, Color.parseColor("#181818"), Color.parseColor("#1DB954"), 4f)

        val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1DB954")
            textSize = 168f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("$cleanPct%", WIDTH / 2f, 560f, scorePaint)

        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 44f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("CLEAN LISTENING SCORE", WIDTH / 2f, 640f, subtitlePaint)

        // Progress Bar inside Hero Card
        drawProgressBar(canvas, 140f, 700f, WIDTH - 140f, 736f, cleanPct / 100f, Color.parseColor("#1DB954"))

        // 2x2 Stat Grid
        drawStatTile(canvas, RectF(72f, 880f, 520f, 1130f), "${stats.totalPlayed}", "TRACKS AUDITED", Color.WHITE)
        drawStatTile(canvas, RectF(560f, 880f, WIDTH - 72f, 1130f), "${stats.totalClean}", "CLEAN VERIFIED", Color.parseColor("#1DB954"))
        drawStatTile(canvas, RectF(72f, 1170f, 520f, 1420f), "${stats.totalFlagged}", "FLAGGED BLOCKED", Color.parseColor("#EF4444"))
        drawStatTile(canvas, RectF(560f, 1170f, WIDTH - 72f, 1420f), "$streakDays DAYS", "CLEAN STREAK", Color.parseColor("#F59E0B"))

        // Active Ethos Pill
        val ethosRect = RectF(140f, 1490f, WIDTH - 140f, 1590f)
        drawRoundedCard(canvas, ethosRect, Color.parseColor("#1E293B"), Color.parseColor("#334155"), 2f)
        val ethosPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E8F0")
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Guardrail: $ethosProfileName", WIDTH / 2f, 1554f, ethosPaint)

        drawFooter(canvas, "Guarding my 2027 Spotify Wrapped on autopilot", "ujify.app")

        val caption = "My Ujify Clean Wrapped: $cleanPct% Clean Listening (${stats.totalFlagged} flagged tracks blocked, $streakDays-day streak). Guarding my 2027 Spotify Wrapped on autopilot with Ujify."
        saveAndShareBitmap(context, bitmap, "ujify_clean_wrapped.png", caption)
    }

    fun shareWrappedAuditCard(
        context: Context,
        result: WrappedAuditResult
    ) {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        drawDarkGradientBackground(canvas)
        drawBrandHeader(canvas, "2026 WRAPPED ETHOS AUDIT")

        val accentColor = when {
            result.cleanPercentage >= 85 -> Color.parseColor("#1DB954")
            result.cleanPercentage >= 60 -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#EF4444")
        }

        val verdict = when {
            result.cleanPercentage >= 90 -> "SANCTUARY READY"
            result.cleanPercentage >= 75 -> "MOSTLY CLEAN — TIGHTEN GUARDRAILS"
            result.cleanPercentage >= 50 -> "NEEDS GUARDRAILS FOR 2027"
            else -> "COOKED — TIME FOR UJIFY IN 2027"
        }

        // Playlist Name
        val playlistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B3B3B3")
            textSize = 38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(truncateText(result.playlistName, 36), WIDTH / 2f, 325f, playlistPaint)

        // Hero Score Card
        val heroRect = RectF(72f, 365f, WIDTH - 72f, 835f)
        drawRoundedCard(canvas, heroRect, Color.parseColor("#181818"), accentColor, 4f)

        val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 164f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("${result.cleanPercentage}%", WIDTH / 2f, 575f, scorePaint)

        val verdictPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(verdict, WIDTH / 2f, 650f, verdictPaint)

        drawProgressBar(canvas, 140f, 710f, WIDTH - 140f, 746f, result.cleanPercentage / 100f, accentColor)

        // 3-Column Stat Strip
        drawStatTile(canvas, RectF(72f, 880f, 384f, 1090f), "${result.totalAudited}", "AUDITED", Color.WHITE, 64f)
        drawStatTile(canvas, RectF(404f, 880f, 676f, 1090f), "${result.cleanCount}", "CLEAN", Color.parseColor("#1DB954"), 64f)
        drawStatTile(canvas, RectF(696f, 880f, WIDTH - 72f, 1090f), "${result.flaggedCount}", "FLAGGED", Color.parseColor("#EF4444"), 64f)

        // Top Flagged Tracks Box (if any)
        val flaggedBox = RectF(72f, 1135f, WIDTH - 72f, 1595f)
        drawRoundedCard(canvas, flaggedBox, Color.parseColor("#181818"), Color.parseColor("#2A2A2A"), 2f)

        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (result.flaggedTracks.isEmpty()) Color.parseColor("#1DB954") else Color.parseColor("#EF4444")
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val heading = if (result.flaggedTracks.isEmpty()) {
            "ZERO VIOLATIONS FOUND (${result.ethosProfileName})"
        } else {
            "TOP FLAGGED TRACKS (${result.ethosProfileName})"
        }
        canvas.drawText(heading, 112f, 1200f, sectionPaint)

        if (result.flaggedTracks.isEmpty()) {
            val cleanMsgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E2E8F0")
                textSize = 38f
            }
            canvas.drawText("Every audited track passed your ethos filter.", 112f, 1340f, cleanMsgPaint)
            canvas.drawText("Proud to share this 2026 Wrapped!", 112f, 1410f, cleanMsgPaint)
        } else {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 34f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val reasonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#B3B3B3")
                textSize = 27f
            }
            var y = 1275f
            for (track in result.flaggedTracks.take(3)) {
                canvas.drawText(truncateText("• ${track.title} — ${track.artist}", 44), 112f, y, titlePaint)
                canvas.drawText(truncateText(track.flagReason ?: "Flagged by ethos filter", 54), 136f, y + 40f, reasonPaint)
                y += 105f
            }
        }

        drawFooter(canvas, "Fixing my 2027 Spotify Wrapped automatically", "ujify.app")

        val caption = "My 2026 Spotify Wrapped Ethos Score: ${result.cleanPercentage}% Clean (${result.flaggedCount}/${result.totalAudited} flagged under ${result.ethosProfileName}). Fixing my 2027 Wrapped automatically with Ujify!"
        saveAndShareBitmap(context, bitmap, "ujify_2026_wrapped_audit.png", caption)
    }

    private fun drawDarkGradientBackground(canvas: Canvas) {
        val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
                intArrayOf(
                    Color.parseColor("#0B1410"),
                    Color.parseColor("#121212"),
                    Color.parseColor("#0A0A0A")
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)
    }

    private fun drawBrandHeader(canvas: Canvas, badgeText: String) {
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1DB954")
            textSize = 72f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("UJIFY", WIDTH / 2f, 165f, brandPaint)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 34f
            letterSpacing = 0.14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(badgeText, WIDTH / 2f, 235f, badgePaint)
    }

    private fun drawRoundedCard(
        canvas: Canvas,
        rect: RectF,
        fillColor: Int,
        strokeColor: Int,
        strokeWidth: Float
    ) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(rect, 32f, 32f, fillPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
        }
        canvas.drawRoundRect(rect, 32f, 32f, strokePaint)
    }

    private fun drawProgressBar(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        fraction: Float,
        fillColor: Int
    ) {
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2A2A2A")
        }
        canvas.drawRoundRect(RectF(left, top, right, bottom), 18f, 18f, trackPaint)

        val clamped = fraction.coerceIn(0.03f, 1f)
        val fillRight = left + (right - left) * clamped
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
        }
        canvas.drawRoundRect(RectF(left, top, fillRight, bottom), 18f, 18f, fillPaint)
    }

    private fun drawStatTile(
        canvas: Canvas,
        rect: RectF,
        value: String,
        label: String,
        valueColor: Int,
        valueTextSize: Float = 72f
    ) {
        drawRoundedCard(canvas, rect, Color.parseColor("#181818"), Color.parseColor("#282828"), 2f)

        val centerX = rect.centerX()
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = valueColor
            textSize = valueTextSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(value, centerX, rect.top + (rect.height() * 0.52f), valPaint)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#A3A3A3")
            textSize = 26f
            letterSpacing = 0.08f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(label, centerX, rect.top + (rect.height() * 0.78f), labelPaint)
    }

    private fun drawFooter(canvas: Canvas, line1: String, line2: String) {
        val line1Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D4D4D4")
            textSize = 34f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(line1, WIDTH / 2f, 1735f, line1Paint)

        val line2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1DB954")
            textSize = 38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(line2, WIDTH / 2f, 1805f, line2Paint)
    }

    private fun truncateText(text: String, maxChars: Int): String {
        return if (text.length <= maxChars) text else text.take(maxChars - 1).trimEnd() + "…"
    }

    private fun saveAndShareBitmap(
        context: Context,
        bitmap: Bitmap,
        fileName: String,
        caption: String
    ) {
        try {
            val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
            val file = File(dir, fileName)
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            bitmap.recycle()

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, caption)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share Ujify Wrapped Card"))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to share Wrapped card: ${e.message}", e)
        }
    }
}
