package com.prism.desktop

import com.prism.music.playback.DjFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Opt-in related catalogue continuation. Does not generate recommendations or reorder an edited queue. */
internal suspend fun extendDjQueue(catalog:DesktopCatalog,analysis:DesktopMusicAnalysis,player:DesktopPlayerConnection,
    queue:List<String>,index:Int,flow:DjFlow,status:(String)->Unit):Boolean {
    val anchor=queue.lastOrNull()?:return false
    val song=catalog.song(anchor)?.takeUnless{it.isEpisode||it.isLive||it.isUpload}?:return false
    if(queue.size-index-1>3)return false
    status("Finding related tracks")
    val related=catalog.music.related(song.id,song.title).songs.filterNot{it.isLive||it.isEpisode||it.isVideo||it.isUpload||"ytm:${it.id}" in queue}.distinctBy{it.id}.take(8)
    val keys=withContext(Dispatchers.IO){catalog.rememberSongs(related)}
    if(keys.isEmpty())return false
    val scans=linkedMapOf<String,DesktopTrackAnalysis>()
    for((i,key) in (listOf(anchor)+keys).withIndex()){
        currentCoroutineContext().ensureActive()
        if(player.state.value.let{it.index!=index||it.queue!=queue})return false
        status("DJ continuation · analysis ${i+1}/${keys.size+1}")
        try{scans[key]=analysis.measure(key){}}catch(e:CancellationException){throw e}catch(_:Exception){}
    }
    val order=orderDjContinuation(anchor,keys,scans,flow)
    currentCoroutineContext().ensureActive()
    if(order.isEmpty())return false
    return player.appendDj(queue,index,order)
}
