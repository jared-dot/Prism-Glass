package com.prism.desktop

import com.prism.desktop.audio.FfmpegDecoder
import com.prism.music.playback.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File
import java.util.Base64
import kotlin.math.abs
import kotlin.math.roundToLong

internal fun analysisIdentity(key:String):String = if(DesktopCatalog.isOnline(key)) "scan1:$key" else File(key).let { "scan1:$key|${it.length()}|${it.lastModified()}" }

/** Explicit / opt-in scans are serialized. A long or interrupted stream is never saved as a full song. */
internal class DesktopMusicAnalysis(private val catalog:DesktopCatalog,private val library:DesktopLibrary) {
    private val gate=Mutex()
    suspend fun cached(keys:List<String>):Map<String,DesktopTrackAnalysis> = withContext(Dispatchers.IO) {
        keys.distinct().mapNotNull { key -> library.trackAnalysis(key)?.let{key to it} }.toMap()
    }
    suspend fun measure(key:String,progress:(String)->Unit):DesktopTrackAnalysis = gate.withLock { withContext(Dispatchers.IO) {
        library.trackAnalysis(key)?.let{return@withContext it}
        val identity=analysisIdentity(key)
        val source=if(DesktopCatalog.isOnline(key))catalog.resolve(key) else File(key).also{require(it.isFile)}.absolutePath
        require(catalog.song(key)?.let{!it.isLive && !it.isEpisode}!=false){"Live streams and podcasts are not scanned for DJ"}
        val sr=11025;val maximum=15*60*sr
        var pcm=FloatArray(sr*180);var count=0;var peak=0f;var artist:String?=null
        progress("Decoding track")
        FfmpegDecoder(source,sampleRate=sr).use { decoder ->
            require(decoder.duration<=900.0){"Track exceeds the 15-minute analysis limit"}
            artist=catalog.song(key)?.primaryArtist?.takeIf{it.isNotBlank()}?:decoder.artist
            val stereo=FloatArray(FfmpegDecoder.MAX_FRAMES*2)
            while(true){
                currentCoroutineContext().ensureActive()
                val n=decoder.read(stereo);if(n==0)break
                require(count+n<=maximum){"Track exceeds the 15-minute analysis limit"}
                if(count+n>pcm.size)pcm=pcm.copyOf(maxOf(count+n,(pcm.size*2).coerceAtMost(maximum)))
                for(i in 0 until n){val l=stereo[i*2];val rr=stereo[i*2+1];require(l.isFinite()&&rr.isFinite());peak=maxOf(peak,abs(l),abs(rr));pcm[count++]=(l+rr)*.5f}
            }
        }
        require(count>=sr*3){"Track too short for analysis"}
        progress("Measuring loudness and rhythm")
        val loud=AudioAnalysis.integratedLoudness(pcm,sr,count)?.plus(3f)?.takeIf{it.isFinite()}
        currentCoroutineContext().ensureActive()
        val bands=AudioAnalysis.bandFeatures(pcm,sr,count)
        val tempo=Tempo.analyze(bands,(sr/100)*1000.0/sr,AudioAnalysis.WINDOW/2*1000.0/sr)
        val brightness=Energy.brightness(bands)?.takeIf{it.isFinite()}
        currentCoroutineContext().ensureActive();progress("Measuring musical key and structure")
        val musicalKey=KeyDetector.detect(pcm,sr,count)
        val shape=SongShape.of(pcm,count,sr)
        val result=DesktopTrackAnalysis((count*1000.0/sr).roundToLong(),tempo?.encode(),musicalKey?.encode(),loud,peak.takeIf{it>0f}?.let{(20*kotlin.math.log10(it.toDouble())).toFloat()},brightness,Base64.getEncoder().encodeToString(shape.encode()),artist)
        currentCoroutineContext().ensureActive();library.saveTrackAnalysis(key,identity,result);result
    }}
}

