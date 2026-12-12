package com.prism.music.playback

/** Compatibility boundary; all automatic length decisions use Prism's original policy. */
internal object DesktopMixPolicy {
    fun autoLengthMs(ending: Tempo?, next: Tempo?): Long = MixLengths.autoLengthMs(ending,next)
}
