package com.prism.music.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.prism.music.data.stream.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Scans songs, once each: their tempo and edges for Mix ([Tempo]) and their loudness for normalization
 * ([integratedLoudness]). The song's audio is read from the phone when it's there ([local]: a download, the song
 * cache, a local file), else its smallest stream is fetched whole (1–4 MB, on Wi-Fi unless mobile data is allowed);
 * it's decoded to mono ~11 kHz and measured. Results are kept per song (`mix_tempo` and `song_loudness` prefs).
 */
class MixTempo(
    private val context: Context,
    private val http: OkHttpClient,
    private val streams: StreamResolver,
    /** Where the song's audio is on the phone, if it is (may copy it to the file it's given), else null. */
    private val local: (id: String, scratch: File) -> android.net.Uri? = { _, _ -> null },
    /** Blocks while the playing song is still loading (a scan starting then competed with it); off the main thread. */
    private val yieldToPlaying: () -> Unit = {},
    /** Music is playing right now (DJ mode's quick scans then go one at a time). */
    private val playing: () -> Boolean = { false },
    /** Where each scanned song's outline goes, for the waveform progress bar (1.7.4). */
    private val waves: com.prism.music.data.SongWaves? = null,
    /** Where what's measured goes too, in one table that can be filtered (1.8.3: `song_traits`). */
    private val traits: com.prism.music.data.TraitsSink? = null,
) {
    private val prefs = context.getSharedPreferences("mix_tempo", Context.MODE_PRIVATE)
    /** Song id -> integrated loudness (LUFS; NaN when it couldn't be measured). Also marks a song as scanned. */
    private val loudPrefs = context.getSharedPreferences("song_loudness", Context.MODE_PRIVATE)
    /** Song id -> its loudest sample (dBFS), measured with its loudness since 1.8.0: how far Normalize may lift it. */
    private val peakPrefs = context.getSharedPreferences("song_peak", Context.MODE_PRIVATE)
    /** Song id -> its key ([MusicKey.encode], or "none" when it has no clear one); DJ mode's harmonic ordering. */
    private val keyPrefs = context.getSharedPreferences("song_key", Context.MODE_PRIVATE)
    private val failed = ConcurrentHashMap.newKeySet<String>()
    /** One song at a time: decoding a whole song is the heaviest thing Prism does in the background. */
    private val lock = Mutex()

    /** Forgets what was measured of [id] (another version of it plays now), so it's measured again. */
    fun forget(id: String) {
        for (p in listOf(prefs, loudPrefs, peakPrefs, keyPrefs, quickPrefs)) p.edit().remove(id).apply()
        traits?.forget(id)
    }

    /** Every song measured so far, whole or by a quick scan (what [measuredCount] counts). */
    fun measuredIds(): Set<String> = loudPrefs.all.keys + quickPrefs.all.keys

    /**
     * What the prefs hold of [id], as a `song_traits` row (1.8.3's one-time copy). Its energy goes without brightness,
     * which wasn't kept before 1.8.3 ([Energy.of]).
     */
    fun traitsFromPrefs(id: String): com.prism.music.data.SongTraits? {
        if (scanned(id)) {
            val tempo = cached(id)
            val lufs = loudness(id)
            return com.prism.music.data.SongTraits(id, tempo, key(id), lufs, Energy.of(lufs, tempo?.confidence, null), whole = true)
        }
        val (bpm, confidence, lufs) = quick(id) ?: return null
        val tempo = if (bpm > 0) Tempo(bpm, confidence, 0, 0, 0, 0) else null
        return com.prism.music.data.SongTraits(id, tempo, key(id), lufs, Energy.of(lufs, tempo?.confidence, null), whole = false)
    }

    fun cached(id: String): Tempo? = prefs.getString(id, null)?.let(Tempo::decode)

    /** How many songs have been measured so far, whole or by a quick scan: what a calm ↔ energetic radio has to go by. */
    fun measuredCount(): Int = (loudPrefs.all.keys + quickPrefs.all.keys).size

    /** The song's measured loudness (integrated LUFS), once it's been scanned. */
    fun loudness(id: String): Float? = loudPrefs.getFloat(id, Float.NaN).takeIf { !it.isNaN() }

    /** The song's loudest sample (dBFS), once it's been scanned (by 1.8.0 or later). */
    fun peak(id: String): Float? = peakPrefs.getFloat(id, Float.NaN).takeIf { !it.isNaN() }

    /** Measured before peaks were (1.8.0): Normalize can lift it no more than 6 dB until it's scanned again. */
    private fun noPeak(id: String) = loudness(id) != null && !peakPrefs.contains(id)

    /** The song's key once it's been scanned for one (null for none clear, or not scanned yet). */
    fun key(id: String): MusicKey? = keyPrefs.getString(id, null)?.let(MusicKey::decode)

    /** Scanned for its key by the current [KeyDetector] (with or without a clear answer). */
    fun keyed(id: String) = keyPrefs.getString(id, null)?.let { it.startsWith("${MusicKey.VERSION}|") || it == "none:${MusicKey.VERSION}" } == true

    private fun scanned(id: String) = loudPrefs.contains(id)

    /** Scanned before the song's fade-out and intro were measured (for Mix's Auto length): scanned again once. */
    private fun old(id: String) = prefs.getString(id, null)?.let(Tempo::isOld) == true

    /** [shape]: energy and bass a second at a time, for Automix (1.8.8), kept beside the waveform outline. */
    internal class Scan(val tempo: Tempo?, val lufs: Float?, val key: MusicKey?, val peakDb: Float?, val brightness: Double?, val shape: SongShape? = null)

    // ---------------------------------------------------------------- DJ mode's quick scan

    /** Song id -> "bpm|confidence|lufs" from a [QuickScan] (the full scan's figures win when there are both). */
    private val quickPrefs = context.getSharedPreferences("dj_quick", Context.MODE_PRIVATE)
    /** A few quick scans at once (each is a third of a song, at background priority); separate from the full scans. */
    private val quickGate = kotlinx.coroutines.sync.Semaphore(QUICK_AT_ONCE)

    enum class QuickResult { KEYED, NEEDS_NETWORK, FAILED }

    /** The tempo DJ mode goes by: the full scan's when it's steady, else the quick scan's when that's steady. */
    fun djBpm(id: String): Double? = cached(id)?.takeIf { it.steady }?.bpm ?: quick(id)?.takeIf { it.second >= Tempo.MIN_CONFIDENCE }?.first

    /** The loudness DJ mode goes by (its energy): measured whole, else from the quick scan. */
    fun djLoudness(id: String): Float? = loudness(id) ?: quick(id)?.third

    private fun quick(id: String): Triple<Double, Double, Float?>? = quickPrefs.getString(id, null)?.split('|')?.let { p ->
        val bpm = p.getOrNull(0)?.toDoubleOrNull() ?: return null
        Triple(bpm, p.getOrNull(1)?.toDoubleOrNull() ?: 0.0, p.getOrNull(2)?.toFloatOrNull()?.takeIf { !it.isNaN() })
    }

    /**
     * DJ mode's look at a song: its key, tempo and loudness from three stretches of it ([QuickScan]), fetched by range
     * when it isn't on the phone ([network] allowing). A song already scanned for its key is [QuickResult.KEYED] at once.
     */
    suspend fun quickScan(
        id: String, network: Boolean, priority: Int = android.os.Process.THREAD_PRIORITY_BACKGROUND,
        /** A job Android scheduled (charging, screen off), which has limits of its own rather than [BackgroundBudget]'s. */
        scheduled: Boolean = false,
    ): QuickResult {
        if (keyed(id)) return QuickResult.KEYED
        if (id in failed) return QuickResult.FAILED
        // While music plays, one at a time (Reddit 1.7: "DJ mode is so laggy": three decodes beside playback were too
        // much for mid-range phones); while paused, a few at once.
        // A scheduled job does one at a time, with music off, and doesn't wait behind scans held while the listener's away.
        if (scheduled) return quickScanNow(id, network, priority, scheduled = true)
        return quickGate.withPermit { if (playing()) playingGate.withLock { quickScanNow(id, network, priority, scheduled) } else quickScanNow(id, network, priority, scheduled) }
    }

    /** One quick scan at a time while music plays ([quickScan]). */
    private val playingGate = kotlinx.coroutines.sync.Mutex()

    private suspend fun quickScanNow(id: String, network: Boolean, priority: Int, scheduled: Boolean): QuickResult {
        if (keyed(id)) return QuickResult.KEYED
        return run {
            withContext(Dispatchers.IO) {
                val started = System.nanoTime()
                val before = android.os.Process.getThreadPriority(android.os.Process.myTid())
                android.os.Process.setThreadPriority(priority)
                runCatching { yieldToPlaying() }
                AudioDiagnostics.log("background", "DJ quick scan of $id started")
                try {
                    val (r, bytes) = BackgroundBudget.asJob(scheduled) { quickRead(id, network) } ?: return@withContext QuickResult.NEEDS_NETWORK
                    keyPrefs.edit().putString(id, r.key?.encode() ?: "none:${MusicKey.VERSION}").apply()
                    quickPrefs.edit().putString(id, "${r.tempo?.bpm ?: 0.0}|${r.tempo?.confidence ?: 0.0}|${r.lufs ?: Float.NaN}").apply()
                    traits?.record(com.prism.music.data.SongTraits(id, r.tempo, r.key, r.lufs, Energy.of(r.lufs, r.tempo?.confidence, r.brightness), whole = false))
                    Log.i(
                        TAG, "quick-scanned $id in ${(System.nanoTime() - started) / 1_000_000} ms (${bytes / 1024} KB): key " +
                            (r.key?.let { "${it.name} (${it.camelot})" } ?: "unclear") + ", " +
                            (r.tempo?.let { "%.1f BPM (confidence %.1f)".format(it.bpm, it.confidence) } ?: "no clear beat"),
                    )
                    QuickResult.KEYED
                } catch (e: Exception) {
                    Log.w(TAG, "quick scan of $id failed: $e")
                    failed += id
                    QuickResult.FAILED
                } finally {
                    android.os.Process.setThreadPriority(before)
                    AudioDiagnostics.log("background", "DJ quick scan of $id ended after ${(System.nanoTime() - started) / 1_000_000} ms")
                }
            }
        }
    }

    /** The quick scan's result and the bytes it downloaded; null when the song isn't on the phone and [network] says no. */
    private fun quickRead(id: String, network: Boolean): Pair<QuickScan.Result, Long>? {
        val scratch = File(context.cacheDir, "djq_$id.part")
        val ex = MediaExtractor()
        var ranged: RangedSource? = null
        try {
            var durationMs = 0L
            val uri = local(id, scratch)
            if (uri != null) ex.setDataSource(context, uri, null)
            else {
                if (!network || id.startsWith(com.prism.music.data.model.Song.LOCAL_PREFIX)) return null
                val a = streams.analysisAudio(id)
                if (a.contentLength <= 0) throw java.io.IOException("the stream's length is unknown")
                ranged = RangedSource(http, a.url, a.contentLength)
                ex.setDataSource(ranged)
                durationMs = a.durationSec * 1000
            }
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw java.io.IOException("no audio track")
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            if (fmt.containsKey(MediaFormat.KEY_DURATION)) durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000
            if (durationMs <= 0) throw java.io.IOException("the song's length is unknown")
            val (pieces, sr) = QuickScan.decode(ex, track, QuickScan.windows(durationMs)) ?: throw java.io.IOException("couldn't decode its audio")
            // The extractor takes a failed read for the end of the song. A key from part of one isn't kept (a link that
            // ran out while the scan waited for the listener to come back, say); it's asked again another time.
            ranged?.failure?.let { throw it }
            return QuickScan.analyse(pieces, sr) to (ranged?.fetched ?: 0L)
        } finally {
            ex.release()
            ranged?.close()
            scratch.delete()
        }
    }

    /**
     * Scans the song now if it hasn't been ([network]: whether its audio may be downloaded when it isn't on the phone),
     * and returns its tempo; null when it has none that's clear, or it can't be scanned yet. [edges]: a song scanned
     * before its fade-out and intro were measured is scanned again (only Crossfade's automatic length needs them), and
     * with [key], one scanned before its key was (DJ mode), with [wave], one with no outline for the waveform bar, and
     * with [peak], one scanned before its peak was (Normalize).
     */
    suspend fun measure(
        id: String, network: Boolean = true, edges: Boolean = true, key: Boolean = false, wave: Boolean = false, peak: Boolean = false,
    ): Tempo? {
        fun done() = scanned(id) && !(edges && old(id)) && !(key && !keyed(id)) && !(wave && waves?.has(id) == false) &&
            !(peak && noPeak(id))
        if (done() || id in failed) return cached(id)
        return lock.withLock {
            if (done()) return@withLock cached(id)
            withContext(Dispatchers.IO) {
                val started = System.nanoTime()
                // Decoding a whole song is heavy: at background priority, so the playing song's own loading comes first.
                val before = android.os.Process.getThreadPriority(android.os.Process.myTid())
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                runCatching { yieldToPlaying() }
                AudioDiagnostics.log("background", "song scan of $id started (Normalize/Crossfade/DJ)")
                val r = try {
                    runCatching { scan(id, network) }.onFailure { Log.w(TAG, "scan of $id failed: $it") }
                } finally {
                    android.os.Process.setThreadPriority(before)
                    AudioDiagnostics.log("background", "song scan of $id ended after ${(System.nanoTime() - started) / 1_000_000} ms")
                }
                val s = r.getOrNull()
                when {
                    r.isFailure -> { failed += id; cached(id) }
                    s == null -> cached(id) // not on the phone, and no network for it now
                    else -> {
                        prefs.edit().putString(id, s.tempo?.encode() ?: "none").apply()
                        loudPrefs.edit().putFloat(id, s.lufs ?: Float.NaN).apply()
                        peakPrefs.edit().putFloat(id, s.peakDb ?: Float.NaN).apply()
                        keyPrefs.edit().putString(id, s.key?.encode() ?: "none:${MusicKey.VERSION}").apply()
                        traits?.record(com.prism.music.data.SongTraits(id, s.tempo, s.key, s.lufs, Energy.of(s.lufs, s.tempo?.confidence, s.brightness), whole = true))
                        val ms = (System.nanoTime() - started) / 1_000_000
                        val t = s.tempo
                        Log.i(TAG, "scanned $id in $ms ms: loudness ${s.lufs?.let { "%.1f LUFS".format(it) } ?: "unknown"}, " +
                            (if (t == null) "no clear music" else "%.1f BPM (confidence %.1f), music %d–%d ms, first beat %d ms"
                                .format(t.bpm, t.confidence, t.firstSoundMs, t.lastSoundMs, t.firstBeatMs)) +
                            ", key ${s.key?.let { "${it.name} (${it.camelot}, confidence %.3f)".format(it.confidence) } ?: "unclear"}")
                        t
                    }
                }
            }
        }
    }

    /** Null when the song's audio isn't on the phone and [network] doesn't allow fetching it. */
    private fun scan(id: String, network: Boolean): Scan? {
        val file = File(context.cacheDir, "mix_$id.part")
        try {
            val uri = local(id, file) ?: run {
                if (!network || id.startsWith(com.prism.music.data.model.Song.LOCAL_PREFIX)) return null
                Log.d(TAG, "downloading $id to scan it")
                val a = streams.analysisAudio(id)
                http.newCall(Request.Builder().url(a.url).apply {
                    if (a.contentLength > 0) header("Range", "bytes=0-${a.contentLength - 1}")
                }.build()).execute().use { r ->
                    if (!r.isSuccessful) throw java.io.IOException("audio returned HTTP ${r.code}")
                    file.outputStream().use { out -> r.body.byteStream().copyTo(out) }
                }
                android.net.Uri.fromFile(file)
            }
            return analyse({ decodeAll(uri) ?: throw java.io.IOException("couldn't decode its audio") }, onSamples = { pcm, count, rate ->
                // The waveform progress bar's outline, from the same audio (1.7.4).
                waves?.let { w -> runCatching { w.put(id, com.prism.music.data.SongWaves.outline(pcm, count)) } }
                // Debug builds keep the decoded audio when asked (adb shell touch …/files/mix_dump), for tuning [Tempo.analyze].
                if (com.prism.music.BuildConfig.DEBUG) context.getExternalFilesDir(null)?.let { dir ->
                    if (File(dir, "mix_dump").exists()) runCatching {
                        val bb = java.nio.ByteBuffer.allocate(count * 4).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until count) bb.putFloat(pcm[i])
                        File(dir, "mix_${id}_$rate.f32").writeBytes(bb.array())
                    }
                }
            }).also { s ->
                // Automix's shape of the song (energy and bass a second at a time), beside its outline (1.8.8).
                s.shape?.let { shape -> waves?.let { w -> runCatching { w.putShape(id, shape) } } }
            }
        } finally {
            file.delete()
        }
    }

    /** A song as mono PCM: the first [count] samples of [pcm], at [rate], and its loudest sample before (0 … 1). */
    internal class Decoded(val pcm: FloatArray, val count: Int, val rate: Int, val peak: Float)

    /**
     * The whole file as mono PCM, decimated to roughly 11 kHz. One array, sized from the song's length (it used to grow
     * by doubling, 4 + 8 + 16 MB for a song of 12, and be copied once more at the end).
     */
    private fun decodeAll(uri: android.net.Uri): Decoded? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri, null)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            dec.configure(fmt, null, null, 0)
            dec.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            var factor = max(1, rate / 11025)
            var out = FloatArray(decodedSize(if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000 else 0, rate / factor))
            var count = 0
            val mono = Downmix()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val i = dec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val size = runCatching { ex.readSampleData(dec.getInputBuffer(i)!!, 0) }.getOrDefault(-1)
                        if (size < 0) {
                            dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(i, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                ease()
                val o = dec.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = dec.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    if (count == 0) factor = max(1, rate / 11025)
                } else if (o >= 0) {
                    val buf = dec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val frames = info.size / (channels * (if (isFloat) 4 else 2))
                    mono.add(buf, frames, channels, isFloat, factor) { v ->
                        if (count == out.size) out = out.copyOf(out.size + out.size / 2)
                        out[count++] = v
                    }
                    dec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    if (count > MAX_SECONDS * (rate / factor)) break
                } else if (inputDone && o == MediaCodec.INFO_TRY_AGAIN_LATER && count > 0) {
                    break
                }
            }
            val sr = rate / factor
            if (count < sr * 20) return null
            return Decoded(out, count, sr, mono.peak)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    companion object {
        private const val TAG = "PrismMix"
        /** DJ mode's quick scans running at once. */
        private const val QUICK_AT_ONCE = 3

        /** Room for a song of [lengthMs] at [rate], with a little over; a song whose length isn't known starts at 3 minutes. */
        internal fun decodedSize(lengthMs: Long, rate: Int): Int {
            val seconds = (if (lengthMs > 0) lengthMs / 1000 else 180L).coerceAtMost(MAX_SECONDS.toLong()) + 2
            return (seconds * rate).toInt().coerceAtLeast(1024)
        }

        /**
         * A song's scan from its decoded samples ([decode]; [onSamples] sees them too: the waveform's outline). The
         * samples (a song's are about 11 MB) are read in [hear] and let go when it returns: the steps after it (a wait of
         * its turn, Energy's brightness, the tempo) and the result hold only what was read from them (A16 heap dump,
         * 1.8.7.5). [step] is each analysis step waiting its turn ([ease]).
         */
        internal fun analyse(
            decode: () -> Decoded,
            onSamples: (pcm: FloatArray, count: Int, rate: Int) -> Unit = { _, _, _ -> },
            step: () -> Unit = ::ease,
        ): Scan {
            val heard = hear(decode, onSamples, step)
            step()
            // Energy's brightness from the same bands as the tempo (1.8.3; no extra pass).
            val brightness = runCatching { Energy.brightness(heard.bands) }.getOrNull()
            return Scan(Tempo.analyze(heard.bands, heard.frameMs, offsetMs = heard.offsetMs), heard.lufs, heard.key, heard.peakDb, brightness, heard.shape)
        }

        /** What a scan reads straight from the samples, and none of the samples themselves. */
        private class Heard(val lufs: Float?, val bands: Array<FloatArray>, val frameMs: Double, val offsetMs: Double, val key: MusicKey?, val peakDb: Float?, val shape: SongShape?)

        /** The only frame that holds the decoded samples: they go when it returns. */
        private fun hear(decode: () -> Decoded, onSamples: (pcm: FloatArray, count: Int, rate: Int) -> Unit, step: () -> Unit): Heard {
            val decoded = decode()
            val pcm = decoded.pcm; val rate = decoded.rate; val count = decoded.count
            val lufs = integratedLoudness(pcm, rate, count)?.let { it + MONO_TO_STEREO_DB }
            onSamples(pcm, count, rate)
            // The analysis steps are seconds of work each on a slow phone: each waits its turn too ([ease]).
            step()
            val bands = VideoSync.bandFeatures(pcm, rate, count)
            val frameMs = (rate / 100) * 1000.0 / rate
            step()
            val key = runCatching { KeyDetector.detect(pcm, rate, count) }.getOrNull()
            val peakDb = decoded.peak.takeIf { it > 0f }?.let { (20 * kotlin.math.log10(it.toDouble())).toFloat() }
            // Automix's shape: one pass of two low-passes over the samples, about half a kilobyte kept (1.8.8).
            val shape = runCatching { SongShape.of(pcm, count, rate) }.getOrNull()
            return Heard(lufs, bands, frameMs, VideoSync.WINDOW / 2 * 1000.0 / rate, key, peakDb, shape)
        }

        /** When the sound last ran dry (SystemClock.elapsedRealtime; set by the playback service). */
        @Volatile var lastUnderrunAt = 0L

        /**
         * A scan's decoding steps aside while the sound has run dry in the last few seconds (GitHub #103: on a budget
         * phone, a song scan of a minute's work kept running while the output starved, again and again). Called from
         * the decode loops, off the main thread.
         */
        fun ease() {
            var waited = 0
            while (android.os.SystemClock.elapsedRealtime() - lastUnderrunAt < EASE_AFTER_UNDERRUN_MS && waited < MAX_EASE_MS) {
                Thread.sleep(250); waited += 250
            }
            // And on a phone with few cores, while the listener scrolls or taps (GitHub #343: a Redmi A3 lagged
            // scrolling playlists while the next songs were decoded beside it).
            waited = 0
            while (waited < MAX_TOUCH_WAIT_MS && stepsAside(slowPhone, touchDown, android.os.SystemClock.uptimeMillis() - touchedAt, urgentScans.get())) {
                Thread.sleep(100); waited += 100
            }
            // And within what the processor can spare out of sight (#373: Android closed Prism for it). A song's end waiting
            // for a scan doesn't wait for that.
            BackgroundBudget.pace { urgentScans.get() == 0 }
        }

        /**
         * Which of the songs up next get their whole-song scan: on screen, the playing one and those coming ([ahead]); out
         * of sight, only the very next song, whose volume is what's about to be heard (the rest wait until it's their
         * turn, and may never come: A16, 1.8.2: four songs scanned at once took a core and a half for a minute). The
         * playing song itself is only worth scanning out of sight for what reads it as it plays ([readsPlaying]: Crossfade
         * its ending, the waveform bar its outline).
         */
        internal fun worthScanning(comingUp: List<String>, playing: String?, onScreen: Boolean, readsPlaying: Boolean, ahead: Int): List<String> {
            val coming = comingUp.filter { it != playing }.take(if (onScreen) ahead else 1)
            return if (playing != null && (onScreen || readsPlaying)) listOf(playing) + coming else coming
        }

        /** Whether this phone's scans make way for the listener's touches: few cores, little memory or Performance mode. */
        @Volatile var slowPhone: () -> Boolean = { false }
        @Volatile private var touchDown = false
        @Volatile private var touchedAt = -TOUCH_QUIET_MS
        /** Scans the song's end is waiting for (Crossfade near the end of a song): no scan steps aside meanwhile. */
        private val urgentScans = java.util.concurrent.atomic.AtomicInteger()

        /** Every touch on Prism's screen (MainActivity.dispatchTouchEvent): a volatile write or two, nothing more. */
        fun touched(action: Int) {
            touchedAt = android.os.SystemClock.uptimeMillis()
            when (action) {
                android.view.MotionEvent.ACTION_DOWN -> touchDown = true
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> touchDown = false
            }
        }

        /**
         * A scan waits while a finger is on the screen and for [TOUCH_QUIET_MS] after the last touch (a fling goes on
         * after the finger's lifted), on slow phones only, and never while a song's end is waiting for a scan.
         */
        internal fun stepsAside(slow: () -> Boolean, down: Boolean, sinceTouchMs: Long, urgent: Int): Boolean =
            (down || sinceTouchMs < TOUCH_QUIET_MS) && urgent == 0 && slow()

        /** Cores, memory and Performance mode, as [slowPhone] reads them. */
        internal fun isSlowPhone(cores: Int, mayBeSlow: Boolean, performanceMode: Boolean) = cores <= 4 || mayBeSlow || performanceMode

        /** [block] is a scan a song's end waits for: other scans stop stepping aside for touches until it's done. */
        internal suspend fun <T> urgently(block: suspend () -> T): T {
            urgentScans.incrementAndGet()
            try { return block() } finally { urgentScans.decrementAndGet() }
        }

        private const val TOUCH_QUIET_MS = 2_000L
        /** A minute at most per step: a scan still finishes while someone scrolls on and on. */
        private const val MAX_TOUCH_WAIT_MS = 60_000

        private const val EASE_AFTER_UNDERRUN_MS = 4_000L
        /** At most this long per step, so a scan still finishes on a phone that keeps running dry. */
        private const val MAX_EASE_MS = 4_000
        /** Longer than this (a DJ set, an hour-long mix) isn't measured past this point. */
        private const val MAX_SECONDS = 15 * 60
        /**
         * The scan hears the song in mono (left and right averaged), which reads about 3 dB quieter than both channels
         * counted apart, as LUFS does (exactly 3 dB for a centred sound, more for a wide one).
         */
        private const val MONO_TO_STEREO_DB = 3.0f

        fun integratedLoudness(pcm: FloatArray, rate: Int, count: Int = pcm.size): Float? =
            AudioAnalysis.integratedLoudness(pcm, rate, count)
    }
}
