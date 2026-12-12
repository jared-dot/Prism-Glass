package com.prism.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prism.music.data.spotify.*
import kotlinx.coroutines.*

@Composable internal fun SpotifySettingsPanel(service:DesktopSpotify?,reduced:Boolean,onLinked:(SpotifyLinkResult)->Unit,onImported:suspend(DesktopSpotify.Imported)->Unit) {
    Text("Spotify",style=MaterialTheme.typography.titleMedium)
    if(service==null){Text("Protected account storage unavailable. Existing credentials were not overwritten.");return}
    val scope=rememberCoroutineScope()
    var client by remember(service){mutableStateOf(service.clientId)}
    var account by remember(service){mutableStateOf(service.account)}
    var connected by remember(service){mutableStateOf(service.connected)}
    var status by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    var busy by remember{mutableStateOf(false)}
    var lists by remember(service){mutableStateOf<List<SpotifyPlaylist>>(emptyList())}
    var selected by remember{mutableStateOf<SpotifyPlaylist?>(null)}
    var choose by remember{mutableStateOf(false)}
    var likes by remember{mutableStateOf(false)}
    var recent by remember{mutableStateOf(false)}
    var top by remember{mutableStateOf(false)}
    var reviewItems by remember { mutableStateOf(emptyList<SpotifyReviewItem>()) }
    var reviewAnswer by remember { mutableStateOf<CompletableDeferred<Map<String, String>>?>(null) }
    suspend fun review(items: List<SpotifyReviewItem>): Map<String, String> = withContext(Dispatchers.Main) {
        val answer = CompletableDeferred<Map<String, String>>()
        reviewItems = items
        reviewAnswer = answer
        try { answer.await() } finally {
            reviewItems = emptyList()
            reviewAnswer = null
        }
    }
    if (reviewItems.isNotEmpty()) SpotifyReviewDialog(reviewItems) { reviewAnswer?.complete(it) }
    fun run(action:suspend()->Unit){if(busy)return;busy=true;job=scope.launch{
        try{action()}catch(e:CancellationException){status="Cancelled";throw e}catch(e:SpotifyError.RateLimited){status="Spotify rate limited. Retry in ${e.retryAfterMs/1000} seconds."}catch(e:SpotifyError.Forbidden){status="Spotify denied this request for your developer app or playlist."}catch(e:Exception){status="Spotify operation failed (${e.javaClass.simpleName})."}finally{connected=service.connected;account=service.account;busy=false}
    }}
    Text("Official Spotify developer app (PKCE). Register ${SpotifyOAuth.REDIRECT_TO_REGISTER} as a redirect URI.")
    Text("Manual import: up to 5,000 playlist items or likes and 50 recent or top tracks per request. Review uncertain recordings before import; Spotify permissions may limit access.",style=MaterialTheme.typography.bodySmall)
    OutlinedTextField(client,{client=it},singleLine=true,label={Text("Spotify Client ID")},enabled=!busy&&!connected,modifier=Modifier.fillMaxWidth())
    if(connected){
        Text("Connected: ${account.orEmpty()}")
        Row{TextButton(onClick={run{service.disconnect();lists=emptyList();selected=null;status="Disconnected"}},enabled=!busy){Text("Disconnect")};TextButton(onClick={run{lists=service.playlists();selected=null;status="${lists.size} playlists available"}},enabled=!busy){Text("Load playlists")}}
        Box {TextButton(onClick={choose=true},enabled=!busy&&lists.isNotEmpty()){Text(selected?.name?:"Choose playlist (optional)")};DropdownMenu(choose,{choose=false}){
            DropdownMenuItem(text={Text("No playlist")},onClick={selected=null;choose=false})
            lists.forEach{p->DropdownMenuItem(text={Text(p.name)},onClick={selected=p;choose=false})}
        }}
        Row(verticalAlignment=Alignment.CenterVertically){Checkbox(likes,{likes=it},enabled=!busy);Text("Import liked songs")}
        Row(verticalAlignment=Alignment.CenterVertically){Checkbox(recent,{recent=it},enabled=!busy);Text("Import recently played list")}
        Row(verticalAlignment=Alignment.CenterVertically){Checkbox(top,{top=it},enabled=!busy);Text("Import top tracks")}
        TextButton(onClick={run{selected?.let { p ->
            val result=service.linkSelected(p,::review){status=it}
            if(result!=null){onLinked(result);status=if(result.link.unresolved==0)"Linked playlist updated" else "${result.link.unresolved} unresolved tracks; last complete playlist retained. Select Link again to review."}
            else status="Playlist changed locally during refresh; try again."
        }}},enabled=!busy&&selected!=null){Text("Link playlist / refresh & review")}
        TextButton(enabled=!busy,onClick={run{
            val result=service.linkLikes(::review){status=it}
            if(result!=null){onLinked(result);status=if(result.link.unresolved==0)"Spotify Liked Songs link refreshed" else "${result.link.unresolved} unresolved likes; previous complete list retained"}
            else status="Liked Songs link changed locally; try again."
        }}){Text("Link Liked Songs / refresh & review")}
        Text("Linked playlists and Liked Songs refresh while signed in. Linked likes are separate from local Favorites; remote removals never remove local favorites. Import a copy to edit.",style=MaterialTheme.typography.bodySmall)
        Button(onClick={run{val result=service.importSelected(selected,likes,recent,top,::review){status=it};onImported(result);status="Imported ${result.matched} matches; ${result.unmatched} unresolved."}},enabled=!busy&&(selected!=null||likes||recent||top)){Text("Import selected music")}
    }else Button(onClick={run{status="Complete sign-in in your browser";service.connect(client);status="Connected"}},enabled=!busy&&SpotifyOAuth.validClientId(client)){Text("Connect in browser")}
    if(busy)Row(verticalAlignment=Alignment.CenterVertically){CircularProgressIndicator(Modifier.size(20.dp));TextButton(onClick={job?.cancel()}){Text("Cancel")}}
    if(status.isNotBlank())Text(status)
    Text("Only authorized Spotify data is imported. Only automatic or listener-confirmed matches are added; playback uses supported Prism sources.",style=MaterialTheme.typography.bodySmall)
}

@Composable
private fun SpotifyReviewDialog(items: List<SpotifyReviewItem>, finish: (Map<String, String>) -> Unit) {
    var index by remember(items) { mutableIntStateOf(0) }
    val picks = remember(items) { mutableMapOf<String, String>() }
    val item = items[index]
    fun next() {
        if (index == items.lastIndex) finish(picks.toMap()) else index++
    }
    AlertDialog(onDismissRequest = { finish(picks.toMap()) },
        title = { Text("Needs a look · ${index + 1} of ${items.size}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${item.track.title} · ${item.track.artist}", style = MaterialTheme.typography.titleMedium)
                item.candidates.forEach { song ->
                    TextButton(onClick = {
                        picks[item.track.uri] = song.id
                        next()
                    }) {
                        val time = "%d:%02d".format(song.durationSec / 60, song.durationSec % 60)
                        Text("${song.title} · ${song.artistText} · $time")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { next() }) { Text("Skip recording") } },
        dismissButton = { TextButton(onClick = { finish(picks.toMap()) }) { Text("Finish review") } }
    )
}