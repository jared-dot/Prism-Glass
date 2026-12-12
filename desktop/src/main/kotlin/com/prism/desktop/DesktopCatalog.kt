package com.prism.desktop

import com.prism.desktop.platform.CatalogSettings
import com.prism.music.data.MoodsCache
import com.prism.music.data.innertube.InnerTube
import com.prism.music.data.innertube.YouTubeMusic
import com.prism.music.data.model.Song
import com.prism.music.data.stream.NewPipeDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Anonymous catalogue and public audio streams. No account tokens are collected or persisted. */
internal class DesktopCatalog(private val store: DesktopStore) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder().cache(okhttp3.Cache(java.io.File(store.cacheDirectory(),"http"),32L*1024*1024)).connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS).build()
    @Volatile private var visitor = ""
    private val tube=InnerTube(http, { CatalogSettings(visitorData = visitor) }, { visitor = it })
    val music = YouTubeMusic(tube).apply {
        moodsCache = MoodsCache(store.cacheDirectory())
    }
    private val songs = LinkedHashMap<String, Song>().apply {
        runCatching { json.decodeFromString(ListSerializer(Song.serializer()), store.get("onlineSongs", "[]")) }.getOrDefault(emptyList()).forEach { put(it.id, it) }
    }
    val canvas by lazy { DesktopOnlineCanvas(this, java.io.File(store.cacheDirectory(),"canvas-metadata")) }
    private val streamLock = Any()
    private val extractor by lazy {
        val locale = Locale.getDefault()
        NewPipe.init(NewPipeDownloader(http), Localization(locale.language.ifBlank { "en" }, locale.country.ifBlank { "US" }), ContentCountry(locale.country.ifBlank { "US" }))
        true
    }
    @Synchronized fun rememberSongs(values: List<Song>): List<String> {
        val accepted = values.filter { isVideoId(it.id) && !it.isUpload && !it.isLocal && !it.isRss }
        var changed=false
        accepted.forEach { if (songs[it.id] != it) { songs[it.id] = it;changed=true } }
        if(changed) store.set("onlineSongs", json.encodeToString(ListSerializer(Song.serializer()), songs.values.toList()))
        return accepted.map { "ytm:${it.id}" }
    }
    @Synchronized fun rememberPeerSongs(values:List<Song>):List<String> = rememberSongs(values.map{songs[it.id] ?: it})
    @Synchronized fun song(key: String?): Song? = key?.takeIf(::isOnline)?.let { songs[it.removePrefix("ytm:")] }
    // Only public catalogue metadata may enter local library or the public stream resolver.
    suspend fun publicAccountSong(id:String):Song? {
        if(!isVideoId(id))return null
        val result=music.next(id,queue=false).songs.firstOrNull{it.id==id} ?: return null
        if(!com.prism.music.data.canvas.ClipGate.isSong(result) || publicVideoDetails(id)==null)return null
        // The normal public resolver performs the final playable-source check. No OAuth token is provided.
        return result
    }
    suspend fun canvasCandidates(song:Song):List<String> {
        val first=if(song.isVideo)song.id else music.findMusicVideo(song)
        return (listOfNotNull(first)+music.otherMusicVideos(song,setOfNotNull(first)){com.prism.music.data.canvas.ClipGate.titleSays(song.title,it)}).distinct().filter(::isVideoId).take(3)
    }
    suspend fun publicVideoDetails(id:String):JsonObject? {
        require(isVideoId(id));val response=tube.post("player",buildJsonObject{put("videoId",id)})
        val d=response["videoDetails"] as? JsonObject ?: return null
        fun field(k:String)=(d[k] as? JsonPrimitive)?.contentOrNull
        val status=(response["playabilityStatus"] as? JsonObject)?.get("status") as? JsonPrimitive
        if(status?.contentOrNull!="OK"||field("isPrivate")=="true"||field("isLiveContent")=="true"||field("isLive")=="true")return null
        return d
    }
    fun publicVideoSource(id:String):String?=synchronized(streamLock){
        require(isVideoId(id));check(extractor)
        val info=StreamInfo.getInfo(ServiceList.YouTube,"https://www.youtube.com/watch?v=$id")
        if(info.ageLimit>0)return@synchronized null
        val video=(info.videoOnlyStreams+info.videoStreams).filter{it.isUrl&&it.deliveryMethod==DeliveryMethod.PROGRESSIVE_HTTP}
            .mapNotNull{v->val h=Regex("([0-9]+)p").find(v.resolution.orEmpty())?.groupValues?.get(1)?.toIntOrNull();if(h!=null&&h in 144..480)h to v.content else null}.maxByOrNull{it.first}?.second ?: return@synchronized null
        val u=java.net.URI(video);video.takeIf{u.scheme=="https"&&u.userInfo==null&&u.host?.lowercase()?.let{it=="googlevideo.com"||it.endsWith(".googlevideo.com")}==true}
    }
    fun title(key: String): String = song(key)?.title ?: if (isOnline(key)) "YouTube Music track" else java.io.File(key).nameWithoutExtension
    private fun downloadedFile(key:String):java.io.File {
        require(isOnline(key))
        return java.io.File(store.downloadDirectory(), key.removePrefix("ytm:")+".m4a")
    }
    fun downloaded():List<String> = store.downloadDirectory().listFiles()?.mapNotNull { f ->
        f.name.removeSuffix(".m4a").takeIf { f.isFile && f.extension=="m4a" && f.length()>0 && isVideoId(it) }?.let { "ytm:$it" }
    }.orEmpty()
    fun removeDownload(key:String) { if(isOnline(key)) java.nio.file.Files.deleteIfExists(downloadedFile(key).toPath()) }
    fun downloadBytes(keys:List<String>):Long = keys.distinct().filter(::isOnline).sumOf { downloadedFile(it).length() }
    fun resolve(key: String): String {
        val cached=downloadedFile(key)
        return if(cached.isFile && cached.length()>0) cached.toURI().toASCIIString() else remote(key, false)
    }
    private fun remote(key:String, progressiveOnly:Boolean):String {
        val id = key.removePrefix("ytm:")
        require(isVideoId(id)) { "Invalid online track ID" }
        require(song(key)?.isUpload != true) { "Account uploads need a supported sign-in" }
        return synchronized(streamLock) {
            check(extractor)
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$id")
            // FFmpeg handles supported public progressive audio codecs; offline M4A downloads retain AAC selection.
            val audio = info.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && (!progressiveOnly || it.format?.mimeType?.let { mime -> mime == "audio/mp4" || mime == "audio/m4a" } == true) }
                .maxByOrNull { it.averageBitrate }
            val url = audio?.content ?: info.hlsUrl?.takeIf { !progressiveOnly && it.isNotBlank() }
                ?: error("No supported public audio stream is available")
            require(url.startsWith("https://")) { "Insecure audio source rejected" }
            url
        }
    }
    /** Explicit download for an accessible, unprotected progressive source. No account/DRM bypass. */
    suspend fun download(key:String) = withContext(Dispatchers.IO) {
        val target=downloadedFile(key)
        if(target.isFile && target.length()>0) return@withContext
        val url=remote(key,true)
        val partial=java.io.File.createTempFile(target.nameWithoutExtension,".partial",target.parentFile)
        try {
            http.newBuilder().callTimeout(15, TimeUnit.MINUTES).build().newCall(Request.Builder().url(url).build()).execute().use { response ->
                require(response.isSuccessful) { "Download unavailable" }
                val media=response.body.contentType()?.toString()?.substringBefore(';').orEmpty()
                require(media in setOf("audio/mp4","audio/m4a","application/octet-stream","video/mp4")) { "Unsupported audio response" }
                val expected=response.body.contentLength();val max=512L*1024*1024
                require(expected<=max) { "Audio file too large" }
                response.body.byteStream().use { input -> partial.outputStream().use { out ->
                    val buffer=ByteArray(65536);var total=0L
                    while(true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val count=input.read(buffer);if(count<0)break
                        total+=count;require(total<=max);out.write(buffer,0,count)
                    }
                    require(total>0 && (expected<0 || expected==total)) { "Incomplete audio download" }
                } }
            }
            java.nio.file.Files.move(partial.toPath(),target.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { partial.delete() }
        Unit
    }
    fun artwork(url: String?): ByteArray? {
        if (url.isNullOrBlank() || !url.startsWith("https://")) return null
        val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return null
        if (!(host == "yt3.ggpht.com" || host.endsWith(".googleusercontent.com") || host.endsWith(".ytimg.com") || host.endsWith(".ggpht.com"))) return null
        return runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val bytes = r.body.byteStream().readNBytes(4 * 1024 * 1024 + 1)
                bytes.takeIf { it.size <= 4 * 1024 * 1024 }
            }
        }.getOrNull()
    }
    val translator by lazy { com.prism.music.data.lyrics.LyricsTranslator(http, java.io.File(store.cacheDirectory(), "translations")) }
    var translateLyrics: Boolean
        get() = store.flag("translateLyrics", false)
        set(value) = store.set("translateLyrics", value.toString())

    private val lyricEngine by lazy { DesktopLyricsEngine(store,this,http,music) }
    suspend fun lyrics(key:String,source:com.prism.music.data.prefs.LyricsSource?=null,force:Boolean=false)=lyricEngine.load(key,source,force)
    suspend fun chooseLyrics(key:String,source:com.prism.music.data.prefs.LyricsSource?)=lyricEngine.choose(key,source)
    suspend fun saveLyrics(key:String,text:String)=lyricEngine.save(key,text)
    suspend fun deleteUserLyrics(key:String)=lyricEngine.deleteUser(key)
    suspend fun searchLyricsAs(key:String,title:String,artist:String)=lyricEngine.setSearch(key,title,artist)
    companion object {
        fun isVideoId(id: String) = id.matches(Regex("[A-Za-z0-9_-]{11}"))
        fun isOnline(key: String) = key.startsWith("ytm:") && isVideoId(key.removePrefix("ytm:"))
    }
}
