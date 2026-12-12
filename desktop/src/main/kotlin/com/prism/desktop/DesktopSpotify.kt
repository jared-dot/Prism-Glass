package com.prism.desktop

import com.prism.music.data.spotify.*
import com.prism.music.data.imports.*
import com.prism.music.data.innertube.SearchFilter
import com.prism.music.data.model.SongItem
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.awt.Desktop
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.TimeUnit
import com.sun.net.httpserver.HttpServer

/** Original Prism OAuth, API pacing, pagination and sure-match policy, with desktop platform boundaries. */
internal class DesktopSpotify(private val store: SpotifyStore, private val catalog: DesktopCatalog, private val desktopLibrary: DesktopLibrary) {
    private val recordings = SpotifyImportMatches(desktopLibrary)
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(15,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).callTimeout(45,TimeUnit.SECONDS).build()
    private val api = SpotifyApi(http,store)
    private val library = ApiLibrary(api)
    private val gate=Mutex()
    val clientId get()=store.clientId
    val account get()=store.userName
    val connected get()=store.connected
    private val accountChanges = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val accountRevision = accountChanges.asStateFlow()
    private val lastAttempt = mutableMapOf<String,Long>()
    private var retryAfter = 0L
    data class Imported(val playlists: List<DesktopPlaylist>, val favorites: List<String>, val history: List<String>, val top: List<String>, val matched: Int, val unmatched: Int)
    suspend fun connect(clientId:String):SpotifyProfile = gate.withLock {
        require(SpotifyOAuth.validClientId(clientId)) { "Invalid Spotify developer client ID" }
        val verifier=Pkce.verifier();val state=Pkce.state()
        val redirect=SpotifyOAuth.REDIRECT_TO_REGISTER
        val answer=CompletableDeferred<SpotifyOAuth.Callback>()
        val server=withContext(Dispatchers.IO){HttpServer.create(InetSocketAddress("127.0.0.1",SpotifyOAuth.PORT),4)}
        try {
            server.createContext("/callback") { exchange ->
                try {
                    val result=if(exchange.requestMethod=="GET" && exchange.requestURI.path=="/callback" && exchange.requestURI.rawQuery.orEmpty().length<=8192)
                        runCatching{SpotifyOAuth.parseCallback(exchange.requestURI.rawQuery,state)}.getOrDefault(SpotifyOAuth.Callback.Invalid)
                    else SpotifyOAuth.Callback.Invalid
                    val good=result is SpotifyOAuth.Callback.Code || result is SpotifyOAuth.Callback.Refused
                    val msg=if(good)"Spotify answered. Return to Prism Glass." else "Not a valid Prism Glass sign-in response."
                    val bytes=msg.toByteArray(Charsets.UTF_8)
                    exchange.responseHeaders.set("Cache-Control","no-store")
                    exchange.responseHeaders.set("Content-Type","text/plain; charset=utf-8")
                    exchange.sendResponseHeaders(if(good)200 else 400,bytes.size.toLong())
                    exchange.responseBody.use{it.write(bytes)}
                    if(good)answer.complete(result)
                } finally { exchange.close() }
            }
            server.start()
            withContext(Dispatchers.IO){
                check(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)){"No default browser"}
                Desktop.getDesktop().browse(URI(SpotifyOAuth.authorizeUrl(clientId,redirect,state,Pkce.challenge(verifier))))
            }
            val response=withTimeout(180_000){answer.await()}
            if(response !is SpotifyOAuth.Callback.Code)throw IllegalStateException("Spotify authorization declined")
            withContext(Dispatchers.IO){
                store.clientId=clientId;store.clearTokens()
                try {api.exchange(clientId,response.code,redirect,verifier)}
                catch(t:Throwable){store.clearTokens();throw t}
            }
        } finally { server.stop(0);accountChanges.update { it+1 } }
    }
    suspend fun disconnect()=gate.withLock {withContext(Dispatchers.IO){store.clearTokens();accountChanges.update { it+1 }}}

    /** Manual review/relink and background refresh share the same serialized account boundary. */
    suspend fun linkSelected(selected: SpotifyPlaylist, review:suspend(List<SpotifyReviewItem>)->Map<String,String>, progress:(String)->Unit):SpotifyLinkResult? = gate.withLock {
        withContext(Dispatchers.IO) { refreshLink(selected.id, true, review, progress) }
    }
    // Reserved local mirror identifier; cannot be confused with a Spotify base62 playlist ID.
    private val likesId="__liked_tracks__"
    suspend fun linkLikes(review:suspend(List<SpotifyReviewItem>)->Map<String,String>,progress:(String)->Unit):SpotifyLinkResult?=gate.withLock {
        withContext(Dispatchers.IO){refreshLink(likesId,true,review,progress)}
    }
    private suspend fun refreshLink(id:String, explicit:Boolean, review:suspend(List<SpotifyReviewItem>)->Map<String,String>, progress:(String)->Unit):SpotifyLinkResult? {
        check(store.connected)
        val account=requireNotNull(store.userId)
        val before=desktopLibrary.spotifyLinks().firstOrNull { it.account==account && it.spotifyId==id }
        if(!explicit && (before==null || before.deleted)) return null
        val snapshot:Pair<String,String?>
        val tracks:List<SpotifyTrack>
        if(id==likesId){
            progress("Reading complete Spotify liked songs")
            val first=library.completeSavedTracks(100)
            val again=library.completeSavedTracks(100)
            require(first.map{it.track.uri to it.addedAt}==again.map{it.track.uri to it.addedAt}){"Spotify likes changed during refresh"}
            val digest=java.security.MessageDigest.getInstance("SHA-256")
            again.forEach{digest.update((it.track.uri+"|"+it.addedAt+"\n").toByteArray(Charsets.UTF_8))}
            snapshot="likes:"+digest.digest().joinToString(""){"%02x".format(it)} to "Spotify Liked Songs"
            tracks=again.map{it.track}
        }else{
            snapshot=library.requirePlaylistSnapshot(id)
            require(snapshot.first.isNotBlank())
            tracks=if(before!=null&&!before.deleted&&before.snapshot==snapshot.first)before.sourceTracks else {
                progress("Reading Spotify playlist")
                val items=library.completePlaylistItems(id,100)
                require(library.requirePlaylistSnapshot(id).first==snapshot.first){"Spotify playlist changed during refresh"}
                items
            }
        }
        val title=snapshot.second?.takeIf{it.isNotBlank()}?:before?.title?:"Spotify playlist"
        val matcher=TrackMatcher { q -> catalog.music.search(q,SearchFilter.SONGS).items.filterIsInstance<SongItem>().map{it.song} }
        val unique=tracks.distinctBy{it.uri}
        val saved=desktopLibrary.spotifyMatches(account,unique.map{it.uri})
        val toMatch=if(explicit) unique else unique.filter { t -> saved[t.uri]==null || saved[t.uri]?.let { it.status==MatchStatus.NONE && System.currentTimeMillis()-it.checkedAt>=7*86_400_000L }==true }.take(25)
        val found=recordings.resolve(account,toMatch,{ t -> matcher.match(TrackToMatch(t.title,t.artist,t.album,t.durationMs,0,t.isrc)) },review,progress)
        val all=saved.mapNotNull { (uri,record)->record.song?.takeIf{record.status.matched}?.let{uri to it} }.toMap()+found
        val accepted=catalog.rememberSongs(all.values.distinctBy{it.id}).toSet()
        val matches=all.mapValues { "ytm:${it.value.id}" }.filterValues{it in accepted}
        currentCoroutineContext().ensureActive()
        // The gate prevents account switching during network IO; the DB additionally checks deletion and revision.
        return desktopLibrary.acceptSpotifyLink(account,id,title,snapshot.first,tracks,matches,before,explicit)
    }

    /** Never prompt from a background task. Limit to one link per tick and 25 fresh matches per link. */
    suspend fun autoRefresh(localId:String?=null):SpotifyLinkResult? = gate.withLock { withContext(Dispatchers.IO) {
        val account=store.userId ?: return@withContext null
        if(!store.connected || System.currentTimeMillis()<retryAfter) return@withContext null
        val now=System.currentTimeMillis()
        val link=desktopLibrary.spotifyLinks().firstOrNull { it.account==account && !it.deleted && (localId==null || it.localId==localId) && now-maxOf(it.checkedAt,lastAttempt[it.localId]?:0L)>=(if(it.spotifyId==likesId)2*60*60_000L else 15*60_000L) } ?: return@withContext null
        lastAttempt[link.localId]=now
        try { refreshLink(link.spotifyId,false,{emptyMap()},{}) }
        catch(e:CancellationException){throw e}
        catch(e:SpotifyError.RateLimited){retryAfter=now+e.retryAfterMs;null}
        catch(_:Exception){null}
    }}
    suspend fun playlists():List<SpotifyPlaylist> = gate.withLock {withContext(Dispatchers.IO){library.playlists(100)}}
    suspend fun importSelected(selected: SpotifyPlaylist?, likes:Boolean, recent:Boolean, top:Boolean, review:suspend (List<SpotifyReviewItem>)->Map<String,String>, progress:(String)->Unit):Imported=gate.withLock {withContext(Dispatchers.IO){
        check(store.connected){"Connect Spotify first"}
        val saved=if(likes)library.savedTracks(5000).take(5000) else emptyList()
        val plays=if(recent)SpotifyParse.recentlyPlayed(api.get("/me/player/recently-played",mapOf("limit" to "50")))else emptyList()
        val topTracks=if(top)SpotifyParse.topTracks(api.get("/me/top/tracks",mapOf("limit" to "50","time_range" to "medium_term")))else emptyList()
        val items=if(selected!=null)library.playlistItems(selected.id,100)else emptyList()
        val matcher=TrackMatcher { q -> catalog.music.search(q,SearchFilter.SONGS).items.filterIsInstance<SongItem>().map{it.song} }
        val all=(items+saved.map{it.track}+plays.map{it.track}+topTracks).distinctBy{it.uri}
        val accountId = requireNotNull(store.userId) { "Reconnect Spotify to identify this account" }
        val recordingsByUri = recordings.resolve(accountId, all, { track ->
            matcher.match(TrackToMatch(track.title, track.artist, track.album, track.durationMs, 0, track.isrc))
        }, review, progress)
        val accepted = catalog.rememberSongs(recordingsByUri.values.distinctBy { it.id }).toSet()
        val matched = recordingsByUri.mapValues { "ytm:${it.value.id}" }.filterValues { it in accepted }
        fun keys(tracks:List<SpotifyTrack>)=tracks.mapNotNull{matched[it.uri]}.distinct()
        val now=System.currentTimeMillis()
        // Explicit import only: never infer elapsed listening time or remove existing local likes.
        // Use a new local playlist, not a destructive mirror of a Spotify list with unresolved songs.
        val lists=buildList {
            if(selected!=null) add(DesktopPlaylist("prism:"+java.util.UUID.randomUUID(),selected.name,keys(items),now,now))
            if(top && keys(topTracks).isNotEmpty()) add(DesktopPlaylist("prism:"+java.util.UUID.randomUUID(),"Spotify top tracks",keys(topTracks),now,now))
        }
        Imported(lists,keys(saved.map{it.track}),keys(plays.sortedByDescending{it.playedAt}.map{it.track}),keys(topTracks),matched.size,all.size-matched.size)
    }}
}
