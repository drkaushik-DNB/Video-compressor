package com.drkaushik.videocompressor

import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import java.io.File

@UnstableApi
class MainActivity : AppCompatActivity() {

    private data class Plan(val w: Int, val h: Int, val fps: Float, val vBps: Int, val aBps: Int)

    private val handler = Handler(Looper.getMainLooper())
    private val holder = ProgressHolder()
    private var transformer: Transformer? = null

    // source video
    private var inUri: Uri? = null
    private var inName = ""
    private var srcW = 1920
    private var srcH = 1080
    private var srcFps = 30f
    private var srcDurSec = 0.0
    private var srcBytes = 0L

    // user choices
    private var quality = 60          // 0-100
    private var targetMB = 0          // 0 = off (use quality)
    private var h265 = false
    private var resChoice = 0         // 0 Original, 1 1080p, 2 75%, 3 720p, 4 540p, 5 480p
    private var fpsChoice = 0         // 0 Original, 1 60, 2 30, 3 24
    private var audioRemove = false
    private var audioChoice = 0       // 0 Original, 1 96k, 2 64k

    private val sizeValues = listOf(10, 20, 25, 50)

    private lateinit var infoText: TextView
    private lateinit var estimateText: TextView
    private lateinit var qualityBar: SeekBar
    private lateinit var resGroup: MaterialButtonToggleGroup
    private lateinit var fpsGroup: MaterialButtonToggleGroup
    private lateinit var audioGroup: MaterialButtonToggleGroup
    private lateinit var sizeGroup: MaterialButtonToggleGroup
    private lateinit var startBtn: MaterialButton
    private lateinit var bar: ProgressBar
    private lateinit var status: TextView

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) loadInfo(uri)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun lp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
    private fun text(s: String, size: Float = 14f): TextView = TextView(this).apply { text = s; textSize = size; layoutParams = lp() }
    private fun section(title: String): TextView = TextView(this).apply {
        text = title; textSize = 15f; setTypeface(null, Typeface.BOLD)
        layoutParams = lp().apply { topMargin = dp(18) }
    }
    private fun scrolled(v: View): HorizontalScrollView = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false; addView(v); layoutParams = lp()
    }
    private fun mb(b: Long) = "%.1f MB".format(b / 1048576.0)

    private fun toggle(labels: List<String>, requiredSel: Boolean = true, onPick: (Int) -> Unit): MaterialButtonToggleGroup {
        val g = MaterialButtonToggleGroup(this)
        g.isSingleSelection = true
        g.isSelectionRequired = requiredSel
        labels.forEach { l -> g.addView(MaterialButton(this).apply { id = View.generateViewId(); text = l; isAllCaps = false }) }
        g.addOnButtonCheckedListener { group, checkedId, checked ->
            if (checked) onPick((0 until group.childCount).first { group.getChildAt(it).id == checkedId })
            else if (group.checkedButtonId == View.NO_ID) onPick(-1)
        }
        return g
    }

    private fun pickIdx(g: MaterialButtonToggleGroup, i: Int) {
        if (i in 0 until g.childCount) g.check(g.getChildAt(i).id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply { addView(col) })

        col.addView(MaterialButton(this).apply {
            text = "Choose a video"
            setOnClickListener { pickVideo.launch("video/*") }
        }, lp())
        infoText = text("Pick a video to see its size and details.", 14f)
        estimateText = text("", 16f)
        col.addView(infoText)
        col.addView(estimateText)

        // three tabs, as in the design
        val panels = listOf(presetsPanel(), videoPanel(), audioPanel())
        val tabs = MaterialButtonToggleGroup(this).apply { isSingleSelection = true; isSelectionRequired = true }
        listOf("Presets", "Video", "Audio").forEach { l ->
            tabs.addView(MaterialButton(this).apply { id = View.generateViewId(); text = l; isAllCaps = false })
        }
        tabs.addOnButtonCheckedListener { group, checkedId, checked ->
            if (checked) {
                val idx = (0 until group.childCount).first { group.getChildAt(it).id == checkedId }
                panels.forEachIndexed { i, v -> v.visibility = if (i == idx) View.VISIBLE else View.GONE }
            }
        }
        col.addView(tabs, lp().apply { topMargin = dp(16) })
        panels.forEach { col.addView(it) }
        pickIdx(tabs, 0)

        startBtn = MaterialButton(this).apply {
            text = "Start compression"
            isEnabled = false
            setOnClickListener { compress() }
        }
        col.addView(startBtn, lp().apply { topMargin = dp(24) })
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
        }
        col.addView(bar, lp())
        status = text("", 14f)
        col.addView(status)

        syncControls()
    }

    private fun presetsPanel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(section("Quality preset"))
        addView(scrolled(toggle(listOf("High", "Medium", "Low"), requiredSel = false) { i ->
            when (i) {
                0 -> { quality = 90; resChoice = 0; fpsChoice = 0 }
                1 -> { quality = 60; resChoice = 1; fpsChoice = 2 }
                2 -> { quality = 35; resChoice = 3; fpsChoice = 2 }
            }
            targetMB = 0
            syncControls()
        }))
        addView(section("Target size"))
        sizeGroup = toggle(listOf("10 MB · GitHub", "20 MB · Discord", "25 MB · Email", "50 MB · Stories"), requiredSel = false) { i ->
            targetMB = if (i in sizeValues.indices) sizeValues[i] else 0
            refresh()
        }
        addView(scrolled(sizeGroup))
        addView(text("A target size overrides the quality slider.", 12f))
    }

    private fun videoPanel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(section("Quality"))
        qualityBar = SeekBar(this@MainActivity).apply {
            max = 100
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) { quality = p; targetMB = 0; syncControls() }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        addView(qualityBar, lp())
        addView(text("Less space  ←  →  Higher quality", 12f))
        addView(section("Encoding"))
        addView(scrolled(toggle(listOf("H.264 (compatible)", "H.265 (smaller)")) { i -> h265 = i == 1; refresh() }))
        addView(section("Resolution"))
        resGroup = toggle(listOf("Original", "1080p", "75%", "720p", "540p", "480p")) { i -> resChoice = i; refresh() }
        addView(scrolled(resGroup))
        addView(section("Frame rate"))
        fpsGroup = toggle(listOf("Original", "60 fps", "30 fps", "24 fps")) { i -> fpsChoice = i; refresh() }
        addView(scrolled(fpsGroup))
    }

    private fun audioPanel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(Switch(this@MainActivity).apply {
            text = "Remove audio"
            setOnCheckedChangeListener { _, c -> audioRemove = c; refresh() }
        }, lp())
        addView(section("Audio bitrate"))
        audioGroup = toggle(listOf("Original", "96k", "64k")) { i -> audioChoice = i; refresh() }
        addView(scrolled(audioGroup))
        addView(text("Volume control will be added in the next update.", 12f))
    }

    private fun syncControls() {
        qualityBar.progress = quality
        pickIdx(resGroup, resChoice)
        pickIdx(fpsGroup, fpsChoice)
        pickIdx(audioGroup, audioChoice)
        if (targetMB == 0) sizeGroup.clearChecked() else pickIdx(sizeGroup, sizeValues.indexOf(targetMB))
        refresh()
    }

    private fun loadInfo(uri: Uri) {
        inUri = uri
        inName = uri.lastPathSegment?.substringAfterLast('/') ?: "video"
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(this, uri)
            srcW = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
            srcH = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = srcW; srcW = srcH; srcH = t }
            srcDurSec = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
            srcFps = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
                ?.takeIf { it > 0f } ?: 30f
            status.text = ""
        } catch (e: Exception) {
            status.text = "Could not read this video: ${e.message}"
        } finally {
            r.release()
        }
        srcBytes = try {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { if (it.length > 0) it.length else 0L } ?: 0L
        } catch (e: Exception) { 0L }
        fpsGroup.getChildAt(1).isEnabled = srcFps >= 59f
        fpsGroup.getChildAt(2).isEnabled = srcFps >= 29f
        refresh()
    }

    private fun plan(): Plan {
        val short = minOf(srcW, srcH)
        val targetShort = when (resChoice) {
            1 -> 1080
            2 -> (short * 0.75).toInt()
            3 -> 720
            4 -> 540
            5 -> 480
            else -> short
        }
        val scale = if (resChoice == 0) 1.0 else minOf(1.0, targetShort.toDouble() / short)
        val w = ((srcW * scale).toInt() / 2 * 2).coerceAtLeast(2)
        val h = ((srcH * scale).toInt() / 2 * 2).coerceAtLeast(2)
        val wantFps: Float = when (fpsChoice) { 1 -> 60f; 2 -> 30f; 3 -> 24f; else -> srcFps }
        val fps = minOf(wantFps, srcFps)
        val aBps = if (audioRemove) 0 else when (audioChoice) { 1 -> 96_000; 2 -> 64_000; else -> 128_000 }
        val vBps: Int = if (targetMB > 0 && srcDurSec > 0) {
            (targetMB * 8_000_000.0 / srcDurSec - aBps).toInt().coerceAtLeast(150_000)
        } else {
            val bpp = 0.03 + quality / 100.0 * 0.22
            val base = (w.toLong() * h * fps * bpp).toInt().coerceAtLeast(150_000)
            if (h265) (base * 0.6).toInt() else base
        }
        return Plan(w, h, fps, vBps, aBps)
    }

    private fun refresh() {
        val uri = inUri
        startBtn.isEnabled = uri != null && bar.visibility != View.VISIBLE
        if (uri == null) return
        val p = plan()
        val est = (p.vBps + p.aBps) * srcDurSec / 8.0
        infoText.text = "$inName\n${mb(srcBytes)} · ${srcW}x${srcH} · ${"%.0f".format(srcFps)} fps · ${"%.0f".format(srcDurSec)} s"
        estimateText.text = "Estimated: ${mb(est.toLong())}  (${p.w}x${p.h} · ${"%.0f".format(p.fps)} fps)"
    }

    private fun setBusy(b: Boolean) {
        startBtn.isEnabled = !b && inUri != null
        bar.visibility = if (b) View.VISIBLE else View.GONE
        if (b) bar.progress = 0
    }

    private fun compress() {
        val uri = inUri ?: return
        val p = plan()
        val effects = mutableListOf<Effect>()
        if (p.w != srcW || p.h != srcH) {
            effects += Presentation.createForWidthAndHeight(p.w, p.h, Presentation.LAYOUT_SCALE_TO_FIT)
        }
        if (p.fps < srcFps - 0.5f) effects += FrameDropEffect.createDefaultFrameDropEffect(p.fps)

        val edited = EditedMediaItem.Builder(MediaItem.fromUri(uri))
            .setRemoveAudio(audioRemove)
            .setEffects(Effects(emptyList(), effects))
            .build()

        val encB = DefaultEncoderFactory.Builder(this)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(p.vBps).build())
        if (!audioRemove) {
            encB.setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(p.aBps).build())
        }

        val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
        dir.mkdirs()
        val output = File(dir, "compressed_${System.currentTimeMillis()}.mp4").absolutePath

        val t = Transformer.Builder(this)
            .setVideoMimeType(if (h265) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
            .setEncoderFactory(encB.build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) {
                    handler.removeCallbacksAndMessages(null)
                    setBusy(false)
                    status.text = "Done. Saved to:\n$output"
                }

                override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                    handler.removeCallbacksAndMessages(null)
                    setBusy(false)
                    status.text = "Could not compress: ${exception.message ?: "unknown error"}"
                }
            })
            .build()
        transformer = t
        setBusy(true)
        t.start(edited, output)
        pollProgress()
    }

    private fun pollProgress() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                val t = transformer ?: return
                if (t.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    bar.progress = holder.progress
                    status.text = "Compressing… ${holder.progress}%"
                }
                handler.postDelayed(this, 500)
            }
        }, 500)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        transformer?.cancel()
        super.onDestroy()
    }
}
