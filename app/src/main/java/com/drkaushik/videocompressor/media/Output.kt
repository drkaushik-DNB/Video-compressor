package com.drkaushik.videocompressor.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.drkaushik.videocompressor.data.AppPrefs
import java.io.File

data class Saved(val uri: Uri, val name: String, val size: Long)

object Output {
    const val FOLDER = "VideoCompressor"

    /** Checks the finished file really is a playable video before it's treated as done. */
    fun validate(f: File, expectMs: Long): String? {
        if (!f.exists() || f.length() < 1024) return "Output file is empty"
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.absolutePath)
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val hasVideo = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            when {
                !hasVideo -> "Output has no video track"
                expectMs > 0 && d < expectMs * 0.9 - 1500 -> "Output is shorter than the original (${d / 1000}s of ${expectMs / 1000}s)"
                else -> null
            }
        } catch (e: Exception) { "Output can't be read: ${e.message}" } finally { try { r.release() } catch (_: Exception) {} }
    }

    fun outName(original: String, suffix: String): String {
        val base = original.substringBeforeLast('.', original).replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return "$base$suffix.mp4"
    }

    private fun cleanRel(rel: String) = rel.split('/').filter { it.isNotBlank() && it != "." && it != ".." }
        .joinToString("/") { it.replace(Regex("[\\\\:*?\"<>|]"), "_") }

    fun save(ctx: Context, tmp: File, originalName: String, relDir: String, prefs: AppPrefs, subOverride: String? = null): Saved {
        val name = outName(originalName, prefs.suffix)
        val rel = subOverride ?: if (prefs.preserveStructure) cleanRel(relDir) else ""
        return if (prefs.outTree == null) saveMediaStore(ctx, tmp, name, rel, prefs.overwrite == "replace")
        else saveTree(ctx, tmp, name, rel, Uri.parse(prefs.outTree), prefs.overwrite == "replace")
    }

    private fun saveMediaStore(ctx: Context, tmp: File, name: String, rel: String, replace: Boolean): Saved {
        val cr = ctx.contentResolver
        val coll = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val path = Environment.DIRECTORY_MOVIES + "/" + FOLDER + "/" + (if (rel.isEmpty()) "" else "$rel/")
        if (replace) {
            try {
                cr.query(coll, arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?", arrayOf(name, path), null)?.use { c ->
                    while (c.moveToNext()) try { cr.delete(android.content.ContentUris.withAppendedId(coll, c.getLong(0)), null, null) } catch (_: Exception) {}
                }
            } catch (_: Exception) {}
        }
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = cr.insert(coll, cv) ?: throw IllegalStateException("Could not create the output file")
        try {
            cr.openOutputStream(uri)?.use { o -> tmp.inputStream().use { it.copyTo(o, 1 shl 20) } } ?: throw IllegalStateException("Could not write the output file")
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            try { cr.delete(uri, null, null) } catch (_: Exception) {}
            throw e
        }
        var finalName = name
        try { cr.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) finalName = c.getString(0) ?: name } } catch (_: Exception) {}
        return Saved(uri, finalName, tmp.length())
    }

    private fun saveTree(ctx: Context, tmp: File, name: String, rel: String, tree: Uri, replace: Boolean): Saved {
        var dir = DocumentFile.fromTreeUri(ctx, tree) ?: throw IllegalStateException("Output folder is not available – choose it again in Settings")
        if (!dir.canWrite()) throw IllegalStateException("Can't write to the output folder – choose it again in Settings")
        for (part in rel.split('/').filter { it.isNotBlank() }) {
            dir = dir.findFile(part)?.takeIf { it.isDirectory } ?: dir.createDirectory(part) ?: throw IllegalStateException("Could not create folder $part")
        }
        var finalName = name
        val existing = dir.findFile(name)
        if (existing != null) {
            if (replace) existing.delete()
            else {
                val base = name.removeSuffix(".mp4"); var n = 1
                while (dir.findFile("$base ($n).mp4") != null) n++
                finalName = "$base ($n).mp4"
            }
        }
        val doc = dir.createFile("video/mp4", finalName) ?: throw IllegalStateException("Could not create the output file")
        try {
            ctx.contentResolver.openOutputStream(doc.uri)?.use { o -> tmp.inputStream().use { it.copyTo(o, 1 shl 20) } } ?: throw IllegalStateException("Could not write the output file")
        } catch (e: Exception) { doc.delete(); throw e }
        return Saved(doc.uri, doc.name ?: finalName, tmp.length())
    }

    fun delete(ctx: Context, uri: Uri): Boolean = try {
        if (DocumentsContract.isDocumentUri(ctx, uri) && uri.authority != "media") DocumentsContract.deleteDocument(ctx.contentResolver, uri)
        else ctx.contentResolver.delete(uri, null, null) > 0
    } catch (_: Exception) { false }

    fun locationLabel(prefs: AppPrefs) = prefs.outTreeName ?: "Movies/$FOLDER"
}
