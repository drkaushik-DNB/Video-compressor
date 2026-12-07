package com.drkaushik.videocompressor.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.drkaushik.videocompressor.data.CompressionSettings
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Audio handled outside the video engine.
 *
 * Why: the video engine re-times audio by counting samples, so every gap in the original audio
 * (common in screen / lecture recordings where the mic pauses) pulls the audio timeline behind the
 * video. The engine's muxer refuses to let one track run more than 0.5 s ahead of the other, so
 * after enough gaps the video waits for audio that can't come yet – the export freezes ("stuck").
 * Here the audio keeps its real timestamps: gaps are filled with silence, so audio and video stay
 * in sync and the freeze cannot happen. The final file is put together by [mux].
 */
object AudioPipe {
    private const val TIMEOUT_US = 0L   // never block: waiting here made long audio very slow

    private fun open(ctx: Context, src: Uri): MediaExtractor = MediaExtractor().apply { setDataSource(ctx, src, null) }

    private fun findTrack(ex: MediaExtractor, prefix: String): Int {
        for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true) return i
        return -1
    }

    fun hasAudio(ctx: Context, src: Uri): Boolean = try {
        val ex = open(ctx, src); try { findTrack(ex, "audio/") >= 0 } finally { ex.release() }
    } catch (_: Exception) { false }

    /** First video timestamp of the source – audio before it is dropped, as the video engine does. */
    private fun videoStartUs(ctx: Context, src: Uri): Long = try {
        val ex = open(ctx, src)
        try { val v = findTrack(ex, "video/"); if (v < 0) 0L else { ex.selectTrack(v); maxOf(0L, ex.sampleTime) } } finally { ex.release() }
    } catch (_: Exception) { 0L }

    /** Copies the original audio unchanged (timestamps kept). */
    fun copy(ctx: Context, src: Uri, out: File, clipMs: Long, stop: () -> Boolean, onProgress: (Int) -> Unit = {}): Boolean {
        val base = videoStartUs(ctx, src)
        val ex = open(ctx, src)
        var mux: MediaMuxer? = null
        try {
            val t = findTrack(ex, "audio/"); if (t < 0) return false
            ex.selectTrack(t)
            val fmt = ex.getTrackFormat(t)
            out.delete()
            mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val track = mux.addTrack(fmt)
            mux.start()
            val buf = ByteBuffer.allocateDirect(maxOf(fmt.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 0), 256 * 1024))
            val info = MediaCodec.BufferInfo()
            var n = 0
            while (true) {
                if (stop()) return false
                val size = ex.readSampleData(buf, 0); if (size < 0) break
                val pts = ex.sampleTime - base
                if (clipMs > 0 && pts > clipMs * 1000) break
                if (pts >= 0) { info.set(0, size, pts, 0); mux.writeSampleData(track, buf, info); n++ }
                ex.advance()
            }
            mux.stop()
            return n > 0
        } catch (_: Exception) { return false } finally {
            try { mux?.release() } catch (_: Exception) {}
            ex.release()
        }
    }

    /**
     * Re-encodes the audio to AAC with the chosen bitrate, channels, sample rate and volume,
     * keeping real timestamps (gaps → silence). Returns false if anything goes wrong.
     */
    fun encode(ctx: Context, src: Uri, s: CompressionSettings, bitrate: Int, durMs: Long, out: File, clipMs: Long, stop: () -> Boolean, onProgress: (Int) -> Unit = {}): Boolean {
        val base = videoStartUs(ctx, src)
        val endUs = (if (clipMs > 0) clipMs else durMs) * 1000L   // 0 = unknown length
        val ex = open(ctx, src)
        var dec: MediaCodec? = null; var enc: MediaCodec? = null; var mux: MediaMuxer? = null
        try {
            val t = findTrack(ex, "audio/"); if (t < 0) return false
            ex.selectTrack(t)
            val inFmt = ex.getTrackFormat(t)
            val mime = inFmt.getString(MediaFormat.KEY_MIME)!!
            dec = MediaCodec.createDecoderByType(mime).apply { configure(inFmt, null, null, 0); start() }

            var inSr = inFmt.intOr(MediaFormat.KEY_SAMPLE_RATE, 48000)
            var inCh = inFmt.intOr(MediaFormat.KEY_CHANNEL_COUNT, 2)
            var floatPcm = false
            val outSr = if (s.sampleRate > 0) s.sampleRate else inSr
            val outCh = (if (s.channels > 0) s.channels else inCh).coerceIn(1, 2)
            val gain = s.volume / 100f

            val ef = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, outSr, outCh).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply { configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start() }
            out.delete()
            mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrack = -1

            // Output PCM waiting for the encoder (interleaved 16-bit).
            var pend = ShortArray(1 shl 16); var pendStart = 0; var pendEnd = 0
            fun ensure(extra: Int) {
                if (pendEnd + extra <= pend.size) return
                val live = pendEnd - pendStart
                val n = if (live + extra > pend.size) ShortArray(maxOf(pend.size * 2, live + extra)) else pend
                System.arraycopy(pend, pendStart, n, 0, live); pend = n; pendStart = 0; pendEnd = live
            }
            var writtenFrames = 0L          // output frames produced so far (incl. silence)
            var encFrames = 0L              // output frames already handed to the encoder
            var resPos = 0.0                // resampler position (in input frames, relative to current buffer)
            var lastL = 0f; var lastR = 0f  // previous input frame for interpolation
            val limitFrames = if (endUs > 0) endUs * outSr / 1_000_000L + outSr else Long.MAX_VALUE

            fun appendSilence(frames: Long) {
                val f = frames.coerceAtMost(limitFrames - writtenFrames).toInt(); if (f <= 0) return
                ensure(f * outCh); java.util.Arrays.fill(pend, pendEnd, pendEnd + f * outCh, 0); pendEnd += f * outCh; writtenFrames += f
            }
            fun clamp(v: Float): Short = (v * gain * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()

            fun appendPcm(bb: ByteBuffer, ptsUs: Long) {
                bb.order(ByteOrder.nativeOrder())
                val frames = if (floatPcm) bb.remaining() / 4 / inCh else bb.remaining() / 2 / inCh
                if (frames <= 0) return
                // Keep the real timeline: fill a gap with silence, ignore tiny jitter.
                val rel = ptsUs - base
                val target = rel * outSr / 1_000_000L
                if (target > writtenFrames + outSr / 20) { appendSilence(target - writtenFrames); resPos = 0.0 }
                val ins = FloatArray(frames * 2)
                for (i in 0 until frames) {
                    var l: Float; var r: Float
                    if (floatPcm) { l = bb.getFloat(); r = if (inCh > 1) bb.getFloat() else l; repeat(maxOf(0, inCh - 2)) { bb.getFloat() } }
                    else { l = bb.getShort() / 32768f; r = if (inCh > 1) bb.getShort() / 32768f else l; repeat(maxOf(0, inCh - 2)) { bb.getShort() } }
                    ins[2 * i] = l; ins[2 * i + 1] = r
                }
                // Audio before the first video frame is dropped.
                val skip = if (rel < 0) minOf(frames.toLong(), (-rel) * inSr / 1_000_000L).toInt() else 0
                val step = inSr.toDouble() / outSr
                ensure(((frames / step).toInt() + 4) * outCh)
                var pos = resPos + skip
                while (pos < frames && writtenFrames < limitFrames) {
                    val i = pos.toInt(); val f = (pos - i).toFloat()
                    val pl = if (i == 0) lastL else ins[2 * (i - 1)]; val pr = if (i == 0) lastR else ins[2 * (i - 1) + 1]
                    // interpolate between frame i-1 and i (pos measured so that pos==i means frame i-1 fully)
                    val l = pl + (ins[2 * i] - pl) * f; val r = pr + (ins[2 * i + 1] - pr) * f
                    if (outCh == 1) pend[pendEnd++] = clamp((l + r) * 0.5f) else { pend[pendEnd++] = clamp(l); pend[pendEnd++] = clamp(r) }
                    writtenFrames++
                    pos += step
                }
                resPos = pos - frames
                lastL = ins[2 * (frames - 1)]; lastR = ins[2 * (frames - 1) + 1]
            }

            val info = MediaCodec.BufferInfo()
            var exDone = false; var decDone = false; var encInDone = false; var encDone = false
            var idle = 0L
            while (!encDone) {
                if (stop()) return false
                var did = false
                // 1. source → decoder
                if (!exDone) {
                    val i = dec.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) {
                        val b = dec.getInputBuffer(i)!!
                        val size = ex.readSampleData(b, 0)
                        if (size < 0 || (endUs > 0 && ex.sampleTime > base + endUs + 1_000_000L)) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); exDone = true }
                        else { dec.queueInputBuffer(i, 0, size, ex.sampleTime, 0); ex.advance() }
                        did = true
                    }
                }
                // 2. decoder → PCM
                if (!decDone) {
                    val o = dec.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = dec.outputFormat
                        inSr = f.intOr(MediaFormat.KEY_SAMPLE_RATE, inSr); inCh = f.intOr(MediaFormat.KEY_CHANNEL_COUNT, inCh)
                        floatPcm = f.intOr(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT) == AudioFormat.ENCODING_PCM_FLOAT
                        did = true
                    } else if (o >= 0) {
                        if (info.size > 0) {
                            val b = dec.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }
                            appendPcm(b.slice(), info.presentationTimeUs)
                            if (endUs > 0) onProgress(((info.presentationTimeUs - base) * 100 / endUs).toInt().coerceIn(0, 100))
                        }
                        dec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decDone = true
                        did = true
                    }
                }
                // 3. PCM → encoder
                if (!encInDone && (pendEnd > pendStart || decDone)) {
                    val i = enc.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) {
                        val b = enc.getInputBuffer(i)!!; b.clear(); b.order(ByteOrder.nativeOrder())
                        val frames = minOf((pendEnd - pendStart) / outCh, b.capacity() / 2 / outCh)
                        val pts = encFrames * 1_000_000L / outSr
                        if (frames <= 0 && decDone) { enc.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); encInDone = true }
                        else {
                            b.asShortBuffer().put(pend, pendStart, frames * outCh)
                            pendStart += frames * outCh; encFrames += frames
                            enc.queueInputBuffer(i, 0, frames * outCh * 2, pts, 0)
                        }
                        did = true
                    }
                }
                // 4. encoder → file
                val o = enc.dequeueOutputBuffer(info, TIMEOUT_US)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { muxTrack = mux.addTrack(enc.outputFormat); mux.start(); did = true }
                else if (o >= 0) {
                    val b = enc.getOutputBuffer(o)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && muxTrack >= 0) { b.position(info.offset); b.limit(info.offset + info.size); mux.writeSampleData(muxTrack, b, info) }
                    enc.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) encDone = true
                    did = true
                }
                if (did) idle = 0 else { Thread.sleep(2); if (++idle > 30_000) return false }   // ~60 s without any progress
            }
            if (muxTrack < 0) return false
            mux.stop()
            return true
        } catch (_: Exception) { return false } finally {
            try { dec?.stop() } catch (_: Exception) {}; try { dec?.release() } catch (_: Exception) {}
            try { enc?.stop() } catch (_: Exception) {}; try { enc?.release() } catch (_: Exception) {}
            try { mux?.release() } catch (_: Exception) {}
            ex.release()
        }
    }

    /** Puts the compressed video and the separately made audio together into [out]. */
    fun mux(video: File, audio: File, out: File) {
        val vx = MediaExtractor().apply { setDataSource(video.absolutePath) }
        val ax = MediaExtractor().apply { setDataSource(audio.absolutePath) }
        var mux: MediaMuxer? = null
        try {
            val vt = findTrack(vx, "video/"); val at = findTrack(ax, "audio/")
            require(vt >= 0 && at >= 0) { "missing track" }
            vx.selectTrack(vt); ax.selectTrack(at)
            val vf = vx.getTrackFormat(vt); val af = ax.getTrackFormat(at)
            out.delete()
            mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (vf.containsKey(MediaFormat.KEY_ROTATION)) mux.setOrientationHint(vf.getInteger(MediaFormat.KEY_ROTATION))
            val mv = mux.addTrack(vf); val ma = mux.addTrack(af)
            mux.start()
            val buf = ByteBuffer.allocateDirect(maxOf(vf.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 0), 8 * 1024 * 1024))
            val info = MediaCodec.BufferInfo()
            var vDone = false; var aDone = false
            while (!vDone || !aDone) {
                val useVideo = !vDone && (aDone || vx.sampleTime <= ax.sampleTime)
                val ex = if (useVideo) vx else ax
                val size = ex.readSampleData(buf, 0)
                if (size < 0) { if (useVideo) vDone = true else aDone = true; continue }
                val flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                info.set(0, size, ex.sampleTime, flags)
                mux.writeSampleData(if (useVideo) mv else ma, buf, info)
                ex.advance()
            }
            mux.stop()
        } finally {
            try { mux?.release() } catch (_: Exception) {}
            vx.release(); ax.release()
        }
    }

    private fun MediaFormat.intOr(key: String, def: Int) = try { if (containsKey(key)) getInteger(key) else def } catch (_: Exception) { def }
}
