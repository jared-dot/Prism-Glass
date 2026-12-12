package com.prism.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import com.prism.music.ui.theme.GlassMaterialPolicy as GlassPolicy
import com.prism.music.ui.theme.PrismMotionPolicy as Motion
import com.prism.music.ui.theme.liquidOptics
import com.prism.music.data.prefs.PrismGlassAppearance
import com.prism.music.data.prefs.PrismGlassDefaults as Defaults
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.blur.hazeBlur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.math.roundToInt

private val mediaExtensions=setOf("mp3","wav","aif","aiff","m4a","mp4","aac","flac","ogg","opus","webm","wma","mkv","mov","avi","m4v")
private val appearanceKeys=setOf("theme_mode","glass_kind","glass_blur","glass_frost","glass_wash","glass_highlights","glass_shadow","reduce_motion")
private val accent=Color(0xFFFA4166)
private data class DesktopAppearance(val dark:Boolean,val clear:Boolean,val blur:Float,val tint:Float,val wash:Float,val highlight:Float,val shadow:Float,val reduced:Boolean)
private enum class Page(val label:String,val glyph:String) { Home("Home","⌂"), Search("Search","⌕"), Podcasts("Podcasts","◉"), Library("Local music","♫"), Songs("Songs","♫"), Artists("Artists","♙"), Albums("Albums","▣"), Recent("Recently added","＋"), Playlists("Playlists","≡"), Downloads("Downloads","↓"), Favorites("Favorites","♡"), Tags("Tags","#"), History("Recently played","↺"), Replay("Replay","◷"), Settings("Settings","⚙"); val catalogRoot get()=when(this){ Home->CatalogRoot.HOME;Search->CatalogRoot.SEARCH;Podcasts->CatalogRoot.PODCASTS;else->null } }

fun main() {
    val store=DesktopStore(); val catalog=DesktopCatalog(store); val playback=DesktopPlayerConnection(catalog)
    application {
        val position = if (store.get("windowX").toFloatOrNull()?.isFinite()==true && store.get("windowY").toFloatOrNull()?.isFinite()==true)
            WindowPosition.Absolute(store.number("windowX",0f).dp,store.number("windowY",0f).dp) else WindowPosition.PlatformDefault
        val windowState=rememberWindowState(position=position,width=store.number("windowWidth",1100f).coerceIn(420f,3840f).dp,height=store.number("windowHeight",760f).coerceIn(400f,2160f).dp)
        var page by remember { mutableStateOf(Page.Home) }
        var openFiles by remember { mutableIntStateOf(0) }
        var visible by remember { mutableStateOf(true) }
        var trayReady by remember { mutableStateOf(false) }
        var closeToTray by remember { mutableStateOf(store.flag("closeToTray", false)) }
        val quit = {
            val state = playback.state.value
            if (state.ready) DesktopSession.from(state)?.let { store.set("playbackSession", it.encoded()) }
            playback.close()
            store.close()
            exitApplication()
        }
        Window(onCloseRequest = { if (trayReady && closeToTray) visible = false else quit() },
            visible = visible, title = "Prism Glass", state = windowState,
            onPreviewKeyEvent={ event ->
                if(event.type!=KeyEventType.KeyDown) false else when {
                    event.key==Key.F11 -> { windowState.placement=if(windowState.placement==WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen;true }
                    event.isCtrlPressed && event.key==Key.O -> { openFiles++;true }
                    event.isCtrlPressed && event.key==Key.Spacebar -> { playback.toggle();true }
                    event.isAltPressed && event.key==Key.DirectionRight -> { playback.next();true }
                    event.isAltPressed && event.key==Key.DirectionLeft -> { playback.previous();true }
                    else -> false
                }
            }) {
            LaunchedEffect(windowState.size,windowState.position) {
                kotlinx.coroutines.delay(350)
                if(windowState.placement==WindowPlacement.Floating) {
                    store.set("windowWidth",windowState.size.width.value.toString());store.set("windowHeight",windowState.size.height.value.toString())
                    (windowState.position as? WindowPosition.Absolute)?.let { pos -> store.set("windowX",pos.x.value.toString());store.set("windowY",pos.y.value.toString()) }
                }
            }
            WindowsMediaControls(window, playback)
            val tray = remember(window) {
                DesktopTray(playback, show = {
                    visible = true
                    windowState.isMinimized = false
                    java.awt.EventQueue.invokeLater { window.toFront(); window.requestFocus() }
                }, quit = quit)
            }
            DisposableEffect(tray) {
                trayReady = tray.install()
                onDispose { tray.close() }
            }
            LaunchedEffect(tray) {
                playback.state.collect { state -> tray.update(state.title, state.artist, state.playing, state.path != null) }
            }
            DesktopApp(store,catalog,playback,page,{page=it},openFiles,window,trayReady,closeToTray,visible && !windowState.isMinimized) {
                closeToTray = it
                store.set("closeToTray", it.toString())
            }
        }
    }
}

@Composable private fun DesktopApp(store:DesktopStore,catalog:DesktopCatalog,player:DesktopPlayerConnection,page:Page,onPage:(Page)->Unit,openFiles:Int,owner:java.awt.Window,trayReady:Boolean,closeToTray:Boolean,windowVisible:Boolean,onCloseToTray:(Boolean)->Unit) {
    val catalogSessions=remember { CatalogRoot.entries.associateWith { CatalogueSession(it) } }
    val catalogStateHolder=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val scope=rememberCoroutineScope(); val desktopLibrary=remember(store){DesktopLibrary(store)}; val backup=remember(store,catalog){DesktopBackup(store,catalog,desktopLibrary)}; var playlists by remember {mutableStateOf<List<DesktopPlaylist>>(emptyList())}; var downloads by remember {mutableStateOf(catalog.downloaded())};var downloading by remember {mutableStateOf(false)}; var activePlaylist by remember {mutableStateOf<String?>(null)}; val systemDark=isSystemInDarkTheme(); val state by player.state.collectAsState()
    var theme by remember { mutableStateOf(store.appearance("theme_mode").ifBlank { "SYSTEM" }) }
    var kind by remember { mutableStateOf(store.appearance("glass_kind").ifBlank { "CLEAR" }) }
    var reduced by remember { mutableStateOf(store.flag("reduce_motion",false)) }
    fun pref(k:String,d:Float)=store.appearance(k).toFloatOrNull()?.takeIf { it.isFinite() } ?: d
    var blur by remember { mutableFloatStateOf(pref("glass_blur",Defaults.BLUR).coerceIn(0f,1f)) }
    var tint by remember { mutableFloatStateOf(pref("glass_frost",Defaults.TINT).coerceIn(0f,2f)) }
    var wash by remember { mutableFloatStateOf(pref("glass_wash",Defaults.WASH).coerceIn(0f,1f)) }
    var high by remember { mutableFloatStateOf(pref("glass_highlights",Defaults.HIGHLIGHTS).coerceIn(0f,1f)) }
    var shadow by remember { mutableFloatStateOf(pref("glass_shadow",Defaults.SHADOW).coerceIn(0f,1f)) }
    val baseDark=when(theme){"DARK"->true;"LIGHT"->false;else->systemDark}
    val dark=baseDark
    val a=DesktopAppearance(dark,kind=="CLEAR",blur,tint,wash,high,shadow,reduced)
    val bg=if(dark) Color.Black else Color.White;val ink=if(dark) Color.White else Color.Black;val secondary=if(dark) Color(0xFFB9B9C0) else Color(0xFF5C5C65)
    var library by remember { mutableStateOf(store.list("library")) }
    var favorites by remember { mutableStateOf(store.list("favorites").toSet()) }
    var history by remember { mutableStateOf(store.list("history")) }
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(store.flag("sidebarExpanded",true)) }
    var panel by remember { mutableStateOf(store.get("panel","now").takeIf { it in setOf("none","now","lyrics","queue") } ?: "now") }
    var immersive by remember { mutableStateOf(false) }
    var retainedPanel by remember { mutableStateOf(panel.takeIf { it in setOf("now","queue","lyrics") } ?: "now") }
    var sidebarWidth by remember { mutableFloatStateOf(store.number("sidebarWidth",220f).coerceIn(180f,340f)) }
    var sidebarSearch by remember { mutableStateOf("") }
    var submittedSidebarSearch by remember { mutableStateOf("") }
    var sidebarSearchSequence by remember { mutableIntStateOf(0) }
    var activeGroup by remember(page) { mutableStateOf<String?>(null) }
    var adjustmentsOpen by remember { mutableStateOf(false) }
    fun submitSidebarSearch(){
        val text=sidebarSearch.trim();onPage(Page.Search);query=""
        if(text.isNotEmpty()){submittedSidebarSearch=text;sidebarSearchSequence++}
    }
    var panelWidth by remember { mutableFloatStateOf(store.number("panelWidth",320f).coerceIn(230f,440f)) }
    var volume by remember { mutableFloatStateOf(store.number("volume",.8f).coerceIn(0f,1f)) }
    var repeat by remember { mutableStateOf(store.flag("repeat",false)) }
    var gainDb by remember{mutableFloatStateOf(store.number("pcmGainDb",0f).coerceIn(-24f,20f))}
    var crossfadeSeconds by remember{mutableFloatStateOf(store.number("crossfadeSeconds",0f).coerceIn(0f,10f))}
    var crossfadeCurve by remember{mutableStateOf(runCatching { com.prism.music.data.prefs.CrossfadeCurve.valueOf(store.get("crossfadeCurve","EQUAL_POWER")) }.getOrDefault(com.prism.music.data.prefs.CrossfadeCurve.EQUAL_POWER))}
    LaunchedEffect(crossfadeSeconds,crossfadeCurve){player.crossfade(crossfadeSeconds.toDouble(),crossfadeCurve)}
    var spatialAmount by remember{mutableFloatStateOf(store.number("pcmSpatial",0f).coerceIn(0f,1f))}
    var eqText by remember{mutableStateOf(store.get("pcmEqProfile"))}
    val eqProfile=remember(eqText){com.prism.music.playback.EqProfile.parse("Imported correction",eqText)}
    LaunchedEffect(gainDb,spatialAmount,eqProfile){player.effects(gainDb,spatialAmount,eqProfile)}
    var message by remember { mutableStateOf<String?>(null) }
    // One mutation lane for playlist UI and backup import. JDBC work never blocks Compose's UI thread.
    val libraryMutationLock = remember { kotlinx.coroutines.sync.Mutex() }
    var libraryLoaded by remember { mutableStateOf(false) }
    var tags by remember { mutableStateOf(emptyList<DesktopTag>()) }
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var expandedFolders by remember { mutableStateOf(store.list("expandedPlaylistFolders").toSet()) }
    val folderRevision by desktopLibrary.folderRevision.collectAsState()
    val folders by produceState(emptyList<com.prism.music.data.PlaylistFolder>(),desktopLibrary,folderRevision) {
        try { value=withContext(Dispatchers.IO){desktopLibrary.folders()} }
        catch(cancel:kotlinx.coroutines.CancellationException){throw cancel} catch(_:Exception){message="Could not load folders."}
    }
    var activeTag by remember { mutableStateOf<String?>(null) }
    var tagTrack by remember { mutableStateOf<String?>(null) }
    var smartEditor by remember { mutableStateOf(false) }
    var editingSmart by remember { mutableStateOf<DesktopPlaylist?>(null) }
    val listeningRevision by desktopLibrary.listeningRevision.collectAsState()
    val analysisRevision by desktopLibrary.analysisRevision.collectAsState()
    fun mutateTag(action: () -> Unit) {
        scope.launch {
            libraryMutationLock.lock()
            try { tags = withContext(Dispatchers.IO) { action(); desktopLibrary.tags() } }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { message = "Could not save tags." }
            finally { libraryMutationLock.unlock() }
        }
    }
    fun mutateLibrary(operation: () -> List<DesktopPlaylist>) {
        scope.launch {
            libraryMutationLock.lock()
            try {
                playlists = withContext(Dispatchers.IO) { operation() }
                libraryLoaded = true
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (failure: Exception) { message = "Library operation failed (${failure.javaClass.simpleName}); existing data was retained." }
            finally { libraryMutationLock.unlock() }
        }
    }
    LaunchedEffect(desktopLibrary) { mutateLibrary { desktopLibrary.playlists() };mutateTag {} }
    var selectingFiles by remember { mutableStateOf(false) }
    var rates by remember { mutableStateOf(store.list("rates").mapNotNull { entry -> entry.substringBefore('\t').toDoubleOrNull()?.let { entry.substringAfter('\t') to it } }.toMap()) }
    fun importFiles(files:List<File>) { scope.launch { selectingFiles=true;try {
        val paths=withContext(Dispatchers.IO) { files.asSequence().flatMap { if(it.isDirectory) it.walkTopDown().maxDepth(20).filter { f -> f.isFile }.take(50000) else sequenceOf(it) }.filter { it.extension.lowercase() in mediaExtensions }.map { it.absolutePath }.distinct().toList() }
        library=(library+paths).distinct();store.list("library",library);message=if(paths.isEmpty()) "No supported audio files found." else "Imported ${paths.size} audio files."
    } catch(e:Exception){message=e.message}finally{selectingFiles=false} } }
    fun deleteDownload(key:String) {
        if(downloading)return
        scope.launch {
            downloading=true
            try { downloads=withContext(Dispatchers.IO){catalog.removeDownload(key);catalog.downloaded()};message="Download removed" }
            catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
            catch(_:Exception){message="Could not remove download. Close any playback using the file and retry."}
            finally { downloading=false }
        }
    }
    fun pick(folder:Boolean=false) {
        val picker=JFileChooser().apply { isMultiSelectionEnabled=!folder;fileSelectionMode=if(folder) JFileChooser.DIRECTORIES_ONLY else JFileChooser.FILES_ONLY; if(!folder) fileFilter=FileNameExtensionFilter("Supported audio",*mediaExtensions.toTypedArray()) }
        if(picker.showOpenDialog(owner)==JFileChooser.APPROVE_OPTION) importFiles(if(folder) listOf(picker.selectedFile) else picker.selectedFiles.toList())
    }
    var pitches by remember { mutableStateOf(store.list("pitches").mapNotNull { entry -> entry.substringBefore('\t').toIntOrNull()?.let { entry.substringAfter('\t') to it.coerceIn(-12,12) } }.toMap()) }
    fun saveAdjustment(speed:Double,pitch:Int) { state.path?.let { path ->
        rates=rates+(path to speed);pitches=pitches+(path to pitch)
        store.list("rates",rates.map { (k,x)->"$x\t$k" });store.list("pitches",pitches.map{(k,x)->"$x\t$k"});player.adjustments(rates,pitches)
    } }
    fun setPanel(v:String){if(v!="none") retainedPanel=v;panel=v; if(v=="none"){immersive=false;adjustmentsOpen=false};store.set("panel",panel)}
    val lastFm by produceState<com.prism.music.data.lastfm.LastFm?>(null, store) {
        value = withContext(Dispatchers.IO) {
            com.prism.music.data.lastfm.LastFm(com.prism.music.data.lastfm.LastFmContext(store.lastFmCredentialFile()), okhttp3.OkHttpClient(), scope)
        }
    }
    lastFm?.let { LastFmPlayback(it, player, catalog) }
    fun toggleFavorite(path:String){
        catalog.song(path)?.let { lastFm?.liked(it, path !in favorites) }
        favorites=if(path in favorites) favorites-path else favorites+path;store.list("favorites",favorites.toList())}
    LaunchedEffect(Unit){
        player.selectOutput(store.get("audioOutputId"))
        player.volume(volume.toDouble());player.adjustments(rates,pitches);player.setRepeat(repeat)
        DesktopSession.decode(store.get("playbackSession"))?.let { player.restoreQueue(it.queue,it.index,it.seconds) }
        var previous=store.get("playbackSession")
        while(true) {
            kotlinx.coroutines.delay(5000)
            val current=player.state.value
            if(current.ready) DesktopSession.from(current)?.encoded()?.let { if(it!=previous){store.set("playbackSession",it);previous=it} }
        }
    }
    LaunchedEffect(openFiles){if(openFiles>0) pick()}
    LaunchedEffect(state.path,state.playing){if(state.playing) state.path?.let { history=(listOf(it)+history.filterNot { h->h==it }).take(2000);store.list("history",history) }}
    // Capture actual audible playback intervals rather than counting loads as listened time.
    LaunchedEffect(state.path,state.playing) {
        val key=state.path
        if(key!=null && state.playing) {
            val startedAt=System.currentTimeMillis(); val startedNano=System.nanoTime()
            try { kotlinx.coroutines.awaitCancellation() } finally {
                val elapsed=(System.nanoTime()-startedNano)/1_000_000
                if(elapsed>0) {
                    val saved = withContext(kotlinx.coroutines.NonCancellable+Dispatchers.IO) {
                        runCatching { desktopLibrary.recordListening(key, startedAt, elapsed) }
                    }
                    if(saved.isFailure) message="Listening history could not be saved; existing library data was retained."
                }
            }
        }
    }
    val sing=remember(store,catalog,player,scope){DesktopKaraokeController(com.prism.desktop.audio.DesktopKaraoke(File(store.cacheDirectory(),"sing"),catalog),player,scope)}
    val singState by sing.state.collectAsState()
    var prepareNextSing by remember { mutableStateOf(store.flag("singPrepareNext", false)) }
    val nextSingKey = state.queue.getOrNull(state.index + 1) ?: state.queue.firstOrNull()?.takeIf { repeat }
    LaunchedEffect(state.path) { sing.trackChanged(state.path) }
    LaunchedEffect(prepareNextSing, singState.enabled, singState.busy, singState.key, state.path, nextSingKey) {
        val current = state.path
        if (prepareNextSing && singState.enabled && !singState.busy && singState.key == current && current != null && nextSingKey != null)
            sing.prepareNext(current, nextSingKey)
        else if (!prepareNextSing || nextSingKey == null) sing.clearUpcoming()
    }
    val storageError by store.persistenceError.collectAsState()
    val spotify by produceState<DesktopSpotify?>(null,store,catalog) {
        value=withContext(Dispatchers.IO){runCatching{DesktopSpotify(com.prism.music.data.spotify.SpotifyStore(store.spotifyCredentialFile()),catalog,desktopLibrary)}.getOrNull()}
    }
    val mirrorRevision by desktopLibrary.mirrorRevision.collectAsState()
    var spotifyLinks by remember { mutableStateOf<List<SpotifyLinkedPlaylist>>(emptyList()) }
    LaunchedEffect(mirrorRevision) {
        libraryMutationLock.lock()
        try { val result=withContext(Dispatchers.IO){desktopLibrary.playlists() to desktopLibrary.spotifyLinks()};playlists=result.first;spotifyLinks=result.second }
        catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){message="Could not refresh linked playlists"}
        finally { libraryMutationLock.unlock() }
    }
    val linkedIds=spotifyLinks.filterNot{it.deleted}.map{it.localId}.toSet()
    val service=spotify
    if(service!=null){
        val accountRevision by service.accountRevision.collectAsState()
        LaunchedEffect(service,accountRevision){while(true){try{service.autoRefresh()}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){};kotlinx.coroutines.delay(60_000)}}
        LaunchedEffect(service,accountRevision,activePlaylist){try{activePlaylist?.let{service.autoRefresh(it)}}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){}}
    }
    val musicAnalysis=remember(catalog,desktopLibrary){DesktopMusicAnalysis(catalog,desktopLibrary)}
    val youtubeAccount by produceState<DesktopYouTubeAccount?>(null,store){value=withContext(Dispatchers.IO){runCatching{DesktopYouTubeAccount(store.youtubeCredentialFile())}.getOrNull()}}
    val peerLink by produceState<DesktopPeerLink?>(null,store,catalog,player) {value=withContext(Dispatchers.IO){runCatching{DesktopPeerLink(store,catalog,player,desktopLibrary)}.getOrNull()}}
    var onlineCanvas by remember { mutableStateOf(store.flag("online_canvas",false)) }
    var localVideo by remember(state.path) { mutableStateOf(false) }
    var autoBlend by remember { mutableStateOf(store.flag("autoBlend",false)) }
    var mixStrength by remember { mutableStateOf(store.number("mixStrength",com.prism.music.playback.MixMoves.DEFAULT_STRENGTH).coerceIn(0f,1f)) }
    var autoDj by remember { mutableStateOf(store.flag("autoDj",false)) }
    var djFlow by remember { mutableStateOf(runCatching{com.prism.music.playback.DjFlow.valueOf(store.get("djFlow","STEADY"))}.getOrDefault(com.prism.music.playback.DjFlow.STEADY)) }
    var djStatus by remember { mutableStateOf("") }
    LaunchedEffect(mixStrength){player.setMixStrength(mixStrength)}
    LaunchedEffect(autoDj,repeat,state.path,state.index,djFlow,state.playing){
        if(!autoDj||repeat||state.index<0||!state.playing){djStatus="";return@LaunchedEffect}
        val queue=player.state.value.queue;val index=player.state.value.index
        if(queue.size-index-1>3){djStatus="DJ continuation ready";return@LaunchedEffect}
        try{
            djStatus=if(extendDjQueue(catalog,musicAnalysis,player,queue,index,djFlow){djStatus=it})"Related tracks added in DJ order" else "No measured continuation added"
        }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){djStatus="DJ continuation unavailable"}
    }
    var autoScanStatus by remember { mutableStateOf("") }
    var renameTag by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(autoBlend,autoDj){player.setAutoBlend(autoBlend||autoDj)}
    LaunchedEffect(state.queue,state.index,autoBlend,autoDj){
        val keys=state.queue.drop(state.index.coerceAtLeast(0)).take(13)
        try {
            player.mixAnalyses(musicAnalysis.cached(keys))
            if(autoBlend||autoDj){
                for(key in keys.take(2).distinct()){
                    try { musicAnalysis.measure(key){ };player.mixAnalyses(musicAnalysis.cached(keys)) }
                    catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){autoScanStatus="One or more tracks could not be analyzed"}
                }
            }
        } catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){autoScanStatus="Analysis cache unavailable"}
    }
    renameTag?.let { old ->
        var typed by remember(old){mutableStateOf(old)}
        AlertDialog(onDismissRequest={renameTag=null},title={Text("Rename tag")},text={OutlinedTextField(typed,{typed=it},singleLine=true,label={Text("Tag name")})},confirmButton={TextButton(enabled=cleanDesktopTag(typed)!=null,onClick={
            val newName=cleanDesktopTag(typed)!!;renameTag=null
            scope.launch { libraryMutationLock.lock();try {
                val changed=withContext(Dispatchers.IO){desktopLibrary.renameTag(old,newName);desktopLibrary.tags() to desktopLibrary.playlists()};tags=changed.first;playlists=changed.second
                if(activeTag?.equals(old,true)==true)activeTag=changed.first.firstOrNull{it.tag.equals(newName,true)}?.tag
            }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){message="Could not rename tag"}finally{libraryMutationLock.unlock()} }
        }){Text("Rename / merge")}},dismissButton={TextButton(onClick={renameTag=null}){Text("Cancel")}})
    }
    val settingsContent: @Composable () -> Unit = {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Prepare the next track while Sing is active", Modifier.weight(1f))
                            Switch(prepareNextSing, { prepareNextSing = it; store.set("singPrepareNext", it.toString()) })
                        }
                        lastFm?.let { LastFmSettings(it) }
                        OutputDeviceSelector(store, player)
                        if (trayReady) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Keep playing in the system tray when the window closes", Modifier.weight(1f))
                            Switch(closeToTray, onCloseToTray)
                        }
                        Text("Theme",fontWeight=FontWeight.SemiBold);Row { listOf("SYSTEM","LIGHT","DARK").forEach { mode->FilterChip(selected=theme==mode,onClick={theme=mode;store.set("theme_mode",mode)},label={Text(mode.lowercase().replaceFirstChar{it.uppercase()})},modifier=Modifier.padding(end=6.dp)) } }
                        Text("Liquid Glass",fontWeight=FontWeight.SemiBold);Row { listOf("REGULAR","CLEAR").forEach { material->FilterChip(selected=kind==material,onClick={kind=material;store.set("glass_kind",material)},label={Text(material.lowercase().replaceFirstChar{it.uppercase()})},modifier=Modifier.padding(end=6.dp)) } }
                        SettingSlider("Glass tint",tint,0f..2f,Defaults.TINT,{tint=it},{store.set("glass_frost",tint.toString())})
                        SettingSlider("Glass blur",blur,0f..1f,Defaults.BLUR,{blur=it},{store.set("glass_blur",blur.toString())})
                        SettingSlider("Color wash",wash,0f..1f,Defaults.WASH,{wash=it},{store.set("glass_wash",wash.toString())})
                        SettingSlider("Highlights",high,0f..1f,Defaults.HIGHLIGHTS,{high=it},{store.set("glass_highlights",high.toString())})
                        SettingSlider("Shadow",shadow,0f..1f,Defaults.SHADOW,{shadow=it},{store.set("glass_shadow",shadow.toString())},separator=false)
                        Row(verticalAlignment=Alignment.CenterVertically){Text("Reduced motion",Modifier.weight(1f));Switch(reduced,{reduced=it;store.set("reduce_motion",it.toString())})}
                        fun applyPrefs(values:Map<String,String>) {
                            values.forEach { (k,v)->store.set(k,v) };theme=store.appearance("theme_mode");kind=store.appearance("glass_kind");reduced=store.flag("reduce_motion",false)
                            blur=pref("glass_blur",Defaults.BLUR).coerceIn(0f,1f);tint=pref("glass_frost",Defaults.TINT).coerceIn(0f,2f);wash=pref("glass_wash",Defaults.WASH).coerceIn(0f,1f);high=pref("glass_highlights",Defaults.HIGHLIGHTS).coerceIn(0f,1f);shadow=pref("glass_shadow",Defaults.SHADOW).coerceIn(0f,1f)
                        }
                        TextButton(onClick={applyPrefs(Defaults.values.mapValues { it.value.toString() })}){Text("Reset glass to defaults")}
                        TextButton(onClick={applyPrefs(appearanceKeys.associateWith { PrismGlassAppearance.values[it]?.substringAfter(':') ?: "false" })}){Text("Reset appearance")}
                        TextButton(onClick={val picker=JFileChooser().apply{fileFilter=FileNameExtensionFilter("Prism backup","zip")};if(picker.showOpenDialog(owner)==JFileChooser.APPROVE_OPTION)scope.launch{try {val imported=withContext(Dispatchers.IO){store.importAppearance(picker.selectedFile,appearanceKeys)};applyPrefs(imported);message="Imported ${imported.size} supported appearance settings."}catch(e:Exception){message=e.message}}}){Text("Import Android Prism Glass appearance")}
                        TextButton(onClick={val picker=JFileChooser().apply{fileFilter=FileNameExtensionFilter("Prism backup","zip")};if(picker.showOpenDialog(owner)==JFileChooser.APPROVE_OPTION) scope.launch { libraryMutationLock.lock();try { val imported=withContext(Dispatchers.IO){backup.importBackup(picker.selectedFile)}; favorites=favorites+imported.favorites;history=(imported.history+history).distinct();rates=rates+imported.rates;playlists=imported.playlists;tags=withContext(Dispatchers.IO){desktopLibrary.tags()};libraryLoaded=true;store.list("favorites",favorites.toList());store.list("history",history);store.list("rates",rates.map{(k,v)->"$v\t$k"});pitches=pitches+imported.pitches;store.list("pitches",pitches.map{(k,x)->"$x\t$k"});player.adjustments(rates,pitches);applyPrefs(imported.appearance);message="Portable library merged." } catch(e:kotlinx.coroutines.CancellationException){throw e} catch(e:Exception){message="Backup import failed (${e.javaClass.simpleName})"} finally {libraryMutationLock.unlock()} }}){Text("Import Prism library and settings")}
                        Text("Audio processing",fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(top=16.dp))
                        Text(if(crossfadeSeconds==0f) "Crossfade off · preload next track" else "Crossfade ${"%.1f".format(crossfadeSeconds)} s")
                        Slider(crossfadeSeconds,{crossfadeSeconds=it},valueRange=0f..10f,onValueChangeFinished={store.set("crossfadeSeconds",crossfadeSeconds.toString())})
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Text("Crossfade curve",Modifier.weight(1f));var open by remember{mutableStateOf(false)}
                            Box{TextButton(onClick={open=true}){Text(crossfadeCurve.name.replace('_',' '))};DropdownMenu(open,{open=false}){
                                com.prism.music.data.prefs.CrossfadeCurve.entries.forEach { curve -> DropdownMenuItem(text={Text(curve.name.replace('_',' '))},onClick={crossfadeCurve=curve;store.set("crossfadeCurve",curve.name);open=false}) }
                            }}
                        }
                        Row(verticalAlignment=Alignment.CenterVertically){Text("Automatic Prism Mix",Modifier.weight(1f));Switch(autoBlend,{autoBlend=it;store.set("autoBlend",it.toString())})}
                        Text("Uses Prism's automatic blend placement for compatible, fully analyzed tracks. Tempo ramps and effect moves are not yet supported; other tracks use your normal crossfade.",style=MaterialTheme.typography.bodySmall)
                        Text("Mix effect strength ${(mixStrength*100).toInt()}%")
                        Slider(mixStrength,{mixStrength=it},onValueChangeFinished={store.set("mixStrength",mixStrength.toString())})
                        Row(verticalAlignment=Alignment.CenterVertically){Text("DJ continuation (related music)",Modifier.weight(1f));Switch(autoDj,{autoDj=it;store.set("autoDj",it.toString())})}
                        if(djStatus.isNotBlank())Text(djStatus,style=MaterialTheme.typography.bodySmall)
                        if(autoScanStatus.isNotBlank())Text(autoScanStatus,style=MaterialTheme.typography.bodySmall)
                        DesktopMixControls(store,player,musicAnalysis,state,djFlow){djFlow=it;store.set("djFlow",it.name)}
                        Text("Manual gain: ${"%.1f".format(gainDb)} dB");Slider(gainDb,{gainDb=it},valueRange=-24f..20f,onValueChangeFinished={store.set("pcmGainDb",gainDb.toString())})
                        Text("Spatial audio: ${(spatialAmount*100).toInt()}%");Slider(spatialAmount,{spatialAmount=it},onValueChangeFinished={store.set("pcmSpatial",spatialAmount.toString())})
                        Text(eqProfile?.name?:"No headphone correction")
                        TextButton(onClick={val picker=JFileChooser();if(picker.showOpenDialog(owner)==JFileChooser.APPROVE_OPTION)scope.launch{try{val text=withContext(Dispatchers.IO){require(picker.selectedFile.length()<=65536);picker.selectedFile.readText()};if(com.prism.music.playback.EqProfile.parse("Imported correction",text)!=null){eqText=text;store.set("pcmEqProfile",text)}else message="Invalid EQ profile"}catch(e:Exception){message="EQ import failed"}}}){Text("Import ParametricEQ.txt")}
                        TextButton(onClick={eqText="";store.set("pcmEqProfile","")}){Text("Clear EQ profile")}
                        TextButton(onClick={val picker=JFileChooser().apply{selectedFile=File("prism-glass-portable.zip")};if(picker.showSaveDialog(owner)==JFileChooser.APPROVE_OPTION)scope.launch {try{withContext(Dispatchers.IO){backup.export(picker.selectedFile,favorites,history,rates,pitches)};message="Portable backup exported."}catch(e:Exception){message="Backup export failed (${e.javaClass.simpleName})"}}}){Text("Export portable Prism backup")}
                        SpotifySettingsPanel(spotify, reduced, onLinked={ result -> message=if(result.link.unresolved==0)"Spotify linked playlist updated" else "Spotify link awaiting matches" }) { imported ->
                            libraryMutationLock.lock()
                            try {
                                playlists=withContext(Dispatchers.IO){desktopLibrary.merge(imported.playlists)};libraryLoaded=true
                                favorites=favorites+imported.favorites;store.list("favorites",favorites.toList())
                                history=(imported.history+history).distinct();store.list("history",history)
                                message="Spotify import: ${imported.matched} matched, ${imported.unmatched} unresolved."
                            } finally {libraryMutationLock.unlock()}
                        }
                        DesktopYouTubeAccountPanel(youtubeAccount,catalog){title,keys->scope.launch{libraryMutationLock.lock();try{playlists=withContext(Dispatchers.IO){desktopLibrary.create(title,keys)};libraryLoaded=true}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){message="Could not save public account playlist"}finally{libraryMutationLock.unlock()}}}
                        DesktopPeerPanel(peerLink,favorites,onMerge={keys->favorites=favorites+keys;store.list("favorites",favorites.toList())},onTransfer={repeat=player.peerRepeatAll();store.set("repeat",repeat.toString())})
                    }
    }
    val haze=rememberHazeState()
    val scheme=remember(bg){desktopColors(bg)}
    DesktopEnvironment(bg) {
        if(smartEditor) SmartPlaylistEditor(editingSmart,{smartEditor=false}) { title,rules ->
            val id=editingSmart?.id;smartEditor=false;mutateLibrary { desktopLibrary.saveSmart(id,title,rules) }
        }
        tagTrack?.let { key -> TrackTagEditor(catalog.title(key),tags.filter { it.key==key }.map { it.tag },{tagTrack=null},
            { name -> mutateTag { desktopLibrary.addTag(key,name) } },{ name -> mutateTag { desktopLibrary.removeTag(key,name) } }) }
        BoxWithConstraints(Modifier.fillMaxSize().background(if(dark) Color(0xFF101012) else Color(0xFFE8E8ED)).padding(8.dp).clipToBounds()) {
            val available=maxWidth.value.coerceAtLeast(1f)
            val workspaceHeight=maxHeight.value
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
            val allTracks=remember(library,favorites,history,playlists,downloads,tags){(library+favorites+history+downloads+playlists.flatMap{it.tracks}+tags.map{it.key}).distinct()}
            val selectedPlaylist=playlists.firstOrNull { it.id==activePlaylist }
            val smart=selectedPlaylist?.smart?.takeIf { page==Page.Playlists }
            val linked=spotifyLinks.firstOrNull { !it.deleted && it.localId==activePlaylist && page==Page.Playlists }
            val smartSupported=smart?.let(::desktopSupports)==true
            var smartRows by remember(selectedPlaylist?.id,smart,allTracks,favorites,downloads,tags,listeningRevision,analysisRevision) { mutableStateOf<List<String>?>(null) }
            var smartError by remember(selectedPlaylist?.id,smart,allTracks,favorites,downloads,tags,listeningRevision,analysisRevision) { mutableStateOf(false) }
            LaunchedEffect(selectedPlaylist?.id,smart,allTracks,favorites,downloads,tags,listeningRevision,analysisRevision) {
                if(smart!=null && smartSupported) try {
                    smartRows=withContext(Dispatchers.IO) {
                        val keys=(allTracks+desktopLibrary.plays().map { if(DesktopCatalog.isVideoId(it.songId)) "ytm:${it.songId}" else it.songId }).distinct()
                        val liked=favorites.toHashSet();val down=downloads.toHashSet()
                        val found=desktopLibrary.smartTracks(smart,keys.map { key ->
                            val song=catalog.song(key)
                            DesktopSmartSong(key,catalog.title(key),song?.artistText,song?.album?.title,key in liked,key in down,!DesktopCatalog.isOnline(key)&&File(key).isFile)
                        })
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        selectedPlaylist?.id?.let { desktopLibrary.keepSmartTracks(it,smart,found) }
                        found
                    }
                } catch(cancel:kotlinx.coroutines.CancellationException){throw cancel} catch(_:Exception){smartError=true}
            }
            val groupTracks=remember(allTracks,page){if(page==Page.Artists || page==Page.Albums)allTracks.groupBy { key ->
                val song=catalog.song(key)
                (if(page==Page.Artists)song?.primaryArtist else song?.album?.title)?.takeIf{it.isNotBlank()} ?: if(page==Page.Artists)"Unknown artist" else "Unknown album"
            }.toSortedMap() else emptyMap()}
            val rows=remember(library,favorites,history,page,query,playlists,activePlaylist,downloads,allTracks,groupTracks,activeGroup,activeTag,tags,smart,smartRows,smartSupported){(when(page){
                Page.Downloads->downloads;Page.Playlists->if(smartSupported)smartRows.orEmpty() else selectedPlaylist?.tracks.orEmpty();Page.Tags->tags.filter { it.tag.equals(activeTag,true) }.map { it.key }.distinct();Page.Library->library;Page.Songs->allTracks;Page.Recent->library.asReversed();Page.Artists,Page.Albums->activeGroup?.let{groupTracks[it]}.orEmpty();Page.Favorites->favorites.toList();Page.History->history;else->emptyList()
            }).filter{catalog.title(it).contains(query,true) || catalog.song(it)?.artistText?.contains(query,true)==true || catalog.song(it)?.album?.title?.contains(query,true)==true}}
            // Source is only the content page. All refractive surfaces are siblings, not sources.
            Box(Modifier.align(Alignment.CenterStart).offset(x=pane.centerStart.dp).width(mainWidth.dp).fillMaxHeight().padding(bottom=bottomReserve).clip(RoundedCornerShape(16.dp)).hazeSource(haze).background(bg)) {
                Column(Modifier.fillMaxSize().padding(start=20.dp,end=20.dp,top=20.dp,bottom=12.dp)) {
                    if(page.catalogRoot==null) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        if(page.catalogRoot==null) Text(page.label,fontSize=32.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
                        var libraryMenu by remember { mutableStateOf(false) }
                        Box { TextButton(onClick={libraryMenu=true}){Text("More")}; DropdownMenu(libraryMenu,{libraryMenu=false}) {
                            listOf(Page.Library,Page.Playlists,Page.Favorites,Page.Tags,Page.History,Page.Replay,Page.Downloads).forEach { dest ->
                                DropdownMenuItem(text={Text(dest.label)},onClick={libraryMenu=false;onPage(dest);query=""})
                            }
                        } }
                        if(page==Page.Playlists && activePlaylist!=null){TextButton(onClick={activePlaylist=null;query=""}){Text("‹ Playlists")}}
                        if(page==Page.Tags && activeTag!=null){TextButton(onClick={activeTag=null;query=""}){Text("‹ Tags")}}
                        if(smartSupported)TextButton(onClick={editingSmart=selectedPlaylist;smartEditor=true}){Text("Edit rules")}
                        if((page==Page.Artists || page==Page.Albums)&&activeGroup!=null){TextButton(onClick={activeGroup=null;query=""}){Text("‹ All")}}
                        if(page==Page.Library){TextButton(onClick={pick(false)},enabled=!selectingFiles){Text("Add files")};TextButton(onClick={pick(true)},enabled=!selectingFiles){Text("Add folder")}}
                    }
                    if(page!=Page.Settings && page!=Page.Replay && (page!=Page.Tags || activeTag!=null) && page.catalogRoot==null && (page!=Page.Playlists || activePlaylist!=null) && (page !in listOf(Page.Artists,Page.Albums) || activeGroup!=null)) {
                        OutlinedTextField(query,{query=it},modifier=Modifier.fillMaxWidth().padding(vertical=8.dp),placeholder={Text("Search title, artist or album")},singleLine=true,shape=RoundedCornerShape(20.dp))
                        Row(verticalAlignment=Alignment.CenterVertically){ Text("${rows.size} tracks",color=secondary,modifier=Modifier.weight(1f)); TextButton(onClick={player.playQueue(rows,0)},enabled=rows.isNotEmpty()){Text("Play all")};TextButton(onClick={player.playQueue(rows.shuffled(),0)},enabled=rows.isNotEmpty()){Text("Shuffle")}}
                    }
                    (storageError ?: message)?.let { Text(it,color=secondary,modifier=Modifier.padding(vertical=5.dp)) }
                    if(page==Page.Downloads) {
                        val bytes by produceState<Long?>(null,downloads){value=withContext(Dispatchers.IO){catalog.downloadBytes(downloads)}}
                        Text(bytes?.let { "${downloads.size} offline tracks · ${"%.1f".format(it/1048576.0)} MB" } ?: "Checking offline storage…",color=secondary)
                    }
                    linked?.let { Text(if(it.unresolved==0) "Linked Spotify playlist · read-only" else "Spotify · ${it.unresolved} unresolved; last complete playlist retained",color=secondary,fontSize=12.sp) }
                    if(smart!=null) Text(when { !smartSupported -> "Some imported rules are not supported on Windows yet. Showing the last saved tracks.";smartError -> "Could not refresh smart playlist.";smartRows==null -> "Refreshing smart playlist…";else -> "Smart playlist · updates from your library" },color=secondary)
                    if(page==Page.Settings) { Box(Modifier.weight(1f).fillMaxWidth()){settingsContent()} }
                    else if(page==Page.Tags && activeTag==null) {
                        val groups=tags.groupBy { it.tag.lowercase() }.values.sortedBy { it.first().tag.lowercase() }
                        LazyColumn { itemsIndexed(groups) { _, group ->
                            Row(Modifier.fillMaxWidth().clickable { activeTag=group.first().tag;query="" }.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text(group.first().tag,Modifier.weight(1f));Text("${group.size} tracks",color=secondary);TextButton(onClick={renameTag=group.first().tag}){Text("Rename")}
                            }
                        } }
                    }
                    else if(page==Page.Replay) DesktopReplayView(desktopLibrary, store, catalog) { keys, index -> player.playQueue(keys, index) }
                    else if(page in listOf(Page.Artists,Page.Albums)&&activeGroup==null){
                        if(groupTracks.isEmpty()) Text("No saved tracks yet",color=secondary,modifier=Modifier.padding(12.dp))
                        else LazyColumn { itemsIndexed(groupTracks.entries.toList(),key={_,item->item.key}){i,item->
                            Row(Modifier.fillMaxWidth().insetSeparator(i<groupTracks.size-1,scheme.background,0.dp,0.dp).clickable{activeGroup=item.key;query=""}.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
                                Text(item.key,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis);Text("${item.value.size} tracks",color=secondary,fontSize=12.sp)
                            }
                        }}
                    }
                    else if(page==Page.Playlists && activePlaylist==null) {
                        var name by remember {mutableStateOf("")}
                        Row(verticalAlignment=Alignment.CenterVertically){OutlinedTextField(name,{name=it},label={Text("New playlist")},modifier=Modifier.weight(1f));TextButton(onClick={val title=name;mutateLibrary { desktopLibrary.create(title,emptyList()) };name=""},enabled=libraryLoaded && name.isNotBlank()){Text("Create")}}
                        TextButton(enabled=libraryLoaded,onClick={editingSmart=null;smartEditor=true}){Text("New smart playlist")}
                        PlaylistFoldersView(playlists, desktopLibrary, folders, selectedFolder, { selectedFolder=it }, { activePlaylist = it;query="" }, { id -> mutateLibrary { desktopLibrary.remove(id) } })
                    } else if(page.catalogRoot!=null) { catalogStateHolder.SaveableStateProvider(page.name) { val root=page.catalogRoot!!;CataloguePage(catalog,root,player,favorites,::toggleFavorite,reduced,submittedSidebarSearch,sidebarSearchSequence,catalogSessions.getValue(root),{tagTrack=it}) } } else if(rows.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text(if(query.isNotBlank()) "No matching tracks" else "Add local music to get started",color=secondary)}
                    else LazyColumn(Modifier.fillMaxSize()) {
                        itemsIndexed(rows,key={i,path->"$i:$path"}){i,path->
                            var rowMenu by remember(path){mutableStateOf(false)}
                            Row(Modifier.fillMaxWidth().desktopContextAction{rowMenu=true}.insetSeparator(i < rows.lastIndex, scheme.background, 50.dp, 10.dp).clip(RoundedCornerShape(10.dp)).clickable{player.playQueue(rows,i)}.heightIn(min=52.dp).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text(if(state.path==path && state.playing) "▶" else "${i+1}",color=if(state.path==path) accent else secondary,modifier=Modifier.width(40.dp))
                                Text(if(state.path==path) state.title else catalog.title(path),Modifier.weight(1f),color=if(state.path==path) accent else ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Box {
                                    DesktopControl("···","Track actions",{rowMenu=true},size=40)
                                    DropdownMenu(rowMenu,{rowMenu=false}) {
                                        DropdownMenuItem(text={Text(if(path in favorites)"Remove favorite" else "Add to favorites")},onClick={rowMenu=false;toggleFavorite(path)})
                                        DropdownMenuItem(text={Text("Tags")},onClick={rowMenu=false;tagTrack=path})
                                        DropdownMenuItem(text={Text("Play next")},onClick={rowMenu=false;player.addNext(path)})
                                        DropdownMenuItem(text={Text("Add to queue")},onClick={rowMenu=false;player.appendQueue(path)})
                                        if(page==Page.Downloads)DropdownMenuItem(text={Text("Remove download")},onClick={rowMenu=false;deleteDownload(path)})
                                        playlists.filter { it.smart==null && it.id !in linkedIds }.forEach { p->DropdownMenuItem(text={Text("Add to ${p.title}")},onClick={rowMenu=false;mutateLibrary { desktopLibrary.addTrack(p.id,path) }}) }
                                        if(page==Page.Playlists && activePlaylist!=null && smart==null && activePlaylist !in linkedIds)DropdownMenuItem(text={Text("Remove from playlist")},onClick={rowMenu=false;activePlaylist?.let { id->mutateLibrary { desktopLibrary.removeTrack(id,path) } }})
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // The three workspaces are siblings. Only the explicit fullscreen player covers them.
            if (immersiveProgress < .99f) {
                if (left > 1f) Glass(haze,a,Modifier.align(Alignment.TopStart).width(left.dp).fillMaxHeight().padding(bottom=bottomReserve),16,structural=true) {
                    val labels = left >= 132f
                    Column(Modifier.fillMaxSize().padding(horizontal=8.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            DesktopControl("☰",if(expanded)"Collapse sidebar" else "Expand sidebar",{expanded=!expanded;store.set("sidebarExpanded",expanded.toString())})
                            if(labels) Text("Prism Glass",Modifier.weight(1f),fontWeight=FontWeight.SemiBold,maxLines=1)
                        }
                        if(labels) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            OutlinedTextField(sidebarSearch,{sidebarSearch=it},singleLine=true,placeholder={Text("Search")},shape=RoundedCornerShape(22.dp),modifier=Modifier.weight(1f).onPreviewKeyEvent { event ->
                                if(event.type==KeyEventType.KeyDown && event.key==Key.Enter){submitSidebarSearch();true}else false
                            })
                            DesktopControl("⌕","Search music",{submitSidebarSearch()},size=36)
                        } else DesktopControl("⌕","Search music",{onPage(Page.Search);query=""})
                        @Composable fun destination(dest:Page,title:String=dest.label,chosen:Boolean=page==dest,select:()->Unit={onPage(dest);query=""}) {
                            val selectedAmount by animateFloatAsState(if(chosen)1f else 0f,if(reduced)snap() else spring(dampingRatio=.84f,stiffness=Spring.StiffnessMediumLow),label="sidebar selection")
                            Row(Modifier.fillMaxWidth().heightIn(min=42.dp).clip(RoundedCornerShape(20.dp)).background(ink.copy(alpha=.10f*selectedAmount)).clickable(onClickLabel=title,onClick=select).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text(dest.glyph,color=if(chosen)scheme.primary else ink,fontSize=20.sp,modifier=Modifier.width(30.dp))
                                if(labels)Text(title,Modifier.weight(1f),fontSize=13.sp,color=if(chosen)scheme.primary else ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                        }
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                            destination(Page.Home);destination(Page.Library,"Library");destination(Page.Podcasts)
                            if(labels)Text("LIBRARY",color=secondary,fontSize=10.sp,modifier=Modifier.padding(top=12.dp,start=8.dp,bottom=4.dp))
                            destination(Page.History);destination(Page.Replay);destination(Page.Recent);destination(Page.Songs,"Songs");destination(Page.Artists);destination(Page.Albums);destination(Page.Downloads);destination(Page.Favorites);destination(Page.Tags)
                            if(labels)Row(Modifier.fillMaxWidth().padding(top=12.dp,start=8.dp),verticalAlignment=Alignment.CenterVertically){Text("PLAYLISTS",Modifier.weight(1f),color=secondary,fontSize=10.sp);DesktopControl("+","Create playlist",{activePlaylist=null;onPage(Page.Playlists);query=""},size=32)}
                            destination(Page.Playlists,"Playlists",page==Page.Playlists&&activePlaylist==null&&selectedFolder==null){activePlaylist=null;selectedFolder=null;onPage(Page.Playlists);query=""}
                            if(labels) {
                                val children=folders.groupBy { it.parentId }
                                val placed=folders.flatMap { it.playlists }.map { it.removePrefix("VL") }.toSet()
                                val stack=ArrayDeque<Pair<com.prism.music.data.PlaylistFolder,Int>>()
                                children[null].orEmpty().asReversed().forEach { stack.addLast(it to 0) }
                                val seen=mutableSetOf<String>()
                                while(stack.isNotEmpty()) {
                                    val (folder,depth)=stack.removeLast()
                                    if(!seen.add(folder.id)) continue
                                    val opened=folder.id in expandedFolders
                                    key(folder.id) { Row(Modifier.fillMaxWidth().padding(start=(depth.coerceAtMost(4)*12).dp),verticalAlignment=Alignment.CenterVertically) {
                                        DesktopControl(if(opened) "▾" else "▸",if(opened) "Collapse folder" else "Expand folder",{
                                            expandedFolders=if(opened) expandedFolders-folder.id else expandedFolders+folder.id
                                            store.list("expandedPlaylistFolders",expandedFolders.toList())
                                        },size=30)
                                        Text(folder.name,Modifier.weight(1f).clickable { activePlaylist=null;selectedFolder=folder.id;onPage(Page.Playlists);query="" },maxLines=1,overflow=TextOverflow.Ellipsis,color=if(page==Page.Playlists&&activePlaylist==null&&selectedFolder==folder.id)scheme.primary else ink,fontSize=13.sp)
                                    } }
                                    if(opened) {
                                        folder.playlists.mapNotNull { id -> playlists.firstOrNull { com.prism.music.data.PlaylistFolders.samePlaylist(it.id,id) } }.forEach { playlist ->
                                            key(playlist.id) { Box(Modifier.padding(start=((depth+1).coerceAtMost(4)*12).dp)) { destination(Page.Playlists,playlist.title,page==Page.Playlists&&activePlaylist==playlist.id){activePlaylist=playlist.id;selectedFolder=folder.id;onPage(Page.Playlists);query=""} } }
                                        }
                                        children[folder.id].orEmpty().asReversed().forEach { stack.addLast(it to depth+1) }
                                    }
                                }
                                playlists.filter { it.id.removePrefix("VL") !in placed }.forEach { playlist ->
                                    destination(Page.Playlists,playlist.title,page==Page.Playlists&&activePlaylist==playlist.id){activePlaylist=playlist.id;selectedFolder=null;onPage(Page.Playlists);query=""}
                                }
                            }
                        }
                        destination(Page.Settings,"Settings")
                    }
                }
                if(immersiveProgress<.02f && left>=DesktopWorkspacePolicy.RAIL && expanded && pane.leftGap>1f) ResizeHandle(Modifier.align(Alignment.TopStart).offset(x=left.dp).padding(bottom=bottomReserve),{delta->sidebarWidth=(sidebarWidth+delta).coerceIn(180f,340f)},{store.set("sidebarWidth",sidebarWidth.toString())})
                if(immersiveProgress<.02f && pane.rightGap>1f && pane.right>1f) ResizeHandle(Modifier.align(Alignment.TopStart).offset(x=pane.centerEnd.dp).padding(bottom=bottomReserve),{delta->panelWidth=(panelWidth-delta).coerceIn(230f,440f)},{store.set("panelWidth",panelWidth.toString())})
            }
            // Full-width transport stays available during ordinary browsing and Settings, even with no active track.
            if (immersiveProgress < .99f) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(playerHeight).offset(y=playerHeight*immersiveProgress.coerceIn(0f,1f)).hazeSource(haze).background(if(dark)Color(0xFF202126)else Color(0xFFE6E6EB),RoundedCornerShape(30.dp)))
                Glass(haze,a,Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(playerHeight).offset(y=playerHeight*immersiveProgress.coerceIn(0f,1f)),30) {
                val narrow=available<760f
                var drag by remember(state.path){mutableStateOf<Float?>(null)}
                val duration=state.duration.toFloat().coerceAtLeast(0f)
                var transportMenu by remember{mutableStateOf(false)}
                @Composable fun transportButtons(){
                    DesktopControl("previous","Previous track",{player.previous()},state.path!=null,36)
                    DesktopControl(if(state.playing)"pause" else "play",if(state.playing)"Pause" else "Play",{player.toggle()},state.path!=null,42)
                    DesktopControl("next","Next track",{player.next()},state.path!=null,36)
                }
                @Composable fun seekRow(modifier:Modifier=Modifier){Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    Text(timeText(drag?.toDouble()?:state.position),fontSize=10.sp,color=secondary)
                    PlayerSlider(drag?:state.position.toFloat().coerceIn(0f,duration),{drag=it},{drag?.let{player.seek(it.toDouble())};drag=null},0f..duration.coerceAtLeast(1f),Modifier.weight(1f),state.ready&&duration>0f)
                    Text(timeText(state.duration),fontSize=10.sp,color=secondary)
                }}
                @Composable fun trackInfo(modifier:Modifier){Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Cover(state.art,Modifier.size(if(narrow)38.dp else 48.dp).clickable(enabled=state.path!=null){expandPlayer()})
                    Column(Modifier.weight(1f).clickable(enabled=state.path!=null){expandPlayer()}){
                        Text(state.title.ifBlank{"Nothing playing"},fontSize=13.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(state.error?:if(state.buffering)"Buffering…" else state.artist,fontSize=11.sp,color=secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }}
                @Composable fun menu(){Box{
                    DesktopControl("···","Playback options",{transportMenu=true},size=36)
                    DropdownMenu(transportMenu,{transportMenu=false}){
                        DropdownMenuItem(text={Text("Now Playing")},onClick={transportMenu=false;openPanel("now")})
                        DropdownMenuItem(text={Text("Lyrics")},onClick={transportMenu=false;openPanel("lyrics")})
                        DropdownMenuItem(text={Text("Queue")},onClick={transportMenu=false;openPanel("queue")})
                        DropdownMenuItem(text={Text("Shuffle upcoming")},onClick={transportMenu=false;player.shuffleUpcoming()},enabled=state.queue.size>1)
                        DropdownMenuItem(text={Text(if(repeat)"Turn repeat off" else "Repeat queue")},onClick={transportMenu=false;repeat=!repeat;player.setRepeat(repeat);store.set("repeat",repeat.toString())})
                        DropdownMenuItem(text={Text("Tags")},onClick={transportMenu=false;tagTrack=state.path},enabled=state.path!=null)
                        DropdownMenuItem(text={Text("Track actions")},onClick={transportMenu=false;adjustmentsOpen=true;openPanel("now")},enabled=state.path!=null)
                        DropdownMenuItem(text={Text("Audio settings")},onClick={transportMenu=false;onPage(Page.Settings)})
                        Row(Modifier.width(220.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){Text("Volume",fontSize=12.sp);PlayerSlider(volume,{volume=it;player.volume(it.toDouble())},{store.set("volume",volume.toString())},0f..1f,Modifier.weight(1f))}
                    }
                }}
                if(narrow) Column(Modifier.fillMaxSize().padding(horizontal=10.dp,vertical=4.dp)){
                    Row(Modifier.fillMaxWidth().weight(1f),verticalAlignment=Alignment.CenterVertically){trackInfo(Modifier.weight(1f));transportButtons();menu()}
                    seekRow(Modifier.fillMaxWidth().height(32.dp))
                } else Row(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    trackInfo(Modifier.weight(1f))
                    Column(Modifier.weight(1.45f),horizontalAlignment=Alignment.CenterHorizontally){Row(verticalAlignment=Alignment.CenterVertically){DesktopControl("⇄","Shuffle upcoming",{player.shuffleUpcoming()},state.queue.size>1,32);transportButtons();DesktopControl("↻","Repeat queue",{repeat=!repeat;player.setRepeat(repeat);store.set("repeat",repeat.toString())},size=32,selected=repeat)};seekRow(Modifier.fillMaxWidth().height(24.dp))}
                    Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically){
                        DesktopControl(if(state.path?.let{it in favorites}==true)"♥" else "♡","Favorite",{state.path?.let(::toggleFavorite)},state.path!=null,32)
                        if(available>=1000f){DesktopControl("≋","Lyrics",{openPanel("lyrics")},size=32,selected=panel=="lyrics");DesktopControl("☷","Queue",{openPanel("queue")},size=32,selected=panel=="queue");PlayerSlider(volume,{volume=it;player.volume(it.toDouble())},{store.set("volume",volume.toString())},0f..1f,Modifier.weight(1f))}else Spacer(Modifier.weight(1f))
                        menu()
                    }
                }
            }
            }
            if(panelProgress>.005f && visualPlayerWidth>1f) {
                val playerTone by produceState<Color?>(null,state.art) {
                    value=withContext(Dispatchers.IO){DesktopArtworkTone.from(state.art)}
                }
                val playerBackground=playerTone ?: Color(0xFF242426)
                DesktopEnvironment(playerBackground) {
                    val playerInk=MaterialTheme.colorScheme.onSurface
                    val playerSecondary=MaterialTheme.colorScheme.onSurfaceVariant
                    var actions by remember { mutableStateOf(false) }
                        Box(Modifier.align(Alignment.TopEnd)
                        .fillMaxHeight().padding(bottom=bottomReserve*(1f-immersiveProgress.coerceIn(0f,1f)))
                        .width(visualPlayerWidth.dp).clip(RoundedCornerShape((16f*(1f-immersiveProgress.coerceIn(0f,1f))).dp)).background(playerBackground)) {
                        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(playerBackground,playerBackground.copy(alpha=.92f),Color(0xFF18181B)))))
                        Column(Modifier.fillMaxSize().padding(horizontal=16.dp,vertical=12.dp)) {
                            if(!immersiveTarget) {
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
                            @Composable fun playerTransport(modifier:Modifier=Modifier) {
                                Column(modifier,verticalArrangement=Arrangement.spacedBy(7.dp)) {
                                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(state.title.ifBlank{"Nothing playing"},fontSize=23.sp,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                                            Text(state.error?:if(state.buffering)"Buffering…" else state.artist,color=playerSecondary,fontSize=15.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                                            state.mixMove?.let{Text("Last Mix: ${it.replace('_',' ')}",fontSize=11.sp,color=playerSecondary)}
                                        }
                                        DesktopControl(if(state.path?.let{it in favorites}==true)"♥" else "♡","Favorite",{state.path?.let(::toggleFavorite)},state.path!=null)
                                        Box {
                                            DesktopControl("···","More playback actions",{actions=true})
                                            DropdownMenu(actions,{actions=false}) {
                                                DropdownMenuItem(text={Text("Speed, pitch & track actions")},onClick={actions=false;adjustmentsOpen=true},enabled=state.path!=null)
                                                DropdownMenuItem(text={Text("Audio settings")},onClick={actions=false;immersive=false;onPage(Page.Settings)})
                                                if(state.path?.let{DesktopCatalog.isOnline(it)}==true)DropdownMenuItem(text={Text(if(onlineCanvas)"Disable online Canvas" else "Enable online Canvas")},onClick={actions=false;onlineCanvas=!onlineCanvas;store.set("online_canvas",onlineCanvas.toString())})
                                                if(supportsLocalVideo(state.path))DropdownMenuItem(text={Text(if(localVideo)"Show artwork" else "Show local video")},onClick={actions=false;localVideo=!localVideo})
                                            }
                                        }
                                    }
                                    var drag by remember(state.path){mutableStateOf<Float?>(null)}
                                    val duration=state.duration.toFloat().coerceAtLeast(0f)
                                    PlayerSlider(drag?:state.position.toFloat().coerceIn(0f,duration),{drag=it},{drag?.let{player.seek(it.toDouble())};drag=null},0f..duration.coerceAtLeast(1f),enabled=state.ready&&duration>0)
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(timeText(drag?.toDouble()?:state.position),fontSize=12.sp,color=playerSecondary);Text(timeText(state.duration),fontSize=12.sp,color=playerSecondary)}
                                    Row(Modifier.fillMaxWidth().heightIn(min=72.dp),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                                        DesktopControl("previous","Previous track",{player.previous()},state.path!=null,52)
                                        DesktopControl(if(state.playing)"pause" else "play",if(state.playing)"Pause" else "Play",{player.toggle()},state.path!=null,64)
                                        DesktopControl("next","Next track",{player.next()},state.path!=null,52)
                                    }
                                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text("♪",color=playerSecondary);PlayerSlider(volume,{volume=it;player.volume(it.toDouble())},{store.set("volume",volume.toString())},0f..1f,Modifier.weight(1f));Text("♫",color=playerSecondary)}
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                                        DesktopControl("≋","Lyrics",{setPanel(if(retainedPanel=="lyrics")"now" else "lyrics")},selected=retainedPanel=="lyrics")
                                        DesktopControl("↻","Repeat",{repeat=!repeat;player.setRepeat(repeat);store.set("repeat",repeat.toString())},selected=repeat)
                                        DesktopControl("☷","Queue",{setPanel(if(retainedPanel=="queue")"now" else "queue")},selected=retainedPanel=="queue")
                                        DesktopControl(if(immersiveTarget)"↙" else "↗",if(immersiveTarget)"Exit fullscreen" else "Fullscreen player",{
                                            if(immersiveTarget){immersive=false;if(!canDock)setPanel("none")}else{immersive=true}
                                        })
                                    }
                                }
                            }
                            if(immersiveTarget && visualPlayerWidth>=780f && retainedPanel=="now") {
                                Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal=24.dp),horizontalArrangement=Arrangement.spacedBy(32.dp),verticalAlignment=Alignment.CenterVertically) {
                                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(),contentAlignment=Alignment.Center) {val size=Modifier.size(minOf(maxWidth,maxHeight,580.dp));val key=state.path
                                        if(localVideo&&windowVisible&&panel=="now"&&key!=null&&supportsLocalVideo(key))DesktopLocalVideo(player,key,size)else if(onlineCanvas&&!reduced&&windowVisible&&panel=="now"&&key!=null&&DesktopCatalog.isOnline(key))DesktopCanvasArtwork(catalog,player,key,size){Cover(state.art,Modifier.fillMaxSize())}else Cover(state.art,size)}
                                    playerTransport(Modifier.weight(1f).verticalScroll(rememberScrollState()))
                                }
                            } else {
                                Crossfade(retainedPanel,modifier=Modifier.weight(1f).fillMaxWidth(),animationSpec=if(reduced) snap() else tween(220),label="player pages") { active ->
                                    when(active) {
                                        "now" -> BoxWithConstraints(Modifier.fillMaxSize().padding(vertical=12.dp)) {
                                            val artwork=minOf(maxWidth,(maxHeight-100.dp).coerceAtLeast(64.dp),420.dp)
                                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally){
                                                val videoKey=state.path
                                                if(localVideo&&windowVisible&&panel=="now"&&retainedPanel=="now"&&videoKey!=null&&supportsLocalVideo(videoKey))DesktopLocalVideo(player,videoKey,Modifier.size(artwork))else if(onlineCanvas&&!reduced&&windowVisible&&panel=="now"&&retainedPanel=="now"&&videoKey!=null&&DesktopCatalog.isOnline(videoKey))DesktopCanvasArtwork(catalog,player,videoKey,Modifier.size(artwork)){Cover(state.art,Modifier.fillMaxSize())}else Cover(state.art,Modifier.size(artwork))
                                                if(!immersiveTarget){
                                                    Spacer(Modifier.height(14.dp));Text(state.title.ifBlank{"Nothing playing"},fontSize=20.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.fillMaxWidth(),maxLines=2,overflow=TextOverflow.Ellipsis)
                                                    Text(state.artist,color=playerSecondary,modifier=Modifier.fillMaxWidth(),maxLines=2,overflow=TextOverflow.Ellipsis)
                                                    state.path?.let { key -> Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                                        DesktopControl(if(key in favorites)"♥" else "♡","Favorite",{toggleFavorite(key)});TextButton(onClick={adjustmentsOpen=true}){Text("Track actions")};if(supportsLocalVideo(key))TextButton(onClick={localVideo=!localVideo}){Text(if(localVideo)"Artwork" else "Video")}
                                                    }}
                                                }
                                            }
                                        }
                                        "lyrics" -> LyricsPanel(catalog,state.path,state.position,player::seek,reduced)
                                        else -> LazyColumn { itemsIndexed(state.queue,key={i,p->"$i:$p"}){i,p->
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
                                        } }
                                    }
                                }
                                if(immersiveTarget) playerTransport(Modifier.fillMaxWidth())
                            }
                        }
                        if(adjustmentsOpen) AlertDialog(onDismissRequest={adjustmentsOpen=false},title={Text("Track actions")},text={Column(Modifier.fillMaxWidth().heightIn(max=420.dp).verticalScroll(rememberScrollState())) {
                            DesktopKaraokeControls(sing,state.path)
                            DesktopMixControls(store,player,musicAnalysis,state,djFlow){djFlow=it;store.set("djFlow",it.name)}
                            if(state.path!=null){var speedDraft by remember(state.path,state.rate){mutableFloatStateOf(state.rate.toFloat())};var pitchDraft by remember(state.path,state.pitch){mutableFloatStateOf(state.pitch.toFloat())};Text("Playback speed ${"%.2f".format(speedDraft)}×",modifier=Modifier.padding(top=12.dp));Slider(value=speedDraft.coerceIn(.5f,2f),onValueChange={speedDraft=it},onValueChangeFinished={saveAdjustment(speedDraft.toDouble(),pitchDraft.toInt())},valueRange=.5f..2f);Text("Pitch ${pitchDraft.toInt()} semitones");Slider(value=pitchDraft,onValueChange={pitchDraft=it},onValueChangeFinished={saveAdjustment(speedDraft.toDouble(),pitchDraft.toInt())},valueRange=-12f..12f,steps=23);TextButton(onClick={saveAdjustment(1.0,0)}){Text("Reset speed and pitch")}; if(state.path?.let(DesktopCatalog::isOnline)==true){ val key=state.path!!; TextButton(enabled=!downloading,onClick={if(key in downloads){deleteDownload(key)}else scope.launch{downloading=true;try{catalog.download(key);downloads=catalog.downloaded();message="Audio saved offline"}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){message="Download unavailable (${e.javaClass.simpleName})"}finally{downloading=false}}}){Text(if(downloading)"Downloading…" else if(key in downloads)"Remove download" else "Download")}}; if(playlists.any{it.smart==null && it.id !in linkedIds}){var choose by remember{mutableStateOf(false)};Box{TextButton(onClick={choose=true}){Text("Add to playlist")};DropdownMenu(choose,{choose=false}){playlists.filter{it.smart==null && it.id !in linkedIds}.forEach { p->DropdownMenuItem(text={Text(p.title)},onClick={state.path?.let{val key=it;mutateLibrary { desktopLibrary.addTrack(p.id,key) }};choose=false})}}}}}
                        }},confirmButton={TextButton(onClick={adjustmentsOpen=false}){Text("Done")}})

                    }
                }
            }
        }
    }
}

private data class DesktopLayoutTarget(val sidebar:Boolean,val expanded:Boolean,val player:Boolean,val immersive:Boolean)

private fun timeText(s:Double):String {val n=s.takeIf{it.isFinite()&&it>=0}?.toLong()?:0;return "%d:%02d".format(n/60,n%60)}
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun SettingSlider(label:String,value:Float,range:ClosedFloatingPointRange<Float>,default:Float,onChange:(Float)->Unit,save:()->Unit,separator:Boolean=true){
    val ink=MaterialTheme.colorScheme.onSurface
    val accent=MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().insetSeparator(separator, MaterialTheme.colorScheme.background, 0.dp, 0.dp)) {
    Row(verticalAlignment=Alignment.CenterVertically){Text(label,Modifier.weight(1f));Text("${(value*100).roundToInt()}%")}
    Slider(value,onChange,valueRange=range,onValueChangeFinished=save,track={ state ->
        Canvas(Modifier.fillMaxWidth().height(36.dp)) {
            val y=size.height/2f
            val f=Defaults.marker(state.value,range.start,range.endInclusive)
            val rtl=layoutDirection==androidx.compose.ui.unit.LayoutDirection.Rtl
            fun xAt(fraction:Float)=size.width*(if(rtl)1f-fraction else fraction)
            val x=xAt(Defaults.marker(default,range.start,range.endInclusive))
            drawLine(ink.copy(alpha=.16f),Offset(0f,y),Offset(size.width,y),4.dp.toPx(),StrokeCap.Round)
            if(f>0f)drawLine(accent,Offset(xAt(0f),y),Offset(xAt(f),y),4.dp.toPx(),StrokeCap.Round)
            drawLine(ink.copy(alpha=.7f),Offset(x,y+3.dp.toPx()),Offset(x,y+17.dp.toPx()),1.5.dp.toPx(),StrokeCap.Round)
        }
    },thumb={ Box(Modifier.size(20.dp).background(accent,androidx.compose.foundation.shape.CircleShape)) })
    Text("Default ${(default*100).roundToInt()}%",fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable private fun Cover(bytes:ByteArray?,modifier:Modifier) { val image=remember(bytes){bytes?.let{runCatching{SkiaImage.makeFromEncoded(it).toComposeImageBitmap()}.getOrNull()}};Box(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center){if(image!=null)Image(image,"Album artwork",Modifier.fillMaxSize(),contentScale=ContentScale.Crop) else Text("♫",fontSize=30.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)} }
@Composable private fun ResizeHandle(modifier:Modifier,delta:(Float)->Unit,finished:()->Unit){val density=LocalDensity.current;val current by rememberUpdatedState(delta);val end by rememberUpdatedState(finished);Box(modifier.width(8.dp).fillMaxHeight().pointerHoverIcon(PointerIcon(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.E_RESIZE_CURSOR))).pointerInput(density){detectHorizontalDragGestures(onDragEnd={end()},onDragCancel={end()}){change,amount->change.consume();current(with(density){amount.toDp().value})}})}

/** Same calibrated optics and scalar policy as Android, on desktop's Haze/Skia source. */
@Composable private fun Glass(haze:HazeState,a:DesktopAppearance,modifier:Modifier,radius:Int,structural:Boolean=false,content:@Composable BoxScope.()->Unit){
    val shape=remember(radius){RoundedCornerShape(radius.dp)};val appearance=rememberUpdatedState(a)
    val style=remember(shape,a.clear){(if(a.clear)GlassStyle.clear else GlassStyle.regular).then { shape(shape); val v=appearance.value;val e=GlassPolicy.edges(v.dark,v.clear)
        edgeSoftness(1.2.dp);lightPosition(BiasAlignment(-.25f,-.65f));edgeOutline(Color.Black.copy(alpha=e.outline),.55.dp,e.outlineEnds)
        rimHighlight(GlassPolicy.calibratedHighlight(e.rim,v.highlight),1.dp,e.sides);specularIntensity(GlassPolicy.calibratedHighlight(e.specular,v.highlight));edgeShadow(Color.Black.copy(alpha=e.shadow));ambientResponse(e.ambient)
        contrast(if(v.clear){if(v.dark).12f else .08f}else if(v.dark).08f else 0f)
        val white=if(v.clear){if(v.dark)-.18f else .17f}else if(v.dark)-.22f else .55f
        whitePoint((white*v.tint*(1-v.wash*.45f)).coerceIn(-.95f,.95f));tint((if(v.dark)Color(0xFF525254)else Color(0xFFF2F2F7)).copy(alpha=GlassPolicy.washAlpha(v.wash,false)));chromaMultiplier(1f-.18f*v.wash)
        val o=liquidOptics(v.clear,v.blur);optics(if(v.clear)o else o.copy(blurRadius=OpticalSizeValue.Fixed(GlassPolicy.blurRadius(24f,v.blur).dp)))
    }}
    val alpha=GlassPolicy.shadowAlpha(a.shadow,if(a.dark)1f else 0f)
    val input=remember(haze){HazeInput.Sources(state=haze,retention=HazeSourceRetention.ClearWhenUnavailable)}
    if(structural) {
        val panelStyle=remember(a.dark,a.blur,a.wash){dev.chrisbanes.haze.blur.HazeBlurStyle {
            blurRadius(GlassPolicy.blurRadius(20f,a.blur).dp);noiseFactor(0f)
            colorEffects(listOf(dev.chrisbanes.haze.blur.HazeColorEffect.tint((if(a.dark)Color(0xFF1C1C1E) else Color(0xFFF2F2F7)).copy(alpha=.76f))))
        }}
        Box(modifier.clip(shape).background(if(a.dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)),propagateMinConstraints=true){
            Box(Modifier.matchParentSize().hazeBlur(input=input,style=panelStyle))
            Box(Modifier.matchParentSize().clip(shape),propagateMinConstraints=false,content=content)
        }
    } else Box(modifier.dropShadow(shape,Shadow(radius=GlassPolicy.SHADOW_RADIUS_DP.dp,color=Color.Black.copy(alpha=alpha),offset=DpOffset(0.dp,GlassPolicy.SHADOW_OFFSET_DP.dp))),propagateMinConstraints=true){Box(Modifier.matchParentSize().clip(shape).hazeGlass(input=input,style=style));Box(Modifier.matchParentSize().clip(shape),propagateMinConstraints=false,content=content)}
}
