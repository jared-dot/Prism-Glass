package com.prism.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prism.music.connect.*
import kotlinx.coroutines.*
import javax.swing.JOptionPane
import javax.swing.SwingUtilities

@Composable internal fun DesktopPeerPanel(link:DesktopPeerLink?,favorites:Set<String>,onMerge:(Set<String>)->Unit,onTransfer:()->Unit){
    val scope=rememberCoroutineScope();var endpoint by remember(link){mutableStateOf(link?.endpoint.orEmpty())};var peer by remember(link){mutableStateOf(link?.selectedName)}
    var busy by remember{mutableStateOf(false)};var status by remember{mutableStateOf("")};var now by remember{mutableStateOf<RemoteNow?>(null)}
    fun request(command:HandoffRequest){val service=link ?: return;if(busy)return;busy=true;scope.launch{
        try{val result=service.request(endpoint,command){from->var code:String?=null;SwingUtilities.invokeAndWait{code=JOptionPane.showInputDialog(null,"Enter the six-digit code shown on $from","Pair Prism",JOptionPane.QUESTION_MESSAGE)};code}
            status=when(result){is HandoffResult.Done->{now=null;peer=service.selectedName;if(command==HandoffRequest.SafeMove || command==HandoffRequest.SafePull){onTransfer();if(command==HandoffRequest.SafeMove)"Transfer acknowledged by $peer" else "Transfer received on PC"}else "Authenticated request completed"};is HandoffResult.Playing->{now=result.now;"Authenticated status from $peer"};is HandoffResult.Library->{onMerge(withContext(Dispatchers.IO){service.merge(result.batch)});"Favorites and history merged (additive only)"};is HandoffResult.Failed->result.reason;HandoffResult.Unpaired->"Pairing refused; forget and pair again";HandoffResult.Cancelled->"Cancelled"}
        }catch(e:CancellationException){throw e}catch(_:Exception){status="Request failed; check both devices"}finally{busy=false}
    }}
    Text("Linked devices",style=MaterialTheme.typography.titleMedium)
    Text("On Android, enable Available for handoff and use its displayed private-network endpoint. Keep Prism open. Only pair devices you trust.")
    OutlinedTextField(endpoint,{endpoint=it},label={Text("Phone/tablet IPv4:port")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button({request(HandoffRequest.Pair)},enabled=link!=null&&!busy){Text("Pair")};OutlinedButton({link?.unpair();peer=null;now=null;status="Local pairing revoked. Forget PC on the other device too."},enabled=peer!=null&&!busy){Text("Forget")}}
    peer?.let{Text("Paired: $it")};now?.let{Text("$peer · ${if(it.playing)"Playing" else "Paused"} · ${it.title} — ${it.artist}")}
    val enabled=peer!=null&&!busy&&link!=null
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){TextButton({request(HandoffRequest.Now)},enabled=enabled){Text("Refresh status")};TextButton({request(HandoffRequest.SafeMove)},enabled=enabled){Text("Move to device")};TextButton({request(HandoffRequest.SafePull)},enabled=enabled){Text("Bring to PC")}}
    Row{for((label,key) in listOf("Play" to RemoteKey.PLAY,"Pause" to RemoteKey.PAUSE,"Previous" to RemoteKey.PREVIOUS,"Next" to RemoteKey.NEXT)){TextButton({request(HandoffRequest.Remote(key))},enabled=enabled){Text(label)}}}
    Row{TextButton({request(HandoffRequest.Remote(RemoteKey.SEEK_BY,-10_000))},enabled=enabled){Text("−10 s")};TextButton({request(HandoffRequest.Remote(RemoteKey.SEEK_BY,10_000))},enabled=enabled){Text("+10 s")}}
    Button(onClick={val service=link ?: return@Button;scope.launch{val batch=withContext(Dispatchers.IO){service.batch(favorites)};request(HandoffRequest.SyncLibrary(batch))}},enabled=enabled){Text("Exchange local favorites & recent history")}
    Text("Allow one library exchange on Android first. No deletes, account credentials, local files or automatic background sync.")
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth());if(status.isNotEmpty())Text(status)
}
