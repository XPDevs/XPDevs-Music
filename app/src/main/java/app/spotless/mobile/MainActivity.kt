package app.spotless.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import app.spotless.mobile.cast.Cast
import app.spotless.mobile.data.Net
import app.spotless.mobile.data.Repo
import app.spotless.mobile.ui.SpotlessApp
import app.spotless.mobile.ui.SpotlessTheme

class MainActivity : ComponentActivity() {

    private val initialRelease = mutableStateOf<String?>(null)

    /**
     * Android 13+ hides every notification until the app asks, which is why the live media card
     * and its lock screen controls never appeared even though playback itself worked.
     */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) return
        runCatching { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        // A transparent bar can still pick up a dark scrim from the system. Turning that off
        // lets the page and its own bottom bar sit under the phone buttons.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        // Ask the panel for its fastest mode (120 Hz on the S25 FE) before the first frame.
        Refresh.apply(this)
        askForNotifications()

        initialRelease.value = releaseFrom(intent)
        Net.start(applicationContext)
        // The Cast SDK discovers receivers best when it starts with the Activity.
        // Casting ships enabled, so this always runs.
        Cast.init(this)

        setContent {
            SpotlessTheme {
                SpotlessApp(initialReleaseId = initialRelease.value)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // A trip through the app switcher or a display change can drop the mode request.
        Refresh.apply(this)
    }

    override fun onStop() {
        super.onStop()
        // Library edits are already visible in the UI; this just makes sure they hit disk.
        Repo.flush()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        releaseFrom(intent)?.let { initialRelease.value = it }
    }

    /** Opens https://archive.org/details/<identifier> links inside the app. */
    private fun releaseFrom(intent: Intent?): String? {
        if (intent == null) return null
        intent.getStringExtra("release")?.takeIf { it.isNotBlank() }?.let { return it }
        val data = intent.data ?: return null
        val host = data.host ?: return null
        if (!host.endsWith("archive.org")) return null
        val segments = data.pathSegments
        return if (segments.size >= 2 && segments[0] == "details") segments[1] else null
    }
}
