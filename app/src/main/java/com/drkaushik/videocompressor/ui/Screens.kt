package com.drkaushik.videocompressor.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drkaushik.videocompressor.data.JobEntity
import com.drkaushik.videocompressor.data.Status
import com.drkaushik.videocompressor.media.Codecs
import com.drkaushik.videocompressor.media.Output
import com.drkaushik.videocompressor.media.Probe
import com.drkaushik.videocompressor.media.VideoInfo
import com.drkaushik.videocompressor.media.codecLabel
import com.drkaushik.videocompressor.service.Engine
import com.drkaushik.videocompressor.service.fmtSize
import com.drkaushik.videocompressor.service.fmtTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = CircleShape, color = Color(0xFFD3D8E6), modifier = Modifier.size(44.dp).clickable(onClick = onBack)) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        }
        Text(title, Modifier.weight(1f).padding(start = 14.dp), fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

fun playUri(vm: AppViewModel, uri: Uri) {
    val ctx = vm.getApplication<android.app.Application>()
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) { vm.message = "No video player found" }
}

fun shareUri(vm: AppViewModel, uri: Uri) {
    val ctx = vm.getApplication<android.app.Application>()
    val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
fun Thumb(uri: String) {
    val ctx = LocalContext.current
    val bmp by produceState<android.graphics.Bitmap?>(null, uri) { value = withContext(Dispatchers.IO) { Probe.thumbnail(ctx, uri) } }
    Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFCFD5E4))) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

fun describe(v: VideoInfo) = buildString {
    append(fmtSize(v.size))
    if (v.durMs > 0) append(" • ").append(fmtTime(v.durMs / 1000))
    if (v.w > 0) append(" • ${v.w}x${v.h}")
    append(" • ${v.fps.roundToInt()}fps • ${v.codecLabel}")
    if (v.hdr) append(" • HDR")
}

// ---------------- Selection ----------------
@Composable
fun SelectionScreen(vm: AppViewModel) {
    val videos by vm.videos.collectAsState()
    val unchecked by vm.unchecked.collectAsState()
    val cs by vm.settings.collectAsState()
    var filter by remember { mutableStateOf("all") }
    var sortMenu by remember { mutableStateOf(false) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addUris(it) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) vm.addTree(it) }
    val shown = videos.filter {
        when (filter) { "100" -> it.size > 100L shl 20; "1g" -> it.size > 1L shl 30; "bad" -> !it.ok; else -> true }
    }
    val selCount = videos.count { it.ok && it.uri !in unchecked }
    Column(Modifier.fillMaxSize()) {
        TopBar("$selCount of ${videos.size} selected", { vm.screen = Screen.HOME }) {
            Box {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.Outlined.Sort, "Sort") }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    listOf("name" to "Name", "big" to "Largest first", "small" to "Smallest first", "long" to "Longest first").forEach { (k, l) ->
                        DropdownMenuItem(text = { Text(l) }, onClick = { vm.sortBy(k); sortMenu = false })
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = 18.dp)) {
            ChipRow {
                Chip("All", filter == "all") { filter = "all" }
                Chip("Over 100 MB", filter == "100") { filter = "100" }
                Chip("Over 1 GB", filter == "1g") { filter = "1g" }
                if (videos.any { !it.ok }) Chip("Can't read", filter == "bad") { filter = "bad" }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.selectAll(true) }) { Text("Select all") }
                TextButton(onClick = { vm.selectAll(false) }) { Text("Select none") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { files.launch(arrayOf("video/*")) }) { Text("+ Files") }
                TextButton(onClick = { folder.launch(null) }) { Text("+ Folder") }
            }
            Text("Videos are processed in this order.", fontSize = 13.sp, color = Mute)
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            items(shown, key = { it.uri }) { v ->
                Row(Modifier.fillMaxWidth().clickable(enabled = v.ok) { vm.toggle(v.uri) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = v.ok && v.uri !in unchecked, onCheckedChange = { vm.toggle(v.uri) }, enabled = v.ok)
                    Thumb(v.uri)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(v.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (v.relDir.isNotEmpty()) Text(v.relDir, fontSize = 12.sp, color = Mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (v.ok) describe(v) else (v.error ?: "Can't read"), fontSize = 13.sp, color = if (v.ok) Mute else Red)
                        if (v.ok) {
                            val p = com.drkaushik.videocompressor.media.Planner.plan(v, cs, null)
                            val raised = cs.rateControl == "size" && cs.readable &&
                                p.videoBps > com.drkaushik.videocompressor.media.Planner.plan(v, cs.copy(readable = false), null).videoBps + 1000
                            val pct = if (v.size > 0) (p.estBytes * 100 / v.size).toInt() else 0
                            val kbps = if (v.durMs > 0) v.size * 8 / v.durMs else 0   // original data rate (kbit/s)
                            Text("Original ${if (kbps >= 1000) "%.1f Mbps".format(kbps / 1000.0) else "$kbps kbps"} → ~${fmtSize(p.estBytes)} ($pct%)",
                                fontSize = 13.sp, color = Mute)
                            if (raised) Text("Low-bitrate original – size raised to keep text readable", fontSize = 12.sp, color = androidx.compose.ui.graphics.Color(0xFFB26A00))
                        }
                    }
                    IconButton(onClick = { vm.remove(v.uri) }) { Icon(Icons.Outlined.Close, "Remove") }
                }
            }
        }
    }
}

// ---------------- Queue ----------------
data class BatchTime(val done: Int, val total: Int, val fraction: Float, val elapsedS: Long, val leftS: Long?, val speed: Double?)

/** Time estimate for the whole active batch: media processed so far ÷ time spent = speed, then remaining media ÷ speed. */
fun batchTime(active: List<JobEntity>, live: Map<Long, Engine.Live>, now: Long): BatchTime {
    val finished = active.filter { it.status != Status.PENDING && it.status != Status.RUNNING && it.status != Status.HELD }
    // wall-clock time spent compressing: overlapping videos (several at once) count once, pauses don't count
    val spans = ArrayList<Pair<Long, Long>>()
    finished.filter { it.startedAt > 0 && it.finishedAt > it.startedAt }.forEach { spans += it.startedAt to it.finishedAt }
    live.values.forEach { spans += (now - it.elapsedS * 1000) to now }
    spans.sortBy { it.first }
    var elapsedMs = 0L; var curS = -1L; var curE = -1L
    for ((st, en) in spans) {
        if (st > curE) { if (curE > curS) elapsedMs += curE - curS; curS = st; curE = en } else if (en > curE) curE = en
    }
    if (curE > curS) elapsedMs += curE - curS
    val elapsedS = elapsedMs / 1000
    val doneMedia = finished.filter { it.status == Status.DONE || it.status == Status.SKIPPED }.sumOf { it.durMs }.toDouble()
    val liveMedia = active.sumOf { j -> live[j.id]?.let { j.durMs * it.progress / 100.0 } ?: 0.0 }
    val leftMedia = active.filter { it.status == Status.PENDING || it.status == Status.HELD }.sumOf { it.durMs } +
        active.sumOf { j -> live[j.id]?.let { j.durMs * (100 - it.progress) / 100.0 }?.toLong() ?: 0L }
    val totalMedia = active.sumOf { it.durMs }.coerceAtLeast(1)
    val timedDoneMedia = finished.filter { (it.status == Status.DONE || it.status == Status.SKIPPED) && it.startedAt > 0 && it.finishedAt > it.startedAt }.sumOf { it.durMs }.toDouble()
    val processed = timedDoneMedia + liveMedia
    val speed = if (elapsedS >= 10 && processed > 0) processed / 1000.0 / elapsedS else null   // seconds of video per second
    val left = speed?.let { (leftMedia / 1000.0 / it).toLong() }
    val fraction = ((finished.sumOf { it.durMs } + liveMedia) / totalMedia).toFloat().coerceIn(0f, 1f)
    return BatchTime(finished.size, active.size, fraction, elapsedS, left, speed)
}

fun fmtLong(s: Long): String = when {
    s >= 3600 -> "${s / 3600} h ${s / 60 % 60} min"
    s >= 60 -> "${s / 60} min ${s % 60} s"
    else -> "$s s"
}

@Composable
fun QueueScreen(vm: AppViewModel) {
    val jobs by vm.jobs.collectAsState()
    val running by Engine.running.collectAsState()
    val waiting by Engine.waiting.collectAsState()
    val live by Engine.live.collectAsState()
    val note by Engine.note.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(running) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    val activeBatches = jobs.filter { it.status == Status.PENDING || it.status == Status.RUNNING || it.status == Status.HELD }.map { it.batchId }.toSet()
    val active = jobs.filter { it.batchId in activeBatches }.sortedWith(compareBy({ order(it) }, { -it.priority }, { it.batchId }, { it.position }))
    val failedAll = jobs.count { it.status == Status.FAILED }
    val bt = batchTime(active, live, now)
    val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
    Column(Modifier.fillMaxSize()) {
        TopBar("Processing queue", { vm.screen = Screen.HOME })
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            item {
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = CardBg, shadowElevation = 1.dp) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        if (active.isEmpty()) {
                            Text("Nothing in the queue", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text("Finished videos are in History.", color = Mute, fontSize = 14.sp)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${(bt.fraction * 100).roundToInt()}%", style = androidx.compose.ui.text.TextStyle(brush = NeonTextBrush, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${bt.done} of ${bt.total} videos", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Text(if (running) "Compressing" else if (waiting != null) "Waiting" else "Paused", color = Mute, fontSize = 13.sp)
                                }
                            }
                            NeonProgress(bt.fraction, barHeight = 16.dp, active = running)
                            Row {
                                MiniStat("Time left (all)", if (!running) "—" else bt.leftS?.let { fmtLong(it) } ?: "calculating…", Modifier.weight(1f), Blue)
                                MiniStat("Finishes at", if (running && bt.leftS != null) timeFmt.format(Date(now + bt.leftS * 1000)) else "—", Modifier.weight(1f))
                            }
                            Row(Modifier.padding(top = 4.dp)) {
                                MiniStat("Time spent", fmtLong(bt.elapsedS), Modifier.weight(1f))
                                MiniStat("Speed", bt.speed?.let { "%.1f× real time".format(it) } ?: "—", Modifier.weight(1f))
                            }
                            if (waiting != null) Text(waiting!!, color = Red, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                            if (waiting?.startsWith("Phone is too hot") == true)
                                TextButton(onClick = { Engine.ignoreHeatUntil = System.currentTimeMillis() + 30 * 60_000L }) { Text("Resume now (ignore heat for 30 min)") }
                        }
                        note?.let { Text(it, color = Color(0xFFB26A00), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val pad = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp)
                            if (active.any { it.status == Status.PENDING || it.status == Status.RUNNING || it.status == Status.HELD }) {
                                if (running) OutlinedButton(onClick = { vm.pause() }, contentPadding = pad, modifier = Modifier.height(36.dp)) { Text("Pause", fontSize = 14.sp) }
                                else Button(onClick = { vm.resume() }, contentPadding = pad, modifier = Modifier.height(36.dp)) { Text("Resume", fontSize = 14.sp) }
                                OutlinedButton(onClick = { vm.cancelAll() }, contentPadding = pad, modifier = Modifier.height(36.dp)) { Text("Cancel all", fontSize = 14.sp) }
                            }
                            if (failedAll > 0) OutlinedButton(onClick = { vm.retryFailed() }, contentPadding = pad, modifier = Modifier.height(36.dp)) { Text("Retry $failedAll", fontSize = 14.sp) }
                        }
                        if (running) Text("Pause restarts the current videos.", fontSize = 11.sp, color = Mute, modifier = Modifier.padding(top = 2.dp))
                        val qctx = LocalContext.current
                        if (running && !qctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(qctx.packageName))
                            Text("Tip: allow \"Run in background\" in Settings so compression doesn't freeze with the screen off.", fontSize = 12.sp, color = Red,
                                modifier = Modifier.padding(top = 4.dp).clickable { vm.screen = Screen.SETTINGS })
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            val current = active.filter { live.containsKey(it.id) }
            if (current.isNotEmpty()) item { Text("Now compressing", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 4.dp)) }
            items(current, key = { "live" + it.id }) { j ->
                val l = live[j.id]!!
                val sp = if (l.elapsedS > 3 && j.durMs > 0) j.durMs / 1000.0 * l.progress / 100.0 / l.elapsedS else null
                Surface(Modifier.fillMaxWidth().padding(bottom = 6.dp), shape = RoundedCornerShape(16.dp), color = CardBg) {
                    Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(j.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("${l.progress}%", fontWeight = FontWeight.Bold, color = Blue, fontSize = 14.sp)
                            IconButton(onClick = { vm.hold(j) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.PauseCircle, "Hold this video", Modifier.size(22.dp)) }
                            IconButton(onClick = { vm.skip(j.id) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.SkipNext, "Skip", Modifier.size(20.dp)) }
                        }
                        Box(Modifier.padding(end = 10.dp)) { NeonProgress(l.progress / 100f, barHeight = 9.dp, active = running) }
                        l.note?.let { Text(it, fontSize = 12.sp, color = Color(0xFFB26A00), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        Text(
                            "${fmtTime(l.elapsedS)} spent • " + (if (l.etaS > 0) "${fmtTime(l.etaS)} left" else "…") +
                                (sp?.let { " • %.1f×".format(it) } ?: "") + " • ${fmtSize(j.size)} • ${fmtTime(j.durMs / 1000)}",
                            fontSize = 12.sp, color = Mute, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            val rest = active.filter { !live.containsKey(it.id) }
            if (rest.isNotEmpty()) item { Text("Queue", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)) }
            items(rest, key = { it.id }) { j ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(j.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(statusLine(j) + if (j.status == Status.PENDING && bt.speed != null && j.durMs > 0) " • about ${fmtLong((j.durMs / 1000.0 / bt.speed).toLong())}" else "",
                            fontSize = 12.sp, color = statusColor(j.status), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    when (j.status) {
                        Status.PENDING -> {
                            IconButton(onClick = { vm.doNext(j) }, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.VerticalAlignTop, "Do next", Modifier.size(22.dp)) }
                            IconButton(onClick = { vm.hold(j) }, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.PauseCircle, "Hold", Modifier.size(22.dp)) }
                        }
                        Status.HELD -> {
                            IconButton(onClick = { vm.doNext(j) }, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.VerticalAlignTop, "Do next", Modifier.size(22.dp)) }
                            IconButton(onClick = { vm.resumeHeld(j) }, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.PlayCircle, "Resume", Modifier.size(22.dp), tint = Blue) }
                        }
                        Status.FAILED -> IconButton(onClick = { vm.retry(j.id) }) { Icon(Icons.Outlined.Refresh, "Retry") }
                        else -> {}
                    }
                }
                Divider()
            }
            if (active.any { it.status == Status.PENDING || it.status == Status.HELD }) item {
                Text("⏸ Hold sets a video aside (a running one restarts later) • ▶ Resume puts it back at the end • ⤒ Do next moves it to the front",
                    fontSize = 11.sp, color = Mute, modifier = Modifier.padding(vertical = 8.dp))
            }
        }
    }
}

/** Queue order: running, then waiting (Do next first), then held, then finished. */
private fun order(j: JobEntity) = when (j.status) { Status.RUNNING -> 0; Status.PENDING -> 1; Status.HELD -> 2; else -> 3 }

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier, color: Color = Color.Unspecified) {
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = Mute)
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun TimeStat(label: String, value: String, modifier: Modifier, color: Color = Color.Unspecified) {
    Column(modifier) {
        Text(label, fontSize = 13.sp, color = Mute)
        Text(value, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

fun statusColor(s: String) = when (s) { Status.DONE -> Green; Status.FAILED -> Red; Status.HELD -> Color(0xFFB26A00); else -> Mute }

fun statusLine(j: JobEntity): String = when (j.status) {
    Status.PENDING -> (if (j.priority > 0) "Next • " else if (j.priority < 0) "Runs alone at the end • " else "Waiting • ") + fmtSize(j.size)
    Status.HELD -> "On hold • ${fmtSize(j.size)}"
    Status.RUNNING -> "Starting…"
    Status.DONE -> {
        val pct = if (j.size > 0) ((1 - j.outSize.toDouble() / j.size) * 100).roundToInt() else 0
        "${fmtSize(j.size)} → ${fmtSize(j.outSize)} (−$pct%)" + (if (j.outW > 0) " • ${j.outW}x${j.outH}" else "") +
            (if (j.startedAt > 0 && j.finishedAt > j.startedAt) " • took ${fmtTime((j.finishedAt - j.startedAt) / 1000)}" else "")
    }
    Status.FAILED -> "Failed: ${j.error ?: "unknown error"}"
    Status.SKIPPED -> "Skipped" + (j.error?.let { ": $it" } ?: "")
    else -> "Cancelled"
}

// ---------------- History ----------------
@Composable
fun HistoryScreen(vm: AppViewModel) {
    val jobs by vm.jobs.collectAsState()
    var filter by remember { mutableStateOf("all") }
    var confirmClear by remember { mutableStateOf(false) }
    val finished = jobs.filter { it.status != Status.PENDING && it.status != Status.RUNNING && it.status != Status.HELD }.sortedByDescending { it.finishedAt }
    val shown = finished.filter { filter == "all" || it.status == filter }
    val ctx = LocalContext.current
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) try {
            ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { w ->
                w.write("File,Folder,Status,Original bytes,Output bytes,Saved %,Output name,Resolution,Seconds taken,Finished,Error\n")
                val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                finished.forEach { j ->
                    val pct = if (j.size > 0 && j.outSize > 0) ((1 - j.outSize.toDouble() / j.size) * 100).roundToInt() else 0
                    fun q(s: String?) = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
                    w.write(listOf(q(j.name), q(j.relDir), j.status, j.size, j.outSize, pct, q(j.outName), if (j.outW > 0) "${j.outW}x${j.outH}" else "",
                        if (j.finishedAt > j.startedAt && j.startedAt > 0) (j.finishedAt - j.startedAt) / 1000 else "", df.format(Date(j.finishedAt)), q(j.error)).joinToString(",") + "\n")
                }
            }
            vm.message = "Report saved"
        } catch (e: Exception) { vm.message = "Couldn't save report: ${e.message}" }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("History", { vm.screen = Screen.HOME }) {
            IconButton(onClick = { export.launch("video-compressor-report.csv") }, enabled = finished.isNotEmpty()) { Icon(Icons.Outlined.FileDownload, "Export report") }
            IconButton(onClick = { confirmClear = true }, enabled = finished.isNotEmpty()) { Icon(Icons.Outlined.Delete, "Clear history") }
        }
        Column(Modifier.padding(horizontal = 18.dp)) {
            ChipRow {
                listOf("all" to "All", Status.DONE to "Completed", Status.FAILED to "Failed", Status.SKIPPED to "Skipped", Status.CANCELLED to "Cancelled").forEach { (k, l) ->
                    val n = if (k == "all") finished.size else finished.count { it.status == k }
                    Chip("$l $n", filter == k) { filter = k }
                }
            }
            val done = finished.filter { it.status == Status.DONE }
            if (done.isNotEmpty()) {
                val o = done.sumOf { it.size }; val c = done.sumOf { it.outSize }
                Text("${done.size} compressed • ${fmtSize(o)} → ${fmtSize(c)} • saved ${fmtSize((o - c).coerceAtLeast(0))}", color = Blue, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 10.dp))
            }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 18.dp)) {
            if (shown.isEmpty()) item { Text("Nothing here yet.", color = Mute, modifier = Modifier.padding(20.dp)) }
            items(shown, key = { it.id }) { j ->
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Text(j.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(statusLine(j), fontSize = 13.sp, color = statusColor(j.status))
                    j.note?.let { Text(it, fontSize = 12.sp, color = Mute) }
                    if (j.status == Status.DONE && j.outName != null) Text("Saved as ${j.outName}", fontSize = 12.sp, color = Mute)
                    Row {
                        if (j.outUri != null) {
                            TextButton(onClick = { playUri(vm, Uri.parse(j.outUri)) }) { Icon(Icons.Outlined.PlayArrow, null); Text("Play") }
                            TextButton(onClick = { shareUri(vm, Uri.parse(j.outUri)) }) { Icon(Icons.Outlined.Share, null); Text("Share") }
                            TextButton(onClick = { vm.openCompare(CompareItem(Uri.parse(j.uri), Uri.parse(j.outUri), j.durMs, j.name), Screen.HISTORY) }) { Text("Compare") }
                            TextButton(onClick = { vm.deleteOutput(j) }) { Icon(Icons.Outlined.Delete, null); Text("Delete copy") }
                        }
                        if (j.status == Status.FAILED || j.status == Status.CANCELLED) TextButton(onClick = { vm.retry(j.id) }) { Icon(Icons.Outlined.Refresh, null); Text("Retry") }
                    }
                }
                Divider()
            }
        }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("Clear history?") },
        text = { Text("This removes the list only. Your compressed videos stay on the phone.") },
        confirmButton = { TextButton(onClick = { vm.clearHistory(); confirmClear = false }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } })
}

// ---------------- Settings ----------------
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val p by vm.prefs.collectAsState()
    val presets by vm.presets.collectAsState()
    var rename by remember { mutableStateOf<com.drkaushik.videocompressor.data.PresetEntity?>(null) }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) vm.setOutputTree(it) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", { vm.screen = Screen.HOME })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            GroupTitle("General options")
            SettingsGroup {
                SettingRow("Save location", Output.locationLabel(p) + "\nWhere compressed videos are saved", onClick = { tree.launch(null) }) {
                    if (p.outTree != null) TextButton(onClick = { vm.setOutputTree(null) }) { Text("Reset") }
                }
                Divider()
                Column(Modifier.padding(vertical = 12.dp)) {
                    Text("File name", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(p.suffix, { vm.setPrefs(p.copy(suffix = it.filter { c -> c !in "\\/:*?\"<>|" }.take(30))) },
                        label = { Text("Added after the original name") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    Text("Preview: ${Output.outName("holiday_video.mp4", p.suffix)}", color = Blue, modifier = Modifier.padding(top = 6.dp))
                }
                Divider()
                SettingRow("If a file with the same name exists") {}
                ChipRow {
                    Chip("Keep both", p.overwrite == "never") { vm.setPrefs(p.copy(overwrite = "never")) }
                    Chip("Replace", p.overwrite == "replace") { vm.setPrefs(p.copy(overwrite = "replace")) }
                }
                Spacer(Modifier.height(12.dp)); Divider()
                SwitchRow("Keep folder structure", "Recreate subfolders from a scanned folder", p.preserveStructure) { vm.setPrefs(p.copy(preserveStructure = it)) }
                Divider()
                SwitchRow("Keep copy even if larger", "Off: if the result isn't smaller, it's discarded and marked as skipped", p.keepIfLarger) { vm.setPrefs(p.copy(keepIfLarger = it)) }
            }

            GroupTitle("Choosing videos")
            SettingsGroup {
                SwitchRow("Include subfolders", "When you select a folder", p.includeSubfolders) { vm.setPrefs(p.copy(includeSubfolders = it)) }
                Divider()
                SwitchRow("Include hidden files", null, p.includeHidden) { vm.setPrefs(p.copy(includeHidden = it)) }
                Divider()
                SwitchRow("Skip already compressed", "Files whose name ends with \"${p.suffix}\"", p.skipCompressed) { vm.setPrefs(p.copy(skipCompressed = it)) }
                Divider()
                SwitchRow("Skip duplicates", "Same name and size", p.skipDuplicates) { vm.setPrefs(p.copy(skipDuplicates = it)) }
                Divider()
                SettingRow("Minimum size") {}
                ChipRow { listOf(0, 10, 50, 100).forEach { mb -> Chip(if (mb == 0) "Any" else "$mb MB", p.minMB == mb) { vm.setPrefs(p.copy(minMB = mb)) } } }
                SettingRow("Maximum size") {}
                ChipRow { listOf(0, 500, 1024, 4096).forEach { mb -> Chip(if (mb == 0) "Any" else if (mb >= 1024) "${mb / 1024} GB" else "$mb MB", p.maxMB == mb) { vm.setPrefs(p.copy(maxMB = mb)) } } }
                Spacer(Modifier.height(14.dp))
            }

            GroupTitle("Processing")
            SettingsGroup {
                val ctx = LocalContext.current
                val pm = ctx.getSystemService(android.os.PowerManager::class.java)
                var free by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(ctx.packageName)) }
                androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { free = pm.isIgnoringBatteryOptimizations(ctx.packageName); kotlinx.coroutines.delay(1500) } }
                SettingRow("Run in background", if (free) "Allowed – compression keeps going with the screen off"
                    else "Battery saving may freeze compression when the screen is off. Tap, then choose Unrestricted / Don't optimise.",
                    onClick = {
                        try { ctx.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))) }
                        catch (_: Exception) { try { ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))) } catch (_: Exception) {} }
                    }) { Text(if (free) "On" else "Fix", color = if (free) Green else Red, fontWeight = FontWeight.SemiBold) }
                Divider()
                SettingRow("Videos at the same time", "1 is safest. 2–3 can be faster on powerful phones but heat up more.") {}
                ChipRow { listOf(1, 2, 3).forEach { n -> Chip("$n", p.concurrency == n) { vm.setPrefs(p.copy(concurrency = n)) } } }
                Spacer(Modifier.height(12.dp)); Divider()
                SettingRow("Pause when battery is below", "Unless charging") {}
                ChipRow { listOf(0, 15, 20, 30).forEach { b -> Chip(if (b == 0) "Off" else "$b%", p.batteryPause == b) { vm.setPrefs(p.copy(batteryPause = b)) } } }
                Spacer(Modifier.height(12.dp)); Divider()
                SwitchRow("Only while charging", null, p.requireCharging) { vm.setPrefs(p.copy(requireCharging = it)) }
                Divider()
                SwitchRow("Heat protection", "Wait when the phone gets too hot", p.thermal) { vm.setPrefs(p.copy(thermal = it)) }
                Divider()
                SwitchRow("Use B-frames", when (com.drkaushik.videocompressor.media.Exporter.bFramesSupported) {
                    true -> "Smaller files at the same speed. Turned off automatically for a video if the encoder refuses."
                    false -> "Not available in this phone's video engine – has no effect"
                    null -> "Smaller files at the same speed, if the encoder supports it (checked on the first video)"
                }, p.bFrames) { vm.setPrefs(p.copy(bFrames = it)) }
            }

            GroupTitle("Display options")
            SettingsGroup {
                SwitchRow("Show bitrate", "Show bitrate values on original and estimated sizes", p.showBitrate) { vm.setPrefs(p.copy(showBitrate = it)) }
                Divider()
                SwitchRow("Show storage saved on main page", null, p.showSaved) { vm.setPrefs(p.copy(showSaved = it)) }
            }

            GroupTitle("Your presets")
            SettingsGroup {
                if (presets.isEmpty()) Text("Save settings as a preset from the Presets tab.", color = Mute, modifier = Modifier.padding(vertical = 14.dp))
                presets.forEachIndexed { i, pr ->
                    if (i > 0) Divider()
                    SettingRow(pr.name) {
                        TextButton(onClick = { rename = pr }) { Text("Rename") }
                        TextButton(onClick = { vm.duplicatePreset(pr) }) { Text("Copy") }
                        IconButton(onClick = { vm.deletePreset(pr) }) { Icon(Icons.Outlined.Delete, "Delete") }
                    }
                }
            }

            GroupTitle("About")
            SettingsGroup {
                SettingRow("This phone's encoders", "${Codecs.encoders.size} found • see what your phone supports", onClick = { vm.screen = Screen.DEVICE })
                Divider()
                SettingRow("Video Compressor " + appVersion(LocalContext.current), "Made by Dr. Kaushik • works offline, no account, no watermark. Your videos never leave the phone.")
            }
            Spacer(Modifier.height(30.dp))
        }
    }
    rename?.let { pr -> NameDialog("Rename preset", "Name", pr.name, { rename = null }) { vm.renamePreset(pr, it); rename = null } }
}

// ---------------- Device ----------------
@Composable
fun DeviceScreen(vm: AppViewModel) {
    Column(Modifier.fillMaxSize()) {
        TopBar("This phone", { vm.screen = Screen.SETTINGS })
        LazyColumn(Modifier.weight(1f).padding(horizontal = 18.dp)) {
            item {
                BigCard {
                    Text("${Build.MANUFACTURER} ${Build.MODEL}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • ${socName()}", color = Mute)
                    Text("Only the options your phone supports are shown in the Video tab.", fontSize = 13.sp, color = Mute, modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(10.dp))
            }
            items(Codecs.encoders, key = { it.name + it.mime }) { e ->
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Text("${codecLabel(e.mime)} • ${if (e.hardware) "Hardware" else if (e.software) "Software" else "Unknown"}" + (if (e.vendor) " (vendor)" else ""), fontWeight = FontWeight.SemiBold)
                    Text(e.name, fontSize = 13.sp, color = Mute)
                    Text("Up to ${e.maxW}x${e.maxH} • max ${e.maxBitrate / 1_000_000} Mbps • modes: ${e.modes.joinToString()}" + (if (e.tenBit) " • 10-bit" else ""), fontSize = 13.sp, color = Mute)
                }
                Divider()
            }
        }
    }
}

private fun socName(): String = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE

fun appVersion(ctx: android.content.Context): String = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
