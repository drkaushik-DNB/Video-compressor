package com.drkaushik.videocompressor.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.LruCache

data class VideoInfo(
    val uri: String,
    val name: String,
    val relDir: String,
    val size: Long,
    val durMs: Long = 0,
    val w: Int = 0,               // displayed width (after rotation)
    val h: Int = 0,
    val fps: Float = 30f,
    val mime: String? = null,
    val bitrate: Long = 0,
    val hasAudio: Boolean = true,
    val audioBps: Long = 0,
    val hdr: Boolean = false,
    val ok: Boolean = false,
    val error: String? = null
) {
    val shortSide get() = minOf(w, h)
    val codecLabel get() = when {
        mime == null -> "?"
        mime.contains("hevc") -> "H.265"
        mime.contains("avc") -> "H.264"
        mime.contains("av01") -> "AV1"
        mime.contains("vp9") -> "VP9"
        mime.contains("vp8") -> "VP8"
        mime.contains("mp4v") -> "MPEG-4"
        else -> mime.substringAfter('/')
    }
}

data class FoundFile(val uri: Uri, val name: String, val relDir: String, val size: Long)

object Probe {
    private val videoExt = setOf("mp4", "m4v", "mov", "3gp", "3g2", "mkv", "webm", "avi", "ts", "mts", "m2ts", "wmv", "flv", "mpg", "mpeg")

    fun isVideoName(name: String, mime: String?): Boolean =
        (mime?.startsWith("video/") == true) || name.substringAfterLast('.', "").lowercase() in videoExt

    fun nameAndSize(ctx: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "video"
        var size = 0L
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        } catch (_: Exception) {}
        return name to size
    }

    /** Lists video files in a folder picked with the system folder picker, optionally including subfolders. */
    fun scanTree(
        ctx: Context, tree: Uri, subfolders: Boolean, hidden: Boolean,
        onProgress: (Int) -> Unit
    ): List<FoundFile> {
        val out = ArrayList<FoundFile>()
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        fun walk(docId: String, rel: String, depth: Int) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val dirs = ArrayList<Pair<String, String>>()
            try {
                ctx.contentResolver.query(children, cols, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        val mime = c.getString(2)
                        val size = if (c.isNull(3)) 0L else c.getLong(3)
                        if (!hidden && name.startsWith(".")) continue
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (subfolders && depth < 12) dirs += id to (if (rel.isEmpty()) name else "$rel/$name")
                        } else if (isVideoName(name, mime)) {
                            out += FoundFile(DocumentsContract.buildDocumentUriUsingTree(tree, id), name, rel, size)
                            onProgress(out.size)
                        }
                    }
                }
            } catch (_: Exception) {}
            dirs.forEach { (id, r) -> walk(id, r, depth + 1) }
        }
        walk(rootId, "", 0)
        return out
    }

    fun probe(ctx: Context, uri: Uri, name: String, relDir: String, sizeHint: Long): VideoInfo {
        val size = if (sizeHint > 0) sizeHint else nameAndSize(ctx, uri).second
        var w = 0; var h = 0; var fps = 0f; var mime: String? = null; var hasAudio = false; var audioBps = 0L
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("video/") && mime == null) {
                    mime = m
                    w = f.getIntOr(MediaFormat.KEY_WIDTH)
                    h = f.getIntOr(MediaFormat.KEY_HEIGHT)
                    fps = f.getNumberOr(MediaFormat.KEY_FRAME_RATE)
                } else if (m.startsWith("audio/")) {
                    hasAudio = true
                    if (f.containsKey(MediaFormat.KEY_BIT_RATE)) audioBps = f.getIntOr(MediaFormat.KEY_BIT_RATE).toLong()
                }
            }
        } catch (e: Exception) {
            return VideoInfo(uri.toString(), name, relDir, size, ok = false, error = "Can't read this file (${e.message ?: "unsupported format"})")
        } finally { ex.release() }
        if (mime == null) return VideoInfo(uri.toString(), name, relDir, size, ok = false, error = "No video track found")

        var dur = 0L; var rot = 0; var br = 0L; var hdr = false
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            if (w == 0) w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            if (h == 0) h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (fps <= 0f) {
                val frames = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0L
                if (frames > 0 && dur > 0) fps = frames * 1000f / dur
            }
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val tr = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toIntOrNull() ?: 0
                hdr = tr == 6 || tr == 7
            }
        } catch (_: Exception) {
        } finally { try { r.release() } catch (_: Exception) {} }
        if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
        if (fps <= 0f || fps > 240f) fps = 30f
        if (br <= 0 && dur > 0) br = size * 8000 / dur
        return VideoInfo(uri.toString(), name, relDir, size, dur, w, h, fps, mime, br, hasAudio, audioBps, hdr, ok = w > 0 && h > 0,
            error = if (w > 0 && h > 0) null else "Can't read the video size")
    }

    private val scores = java.util.concurrent.ConcurrentHashMap<String, Float>()
    fun cachedScore(uri: String): Float? = scores[uri]

    /**
     * Quick content check (a few seconds): compares frames one second apart at 8 points in the video.
     * Returns 0 (still slides) .. 1 (lots of motion and detail).
     */
    fun analyze(ctx: Context, uri: String, durMs: Long): Float {
        scores[uri]?.let { return it }
        val r = MediaMetadataRetriever()
        var motionSum = 0.0; var detailSum = 0.0; var n = 0
        try {
            r.setDataSource(ctx, Uri.parse(uri))
            val d = if (durMs > 0) durMs else 60_000L
            for (i in 0 until 8) {
                val t = (d * (i + 0.5) / 8).toLong().coerceAtMost(maxOf(0L, d - 1500))
                val a = r.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 128, 128) ?: continue
                val b = r.getScaledFrameAtTime((t + 1000) * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 128, 128) ?: continue
                val ga = gray(a); val gb = gray(b)
                if (ga.size != gb.size || ga.isEmpty()) continue
                var diff = 0.0
                for (k in ga.indices) diff += kotlin.math.abs(ga[k] - gb[k])
                motionSum += diff / ga.size / 255.0
                var grad = 0.0; val w = a.width
                for (k in 1 until ga.size) if (k % w != 0) grad += kotlin.math.abs(ga[k] - ga[k - 1])
                detailSum += grad / ga.size / 255.0
                n++
            }
        } catch (_: Exception) {
        } finally { try { r.release() } catch (_: Exception) {} }
        val score = if (n == 0) 0.35f else {
            val motion = (motionSum / n / 0.06).coerceIn(0.0, 1.0)
            val detail = (detailSum / n / 0.15).coerceIn(0.0, 1.0)
            (0.7 * motion + 0.3 * detail).toFloat()
        }
        scores[uri] = score
        return score
    }

    private fun gray(b: Bitmap): IntArray {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        for (i in px.indices) { val c = px[i]; px[i] = (((c shr 16) and 255) * 3 + ((c shr 8) and 255) * 6 + (c and 255)) / 10 }
        return px
    }

    private val thumbs = LruCache<String, Bitmap>(120)
    fun thumbnail(ctx: Context, uri: String): Bitmap? {
        thumbs.get(uri)?.let { return it }
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, Uri.parse(uri))
            val b = r.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160)
            if (b != null) thumbs.put(uri, b)
            b
        } catch (_: Exception) { null } finally { try { r.release() } catch (_: Exception) {} }
    }
}

private fun MediaFormat.getIntOr(key: String): Int = try { if (containsKey(key)) getInteger(key) else 0 } catch (_: Exception) { 0 }
private fun MediaFormat.getNumberOr(key: String): Float {
    if (!containsKey(key)) return 0f
    return try { getInteger(key).toFloat() } catch (_: Exception) { try { getFloat(key) } catch (_: Exception) { 0f } }
}
