package com.prism.music.playback

import kotlin.math.exp
import kotlin.math.ln

/** What a [FxScript] moves, each with the value that leaves the sound as it is ([neutral]). */
enum class FxParam(val neutral: Float, val logScale: Boolean) {
    /** A high-pass's cut-off (Hz; two stages, 24 dB an octave). 10 Hz: nothing taken. */
    HIGH_PASS_HZ(10f, true),
    /** A low-pass's cut-off (Hz; two stages). 22 kHz: nothing taken. */
    LOW_PASS_HZ(22_000f, true),
    /** The bass's level (dB; a low shelf at [TransitionFx.BASS_SHELF_HZ]): 0 as it is, -30 all but gone. */
    BASS_DB(0f, false),
    /** The sound itself, before the echo is added (0 … 1). */
    DRY(1f, false),
    /** How much of the sound goes into the echo (0 … 1). */
    ECHO_SEND(0f, false),
    /** How much of each repeat comes back again (0 … 0.9). */
    ECHO_FEEDBACK(0f, false),
}

/** [param] moves from where it is to [to], starting at [atMs] in the song's own time, over [overMs] (0: at once). */
data class FxRamp(val param: FxParam, val atMs: Double, val overMs: Double, val to: Float)

/**
 * One transition's effects for one song (1.8.8, Automix): its [ramps] in the song's own time, and the echo's length
 * ([echoMs], a beat of the ending song; 0 for no echo). Ramps of one parameter follow each other without overlapping.
 */
class FxScript(ramps: List<FxRamp>, val echoMs: Double = 0.0) {
    private val byParam: Array<List<FxRamp>> = Array(FxParam.entries.size) { i -> ramps.filter { it.param.ordinal == i }.sortedBy { it.atMs } }
    val ramps: List<FxRamp> = ramps

    /** When the last ramp is over. */
    val endMs: Double = ramps.maxOfOrNull { it.atMs + it.overMs } ?: 0.0

    /** Where [param] stands at [ms] in the song. */
    fun value(param: FxParam, ms: Double): Float {
        var v = param.neutral
        for (r in byParam[param.ordinal]) {
            if (ms < r.atMs) return v
            if (r.overMs > 0 && ms < r.atMs + r.overMs) return between(param, v, r.to, ((ms - r.atMs) / r.overMs).toFloat())
            v = r.to
        }
        return v
    }

    /** Whether everything is back where it leaves the sound as it is, once the script is over. */
    val endsNeutral: Boolean = FxParam.entries.all { value(it, endMs + 1) == it.neutral }

    /** Whether [param] is ever moved. */
    fun moves(param: FxParam) = byParam[param.ordinal].any { it.to != param.neutral }

    companion object {
        private fun between(p: FxParam, a: Float, b: Float, f: Float): Float =
            if (p.logScale && a > 0 && b > 0) exp(ln(a) + (ln(b) - ln(a)) * f) else a + (b - a) * f
    }
}

