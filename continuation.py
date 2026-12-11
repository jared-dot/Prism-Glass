"""Further source integration on top of the cumulative, baseline-checked revision."""
from pathlib import Path
from checkpoint1 import AND, DESK, DAPP, MANIFEST, BUILD, replace
from extend import D, between
P=Path(__file__).resolve().parent/'payload'
# These are exact Git objects from the previously established successful baseline, not a new audit.
CANONICAL={
    'data/spotify/SpotifyAuth.kt':'b7f736eed024727ef27d67cbef1bf28776de8f59',
    'data/spotify/SpotifyApi.kt':'e9db68ff4ca5d399177749be21a97c76b422b856',
    'data/spotify/SpotifyParse.kt':'41f4b5d25f0ba1043a0207138127c3cfd4c53655',
    'data/imports/TrackMatcher.kt':'95c55eedc4a331505b78b9f8bcf1f60020bea90c',
    'data/imports/ImportKeys.kt':'bd69f6a30fc98395e0881ba43a153d12e9210024',
    'data/lyrics/WordTiming.kt':'d005ede5dc921dfc22b8ed4ea0890e104204ba5b',
    'data/lyrics/SongMatch.kt':'3a2d8effcc17337a237af1e51cb81bd0e979b622',
    'data/lyrics/HanForms.kt':'9a680fb73af1facf84fa289a22f2634a0610aa13',
    'data/lyrics/roman/JapaneseKanji.kt':'5d37e281cd604d03653495bb6f27f47d78c699d8',
    'data/lyrics/roman/Scripts.kt':'29cc72a4ef79860206ae9e0d1547174e0c263c29',
    'data/lyrics/roman/Hangul.kt':'b1536bdbdf58b9fb5885b7e0179941aca30307f4',
    'data/lyrics/LyricsSync.kt':'573db04b2f4d3ee366355d036ac3b4af42dff5f8',
}
IMPORT_MODELS=AND/'data/imports/ImportModels.kt'
SPOTIFY_LIBRARY=AND/'data/spotify/SpotifyLibrary.kt'
SPOTIFY_PLAYLISTS=AND/'data/spotify/SpotifyPlaylists.kt'
EXPECTED={**{AND/p:h for p,h in CANONICAL.items()},IMPORT_MODELS:'fb60c3ee3a3c55a4727196e03ee3a5b34a148fbe',SPOTIFY_LIBRARY:'161cb1ad3ce2a6038ea9fc2ae0da9cfa5e0db0b9',SPOTIFY_PLAYLISTS:'9a93336623a35b0d8c98d1c7321495ea1a000e70', DAPP/'audio/TrackPcm.kt':'da20e9ff3816bbb92d3ae252591d969407dc07e5'}

def apply(writes,deletes,baseline):
    def put(p,s):writes[p]=s.encode('utf-8') if isinstance(s,str) else s
    def read(p):return (writes[p] if p in writes else baseline[p]).decode('utf-8')
    # Same matching status on Android and Windows, extracted without changing its package or logic.
    source=read(IMPORT_MODELS)
    start='/** How far a song\'s match got ('
    end='/**\n * One play read from a file'
    a,b=source.index(start),source.index(end)
    match_status=source[a:b]
    put(IMPORT_MODELS,source[:a]+source[b:])
    status_path=IMPORT_MODELS.with_name('MatchStatus.kt')
    put(status_path,'package com.prism.music.data.imports\n\n'+match_status)
    # Extract the official-API library interface and implementation, leaving the Android web-session
    # implementation where it was. The field projection comes directly from Prism's original constant.
    lib=read(SPOTIFY_LIBRARY)
    split='/**\n * The library through the sign-in'
    a=lib.index('/**\n * Where "Your playlists"')
    b=lib.index(split)
    playlist_src=read(SPOTIFY_PLAYLISTS)
    constants='\n'.join(x.strip() for x in playlist_src.splitlines() if 'const val TRACK_FIELDS =' in x or 'const val ITEM_FIELDS =' in x)
    if len(constants.splitlines())!=2:raise ValueError('Spotify projection constants changed')
    shared=lib[a:b].replace('SpotifyPlaylists.ITEM_FIELDS','SpotifyApiFields.ITEM_FIELDS')
    shared='package com.prism.music.data.spotify\n\n'+shared+'\nprivate object SpotifyApiFields {\n'+constants+'\n}\n'
    api_path=SPOTIFY_LIBRARY.with_name('SpotifyApiLibrary.kt')
    put(api_path,shared)
    put(SPOTIFY_LIBRARY,lib[:a]+lib[b:])
    entries=list(CANONICAL)+[str(status_path.relative_to(AND)).replace('\\','/'),str(api_path.relative_to(AND)).replace('\\','/')]
    put(MANIFEST,read(MANIFEST)+''.join(x+'\n' for x in entries))
    # Platform adapter and encrypted account storage; no token data in the backup/preferences store.
    put(DESK/'data/spotify/SpotifyStore.kt',(P/'SpotifyStore.kt').read_bytes())
    for name in ('DesktopSpotify.kt','SpotifySettingsPanel.kt'):
        put(DAPP/name,(P/name).read_bytes())
    put(BUILD,replace(read(BUILD),'implementation("org.xerial:sqlite-jdbc:3.51.3.0")','implementation("org.xerial:sqlite-jdbc:3.51.3.0")\n    implementation("net.java.dev.jna:jna-platform:5.17.0") // Windows DPAPI; no portable credentials'))
    put(DAPP/'DesktopStore.kt',replace(read(DAPP/'DesktopStore.kt'),'    fun libraryDatabaseFile(): File = File(dir,"library.sqlite3")','    fun libraryDatabaseFile(): File = File(dir,"library.sqlite3")\n    fun spotifyCredentialFile(): File = File(dir,"credentials/spotify.dpapi")'))
    main=read(DAPP/'Main.kt')
    main=replace(main,'    val settingsContent: @Composable () -> Unit = {','''    val spotify by produceState<DesktopSpotify?>(null,store,catalog) {
        value=withContext(Dispatchers.IO){runCatching{DesktopSpotify(com.prism.music.data.spotify.SpotifyStore(store.spotifyCredentialFile()),catalog)}.getOrNull()}
    }
    val settingsContent: @Composable () -> Unit = {''')
    main=replace(main,'                        Text("Windows development port · public YouTube Music and local audio. Account sign-in, Spotify and advanced Android DSP are not yet available.",color=secondary)',(P/'spotify_settings.kt.fragment').read_text()+'                        Text("Windows development port · YouTube Music account sign-in and advanced Android DSP are still being ported.",color=secondary)')
    put(DAPP/'Main.kt',main)
    # More features are integrated in the same transaction below, never via remote writes.
    karaoke(writes,deletes,baseline,read,put)
    lyrics_and_native(writes,deletes,baseline,read,put)
    put(Path("desktop/src/test/kotlin/com/prism/desktop/DesktopContinuationTest.kt"),(P/"DesktopContinuationTest.kt").read_bytes())

def lyrics_and_native(writes,deletes,baseline,read,put):
    # The canonical LyricsRepository compiles on both platforms. Android's preferences typealias
    # preserves its exact SharedPreferences API and all existing caller/test assignments.
    path=AND/'data/lyrics/Lyrics.kt'
    source=read(path)
    if source.count('android.content.SharedPreferences')!=4:raise ValueError('Unexpected lyric preference boundary')
    source=source.replace('android.content.SharedPreferences','LyricPreferences')
    source=replace(source,'com.prism.music.BuildConfig.VERSION_CODE,','lyricsCacheVersion(),')
    import re
    source,n=re.subn(r'com\.prism\.music\.playback\.AudioDiagnostics\.log\("lyrics", ("[^\n]*")\)',r'lyricDiagnostic { \1 }',source)
    if n!=2:raise ValueError('Unexpected lyric diagnostic boundary')
    put(path,source)
    put(AND/'data/lyrics/LyricPreferences.kt','package com.prism.music.data.lyrics\n\ntypealias LyricPreferences = android.content.SharedPreferences\ninternal fun lyricsCacheVersion() = com.prism.music.BuildConfig.VERSION_CODE\ninternal fun lyricDiagnostic(message:()->String) = com.prism.music.playback.AudioDiagnostics.log("lyrics",message())\n')
    put(MANIFEST,read(MANIFEST)+'data/lyrics/Lyrics.kt\n')
    put(DESK/'data/lyrics/LyricPreferences.kt',(P/'LyricPreferences.desktop.kt').read_bytes())
    put(DESK/'data/db/DesktopLyricDatabase.kt',(P/'DesktopLyricDatabase.kt').read_bytes())
    put(DESK/'data/prefs/LyricsSettings.kt',(P/'LyricsSettings.kt').read_bytes())
    put(DAPP/'DesktopLyricsEngine.kt',(P/'DesktopLyricsEngine.kt').read_bytes())
    put(BUILD,replace(read(BUILD),'implementation("net.java.dev.jna:jna-platform:5.17.0")','implementation("org.jsoup:jsoup:1.23.2")\n    implementation("net.java.dev.jna:jna-platform:5.17.0")'))
    put(DAPP/'DesktopStore.kt',replace(read(DAPP/'DesktopStore.kt'),'    fun spotifyCredentialFile(): File = File(dir,"credentials/spotify.dpapi")','    fun spotifyCredentialFile(): File = File(dir,"credentials/spotify.dpapi")\n    fun lyricsDatabaseFile():File=File(dir,"lyrics.sqlite3")'))
    # Keep the existing DesktopLyrics transport adapter; add original source and duet/background data.
    source=read(DAPP/'DesktopLyrics.kt')
    source=replace(source,'val plain: String?)','val plain: String?,val source:com.prism.music.data.prefs.LyricsSource?=null)')
    source=replace(source,'val alignEnd: Boolean = false)','val alignEnd: Boolean = false,val background:List<LyricWord> = emptyList())')
    source=replace(source,'Line(l.timeMs,l.text,l.endMs,l.words,l.isGap,l.alignEnd)','Line(l.timeMs,l.text,l.endMs,l.words,l.isGap,l.alignEnd,l.background)')
    source=replace(source,'        fun parse(lrc: String): List<Line>','        fun fromOriginal(value:com.prism.music.data.lyrics.Lyrics)=if(value.synced)DesktopLyrics(value.lines.map(::line),null,value.source)else DesktopLyrics(emptyList(),value.plain,value.source)\n        fun parse(lrc: String): List<Line>')
    put(DAPP/'DesktopLyrics.kt',source)
    source=read(DAPP/'DesktopCatalog.kt')
    source=between(source,'    suspend fun lyrics(key: String): DesktopLyrics','    companion object {',"""    private val lyricEngine by lazy { DesktopLyricsEngine(store,this,http,music) }
    suspend fun lyrics(key:String,source:com.prism.music.data.prefs.LyricsSource?=null,force:Boolean=false)=lyricEngine.load(key,source,force)
    suspend fun chooseLyrics(key:String,source:com.prism.music.data.prefs.LyricsSource?)=lyricEngine.choose(key,source)
    suspend fun saveLyrics(key:String,text:String)=lyricEngine.save(key,text)
    suspend fun deleteUserLyrics(key:String)=lyricEngine.deleteUser(key)
    suspend fun searchLyricsAs(key:String,title:String,artist:String)=lyricEngine.setSearch(key,title,artist)
""")
    put(DAPP/'DesktopCatalog.kt',source)
    source=read(DAPP/'CatalogPage.kt');start=source.index('@Composable internal fun LyricsPanel(')
    put(DAPP/'CatalogPage.kt',source[:start]+(P/'lyrics_panel_full.kt.fragment').read_text())



def karaoke(writes,deletes,baseline,read,put):
    for name in ('DesktopKaraoke.kt','DesktopStemMix.kt'):
        put(DAPP/'audio'/name,(P/name).read_bytes())
    put(DAPP/'DesktopKaraokeControls.kt',(P/'DesktopKaraokeControls.kt').read_bytes())
    p=DAPP/'audio/TrackPcm.kt';s=read(p)
    s=replace(s,'source: String, settings: DspSettings) : AutoCloseable {','source: String?, settings: DspSettings, stems: DesktopStemPair? = null, private val vocalLevel: () -> Float = {1f}) : AutoCloseable {')
    s=replace(s,'    private val decoder = FfmpegDecoder(source, start)\n    val duration = decoder.duration\n    val title get() = decoder.title\n    val artist get() = decoder.artist',
              '    private val stemReader=stems?.open(start,vocalLevel())\n    private val decoder=if(stemReader==null)FfmpegDecoder(requireNotNull(source),start)else null\n    val duration=stemReader?.duration ?: requireNotNull(decoder).duration\n    val title=stems?.title ?: decoder?.title\n    val artist=stems?.artist ?: decoder?.artist')
    s=replace(s,'} catch (t: Throwable) { decoder.close(); throw t }','} catch (t: Throwable) { decoder?.close();stemReader?.close();throw t }')
    s=replace(s,'val n = decoder.read(raw)','val n = stemReader?.read(raw,vocalLevel()) ?: requireNotNull(decoder).read(raw)')
    s=replace(s,'finally { decoder.close() }','finally { try { decoder?.close() } finally { stemReader?.close() } }')
    put(p,s)
    p=DAPP/'DesktopPlayerConnection.kt';s=read(p)
    s=replace(s,'import com.prism.desktop.audio.TrackPcm','import com.prism.desktop.audio.TrackPcm\nimport com.prism.desktop.audio.DesktopStemPair')
    s=replace(s,'    private fun source(key:String)=','    @Volatile private var stemPair:DesktopStemPair?=null\n    @Volatile private var vocalLevel=0f\n    fun karaokeLevel(value:Float){if(value.isFinite())vocalLevel=value.coerceIn(0f,1f)}\n    fun enableKaraoke(pair:DesktopStemPair,level:Float):Boolean=synchronized(lock){\n        val s=mutable.value\n        if(closed.get()||s.path!=pair.key)return@synchronized false\n        karaokeLevel(level);stemPair=pair\n        load(s.queue,s.index,s.position,wantPlaying);true\n    }\n    fun disableKaraoke()=synchronized(lock){\n        val pair=stemPair;stemPair=null;val s=mutable.value\n        if(pair!=null&&s.path==pair.key&&!closed.get())load(s.queue,s.index,s.position,wantPlaying)\n    }\n    private fun openTrack(key:String,start:Double,rate:Double,pitch:Int,settings:DspSettings):TrackPcm {\n        val stem=stemPair?.takeIf{it.key==key}\n        return TrackPcm(key,start,rate,pitch,if(stem==null)source(key)else null,settings,stem){vocalLevel}\n    }\n    private fun source(key:String)=')
    s=replace(s,'TrackPcm(c.key,0.0,c.rate,c.pitch,source(c.key),c.settings)','openTrack(c.key,0.0,c.rate,c.pitch,c.settings)')
    s=replace(s,'TrackPcm(key,start,rate,pitch,source(key),dsp)','openTrack(key,start,rate,pitch,dsp)')
    put(p,s)
    p=DAPP/'Main.kt';s=read(p)
    s=replace(s,'    val storageError by store.persistenceError.collectAsState()','    val sing=remember(store,catalog,player,scope){DesktopKaraokeController(com.prism.desktop.audio.DesktopKaraoke(File(store.cacheDirectory(),"sing"),catalog),player,scope)}\n    LaunchedEffect(state.path){sing.trackChanged(state.path)}\n    val storageError by store.persistenceError.collectAsState()')
    s=replace(s,'text={Column(Modifier.fillMaxWidth().heightIn(max=420.dp).verticalScroll(rememberScrollState())) {','text={Column(Modifier.fillMaxWidth().heightIn(max=420.dp).verticalScroll(rememberScrollState())) {\n                            DesktopKaraokeControls(sing,state.path)')
    put(p,s)
