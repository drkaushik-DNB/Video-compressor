package com.drkaushik.videocompressor.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.drkaushik.videocompressor.App
import com.drkaushik.videocompressor.data.AppPrefs
import com.drkaushik.videocompressor.data.CompressionSettings
import com.drkaushik.videocompressor.data.JobEntity
import com.drkaushik.videocompressor.data.PresetEntity
import com.drkaushik.videocompressor.data.Status
import com.drkaushik.videocompressor.data.Store
import com.drkaushik.videocompressor.media.Codecs
import com.drkaushik.videocompressor.media.ExportOutcome
import com.drkaushik.videocompressor.media.Exporter
import com.drkaushik.videocompressor.media.FoundFile
import com.drkaushik.videocompressor.media.Output
import com.drkaushik.videocompressor.media.Planner
import com.drkaushik.videocompressor.media.Probe
import com.drkaushik.videocompressor.media.VideoInfo
import com.drkaushik.videocompressor.service.Engine
import com.drkaushik.videocompressor.service.ProcessingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Screen { HOME, SELECTION, QUEUE, HISTORY, SETTINGS, DEVICE, COMPARE }

data class CompareItem(val original: Uri, val compressed: Uri, val durMs: Long, val title: String)

data class TestResult(val ok: Boolean, val text: String, val uri: Uri? = null, val source: Uri? = null, val clipMs: Long = 0)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val db = App.instance.db

    var screen by mutableStateOf(Screen.HOME)
    val videos = MutableStateFlow<List<VideoInfo>>(emptyList())
    val unchecked = MutableStateFlow<Set<String>>(emptySet())
    var scanning by mutableStateOf<String?>(null)
    val settings = MutableStateFlow(Store.settings(app))
    val prefs = MutableStateFlow(Store.prefs(app))
    var tab by mutableStateOf(0)
    var testing by mutableStateOf<String?>(null)
    var test by mutableStateOf<TestResult?>(null)
    var message by mutableStateOf<String?>(null)
    var compare by mutableStateOf<CompareItem?>(null)
    var analyzing by mutableStateOf(false)
    val scores = MutableStateFlow<Map<String, Float>>(emptyMap())

    fun openCompare(c: CompareItem, from: Screen) { compare = c; compareBack = from; screen = Screen.COMPARE }
    var compareBack = Screen.HOME

    /** Runs the quick content check for selected videos when Smart mode is on (for the size estimate). */
    fun analyzeIfNeeded() {
        if (settings.value.rateControl != "smart" || analyzing) return
        val todo = selected().filter { it.uri !in scores.value }
        if (todo.isEmpty()) return
        analyzing = true
        viewModelScope.launch {
            for (v in todo) {
                val sc = withContext(Dispatchers.IO) { Probe.analyze(ctx, v.uri, v.durMs) }
                scores.value = scores.value + (v.uri to sc)
            }
            analyzing = false
        }
    }

    val jobs: StateFlow<List<JobEntity>> = db.jobs().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val presets: StateFlow<List<PresetEntity>> = db.presets().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            if (!Engine.running.value) db.jobs().resetRunning()
            // the default codec needs an H.265 encoder; fall back to H.264 on phones without one
            val s = settings.value
            if (!Codecs.has(s.codec)) setSettings(s.copy(codec = "avc"))
        }
    }

    fun selected(): List<VideoInfo> = videos.value.filter { it.ok && it.uri !in unchecked.value }

    fun setSettings(s: CompressionSettings) { settings.value = s; Store.saveSettings(ctx, s) }
    fun edit(f: (CompressionSettings) -> CompressionSettings) = setSettings(f(settings.value).copy(presetName = "Custom"))
    fun setPrefs(p: AppPrefs) { prefs.value = p; Store.savePrefs(ctx, p) }

    fun applyPreset(s: CompressionSettings) {
        var p = s
        if (!Codecs.has(p.codec)) p = p.copy(codec = "avc")
        if (p.encoder == "hw" && !Codecs.hasHw(p.codec)) p = p.copy(encoder = "auto")
        setSettings(p)
    }

    // ---------- choosing videos ----------
    private fun persist(uri: Uri, write: Boolean = false) {
        try {
            val f = Intent.FLAG_GRANT_READ_URI_PERMISSION or (if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
            ctx.contentResolver.takePersistableUriPermission(uri, f)
        } catch (_: Exception) {}
    }

    fun addUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach { persist(it) }
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) { uris.map { u -> val (n, s) = Probe.nameAndSize(ctx, u); FoundFile(u, n, "", s) } }
            addFound(found)
        }
    }

    fun addTree(tree: Uri) {
        persist(tree)
        val p = prefs.value
        viewModelScope.launch {
            scanning = "Scanning folder…"
            val found = withContext(Dispatchers.IO) {
                Probe.scanTree(ctx, tree, p.includeSubfolders, p.includeHidden) { n -> scanning = "Scanning folder… $n videos found" }
            }
            if (found.isEmpty()) { scanning = null; message = "No videos found in that folder"; return@launch }
            addFound(found)
        }
    }

    private suspend fun addFound(all: List<FoundFile>) {
        val p = prefs.value
        val have = videos.value.map { it.uri }.toSet()
        val seen = videos.value.map { it.name + "|" + it.size }.toMutableSet()
        var skipped = 0
        val list = all.filter { f ->
            val keep = f.uri.toString() !in have &&
                !(p.skipCompressed && p.suffix.isNotBlank() && f.name.substringBeforeLast('.').endsWith(p.suffix)) &&
                !(p.minMB > 0 && f.size in 1 until p.minMB * 1_048_576L) &&
                !(p.maxMB > 0 && f.size > p.maxMB * 1_048_576L) &&
                !(p.skipDuplicates && !seen.add(f.name + "|" + f.size))
            if (!keep) skipped++
            keep
        }
        val out = ArrayList<VideoInfo>()
        list.forEachIndexed { i, f ->
            scanning = "Reading video details ${i + 1} of ${list.size}…"
            out += withContext(Dispatchers.IO) { Probe.probe(ctx, f.uri, f.name, f.relDir, f.size) }
            if (out.size % 10 == 0 || i == list.lastIndex) videos.value = videos.value + out.toList().also { out.clear() }
        }
        videos.value = videos.value + out
        scanning = null
        val bad = videos.value.count { !it.ok }
        message = buildString {
            append("${list.size} videos added")
            if (skipped > 0) append(" · $skipped skipped by your filters")
            if (bad > 0) append(" · $bad can't be read")
        }
    }

    fun toggle(uri: String) { unchecked.value = if (uri in unchecked.value) unchecked.value - uri else unchecked.value + uri }
    fun selectAll(on: Boolean) { unchecked.value = if (on) emptySet() else videos.value.map { it.uri }.toSet() }
    fun remove(uri: String) { videos.value = videos.value.filter { it.uri != uri } }
    fun clearSelection() { videos.value = emptyList(); unchecked.value = emptySet(); test = null }
    fun sortBy(key: String) {
        videos.value = when (key) {
            "name" -> videos.value.sortedBy { it.relDir + "/" + it.name.lowercase() }
            "big" -> videos.value.sortedByDescending { it.size }
            "small" -> videos.value.sortedBy { it.size }
            "long" -> videos.value.sortedByDescending { it.durMs }
            else -> videos.value
        }
    }

    // ---------- queue ----------
    fun start() {
        val list = selected()
        if (list.isEmpty()) { message = "Choose at least one video"; return }
        val s = settings.value
        val batch = System.currentTimeMillis()
        viewModelScope.launch {
            db.jobs().insertAll(list.mapIndexed { i, v ->
                JobEntity(batchId = batch, position = i, uri = v.uri, name = v.name, relDir = v.relDir, size = v.size, durMs = v.durMs,
                    w = v.w, h = v.h, fps = v.fps, settingsJson = s.toJson(), presetName = s.presetName)
            })
            Engine.note.value = null
            ProcessingService.send(ctx, ProcessingService.START)
            clearSelection()
            screen = Screen.QUEUE
        }
    }

    fun resume() { Engine.note.value = null; ProcessingService.send(ctx, ProcessingService.START) }
    fun pause() = ProcessingService.send(ctx, ProcessingService.PAUSE)
    fun skip(id: Long) = ProcessingService.send(ctx, ProcessingService.SKIP, id)
    /** Hold a video: a running one is stopped (restarts later), a waiting one is set aside. */
    fun hold(j: JobEntity) {
        if (j.status == Status.RUNNING) ProcessingService.send(ctx, ProcessingService.HOLD, j.id)
        else viewModelScope.launch { db.jobs().hold(j.id) }
    }
    /** Resume a held video: it goes back in at the end of the queue. */
    fun resumeHeld(j: JobEntity) = viewModelScope.launch { db.jobs().resumeHeld(j.id, j.batchId); if (!Engine.running.value) resume() }
    /** Move a waiting video to the front of the queue. */
    fun doNext(j: JobEntity) = viewModelScope.launch {
        if (j.status == Status.HELD) db.jobs().resumeHeld(j.id, j.batchId)
        db.jobs().doNext(j.id)
        if (!Engine.running.value) resume()
    }
    fun cancelAll() {
        if (Engine.running.value) ProcessingService.send(ctx, ProcessingService.CANCEL)
        else viewModelScope.launch { db.jobs().cancelPending(System.currentTimeMillis()) }
    }
    fun retryFailed(startNow: Boolean = true) = viewModelScope.launch { db.jobs().retryFailed(); if (startNow) resume() }
    fun retry(id: Long) = viewModelScope.launch { db.jobs().retry(id); resume() }
    fun clearHistory() = viewModelScope.launch { db.jobs().clearHistory() }
    fun deleteOutput(j: JobEntity) = viewModelScope.launch {
        val ok = j.outUri != null && withContext(Dispatchers.IO) { Output.delete(ctx, Uri.parse(j.outUri)) }
        if (ok) db.jobs().clearOutput(j.id)
        message = if (ok) "Compressed copy deleted" else "Couldn't delete – it may already be gone"
    }

    fun setOutputTree(uri: Uri?) {
        if (uri == null) { setPrefs(prefs.value.copy(outTree = null, outTreeName = null)); return }
        persist(uri, write = true)
        val name = try { DocumentsContract.getTreeDocumentId(uri).substringAfter(':').ifBlank { "Selected folder" } } catch (_: Exception) { "Selected folder" }
        setPrefs(prefs.value.copy(outTree = uri.toString(), outTreeName = name))
    }

    // ---------- presets ----------
    fun savePreset(name: String) = viewModelScope.launch {
        val s = settings.value.copy(presetName = name)
        db.presets().insert(PresetEntity(name = name, json = s.toJson()))
        setSettings(s)
        message = "Preset \"$name\" saved"
    }
    fun renamePreset(p: PresetEntity, name: String) = viewModelScope.launch {
        db.presets().update(p.copy(name = name, json = CompressionSettings.fromJson(p.json).copy(presetName = name).toJson()))
    }
    fun duplicatePreset(p: PresetEntity) = viewModelScope.launch { db.presets().insert(PresetEntity(name = p.name + " copy", json = p.json)) }
    fun deletePreset(p: PresetEntity) = viewModelScope.launch { db.presets().delete(p.id) }

    // ---------- quick test (first 10 seconds of the first video) ----------
    fun runTest() {
        val v = selected().firstOrNull() ?: return
        val s = settings.value
        viewModelScope.launch {
            testing = "Testing the first 10 seconds…"; test = null
            val clip = minOf(10_000L, if (v.durMs > 0) v.durMs else 10_000L)
            val sc = if (s.rateControl == "smart") withContext(Dispatchers.IO) { Probe.analyze(ctx, v.uri, v.durMs) } else null
            val plan = Planner.plan(v, s, sc)
            val tmp = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "work/test.mp4")
            val t0 = System.currentTimeMillis()
            val r = Exporter.exportSmart(ctx, Uri.parse(v.uri), plan, s, tmp, clipMs = clip, bFrames = prefs.value.bFrames) { p -> testing = "Testing the first 10 seconds… $p%" }
            val took = (System.currentTimeMillis() - t0) / 1000.0
            if (r is ExportOutcome.Ok) com.drkaushik.videocompressor.media.SpeedModel.learn(ctx, s, v.copy(durMs = clip), plan, System.currentTimeMillis() - t0)
            test = when (r) {
                is ExportOutcome.Ok -> {
                    val size = tmp.length()
                    val fullEst = if (clip > 0) size * v.durMs / clip else size
                    val speed = if (took > 0) clip / 1000.0 / took else 0.0
                    val etaAll = selected().sumOf { it.durMs } / 1000.0 / maxOf(speed, 0.01)
                    val saved = try {
                        withContext(Dispatchers.IO) { Output.save(ctx, tmp, "TEST_" + v.name, "", prefs.value, subOverride = "Tests") }
                    } catch (e: Exception) { null } finally { tmp.delete() }
                    TestResult(true,
                        "10 s test: ${com.drkaushik.videocompressor.service.fmtSize(size)} in ${"%.1f".format(took)} s (${"%.1f".format(speed)}× real time).\n" +
                            "Full video ≈ ${com.drkaushik.videocompressor.service.fmtSize(fullEst)}. All selected ≈ ${com.drkaushik.videocompressor.service.fmtTime(etaAll.toLong())} to process.",
                        saved?.uri, Uri.parse(v.uri), clip)
                }
                is ExportOutcome.Failed -> TestResult(false, "Test failed: ${r.message}")
                is ExportOutcome.Stopped -> TestResult(false, "Test stopped")
            }
            testing = null
        }
    }
}
