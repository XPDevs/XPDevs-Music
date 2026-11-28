package app.spotless.mobile.ui

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * What the phone is actually playing through, the way Spotify names the car or the earbuds in
 * the player. Android keeps the routed output in the audio stack rather than in Media3, so it is
 * read here and kept current with a device callback; no permission is involved.
 */
object AudioRoute {

    /** Product name of the external device, or null while the phone's own speaker is in use. */
    var name by mutableStateOf<String?>(null)
        private set

    var bluetooth by mutableStateOf(false)
        private set

    var car by mutableStateOf(false)
        private set

    private var manager: AudioManager? = null

    fun init(context: Context) {
        if (manager != null) return
        val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return
        manager = audio
        refresh()
        val watcher = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refresh()

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refresh()
        }
        runCatching { audio.registerAudioDeviceCallback(watcher, Handler(Looper.getMainLooper())) }
    }

    private fun refresh() {
        val audio = manager ?: return
        val outputs = runCatching { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }
            .getOrDefault(emptyList())
        val external = outputs
            .filter { it.type in EXTERNAL }
            .sortedByDescending { priority(it.type) }
            .firstOrNull()
        name = external?.productName?.toString()?.trim()?.takeIf { it.isNotBlank() }
        bluetooth = external != null && external.type in BLUETOOTH
        car = external?.let { looksLikeCar(it) } ?: false
    }

    private fun looksLikeCar(device: AudioDeviceInfo): Boolean {
        val label = device.productName?.toString().orEmpty().lowercase()
        return CAR_WORDS.any { it in label }
    }

    private fun priority(type: Int): Int = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> 6
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> 5
        AudioDeviceInfo.TYPE_USB_HEADSET -> 4
        AudioDeviceInfo.TYPE_USB_DEVICE -> 3
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> 2
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> 2
        AudioDeviceInfo.TYPE_HEARING_AID -> 1
        else -> 0
    }

    /** "Playing on Galaxy Buds2 Pro" / "Playing on this device". */
    val label: String get() = name?.let { "Playing on $it" } ?: "Playing on this device"

    private val BLUETOOTH = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_HEARING_AID,
    )

    private val EXTERNAL = BLUETOOTH + setOf(
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
    )

    private val CAR_WORDS = listOf("car", "auto", "vehicle", "head unit", "uconnect", "sync", "mylink")
}
