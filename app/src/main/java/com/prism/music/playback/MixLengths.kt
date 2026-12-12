package com.prism.music.playback

/** Original automatic crossfade length, without player dependencies. */
object MixLengths {
    private const val AUTO_UNKNOWN_MS = 6_000L
    private const val AUTO_SHORT_MS = 1_500L
    private const val AUTO_INTRO_MAX_MS = 4_000L
    private const val AUTO_MAX_MS = 12_000L
        fun autoLengthMs(ending: Tempo?, next: Tempo?): Long {
            val fade = ending?.fadeOutMs?.takeIf { it >= 0 } ?: return AUTO_UNKNOWN_MS
            val intro = next?.quietIntroMs?.takeIf { it >= 0 } ?: 0L
            return when {
                fade >= AUTO_SHORT_MS -> fade
                intro >= AUTO_SHORT_MS -> minOf(intro, AUTO_INTRO_MAX_MS)
                else -> AUTO_SHORT_MS
            }.coerceIn(AUTO_SHORT_MS, AUTO_MAX_MS)
        }

}
