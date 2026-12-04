package com.drkaushik.videocompressor.data

import android.content.Context
import org.json.JSONObject

/** Everything that decides how one video is compressed. Saved with each job so the queue survives restarts. */
data class CompressionSettings(
    val presetName: String = "Balanced",
    val codec: String = "hevc",          // avc, hevc, av1
    val encoder: String = "auto",        // auto, hw, sw
    val bitrateMode: String = "vbr",     // vbr, cbr
    val rateControl: String = "quality", // quality, size, bitrate, smart
    val quality: Int = 55,               // 0..100
    val targetPercent: Int = 40,         // % of original size (size mode, when targetMB == 0)
    val targetMB: Int = 0,               // fixed size per video in MB (size mode)
    val customKbps: Int = 4000,          // bitrate mode
    val res: String = "720",             // orig, 2160, 1440, 1080, 3q, 720, 540, 480, custom
    val customW: Int = 1280,
    val customH: Int = 720,
    val keepAspect: Boolean = true,
    val noUpscale: Boolean = true,
    val fps: Int = 0,                    // 0 = original
    val keyframeSec: Int = 0,            // 0 = auto
    val hdr: String = "keep",            // keep, sdr
    val removeAudio: Boolean = false,
    val audioKbps: Int = 128,            // 0 = keep original audio
    val sampleRate: Int = 0,             // 0 = original
    val channels: Int = 0,               // 0 = original, 1 mono, 2 stereo
    val volume: Int = 100,               // %
    val readable: Boolean = false        // size mode: never go below a minimum quality (text stays readable)
) {
    fun toJson(): String = JSONObject().apply {
        put("presetName", presetName); put("codec", codec); put("encoder", encoder); put("bitrateMode", bitrateMode)
        put("rateControl", rateControl); put("quality", quality); put("targetPercent", targetPercent); put("targetMB", targetMB)
        put("customKbps", customKbps); put("res", res); put("customW", customW); put("customH", customH)
        put("keepAspect", keepAspect); put("noUpscale", noUpscale); put("fps", fps); put("keyframeSec", keyframeSec)
        put("hdr", hdr); put("removeAudio", removeAudio); put("audioKbps", audioKbps); put("sampleRate", sampleRate)
        put("channels", channels); put("volume", volume); put("readable", readable)
    }.toString()

    companion object {
        fun fromJson(s: String?): CompressionSettings {
            val d = CompressionSettings()
            if (s.isNullOrBlank()) return d
            return try {
                val j = JSONObject(s)
                CompressionSettings(
                    presetName = j.optString("presetName", d.presetName),
                    codec = j.optString("codec", d.codec),
                    encoder = j.optString("encoder", d.encoder),
                    bitrateMode = j.optString("bitrateMode", d.bitrateMode),
                    rateControl = j.optString("rateControl", d.rateControl),
                    quality = j.optInt("quality", d.quality),
                    targetPercent = j.optInt("targetPercent", d.targetPercent),
                    targetMB = j.optInt("targetMB", d.targetMB),
                    customKbps = j.optInt("customKbps", d.customKbps),
                    res = j.optString("res", d.res),
                    customW = j.optInt("customW", d.customW),
                    customH = j.optInt("customH", d.customH),
                    keepAspect = j.optBoolean("keepAspect", d.keepAspect),
                    noUpscale = j.optBoolean("noUpscale", d.noUpscale),
                    fps = j.optInt("fps", d.fps),
                    keyframeSec = j.optInt("keyframeSec", d.keyframeSec),
                    hdr = j.optString("hdr", d.hdr),
                    removeAudio = j.optBoolean("removeAudio", d.removeAudio),
                    audioKbps = j.optInt("audioKbps", d.audioKbps),
                    sampleRate = j.optInt("sampleRate", d.sampleRate),
                    channels = j.optInt("channels", d.channels),
                    volume = j.optInt("volume", d.volume),
                    readable = j.optBoolean("readable", d.readable)
                )
            } catch (e: Exception) { d }
        }

        /** The four presets from the blueprint. H.265 is swapped for H.264 when the phone has no H.265 encoder. */
        fun builtIn(hasHevc: Boolean): List<CompressionSettings> {
            val c = if (hasHevc) "hevc" else "avc"
            return listOf(
                CompressionSettings(presetName = "Smart auto", codec = c, encoder = "hw", rateControl = "smart", res = "720", audioKbps = 96),
                CompressionSettings(presetName = "Lecture / slides 720p", codec = c, encoder = "hw", rateControl = "size", targetPercent = 25, targetMB = 0, res = "720", fps = 15, keyframeSec = 10, audioKbps = 64, channels = 1, readable = true),
                CompressionSettings(presetName = "Lecture / slides 480p", codec = c, encoder = "hw", rateControl = "size", targetPercent = 12, targetMB = 0, res = "480", fps = 15, keyframeSec = 10, audioKbps = 64, channels = 1, readable = true),
                CompressionSettings(presetName = "Maximum saving", codec = c, rateControl = "quality", quality = 35, res = "720", audioKbps = 96),
                CompressionSettings(presetName = "Balanced", codec = c, rateControl = "quality", quality = 55, res = "1080", audioKbps = 128),
                CompressionSettings(presetName = "Fastest", codec = "avc", encoder = "hw", rateControl = "quality", quality = 45, res = "720", audioKbps = 96),
                CompressionSettings(presetName = "High quality", codec = c, rateControl = "quality", quality = 80, res = "orig", audioKbps = 192)
            )
        }
    }
}

/** App-wide options (output, scanning, processing, display). */
data class AppPrefs(
    val outTree: String? = null,          // SAF folder; null = Movies/VideoCompressor
    val outTreeName: String? = null,
    val suffix: String = "_compressed",
    val overwrite: String = "never",      // never, replace
    val preserveStructure: Boolean = true,
    val includeSubfolders: Boolean = true,
    val includeHidden: Boolean = false,
    val skipCompressed: Boolean = true,
    val skipDuplicates: Boolean = true,
    val minMB: Int = 0,
    val maxMB: Int = 0,
    val concurrency: Int = 1,
    val batteryPause: Int = 15,           // 0 = off
    val requireCharging: Boolean = false,
    val thermal: Boolean = true,
    val keepIfLarger: Boolean = false,    // false: if output is not smaller, mark as skipped and keep nothing
    val showBitrate: Boolean = false,
    val showSaved: Boolean = true,
    val bFrames: Boolean = true          // use B-frames when the engine and encoder allow it
) {
    fun toJson(): String = JSONObject().apply {
        put("outTree", outTree ?: JSONObject.NULL); put("outTreeName", outTreeName ?: JSONObject.NULL)
        put("suffix", suffix); put("overwrite", overwrite); put("preserveStructure", preserveStructure)
        put("includeSubfolders", includeSubfolders); put("includeHidden", includeHidden); put("skipCompressed", skipCompressed)
        put("skipDuplicates", skipDuplicates); put("minMB", minMB); put("maxMB", maxMB); put("concurrency", concurrency)
        put("batteryPause", batteryPause); put("requireCharging", requireCharging); put("thermal", thermal)
        put("keepIfLarger", keepIfLarger); put("showBitrate", showBitrate); put("showSaved", showSaved); put("bFrames", bFrames)
    }.toString()

    companion object {
        fun fromJson(s: String?): AppPrefs {
            val d = AppPrefs()
            if (s.isNullOrBlank()) return d
            return try {
                val j = JSONObject(s)
                AppPrefs(
                    outTree = if (j.isNull("outTree")) null else j.optString("outTree"),
                    outTreeName = if (j.isNull("outTreeName")) null else j.optString("outTreeName"),
                    suffix = j.optString("suffix", d.suffix),
                    overwrite = j.optString("overwrite", d.overwrite),
                    preserveStructure = j.optBoolean("preserveStructure", d.preserveStructure),
                    includeSubfolders = j.optBoolean("includeSubfolders", d.includeSubfolders),
                    includeHidden = j.optBoolean("includeHidden", d.includeHidden),
                    skipCompressed = j.optBoolean("skipCompressed", d.skipCompressed),
                    skipDuplicates = j.optBoolean("skipDuplicates", d.skipDuplicates),
                    minMB = j.optInt("minMB", d.minMB),
                    maxMB = j.optInt("maxMB", d.maxMB),
                    concurrency = j.optInt("concurrency", d.concurrency).coerceIn(1, 3),
                    batteryPause = j.optInt("batteryPause", d.batteryPause),
                    requireCharging = j.optBoolean("requireCharging", d.requireCharging),
                    thermal = j.optBoolean("thermal", d.thermal),
                    keepIfLarger = j.optBoolean("keepIfLarger", d.keepIfLarger),
                    showBitrate = j.optBoolean("showBitrate", d.showBitrate),
                    showSaved = j.optBoolean("showSaved", d.showSaved),
                    bFrames = j.optBoolean("bFrames", d.bFrames)
                )
            } catch (e: Exception) { d }
        }
    }
}

object Store {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("vc", Context.MODE_PRIVATE)
    fun settings(ctx: Context) = CompressionSettings.fromJson(sp(ctx).getString("settings", null))
    fun saveSettings(ctx: Context, s: CompressionSettings) = sp(ctx).edit().putString("settings", s.toJson()).apply()
    fun prefs(ctx: Context) = AppPrefs.fromJson(sp(ctx).getString("prefs", null))
    fun savePrefs(ctx: Context, p: AppPrefs) = sp(ctx).edit().putString("prefs", p.toJson()).apply()
}
