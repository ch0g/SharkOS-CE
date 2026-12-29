package com.sharkhome.launcher.media

import android.content.Context
import android.media.audiofx.DynamicsProcessing
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 10-band equaliser on Android's output mix (DynamicsProcessing, session 0), with a limiter so boosts don't clip.
 *
 * On the car (checked 29 Dec 2026 in media.audio_flinger) session-0 effects sit on the output thread for
 * bus0_media_out, the media bus to the Dynaudio amplifier. So this reaches local media, Bluetooth audio and head-unit
 * apps. Android Auto plays on its own bus (bus12_aauto_media_out) and is not changed. BYD's Dynaudio EQ stays separate
 * (no app may set it).
 *
 * Another app with its own session-0 equaliser shares the same effect; whoever opened it last is in charge. When this
 * one loses control it says so ([State.inCharge]) and applies again when it gets control back.
 */
class GraphicEq(ctx: Context) {
    data class State(
        val available: Boolean = true,
        val enabled: Boolean = false,
        val gains: List<Float> = List(BANDS.size) { 0f },
        val preset: Int = 0,
        val inCharge: Boolean = true,
        val error: String? = null,
    )

    companion object {
        private const val TAG = "SharkAudio"
        /** Band centres in Hz. */
        val BANDS = intArrayOf(31, 63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
        /** DynamicsProcessing bands are set by their top edge: halfway (geometric) to the next centre. */
        private val CUTOFFS = floatArrayOf(44f, 89f, 177f, 354f, 707f, 1414f, 2828f, 5657f, 11314f, 20000f)
        const val MIN_DB = -12f
        const val MAX_DB = 12f
        val PRESETS: List<Pair<String, FloatArray?>> = listOf(
            "Flat" to FloatArray(10),
            "Bass" to floatArrayOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Warm" to floatArrayOf(3f, 3f, 2f, 1f, 0f, 0f, -1f, -1f, -2f, -2f),
            "Vocal" to floatArrayOf(-2f, -2f, -1f, 0f, 2f, 3f, 3f, 2f, 0f, -1f),
            "Bright" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 1f, 2f, 3f, 4f, 4f),
            "Loud" to floatArrayOf(5f, 4f, 2f, 0f, -1f, -1f, 0f, 2f, 4f, 5f),
            "Custom" to null,
        )
        val CUSTOM = PRESETS.size - 1
    }

    private val sp = ctx.applicationContext.getSharedPreferences("sound", Context.MODE_PRIVATE)
    private var dp: DynamicsProcessing? = null
    private val _state = MutableStateFlow(load())
    val state: StateFlow<State> = _state

    private fun load(): State {
        val g = sp.getString("geqGains", "")!!.split(',').mapNotNull { it.toFloatOrNull() }
        return State(
            enabled = sp.getBoolean("geqOn", false),
            gains = if (g.size == BANDS.size) g else List(BANDS.size) { 0f },
            preset = sp.getInt("geqPreset", 0).coerceIn(0, CUSTOM),
        )
    }

    private fun save(s: State) {
        sp.edit().putBoolean("geqOn", s.enabled).putString("geqGains", s.gains.joinToString(",")).putInt("geqPreset", s.preset).apply()
    }

    /** At app start: open the effect only if the equaliser was left on (an unused effect costs nothing, but stays quiet). */
    fun start() { if (_state.value.enabled) apply() }

    fun setEnabled(on: Boolean) = update(_state.value.copy(enabled = on))

    fun usePreset(i: Int) {
        val g = PRESETS.getOrNull(i)?.second ?: return update(_state.value.copy(preset = CUSTOM))
        update(_state.value.copy(preset = i, gains = g.toList(), enabled = true))
    }

    fun setBand(i: Int, db: Float) {
        val g = _state.value.gains.toMutableList().also { it[i] = db.coerceIn(MIN_DB, MAX_DB) }
        update(_state.value.copy(gains = g, preset = CUSTOM, enabled = true))
    }

    private fun update(s: State) {
        _state.value = s
        save(s)
        apply()
    }

    private fun open(): DynamicsProcessing? {
        dp?.let { return it }
        return try {
            val cfg = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                true, BANDS.size, false, 0, false, 0, true,
            ).build()
            DynamicsProcessing(0, 0, cfg).also { d ->
                d.setControlStatusListener { _, control ->
                    _state.value = _state.value.copy(inCharge = control)
                    if (control) apply()
                }
                dp = d
                Log.e("SharkCar", "equaliser: opened on the output mix, channels=${d.channelCount} control=${d.hasControl()}")
            }
        } catch (t: Throwable) {
            Log.e("SharkCar", "equaliser: can't open ($t)")
            _state.value = _state.value.copy(available = false, error = t.message ?: t.javaClass.simpleName)
            null
        }
    }

    private fun apply() {
        val s = _state.value
        val d = open() ?: return
        try {
            // Headroom for boosts (half the biggest boost); the limiter catches the rest.
            val top = s.gains.maxOrNull()?.coerceAtLeast(0f) ?: 0f
            d.setInputGainAllChannelsTo(if (s.enabled) -top / 2f else 0f)
            s.gains.forEachIndexed { i, g ->
                d.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, CUTOFFS[i], if (s.enabled) g else 0f))
            }
            d.enabled = s.enabled
            _state.value = s.copy(available = true, inCharge = d.hasControl(), error = null)
        } catch (t: Throwable) {
            // The audio service restarted or another app holds the effect: rebuild next time.
            Log.e("SharkCar", "equaliser: apply failed ($t), will reopen")
            runCatching { d.release() }
            dp = null
            _state.value = s.copy(available = false, error = t.message ?: t.javaClass.simpleName)
        }
    }
}
