package com.section9agent.vdr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.section9agent.vdr.engine.AccurateRip
import com.section9agent.vdr.engine.Ripper
import com.section9agent.vdr.engine.RipJob
import com.section9agent.vdr.engine.ZipFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentLinkedQueue

/** Runs rips in the background (keeps going when the app isn't on screen), one drive at a time. */
class RipService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = ConcurrentLinkedQueue<Int>()
    @Volatile private var working = false
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)
        val n = notification("Getting ready…", 0, true)
        ServiceCompat.startForeground(this, NOTIF_ID, n,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        val id = intent?.getIntExtra(EXTRA_DRIVE, -1) ?: -1
        if (intent?.action == ACTION_CANCEL) {
            cancelRequested.add(intent.getIntExtra(EXTRA_DRIVE, -1))
            return START_NOT_STICKY
        }
        val key = if (intent?.action == ACTION_PACK) -id - 1 else id
        if (id >= 0 && !queue.contains(key)) queue.add(key)
        if (!working) {
            working = true
            scope.launch { drain() }
        }
        return START_NOT_STICKY
    }

    private suspend fun drain() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vdr:rip").apply { acquire(6 * 60 * 60 * 1000L) }
        try {
            while (true) {
                val key = queue.poll() ?: break
                val app = application as VdrApp
                val id = if (key < 0) -key - 1 else key
                val d = withContext(Dispatchers.Main) { app.drives.byId(id) } ?: continue
                if (key < 0) runPack(app, d) else runRip(app, d)
            }
        } finally {
            wake?.let { if (it.isHeld) it.release() }
            working = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            stopSelf()
        }
    }

    private suspend fun runRip(app: VdrApp, d: Drive) {
        val prefs = app.prefs
        val tree = prefs.outputTree
        if (tree == null) {
            setState(d, RipState.Done("Choose an output folder in Settings first", false))
            return
        }
        val rows = withContext(Dispatchers.Main) { d.selectedRows() }
        if (rows.isEmpty()) { setState(d, RipState.Done("No audio tracks selected", false)); return }
        val opts = prefs.ripOptions()
        if (opts.formats.isEmpty()) { setState(d, RipState.Done("Pick at least one format (FLAC, MP3 or WAV)", false)); return }
        val (album, tags) = withContext(Dispatchers.Main) { d.albumTags() to d.trackTags(rows) }
        val job = RipJob(d.disc, rows.map { it.track }, tags, album, opts)
        job.accurateRip = d.arReport?.takeIf { it.tracks.isNotEmpty() }
        cancelRequested.remove(d.id)
        setState(d, RipState.Running(0f, "Starting…"))
        var lastUpdate = 0L
        var zip: ZipFolder? = null
        try {
            val folder = Storage.outputFolder(this, tree)
            zip = if (prefs.zipRip) ZipFolder(folder, d.imageName, cacheDir) else null
            val out = zip ?: folder
            job.run(out, object : Ripper.Listener {
                override fun progress(done: Long, total: Long) {
                    val now = System.currentTimeMillis()
                    if (now - lastUpdate < 250) return
                    lastUpdate = now
                    val p = if (total > 0) done.toFloat() / total else 0f
                    val current = job.outcomes.size + 1
                    val label = "Ripping ${d.title} — file $current"
                    d.ripState = RipState.Running(p, label)
                    notify(notification(label, (p * 100).toInt(), false))
                }
                override fun cancelled() = cancelRequested.contains(d.id)
            })
            zip?.finish()
            val bad = job.outcomes.count { it.result == null }
            withContext(Dispatchers.Main) {
                for (o in job.outcomes) {
                    val row = d.rows.firstOrNull { it.track.number == o.track } ?: continue
                    val ar = row.status.takeIf { it.startsWith("AccurateRip") }?.let { "  ·  $it" } ?: ""
                    row.status = o.result?.let { "CRC %08X".format(it.crc32) + ar } ?: ("Error: " + o.error)
                }
            }
            val msg = if (bad == 0 && zip != null) "Done — saved ${zip?.zipName()} to ${out.describe()}"
                else if (bad == 0) "Done — ${job.outcomes.size} file(s) saved to ${out.describe()}" else "$bad file(s) failed — see the log"
            setState(d, RipState.Done(msg, bad == 0))
            notifyDone(msg)
        } catch (e: java.io.InterruptedIOException) {
            setState(d, RipState.Done("Rip cancelled", false))
        } catch (e: Exception) {
            setState(d, RipState.Done("Rip failed: ${e.message}", false))
            notifyDone("Rip failed: ${e.message}")
        } finally {
            zip?.close()
        }
    }

    private suspend fun runPack(app: VdrApp, d: Drive) {
        val tree = app.prefs.outputTree
        val scan = withContext(Dispatchers.Main) {
            d.gameScan?.also { r -> r.items.forEachIndexed { i, item -> item.selected = d.gameSelected.getOrElse(i) { item.selected } } }
        }
        suspend fun set(s: RipState) = withContext(Dispatchers.Main) { d.packState = s }
        if (tree == null) { set(RipState.Done("Choose an output folder in Settings first", false)); return }
        if (scan == null || scan.items.none { it.selected }) { set(RipState.Done("Nothing selected", false)); return }
        cancelRequested.remove(d.id)
        val name = "Game Music/" + com.section9agent.vdr.engine.game.GamePack.suggestedName(d.imageName)
        set(RipState.Running(0f, "Zipping…"))
        var last = 0L
        try {
            val out = Storage.outputFolder(this, tree)
            out.create(name, "application/zip").use { f ->
                val os = java.io.BufferedOutputStream(java.nio.channels.Channels.newOutputStream(f.channel()), 1 shl 16)
                com.section9agent.vdr.engine.game.GamePack.write(d.disc, scan, d.imageName, BuildConfig.VERSION_NAME, os,
                    object : com.section9agent.vdr.engine.game.GameScanner.Progress {
                        override fun update(what: String, fraction: Float) {
                            val now = System.currentTimeMillis()
                            if (now - last < 250) return
                            last = now
                            d.packState = RipState.Running(fraction, what)
                            notify(notification("Zipping ${scan.title}: $what", (fraction * 100).toInt(), false))
                        }
                        override fun cancelled() = cancelRequested.contains(d.id)
                    })
                os.flush()
            }
            val msg = "Saved $name to ${out.describe()}"
            set(RipState.Done(msg, true))
            notifyDone(msg)
        } catch (e: java.io.InterruptedIOException) {
            set(RipState.Done("Zipping cancelled", false))
        } catch (e: Exception) {
            set(RipState.Done("Zipping failed: ${e.message}", false))
        }
    }

    private suspend fun setState(d: Drive, s: RipState) = withContext(Dispatchers.Main) { d.ripState = s }

    private fun notify(n: Notification) {
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, n)
    }

    private fun notifyDone(msg: String) {
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_disc)
            .setContentTitle("Virtual Disc Ripper")
            .setContentText(msg)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_DONE, n)
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)

    private fun notification(text: String, percent: Int, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_disc)
            .setContentTitle("Ripping")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, indeterminate)
            .setContentIntent(openApp())
            .build()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "rip"
        const val NOTIF_ID = 42
        const val NOTIF_DONE = 43
        const val EXTRA_DRIVE = "drive"
        const val ACTION_CANCEL = "cancel"
        const val ACTION_PACK = "pack"
        val cancelRequested: MutableSet<Int> = java.util.Collections.synchronizedSet(HashSet())

        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL) == null)
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ripping", NotificationManager.IMPORTANCE_LOW))
        }

        fun start(ctx: Context, d: Drive) {
            d.ripState = RipState.Queued
            val i = Intent(ctx, RipService::class.java).putExtra(EXTRA_DRIVE, d.id)
            ctx.startForegroundService(i)
        }

        fun startPack(ctx: Context, d: Drive) {
            d.packState = RipState.Queued
            ctx.startForegroundService(Intent(ctx, RipService::class.java).setAction(ACTION_PACK).putExtra(EXTRA_DRIVE, d.id))
        }

        fun cancel(d: Drive) {
            cancelRequested.add(d.id)
        }
    }
}
