package com.drkaushik.videocompressor.media

import android.content.Context
import android.media.MediaCodecInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EncoderSelector
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.drkaushik.videocompressor.data.CompressionSettings
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import java.io.File
import kotlin.coroutines.resume

sealed class ExportOutcome {
    data class Ok(val file: File) : ExportOutcome()
    data class Failed(val message: String) : ExportOutcome()
    data class Stopped(val reason: String) : ExportOutcome()   // skip, pause, cancel
}

/** A running export that can be stopped from anywhere. Each export runs on its own thread. */
class RunningExport internal constructor(@Suppress("UNUSED_PARAMETER") unused: Handler? = null) {
    @Volatile internal var transformer: Transformer? = null
    @Volatile internal var handler: Handler? = null
    @Volatile internal var onStop: ((String) -> Unit)? = null
    @Volatile var stoppedReason: String? = null
    fun stop(reason: String) {
        stoppedReason = reason
        handler?.post { try { transformer?.cancel() } catch (_: Exception) {} }
        onStop?.invoke(reason)
    }
}

object Exporter {
    private val main = Handler(Looper.getMainLooper())
    const val STALLED = "STALLED"
    private const val STALL_MS = 4 * 60 * 1000L

    private fun selector(mode: String): EncoderSelector = EncoderSelector { mime ->
        val all = EncoderUtil.getSupportedEncoders(mime)
        val pick: List<MediaCodecInfo> = when (mode) {
            "hw" -> all.filter { it.isHardwareAccelerated }
            "sw" -> all.filter { it.isSoftwareOnly }
            else -> all
        }
        ImmutableList.copyOf(if (pick.isEmpty()) all else pick)
    }

    private fun audioProcessors(s: CompressionSettings): List<AudioProcessor> {
        if (s.removeAudio) return emptyList()
        val list = ArrayList<AudioProcessor>()
        if (s.volume != 100 || s.channels != 0) {
            val gain = s.volume / 100f
            val mix = ChannelMixingAudioProcessor()
            for (inCh in 1..2) {
                val outCh = if (s.channels == 0) inCh else s.channels
                mix.putChannelMixingMatrix(ChannelMixingMatrix.create(inCh, outCh).scaleBy(gain))
            }
            list += mix
        }
        if (s.sampleRate > 0) list += SonicAudioProcessor().apply { setOutputSampleRateHz(s.sampleRate) }
        return list
    }

    /**
     * Compresses one video into [out]. [clipMs] > 0 only encodes the first part (used by the quick test).
     * Calls [onProgress] with 0..100 roughly every half second.
     */
    suspend fun export(
        ctx: Context, src: Uri, plan: Plan, s: CompressionSettings, out: File,
        handle: RunningExport? = null, clipMs: Long = 0, bFrames: Boolean = false, parallel: Int = 1, onProgress: (Int) -> Unit = {}
    ): ExportOutcome {
        val h = handle ?: RunningExport()
        // stall limit: 4 min, or longer for long videos (time for one 1% step at 0.2× speed: 2 h video → 6 min)
        val durMs = if (clipMs > 0) clipMs else plan.durMs
        val stallMs = maxOf(STALL_MS, durMs / 20)
        h.stoppedReason?.let { return ExportOutcome.Stopped(it) }
        val item = MediaItem.Builder().setUri(src).apply {
            if (clipMs > 0) setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(clipMs).build())
        }.build()
        val videoEffects = ArrayList<Effect>()
        if (plan.resize) videoEffects += Presentation.createForWidthAndHeight(plan.w, plan.h, Presentation.LAYOUT_SCALE_TO_FIT)
        if (plan.dropFrames) videoEffects += FrameDropEffect.createDefaultFrameDropEffect(plan.fps)
        val edited = EditedMediaItem.Builder(item)
            .setRemoveAudio(s.removeAudio)
            .setEffects(Effects(audioProcessors(s), videoEffects))
            .build()
        val composition = Composition.Builder(EditedMediaItemSequence.Builder().addItem(edited).build())
            .setHdrMode(if (s.hdr == "sdr") Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL else Composition.HDR_MODE_KEEP_HDR)
            .build()

        val vset = VideoEncoderSettings.Builder()
            .setBitrate(plan.videoBps)
            .setBitrateMode(if (s.bitrateMode == "cbr") MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR else MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
        if (s.keyframeSec > 0) vset.setiFrameIntervalSeconds(s.keyframeSec.toFloat())
        if (bFrames) bFramesSupported = trySetBFrames(vset)
        // Encoder speed: leave Media3's default (run the encoder at full clock speed). The old 240 fps cap
        // was only there to work around the audio freeze, which is now fixed at its source.
        val enc = DefaultEncoderFactory.Builder(ctx)
            .setVideoEncoderSelector(selector(s.encoder))
            .setRequestedVideoEncoderSettings(vset.build())
            .setEnableFallback(true)
        if (!s.removeAudio && !plan.audioPassthrough) {
            enc.setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(plan.audioBps).build())
        }
        out.parentFile?.mkdirs(); out.delete()

        // Own thread per export: video work never waits for the screen (animations) or for the other video.
        val thread = android.os.HandlerThread("export-" + out.name).apply { start() }
        val th = Handler(thread.looper)
        h.handler = th
        try {
            val result = suspendCancellableCoroutine<ExportOutcome> { cont ->
                fun finish(o: ExportOutcome) { if (cont.isActive) cont.resume(o) }
                h.onStop = { reason -> finish(ExportOutcome.Stopped(reason)) }
                cont.invokeOnCancellation { th.post { try { h.transformer?.cancel() } catch (_: Exception) {} } }
                th.post {
                    val tr = try {
                        Transformer.Builder(ctx)
                            .setLooper(thread.looper)
                            .setVideoMimeType(when (s.codec) { "hevc" -> MimeTypes.VIDEO_H265; "av1" -> MimeTypes.VIDEO_AV1; else -> MimeTypes.VIDEO_H264 })
                            .setAudioMimeType(MimeTypes.AUDIO_AAC)
                            .setEncoderFactory(enc.build())
                            // Ask the hardware decoder to run at full speed too (off by default in Media3).
                            .setAssetLoaderFactory(androidx.media3.transformer.DefaultAssetLoaderFactory(ctx,
                                androidx.media3.transformer.DefaultDecoderFactory.Builder(ctx)
                                    .setShouldConfigureOperatingRate(true).setEnableDecoderFallback(true).build(),
                                androidx.media3.common.util.Clock.DEFAULT, null as android.media.metrics.LogSessionId?))
                            // our own stall watchdog handles real freezes; the engine's 10 s limit is too strict when several videos run at once
                            .setMaxDelayBetweenMuxerSamplesMs(androidx.media3.common.C.TIME_UNSET)
                            .addListener(object : Transformer.Listener {
                                override fun onCompleted(composition: Composition, exportResult: ExportResult) = finish(ExportOutcome.Ok(out))
                                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) =
                                    finish(ExportOutcome.Failed(friendly(exportException)))
                            })
                            .build()
                    } catch (e: Exception) { finish(ExportOutcome.Failed(e.message ?: "Could not start")); return@post }
                    h.transformer = tr
                    if (h.stoppedReason != null) { finish(ExportOutcome.Stopped(h.stoppedReason!!)); return@post }
                    try { tr.start(composition, out.absolutePath) } catch (e: Exception) { finish(ExportOutcome.Failed(e.message ?: "Could not start")); return@post }
                    val holder = ProgressHolder()
                    var lastProgress = -1
                    var stillTicks = 0      // counts only while the app is running (a frozen app doesn't tick)
                    val poll = object : Runnable {
                        override fun run() {
                            if (!cont.isActive) return
                            if (tr.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                                onProgress(holder.progress)
                                if (holder.progress != lastProgress) { lastProgress = holder.progress; stillTicks = 0 } else stillTicks++
                            } else stillTicks++
                            if (stillTicks * 500L > stallMs) {           // no progress for the stall limit (running time only)
                                h.stoppedReason = STALLED
                                try { tr.cancel() } catch (_: Exception) {}
                                finish(ExportOutcome.Stopped(STALLED))
                                return
                            }
                            th.postDelayed(this, 500)
                        }
                    }
                    th.postDelayed(poll, 500)
                }
            }
            if (result !is ExportOutcome.Ok) out.delete()
            return result
        } finally {
            h.transformer = null
            h.handler = null
            th.removeCallbacksAndMessages(null)
            thread.quitSafely()
        }
    }

    /**
     * Main entry: video goes through the video engine without audio, audio is made separately with
     * its real timing ([AudioPipe]) at the same time, then both are put together. This removes the
     * audio/video timing freeze ("no progress") and keeps lecture audio in sync. Falls back to the
     * single-pass [export] if the audio can't be handled this way.
     */
    suspend fun exportSmart(
        ctx: Context, src: Uri, plan: Plan, s: CompressionSettings, out: File,
        handle: RunningExport? = null, clipMs: Long = 0, bFrames: Boolean = false, parallel: Int = 1, onProgress: (Int) -> Unit = {}
    ): ExportOutcome {
        if (s.removeAudio || !AudioPipe.hasAudio(ctx, src))
            return export(ctx, src, plan, s, out, handle, clipMs, bFrames, parallel, onProgress)
        val h = handle ?: RunningExport()
        val dir = out.parentFile ?: return export(ctx, src, plan, s, out, handle, clipMs, bFrames, parallel, onProgress)
        val vTmp = File(dir, out.nameWithoutExtension + ".v.mp4")
        val aTmp = File(dir, out.nameWithoutExtension + ".a.m4a")
        try {
            return coroutineScope {
                val stopAudio = java.util.concurrent.atomic.AtomicBoolean(false)
                // Shown progress = the slower of video and audio, so the bar never waits at the end.
                val vP = java.util.concurrent.atomic.AtomicInteger(0); val aP = java.util.concurrent.atomic.AtomicInteger(0)
                fun show() = onProgress(minOf(vP.get(), aP.get()) * 98 / 100)
                val audio = async(Dispatchers.IO) {
                    val stop = { stopAudio.get() || h.stoppedReason != null }
                    val ap: (Int) -> Unit = { aP.accumulateAndGet(it) { a, b -> maxOf(a, b) } }
                    val ok = if (plan.audioPassthrough) AudioPipe.copy(ctx, src, aTmp, clipMs, stop, ap)
                             else AudioPipe.encode(ctx, src, s, plan.audioBps, plan.durMs, aTmp, clipMs, stop, ap)
                    val r = ok || (!stop() && AudioPipe.copy(ctx, src, aTmp, clipMs, stop, ap))   // fallback: original audio
                    aP.set(100); show(); r
                }
                val r = export(ctx, src, plan, s.copy(removeAudio = true), vTmp, h, clipMs, bFrames, parallel) { vP.set(it); show() }
                if (r !is ExportOutcome.Ok) { stopAudio.set(true); audio.await(); return@coroutineScope r }
                if (!audio.await()) {
                    // Audio couldn't be made separately – use the single-pass path instead.
                    return@coroutineScope export(ctx, src, plan, s, out, h, clipMs, bFrames, parallel, onProgress)
                }
                val merged = withContext(Dispatchers.IO) { try { AudioPipe.mux(vTmp, aTmp, out); true } catch (_: Exception) { false } }
                if (!merged) { out.delete(); return@coroutineScope export(ctx, src, plan, s, out, h, clipMs, bFrames, parallel, onProgress) }
                onProgress(100)
                ExportOutcome.Ok(out)
            }
        } finally { vTmp.delete(); aTmp.delete() }
    }

    /** True when the installed Media3 version lets us ask for B-frames. */
    @Volatile var bFramesSupported: Boolean? = null
        private set

    private fun trySetBFrames(b: VideoEncoderSettings.Builder): Boolean = try { b.setMaxBFrames(2); true } catch (_: Throwable) { false }

    private fun friendly(e: ExportException): String {
        val code = e.errorCodeName
        val base = when (e.errorCode) {
            ExportException.ERROR_CODE_IO_FILE_NOT_FOUND, ExportException.ERROR_CODE_IO_NO_PERMISSION -> "Can't open the video (permission lost or file moved)"
            ExportException.ERROR_CODE_DECODER_INIT_FAILED, ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "This phone can't decode this video format"
            ExportException.ERROR_CODE_ENCODER_INIT_FAILED, ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED -> "The encoder doesn't support these settings"
            ExportException.ERROR_CODE_MUXING_TIMEOUT -> "The phone was too busy and the video engine timed out – tap Retry"
            else -> e.message ?: "Compression failed"
        }
        return "$base ($code)"
    }

    fun isEncoderError(msg: String) = msg.contains("ENCOD") || msg.contains("encoder", true) || msg.contains("MUXING")
}
