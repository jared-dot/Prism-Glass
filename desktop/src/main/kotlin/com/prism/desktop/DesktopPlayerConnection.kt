package com.prism.desktop

import com.prism.desktop.audio.FfmpegDecoder
import com.prism.desktop.audio.PcmOutput
import com.prism.desktop.audio.TrackPcm
import com.prism.desktop.audio.DesktopStemPair
import com.prism.desktop.audio.PcmTail
import com.prism.desktop.audio.mixCrossfade
import com.prism.desktop.audio.mixPrismMove
import com.prism.desktop.audio.MoveFx
import com.prism.music.playback.Move
import com.prism.music.playback.MixMoves
import com.prism.music.data.prefs.CrossfadeCurve
import com.prism.desktop.audio.sourcePosition
import com.prism.desktop.audio.DspSettings
import com.prism.music.playback.EqProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** One authoritative desktop playback state. Decoder/DSP/output are owned by a worker, never the UI. */
internal class DesktopPlayerConnection(private val catalog: DesktopCatalog): AutoCloseable {
    data class State(val queue: List<String> = emptyList(), val index: Int = -1, val title:String="", val artist:String="",
        val art:ByteArray?=null,val position:Double=0.0,val duration:Double=0.0,val playing:Boolean=false,
        val ready:Boolean=false,val buffering:Boolean=false,val volume:Double=.8,val rate:Double=1.0,val pitch:Int=0,
        val underruns:Long=0,val error:String?=null,val usingStems:Boolean=false,val mixMove:String?=null) { val path:String? get()=queue.getOrNull(index) }
    private val mutable=MutableStateFlow(State());val state=mutable.asStateFlow()
    private val worker=Executors.newSingleThreadExecutor { Thread(it,"prism-pcm-worker").apply { isDaemon=true } }
    private val preloader=Executors.newSingleThreadExecutor { Thread(it,"prism-next-track").apply { isDaemon=true } }
    private val images=Executors.newSingleThreadExecutor { Thread(it,"prism-artwork").apply{isDaemon=true} }
    private val closed=AtomicBoolean(false)
    private val lock=Any()
    @Volatile private var generation=0L
    @Volatile private var wantPlaying=false
    private var output:PcmOutput?=null
    @Volatile private var dsp=DspSettings()
    fun effects(gain:Float,spatial:Float,eq:EqProfile?) { dsp=DspSettings(gain.coerceIn(-24f,20f),spatial.coerceIn(0f,1f),eq) }
    @Volatile private var crossfadeSeconds=0.0
    // True when audio from a future queue entry has been committed to the native ring.
    @Volatile private var schedulingAhead=false
    @Volatile private var crossfadeCurve=CrossfadeCurve.EQUAL_POWER
    fun crossfade(seconds:Double,curve:CrossfadeCurve=CrossfadeCurve.EQUAL_POWER) {
        if(seconds.isFinite()) crossfadeSeconds=seconds.coerceIn(0.0,10.0)
        crossfadeCurve=curve
    }
    @Volatile private var autoBlend=false
    @Volatile private var measuredTracks:Map<String,DesktopTrackAnalysis> = emptyMap()
    fun setAutoBlend(enabled:Boolean)=synchronized(lock){
        if(autoBlend!=enabled){autoBlend=enabled;val s=mutable.value
            if(schedulingAhead&&s.path!=null)load(s.queue,s.index,s.position,wantPlaying)
        }
    }
    @Volatile private var mixStrength=MixMoves.DEFAULT_STRENGTH
    fun setMixStrength(value:Float){if(value.isFinite())mixStrength=value.coerceIn(0f,1f)}
    fun appendDj(expected:List<String>,index:Int,ordered:List<String>):Boolean=synchronized(lock){
        val s=mutable.value
        if(closed.get()||schedulingAhead||repeat||s.queue!=expected||s.index!=index||ordered.isEmpty())return@synchronized false
        val additions=ordered.distinct().filterNot{it in s.queue}.take(12)
        if(additions.isEmpty())return@synchronized false
        applyEdit(DesktopQueuePolicy.Edit(s.queue+additions,index));true
    }
    fun mixAnalyses(values:Map<String,DesktopTrackAnalysis>){measuredTracks=values.toMap()}
    fun reorderDj(expected:List<String>,index:Int,ordered:List<String>):Boolean=synchronized(lock){
        val s=mutable.value
        if(s.queue!=expected || s.index!=index || ordered.take(index+1)!=expected.take(index+1) || ordered.groupingBy{it}.eachCount()!=expected.groupingBy{it}.eachCount())return@synchronized false
        applyEdit(DesktopQueuePolicy.Edit(ordered,index));true
    }
    private var repeat=false
    private var rates:Map<String,Double> = emptyMap()
    private var pitches:Map<String,Int> = emptyMap()
    private var lastDeviceRecoveryNanos: Long? = null
    @Volatile private var outputDevice = ""
    fun selectOutput(id: String) = synchronized(lock) {
        if (outputDevice != id) {
            outputDevice = id
            val s = mutable.value
            if (s.path != null) load(s.queue, s.index, s.position, wantPlaying)
        }
    }

    private fun current(g:Long)=!closed.get() && generation==g
    private inline fun update(g:Long, change:(State)->State){ synchronized(lock){if(current(g)) mutable.value=change(mutable.value)} }
    fun playQueue(paths:List<String>,index:Int)=synchronized(lock){load(paths.toList(),index,0.0,true)}
    fun preparePeerQueue(paths: List<String>, index: Int, seconds: Double, repeatAll: Boolean): Long? = synchronized(lock) {
        if (closed.get() || wantPlaying || paths.isEmpty() || index !in paths.indices || paths.any { speed(it)!=1.0 || pitch(it)!=0 }) return@synchronized null
        repeat = repeatAll
        load(paths, index, seconds, false)
        generation
    }
    fun peerPlaybackMatches(token:Long,paths:List<String>,index:Int)=synchronized(lock){current(token)&&mutable.value.queue==paths&&mutable.value.index==index}
    fun abortPeerPlayback(token:Long,paths:List<String>,index:Int)=synchronized(lock){
        if(peerPlaybackMatches(token,paths,index)){wantPlaying=false;output?.pause(true);mutable.value=mutable.value.copy(playing=false)}
    }
    fun peerQueueMatches(token: Long, paths: List<String>, index: Int) = synchronized(lock) {
        current(token) && mutable.value.queue == paths && mutable.value.index == index && !wantPlaying
    }
    fun seekPeerQueue(token: Long, paths: List<String>, index: Int, seconds: Double): Long? = synchronized(lock) {
        if (!peerQueueMatches(token,paths,index)) return@synchronized null
        load(paths,index,seconds.coerceIn(0.0,mutable.value.duration.takeIf { it>0 } ?: seconds),false)
        generation
    }
    fun commitPeerQueue(token: Long, paths: List<String>, index: Int, play: Boolean): Boolean = synchronized(lock) {
        if (!peerQueueMatches(token,paths,index) || !mutable.value.ready) return@synchronized false
        if (play) requestPlaying(true)
        true
    }
    fun cancelPeerQueue(token:Long, old:State, oldRepeat:Boolean) = synchronized(lock) {
        if (!current(token) || wantPlaying) return@synchronized
        repeat=oldRepeat
        if(old.path!=null) load(old.queue,old.index,old.position,false)
        else { generation++;output?.pause(true);output=null;mutable.value=State(volume=old.volume) }
    }
    fun pausePeerQueue(paths: List<String>, index: Int, playing:Boolean): Long? = synchronized(lock) {
        if (mutable.value.queue != paths || mutable.value.index != index || wantPlaying!=playing) return@synchronized null
        wantPlaying=false; output?.pause(true); mutable.value=mutable.value.copy(playing=false)
        if (wantPlaying) null else (mutable.value.position*1000).toLong().coerceAtLeast(0)
    }
    fun peerPortableModes(paths:List<String>)=synchronized(lock){paths.all{speed(it)==1.0 && pitch(it)==0}}
    fun peerRepeatAll(): Boolean = synchronized(lock) { repeat }
    fun peerWantsPlayback(): Boolean = synchronized(lock) { wantPlaying }
    fun restoreQueue(paths:List<String>,index:Int,seconds:Double)=synchronized(lock){if(mutable.value.queue.isEmpty()) load(paths.toList(),index,seconds,false)}
    fun toggle()=synchronized(lock){val s=mutable.value;if(s.path!=null){
        if(s.error!=null || (!s.ready&&!s.buffering)) load(s.queue,s.index,if(s.duration>0&&s.position>=s.duration-.1)0.0 else s.position,true)
        else { wantPlaying=!wantPlaying; if(!wantPlaying) output?.pause(true); mutable.value=s.copy(playing=wantPlaying&&s.ready) }
    }}
    fun requestPlaying(play: Boolean) = synchronized(lock) {
        if (wantPlaying != play || (play && mutable.value.error != null)) toggle()
    }
    fun next()=synchronized(lock){advance(1)}
    fun previous()=synchronized(lock){val s=mutable.value;if(s.position>3)load(s.queue,s.index,0.0,wantPlaying)else advance(-1)}
    fun seek(seconds:Double)=synchronized(lock){val s=mutable.value;if(s.path!=null&&seconds.isFinite())load(s.queue,s.index,seconds.coerceIn(0.0,s.duration.takeIf{it>0}?:seconds.coerceAtLeast(0.0)),wantPlaying)}
    fun volume(value:Double)=synchronized(lock){if(value.isFinite()){val v=value.coerceIn(0.0,1.0);mutable.value=mutable.value.copy(volume=v);output?.volume(v)}}
    fun rates(values:Map<String,Double>)=adjustments(values,pitches)
    fun adjustments(values:Map<String,Double>, pitchValues:Map<String,Int>)=synchronized(lock){
        rates=values.toMap();pitches=pitchValues.toMap();val s=mutable.value;val key=s.path
        if(key!=null&&(s.rate!=speed(key)||s.pitch!=pitch(key))) load(s.queue,s.index,s.position,wantPlaying)
    }
    fun setRepeat(on:Boolean)=synchronized(lock){
        if(repeat!=on){repeat=on;val s=mutable.value;if(schedulingAhead&&s.path!=null)load(s.queue,s.index,s.position,wantPlaying)}
    }
    fun addNext(path:String)=synchronized(lock){val s=mutable.value;if(s.index<0) load(listOf(path),0,0.0,true) else {
        val queue=s.queue.toMutableList().apply{add(s.index+1,path)}
        if(schedulingAhead) load(queue,s.index,s.position,wantPlaying) else mutable.value=s.copy(queue=queue)
    }}
    // Queue boundary edits invalidate prefetched PCM when necessary. Index moves always rebase the
    // consumed-frame clock's current segment; avoid a stale internal index even for duplicate tracks.
    private fun applyEdit(edit:DesktopQueuePolicy.Edit) {
        val old=mutable.value
        if(edit.queue==old.queue&&edit.index==old.index)return
        if(old.index<0){load(edit.queue,edit.index,0.0,true);return}
        if(schedulingAhead||edit.index!=old.index)load(edit.queue,edit.index,old.position,wantPlaying)
        else mutable.value=old.copy(queue=edit.queue,index=edit.index)
    }
    fun appendQueue(key:String)=synchronized(lock){if(key.isNotBlank())applyEdit(DesktopQueuePolicy.append(mutable.value.queue,mutable.value.index,key))}
    fun moveQueue(from:Int,to:Int)=synchronized(lock){val s=mutable.value;applyEdit(DesktopQueuePolicy.move(s.queue,s.index,from,to))}
    fun removeQueue(at:Int)=synchronized(lock){val s=mutable.value;applyEdit(DesktopQueuePolicy.removeUpcoming(s.queue,s.index,at))}
    fun shuffleUpcoming()=synchronized(lock){val s=mutable.value;applyEdit(DesktopQueuePolicy.shuffleUpcoming(s.queue,s.index))}
    private fun speed(key:String)=rates[key]?.takeIf{it.isFinite()}?.coerceIn(.5,2.0)?:1.0
    private fun pitch(key:String)=(pitches[key]?:0).coerceIn(-12,12)
    private fun advance(delta:Int){val s=mutable.value;val i=s.index+delta
        if(i in s.queue.indices)load(s.queue,i,0.0,true)
        else if(repeat&&s.queue.isNotEmpty()&&delta>0)load(s.queue,0,0.0,true)
        else {wantPlaying=false;output?.pause(true);mutable.value=s.copy(playing=false,ready=false,buffering=false)}
    }
    // Must be called under lock. Cancelling invalidates every queued/late result and immediately silences the old sink.
    private fun load(queue:List<String>,index:Int,seconds:Double,play:Boolean){
        if(closed.get())return
        val key=queue.getOrNull(index)?:return;val g=++generation;wantPlaying=play;schedulingAhead=false;output?.pause(true);output=null
        val old=mutable.value;val song=catalog.song(key);val rate=speed(key);val pitch=pitch(key)
        val start=seconds.takeIf{it.isFinite()&&it>=0}?:0.0
        mutable.value=State(queue,index,catalog.title(key),song?.artistText.orEmpty(),old.art.takeIf{old.path==key},start,
            if(old.path==key)old.duration else song?.durationSec?.toDouble()?:0.0,volume=old.volume,rate=rate,pitch=pitch,buffering=true)
        worker.execute { if(current(g))runTrack(g,index,key,start,rate,pitch) }
        requestArtwork(g,key)
    }
    private fun requestArtwork(g:Long,key:String) {
        val url=catalog.song(key)?.thumbnail ?: return
        images.execute { if(current(g)) catalog.artwork(url)?.let { art -> update(g) { if(it.path==key) it.copy(art=art) else it } } }
    }
    @Volatile private var stemPair:DesktopStemPair?=null
    @Volatile private var nextStems: DesktopStemPair? = null
    fun stageNextStems(currentKey: String, pair: DesktopStemPair): Boolean = synchronized(lock) {
        val s = mutable.value
        if (closed.get() || s.path != currentKey || nextCandidate(s.index)?.key != pair.key) return@synchronized false
        nextStems = pair
        true
    }

    fun clearNextStems() { nextStems = null }
    @Volatile private var vocalLevel=0f
    fun karaokeLevel(value:Float){if(value.isFinite())vocalLevel=value.coerceIn(0f,1f)}
    fun enableKaraoke(pair:DesktopStemPair,level:Float):Boolean=synchronized(lock){
        val s=mutable.value
        if(closed.get()||s.path!=pair.key)return@synchronized false
        karaokeLevel(level);stemPair=pair
        nextStems = null
        if (!s.usingStems) load(s.queue,s.index,s.position,wantPlaying)
        true
    }
    fun disableKaraoke()=synchronized(lock){
        nextStems = null
        val pair=stemPair;stemPair=null;val s=mutable.value
        if(pair!=null&&s.path==pair.key&&!closed.get())load(s.queue,s.index,s.position,wantPlaying)
    }
    private fun openTrack(key:String,start:Double,rate:Double,pitch:Int,settings:DspSettings):TrackPcm {
        val stem=stemPair?.takeIf{it.key==key} ?: nextStems?.takeIf{it.key==key}
        return TrackPcm(key,start,rate,pitch,if(stem==null)source(key)else null,settings,stem){vocalLevel}
    }
    private fun source(key:String)=if(DesktopCatalog.isOnline(key))catalog.resolve(key) else File(key).also{require(it.isFile){"File missing"}}.absolutePath
    private data class Candidate(val index:Int,val key:String,val rate:Double,val pitch:Int,val settings:DspSettings,val preparedStems:DesktopStemPair?)
    private fun nextCandidate(index:Int):Candidate?=synchronized(lock){
        val q=mutable.value.queue;val i=if(index+1 in q.indices)index+1 else if(repeat&&q.isNotEmpty())0 else -1
        q.getOrNull(i)?.let{Candidate(i,it,speed(it),pitch(it),dsp,nextStems?.takeIf { pair -> pair.key == it })}
    }
    /** Cancellable, bounded predecoder. The FFmpeg handle is exclusively transferred, never used concurrently. */
    private inner class NextTrack(val g:Long,val candidate:Candidate,val frames:Int,val start:Double=0.0) {
        private var abandoned=false;private var prepared:TrackPcm?=null
        init { preloader.execute {
            var made:TrackPcm?=null
            try {
                if(current(g)&&active()) {
                    val c=candidate;val track=openTrack(c.key,start,c.rate,c.pitch,c.settings);made=track
                    track.prime(frames,c.settings){current(g)&&active()}
                    synchronized(this){if(!abandoned&&current(g)&&track.primedFrames>0){prepared=track;made=null}}
                }
            } catch(_:Exception) { /* Fall back to the ordinary next-track path if preloading fails. */ }
            finally { runCatching{made?.close()} }
        } }
        @Synchronized private fun active()=!abandoned
        @Synchronized fun readyFor(frames:Int)= (prepared?.primedFrames?:0)>=frames
        @Synchronized fun take():TrackPcm? {val result=prepared;prepared=null;abandoned=true;return result}
        fun cancel(){val track=take();runCatching{track?.close()}}
    }
    private data class ClockSegment(val boundary:Long,val index:Int,val key:String,val start:Double,val rate:Double,val pitch:Int,val duration:Double,val title:String,val artist:String,val usingStems:Boolean,val mixMove:String?)
    private fun segment(track:TrackPcm,index:Int,boundary:Long,start:Double,mixMove:String?=null):ClockSegment {
        val song=catalog.song(track.key)
        return ClockSegment(boundary,index,track.key,start,track.rate,track.pitch,track.duration.takeIf{it>0}?:song?.durationSec?.toDouble()?:0.0,
            song?.title?:track.title?.takeIf(String::isNotBlank)?:catalog.title(track.key),song?.artistText?:track.artist.orEmpty(),track.stems != null,mixMove)
    }
    private fun runTrack(g:Long,index:Int,key:String,start:Double,rate:Double,pitch:Int){
        var track:TrackPcm?=null;var next:NextTrack?=null
        try {
            track=openTrack(key,start,rate,pitch,dsp)
            if(!current(g))return
            PcmOutput(outputDevice).use { sink ->
                synchronized(lock){if(!current(g))return;output=sink;sink.volume(mutable.value.volume)}
                val raw=FloatArray(4096*2);val incoming=FloatArray(4096*2)
                var written=0L;var started=false;var eof=false;var lastTick=0L
                var playingSegment=segment(track!!,index,0,start)
                val upcoming=java.util.ArrayDeque<ClockSegment>()
                var boundaryReserved=false
                update(g){it.copy(title=playingSegment.title,artist=playingSegment.artist,duration=playingSegment.duration,usingStems=playingSegment.usingStems)}
                fun tick(force:Boolean=false){
                    if(!current(g))return
                    if (sink.stopped()) {
                        synchronized(lock) {
                            if (current(g)) {
                                val now = System.nanoTime()
                                check(lastDeviceRecoveryNanos?.let { now - it > 2_000_000_000L } != false) { "Audio output repeatedly disconnected" }
                                lastDeviceRecoveryNanos = now
                                val s = mutable.value
                                load(s.queue, s.index, s.position, wantPlaying)
                            }
                        }
                        return
                    }
                    val ready=started||sink.queued()>=4800||eof
                    if(ready)started=true
                    synchronized(lock){if(!current(g))return;sink.pause(!wantPlaying||!started)}
                    val consumed=sink.consumed()
                    while(upcoming.firstOrNull()?.let{it.boundary<=consumed}==true){
                        playingSegment=upcoming.removeFirst();val seg=playingSegment
                        synchronized(lock){if(current(g)){
                            schedulingAhead=upcoming.isNotEmpty()||boundaryReserved
                            mutable.value=mutable.value.copy(index=seg.index,title=seg.title,artist=seg.artist,art=null,duration=seg.duration,rate=seg.rate,pitch=seg.pitch,position=seg.start,usingStems=seg.usingStems,mixMove=seg.mixMove)
                            requestArtwork(g,seg.key)
                        }}
                    }
                    val now=System.nanoTime();if(force||now-lastTick>=50_000_000){lastTick=now;val seg=playingSegment
                        update(g){it.copy(position=sourcePosition(seg.start,consumed,seg.boundary,seg.rate,seg.duration),ready=started,playing=started&&wantPlaying,buffering=!started,underruns=sink.underruns())}
                    }
                }
                fun push(data:FloatArray,offset:Int,frames:Int){var off=0;while(current(g)&&off<frames){
                    val n=sink.write(data,offset+off,frames-off);check(n>=0){"Audio output closed"};off+=n;written+=n;tick();if(n==0)Thread.sleep(5)
                }}
                var playingIndex=index
                var decodedPrefix=0L
                val recentMoves=ArrayDeque<Move>()
                try {
                    while(current(g)) {
                        val active=track ?: break
                        val manualOverlap=(crossfadeSeconds*FfmpegDecoder.RATE).toInt()
                        val fullEstimate=if(active.duration>active.start)((active.duration-active.start)*FfmpegDecoder.RATE/active.rate).toLong() else 0L
                        var overlap=manualOverlap
                        var estimated=fullEstimate
                        var tail=PcmTail(if(estimated>overlap*2L)overlap else 0)
                        var decoded=decodedPrefix
                        var plan:DesktopMovePlan?=null
                        var plannedCandidate:Candidate?=null
                        var attempt=true
                        var lastPlanAnalyses:Map<String,DesktopTrackAnalysis>?=null
                        var lastPlanCandidate:Candidate?=null
                        var reserved:TrackPcm?=null
                        var reservedCandidate:Candidate?=null
                        fun abandonPlan(){
                            next?.cancel();next=null;tail.drain(emit=::push);plan=null;plannedCandidate=null
                            overlap=manualOverlap;estimated=fullEstimate;tail=PcmTail(if(estimated>overlap*2L)overlap else 0);attempt=false
                        }
                        while(current(g)){
                            if(started&&!wantPlaying){tick();Thread.sleep(15);continue}
                            val candidate=nextCandidate(playingIndex)
                            if(plan!=null && (!autoBlend || candidate!=plannedCandidate))abandonPlan()
                            if(next?.candidate!=candidate){next?.cancel();next=null}
                            // Reconsider only when the analysis map or next entry changes, before any tail is retained.
                            val scans=measuredTracks
                            if(attempt && autoBlend && plan==null && tail.frames==0 && candidate!=null && active.rate==1.0 && active.pitch==0 && candidate.rate==1.0 && candidate.pitch==0 && (scans!==lastPlanAnalyses || candidate!=lastPlanCandidate)){
                                lastPlanAnalyses=scans;lastPlanCandidate=candidate
                                val a=scans[active.key];val b=scans[candidate.key]
                                val chosen=if(a!=null&&b!=null)automaticMove(a,b,active.start,active.duration,recentMoves.toList(),mixStrength)else null
                                if(chosen!=null && chosen.startFrame-chosen.preRoll>=decoded+2L*FfmpegDecoder.RATE){
                                    next?.cancel();next=null;plan=chosen;plannedCandidate=candidate;overlap=chosen.frames;estimated=chosen.endFrame;tail=PcmTail(chosen.retainedFrames)
                                }
                            }
                            if(next==null&&candidate!=null&&(estimated==0L||estimated-decoded<=20L*FfmpegDecoder.RATE))
                                next=NextTrack(g,candidate,overlap+8192,plan?.incomingStart?:0.0)
                            val activePlan=plan
                            if(activePlan!=null && decoded>=activePlan.endFrame){
                                // Only cut the ending track after both complete overlaps are in hand and the queue boundary is reserved.
                                val prepared=next?.takeIf{it.candidate==candidate && it.readyFor(overlap)}?.take()
                                if(prepared!=null && candidate!=null && tail.frames==activePlan.retainedFrames){
                                    val ok=synchronized(lock){if(current(g)&&autoBlend&&nextCandidate(playingIndex)==candidate){schedulingAhead=true;boundaryReserved=true;true}else false}
                                    if(ok){reserved=prepared;reservedCandidate=candidate;break}
                                }
                                prepared?.close();abandonPlan();continue
                            }
                            val request=if(activePlan!=null)minOf(raw.size/2,(activePlan.endFrame-decoded).coerceAtLeast(0).toInt())else raw.size/2
                            val n=active.read(raw,request,dsp)
                            if(n==0){if(plan!=null)abandonPlan();break}
                            decoded+=n
                            if(estimated>0&&estimated-decoded<=tailCapacityWindow(plan?.retainedFrames?:overlap))tail.append(raw,n,::push)
                            else push(raw,0,n)
                            tick()
                        }
                        if(!current(g)){reserved?.close();return}
                        val candidate=reservedCandidate?:nextCandidate(playingIndex)
                        val available=reserved?:next?.takeIf{it.candidate==candidate}?.take()
                        next?.cancel();next=null
                        if(available==null||candidate==null){tail.drain(emit=::push);break}
                        // Reserve this queue boundary before emitting incoming frames, so an edit can invalidate it.
                        val accepted=reserved!=null||synchronized(lock){if(current(g)&&nextCandidate(playingIndex)==candidate){schedulingAhead=true;boundaryReserved=true;true}else false}
                        if(!accepted){available.close();tail.drain(emit=::push);break}
                        try {
                            val move=plan.takeIf{reserved!=null}
                            val n=move?.frames?:minOf(tail.frames,available.primedFrames)
                            val curve=crossfadeCurve
                            if(move!=null){
                                check(tail.frames==move.retainedFrames && available.primedFrames>=n)
                                val rateHz=FfmpegDecoder.RATE
                                val sourceFrame=(active.start*rateHz).toLong()+move.startFrame-move.preRoll
                                MoveFx(move.outgoing,active.key,sourceFrame,rateHz).use { endingFx ->
                                    MoveFx(move.incoming,available.key,(available.start*rateHz).toLong(),rateHz).use { incomingFx ->
                                        var pre=move.preRoll
                                        while(current(g)&&pre>0){val block=minOf(raw.size/2,pre)
                                            check(tail.read(raw,block)==block);endingFx.process(raw,block);push(raw,0,block);pre-=block
                                        }
                                        var mixed=0
                                        while(current(g)&&mixed<n){val block=minOf(raw.size/2,n-mixed)
                                            check(tail.read(raw,block)==block);check(available.read(incoming,block,dsp)==block)
                                            endingFx.process(raw,block);incomingFx.process(incoming,block)
                                            mixPrismMove(raw,incoming,block,mixed.toLong(),n.toLong(),move.placement,curve)
                                            push(raw,0,block);mixed+=block
                                        }
                                    }
                                }
                                if(current(g)){recentMoves.addLast(move.placement.move);if(recentMoves.size>2)recentMoves.removeFirst()}
                            }else{
                                tail.drain(tail.frames-n,::push)
                                var mixed=0
                                while(current(g)&&mixed<n){val block=minOf(raw.size/2,n-mixed)
                                    check(tail.read(raw,block)==block);check(available.read(incoming,block,dsp)==block)
                                    mixCrossfade(raw,incoming,block,mixed.toLong(),n.toLong(),curve);push(raw,0,block);mixed+=block
                                }
                                if(current(g)){recentMoves.addLast(Move.BLEND);if(recentMoves.size>2)recentMoves.removeFirst()}
                            }
                            if(!current(g))return
                            val boundary=written
                            upcoming.addLast(segment(available,candidate.index,boundary,available.start+n*available.rate/FfmpegDecoder.RATE,move?.placement?.move?.name))
                            boundaryReserved=false
                            decodedPrefix=n.toLong()
                            active.close();track=available;playingIndex=candidate.index
                        } finally {if(track!==available)runCatching{available.close()}}
                    }
                    eof=true;tick(true)
                    while(current(g)&&sink.queued()>0){tick();Thread.sleep(10)}
                    if(current(g)){tick(true);Thread.sleep(40)}
                } finally {synchronized(lock){if(output===sink)output=null}}
            }
            synchronized(lock){if(current(g)){schedulingAhead=false;advance(1)}}
        } catch(t:Throwable){if(current(g))update(g){it.copy(playing=false,buffering=false,ready=false,error="Playback unavailable (${t.javaClass.simpleName})")}}
        finally {next?.cancel();runCatching{track?.close()}}
    }
    private fun tailCapacityWindow(overlap:Int)=overlap.toLong()+FfmpegDecoder.RATE*2L
    override fun close(){ synchronized(lock){if(closed.compareAndSet(false,true)){generation++;wantPlaying=false;output?.pause(true);output=null;worker.shutdownNow();preloader.shutdownNow();images.shutdownNow()}} }
}
