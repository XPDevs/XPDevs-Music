package app.spotless.mobile.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.spotless.mobile.MainActivity
import app.spotless.mobile.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Keeps downloads alive while the app is off screen and shows their progress in the shade.
 * The transfer itself lives in [Downloads]; this service owns the foreground notification and
 * the process priority that stops Android from freezing the work.
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        Downloads.init(this)
        ensureChannel(this)
        collectJob = scope.launch {
            Downloads.entries.collect {
                render()
                delay(120)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Downloads.cancelAll()
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, build(this, Downloads.entries.value.values))
        render()
        return START_STICKY
    }

    private fun render() {
        val entries = Downloads.entries.value.values
        val active = entries.filter { it.running || it.waiting }
        if (active.isEmpty()) {
            runCatching { stopForeground(true) }
            runCatching { stopSelf() }
            return
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { manager.notify(NOTIFICATION_ID, build(this, entries)) }
    }

    override fun onDestroy() {
        collectJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "spotless_downloads"
        const val NOTIFICATION_ID = 73
        const val ACTION_STOP = "app.spotless.mobile.DOWNLOAD_STOP"

        /** Starts (or wakes) the service; safe to call repeatedly while downloads are queued. */
        fun start(context: Context) {
            if (Downloads.activeCount() == 0 && Downloads.entries.value.values.none { it.waiting }) return
            val intent = Intent(context, DownloadService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ContextCompat.startForegroundService(context, intent)
                else context.startService(intent)
            }
        }

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Progress of songs being saved for offline listening"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }

        private fun build(context: Context, all: Collection<Downloads.Entry>): Notification {
            val entries = all.toList()
            val active = entries.filter { it.running || it.waiting }
            val done = entries.count { it.done }
            val total = active.sumOf { it.total }
            val written = active.sumOf { it.bytes }
            val percent = if (total > 0) ((written * 100) / total).toInt().coerceIn(0, 100) else 0
            val waiting = active.all { it.waiting }
            val text = when {
                waiting -> "Waiting for WiFi to finish ${active.size} download${if (active.size == 1) "" else "s"}"
                active.size == 1 -> {
                    val entry = active.first()
                    val name = entry.track.title.ifBlank { "song" }
                    if (entry.total > 0) "$name • $percent%" else "Saving $name"
                }
                else -> "${active.size} songs • $percent%"
            }
            val open = PendingIntent.getActivity(
                context,
                1,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val stop = PendingIntent.getService(
                context,
                2,
                Intent(context, DownloadService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (waiting) "Downloads paused" else "Saving songs for offline")
                .setContentText(text)
                .setSubText("$done saved")
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setProgress(100, percent, total <= 0 || waiting)
                .addAction(0, "Stop all", stop)
                .build()
        }
    }
}
