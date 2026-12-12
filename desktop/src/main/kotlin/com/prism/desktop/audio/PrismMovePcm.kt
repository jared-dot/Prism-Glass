package com.prism.desktop.audio

import com.prism.music.playback.*
import com.prism.music.data.prefs.CrossfadeCurve
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One reserved overlap owns its two original Prism effect processors. No mutation of a preloaded decoder. */
internal class MoveFx(script:FxScript,key:String,startFrame:Long,sampleRate:Int=48000):AutoCloseable {
    private val processor=TransitionFx()
    private val input=ByteBuffer.allocateDirect(4096*8).order(ByteOrder.nativeOrder())
    init {
        processor.configure(PcmFormat(sampleRate,2,PcmFormat.FLOAT))
        val us=startFrame*1_000_000L/sampleRate
        processor.arm(script,us/1000)
        processor.flush(PcmContext(key,us))
    }
    fun process(data:FloatArray,frames:Int) {
        require(frames in 0..minOf(data.size/2,4096))
        if(frames==0)return
        input.clear();input.asFloatBuffer().put(data,0,frames*2);input.limit(frames*8)
        processor.queueInput(input)
        val out=processor.takeOutput();check(out.remaining()==frames*8)
        out.asFloatBuffer().get(data,0,frames*2)
    }
    override fun close(){processor.reset()}
}

/** Original move balance and full-scale protection. Offset is the produced overlap frame, not wall time. */
internal fun mixPrismMove(out:FloatArray,inc:FloatArray,frames:Int,offset:Long,total:Long,place:MovePlace,curve:CrossfadeCurve) {
    require(frames in 0..minOf(out.size,inc.size)/2 && offset>=0 && total>0 && offset+frames<=total)
    for(i in 0 until frames){
        val p=if(total==1L)1f else ((offset+i).toDouble()/(total-1)).toFloat()
        val (b,a)=MixMoves.fullScale(place.move,p,place.pivot,curve)
        val j=i*2
        out[j]=(out[j]*a+inc[j]*b).coerceIn(-1f,1f)
        out[j+1]=(out[j+1]*a+inc[j+1]*b).coerceIn(-1f,1f)
    }
}
