"""Integrated desktop source transformations, on top of the verified checkpoint-1 plan."""
from pathlib import Path
from checkpoint1 import replace
P=Path(__file__).resolve().parent/'payload'
D=Path('desktop/src/main/kotlin/com/prism/desktop')
EXPECTED={D/'DesktopPlayerConnection.kt':'2b0e55d88b87c7af4b97ab7ae5b31a29c09b62f0',D/'audio/PcmTransitions.kt':'f807e4b2d59133ab2be6675ad74b29179d362ba9',D/'LargePanePolicy.kt':'d7f79a8a35d66e74d99152bd79697b8b8cd4d9ad',D/'DesktopCatalog.kt':'afd173ace04fce98d71eb224e4d088d73e9f36ce'}

def between(s, start, end, new):
    if s.count(start)!=1 or s.count(end)!=1:raise ValueError(f'Unexpected section boundary {start!r} / {end!r}')
    a,b=s.index(start),s.index(end)
    if a>=b:raise ValueError('Invalid section')
    return s[:a]+new+s[b:]

def main_source(s):
    s=replace(s,'Library("Local music","♫"), Playlists','Library("Local music","♫"), Songs("Songs","♫"), Artists("Artists","♙"), Albums("Albums","▣"), Recent("Recently added","＋"), Playlists')
    s=replace(s,'Settings("Appearance","⚙")','Settings("Settings","⚙")')
    s=replace(s,'var expanded by remember { mutableStateOf(false) }','var expanded by remember { mutableStateOf(store.flag("sidebarExpanded",true)) }')
    s=replace(s,'store.number("sidebarWidth",264f).coerceIn(240f,300f)','store.number("sidebarWidth",220f).coerceIn(180f,340f)')
    s=replace(s,'store.number("panelWidth",300f).coerceIn(230f,420f)','store.number("panelWidth",320f).coerceIn(230f,440f)')
    s=replace(s,'    var libraryExpanded by remember { mutableStateOf(true) }\n    var playlistSectionExpanded by remember { mutableStateOf(true) }','''    var activeGroup by remember(page) { mutableStateOf<String?>(null) }
    var adjustmentsOpen by remember { mutableStateOf(false) }
    fun submitSidebarSearch(){
        val text=sidebarSearch.trim();onPage(Page.Search);query=""
        if(text.isNotEmpty()){submittedSidebarSearch=text;sidebarSearchSequence++}
    }''')
    s=replace(s,'    LaunchedEffect(crossfadeSeconds){player.crossfade(crossfadeSeconds.toDouble())}','''    var crossfadeCurve by remember{mutableStateOf(runCatching { com.prism.music.data.prefs.CrossfadeCurve.valueOf(store.get("crossfadeCurve","EQUAL_POWER")) }.getOrDefault(com.prism.music.data.prefs.CrossfadeCurve.EQUAL_POWER))}
    LaunchedEffect(crossfadeSeconds,crossfadeCurve){player.crossfade(crossfadeSeconds.toDouble(),crossfadeCurve)}''')
    s=replace(s,'                        Text("Manual gain:', '''                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Text("Crossfade curve",Modifier.weight(1f));var open by remember{mutableStateOf(false)}
                            Box{TextButton(onClick={open=true}){Text(crossfadeCurve.name.replace('_',' '))};DropdownMenu(open,{open=false}){
                                com.prism.music.data.prefs.CrossfadeCurve.entries.forEach { curve -> DropdownMenuItem(text={Text(curve.name.replace('_',' '))},onClick={crossfadeCurve=curve;store.set("crossfadeCurve",curve.name);open=false}) }
                            }}
                        }
                        Text("Manual gain:''')
    s=between(s,'            val workspaceHeight=maxHeight.value\n','            // Source is only the content page.', '''            val workspaceHeight=maxHeight.value
            val playerHeight=if(available>=760f) DesktopWorkspacePolicy.PLAYER_HEIGHT.dp else 100.dp
            val bottomReserve=playerHeight+8.dp
            val usableHeight=(workspaceHeight-bottomReserve.value).coerceAtLeast(1f)
            val canDock=DesktopWorkspacePolicy.canDock(available,usableHeight,DesktopWorkspacePolicy.sidebarWidth(sidebarWidth,if(expanded)1f else 0f,available))
            val playerLogical=panel!="none"
            val immersiveTarget=immersive
            val layoutTarget=DesktopLayoutTarget(expanded,expanded,playerLogical && canDock,immersiveTarget)
            fun openPanel(which:String){setPanel(which);if(!canDock)immersive=true}
            fun expandPlayer(){openPanel("now")}
            val layout=updateTransition(layoutTarget,label="desktop layout")
            val progress by layout.animateFloat(transitionSpec={if(reduced) snap() else spring(dampingRatio=.90f,stiffness=Spring.StiffnessMediumLow)},label="sidebar width"){if(it.sidebar)1f else 0f}
            val panelProgress by layout.animateFloat(transitionSpec={if(reduced) snap() else spring(dampingRatio=.88f,stiffness=Spring.StiffnessMediumLow)},label="player visibility"){if(it.player || it.immersive)1f else 0f}
            val immersiveProgress by layout.animateFloat(transitionSpec={if(reduced) snap() else spring(dampingRatio=.90f,stiffness=Spring.StiffnessMediumLow)},label="immersive width"){if(it.immersive)1f else 0f}
            val pane=DesktopWorkspacePolicy.geometry(available,sidebarWidth,progress,panelWidth,panelProgress,immersiveProgress)
            val left=pane.left; val mainWidth=pane.center; val visualPlayerWidth=pane.player
            val allTracks=remember(library,favorites,history,playlists,downloads){(library+favorites+history+downloads+playlists.flatMap{it.tracks}).distinct()}
            val groupTracks=remember(allTracks,page){if(page==Page.Artists || page==Page.Albums)allTracks.groupBy { key ->
                val song=catalog.song(key)
                (if(page==Page.Artists)song?.primaryArtist else song?.album?.title)?.takeIf{it.isNotBlank()} ?: if(page==Page.Artists)"Unknown artist" else "Unknown album"
            }.toSortedMap() else emptyMap()}
            val rows=remember(library,favorites,history,page,query,playlists,activePlaylist,downloads,allTracks,groupTracks,activeGroup){(when(page){
                Page.Downloads->downloads;Page.Playlists->playlists.firstOrNull { it.id==activePlaylist }?.tracks.orEmpty();Page.Library->library;Page.Songs->allTracks;Page.Recent->library.asReversed();Page.Artists,Page.Albums->activeGroup?.let{groupTracks[it]}.orEmpty();Page.Favorites->favorites.toList();Page.History->history;else->emptyList()
            }).filter{catalog.title(it).contains(query,true)}}
''')
    s=replace(s,'offset(x=pane.leading.dp).width(mainWidth.dp).fillMaxHeight().clip(RoundedCornerShape(16.dp))','offset(x=pane.centerStart.dp).width(mainWidth.dp).fillMaxHeight().padding(bottom=bottomReserve).clip(RoundedCornerShape(16.dp))')
    s=replace(s,'padding(start=20.dp,end=20.dp,top=20.dp,bottom=86.dp)','padding(start=20.dp,end=20.dp,top=20.dp,bottom=12.dp)')
    s=replace(s,'if(page==Page.Playlists && activePlaylist!=null){TextButton(onClick={activePlaylist=null}){Text("‹ Playlists")}}','''if(page==Page.Playlists && activePlaylist!=null){TextButton(onClick={activePlaylist=null}){Text("‹ Playlists")}}
                        if((page==Page.Artists || page==Page.Albums)&&activeGroup!=null){TextButton(onClick={activeGroup=null;query=""}){Text("‹ All")}}''')
    s=replace(s,'if(page!=Page.Settings && page.catalogRoot==null && (page!=Page.Playlists || activePlaylist!=null))','if(page!=Page.Settings && page.catalogRoot==null && (page!=Page.Playlists || activePlaylist!=null) && (page !in listOf(Page.Artists,Page.Albums) || activeGroup!=null))')
    s=replace(s,'if(page==Page.Playlists && activePlaylist==null) {','''if(page==Page.Settings) { Box(Modifier.weight(1f).fillMaxWidth()){settingsContent()} }
                    else if(page in listOf(Page.Artists,Page.Albums)&&activeGroup==null){
                        if(groupTracks.isEmpty()) Text("No saved tracks yet",color=secondary,modifier=Modifier.padding(12.dp))
                        else LazyColumn { itemsIndexed(groupTracks.entries.toList(),key={_,item->item.key}){i,item->
                            Row(Modifier.fillMaxWidth().insetSeparator(i<groupTracks.size-1,scheme.background,0.dp,0.dp).clickable{activeGroup=item.key;query=""}.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
                                Text(item.key,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis);Text("${item.value.size} tracks",color=secondary,fontSize=12.sp)
                            }
                        }}
                    }
                    else if(page==Page.Playlists && activePlaylist==null) {''')
    s=replace(s,'DropdownMenuItem(text={Text("Play next")},onClick={rowMenu=false;player.addNext(path)})','''DropdownMenuItem(text={Text("Play next")},onClick={rowMenu=false;player.addNext(path)})
                                        DropdownMenuItem(text={Text("Add to queue")},onClick={rowMenu=false;player.appendQueue(path)})''')
    s=between(s,'            if (!immersiveTarget && immersiveProgress < .02f) {\n','            if(panelProgress>.005f && visualPlayerWidth>1f) {\n',(P/'workspace_chrome.kt.fragment').read_text())
    s=replace(s,'                var adjustmentsOpen by remember { mutableStateOf(false) }\n','')
    s=replace(s,'Box(Modifier.align(Alignment.BottomEnd).offset(x=pane.playerShift.dp)\n                        .height((60f+(workspaceHeight-60f).coerceAtLeast(0f)*panelProgress.coerceIn(0f,1f)).dp)\n                        .width(visualPlayerWidth.dp).clip','''Box(Modifier.align(Alignment.TopEnd)
                        .fillMaxHeight().padding(bottom=bottomReserve*(1f-immersiveProgress.coerceIn(0f,1f)))
                        .width(visualPlayerWidth.dp).clip''')
    s=between(s,'                            if(!immersiveTarget) Box(Modifier.align(Alignment.CenterHorizontally).size(88.dp,36.dp)','                            @Composable fun playerTransport', '''                            if(!immersiveTarget) {
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                    DesktopControl("×","Collapse context pane",{setPanel("none")},size=34)
                                    Spacer(Modifier.weight(1f));DesktopControl("↗","Fullscreen player",{immersive=true},size=34)
                                }
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                                    listOf("now" to "Now Playing","lyrics" to "Lyrics","queue" to "Queue").forEach { (id,label)->
                                        val selected=retainedPanel==id
                                        Box(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(playerInk.copy(alpha=if(selected).14f else 0f)).clickable{setPanel(id)}.padding(vertical=10.dp),contentAlignment=Alignment.Center){Text(label,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=if(selected)playerInk else playerSecondary)}
                                    }
                                }
                            }
''')
    s=replace(s,'onClick={actions=false;expanded=true;if(immersiveTarget){immersive=false;if(!canDock)setPanel("none")}}','onClick={actions=false;immersive=false;onPage(Page.Settings)}')
    s=replace(s,'else{expanded=false;immersive=true}','else{immersive=true}')
    s=replace(s,'"now" -> BoxWithConstraints(Modifier.fillMaxSize().padding(vertical=8.dp),contentAlignment=Alignment.Center) { Cover(state.art,Modifier.size(minOf(maxWidth,maxHeight,480.dp))) }','''"now" -> BoxWithConstraints(Modifier.fillMaxSize().padding(vertical=12.dp)) {
                                            val artwork=minOf(maxWidth,(maxHeight-100.dp).coerceAtLeast(64.dp),420.dp)
                                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally){
                                                Cover(state.art,Modifier.size(artwork))
                                                if(!immersiveTarget){
                                                    Spacer(Modifier.height(14.dp));Text(state.title.ifBlank{"Nothing playing"},fontSize=20.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.fillMaxWidth(),maxLines=2,overflow=TextOverflow.Ellipsis)
                                                    Text(state.artist,color=playerSecondary,modifier=Modifier.fillMaxWidth(),maxLines=2,overflow=TextOverflow.Ellipsis)
                                                    state.path?.let { key -> Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                                        DesktopControl(if(key in favorites)"♥" else "♡","Favorite",{toggleFavorite(key)});TextButton(onClick={adjustmentsOpen=true}){Text("Track actions")}
                                                    }}
                                                }
                                            }
                                        }''')
    s=replace(s,'else -> LazyColumn { itemsIndexed(state.queue,key={i,p->"$i:$p"}){i,p->Text(catalog.title(p),modifier=Modifier.fillMaxWidth().insetSeparator(i < state.queue.lastIndex, playerBackground, 0.dp, 0.dp).clickable(enabled=active==retainedPanel){player.playQueue(state.queue,i)}.padding(vertical=12.dp),color=if(i==state.index)MaterialTheme.colorScheme.primary else playerInk,maxLines=2,overflow=TextOverflow.Ellipsis)} }','''else -> LazyColumn { itemsIndexed(state.queue,key={i,p->"$i:$p"}){i,p->
                                            var queueMenu by remember {mutableStateOf(false)}
                                            val current=active==retainedPanel
                                            Row(Modifier.fillMaxWidth().insetSeparator(i < state.queue.lastIndex,playerBackground,0.dp,0.dp),verticalAlignment=Alignment.CenterVertically){
                                                Text(catalog.title(p),modifier=Modifier.weight(1f).clickable(enabled=current){player.playQueue(state.queue,i)}.padding(vertical=12.dp),color=if(i==state.index)MaterialTheme.colorScheme.primary else playerInk,maxLines=2,overflow=TextOverflow.Ellipsis)
                                                Box{DesktopControl("···","Queue item actions",{queueMenu=true},enabled=current,size=34);DropdownMenu(queueMenu,{queueMenu=false}){
                                                    DropdownMenuItem(text={Text("Move up")},onClick={queueMenu=false;player.moveQueue(i,i-1)},enabled=i>0)
                                                    DropdownMenuItem(text={Text("Move down")},onClick={queueMenu=false;player.moveQueue(i,i+1)},enabled=i<state.queue.lastIndex)
                                                    DropdownMenuItem(text={Text("Remove from queue")},onClick={queueMenu=false;player.removeQueue(i)},enabled=i!=state.index)
                                                }}
                                            }
                                        } }''')
    s=replace(s,'                                playerTransport(Modifier.fillMaxWidth())','                                if(immersiveTarget) playerTransport(Modifier.fillMaxWidth())')
    s=replace(s,'                        if(playerPeek) Box(Modifier.matchParentSize().clickable(interactionSource=null,indication=null,onClickLabel="Restore player",onClick={expanded=false}))','')
    # Render the overlay only if it was explicitly opened; close it when leaving the player.
    s=replace(s,'fun setPanel(v:String){if(v!="none") retainedPanel=v;panel=v; if(v=="none") immersive=false;store.set("panel",panel)}','fun setPanel(v:String){if(v!="none") retainedPanel=v;panel=v; if(v=="none"){immersive=false;adjustmentsOpen=false};store.set("panel",panel)}')
    s=replace(s,'                            destination(Page.History);destination(Page.Songs,"Songs");','                            destination(Page.History);destination(Page.Recent);destination(Page.Songs,"Songs");')
    s=replace(s,'LyricsPanel(catalog,state.path,state.position,player::seek)','LyricsPanel(catalog,state.path,state.position,player::seek,reduced)')
    s=replace(s,'BoxWithConstraints(Modifier.fillMaxSize().background(if(dark) Color(0xFF101012) else Color(0xFFE8E8ED)).padding(8.dp))','BoxWithConstraints(Modifier.fillMaxSize().background(if(dark) Color(0xFF101012) else Color(0xFFE8E8ED)).padding(8.dp).clipToBounds())')
    s=replace(s,'    val settingsContent: @Composable () -> Unit = {','    val storageError by store.persistenceError.collectAsState()\n    val settingsContent: @Composable () -> Unit = {')
    s=replace(s,'message?.let { Text(it,color=secondary,modifier=Modifier.padding(vertical=5.dp)) }','(storageError ?: message)?.let { Text(it,color=secondary,modifier=Modifier.padding(vertical=5.dp)) }')
    # More specific narrow-window behavior: explicit controls always open requested pane.
    return s

def player_source(s):
    s=replace(s,'import com.prism.desktop.audio.mixEqualPower','import com.prism.desktop.audio.mixCrossfade\nimport com.prism.music.data.prefs.CrossfadeCurve')
    s=replace(s,'    fun crossfade(seconds:Double) { if(seconds.isFinite()) crossfadeSeconds=seconds.coerceIn(0.0,10.0) }','''    @Volatile private var crossfadeCurve=CrossfadeCurve.EQUAL_POWER
    fun crossfade(seconds:Double,curve:CrossfadeCurve=CrossfadeCurve.EQUAL_POWER) {
        if(seconds.isFinite()) crossfadeSeconds=seconds.coerceIn(0.0,10.0)
        crossfadeCurve=curve
    }''')
    s=replace(s,'    private fun speed(key:String)=','''    // Queue boundary edits invalidate prefetched PCM when necessary. Index moves always rebase the
    // consumed-frame clock's current segment; avoid a stale internal index even for duplicate tracks.
    private fun applyEdit(edit:DesktopQueuePolicy.Edit) {
        val old=mutable.value
        if(edit.queue==old.queue&&edit.index==old.index)return
        if(old.index<0){load(edit.queue,edit.index,0.0,true);return}
        if(schedulingAhead||edit.index!=old.index)load(edit.queue,edit.index,old.position,wantPlaying)
        else mutable.value=old.copy(queue=edit.queue,index=edit.index)
    }
    fun appendQueue(key:String)=synchronized(lock){if(key.isNotBlank())applyEdit(DesktopQueuePolicy.append(mutable.value.queue,mutable.value.index,key))}
    fun moveQueue(from:Int,to:Int)=synchronized(lock){val s=mutable.value;applyEdit(DesktopQueuePolicy.move(s.queue,s.index,from,to))}
    fun removeQueue(at:Int)=synchronized(lock){val s=mutable.value;applyEdit(DesktopQueuePolicy.removeUpcoming(s.queue,s.index,at))}
    fun shuffleUpcoming()=synchronized(lock){val s=mutable.value;applyEdit(DesktopQueuePolicy.shuffleUpcoming(s.queue,s.index))}
    private fun speed(key:String)=''')
    s=replace(s,'                            var mixed=0','                            var mixed=0\n                            val curve=crossfadeCurve')
    s=replace(s,'mixEqualPower(raw,incoming,block,mixed.toLong(),n.toLong());','mixCrossfade(raw,incoming,block,mixed.toLong(),n.toLong(),curve);')
    return s

def transitions_source(s):
    return replace(s,'/** Convert the consumed output-frame clock','''/** Reuses the original Prism gain curves. The producer, not the realtime callback, mixes PCM. */
internal fun mixCrossfade(outgoing: FloatArray,incoming: FloatArray,frames:Int,offset:Long,total:Long,curve:com.prism.music.data.prefs.CrossfadeCurve) {
    if(curve==com.prism.music.data.prefs.CrossfadeCurve.EQUAL_POWER){mixEqualPower(outgoing,incoming,frames,offset,total);return}
    require(frames in 0..minOf(outgoing.size,incoming.size)/2 && offset>=0 && total>0 && offset+frames<=total)
    for(frame in 0 until frames){
        val p=if(total==1L)1f else ((offset+frame).toDouble()/(total-1)).toFloat()
        val (b,a)=curve.gains(p)
        val i=frame*2;outgoing[i]=(outgoing[i]*a+incoming[i]*b).coerceIn(-1f,1f)
        outgoing[i+1]=(outgoing[i+1]*a+incoming[i+1]*b).coerceIn(-1f,1f)
    }
}
/** Convert the consumed output-frame clock''')

LYRIC_ANDROID=Path('app/src/main/java/com/prism/music/data/lyrics/Lyrics.kt')
LYRIC_CORE=LYRIC_ANDROID.with_name('LyricCore.kt')
OLD_MODELS=Path('desktop/src/main/kotlin/com/prism/music/data/lyrics/SharedLyricModels.kt')
EXPECTED.update({LYRIC_ANDROID:'906fb01fc705268d4404b7b28bf8623ee6f8abf4',OLD_MODELS:'3acf8627dc7b34246a7f0b952c11470f2e11b1e4',D/'DesktopLyrics.kt':'ea5c9f77188a49a3f8017f0f4e599e7211559cab',D/'CatalogPage.kt':'bef87b608c487ea003dc45a0d5edf4cdd534dd11',D/'audio/FfmpegDecoder.kt':'f6928158365931d4a15962b57252c76965253f3e'})

def shared_lyrics(s):
    def extract(src,start,end):
        if src.count(start)!=1 or src.count(end)!=1:raise ValueError(f'Lyric source differs: {start}')
        a,b=src.index(start),src.index(end)
        if a>=b:raise ValueError('Lyric section order invalid')
        return src[:a]+src[b:],src[a:b]
    s,models=extract(s,'/** One sung word (or syllable) with its own timing, for word-by-word highlighting. */','data class Lyrics(')
    s,credits=extract(s,'private val creditLine = Regex(','private fun String.decodeEntities()')
    s,lrc=extract(s,'object Lrc {','/** Apple Music TTML (word or line timed), as served by Better Lyrics. */')
    core='package com.prism.music.data.lyrics\n\n'+models+credits.replace('private val creditLine','internal val creditLine',1)+lrc.replace('private fun List<LyricLine>.withLeadingGap','internal fun List<LyricLine>.withLeadingGap',1)
    return s,core

def catalog_page(s):
    anchor='@Composable internal fun LyricsPanel(catalog:DesktopCatalog,key:String?,position:Double,seek:(Double)->Unit) {'
    if s.count(anchor)!=1:raise ValueError('Unexpected LyricsPanel source')
    start=s.index(anchor)
    # This is the final declaration at the pinned baseline; refuse if its known tail differs.
    if not s[start:].rstrip().endswith('    }\n}'):raise ValueError('Unexpected LyricsPanel tail')
    s=s[:start]+(P/'lyrics_panel.kt.fragment').read_text()
    return replace(s,'import androidx.compose.foundation.rememberScrollState\n','import androidx.compose.foundation.rememberScrollState\n') if 'import androidx.compose.foundation.rememberScrollState\n' in s else replace(s,'import androidx.compose.foundation.layout.*\n','import androidx.compose.foundation.layout.*\nimport androidx.compose.foundation.rememberScrollState\nimport androidx.compose.foundation.verticalScroll\n')

def catalog_source(s):
    return replace(s,'        val song = song(key) ?: error("Online track metadata is unavailable")','''        if(!isOnline(key)) {
            val media=java.io.File(key)
            require(media.isFile){"Local audio file unavailable"}
            val parent=media.absoluteFile.parentFile
            for(extension in listOf("lrc","txt")) {
                val sidecar=java.io.File(parent,media.nameWithoutExtension+"."+extension)
                if(sidecar.isFile && sidecar.length() in 1L..2_097_152L) {
                    val text=sidecar.readText(Charsets.UTF_8)
                    if(text.isNotBlank())return@withContext DesktopLyrics.fromText(text)
                }
            }
            val embedded=runCatching{com.prism.desktop.audio.FfmpegDecoder(media.absolutePath).use{it.lyrics}}.getOrNull()
            return@withContext embedded?.takeIf{it.isNotBlank()}?.let{DesktopLyrics.fromText(it)} ?: DesktopLyrics(emptyList(),"No embedded or sidecar lyrics for this track")
        }
        val song = song(key) ?: error("Online track metadata is unavailable")''')

def decoder_source(s):
    return replace(s,'    private val rate=sampleRate','''    val lyrics: String? get() = (grabber.metadata.entries+grabber.audioMetadata.entries)
        .firstOrNull{it.key.lowercase() in setOf("lyrics","lyric","unsyncedlyrics","syncedlyrics","uslt") && it.value.isNotBlank()}?.value
    private val rate=sampleRate''')

PREF_STORE=D/'DesktopStore.kt'
PORTABLE_TEST=Path('desktop/src/test/kotlin/com/prism/desktop/PortablePolicyTest.kt')
EXPECTED[PORTABLE_TEST]='e4f3b3f75ffa82b1e9195a892d71f438981854ad'

def preferences_source(s):
    s=between(s,'    private val writer=Executors.newSingleThreadExecutor()','    fun list(key:String):List<String>', '''    private val writer=Executors.newSingleThreadExecutor()
    private val database=DesktopPreferencesDatabase(File(dir,"preferences.sqlite3"))
    private val props=database.initialize(file)
    private val pending=linkedMapOf<String,String>()
    private val mutablePersistenceError=kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val persistenceError=kotlinx.coroutines.flow.asStateFlow(mutablePersistenceError)
    @Synchronized fun get(key:String, default:String="")=props.getProperty(key,default)
    @Synchronized fun set(key:String,value:String) {
        if(props.getProperty(key)==value && key !in pending)return
        props.setProperty(key,value);pending[key]=value
        writer.execute(::flushPending)
    }
    private fun flushPending() {
        val batch=synchronized(this){pending.toMap()}
        if(batch.isEmpty())return
        try {
            database.writeBatch(batch)
            synchronized(this){batch.forEach{(k,v)->if(pending[k]==v)pending.remove(k)}}
            mutablePersistenceError.value=null
        }catch(e:Exception){mutablePersistenceError.value="Desktop storage could not save changes. Previous data is retained; retry on the next change."}
    }
''')
    s=replace(s,'import java.util.concurrent.Executors\n','import java.util.concurrent.Executors\nimport kotlinx.coroutines.flow.asStateFlow\n')
    s=replace(s,'kotlinx.coroutines.flow.asStateFlow(mutablePersistenceError)','mutablePersistenceError.asStateFlow()')
    s=replace(s,'fun close() { writer.shutdown(); writer.awaitTermination(2,java.util.concurrent.TimeUnit.SECONDS) }','fun close() { writer.execute(::flushPending);writer.shutdown();writer.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS) }')
    return s

def portable_test(s):
    a=s.index('    @Test fun syncedLyrics() {')
    if not s[a:].rstrip().endswith('    }\n}'):raise ValueError('Unexpected existing lyric test tail')
    return s[:a]+'''    @Test fun syncedLyrics() {
        val l=DesktopLyrics.fromText("[00:05.0][00:15.500]One\\n[00:20.12]Two")
        assertEquals(listOf(0L,5000L,15500L,20120L),l.lines.map { it.ms })
        assertTrue(l.lines.first().gap)
        assertEquals(0,l.indexAt(0));assertEquals(1,l.indexAt(5000));assertEquals(2,l.indexAt(20000));assertEquals(3,l.indexAt(21000))
        val word=DesktopLyrics.fromText("[offset:500]\\n[00:05.00]<00:05.00>One <00:05.50>two\\n[00:08.00]Three")
        assertEquals(4500L,word.lines.first{!it.gap}.words.first().startMs)
        assertEquals("One two",word.lines.first{!it.gap}.text)
        assertEquals("Plain lyric",DesktopLyrics.fromText("Plain lyric").plain)
    }
}
'''
