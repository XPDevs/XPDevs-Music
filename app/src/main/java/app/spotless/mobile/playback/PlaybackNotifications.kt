package app.spotless.mobile.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import app.spotless.mobile.R

/**
 * The channel the live media card lives in.
 *
 * It is created at start-up rather than on the first play so the card, the lock screen and One
 * UI's media panel have somewhere to appear the moment audio starts; Media3 then reuses it.
 */
object PlaybackNotifications {

    const val CHANNEL_ID = "spotless_playback"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.playback_channel),
            // Low: audible interruptions are wrong for a music card, but it still shows.
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Now playing, with transport controls on the lock screen and media panel"
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        runCatching { manager.createNotificationChannel(channel) }
    }
}
