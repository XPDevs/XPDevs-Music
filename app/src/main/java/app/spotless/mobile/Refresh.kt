package app.spotless.mobile

import android.app.Activity
import android.view.Display

/**
 * Asks the display for its fastest mode.
 *
 * Android only runs an app at 120 Hz when the app asks for it: Samsung's adaptive refresh keeps
 * an unnamed window at 60 Hz, which is why the same Compose UI feels smoother in One UI's own
 * apps. Setting [android.view.WindowManager.LayoutParams.preferredDisplayModeId] to the 120 Hz
 * mode (and the legacy preferredRefreshRate for older builds) makes the window request that
 * mode for as long as it is visible. Compose then draws on every frame the display produces.
 *
 * Nothing here forces a fixed rate: if the panel is 60 Hz, or the user turned on battery saver,
 * the fastest available mode is simply what gets requested.
 */
object Refresh {

    const val TARGET_HZ = 120f

    fun apply(activity: Activity) {
        val window = activity.window
        val display: Display = runCatching { window.decorView.display }.getOrNull() ?: return
        val modes = runCatching { display.supportedModes }.getOrDefault(emptyArray())
        if (modes.isEmpty()) return

        // Prefer the fastest mode at or above the target; otherwise the fastest there is.
        val best = modes.filter { it.refreshRate >= TARGET_HZ - 1f }.maxByOrNull { it.refreshRate }
            ?: modes.maxByOrNull { it.refreshRate }
            ?: return

        val attributes = window.attributes
        attributes.preferredDisplayModeId = best.modeId
        attributes.preferredRefreshRate = best.refreshRate
        runCatching { window.attributes = attributes }
    }
}
