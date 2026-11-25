package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class PeerEmblemSpec(
    val title: String,
    val subtitle: String,
    val primaryHex: String,
    val accentHex: String,
    val shapeStyle: String, // HEXAGON, SHIELD, ORBIT
    val tierUsed: AiCapabilityTier,
    val caption: String
)

/**
 * Tier 3 / Hybrid Collectible Peer Emblem Canvas renderer.
 * Renders a crisp 512x512 stylized badge PNG completely on-device via Android Canvas (0 cloud image cost).
 * AI (Tier 1/2) or deterministic local hashing selects palette, motif, and motto.
 */
object PeerEmblemCanvasGenerator {

    fun buildDeterministicSpec(seedText: String, ownerName: String, fingerprint: String): PeerEmblemSpec {
        val hash = abs(seedText.ifBlank { ownerName }.hashCode())
        val palettes = listOf(
            "#312E81" to "#06B6D4",
            "#064E3B" to "#34D399",
            "#4C1D95" to "#F472B6",
            "#7C2D12" to "#FB923C",
            "#0F172A" to "#38BDF8"
        )
        val styles = listOf("HEXAGON", "SHIELD", "ORBIT")
        val (primary, accent) = palettes[hash % palettes.size]
        val style = styles[(hash / 7) % styles.size]
        val cleanTitle = seedText.trim().ifBlank { ownerName }.take(20)
        return PeerEmblemSpec(
            title = cleanTitle,
            subtitle = "KEY ${fingerprint.take(9)}",
            primaryHex = primary,
            accentHex = accent,
            shapeStyle = style,
            tierUsed = AiCapabilityTier.TIER_3_LOCAL_FALLBACK,
            caption = "Crafted on-device via Canvas Emblem Studio ($style)"
        )
    }

    fun renderEmblemBitmap(spec: PeerEmblemSpec, sizePx: Int = 512): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = sizePx.toFloat()
        val h = sizePx.toFloat()
        val cx = w / 2f
        val cy = h / 2f

        val primaryColor = safeParseColor(spec.primaryHex, Color.parseColor("#312E81"))
        val accentColor = safeParseColor(spec.accentHex, Color.parseColor("#06B6D4"))

        // Background gradient card
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                primaryColor,
                Color.rgb(15, 23, 42),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(RectF(0f, 0f, w, h), w * 0.14f, h * 0.14f, bgPaint)

        // Subtle telemetry rings
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = w * 0.008f
            color = accentColor
            alpha = 65
        }
        canvas.drawCircle(cx, cy * 0.9f, w * 0.34f, ringPaint)
        canvas.drawCircle(cx, cy * 0.9f, w * 0.42f, ringPaint)

        // Central geometric crest
        val crestPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                cx - w * 0.2f, cy - h * 0.25f, cx + w * 0.2f, cy + h * 0.15f,
                accentColor,
                primaryColor,
                Shader.TileMode.CLAMP
            )
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = w * 0.015f
            color = Color.WHITE
            alpha = 210
        }

        val radius = w * 0.23f
        val crestCy = cy * 0.84f
        when (spec.shapeStyle.uppercase()) {
            "SHIELD" -> {
                val path = Path().apply {
                    moveTo(cx, crestCy - radius)
                    lineTo(cx + radius * 0.92f, crestCy - radius * 0.55f)
                    lineTo(cx + radius * 0.78f, crestCy + radius * 0.35f)
                    lineTo(cx, crestCy + radius)
                    lineTo(cx - radius * 0.78f, crestCy + radius * 0.35f)
                    lineTo(cx - radius * 0.92f, crestCy - radius * 0.55f)
                    close()
                }
                canvas.drawPath(path, crestPaint)
                canvas.drawPath(path, borderPaint)
            }

            "ORBIT" -> {
                canvas.drawCircle(cx, crestCy, radius * 0.82f, crestPaint)
                canvas.drawCircle(cx, crestCy, radius * 0.82f, borderPaint)
                val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = w * 0.014f
                    color = accentColor
                }
                canvas.save()
                canvas.rotate(-22f, cx, crestCy)
                canvas.drawOval(
                    RectF(cx - radius * 1.18f, crestCy - radius * 0.42f, cx + radius * 1.18f, crestCy + radius * 0.42f),
                    orbitPaint
                )
                canvas.restore()
            }

            else -> {
                val path = Path()
                for (i in 0 until 6) {
                    val angle = Math.toRadians((60 * i - 30).toDouble())
                    val px = cx + (radius * cos(angle)).toFloat()
                    val py = crestCy + (radius * sin(angle)).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                canvas.drawPath(path, crestPaint)
                canvas.drawPath(path, borderPaint)
            }
        }

        // Monogram glyph inside crest
        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.14f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val monogram = spec.title.trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "P2P" }
        val glyphY = crestCy - (glyphPaint.descent() + glyphPaint.ascent()) / 2f
        canvas.drawText(monogram, cx, glyphY, glyphPaint)

        // Title & Key badge at bottom
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.068f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(spec.title.take(20), cx, h * 0.80f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = w * 0.036f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText(spec.subtitle.take(28), cx, h * 0.89f, subPaint)

        return bitmap
    }

    private fun safeParseColor(hex: String, fallback: Int): Int {
        return try {
            Color.parseColor(if (hex.startsWith("#")) hex else "#$hex")
        } catch (_: Exception) {
            fallback
        }
    }
}
