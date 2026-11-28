package app.spotless.mobile.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Once-a-day local snapshot, driven by the system alarm clock rather than by the app being
 * opened: a listener who does not launch Spotless for a fortnight still has a fresh backup.
 */
object AutoBackup {

    private const val REQUEST = 91

    fun schedule(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = pending(context)
        runCatching {
            manager.setInexactRepeating(
                AlarmManager.RTC,
                System.currentTimeMillis() + 15 * 60_000L,
                AlarmManager.INTERVAL_DAY,
                pending,
            )
        }
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { manager.cancel(pending(context)) }
    }

    private fun pending(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST,
            Intent(context, AutoBackupReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

class AutoBackupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Repo.init(context)
        Repo.autoBackupIfDue(context)
        if (Repo.settings().autoBackup) AutoBackup.schedule(context)
    }
}
