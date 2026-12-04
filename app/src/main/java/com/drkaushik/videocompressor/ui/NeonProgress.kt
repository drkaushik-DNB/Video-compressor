package com.drkaushik.videocompressor.ui

import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val NeonCyan = Color(0xFF00E5FF)
private val NeonViolet = Color(0xFF7C4DFF)
private val NeonPink = Color(0xFFFF2BD6)

/** Glowing, animated 3D progress bar. [active] = false stops the flowing animation (e.g. when paused). */
@Composable
fun NeonProgress(progress: Float, modifier: Modifier = Modifier, barHeight: Dp = 14.dp, active: Boolean = true) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(700), label = "progress")
    val inf = rememberInfiniteTransition(label = "neon")
    val flow by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "flow")
    val shine by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "shine")
    val pulse by inf.animateFloat(0.55f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    val f = if (active) flow else 0f
    val glow = if (active) pulse else 0.5f

    Canvas(modifier.fillMaxWidth().height(barHeight + 20.dp)) {
        val h = barHeight.toPx()
        val top = (size.height - h) / 2
        val r = h / 2
        val tipR = h * 0.55f
        val usable = size.width - tipR          // leave room for the tip ball
        // sunk-in light groove
        drawRoundRect(Color(0xFFDCE2F2), topLeft = Offset(0f, top), size = Size(size.width, h), cornerRadius = CornerRadius(r))
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0x593C466E), Color.Transparent, Color(0xE6FFFFFF)), startY = top, endY = top + h),
            topLeft = Offset(0f, top), size = Size(size.width, h), cornerRadius = CornerRadius(r)
        )
        if (p <= 0f) return@Canvas
        val w = maxOf(usable * p, h)

        // pulsing neon glow (cyan + pink)
        drawIntoCanvas { c ->
            val paint = Paint().asFrameworkPaint().apply {
                isAntiAlias = true
                color = android.graphics.Color.argb((150 * glow).toInt(), 0, 229, 255)
                maskFilter = BlurMaskFilter(h * 0.8f, BlurMaskFilter.Blur.NORMAL)
            }
            c.nativeCanvas.drawRoundRect(0f, top, w, top + h, r, r, paint)
            paint.color = android.graphics.Color.argb((70 * glow).toInt(), 255, 43, 214)
            paint.maskFilter = BlurMaskFilter(h * 1.6f, BlurMaskFilter.Blur.NORMAL)
            c.nativeCanvas.drawRoundRect(0f, top, w, top + h, r, r, paint)
        }
        val shape = Path().apply { addRoundRect(RoundRect(0f, top, w, top + h, CornerRadius(r))) }
        clipPath(shape) {
            // flowing neon gradient: cyan → purple → pink → cyan
            val span = size.width * 1.2f
            val off = f * span
            drawRect(
                brush = Brush.linearGradient(listOf(NeonCyan, NeonViolet, NeonPink, NeonCyan),
                    start = Offset(off - span, 0f), end = Offset(off, 0f), tileMode = TileMode.Repeated),
                topLeft = Offset(0f, top), size = Size(w, h)
            )
            // gentle 3D shading
            drawRect(
                brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.Transparent, Color.Black.copy(alpha = 0.12f)), startY = top, endY = top + h),
                topLeft = Offset(0f, top), size = Size(w, h)
            )
            // glossy line near the top
            drawRoundRect(Color.White.copy(alpha = 0.75f), topLeft = Offset(h * 0.45f, top + h * 0.16f),
                size = Size(maxOf(0f, w - h * 1.3f), h * 0.26f), cornerRadius = CornerRadius(h * 0.13f))
            // light sweep
            if (active) {
                val sx = shine * (w + h * 6) - h * 3
                drawRect(
                    brush = Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.45f), Color.Transparent), startX = sx - h * 2, endX = sx + h * 2),
                    topLeft = Offset(0f, top), size = Size(w, h)
                )
            }
        }
        // glowing white ball at the tip
        val c = Offset(w, top + h / 2)
        drawIntoCanvas { cv ->
            val paint = Paint().asFrameworkPaint().apply {
                isAntiAlias = true
                color = android.graphics.Color.argb((210 * glow).toInt(), 0, 229, 255)
                maskFilter = BlurMaskFilter(tipR * 0.9f, BlurMaskFilter.Blur.NORMAL)
            }
            cv.nativeCanvas.drawCircle(c.x, c.y, tipR * 1.1f, paint)
        }
        drawCircle(brush = Brush.radialGradient(listOf(Color.White, Color(0xFFF1ECFF)), center = Offset(c.x - tipR * 0.3f, c.y - tipR * 0.3f), radius = tipR * 1.4f),
            radius = tipR, center = c)
        drawCircle(Color(0x337C4DFF), radius = tipR, center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(width = tipR * 0.12f))
    }
}

/** Gradient brush for the big % number. */
val NeonTextBrush = Brush.linearGradient(listOf(Color(0xFF00B8E6), Color(0xFF7C4DFF), Color(0xFFE91EAD)))
