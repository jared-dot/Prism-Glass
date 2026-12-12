package com.prism.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.prism.music.data.canvas.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.Java2DFrameConverter
import org.jetbrains.skia.Image as SkiaImage
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.imageio.ImageIO

/** Persistent clip selection only. Expiring signed media URLs and media bytes are not written to disk. */
internal class DesktopOnlineCanvas(private val catalog:DesktopCatalog,private val directory:File){
    @Serializable data class Clip(val videoId:String,val startMs:Long,val endMs:Long,val cropX:Float,val bars:Bars,val checkedAt:Long){
        fun valid()=DesktopCatalog.isVideoId(videoId)&&startMs>=0&&endMs>startMs&&endMs-startMs<=15_000&&endMs<=600_000&&cropX in 0f..1f&&listOf(bars.left,bars.right,bars.top,bars.bottom).all{it in 0f..0.4f}
    }
    data class Stream(val clip:Clip,val url:String)
    private val gate=Mutex();private val json=Json{ignoreUnknownKeys=true}
    private fun cached(id:String):Clip?=runCatching{val f=File(directory,"$id.json");if(f.length() !in 1..8192)return null;json.decodeFromString(Clip.serializer(),f.readText()).takeIf{it.valid()&&System.currentTimeMillis()-it.checkedAt in 0..7*86_400_000L}}.getOrNull()
    private fun save(id:String,clip:Clip){directory.mkdirs();val f=File(directory,"$id.json");val tmp=Files.createTempFile(directory.toPath(),"clip-",".tmp");try{Files.writeString(tmp,json.encodeToString(Clip.serializer(),clip));try{Files.move(tmp,f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)}catch(_:java.nio.file.AtomicMoveNotSupportedException){Files.move(tmp,f.toPath(),StandardCopyOption.REPLACE_EXISTING)}}finally{Files.deleteIfExists(tmp)};directory.listFiles{it->it.isFile&&it.extension=="json"}?.sortedByDescending{it.lastModified()}?.drop(256)?.forEach{it.delete()}}
    suspend fun prepare(key:String):Stream?=gate.withLock{withContext(Dispatchers.IO){
        val song=catalog.song(key)?.takeIf{ClipGate.isSong(it)} ?: return@withContext null
        val saved=cached(song.id);val ids=(listOfNotNull(saved?.videoId)+catalog.canvasCandidates(song)).distinct().take(3)
        for(id in ids){currentCoroutineContext().ensureActive()
            try{
                val d=catalog.publicVideoDetails(id) ?: continue
                fun field(k:String)=(d[k] as? JsonPrimitive)?.contentOrNull
                if(!ClipGate.official(field("musicVideoType"))||ClipGate.titleSays(song.title,field("title").orEmpty()))continue
                val length=(field("lengthSeconds")?.toLongOrNull() ?: continue)*1000
                if(length !in 20_000..600_000)continue
                val url=catalog.publicVideoSource(id) ?: continue
                if(saved?.videoId==id && saved.endMs<=length)return@withContext Stream(saved,url)
                // Original FrameJudge on real public video frames, sampled every 2 seconds; no guessed loop on failure.
                val loop=decoder(url).use { grab ->
                    grab.imageWidth=160;grab.imageHeight=90;grab.start();require(grab.hasVideo())
                    Java2DFrameConverter().use { converter ->
                        val frames=ArrayList<Grid>();var t=0L
                        while(t<length-2000){currentCoroutineContext().ensureActive();grab.setVideoTimestamp(t*1000);val frame=grab.grabImage() ?: break;val image=converter.convert(frame) ?: break
                            if(image.width<Grid.W||image.height<Grid.H)break
                            val values=IntArray(image.width*image.height){i->SheetDecoder.luma(image.getRGB(i%image.width,i/image.width))}
                            frames+=Grid.of(Sheet(image.width,image.height,values),0,0,image.width,image.height);t+=2000
                        }
                        if(frames.size<8 || t<length-4000)null else FrameJudge.judge(frames,2000,length,null,null) as? FrameJudge.Verdict.Loop
                    }
                } ?: continue
                val clip=Clip(id,loop.startMs,loop.endMs.coerceAtMost(length),loop.cropX,loop.bars,System.currentTimeMillis());if(!clip.valid())continue
                save(song.id,clip);return@withContext Stream(clip,url)
            }catch(e:CancellationException){throw e}catch(_:Exception){}catch(_:LinkageError){return@withContext null}
        };null
    }}
    companion object{
        fun decoder(url:String)=FFmpegFrameGrabber(url).apply{setOption("threads","2");setOption("rw_timeout","5000000");setOption("protocol_whitelist","https,tls,tcp,crypto");setOption("probesize","1000000")}
    }
}

/** Silent independent artwork loop. A hidden pane cancels the decoder; static artwork is always the fallback. */
@Composable internal fun DesktopCanvasArtwork(catalog:DesktopCatalog,player:DesktopPlayerConnection,key:String,modifier:Modifier,fallback:@Composable ()->Unit){
    val image by produceState<ImageBitmap?>(null,catalog,player,key){
        value=null
        try{withContext(Dispatchers.IO){
            val stream=catalog.canvas.prepare(key) ?: return@withContext
            val clip=stream.clip
            DesktopOnlineCanvas.decoder(stream.url).use{grab->
                grab.start();require(grab.hasVideo());val w=grab.imageWidth;val h=grab.imageHeight;require(w>0&&h>0&&w.toLong()*h<=854L*480)
                Java2DFrameConverter().use{converter->
                    var position=clip.startMs;var lastNanos=System.nanoTime();var lastImageAt=-1L;grab.setVideoTimestamp(position*1000)
                    while(currentCoroutineContext().isActive){val state=player.state.value;if(state.path!=key)break
                        val now=System.nanoTime();if(state.playing&&state.ready)position+=((now-lastNanos)/1_000_000).coerceIn(0,250);lastNanos=now
                        if(position>=clip.endMs){position=clip.startMs;grab.setVideoTimestamp(position*1000);lastImageAt=-1}
                        if(lastImageAt>=0&&(!state.playing||position-lastImageAt<42)){delay(24);continue}
                        if(lastImageAt>=0&&position-lastImageAt>500)grab.setVideoTimestamp(position*1000)
                        val frame=grab.grabImage() ?: break;val at=frame.timestamp/1000
                        if(at>=clip.endMs){position=clip.startMs;grab.setVideoTimestamp(position*1000);lastImageAt=-1;continue}
                        if(at<position-150)continue
                        val src=converter.convert(frame)?:continue
                        val left=(src.width*clip.bars.left).toInt();val right=(src.width*(1-clip.bars.right)).toInt();val top=(src.height*clip.bars.top).toInt();val bottom=(src.height*(1-clip.bars.bottom)).toInt()
                        val cropH=(bottom-top).coerceAtLeast(1);val cropW=minOf(right-left,cropH).coerceAtLeast(1);val x=(left+(right-left-cropW)*clip.cropX).toInt().coerceIn(left,(right-cropW).coerceAtLeast(left))
                        val bitmap=BufferedImage(320,320,BufferedImage.TYPE_INT_RGB);val g=bitmap.createGraphics();try{g.drawImage(src,0,0,320,320,x,top,x+cropW,bottom,null)}finally{g.dispose()}
                        val bytes=ByteArrayOutputStream(16*1024).use{check(ImageIO.write(bitmap,"jpg",it));it.toByteArray()};bitmap.flush()
                        if(player.state.value.path==key){value=SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap();lastImageAt=at};delay(42)
                    }
                }
            }
        }}catch(e:CancellationException){throw e}catch(_:Exception){value=null}catch(_:LinkageError){value=null}
    }
    Box(modifier.clip(RoundedCornerShape(12.dp))){val shown=image;if(shown==null)fallback()else Image(shown,"Animated online artwork",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
}
