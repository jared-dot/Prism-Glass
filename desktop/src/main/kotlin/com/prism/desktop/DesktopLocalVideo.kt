package com.prism.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.Java2DFrameConverter
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs

internal fun supportsLocalVideo(key:String?)=key!=null&&!DesktopCatalog.isOnline(key)&&File(key).extension.lowercase() in setOf("mp4","webm","mkv","mov","avi","m4v")

/** Clock is the consumed audio position, never the producer's prebuffer position. */
internal fun videoSeekRequired(previous:Double,target:Double,playing:Boolean):Boolean =
    target<previous-.12 || target-previous>if(playing).75 else .08

private data class VideoDisplay(val image:ImageBitmap?=null,val error:String?=null)

/** Local, finite files only. Separate silent decode, no second audio output. One visible composition owns the handle.
 * Uses the exact file played by the FFmpeg audio decoder; not a guessed match to a different recording.
 */
@Composable internal fun DesktopLocalVideo(player:DesktopPlayerConnection,key:String,modifier:Modifier=Modifier) {
    val display by produceState(VideoDisplay(),key,player) {
        value=VideoDisplay()
        try { withContext(Dispatchers.IO){
            val file=File(key);require(supportsLocalVideo(key)&&file.isFile)
            val decoder=FFmpegFrameGrabber(file.absolutePath)
            try {
                decoder.setOption("threads","2")
                decoder.start();require(decoder.hasVideo()){"No video stream"}
                val width=decoder.imageWidth;val height=decoder.imageHeight
                require(width>0&&height>0&&width.toLong()*height<=3840L*2160)
                // Conversion is bounded to 480p-equivalent output, not a retained full-resolution video cache.
                val scale=minOf(1.0,854.0/width,480.0/height)
                val w=(width*scale).toInt().coerceAtLeast(1);val h=(height*scale).toInt().coerceAtLeast(1)
                Java2DFrameConverter().use { converter ->
                    var lastTarget=Double.NaN
                    var decodedAt=Double.NEGATIVE_INFINITY
                    var displayedAt=Double.NEGATIVE_INFINITY
                    var eof=false
                    while(currentCoroutineContext().isActive){
                        val s=player.state.value
                        if(s.path!=key)break
                        if(!s.ready){delay(40);continue}
                        val target=s.position.coerceAtLeast(0.0)
                        val seek=!lastTarget.isFinite()||videoSeekRequired(lastTarget,target,s.playing)
                        if(seek){
                            decoder.setVideoTimestamp((target*1_000_000).toLong())
                            decodedAt=Double.NEGATIVE_INFINITY;displayedAt=Double.NEGATIVE_INFINITY;eof=false
                        }
                        lastTarget=target
                        if(eof||(!seek&&!s.playing&&displayedAt.isFinite())){delay(50);continue}
                        // Drop late frames, rather than slowing audio. Never decode far ahead of audio position.
                        var iterations=0
                        while(decodedAt<=target+.050 && iterations++<12){
                            currentCoroutineContext().ensureActive()
                            val frame=decoder.grabImage()
                            if(frame==null){eof=true;break}
                            decodedAt=frame.timestamp/1_000_000.0
                            if(!decodedAt.isFinite()||decodedAt<target-.12||decodedAt-displayedAt<1.0/24)continue
                            val source=converter.convert(frame)?:continue
                            val bitmap=java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_RGB)
                            val g=bitmap.createGraphics()
                            try{g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);g.drawImage(source,0,0,w,h,null)}finally{g.dispose()}
                            val bytes=ByteArrayOutputStream(32*1024).use{out->check(ImageIO.write(bitmap,"jpg",out));out.toByteArray()}
                            bitmap.flush()
                            val image=SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
                            if(player.state.value.path==key && abs(player.state.value.position-decodedAt)<.4){value=VideoDisplay(image);displayedAt=decodedAt}
                            break
                        }
                        delay(if(s.playing)25 else 50)
                    }
                }
            } finally { decoder.close() }
        }} catch(e:CancellationException){throw e}catch(_:Exception){value=VideoDisplay(error="Video unavailable for this file")}catch(_:LinkageError){value=VideoDisplay(error="Video decoder unavailable")}
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
        val image=display.image
        if(image!=null)Image(image,"Local music video",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
        else Text(display.error?:"Preparing video…",style=MaterialTheme.typography.bodySmall)
    }
}
