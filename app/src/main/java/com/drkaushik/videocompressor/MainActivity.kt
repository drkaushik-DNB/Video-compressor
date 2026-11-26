package com.drkaushik.videocompressor

import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Effects
import androidx.media3.transformer.Transformer
import java.io.File

@UnstableApi
class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var pickButton: Button
    private val handler = Handler(Looper.getMainLooper())
    private val holder = ProgressHolder()
    private var transformer: Transformer? = null

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) compress(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        progress = findViewById(R.id.progress)
        pickButton = findViewById(R.id.pick)
        pickButton.setOnClickListener { pickVideo.launch("video/*") }
    }

    private fun compress(input: Uri) {
        pickButton.isEnabled = false
        progress.visibility = android.view.View.VISIBLE
        progress.progress = 0
        status.text = getString(R.string.working, 0)

        val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
        dir.mkdirs()
        val output = File(dir, "compressed_${System.currentTimeMillis()}.mp4").absolutePath

        val edited = EditedMediaItem.Builder(MediaItem.fromUri(input))
            .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(720))))
            .build()

        val t = Transformer.Builder(this)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) {
                    handler.removeCallbacksAndMessages(null)
                    pickButton.isEnabled = true
                    progress.progress = 100
                    status.text = getString(R.string.done, output)
                }

                override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                    handler.removeCallbacksAndMessages(null)
                    pickButton.isEnabled = true
                    progress.visibility = android.view.View.GONE
                    status.text = getString(R.string.failed, exception.message ?: "unknown error")
                }
            })
            .build()
        transformer = t
        t.start(edited, output)
        pollProgress()
    }

    private fun pollProgress() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                val t = transformer ?: return
                val state = t.getProgress(holder)
                if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    progress.progress = holder.progress
                    status.text = getString(R.string.working, holder.progress)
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
