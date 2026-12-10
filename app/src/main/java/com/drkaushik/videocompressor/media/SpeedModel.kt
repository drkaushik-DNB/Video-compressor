package com.drkaushik.videocompressor.media

import android.content.Context
import com.drkaushik.videocompressor.data.CompressionSettings

/**
 * Estimates how long compression takes. Work = frames to encode × their pixels (+ half the cost of decoding the source).
 * Starts from a rough guess per encoder type and learns the real speed of this phone from every finished video.
 */
object SpeedModel {
    private fun key(s: CompressionSettings) = "speed2_${s.codec}_${if (s.encoder == "sw") "sw" else "hw"}"
    private fun defaultRate(s: CompressionSettings): Double = when {
        s.encoder == "sw" && s.codec == "av1" -> 4e6
        s.encoder == "sw" -> 15e6
        s.codec == "av1" -> 6e6       // no hardware AV1 encoder on most phones
        else -> 210e6                 // hardware H.264 / H.265, pixel-frames per second (measured on a OnePlus 12 with the full pipeline)
    }

    fun work(v: VideoInfo, p: Plan): Double {
        val durS = v.durMs / 1000.0
        // Measured on a OnePlus 12 (12.7 min 720p25 lecture: 720p out in 4:39, 480p out in 3:53):
        // reading/decoding the original costs ~2.4× as much as encoding the output, per pixel.
        return p.w.toDouble() * p.h * p.fps * durS + 2.4 * v.w.toDouble() * v.h * v.fps * durS
    }

    fun rate(ctx: Context, s: CompressionSettings): Pair<Double, Boolean> {
        val sp = ctx.getSharedPreferences("vc", Context.MODE_PRIVATE)
        val r = sp.getFloat(key(s), 0f).toDouble()
        return if (r > 0) r to true else defaultRate(s) to false
    }

    /** Seconds for one video. */
    fun seconds(ctx: Context, v: VideoInfo, p: Plan, s: CompressionSettings): Double = work(v, p) / rate(ctx, s).first

    /** Learn from a finished compression (keeps a running average so one odd video doesn't swing it). */
    fun learn(ctx: Context, s: CompressionSettings, v: VideoInfo, p: Plan, wallMs: Long, parallel: Int = 1) {
        if (wallMs < 3000 || v.durMs <= 0) return
        // With N videos at once each one runs slower; convert back to the speed of one video alone
        // (the estimate assumes N at once gives 1 + 0.6·(N−1) times the speed of one).
        val n = parallel.coerceAtLeast(1)
        val measured = work(v, p) / (wallMs / 1000.0) * n / (1 + 0.6 * (n - 1))
        val sp = ctx.getSharedPreferences("vc", Context.MODE_PRIVATE)
        val old = sp.getFloat(key(s), 0f).toDouble()
        val next = if (old > 0) old * 0.6 + measured * 0.4 else measured
        sp.edit().putFloat(key(s), next.toFloat()).apply()
    }
}
