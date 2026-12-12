package com.prism.music.data.canvas

/**
 * A video's preview frames ("storyboards"): small pictures of the whole video, one every 1, 2 or 5 seconds, sent with
 * the player answer (plan-canvas §1.2, §3.3). Canvas judges a whole video from them without downloading or decoding any
 * of the video itself: is it a still picture, where are its black bars, which seconds move.
 *
 * The spec is "base url|level 0|level 1|…", each level "width#height#count#columns#rows#interval ms#name#sigh"; the last
 * level has the largest frames (160x90). A sheet holds columns x rows frames.
 */
class Storyboard(
    private val base: String,
    private val level: Int,
    private val name: String,
    private val sigh: String,
    val frameW: Int,
    val frameH: Int,
    val count: Int,
    val cols: Int,
    val rows: Int,
    val intervalMs: Long,
) {
    val perSheet: Int get() = cols * rows
    val sheets: Int get() = (count + perSheet - 1) / perSheet

    /** The [n]th sheet's address (the sigh's "$" must be escaped, or YouTube answers 404). */
    fun sheetUrl(n: Int): String =
        base.replace("\$L", level.toString()).replace("\$N", name.replace("\$M", n.toString())) + "&sigh=" + sigh.replace("$", "%24")

    /**
     * Cuts the frames out of sheet number [n] (decoded to grey values) and adds each, reduced to a [Grid], to [out];
     * stops at [count]. A sheet smaller than it should be (the last one often is) gives what it holds.
     */
    fun cut(sheet: Sheet, n: Int, out: MutableList<Grid>) {
        for (i in 0 until perSheet) {
            if (n * perSheet + i >= count) return
            val x0 = (i % cols) * frameW
            val y0 = (i / cols) * frameH
            if (x0 + frameW > sheet.width || y0 + frameH > sheet.height) return
            out += Grid.of(sheet, x0, y0, frameW, frameH)
        }
    }

    /** Where one frame sits: sheet number [sheet], its top-left corner at ([x], [y]) in that sheet. */
    data class Spot(val sheet: Int, val x: Int, val y: Int)

    /** The frame nearest the video's [ms] (the stills of "Pick another part"). */
    fun frameAt(ms: Long): Spot {
        val i = ((ms.coerceAtLeast(0) + intervalMs / 2) / intervalMs).coerceAtMost(count - 1L).toInt()
        val k = i % perSheet
        return Spot(i / perSheet, (k % cols) * frameW, (k / cols) * frameH)
    }

    companion object {
        /** The largest level of [spec]; null when it can't be read. [lengthMs] stands in for a missing interval. */
        fun parse(spec: String?, lengthMs: Long = 0): Storyboard? {
            val parts = spec?.split('|') ?: return null
            if (parts.size < 2) return null
            val f = parts.last().split('#')
            if (f.size < 8) return null
            val w = f[0].toIntOrNull() ?: return null
            val h = f[1].toIntOrNull() ?: return null
            val count = f[2].toIntOrNull() ?: return null
            val cols = f[3].toIntOrNull() ?: return null
            val rows = f[4].toIntOrNull() ?: return null
            if (w <= 0 || h <= 0 || count <= 0 || cols <= 0 || rows <= 0) return null
            // Level 0's interval is 0 (its frames are spread over the video); the larger levels say theirs.
            val interval = f[5].toLongOrNull()?.takeIf { it > 0 } ?: (if (lengthMs > 0) lengthMs / count else return null)
            return Storyboard(parts[0], parts.size - 2, f[6], f[7], w, h, count, cols, rows, interval)
        }
    }
}

/** The real decoder: Android's own. */
object BitmapSheetDecoder : SheetDecoder {
    override fun decode(bytes: ByteArray): Sheet? {
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return try {
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            Sheet(bmp.width, bmp.height, IntArray(px.size) { SheetDecoder.luma(px[it]) })
        } finally {
            bmp.recycle()
        }
    }
}

