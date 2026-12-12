package com.prism.desktop

import com.prism.desktop.platform.DpapiProperties
import com.prism.music.connect.*
import com.prism.music.connect.PeerLibraryBatch.Companion.portable
import com.prism.music.data.model.Song
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.io.File

/** Windows initiates the authenticated connection in either playback direction. No listener is opened. */
internal class DesktopPeerLink(private val store: DesktopStore, private val catalog: DesktopCatalog, private val player: DesktopPlayerConnection, private val library: DesktopLibrary) : HandoffLocal {
    private class Vault(file: File): DpapiProperties(file) {
        fun get(key:String):String?=synchronized(lock){data.getProperty(key)}
        fun save(vararg pairs:Pair<String,String>)=edit { pairs.forEach{setProperty(it.first,it.second)} }
        fun remove(vararg keys:String)=edit { keys.forEach{this.remove(it)} }
    }
    private val vault=Vault(store.linkCredentialFile())
    override val device=vault.get("me") ?: UUID.randomUUID().toString().also{vault.save("me" to it)}
    override val name=(System.getenv("COMPUTERNAME") ?: "Windows").take(48)+" (PC)"
    override fun secretFor(device:String)=vault.get("key:$device")
    override fun savePairing(device:String,name:String,secret:String){require(device.length in 1..100 && LinkKeys.unhex(secret)?.size==32);vault.save("key:$device" to secret,"name:$device" to name.take(60))}
    override fun forget(device:String){vault.remove("key:$device","name:$device","endpoint:$device","selected")}
    override fun showCode(code:String?,from:String)=Unit
    override fun takesPairing()=false
    private val peer=HandoffPeer(this,agreement=com.prism.desktop.platform.JdkLinkAgreement)
    private val gate=Mutex()
    val selected get()=vault.get("selected")?.takeIf{secretFor(it)!=null}
    val selectedName get()=selected?.let{vault.get("name:$it")}
    val endpoint get()=selected?.let{vault.get("endpoint:$it")}.orEmpty()
    fun unpair(){selected?.let(::forget)}
    suspend fun request(address:String,command:HandoffRequest,ask:(String)->String?={null}):HandoffResult=gate.withLock { withContext(Dispatchers.IO) {
        try {
            val split=address.trim().split(':'); require(split.size==2)
            val host=split[0];require(host.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}")))
            val octets=host.split('.').map{it.toInt().also{n->require(n in 0..255)}}
            val ip=InetAddress.getByAddress(octets.map{it.toByte()}.toByteArray()); require(ip.isSiteLocalAddress)
            val port=split[1].toInt();require(port in 1..65535)
            val id=if(command==HandoffRequest.Pair)null else selected ?: error("Pair first")
            if(id!=null)require(address.trim()==endpoint){"Pair this address first"}
            Socket().use { socket -> socket.connect(InetSocketAddress(ip,port),5000)
                HLink(socket).use { link ->
                    val result=peer.request(link,command,HandoffExpect(device=id),ask)
                    if(command==HandoffRequest.Pair && result is HandoffResult.Done && result.peer!=null){
                        val p=result.peer;vault.save("selected" to p.device,"endpoint:${p.device}" to address.trim())
                    };result
                }
            }
        } catch(e:CancellationException){throw e}catch(_:Exception){HandoffResult.Failed("Could not complete authenticated request. Check endpoint and pairing; if transferring, check both devices before resuming.")}
    }}
    override fun snapshot():HandoffSnapshot? {
        val s=player.state.value
        if(s.index !in s.queue.indices || s.rate!=1.0 || s.pitch!=0 || !player.peerPortableModes(s.queue))return null
        val songs=s.queue.map{catalog.song(it)?.portable() ?: return null}
        return HandoffSnapshot(songs,s.index,(s.position*1000).toLong(),player.peerWantsPlayback(),repeat=if(player.peerRepeatAll())2 else 0).safe()
    }
    override fun takeOver(s:HandoffSnapshot,from:String)="Use acknowledged transfer"
    override fun stepAside(){player.requestPlaying(false)}
    private data class Preparation(val old:DesktopPlayerConnection.State,val repeat:Boolean,val keys:List<String>,val index:Int,var token:Long)
    private var pending:Preparation?=null
    private fun await(p:Preparation):Boolean {
        val end=System.nanoTime()+12_000_000_000L
        while(System.nanoTime()<end && player.peerQueueMatches(p.token,p.keys,p.index)){
            val s=player.state.value;if(s.ready)return true;if(s.error!=null)return false;Thread.sleep(80)
        };return false
    }
    override fun prepareTransfer(s:HandoffSnapshot,from:String):String? {
        if(s.shuffle || s.repeat==1)return "PC cannot preserve this shuffle or repeat-one mode yet"
        if(player.peerWantsPlayback())return "Pause PC before transferring"
        val old=player.state.value;val repeat=player.peerRepeatAll();val keys=catalog.rememberPeerSongs(s.songs)
        if(keys.size!=s.songs.size)return "Unsupported queue"
        val token=player.preparePeerQueue(keys,s.index,s.positionMs/1000.0,s.repeat==2) ?: return "PC busy"
        val p=Preparation(old,repeat,keys,s.index,token);pending=p
        if(!await(p)){cancelTransfer(s);return "PC could not prepare the track"};return null
    }
    override fun commitTransfer(s:HandoffSnapshot,positionMs:Long,from:String):String? {
        val p=pending ?: return "No prepared queue"
        p.token=player.seekPeerQueue(p.token,p.keys,p.index,positionMs/1000.0) ?: return "Queue changed"
        if(!await(p))return "PC could not prepare final position"
        val before=player.state.value.position
        if(!player.commitPeerQueue(p.token,p.keys,p.index,s.playing))return "PC could not commit"
        if(s.playing){
            val deadline=System.nanoTime()+8_000_000_000L;var started=false
            while(System.nanoTime()<deadline && player.peerPlaybackMatches(p.token,p.keys,p.index)){
                val state=player.state.value;if(state.error!=null)break
                if(state.playing&&state.ready&&state.position>before+.015){started=true;break};Thread.sleep(60)
            }
            if(!started){player.abortPeerPlayback(p.token,p.keys,p.index);return "PC did not confirm audio progress; source remains paused"}
        }
        store.set("repeat",player.peerRepeatAll().toString());pending=null;return null
    }
    override fun cancelTransfer(s:HandoffSnapshot){pending?.let{player.cancelPeerQueue(it.token,it.old,it.repeat)};pending=null}
    override fun pauseTransfer(s:HandoffSnapshot):Long?=player.pausePeerQueue(s.songs.map{"ytm:${it.id}"},s.index,s.playing)
    fun batch(favorites:Set<String>):PeerLibraryBatch=PeerLibraryBatch(favorites=favorites.asSequence().mapNotNull{catalog.song(it)?.portable()}.take(PeerLibraryBatch.MAX_FAVORITES).toList(),listens=library.plays().asSequence().sortedByDescending{it.timestamp}.mapNotNull{e->catalog.song("ytm:${e.songId.removePrefix("ytm:")}")?.portable()?.let{PeerListen(it,e.timestamp,e.playedMs)}}.take(PeerLibraryBatch.MAX_LISTENS).toList())
    fun merge(batch:PeerLibraryBatch):Set<String> {
        val b=requireNotNull(batch.validated());catalog.rememberPeerSongs(b.favorites+b.listens.map{it.song});library.mergePlays(b.listens.map{DesktopPlay(it.song.id,it.timestamp,it.playedMs)});return b.favorites.mapTo(linkedSetOf()){ "ytm:${it.id}" }
    }
}
