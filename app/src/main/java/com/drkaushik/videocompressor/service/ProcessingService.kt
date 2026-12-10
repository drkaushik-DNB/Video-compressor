package com.drkaushik.videocompressor.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.drkaushik.videocompressor.App
import com.drkaushik.videocompressor.R
import com.drkaushik.videocompressor.data.CompressionSettings
import com.drkaushik.videocompressor.data.JobEntity
import com.drkaushik.videocompressor.data.Status
import com.drkaushik.videocompressor.data.Store
import com.drkaushik.videocompressor.media.ExportOutcome
import com.drkaushik.videocompressor.media.Exporter
import com.drkaushik.videocompressor.media.Output
import com.drkaushik.videocompressor.media.Planner
import com.drkaushik.videocompressor.media.Probe
import com.drkaushik.videocompressor.media.RunningExport
import com.drkaushik.videocompressor.ui.MainActivity
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Live state shared with the screens. */
object Engine {
    data class Live(val jobId: Long, val name: String, val progress: Int, val elapsedS: Long, val etaS: Long, val note: String? = null)
    val running = MutableStateFlow(false)
    val paused = MutableStateFlow(false)
    val waiting = MutableStateFlow<String?>(null)
    val live = MutableStateFlow<Map<Long, Live>>(emptyMap())
    val note = MutableStateFlow<String?>(null)
    /** How many videos may run at once right now (lowered automatically after a stall). */
    val parallel = MutableStateFlow(1)
    /** "Resume now" on the heat wait: heat protection is ignored until this time. */
    @Volatile var ignoreHeatUntil = 0L
    /** True while a video that got stuck alongside others is re-running on its own. */
    @Volatile var solo = false
    internal val exports = ConcurrentHashMap<Long, RunningExport>()
}

class ProcessingService : Service() {

    companion object {
        const val START = "start"; const val PAUSE = "pause"; const val SKIP = "skip"; const val CANCEL = "cancel"; const val HOLD = "hold"
        private const val CH = "processing"; private const val CH_DONE = "done"; private const val NID = 7; private const val NID_DONE = 8

        fun send(ctx: Context, action: String, jobId: Long = -1) {
            val i = Intent(ctx, ProcessingService::class.java).setAction(action).putExtra("job", jobId)
            if (action == START) {
                // Started as a normal service while the app is open, then promoted to foreground if Android allows it.
                try { ctx.startService(i) } catch (e: Exception) { ContextCompat.startForegroundService(ctx, i) }
            }
            else if (Engine.running.value) ctx.startService(i)
            else if (action == PAUSE) Engine.paused.value = true
        }
    }

    private val crashGuard = CoroutineExceptionHandler { _, e ->
        com.drkaushik.videocompressor.CrashLog.save(this, "Queue error (app kept running)", e)
        Engine.note.value = "Something went wrong: ${e.javaClass.simpleName}: ${e.message}. Tap Resume to try again."
        Engine.paused.value = true
        try { kotlinx.coroutines.runBlocking { finish() } } catch (_: Exception) { stopSelf() }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + crashGuard)
    private val pick = Mutex()
    private var wake: PowerManager.WakeLock? = null
    private var lastNotif = 0L
    private var doneCount = 0
    private var savedBytes = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> {
                Engine.paused.value = false
                if (!Engine.running.value) {
                    Engine.running.value = true
                    try { goForeground() } catch (e: Exception) {
                        com.drkaushik.videocompressor.CrashLog.save(this, "Could not start background processing", e)
                        Engine.running.value = false
                        Engine.note.value = "Android blocked background processing: ${e.message}"
                        stopSelf(); return START_NOT_STICKY
                    }
                    scope.launch { runQueue() }
                }
            }
            PAUSE -> pauseAll()
            SKIP -> { val id = intent.getLongExtra("job", -1); Engine.exports[id]?.stop(Status.SKIPPED) }
            HOLD -> { val id = intent.getLongExtra("job", -1); Engine.exports[id]?.stop(Status.HELD) }
            CANCEL -> cancelAll()
            else -> if (!Engine.running.value) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun pauseAll() {
        Engine.paused.value = true
        Engine.exports.values.forEach { it.stop(Status.PENDING) }
    }

    private fun cancelAll() {
        Engine.paused.value = true
        scope.launch { App.instance.db.jobs().cancelPending(System.currentTimeMillis()) }
        Engine.exports.values.forEach { it.stop(Status.CANCELLED) }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ limits long media processing; pause safely so the queue can be resumed.
        Engine.note.value = "Android paused processing after its time limit. Tap Resume to continue."
        pauseAll()
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Compression progress", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Compression finished", NotificationManager.IMPORTANCE_DEFAULT))
        val n = buildNotif("Starting…", 0, true)
        // Try the most suitable type first, then the others; some phones reject one of them.
        val types = ArrayList<Int>()
        if (Build.VERSION.SDK_INT >= 35) types += ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        types += ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        if (Build.VERSION.SDK_INT >= 29) types += ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
        var started = false; var last: Exception? = null
        for (t in types) {
            try { startForeground(NID, n, t); started = true; break } catch (e: Exception) { last = e }
        }
        if (!started) {
            // Keep working while the app is open; Android may stop it if the app is closed.
            Engine.note.value = "Background mode not allowed on this phone – keep the app open while compressing."
            last?.let { com.drkaushik.videocompressor.CrashLog.save(this, "Foreground start refused (continuing in app)", it) }
        }
        wake = try { (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VideoCompressor:queue").apply { acquire(12 * 60 * 60 * 1000L) } } catch (_: Exception) { null }
    }

    private fun pi(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, ProcessingService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun buildNotif(text: String, progress: Int, indeterminate: Boolean, title: String = "Compressing videos"): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("open", "queue")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true).setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .setContentIntent(open)
            .addAction(0, "Pause", pi(PAUSE, 1))
            .addAction(0, "Cancel all", pi(CANCEL, 2))
            .build()
    }

    private fun notify(text: String, progress: Int, indeterminate: Boolean = false, force: Boolean = false, title: String = "Compressing videos") {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotif < 1000) return
        lastNotif = now
        try { getSystemService(NotificationManager::class.java).notify(NID, buildNotif(text, progress, indeterminate, title)) } catch (_: Exception) {}
    }

    private suspend fun runQueue() {
        val dao = App.instance.db.jobs()
        dao.resetRunning()
        doneCount = 0; savedBytes = 0
        Engine.parallel.value = Store.prefs(this).concurrency.coerceIn(1, 3)
        Engine.solo = false
        do {
            val n = Store.prefs(this).concurrency.coerceIn(1, 3)
            if (Engine.parallel.value !in 1..n) Engine.parallel.value = n
            coroutineScope { repeat(n) { i -> launch { worker(i) } } }
        } while (!Engine.paused.value && dao.pendingCount() > 0)
        finish()
    }

    private suspend fun worker(index: Int) {
        val dao = App.instance.db.jobs()
        if (index > 0) delay(20_000L * index)   // stagger starts so videos don't grab the hardware at the same moment
        while (!Engine.paused.value) {
            if (index >= Engine.parallel.value) return   // fewer videos at once after a stall
            if (!waitForConditions()) return
            if (Engine.solo) { delay(5_000); continue }   // a stuck video is re-running alone
            var wait = false
            val job = pick.withLock {
                val next = dao.nextPending()
                val take = if (next != null && next.priority < 0) {
                    // Video that got stuck alongside others: start it only when nothing else is running.
                    if (Engine.exports.isNotEmpty()) { wait = true; null }
                    else { Engine.solo = true; next }
                } else next
                take?.let { it.copy(status = Status.RUNNING, startedAt = System.currentTimeMillis(), attempts = it.attempts + 1) }?.also { dao.update(it) }
            }
            if (wait) { delay(5_000); continue }
            if (job == null) return
            try { runJob(job) } finally { if (job.priority < 0) Engine.solo = false }
        }
    }

    private suspend fun runJob(job: JobEntity) {
        val dao = App.instance.db.jobs()
        try { process(job) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
            com.drkaushik.videocompressor.CrashLog.save(this, "Job ${job.name}", e)
            Engine.exports.remove(job.id); Engine.live.value = Engine.live.value - job.id
            dao.update(job.copy(status = Status.FAILED, error = "${e.javaClass.simpleName}: ${e.message ?: "unexpected error"}", finishedAt = System.currentTimeMillis()))
        }
    }

    /** Waits while the battery is low, the phone is too hot or it isn't charging (if required). False if paused meanwhile. */
    private suspend fun waitForConditions(): Boolean {
        while (!Engine.paused.value) {
            val reason = blockReason() ?: run { Engine.waiting.value = null; return true }
            Engine.waiting.value = reason
            notify(reason, 0, indeterminate = true, force = true)
            repeat(15) { if (Engine.paused.value || System.currentTimeMillis() < Engine.ignoreHeatUntil) return@repeat; delay(1_000) }
        }
        return false
    }

    private fun blockReason(): String? {
        val p = Store.prefs(this)
        val b = try { ContextCompat.registerReceiver(this, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED) } catch (_: Exception) { null }
        val level = b?.let { val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val s = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100); if (l >= 0) l * 100 / s else 100 } ?: 100
        val charging = (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        if (p.requireCharging && !charging) return "Waiting for the charger to be connected"
        if (p.batteryPause > 0 && level < p.batteryPause && !charging) return "Battery below ${p.batteryPause}% – waiting for the charger"
        if (p.thermal && System.currentTimeMillis() > Engine.ignoreHeatUntil) {
            val st = try { (getSystemService(POWER_SERVICE) as PowerManager).currentThermalStatus } catch (_: Exception) { 0 }
            val tempC = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
            // Android's heat level can stay "severe" long after the phone has cooled, so a cool battery also counts.
            val cool = tempC in 1.0..38.0
            if (st >= PowerManager.THERMAL_STATUS_SEVERE && !cool)
                return "Phone is too hot" + (if (tempC > 1) " (%.1f °C)".format(tempC) else "") + " – waiting for it to cool down, checked every 15 s"
        }
        return null
    }

    private suspend fun process(job: JobEntity) {
        val dao = App.instance.db.jobs()
        val prefs = Store.prefs(this)
        val s = CompressionSettings.fromJson(job.settingsJson)
        val uri = Uri.parse(job.uri)
        val info = Probe.probe(this, uri, job.name, job.relDir, job.size)
        if (!info.ok) { dao.update(job.copy(status = Status.FAILED, error = info.error, finishedAt = System.currentTimeMillis())); return }
        if (s.rateControl == "smart") notify("${job.name}\nChecking video content…", 0, indeterminate = true, force = true)
        val score = if (s.rateControl == "smart") Probe.analyze(this, job.uri, info.durMs) else null
        val plan = Planner.plan(info, s, score)
        val work = File(getExternalFilesDir(null) ?: filesDir, "work").apply { mkdirs() }
        val free = StatFs(work.absolutePath).availableBytes
        if (free < plan.estBytes * 2 + 300L * 1024 * 1024) {
            dao.update(job.copy(status = Status.PENDING))
            Engine.note.value = "Not enough free storage. Free some space, then tap Resume."
            pauseAll(); return
        }
        val tmp = File(work, "job_${job.id}.mp4")
        val handle = RunningExport()
        Engine.exports[job.id] = handle
        var t0 = System.currentTimeMillis()
        var retryNote: String? = null
        fun retrying(why: String) { retryNote = why; t0 = System.currentTimeMillis() }
        val onProg: (Int) -> Unit = { p ->
            val el = (System.currentTimeMillis() - t0) / 1000
            val eta = if (p > 1) el * (100 - p) / p else 0
            Engine.live.value = Engine.live.value + (job.id to Engine.Live(job.id, job.name, p, el, eta, retryNote))
            val bt = overall()
            val lines = Engine.live.value.values.sortedBy { it.jobId }.joinToString("\n") { l ->
                "${l.name} · ${l.progress}%" + (if (l.etaS > 0) " · ${fmtTime(l.etaS)} left" else "")
            }
            val title = if (bt != null) "Compressing videos · ${bt.done} of ${bt.total} done" else "Compressing videos"
            val tail = bt?.leftS?.let { "\nAll ${bt.total} videos: about ${com.drkaushik.videocompressor.ui.fmtLong(it)} left" } ?: ""
            notify(lines + tail, if (bt != null) (bt.fraction * 100).toInt() else p, title = title)
        }
        onProg(0)
        var note: String? = if (s.rateControl == "size" && s.readable && plan.videoBps > Planner.plan(info, s.copy(readable = false), score).videoBps + 1000)
            "Low-bitrate original – size raised to keep text readable" else null
        val par = Engine.parallel.value
        val useB = prefs.bFrames && par == 1
        var result = Exporter.exportSmart(this, uri, plan, s, tmp, handle, bFrames = useB, parallel = par, onProgress = onProg)
        if (result is ExportOutcome.Stopped && result.reason == Exporter.STALLED && !Engine.paused.value
            && job.priority >= 0 && Engine.exports.keys.any { it != job.id }) {
            // Got stuck while other videos were running: move it to the end of the queue to run alone,
            // and keep the rest of the batch going at full speed.
            tmp.delete()
            Engine.exports.remove(job.id)
            Engine.live.value = Engine.live.value - job.id
            Engine.note.value = "\"${job.name}\" got stuck alongside other videos – it will run on its own at the end. The rest continue ${Engine.parallel.value} at a time."
            dao.update(job.copy(status = Status.PENDING, priority = -1, startedAt = 0, finishedAt = 0,
                note = "Got stuck alongside other videos – ran on its own"))
            return
        }
        if (result is ExportOutcome.Stopped && result.reason == Exporter.STALLED && !Engine.paused.value) {
            note = "Stalled – restarted automatically"
            retrying("Attempt 2 – no progress for 4 minutes, restarted without B-frames")
            handle.stoppedReason = null
            result = Exporter.exportSmart(this, uri, plan, s, tmp, handle, bFrames = false, parallel = par, onProgress = onProg)
            if (result is ExportOutcome.Stopped && result.reason == Exporter.STALLED)
                result = ExportOutcome.Failed("Stalled twice (no progress for 4 minutes). Allow the app to run in the background, then tap Retry.")
        }
        if (result is ExportOutcome.Failed && useB && Exporter.bFramesSupported == true && !Engine.paused.value) {
            note = "Retried without B-frames (first try: ${result.message})"
            retrying("Attempt 2 – retrying without B-frames: ${result.message}")
            result = Exporter.exportSmart(this, uri, plan, s, tmp, handle, bFrames = false, parallel = par, onProgress = onProg)
        }
        if (result is ExportOutcome.Failed && (s.encoder != "auto" || s.codec != "avc") && !Engine.paused.value) {
            // Safe fallback: H.264 with the phone's default encoder.
            note = "Retried with H.264 (first try: ${result.message})"
            retrying("Retrying with H.264: ${result.message}")
            val safe = s.copy(codec = "avc", encoder = "auto", bitrateMode = "vbr")
            result = Exporter.exportSmart(this, uri, Planner.plan(info, safe, score), safe, tmp, handle, parallel = par, onProgress = onProg)
        }
        Engine.exports.remove(job.id)
        Engine.live.value = Engine.live.value - job.id
        val now = System.currentTimeMillis()
        if (result is ExportOutcome.Ok && (note == null || note.startsWith("Low-bitrate")) ) com.drkaushik.videocompressor.media.SpeedModel.learn(this, s, info, plan, now - t0, maxOf(1, Engine.exports.size + 1))
        when (result) {
            is ExportOutcome.Ok -> {
                val bad = Output.validate(tmp, info.durMs)
                if (bad != null) { tmp.delete(); dao.update(job.copy(status = Status.FAILED, error = bad, note = note, finishedAt = now)); return }
                if (!prefs.keepIfLarger && tmp.length() >= info.size) {
                    tmp.delete()
                    dao.update(job.copy(status = Status.SKIPPED, error = "Already small – the compressed copy wasn't smaller, so the original was kept", note = note, outSize = 0, finishedAt = now))
                    return
                }
                try {
                    val saved = Output.save(this, tmp, job.name, job.relDir, prefs)
                    doneCount++; savedBytes += (info.size - saved.size).coerceAtLeast(0)
                    dao.update(job.copy(status = Status.DONE, outUri = saved.uri.toString(), outName = saved.name, outSize = saved.size,
                        outW = plan.w, outH = plan.h, note = note, error = null, finishedAt = now))
                } catch (e: Exception) {
                    dao.update(job.copy(status = Status.FAILED, error = "Saving failed: ${e.message}", note = note, finishedAt = now))
                } finally { tmp.delete() }
            }
            is ExportOutcome.Failed -> dao.update(job.copy(status = Status.FAILED, error = result.message, note = note, finishedAt = now))
            is ExportOutcome.Stopped -> {
                val st = if (result.reason == Exporter.STALLED) Status.PENDING else result.reason
                dao.update(job.copy(status = st, finishedAt = if (st == Status.PENDING || st == Status.HELD) 0 else now))
            }
        }
    }

    private var batchCache: List<JobEntity> = emptyList()
    private var batchCacheAt = 0L
    private fun overall(): com.drkaushik.videocompressor.ui.BatchTime? {
        val now = System.currentTimeMillis()
        if (now - batchCacheAt > 5_000) {
            batchCacheAt = now
            scope.launch {
                val all = App.instance.db.jobs().allNow()
                val active = all.filter { it.status == Status.PENDING || it.status == Status.RUNNING || it.status == Status.HELD }.map { it.batchId }.toSet()
                batchCache = all.filter { it.batchId in active }
            }
        }
        if (batchCache.isEmpty()) return null
        return com.drkaushik.videocompressor.ui.batchTime(batchCache, Engine.live.value, now)
    }

    private suspend fun finish() {
        Engine.running.value = false
        Engine.waiting.value = null
        Engine.live.value = emptyMap()
        wake?.let { if (it.isHeld) it.release() }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        val pending = App.instance.db.jobs().pendingCount()
        val held = App.instance.db.jobs().heldCount()
        val text = when {
            !Engine.paused.value && held > 0 -> "Finished the queue · $held videos on hold. Open the app to resume them."
            Engine.paused.value && pending > 0 -> "Paused – $pending videos waiting. Open the app to resume."
            doneCount > 0 -> "Finished $doneCount videos · saved ${fmtSize(savedBytes)}"
            else -> null
        }
        if (text != null) {
            val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("open", "history"), PendingIntent.FLAG_IMMUTABLE)
            try {
                getSystemService(NotificationManager::class.java).notify(NID_DONE, NotificationCompat.Builder(this, CH_DONE)
                    .setSmallIcon(R.drawable.ic_notify).setContentTitle("Video Compressor").setContentText(text)
                    .setContentIntent(open).setAutoCancel(true).build())
            } catch (_: SecurityException) {}
        }
        stopSelf()
    }

    override fun onDestroy() {
        Engine.exports.values.forEach { it.stop(Status.PENDING) }
        scope.cancel()
        wake?.let { if (it.isHeld) it.release() }
        Engine.running.value = false
        super.onDestroy()
    }
}

fun fmtTime(s: Long): String = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
fun fmtSize(b: Long): String = when {
    b >= 1L shl 30 -> "%.2f GB".format(b / 1073741824.0)
    b >= 1L shl 20 -> "%.1f MB".format(b / 1048576.0)
    b >= 1024 -> "%.0f KB".format(b / 1024.0)
    else -> "$b B"
}
