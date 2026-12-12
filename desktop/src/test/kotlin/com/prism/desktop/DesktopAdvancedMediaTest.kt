package com.prism.desktop

import com.prism.desktop.audio.*
import com.prism.music.playback.*
import com.prism.music.data.prefs.CrossfadeCurve
import kotlin.math.*
import kotlin.test.*

class DesktopAdvancedMediaTest {
    private val rate=48000
    private val tempo=Tempo(120.0,8.0,0,180000,0,179500,1000,0)
    private fun track(bpm:Double=120.0,k:Int=0,fade:Long=1000)=DesktopTrackAnalysis(180000,tempo.copy(bpm=bpm,fadeOutMs=fade).encode(),MusicKey(k,false).encode(),-12f,-1f,0.5,null,"artist")

    @Test fun originalMovesAndConservativePlacement() {
        val seen=mutableSetOf<Move>()
        for(bpm in listOf(90.0,120.0,123.0,130.0))for(key in 0..11)for(fade in listOf(0L,1000L,8000L)){
            val plan=automaticMove(track(fade=fade),track(bpm,key),0.0,180.0,emptyList())?:continue
            seen+=plan.placement.move
            assertEquals(plan.frames+plan.preRoll,plan.retainedFrames)
            assertTrue(plan.startFrame-plan.preRoll>=2L*rate)
            assertTrue(plan.endFrame<=180L*rate)
            assertTrue(plan.incoming.endsNeutral)
            assertTrue(abs(plan.placement.ratio-1f)<.00001f)
        }
        assertEquals(Move.entries.toSet(),seen)
        assertNull(automaticMove(track(),track(),179.0,180.0,emptyList()))
        assertNull(automaticMove(track(),track(),0.0,150.0,emptyList()))
    }

    @Test fun sourceClockAndBlockIndependentEffects() {
        for(move in Move.entries){
            val p=MovePlace(move,1000,0,2000,1f,500.0,if(move==Move.ECHO_OUT)1000 else 2000)
            val (a,b)=MixMoves.scripts(p)
            val pre=if(move==Move.ECHO_OUT)rate else 0
            val total=2*rate
            val original=FloatArray((pre+total)*2){i->(.2*sin(2*PI*100*(i/2).toDouble()/rate)).toFloat()}
            val incoming=FloatArray(total*2){i->(.2*sin(2*PI*440*(i/2).toDouble()/rate)).toFloat()}
            fun render(block:Int):FloatArray {
                val result=FloatArray(total*2);val out=FloatArray(block*2);val inc=FloatArray(block*2)
                MoveFx(a,"a",rate.toLong()-pre).use{outFx->MoveFx(b,"b",0).use{inFx->
                    var pos=0
                    while(pos<pre){val n=minOf(block,pre-pos);original.copyInto(out,0,pos*2,(pos+n)*2);outFx.process(out,n);pos+=n}
                    var at=0
                    while(at<total){val n=minOf(block,total-at);original.copyInto(out,0,(pre+at)*2,(pre+at+n)*2);incoming.copyInto(inc,0,at*2,(at+n)*2);outFx.process(out,n);inFx.process(inc,n);mixPrismMove(out,inc,n,at.toLong(),total.toLong(),p,CrossfadeCurve.EQUAL_POWER);out.copyInto(result,at*2,0,n*2);at+=n}
                }}
                return result
            }
            val x=render(4096);val y=render(1024)
            assertTrue(x.all{it.isFinite()&&it in -1f..1f},move.name)
            assertTrue(x.indices.all{abs(x[it]-y[it])<1e-5f},move.name)
        }
        assertEquals(15.0,sourcePosition(12.0,4L*rate,rate.toLong(),1.0,100.0))
    }

    @Test fun unreservedTailDrainsDryAndPartialStemNeverSilencesUnreadyMusic() {
        val pcm=FloatArray(4000){it/4000f};val restored=FloatArray(pcm.size);val tail=PcmTail(1000);var pos=0
        val emit:(FloatArray,Int,Int)->Unit={data,start,n->data.copyInto(restored,pos*2,start*2,(start+n)*2);pos+=n}
        tail.append(pcm,2000,emit);tail.drain(emit=emit)
        assertContentEquals(pcm,restored)
        val mix=FloatArray(4800*2){.5f};val vocals=FloatArray(mix.size){.25f}
        DesktopStemMix(rate,1f).applyAvailable(mix,vocals,4800,2400,2400,0f)
        assertTrue((4800 until mix.size).all{mix[it]==.5f})
        assertTrue(mix[2400]<.3f)
        assertTrue(abs(mix[4798]-.5f)<.002f)
        val unready=floatArrayOf(1.2f,-1.2f,0.5f,-0.5f)
        val original=unready.copyOf()
        DesktopStemMix(rate,0f).applyAvailable(unready,FloatArray(4),2,0,0,0f)
        assertContentEquals(original,unready)
    }

    @Test fun continuationIsMeasuredUniqueAndLeavesUnknownTracksOut() {
        val a=track();val b=track(130.0,1)
        val result=orderDjContinuation("a",listOf("a","b","b","unknown","c"),mapOf("a" to a,"b" to b,"c" to a),DjFlow.BUILD)
        assertEquals(setOf("b","c"),result.toSet());assertEquals(2,result.size)
        assertTrue(orderDjContinuation("a",listOf("unknown"),emptyMap(),DjFlow.STEADY).isEmpty())
    }

    @Test fun videoClockDetectsSeekButNotOrdinaryAudioTicks() {
        assertFalse(videoSeekRequired(10.0,10.05,true))
        assertTrue(videoSeekRequired(10.0,9.7,true))
        assertTrue(videoSeekRequired(10.0,14.0,true))
        assertTrue(videoSeekRequired(10.0,10.2,false))
    }
}
