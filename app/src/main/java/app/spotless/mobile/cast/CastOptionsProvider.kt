package app.spotless.mobile.cast

import android.content.Context
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider

/**
 * Cast SDK entry point.
 *
 * Casting always uses Google's default media receiver. It is free, needs no registration and is
 * already built into every Chromecast, Google TV and Cast enabled speaker, so the TV starts the
 * player straight away. A custom receiver is deliberately not offered any more: an app ID that
 * was not registered (or registered for another sender) made discovery come back empty and left
 * the TV on a loading screen, which is what broke casting.
 */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}
