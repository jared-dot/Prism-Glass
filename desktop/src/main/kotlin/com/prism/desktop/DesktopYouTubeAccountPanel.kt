package com.prism.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable internal fun DesktopYouTubeAccountPanel(account:DesktopYouTubeAccount?,catalog:DesktopCatalog,onImport:(String,List<String>)->Unit){
    var profile by remember(account){mutableStateOf<DesktopYouTubeAccount.Profile?>(null)};var client by remember{mutableStateOf("")};var secret by remember{mutableStateOf("")}
    var lists by remember(account){mutableStateOf<List<DesktopYouTubeAccount.Playlist>>(emptyList())};var selected by remember(account){mutableStateOf<DesktopYouTubeAccount.Playlist?>(null)};var entries by remember(account){mutableStateOf<List<DesktopYouTubeAccount.Entry>>(emptyList())}
    var busy by remember{mutableStateOf(false)};var status by remember{mutableStateOf("")};val scope=rememberCoroutineScope()
    fun run(block:suspend()->Unit){if(busy)return;busy=true;scope.launch{try{block()}catch(e:CancellationException){throw e}catch(_:Exception){status="Account request failed. Check authorization, API quota and network."}finally{busy=false}}}
    suspend fun load(){lists=account?.playlists().orEmpty();selected=null;entries=emptyList()}
    LaunchedEffect(account){if(account!=null){try{profile=account.restore();if(profile!=null)load()}catch(e:CancellationException){throw e}catch(_:Exception){status="Saved account needs authorization or network access"}}}
    Text("Google / YouTube account",style=MaterialTheme.typography.titleMedium)
    Text("Official YouTube Data API (read-only). Enable YouTube Data API v3 in your Google Cloud project and create a Desktop OAuth client. Music-only Home, uploads and private streams are not supported by this API.")
    OutlinedTextField(client,{client=it},label={Text("Desktop OAuth client ID")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
    OutlinedTextField(secret,{secret=it},label={Text("Desktop OAuth client secret")},visualTransformation=PasswordVisualTransformation(),singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button({run{lists=emptyList();entries=emptyList();selected=null;profile=null;try{profile=account!!.connect(client.trim(),secret);status="Account verified";load()}finally{secret=""}}},enabled=account!=null&&!busy&&client.isNotBlank()){Text(if(profile==null)"Sign in with browser" else "Switch account")};OutlinedButton({run{profile=null;lists=emptyList();entries=emptyList();selected=null;status=if(account!!.disconnect(true))"Signed out; token revoked" else "Local credentials removed; revoke access in Google Account"}},enabled=account!=null&&!busy){Text("Sign out")}}
    profile?.let{p->Text("Verified channel: ${p.title}");TextButton({run{load()}},enabled=!busy){Text("Refresh account library")}
        val all=(listOfNotNull(p.likes?.let{DesktopYouTubeAccount.Playlist(it,"Liked videos")},p.uploads?.let{DesktopYouTubeAccount.Playlist(it,"Channel uploads")})+lists).distinctBy{it.id}
        var page by remember(p.id){mutableStateOf(0)};val maxPage=((all.size-1).coerceAtLeast(0))/12;val shown=page.coerceIn(0,maxPage)
        all.drop(shown*12).take(12).forEach{pl->TextButton({run{selected=pl;entries=emptyList();entries=account!!.entries(pl.id)}},enabled=!busy){Text(pl.title)}}
        Row{TextButton({page=(shown-1).coerceAtLeast(0)},enabled=shown>0){Text("Previous")};Text("${shown+1}/${maxPage+1}");TextButton({page=(shown+1).coerceAtMost(maxPage)},enabled=shown<maxPage){Text("Next")}}
    }
    selected?.let{pl->Text("${pl.title} · ${entries.size} entries");entries.take(12).forEach{Text(it.title,style=MaterialTheme.typography.bodySmall)}
        TextButton({run{val keys=withContext(Dispatchers.IO){val songs=entries.take(100).mapNotNull{e->try{catalog.publicAccountSong(e.id)}catch(c:CancellationException){throw c}catch(_:Exception){null}};catalog.rememberSongs(songs)};if(keys.isNotEmpty()){onImport(pl.title,keys);status="Copied ${keys.size} public catalogue tracks (up to 100 checked); private/unmatched tracks omitted"}else status="No public music tracks resolved"}},enabled=!busy&&entries.isNotEmpty()){Text("Copy public tracks to local playlist")}
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth());if(status.isNotBlank())Text(status)
}
