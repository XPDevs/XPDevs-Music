package app.spotless.mobile.playback

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.spotless.mobile.data.Repo

/**
 * Real hardware equalizer and bass boost wired to the player's audio session.
 * Bands and presets come from the device's own audio effects engine.
 */
object AudioFx {

    data class Band(val index: Int, val label: String, val min: Int, val max: Int, val level: Int)

    var attached by mutableStateOf(false)
        private set
    var enabled by mutableStateOf(false)
        private set
    var presetIndex by mutableStateOf(-1)
        private set
    var presetNames by mutableStateOf<List<String>>(emptyList())
        private set
    var bands by mutableStateOf<List<Band>>(emptyList())
        private set
    var bassLevel by mutableStateOf(0)
        private set
    var bassSupported by mutableStateOf(false)
        private set
    var session by mutableStateOf(0)
        private set
    /** ReplayGain style normalisation state, surfaced in Settings. */
    var normalise by mutableStateOf(false)
        private set
    var normaliseGainDb by mutableStateOf(0f)
        private set
    /** Per-track ReplayGain tag, added on top of the listener's own gain. */
    var trackGainDb by mutableStateOf(0f)
        private set

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var loudness: LoudnessEnhancer? = null

    fun attach(sessionId: Int) {
        if (equalizer != null && session == sessionId) return
        release()
        session = sessionId
        runCatching {
            val effect = Equalizer(0, sessionId)
            equalizer = effect
            presetNames = (0 until effect.numberOfPresets.toInt()).map { effect.getPresetName(it.toShort()) }
            effect.enabled = enabled
            attached = true
            refreshBands()
        }
        runCatching {
            val bass = BassBoost(0, sessionId)
            bassBoost = bass
            bassSupported = bass.strengthSupported
            bass.enabled = bassLevel > 0
            bass.setStrength(bassLevel.toShort())
        }
        runCatching { loudness = LoudnessEnhancer(sessionId) }
        applySaved()
    }

    fun refreshBands() {
        val effect = equalizer ?: return
        runCatching {
            val range = effect.bandLevelRange
            bands = (0 until effect.numberOfBands.toInt()).map { index ->
                val band = index.toShort()
                val milliHertz = effect.getCenterFreq(band)
                val hz = milliHertz / 1000
                val label = if (hz >= 1000) {
                    val whole = hz / 1000
                    val fraction = (hz % 1000) / 100
                    if (fraction == 0) "${whole} kHz" else "$whole.${fraction} kHz"
                } else {
                    "$hz Hz"
                }
                Band(
                    index = index,
                    label = label,
                    min = range[0].toInt(),
                    max = range[1].toInt(),
                    level = effect.getBandLevel(band).toInt(),
                )
            }
            presetIndex = effect.currentPreset.toInt()
        }
    }

    fun enable(value: Boolean) {
        enabled = value
        equalizer?.enabled = value
        runCatching { Repo.updateSettings { it.copy(eqEnabled = value) } }
    }

    fun setBand(index: Int, level: Int) {
        val effect = equalizer ?: return
        runCatching { effect.setBandLevel(index.toShort(), level.toShort()) }
        presetIndex = -1
        refreshBands()
        runCatching {
            Repo.updateSettings { settings ->
                val levels = settings.eqBands.toMutableList()
                while (levels.size <= index) levels.add(0)
                levels[index] = level
                settings.copy(eqBands = levels, eqPreset = -1)
            }
        }
    }

    fun usePreset(index: Int) {
        val effect = equalizer ?: return
        runCatching {
            effect.usePreset(index.toShort())
            presetIndex = index
            refreshBands()
            Repo.updateSettings { it.copy(eqPreset = index, eqBands = bands.map { band -> band.level }) }
        }
    }

    /** Saves the bands currently on screen under a name, so a curve can be revisited. */
    fun saveCustomPreset(name: String) {
        val levels = bands.map { it.level }
        if (levels.isEmpty()) return
        val presetName = name.ifBlank { "My preset" }.take(24)
        runCatching {
            Repo.updateSettings { settings ->
                val rest = settings.eqCustomPresets.filterNot { it.name.equals(presetName, true) }
                settings.copy(eqCustomPresets = (listOf(app.spotless.mobile.data.EqPreset(presetName, levels)) + rest).take(8))
            }
        }
    }

    fun applyCustomPreset(preset: app.spotless.mobile.data.EqPreset) {
        val effect = equalizer ?: return
        runCatching {
            enabled = true
            effect.enabled = true
            preset.bands.forEachIndexed { index, level ->
                if (index < effect.numberOfBands.toInt()) effect.setBandLevel(index.toShort(), level.toShort())
            }
            presetIndex = -1
            refreshBands()
            Repo.updateSettings {
                it.copy(eqEnabled = true, eqPreset = -1, eqBands = preset.bands)
            }
        }
    }

    fun deleteCustomPreset(name: String) {
        runCatching {
            Repo.updateSettings { settings ->
                settings.copy(eqCustomPresets = settings.eqCustomPresets.filterNot { it.name == name })
            }
        }
    }

    fun setBass(level: Int) {
        bassLevel = level
        runCatching {
            bassBoost?.setStrength(level.toShort())
            bassBoost?.enabled = level > 0
        }
        runCatching { Repo.updateSettings { it.copy(bassBoost = level) } }
    }

    // ------------------------------------------------------------------ normalisation

    fun setNormalisation(enabled: Boolean, gainDb: Float = normaliseGainDb) {
        normalise = enabled
        normaliseGainDb = gainDb.coerceIn(-12f, 12f)
        applyNormalisation()
        runCatching {
            Repo.updateSettings { it.copy(normalise = enabled, normaliseGainDb = normaliseGainDb) }
        }
    }

    private fun applyNormalisation() {
        val effect = loudness ?: return
        runCatching {
            val total = (normaliseGainDb + trackGainDb).coerceIn(-18f, 12f)
            effect.setTargetGain((total * 100).toInt())
            effect.enabled = normalise
        }
    }

    /**
     * Applies the ReplayGain written into the stream's tag. Measured tags beat the single global
     * offset: quiet archival transfers come up and loud ones come down by the right amount.
     */
    fun setTrackGain(gainDb: Float?) {
        val next = (gainDb ?: 0f).coerceIn(-18f, 12f)
        if (next == trackGainDb) return
        trackGainDb = next
        applyNormalisation()
    }

    fun flatten() {
        val effect = equalizer ?: return
        runCatching {
            effect.usePreset(0)
            refreshBands()
        }
    }

    /** Applies the equalizer settings saved with the library. */
    fun applySaved() {
        val saved = runCatching { Repo.settings() }.getOrNull() ?: return
        enabled = saved.eqEnabled
        equalizer?.enabled = enabled
        if (saved.eqBands.isNotEmpty()) {
            saved.eqBands.forEachIndexed { index, level ->
                if (index < (equalizer?.numberOfBands?.toInt() ?: 0)) {
                    runCatching { equalizer?.setBandLevel(index.toShort(), level.toShort()) }
                }
            }
        } else if (saved.eqPreset >= 0) {
            runCatching { equalizer?.usePreset(saved.eqPreset.toShort()) }
        }
        bassLevel = saved.bassBoost
        runCatching {
            bassBoost?.setStrength(saved.bassBoost.toShort())
            bassBoost?.enabled = saved.bassBoost > 0
        }
        normalise = saved.normalise
        normaliseGainDb = saved.normaliseGainDb
        trackGainDb = 0f
        applyNormalisation()
        refreshBands()
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { loudness?.release() }
        equalizer = null
        bassBoost = null
        loudness = null
        attached = false
        bands = emptyList()
    }
}
