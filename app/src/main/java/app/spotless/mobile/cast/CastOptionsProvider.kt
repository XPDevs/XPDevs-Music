package app.spotless.mobile.cast

import android.content.Context
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import app.spotless.mobile.data.Repo

/**
 * Cast SDK entry point. By default this uses Google's public default media receiver, which is
 * free and needs no registration. If the listener registered their own receiver (the Spotless
 * receiver in cast-receiver/) its app ID is used instead, so the TV shows Spotless's own screen.
 */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions {
        val custom = runCatching { Repo.settings().castReceiverId }.getOrNull().orEmpty().trim()
        val appId = custom.ifBlank { CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID }
        return CastOptions.Builder()
            .setReceiverApplicationId(appId)
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()
    }

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}
