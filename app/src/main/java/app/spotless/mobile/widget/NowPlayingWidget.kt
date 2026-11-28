package app.spotless.mobile.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.spotless.mobile.MainActivity
import app.spotless.mobile.R
import app.spotless.mobile.playback.PlaybackService

/**
 * Home-screen widget: what is playing plus previous / play-pause / next.
 *
 * The widget never owns a player. It sends transport commands to the existing Media3 session
 * through a short-lived [MediaController], so the widget and the notification can never disagree.
 */
class NowPlayingWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id -> manager.updateAppWidget(id, build(context)) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TOGGLE -> control(context, "toggle")
            ACTION_NEXT -> control(context, "next")
            ACTION_PREVIOUS -> control(context, "previous")
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        const val PREFS = "spotless_widget"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_PLAYING = "playing"
        const val ACTION_TOGGLE = "app.spotless.mobile.widget.TOGGLE"
        const val ACTION_NEXT = "app.spotless.mobile.widget.NEXT"
        const val ACTION_PREVIOUS = "app.spotless.mobile.widget.PREVIOUS"

        fun build(context: Context): RemoteViews {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val title = prefs.getString(KEY_TITLE, null).orEmpty().ifBlank { "Nothing playing" }
            val artist = prefs.getString(KEY_ARTIST, null).orEmpty().ifBlank { "XPDevs Music" }
            val playing = prefs.getBoolean(KEY_PLAYING, false)
            val views = RemoteViews(context.packageName, R.layout.widget_now_playing)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, artist)
            views.setImageViewResource(
                R.id.widget_toggle,
                if (playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            )
            // RemoteViews.setContentDescription arrived in API 31; older launchers would throw.
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                views.setContentDescription(
                    R.id.widget_toggle,
                    if (playing) "Pause" else "Play",
                )
            }
            views.setOnClickPendingIntent(R.id.widget_root, openApp(context))
            views.setOnClickPendingIntent(R.id.widget_toggle, broadcast(context, ACTION_TOGGLE, 11))
            views.setOnClickPendingIntent(R.id.widget_next, broadcast(context, ACTION_NEXT, 12))
            views.setOnClickPendingIntent(R.id.widget_previous, broadcast(context, ACTION_PREVIOUS, 13))
            return views
        }

        private fun openApp(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context,
                10,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        private fun broadcast(context: Context, action: String, code: Int): PendingIntent {
            val intent = Intent(context, NowPlayingWidget::class.java).setAction(action)
            return PendingIntent.getBroadcast(
                context,
                code,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /** Called by the playback service whenever the current song or play state changes. */
        fun update(context: Context, title: String, artist: String, playing: Boolean) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(KEY_TITLE, title)
                .putString(KEY_ARTIST, artist)
                .putBoolean(KEY_PLAYING, playing)
                .apply()
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, NowPlayingWidget::class.java))
            if (ids.isEmpty()) return
            ids.forEach { id -> manager.updateAppWidget(id, build(context)) }
        }

        private fun control(context: Context, action: String) {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            future.addListener(
                {
                    val controller = runCatching { future.get() }.getOrNull() ?: return@addListener
                    runCatching {
                        when (action) {
                            "toggle" -> if (controller.isPlaying) controller.pause() else controller.play()
                            "next" -> if (controller.hasNextMediaItem()) controller.seekToNextMediaItem()
                            "previous" -> controller.seekToPreviousMediaItem()
                        }
                    }
                    runCatching { controller.release() }
                },
                ContextCompat.getMainExecutor(context),
            )
        }
    }
}

/** Opens a track's album page from the widget, if a future revision adds a tap target. */
internal fun detailsIntent(context: Context, identifier: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse("https://archive.org/details/$identifier"), context, MainActivity::class.java)
