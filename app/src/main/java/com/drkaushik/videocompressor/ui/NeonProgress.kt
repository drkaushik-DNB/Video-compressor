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
private val NeonBlue = Color(0xFF2979FF)
private val NeonPurple = Color(0xFFD500F9)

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

    Canvas(modifier.fillMaxWidth().height(barHeight + 18.dp)) {
        val h = barHeight.toPx()
        val top = (size.height - h) / 2
        val r = h / 2
        // 3D track: dark, slightly lighter at the bottom (looks sunk in)
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF151A33), Color(0xFF2B3360)), startY = top, endY = top + h),
            topLeft = Offset(0f, top), size = Size(size.width, h), cornerRadius = CornerRadius(r)
        )
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent), startY = top, endY = top + h * 0.5f),
            topLeft = Offset(0f, top), size = Size(size.width, h), cornerRadius = CornerRadius(r)
        )
        val w = maxOf(size.width * p, if (p > 0f) h else 0f)
        if (w <= 0f) return@Canvas

        // outer neon glow
        drawIntoCanvas { c ->
            val paint = Paint().asFrameworkPaint().apply {
                isAntiAlias = true
                color = android.graphics.Color.argb((150 * glow).toInt(), 0, 200, 255)
                maskFilter = BlurMaskFilter(h * 0.9f, BlurMaskFilter.Blur.NORMAL)
            }
            c.nativeCanvas.drawRoundRect(0f, top, w, top + h, r, r, paint)
        }
        val shape = Path().apply { addRoundRect(RoundRect(0f, top, w, top + h, CornerRadius(r))) }
        clipPath(shape) {
            // flowing neon gradient
            val span = size.width * 0.8f
            val off = f * span
            drawRect(
                brush = Brush.linearGradient(listOf(NeonCyan, NeonBlue, NeonPurple, NeonBlue, NeonCyan),
                    start = Offset(off - span, 0f), end = Offset(off, 0f), tileMode = TileMode.Repeated),
                topLeft = Offset(0f, top), size = Size(w, h)
            )
            // 3D: bright top edge, darker bottom
            drawRect(
                brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.28f)), startY = top, endY = top + h),
                topLeft = Offset(0f, top), size = Size(w, h)
            )
            // light sweep
            if (active) {
                val sx = shine * (w + h * 6) - h * 3
                drawRect(
                    brush = Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.65f), Color.Transparent), startX = sx - h * 2, endX = sx + h * 2),
                    topLeft = Offset(0f, top), size = Size(w, h)
                )
            }
        }
        // glowing tip
        drawCircle(Color.White.copy(alpha = 0.35f * glow), radius = h * 0.9f, center = Offset(w - r, top + h / 2))
        drawCircle(Color.White.copy(alpha = 0.95f), radius = h * 0.3f, center = Offset(w - r, top + h / 2))
    }
}
