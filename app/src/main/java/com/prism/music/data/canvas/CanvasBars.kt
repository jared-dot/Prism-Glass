package com.prism.music.data.canvas

import kotlinx.serialization.Serializable

/** Black bars baked into a video, as shares of its width and height (0.125 top and bottom = a 21:9 film in 16:9). */
@Serializable
data class Bars(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    val any: Boolean get() = left > 0f || top > 0f || right > 0f || bottom > 0f

    companion object { val NONE = Bars() }
}

