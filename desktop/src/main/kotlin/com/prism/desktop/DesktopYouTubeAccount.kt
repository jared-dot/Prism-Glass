package com.prism.desktop

import com.prism.desktop.platform.DpapiProperties
import com.prism.music.data.spotify.Pkce
import com.prism.music.data.spotify.SpotifyOAuth
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.awt.Desktop
import java.net.URI
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import java.io.File

/** Public YouTube Data API only. Google OAuth tokens are never sent to InnerTube, NewPipe or FFmpeg. */
internal class DesktopYouTubeAccount(file:File) {
    data class Profile(val id:String,val title:String,val likes:String?,val uploads:String?)
    data class Playlist(val id:String,val title:String)
    data class Entry(val id:String,val title:String)
    private data class Session(val client:String,val secret:String,val access:String,val refresh:String,val expires:Long)
    private class Vault(file:File):DpapiProperties(file){
        fun read():Session?=synchronized(lock){val client=data.getProperty("client") ?: return@synchronized null;Session(client,data.getProperty("secret", ""),data.getProperty("access",""),data.getProperty("refresh",""),data.getProperty("expires","0").toLongOrNull()?:0L)}
        fun save(s:Session)=edit{clear();setProperty("client",s.client);setProperty("secret",s.secret);setProperty("access",s.access);setProperty("refresh",s.refresh);setProperty("expires",s.expires.toString())}
        fun wipe()=edit{clear()}
    }
    private val vault=Vault(file);private val gate=Mutex()
    private val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).callTimeout(25,TimeUnit.SECONDS).build()
    private val json=Json{ignoreUnknownKeys=true}
    private fun JsonObject.string(key:String)= (get(key) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.obj(key:String)=get(key) as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.items()=(get("items") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private class HttpFailure(val status:Int):Exception("YouTube authorization/API HTTP $status")
    private fun execute(req:Request):JsonObject=http.newCall(req).execute().use{r->
        if(!r.isSuccessful)throw HttpFailure(r.code)
        val stream=r.body.byteStream();val bytes=stream.readNBytes(2*1024*1024+1);require(bytes.size<=2*1024*1024){"Response too large"};json.parseToJsonElement(bytes.decodeToString()).jsonObject
    }
    private fun token(client:String,secret:String,fields:Map<String,String>,old:Session?=null):Session{
        val body=FormBody.Builder().add("client_id",client).apply{if(secret.isNotBlank())add("client_secret",secret);fields.forEach{(k,v)->add(k,v)}}.build()
        val o=execute(Request.Builder().url("https://oauth2.googleapis.com/token").post(body).build())
        require(o.string("token_type")?.equals("Bearer",true)==true)
        val access=requireNotNull(o.string("access_token")).also{require(it.length in 1..8192)}
        val refresh=(o.string("refresh_token")?:old?.refresh).orEmpty();require(refresh.length in 1..8192){"No offline access granted"}
        val life=o.string("expires_in")?.toLongOrNull()?.coerceIn(1,86400) ?: 3600L
        return Session(client,secret,access,refresh,System.currentTimeMillis()+life*1000)
    }
    private fun refreshed(s:Session):Session=token(s.client,s.secret,mapOf("grant_type" to "refresh_token","refresh_token" to s.refresh),s)
    private fun api(s:Session,path:String,vararg params:Pair<String,String>):JsonObject {
        require(path in setOf("channels","playlists","playlistItems"))
        val url="https://www.googleapis.com/youtube/v3/$path".toHttpUrl().newBuilder().apply{params.forEach{(k,v)->addQueryParameter(k,v)}}.build()
        return execute(Request.Builder().url(url).header("Authorization","Bearer ${s.access}").build())
    }
    private fun profile(s:Session):Profile {
        val o=api(s,"channels","part" to "id,snippet,contentDetails","mine" to "true","maxResults" to "1").items().firstOrNull() ?: error("No YouTube channel on this account")
        val related=o.obj("contentDetails").obj("relatedPlaylists")
        return Profile(requireNotNull(o.string("id")),o.obj("snippet").string("title").orEmpty(),related.string("likes"),related.string("uploads"))
    }
    private fun <T> authorized(block:(Session)->T):T {
        var s=vault.read() ?: error("Not connected")
        if(s.expires<System.currentTimeMillis()+60_000){s=refreshed(s);vault.save(s)}
        return try{block(s)}catch(e:HttpFailure){if(e.status!=401)throw e;s=refreshed(s);vault.save(s);block(s)}
    }
    suspend fun restore():Profile?=gate.withLock{withContext(Dispatchers.IO){if(vault.read()==null)null else authorized(::profile)}}
    suspend fun connect(client:String,secret:String):Profile=gate.withLock{withContext(Dispatchers.IO){
        require(client.matches(Regex("[A-Za-z0-9._-]{8,256}\\.apps\\.googleusercontent\\.com"))) {"Use a Google OAuth Desktop app client ID"};require(secret.length<=512)
        val verifier=Pkce.verifier();val state=Pkce.state();val answer=CompletableDeferred<String>();val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),4)
        val redirect="http://127.0.0.1:${server.address.port}/callback"
        try {
            server.createContext("/callback"){exchange->try{
                val code=if(exchange.requestMethod=="GET"&&exchange.requestURI.path=="/callback")runCatching{GoogleCallback.code(exchange.requestURI.rawQuery,state)}.getOrNull()else null
                val bytes=(if(code!=null)"Return to Prism Glass." else "Invalid or declined callback. Return to Prism Glass and cancel if needed.").toByteArray()
                exchange.responseHeaders.set("Cache-Control","no-store");exchange.responseHeaders.set("Content-Type","text/plain; charset=utf-8")
                exchange.sendResponseHeaders(if(code!=null)200 else 400,bytes.size.toLong());exchange.responseBody.use{it.write(bytes)};if(code!=null)answer.complete(code)
            }finally{exchange.close()}}
            server.start()
            val url="https://accounts.google.com/o/oauth2/v2/auth?"+SpotifyOAuth.query("client_id" to client,"redirect_uri" to redirect,"response_type" to "code","scope" to "https://www.googleapis.com/auth/youtube.readonly","state" to state,"code_challenge" to Pkce.challenge(verifier),"code_challenge_method" to "S256","access_type" to "offline","prompt" to "consent select_account")
            Desktop.getDesktop().browse(URI(url));val code=withTimeout(180_000){answer.await()}
            val s=token(client,secret,mapOf("code" to code,"redirect_uri" to redirect,"code_verifier" to verifier,"grant_type" to "authorization_code"))
            val p=profile(s);vault.save(s);p // only replace the previous account after validation
        }finally{server.stop(0)}
    }}
    private fun <T> pages(s:Session,path:String,params:List<Pair<String,String>>,read:(JsonObject)->T?):List<T> {
        val out=ArrayList<T>();val visited=hashSetOf<String>();var next:String?=null
        repeat(100){
            val p=api(s,path,*(params+listOfNotNull(next?.let{"pageToken" to it})).toTypedArray());out+=p.items().mapNotNull(read)
            next=p.string("nextPageToken");if(next==null)return out
            require(visited.add(next!!)){"Repeated continuation"}
        };error("Library exceeds bounded page limit; not a complete result")
    }
    suspend fun playlists():List<Playlist> = gate.withLock{withContext(Dispatchers.IO){authorized{s->pages(s,"playlists",listOf("part" to "id,snippet","mine" to "true","maxResults" to "50")){o->o.string("id")?.let{Playlist(it,o.obj("snippet").string("title").orEmpty())}}}}}
    suspend fun entries(id:String):List<Entry> = gate.withLock{withContext(Dispatchers.IO){require(id.matches(Regex("[A-Za-z0-9_-]{2,128}")));authorized{s->pages(s,"playlistItems",listOf("part" to "snippet,contentDetails","playlistId" to id,"maxResults" to "50")){o->o.obj("contentDetails").string("videoId")?.takeIf{DesktopCatalog.isVideoId(it)}?.let{Entry(it,o.obj("snippet").string("title").orEmpty())}}}}}
    suspend fun disconnect(revoke:Boolean):Boolean=gate.withLock{withContext(Dispatchers.IO){
        val old=vault.read();var revoked=!revoke||old==null
        try{if(revoke&&old!=null)http.newCall(Request.Builder().url("https://oauth2.googleapis.com/revoke").post(FormBody.Builder().add("token",old.refresh).build()).build()).execute().use{revoked=it.isSuccessful}}catch(_:Exception){}finally{vault.wipe()};revoked
    }}
}
