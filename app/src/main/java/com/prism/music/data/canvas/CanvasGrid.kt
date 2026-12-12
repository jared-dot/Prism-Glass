package com.prism.music.data.canvas

/** A decoded sheet as grey values (0..255), row by row. */
class Sheet(val width: Int, val height: Int, val luma: IntArray)

/** Turns a sheet's bytes (a JPEG or WebP) into grey values. Behind an interface so tests need no Android. */
fun interface SheetDecoder {
    fun decode(bytes: ByteArray): Sheet?

    companion object {
        /** Grey value of an ARGB pixel, by the eye's weights (green counts most). */
        fun luma(argb: Int): Int = ((argb shr 16 and 255) * 3 + (argb shr 8 and 255) * 6 + (argb and 255)) / 10
    }
}

/** One preview frame reduced to [W] x [H] grey values (0..255), row by row: all the judging needs. */
class Grid(val v: IntArray) {
    init { require(v.size == W * H) }

    operator fun get(x: Int, y: Int): Int = v[y * W + x]

    companion object {
        const val W = 32
        const val H = 18

        /** The average of each cell of the [w] x [h] frame at ([x0], [y0]) in [sheet]. */
        fun of(sheet: Sheet, x0: Int, y0: Int, w: Int, h: Int): Grid {
            val out = IntArray(W * H)
            for (cy in 0 until H) for (cx in 0 until W) {
                val ya = y0 + cy * h / H
                val yb = (y0 + (cy + 1) * h / H).coerceAtLeast(ya + 1)
                val xa = x0 + cx * w / W
                val xb = (x0 + (cx + 1) * w / W).coerceAtLeast(xa + 1)
                var sum = 0; var n = 0
                for (y in ya until yb) for (x in xa until xb) { sum += sheet.luma[y * sheet.width + x]; n++ }
                out[cy * W + cx] = if (n > 0) sum / n else 0
            }
            return Grid(out)
        }

        /** A grid as text (base64 of its bytes), for saved fixtures and diagnostics. */
        fun encode(g: Grid): String = java.util.Base64.getEncoder().encodeToString(ByteArray(W * H) { g.v[it].coerceIn(0, 255).toByte() })

        fun decode(s: String): Grid = java.util.Base64.getDecoder().decode(s.trim()).let { b -> Grid(IntArray(W * H) { b[it].toInt() and 255 }) }
    }
}
