package com.prism.desktop.audio
import kotlin.math.abs
fun main(){
    var tested=0
    for(rate in listOf(44100,48000,96000)) for(initial in listOf(0f,.5f,1f)) for(target in listOf(0f,.25f,1f)){
        val frames=rate/10
        val mix=FloatArray(frames*2){if(it%2==0).6f else -.4f}
        val voice=FloatArray(frames*2){if(it%2==0).2f else -.1f}
        val m=DesktopStemMix(rate,initial);m.apply(mix,voice,frames,target)
        check(mix.all{it.isFinite()&&it in -1f..1f})
        check(abs(mix[mix.size-2]-(.6f-.2f*(1-target)))<.00001f)
        check(abs(mix.last()-(-.4f+.1f*(1-target)))<.00001f)
        for(i in 2 until mix.size step 2)check(abs(mix[i]-mix[i-2])<=.2f/(rate*.025f)+.000001f)
        tested+=mix.size
    }
    println("Stem gain/slew samples: $tested passed")
}
