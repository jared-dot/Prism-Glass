package com.prism.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prism.music.playback.DjFlow
import kotlinx.coroutines.*

@Composable internal fun DesktopMixControls(store:DesktopStore,player:DesktopPlayerConnection,analysis:DesktopMusicAnalysis,state:DesktopPlayerConnection.State) {
    val scope=rememberCoroutineScope()
    var flow by remember { mutableStateOf(runCatching{DjFlow.valueOf(store.get("djFlow","STEADY"))}.getOrDefault(DjFlow.STEADY)) }
    var task by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val key=state.path
    val current by produceState<DesktopTrackAnalysis?>(null,key,busy) { value=try{key?.let{analysis.cached(listOf(it))[it]}}catch(e:CancellationException){throw e}catch(_:Exception){null} }
    fun run(order:Boolean){
        if(busy || key==null)return
        val queue=state.queue.toList();val index=state.index;val style=flow
        val keys=(if(order)queue.drop(index.coerceAtLeast(0)).take(13)else listOf(key)).distinct()
        busy=true
        task=scope.launch {
            try {
                var failures=0
                for((i,k) in keys.withIndex()){
                    status="Analyzing ${i+1}/${keys.size}"
                    try{analysis.measure(k){}}catch(e:CancellationException){throw e}catch(_:Exception){failures++}
                }
                val found=analysis.cached(queue.drop(index.coerceAtLeast(0)).take(13))
                player.mixAnalyses(found)
                val ordered=if(order)orderDjWindow(queue,index,found,style)else null
                status=if(order){if(ordered!=null && player.reorderDj(queue,index,ordered))"DJ set ordered; $failures unavailable" else "Queue changed or fewer than two upcoming tracks could be measured"}else if(key in found)"Track analysis saved" else "Track could not be analyzed"
            }catch(e:CancellationException){status="Analysis cancelled";throw e}catch(_:Exception){status="Analysis unavailable"}finally{busy=false}
        }
    }
    Text("Mix & DJ analysis",style=MaterialTheme.typography.titleMedium)
    current?.let { scan -> Text(listOfNotNull(scan.tempo?.takeIf{it.steady}?.let{"%.1f BPM".format(it.bpm)},scan.key?.takeIf{it.sure}?.let{"${it.name} (${it.camelot})"},scan.lufs?.let{"%.1f LUFS".format(it)}).joinToString(" · ").ifBlank{"No confident tempo or key"}) }
    TextButton(enabled=!busy && key!=null,onClick={run(false)}){Text("Analyze current track")}
    var choose by remember { mutableStateOf(false) }
    Box { TextButton(enabled=!busy,onClick={choose=true}){Text("DJ energy: ${flow.label}")};DropdownMenu(choose,{choose=false}){DjFlow.entries.forEach{f->DropdownMenuItem(text={Text(f.label)},onClick={flow=f;store.set("djFlow",f.name);choose=false})}} }
    TextButton(enabled=!busy&&state.index>=0&&state.queue.size>state.index+2,onClick={run(true)}){Text("Analyze & order next 12 tracks")}
    if(busy)Row(verticalAlignment=Alignment.CenterVertically){CircularProgressIndicator(Modifier.size(20.dp));TextButton(onClick={task?.cancel()}){Text("Cancel")}}
    if(status.isNotBlank())Text(status,style=MaterialTheme.typography.bodySmall)
    Text("Uses original Prism tempo, key and DJ ordering. Unmeasured songs stay after the analyzed set.",style=MaterialTheme.typography.bodySmall)
}
