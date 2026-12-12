package com.prism.music.playback

import kotlin.math.*

/** Original Prism FFT-band and BS.1770 algorithms, shared by Android and desktop scans. */
object AudioAnalysis {
        private const val BANDS = 16
        /** FFT window of [bandFeatures], in samples: a frame's energy is that of the window starting at it. */
        const val WINDOW = 512

        private fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j xor bit
                if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
            }
            var len = 2
            while (len <= n) {
                val ang = -2 * PI / len
                val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
                var i = 0
                while (i < n) {
                    var cr = 1f; var ci = 0f
                    for (k in 0 until len / 2) {
                        val ar = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                        val ai = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                        re[i + k + len / 2] = re[i + k] - ar; im[i + k + len / 2] = im[i + k] - ai
                        re[i + k] += ar; im[i + k] += ai
                        val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                    }
                    i += len
                }
                len = len shl 1
            }
        }

        /** Log energy in 16 log-spaced bands (80 Hz – 5 kHz), every 10 ms. Indexed [band][frame]. */
        fun bandFeatures(pcm: FloatArray, sr: Int, count: Int = pcm.size): Array<FloatArray> {
            val hop = sr / 100
            val frames = max(0, (count - WINDOW) / hop)
            val edges = IntArray(BANDS + 1) { b ->
                val f = 80.0 * (5000.0 / 80.0).pow(b.toDouble() / BANDS)
                (f * WINDOW / sr).toInt().coerceIn(1, WINDOW / 2)
            }
            val hann = FloatArray(WINDOW) { (0.5 - 0.5 * cos(2 * PI * it / (WINDOW - 1))).toFloat() }
            val outBands = Array(BANDS) { FloatArray(frames) }
            val re = FloatArray(WINDOW); val im = FloatArray(WINDOW)
            for (t in 0 until frames) {
                val off = t * hop
                for (i in 0 until WINDOW) { re[i] = pcm[off + i] * hann[i]; im[i] = 0f }
                fft(re, im)
                for (b in 0 until BANDS) {
                    var e = 0f
                    for (k in edges[b] until max(edges[b] + 1, edges[b + 1])) e += re[k] * re[k] + im[k] * im[k]
                    outBands[b][t] = ln(e + 1e-6f)
                }
            }
            return outBands
        }

        /**
         * Integrated loudness after ITU-R BS.1770 / EBU R128 (what Spotify and YouTube normalize by): the signal
         * K-weighted (a high shelf ~+4 dB above 1.7 kHz, a high-pass at 38 Hz), its power taken over 400 ms blocks every
         * 100 ms, and averaged over the blocks above -70 LUFS and no more than 10 LU below their mean (so silence and
         * quiet passages don't drag it down). For one channel; null for silence or under half a second.
         */
        fun integratedLoudness(pcm: FloatArray, rate: Int, count: Int = pcm.size): Float? {
            val block = (0.4 * rate).toInt()
            val hop = (0.1 * rate).toInt().coerceAtLeast(1)
            if (rate <= 0 || count < block + hop) return null
            // K-weighting: two biquads, worked out for this sample rate.
            val shelf = biquadHighShelf(rate, 1681.974450955533, 3.999843853973347, 0.7071752369554196)
            val pass = biquadHighPass(rate, 38.13547087602444, 0.5003270373238773)
            // The running sum over the last block only (a whole song's of it was 21 MB, once per scan; #373's log).
            val sums = DoubleArray(block + 1)
            val powers = DoubleArray((count - block) / hop + 1)
            var blocks = 0
            var nextEnd = block
            var sum = 0.0
            var s1 = 0.0; var s2 = 0.0; var p1 = 0.0; var p2 = 0.0
            for (i in 0 until count) {
                // Direct form II transposed, one stage into the next.
                val x = pcm[i].toDouble()
                val y1 = shelf[0] * x + s1
                s1 = shelf[1] * x - shelf[3] * y1 + s2
                s2 = shelf[2] * x - shelf[4] * y1
                val y2 = pass[0] * y1 + p1
                p1 = pass[1] * y1 - pass[3] * y2 + p2
                p2 = pass[2] * y1 - pass[4] * y2
                sum += y2 * y2
                val done = i + 1
                sums[done % (block + 1)] = sum
                if (done == nextEnd) {
                    powers[blocks++] = (sum - sums[(done - block) % (block + 1)]) / block
                    nextEnd += hop
                }
            }
            fun lufs(power: Double) = -0.691 + 10 * kotlin.math.log10(power)
            var loudSum = 0.0; var loudCount = 0
            for (b in 0 until blocks) if (powers[b] > 0 && lufs(powers[b]) > -70) { loudSum += powers[b]; loudCount++ }
            if (loudCount == 0) return null
            val relative = lufs(loudSum / loudCount) - 10
            var gatedSum = 0.0; var gatedCount = 0
            for (b in 0 until blocks) if (powers[b] > 0 && lufs(powers[b]) > -70 && lufs(powers[b]) > relative) { gatedSum += powers[b]; gatedCount++ }
            return lufs(if (gatedCount > 0) gatedSum / gatedCount else loudSum / loudCount).toFloat()
        }

        /** [b0, b1, b2, a1, a2] (a0 = 1) for a high shelf (RBJ's cookbook, as BS.1770's stage 1 at any sample rate). */
        private fun biquadHighShelf(rate: Int, fc: Double, gainDb: Double, q: Double): DoubleArray {
            val a = Math.pow(10.0, gainDb / 40)
            val w = 2 * Math.PI * fc / rate
            val cw = kotlin.math.cos(w)
            val alpha = kotlin.math.sin(w) / (2 * q)
            val sa = 2 * kotlin.math.sqrt(a) * alpha
            val b0 = a * ((a + 1) + (a - 1) * cw + sa)
            val b1 = -2 * a * ((a - 1) + (a + 1) * cw)
            val b2 = a * ((a + 1) + (a - 1) * cw - sa)
            val a0 = (a + 1) - (a - 1) * cw + sa
            val a1 = 2 * ((a - 1) - (a + 1) * cw)
            val a2 = (a + 1) - (a - 1) * cw - sa
            return doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }

        /** [b0, b1, b2, a1, a2] (a0 = 1) for a high-pass (BS.1770's stage 2, the "RLB" curve). */
        private fun biquadHighPass(rate: Int, fc: Double, q: Double): DoubleArray {
            val w = 2 * Math.PI * fc / rate
            val cw = kotlin.math.cos(w)
            val alpha = kotlin.math.sin(w) / (2 * q)
            val a0 = 1 + alpha
            return doubleArrayOf((1 + cw) / 2 / a0, -(1 + cw) / a0, (1 + cw) / 2 / a0, -2 * cw / a0, (1 - alpha) / a0)
        }
}
