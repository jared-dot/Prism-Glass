package com.prism.desktop

import com.prism.music.playback.*
import kotlin.test.*
import kotlin.math.*

class DesktopMixAnalysisTest {
    private val tempo=Tempo(120.0,8.0,0,180000,0,179500,8000,0)
    private fun track(bpm:Double=120.0)=DesktopTrackAnalysis(180000,tempo.copy(bpm=bpm).encode(),MusicKey(0,false).encode(),-12f,-1f,0.5,null,"artist")
    @Test fun originalAnalyzerMeasuresSyntheticAudio() {
        val sr=11025
        val pcm=FloatArray(sr*20){i->val t=i.toDouble()/sr;(sin(2*PI*440*t)*0.15+sin(2*PI*100*t)*0.45*exp(-(t%0.5)*28)).toFloat()}
        val bands=AudioAnalysis.bandFeatures(pcm,sr)
        assertEquals(16,bands.size)
        val measured=assertNotNull(Tempo.analyze(bands,(sr/100)*1000.0/sr,AudioAnalysis.WINDOW/2*1000.0/sr))
        assertTrue(abs(measured.bpm-120)<4 || abs(measured.bpm-60)<4)
        assertEquals(measured,Tempo.decode(measured.encode()))
        val lufs=assertNotNull(AudioAnalysis.integratedLoudness(pcm,sr))
        assertTrue(lufs.isFinite());assertNull(AudioAnalysis.integratedLoudness(FloatArray(sr),sr))
        assertTrue(assertNotNull(Energy.of(lufs,measured.confidence,Energy.brightness(bands))) in 0f..1f)
        val shape=SongShape.of(pcm,pcm.size,sr)
        assertEquals(shape.seconds,SongShape.decode(shape.encode())?.seconds)
    }
    @Test fun blendUsesOriginalPlacementAndRejectsUnsupportedTempoRamp() {
        val a=track();val b=track()
        val plan=assertNotNull(automaticBlend(a,b,0.0,180.0))
        val original=assertNotNull(MixMoves.place(Move.BLEND,a.mixSide(),b.mixSide()))
        assertEquals(original.startMs*48,plan.startFrame)
        assertEquals(original.lengthMs*48,plan.frames.toLong())
        assertEquals(original.inMs/1000.0,plan.incomingStart)
        assertNull(automaticBlend(a,track(123.0),0.0,180.0));assertNull(automaticBlend(a,b,179.0,180.0));assertNull(automaticBlend(a,b,0.0,150.0))
    }
    @Test fun djKeepsCurrentPrefixAndEveryDuplicate() {
        val queue=listOf("past","a","b","c","b","unknown")
        val ordered=assertNotNull(orderDjWindow(queue,1,mapOf("a" to track(),"b" to track(),"c" to track(130.0)),DjFlow.BUILD))
        assertEquals(queue.take(2),ordered.take(2));assertEquals("unknown",ordered.last())
        assertEquals(queue.groupingBy{it}.eachCount(),ordered.groupingBy{it}.eachCount())
    }
}
