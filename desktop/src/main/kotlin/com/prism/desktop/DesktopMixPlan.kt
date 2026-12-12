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

/** Same-rate moves use the original scripts on source PCM. The pre-roll contains the echo catch beat. */
internal data class DesktopMovePlan(val placement:MovePlace,val blend:DesktopBlend,val preRoll:Int,
    val outgoing:FxScript,val incoming:FxScript) {
    val startFrame get()=blend.startFrame
    val endFrame get()=blend.endFrame
    val incomingStart get()=blend.incomingStart
    val frames get()=blend.frames
    val retainedFrames get()=frames+preRoll
}
internal fun automaticMove(a:DesktopTrackAnalysis,b:DesktopTrackAnalysis,start:Double,actualDuration:Double,
    recent:List<Move>,strength:Float=MixMoves.DEFAULT_STRENGTH,sampleRate:Int=48000):DesktopMovePlan? {
    if(!start.isFinite()||!actualDuration.isFinite()||start<0||actualDuration<=0||sampleRate<=0 ||
        abs(actualDuration*1000-a.durationMs)>1000)return null
    val ending=a.mixSide();val next=b.mixSide()
    val preferred=MixMoves.pick(ending,next,recent)
    for(move in listOf(preferred,Move.BLEND).distinct()) {
        val p=MixMoves.place(move,ending,next)?:continue
        // Tempo ramps must be clocked through Sonic before allowing unequal-rate placement.
        if(abs(p.ratio-1f)>0.00001f || p.lengthMs !in 250..12000 || p.inMs<0 ||
            p.startMs+p.lengthMs>actualDuration*1000 || p.inMs+p.lengthMs>b.durationMs)continue
        val (out,inc)=MixMoves.scripts(p,strength)
        if(!inc.endsNeutral || inc.endMs>p.inMs+p.lengthMs)continue
        val first=((p.startMs/1000.0-start)*sampleRate).roundToLong()
        val length=(p.lengthMs/1000.0*sampleRate).roundToLong()
        val earliest=out.ramps.minOfOrNull{it.atMs}?:p.startMs.toDouble()
        val pre=kotlin.math.ceil((p.startMs-earliest).coerceAtLeast(0.0)*sampleRate/1000.0).toInt()
        if(pre>2*sampleRate || first-pre<2L*sampleRate || length<=0)continue
        return DesktopMovePlan(p,DesktopBlend(first,first+length,p.inMs/1000.0),pre,out,inc)
    }
    return null
}

internal fun orderDjContinuation(anchor:String,candidates:List<String>,analyses:Map<String,DesktopTrackAnalysis>,flow:DjFlow):List<String> {
    val known=candidates.distinct().filter{it!=anchor}.mapNotNull{analyses[it]?.dj(it)}
    if(known.isEmpty())return emptyList()
    val start=analyses[anchor]?.dj(anchor)?:DjTrack(anchor,null,null,null,null)
    return DjSequencer.order(start,known,flow).map{it.id}
}

