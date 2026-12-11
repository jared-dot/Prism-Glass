package com.prism.desktop
import com.prism.desktop.audio.mixCrossfade
import com.prism.music.data.prefs.CrossfadeCurve
import kotlin.math.abs
fun main(){
    var count=0
    for(curve in CrossfadeCurve.entries) for(total in listOf(1,2,257,4097)){
        var at=0
        while(at<total){
            val n=minOf(113,total-at)
            val a=FloatArray(n*2){if(it%2==0).4f else .2f};val b=FloatArray(n*2){if(it%2==0)-.2f else .3f}
            mixCrossfade(a,b,n,at.toLong(),total.toLong(),curve)
            for(i in 0 until n){val (incoming,outgoing)=curve.gains(if(total==1)1f else (i+at).toFloat()/(total-1));check(abs(a[i*2]-(.4f*outgoing-.2f*incoming))<.0001f);check(abs(a[i*2+1]-(.2f*outgoing+.3f*incoming))<.0001f);count+=2}
            at+=n
        }
    }
    println("PASS: $count PCM channel samples across four Prism curves and split chunks")
}
