package com.prism.desktop.audio

import kotlin.math.abs

/** Gain is slewed in the producer, before the existing DSP/tempo stages. The native callback only consumes PCM. */
internal class DesktopStemMix(private val rate:Int, initial:Float=1f) {
    private var gain=initial.coerceIn(0f,1f)
    fun apply(mix:FloatArray,vocals:FloatArray,frames:Int,target:Float) = applyAvailable(mix,vocals,frames,frames,Long.MAX_VALUE,target)
    fun applyAvailable(mix:FloatArray,vocals:FloatArray,frames:Int,valid:Int,horizon:Long,target:Float) {
        require(rate>0 && frames in 0..minOf(mix.size,vocals.size)/2)
        require(valid in 0..frames && horizon>=valid)
        val requested=target.takeIf{it.isFinite()}?.coerceIn(0f,1f)?:1f
        val step=1f/(rate*.025f).coerceAtLeast(1f)
        for(f in 0 until frames){
            val remaining=(horizon-f).coerceAtLeast(0L)
            val fade=(remaining*step).coerceIn(0f,1f)
            val wanted=if(f<valid)1f-(1f-requested)*fade else 1f
            val d=wanted-gain;gain+=if(abs(d)<=step)d else if(d>0)step else -step
            val i=f*2;val remove=if(f<valid)(1f-gain)*fade else 0f
            if(f<valid && remove>0f){
                mix[i]=(mix[i]-vocals[i]*remove).coerceIn(-1f,1f)
                mix[i+1]=(mix[i+1]-vocals[i+1]*remove).coerceIn(-1f,1f)
            }
        }
    }
}
