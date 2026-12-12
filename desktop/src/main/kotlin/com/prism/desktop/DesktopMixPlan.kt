package com.prism.desktop

import com.prism.music.playback.*
import kotlinx.serialization.Serializable
import java.util.Base64
import kotlin.math.abs
import kotlin.math.roundToLong

/** Versioned measurements made from the same decoder and original Prism scan algorithms. */
@Serializable internal data class DesktopTrackAnalysis(
    val durationMs: Long, val tempoData: String?, val keyData: String?, val lufs: Float?,
    val peakDb: Float?, val brightness: Double?, val shapeData: String?, val artist: String?,
) {
    val tempo get()=tempoData?.let(Tempo::decode)
    val key get()=keyData?.let(MusicKey::decode)
    val energy get()=Energy.of(lufs,tempo?.confidence,brightness)
    fun mixSide()=MixSide(tempo,key,shapeData?.let { SongShape.decode(Base64.getDecoder().decode(it)) },durationMs)
    fun dj(id: String)=DjTrack(id,key?.takeIf{it.sure},tempo?.takeIf{it.steady}?.bpm,lufs,artist)
}
/** Index tokens (not media IDs) preserve repeated queue entries. Unknown songs stay at the end. */
internal fun orderDjWindow(queue:List<String>,index:Int,analyses:Map<String,DesktopTrackAnalysis>,flow:DjFlow):List<String>? {
    if(index !in queue.indices)return null
    val indices=(index+1 until minOf(queue.size,index+13)).toList()
    val known=indices.mapNotNull { i -> analyses[queue[i]]?.dj(i.toString()) }
    if(known.size<2)return null
    val start=analyses[queue[index]]?.dj("current")?:DjTrack("current",null,null,null,null)
    val ordered=DjSequencer.order(start,known,flow).map{it.id.toInt()}
    val rest=indices.filterNot{it in ordered}
    return queue.take(index+1)+(ordered+rest).map(queue::get)+queue.drop(index+1+indices.size)
}

/** Original automatic BLEND placement, supported only without a tempo ramp or user adjustments.
 * Unsupported tempo ramps and effect moves fall back to the existing crossfade path. */
internal data class DesktopBlend(val startFrame:Long,val endFrame:Long,val incomingStart:Double) {
    val frames get()=(endFrame-startFrame).toInt()
}
internal fun automaticBlend(a:DesktopTrackAnalysis,b:DesktopTrackAnalysis,start:Double,actualDuration:Double,rate:Int=48_000):DesktopBlend? {
    val placement=MixMoves.place(Move.BLEND,a.mixSide(),b.mixSide())?:return null
    if(abs(placement.ratio-1f)>0.00001f)return null
    if(actualDuration<=0 || abs(actualDuration*1000-a.durationMs)>1000)return null
    if(placement.startMs<start*1000+2000 || placement.lengthMs !in 1000..12000 || placement.startMs+placement.lengthMs>actualDuration*1000)return null
    val first=((placement.startMs/1000.0-start)*rate).roundToLong()
    val last=first+(placement.lengthMs/1000.0*rate).roundToLong()
    if(first<0 || placement.inMs+placement.lengthMs>b.durationMs)return null
    return DesktopBlend(first,last,placement.inMs/1000.0)
}
