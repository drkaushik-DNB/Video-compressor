package com.drkaushik.videocompressor.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drkaushik.videocompressor.data.CompressionSettings
import com.drkaushik.videocompressor.data.Status
import com.drkaushik.videocompressor.media.Codecs
import com.drkaushik.videocompressor.media.Planner
import com.drkaushik.videocompressor.media.VideoInfo
import com.drkaushik.videocompressor.service.Engine
import com.drkaushik.videocompressor.service.fmtSize
import com.drkaushik.videocompressor.service.fmtTime
import kotlin.math.roundToInt

@Composable
fun HomeScreen(vm: AppViewModel) {
    val videos by vm.videos.collectAsState()
    val unchecked by vm.unchecked.collectAsState()
    val s by vm.settings.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val running by Engine.running.collectAsState()
    val jobs by vm.jobs.collectAsState()
    val sel = videos.filter { it.ok && it.uri !in unchecked }
    val scores by vm.scores.collectAsState()
    androidx.compose.runtime.LaunchedEffect(s.rateControl, sel.size) { vm.analyzeIfNeeded() }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { vm.addUris(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addUris(it) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) vm.addTree(it) }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.start() }
    val pickGallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
    val pickFiles = { files.launch(arrayOf("video/*")) }
    val pickFolder = { folder.launch(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.screen = Screen.HISTORY }) { Icon(Icons.Outlined.History, "History") }
            Text("Video Compressor", Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            IconButton(onClick = { vm.screen = Screen.QUEUE }) {
                Box { Icon(Icons.Outlined.PlaylistPlay, "Queue", tint = if (running) Blue else Color.Unspecified) }
            }
            IconButton(onClick = { vm.screen = Screen.SETTINGS }) { Icon(Icons.Outlined.Settings, "Settings") }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            vm.scanning?.let { BigCard(Modifier.padding(bottom = 12.dp)) { Text(it) } }
            if (videos.isEmpty()) {
                Dashboard(vm, jobs, running, prefs.showSaved)
                Spacer(Modifier.height(16.dp))
                PickButton(Icons.Outlined.PhotoLibrary, "Select videos from gallery", pickGallery)
                PickButton(Icons.Outlined.VideoFile, "Select video files", pickFiles)
                PickButton(Icons.Outlined.Folder, "Select a whole folder", pickFolder)
                Text(
                    (if (prefs.includeSubfolders) "Folders include subfolders. " else "") +
                        "Originals are never changed. Output: ${com.drkaushik.videocompressor.media.Output.locationLabel(prefs)}",
                    color = Mute, fontSize = 13.sp, modifier = Modifier.padding(8.dp)
                )
            } else {
                EstimateCard(videos, sel, s, prefs.showBitrate, scores, prefs.concurrency)
                if (vm.analyzing) Text("Checking video content for Smart size…", fontSize = 13.sp, color = Blue, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { vm.screen = Screen.SELECTION }) {
                        Text("${sel.size} of ${videos.size} videos selected · view list")
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = pickFiles) { Icon(Icons.Outlined.Add, "Add videos") }
                    TextButton(onClick = { vm.clearSelection() }) { Text("Clear") }
                }
                PillTabs(listOf(Icons.Outlined.BookmarkBorder to "Presets", Icons.Outlined.Movie to "Video", Icons.Outlined.MusicNote to "Audio"), vm.tab) { vm.tab = it }
                when (vm.tab) {
                    0 -> PresetsTab(vm, s, sel)
                    1 -> VideoTab(vm, s, sel)
                    else -> AudioTab(vm, s, sel)
                }
                vm.testing?.let { Text(it, Modifier.padding(top = 14.dp), color = Blue) }
                vm.test?.let { t ->
                    BigCard(Modifier.padding(top = 14.dp)) {
                        Text(t.text, color = if (t.ok) Color.Unspecified else Red)
                        Row {
                            if (t.uri != null) TextButton(onClick = { playUri(vm, t.uri) }) { Text("Play test clip") }
                            if (t.uri != null && t.source != null) TextButton(onClick = { vm.openCompare(CompareItem(t.source, t.uri, t.clipMs, "Test clip"), Screen.HOME) }) { Text("Compare") }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }

        if (sel.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { vm.runTest() }, enabled = vm.testing == null, modifier = Modifier.height(64.dp), shape = RoundedCornerShape(50)) {
                    Icon(Icons.Outlined.Science, null); Spacer(Modifier.width(6.dp)); Text("Test 10 s")
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = { if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.start() },
                    modifier = Modifier.weight(1f).height(64.dp), shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = Blue)
                ) { Text(if (sel.size == 1) "Start Compression" else "Compress ${sel.size} videos", fontSize = 19.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun PickButton(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).height(62.dp), shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
        Icon(icon, null); Spacer(Modifier.width(10.dp)); Text(text, fontSize = 17.sp)
    }
}

@Composable
private fun Dashboard(vm: AppViewModel, jobs: List<com.drkaushik.videocompressor.data.JobEntity>, running: Boolean, showSaved: Boolean) {
    val done = jobs.filter { it.status == Status.DONE }
    val failed = jobs.count { it.status == Status.FAILED }
    val pending = jobs.count { it.status == Status.PENDING || it.status == Status.RUNNING || it.status == Status.HELD }
    val orig = done.sumOf { it.size }; val out = done.sumOf { it.outSize }
    BigCard {
        Row {
            Stat("Completed", "${done.size}", Modifier.weight(1f))
            Stat("Failed", "$failed", Modifier.weight(1f))
            Stat("Waiting", "$pending", Modifier.weight(1f))
        }
        if (showSaved && done.isNotEmpty()) {
            Spacer(Modifier.height(14.dp)); Divider(); Spacer(Modifier.height(14.dp))
            Row {
                Stat("Original", fmtSize(orig), Modifier.weight(1f))
                Stat("Compressed", fmtSize(out), Modifier.weight(1f))
                Stat("Saved", fmtSize((orig - out).coerceAtLeast(0)), Modifier.weight(1f), Blue)
            }
        }
    }
    val note by Engine.note.collectAsState()
    if (pending > 0) {
        BigCard(Modifier.padding(top = 12.dp)) {
            Text(if (running) "Compressing… $pending videos left" else "$pending videos are waiting in the queue", fontWeight = FontWeight.SemiBold)
            note?.let { Text(it, color = Mute, fontSize = 14.sp) }
            Row {
                if (!running) TextButton(onClick = { vm.resume() }) { Text("Resume") }
                TextButton(onClick = { vm.screen = Screen.QUEUE }) { Text("Open queue") }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, color: Color = Color.Unspecified) {
    Column(modifier) {
        Text(label, color = Mute, fontSize = 13.sp)
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun EstimateCard(all: List<VideoInfo>, sel: List<VideoInfo>, s: CompressionSettings, showBitrate: Boolean, scores: Map<String, Float>, concurrency: Int) {
    val plans = sel.map { Planner.plan(it, s, scores[it.uri]) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val (_, learned) = com.drkaushik.videocompressor.media.SpeedModel.rate(ctx, s)
    val secs = sel.indices.sumOf { com.drkaushik.videocompressor.media.SpeedModel.seconds(ctx, sel[it], plans[it], s) } / (1 + 0.6 * (concurrency - 1))
    val totalDur = sel.sumOf { it.durMs } / 1000.0
    val orig = sel.sumOf { it.size }
    val est = plans.sumOf { it.estBytes }
    val pct = if (orig > 0) ((1 - est.toDouble() / orig) * 100).roundToInt() else 0
    val one = sel.singleOrNull(); val p1 = plans.singleOrNull()
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp), color = Color(0xFFF3F4FF), shadowElevation = 2.dp) {
        Column {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Original", fontSize = 15.sp, color = Color(0xFF3A3F55), fontWeight = FontWeight.Medium)
                Text(fmtSize(orig), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (one != null) "${one.w}x${one.h} • ${one.fps.roundToInt()}fps" + (if (showBitrate) " • ${one.bitrate / 1000} kbps" else "")
                    else "${sel.size} videos • ${fmtTime(sel.sumOf { it.durMs } / 1000)}",
                    fontSize = 14.sp, color = Mute
                )
            }
            Box(Modifier.padding(horizontal = 10.dp).width(1.dp).height(64.dp).background(Line))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("Estimated", fontSize = 15.sp, color = Blue, fontWeight = FontWeight.SemiBold)
                Text(fmtSize(est), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Blue)
                Text(
                    if (p1 != null) "${p1.w}x${p1.h} • ${p1.fps.roundToInt()}fps" + (if (showBitrate) " • ${p1.videoBps / 1000} kbps" else "") else "estimate",
                    fontSize = 14.sp, color = Blue
                )
                Text(if (pct >= 0) "-$pct%" else "+${-pct}%", fontSize = 15.sp, color = Blue, fontWeight = FontWeight.Bold)
            }
        }
        Box(Modifier.padding(horizontal = 24.dp).fillMaxWidth().height(1.dp).background(Line))
        Row(Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Estimated time", fontSize = 15.sp, color = Color(0xFF3A3F55), fontWeight = FontWeight.Medium)
                Text(if (learned) "from your phone's speed" else "first guess – improves after a video", fontSize = 12.sp, color = Mute)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("≈ " + fmtDurWords(secs.toLong()), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Blue)
                if (secs > 1 && totalDur > 0) Text("%.1f× real time".format(totalDur / secs), fontSize = 13.sp, color = Blue)
            }
        }
        }
    }
    if (sel.any { it.hdr } && s.hdr == "keep") Text("Some videos are HDR. If they look washed out elsewhere, choose “Convert to SDR” in the Video tab.", fontSize = 13.sp, color = Mute, modifier = Modifier.padding(top = 6.dp))
    if (all.any { !it.ok }) Text("${all.count { !it.ok }} files can't be read and will be skipped.", fontSize = 13.sp, color = Red, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun PresetsTab(vm: AppViewModel, s: CompressionSettings, sel: List<VideoInfo>) {
    val custom by vm.presets.collectAsState()
    var saveDlg by remember { mutableStateOf(false) }
    SectionTitle("Change Video Quality")
    val res = mapOf("orig" to "Original size", "1080" to "1080p", "720" to "720p", "480" to "480p")
    CompressionSettings.builtIn(Codecs.has("hevc")).forEach { p ->
        val desc = (if (p.rateControl == "size") "${p.targetPercent}% of original size • " else if (p.rateControl == "smart") "Auto size by content • " else "") + "${res[p.res] ?: p.res} • ${if (p.codec == "hevc") "H.265" else "H.264"}" + (if (p.encoder == "hw") " hardware" else "") + " • AAC ${p.audioKbps}k" + (if (p.channels == 1) " mono" else "") + (if (p.fps > 0) " • ${p.fps}fps" else "")
        OptionCard(p.presetName, desc, s.presetName == p.presetName) { vm.applyPreset(p) }
    }
    custom.forEach { p ->
        val c = CompressionSettings.fromJson(p.json)
        OptionCard(p.name, "Your preset • ${if (c.codec == "hevc") "H.265" else if (c.codec == "av1") "AV1" else "H.264"} • ${if (c.res == "orig") "original size" else c.res + "p"}", s.presetName == p.name) {
            vm.applyPreset(c.copy(presetName = p.name))
        }
    }
    TextButton(onClick = { saveDlg = true }) { Text("Save current settings as a preset") }

    SectionTitle("Target Size Presets", trailing = if (sel.size > 1) "per video" else null)
    val one = sel.singleOrNull()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(10 to "WhatsApp status", 16 to "WhatsApp", 25 to "Email", 50 to "Forms • Drive").forEach { (mb, label) ->
            SizeTile("$mb MB", label, s.rateControl == "size" && s.targetMB == mb, enabled = one == null || mb * 1_048_576L < one.size, modifier = Modifier.weight(1f)) {
                vm.edit { it.copy(rateControl = "size", targetMB = mb) }
            }
        }
    }
    if (saveDlg) NameDialog("Save preset", "Preset name", "", onDismiss = { saveDlg = false }) { vm.savePreset(it); saveDlg = false }
}

@Composable
private fun VideoTab(vm: AppViewModel, s: CompressionSettings, sel: List<VideoInfo>) {
    val one = sel.singleOrNull()
    val shortMax = sel.maxOfOrNull { it.shortSide } ?: 0
    SectionTitle("Advanced Options")
    ChipRow {
        Chip("Quality", s.rateControl == "quality") { vm.edit { it.copy(rateControl = "quality") } }
        Chip("Target size", s.rateControl == "size") { vm.edit { it.copy(rateControl = "size", targetMB = 0) } }
        Chip("Bitrate", s.rateControl == "bitrate") { vm.edit { it.copy(rateControl = "bitrate") } }
        Chip("Smart (auto)", s.rateControl == "smart") { vm.edit { it.copy(rateControl = "smart") } }
    }
    when (s.rateControl) {
        "size" -> {
            if (one != null) {
                val maxMB = (one.size / 1_048_576.0).coerceAtLeast(1.0)
                val cur = if (s.targetMB > 0) s.targetMB.toDouble() else maxMB * s.targetPercent / 100
                SectionTitle("Target Size", trailing = "%.1f MB · %d%%".format(cur, (cur / maxMB * 100).roundToInt()))
                Slider(value = (cur / maxMB).toFloat().coerceIn(0.03f, 1f), onValueChange = { f -> vm.edit { it.copy(targetMB = 0, targetPercent = (f * 100).roundToInt().coerceIn(3, 100)) } }, valueRange = 0.03f..1f)
            } else {
                SectionTitle("Target Size", trailing = if (s.targetMB > 0) "${s.targetMB} MB each" else "${s.targetPercent}% of original")
                Slider(value = s.targetPercent.toFloat(), onValueChange = { f -> vm.edit { it.copy(targetMB = 0, targetPercent = f.roundToInt()) } }, valueRange = 3f..100f)
            }
            Row { Text("Less Space", Modifier.weight(1f), color = Mute); Text("Balanced", Modifier.weight(1f), color = Mute, textAlign = TextAlign.Center); Text("Higher Quality", Modifier.weight(1f), color = Mute, textAlign = TextAlign.End) }
            SwitchRow("Keep text readable", "Never below a minimum quality – already-small videos may come out bigger than the %", s.readable) { v -> vm.edit { it.copy(readable = v) } }
        }
        "bitrate" -> {
            SectionTitle("Video bitrate", trailing = if (s.customKbps >= 1000) "%.1f Mbps".format(s.customKbps / 1000.0) else "${s.customKbps} kbps")
            Slider(value = kotlin.math.ln(s.customKbps.toFloat()), onValueChange = { f -> vm.edit { it.copy(customKbps = (kotlin.math.exp(f.toDouble()) / 50).roundToInt() * 50) } },
                valueRange = kotlin.math.ln(300f)..kotlin.math.ln(60000f))
        }
        "smart" -> {
            Text("Smart checks each video for a few seconds and picks the size itself: still slides get a small file, busy videos get more data. Works like the PC's constant-quality mode, as closely as this phone's encoder allows.",
                fontSize = 14.sp, color = Mute, modifier = Modifier.padding(top = 12.dp))
        }
        else -> {
            SectionTitle("Quality", trailing = "${s.quality}")
            Slider(value = s.quality.toFloat(), onValueChange = { f -> vm.edit { it.copy(quality = f.roundToInt()) } }, valueRange = 0f..100f)
            Row { Text("Less Space", Modifier.weight(1f), color = Mute); Text("Balanced", Modifier.weight(1f), color = Mute, textAlign = TextAlign.Center); Text("Higher Quality", Modifier.weight(1f), color = Mute, textAlign = TextAlign.End) }
        }
    }

    SectionTitle("Encoding")
    ChipRow {
        Chip("H.264 (Compat)", s.codec == "avc") { vm.edit { it.copy(codec = "avc") } }
        if (Codecs.has("hevc")) Chip("H.265 (Efficient)", s.codec == "hevc") { vm.edit { it.copy(codec = "hevc") } }
        if (Codecs.has("av1")) Chip("AV1 (Smallest)", s.codec == "av1") { vm.edit { it.copy(codec = "av1") } }
    }
    SectionTitle("Encoder")
    ChipRow {
        Chip("Auto", s.encoder == "auto") { vm.edit { it.copy(encoder = "auto") } }
        if (Codecs.hasHw(s.codec)) Chip("Hardware (fast)", s.encoder == "hw") { vm.edit { it.copy(encoder = "hw") } }
        if (Codecs.hasSw(s.codec)) Chip("Software", s.encoder == "sw") { vm.edit { it.copy(encoder = "sw") } }
    }
    val modes = Codecs.modesFor(s.codec, s.encoder)
    if (modes.size > 1) {
        SectionTitle("Bitrate mode")
        ChipRow {
            Chip("VBR (variable)", s.bitrateMode == "vbr") { vm.edit { it.copy(bitrateMode = "vbr") } }
            Chip("CBR (constant)", s.bitrateMode == "cbr") { vm.edit { it.copy(bitrateMode = "cbr") } }
        }
    }

    SectionTitle("Resolution")
    val dis = { t: Int -> s.noUpscale && shortMax in 1..t }
    ChipRow {
        Chip(if (one != null) "Original • ${one.shortSide}p" else "Original", s.res == "orig") { vm.edit { it.copy(res = "orig") } }
        listOf(2160 to "4K", 1440 to "2K", 1080 to "1080p").forEach { (v, l) ->
            if (shortMax == 0 || shortMax > v || !s.noUpscale) Chip(l, s.res == "$v", !dis(v)) { vm.edit { it.copy(res = "$v") } }
        }
        Chip("¾", s.res == "3q") { vm.edit { it.copy(res = "3q") } }
        listOf(720 to "720p", 540 to "540p", 480 to "480p").forEach { (v, l) -> Chip(l, s.res == "$v", !dis(v)) { vm.edit { it.copy(res = "$v") } } }
        Chip("Custom", s.res == "custom") { vm.edit { it.copy(res = "custom") } }
    }
    if (s.res == "custom") {
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            NumberField("Width", s.customW, Modifier.weight(1f)) { v -> vm.edit { it.copy(customW = v) } }
            Text("  ×  ")
            NumberField("Height", s.customH, Modifier.weight(1f)) { v -> vm.edit { it.copy(customH = v) } }
        }
        SwitchRow("Keep aspect ratio", "Fit inside the box without stretching", s.keepAspect) { b -> vm.edit { it.copy(keepAspect = b) } }
    }
    SwitchRow("Prevent upscaling", "Never make a video bigger than the original", s.noUpscale) { b -> vm.edit { it.copy(noUpscale = b) } }

    SectionTitle("Framerate")
    val srcFps = sel.maxOfOrNull { it.fps } ?: 60f
    ChipRow {
        Chip(if (one != null) "Original • ${one.fps.roundToInt()}" else "Original", s.fps == 0) { vm.edit { it.copy(fps = 0) } }
        listOf(60, 30, 24, 15).forEach { f -> Chip("${f}fps", s.fps == f, srcFps > f + 0.5f) { vm.edit { it.copy(fps = f) } } }
    }
    SectionTitle("Keyframe interval")
    ChipRow { listOf(0 to "Auto", 1 to "1 s", 2 to "2 s", 5 to "5 s", 10 to "10 s").forEach { (v, l) -> Chip(l, s.keyframeSec == v) { vm.edit { it.copy(keyframeSec = v) } } } }
    SectionTitle("HDR videos")
    ChipRow {
        Chip("Keep HDR", s.hdr == "keep") { vm.edit { it.copy(hdr = "keep") } }
        Chip("Convert to SDR", s.hdr == "sdr") { vm.edit { it.copy(hdr = "sdr") } }
    }
}

@Composable
private fun AudioTab(vm: AppViewModel, s: CompressionSettings, sel: List<VideoInfo>) {
    SectionTitle("Audio Options")
    SwitchRow("Remove Audio", null, s.removeAudio) { b -> vm.edit { it.copy(removeAudio = b) } }
    if (s.removeAudio) return
    val one = sel.singleOrNull()
    SectionTitle("Audio Bitrate")
    ChipRow {
        Chip(if (one != null && one.audioBps > 0) "Original • ${one.audioBps / 1000}k" else "Original", s.audioKbps == 0) { vm.edit { it.copy(audioKbps = 0) } }
        listOf(320, 256, 192, 160, 128, 96, 64).forEach { k -> Chip("${k}k", s.audioKbps == k) { vm.edit { it.copy(audioKbps = k) } } }
    }
    SectionTitle("Sample rate")
    ChipRow { listOf(0 to "Original", 44100 to "44.1 kHz", 48000 to "48 kHz").forEach { (v, l) -> Chip(l, s.sampleRate == v) { vm.edit { it.copy(sampleRate = v) } } } }
    SectionTitle("Channels")
    ChipRow { listOf(0 to "Original", 2 to "Stereo", 1 to "Mono").forEach { (v, l) -> Chip(l, s.channels == v) { vm.edit { it.copy(channels = v) } } } }
    SectionTitle("Volume", trailing = "${s.volume}%")
    Slider(value = s.volume.toFloat(), onValueChange = { f -> vm.edit { it.copy(volume = (f / 5).roundToInt() * 5) } }, valueRange = 0f..200f)
    if (s.audioKbps == 0 && (s.volume != 100 || s.sampleRate != 0 || s.channels != 0))
        Text("Changing volume, sample rate or channels re-encodes the audio as AAC.", fontSize = 13.sp, color = Mute)
}

@Composable
fun NumberField(label: String, value: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(text, { t -> text = t.filter { it.isDigit() }.take(5); text.toIntOrNull()?.let { if (it in 16..8192) onChange(it) } },
        modifier = modifier, label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

@Composable
fun NameDialog(title: String, label: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(40) }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onOk(name.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}


fun fmtDurWords(s: Long): String = when {
    s >= 3600 -> "${s / 3600} h ${s / 60 % 60} min"
    s >= 60 -> "${s / 60} min"
    else -> "${maxOf(s, 1)} s"
}
