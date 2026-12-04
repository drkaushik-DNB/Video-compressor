package com.drkaushik.videocompressor.media

import com.drkaushik.videocompressor.data.CompressionSettings
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Plan(
    val w: Int,
    val h: Int,
    val fps: Float,
    val videoBps: Int,
    val audioBps: Int,
    val audioPassthrough: Boolean,
    val estBytes: Long,
    val resize: Boolean,
    val dropFrames: Boolean,
    val durMs: Long = 0
)

object Planner {
    private fun even(v: Double) = max(2, (v / 2).roundToInt() * 2)

    /** [complexity] 0..1 from [Probe.analyze]; only used by Smart mode. */
    fun plan(v: VideoInfo, s: CompressionSettings, complexity: Float? = null): Plan {
        val sw = max(2, v.w); val sh = max(2, v.h)
        val short = min(sw, sh).toDouble()
        var w = sw; var h = sh
        when (s.res) {
            "orig" -> {}
            "3q" -> { w = even(sw * 0.75); h = even(sh * 0.75) }
            "custom" -> {
                val cw = max(16, s.customW); val ch = max(16, s.customH)
                // match the custom box to the video's orientation
                val (bw, bh) = if ((sw >= sh) == (cw >= ch)) cw to ch else ch to cw
                if (s.keepAspect) {
                    var k = min(bw.toDouble() / sw, bh.toDouble() / sh)
                    if (s.noUpscale) k = min(k, 1.0)
                    w = even(sw * k); h = even(sh * k)
                } else {
                    w = even(bw.toDouble()); h = even(bh.toDouble())
                    if (s.noUpscale && (w > sw || h > sh)) { w = sw; h = sh }
                }
            }
            else -> {
                val target = s.res.toIntOrNull() ?: short.toInt()
                var k = target / short
                if (s.noUpscale) k = min(k, 1.0)
                w = even(sw * k); h = even(sh * k)
            }
        }
        val resize = w != sw || h != sh
        val fps = if (s.fps > 0 && s.fps < v.fps - 0.5f) s.fps.toFloat() else v.fps
        val dropFrames = fps < v.fps - 0.5f

        val passthrough = !s.removeAudio && s.audioKbps == 0 && s.volume == 100 && s.sampleRate == 0 && s.channels == 0
        val audioBps = when {
            s.removeAudio || !v.hasAudio -> 0
            s.audioKbps == 0 -> (if (v.audioBps > 0) v.audioBps else 128_000L).toInt()
            else -> s.audioKbps * 1000
        }
        val durS = v.durMs / 1000.0
        val sourceVideoBps = if (v.bitrate > 0) max(150_000L, v.bitrate - audioBps) else 0L
        val codecFactor = when (s.codec) { "hevc" -> 0.62; "av1" -> 0.5; else -> 1.0 }
        var videoBps: Int = when (s.rateControl) {
            "size" -> {
                val target = if (s.targetMB > 0) s.targetMB * 1_048_576.0 else v.size * s.targetPercent / 100.0
                var b = if (durS > 0) target * 8 * 0.96 / durS - audioBps else 1_000_000.0
                if (s.targetMB <= 0 && s.readable) {
                    // Readability floor: a % of an already-small original can leave too few bits and blur text.
                    // At least ~0.022 bits per pixel (HEVC) – about 300 kbps for 720p at 15 fps, 135 kbps for 480p.
                    var floor = w.toDouble() * h * min(fps, 15f) * 0.022 * (codecFactor / 0.62)
                    if (sourceVideoBps > 0) {   // never more than the original itself uses
                        floor = min(floor, sourceVideoBps * (w.toDouble() * h / (sw.toDouble() * sh)).coerceAtMost(1.0) * 0.95)
                    }
                    b = max(b, floor)
                }
                b.toInt()
            }
            "bitrate" -> s.customKbps * 1000
            "smart" -> {
                // Content-aware: still slides need few bits, busy video needs more (similar idea to constant quality).
                val m = (complexity ?: 0.35f).toDouble().coerceIn(0.0, 1.0)
                val hevcBpp = 0.016 + 0.11 * m
                var b = w.toDouble() * h * min(fps, 60f) * hevcBpp * (codecFactor / 0.62)
                b = max(b, w.toDouble() * h * 0.4 * (codecFactor / 0.62))
                if (sourceVideoBps > 0) {
                    val scaled = sourceVideoBps * (w.toDouble() * h / (sw.toDouble() * sh)) * min(1f, fps / v.fps) * 0.95
                    b = min(b, scaled)
                }
                b.toInt()
            }
            else -> {
                val bpp = 0.035 + s.quality / 100.0 * 0.165
                var b = w.toDouble() * h * min(fps, 60f) * bpp * codecFactor
                // never ask for more than the source already uses (scaled to the new size)
                if (sourceVideoBps > 0) {
                    val scaled = sourceVideoBps * (w.toDouble() * h / (sw.toDouble() * sh)) * min(1f, fps / v.fps) * 0.95
                    b = min(b, scaled)
                }
                b.toInt()
            }
        }
        videoBps = videoBps.coerceIn(120_000, 200_000_000)
        val est = if (durS > 0) ((videoBps + audioBps) * durS / 8 * 1.01).toLong() else 0L
        return Plan(w, h, fps, videoBps, audioBps, passthrough, est, resize, dropFrames, v.durMs)
    }
}
