package com.prism.desktop

import com.prism.music.connect.*

import com.prism.music.data.model.Song
import kotlin.test.*
import java.net.ServerSocket
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

class PriorityHandoffTest {
    private val song=Song("aaaaaaaaaaa","A")
    private val batch=PeerLibraryBatch(favorites=listOf(song,song),listens=listOf(PeerListen(song,1000,500)))
    private val snap=HandoffSnapshot(listOf(song),0,1000,true)
    private class Local(override val device:String):HandoffLocal {
        override val name=device
        val keys=ConcurrentHashMap<String,String>();@Volatile var code:String?=null
        @Volatile var current:HandoffSnapshot?=null;@Volatile var prepared=false;@Volatile var deny=false
        var beforeCommit:()->Unit={};var sync=false
        override fun secretFor(device:String)=keys[device]
        override fun savePairing(device:String,name:String,secret:String){keys[device]=secret}
        override fun forget(device:String){keys.remove(device)}
        override fun showCode(code:String?,from:String){if(code!=null)this.code=code}
        override fun snapshot()=current
        override fun takeOver(s:HandoffSnapshot,from:String)="Legacy disabled"
        override fun stepAside()=Unit
        override fun prepareTransfer(s:HandoffSnapshot,from:String):String?{if(deny)return "Denied";prepared=true;current=s.copy(playing=false);return null}
        override fun pauseTransfer(s:HandoffSnapshot):Long?{if(current!=s)return null;current=s.copy(playing=false);return s.positionMs+250}
        override fun commitTransfer(s:HandoffSnapshot,positionMs:Long,from:String):String?{check(prepared);beforeCommit();current=s.copy(positionMs=positionMs);prepared=false;return null}
        override fun cancelTransfer(s:HandoffSnapshot){prepared=false;current=null}
        override fun exchangeLibrary(batch:PeerLibraryBatch):PeerLibraryBatch?=batch.takeIf{sync}
    }
    private fun call(a:Local,b:Local,r:HandoffRequest,code:(String)->String?={b.code}):HandoffResult {
        ServerSocket(0,4,InetAddress.getLoopbackAddress()).use{server->
            val t=thread(isDaemon=true){server.accept().use{socket->HLink(socket).use{HandoffPeer(b).serve(it)}}}
            try{return HLink(Socket(InetAddress.getLoopbackAddress(),server.localPort)).use{HandoffPeer(a).request(it,r,HandoffExpect(device=b.device),code)}}finally{t.join(5000);check(!t.isAlive)}
        }
    }
    @Test fun preparePauseCommitAndRevocation(){val a=Local("phone");val b=Local("pc");a.current=snap
        assertTrue(call(a,b,HandoffRequest.Pair) is HandoffResult.Done)
        b.deny=true;assertTrue(call(a,b,HandoffRequest.SafeMove) is HandoffResult.Failed);assertEquals(snap,a.current)
        b.deny=false;b.beforeCommit={check(a.current?.playing==false)}
        assertTrue(call(a,b,HandoffRequest.SafeMove) is HandoffResult.Done);assertEquals(1250L,b.current?.positionMs);assertEquals(true,b.current?.playing)
        a.beforeCommit={check(b.current?.playing==false)}
        assertTrue(call(a,b,HandoffRequest.SafePull) is HandoffResult.Done);assertEquals(true,a.current?.playing);assertEquals(false,b.current?.playing)
        b.forget(a.device);assertEquals(HandoffResult.Unpaired,call(a,b,HandoffRequest.Now){null})
    }
    @Test fun libraryRequiresApprovalAndValidation(){val a=Local("phone");val b=Local("pc");assertTrue(call(a,b,HandoffRequest.Pair) is HandoffResult.Done)
        assertTrue(call(a,b,HandoffRequest.SyncLibrary(batch)) is HandoffResult.Failed);b.sync=true
        val got=call(a,b,HandoffRequest.SyncLibrary(batch)) as HandoffResult.Library;assertEquals(1,got.batch.favorites.size)
        assertNull(batch.copy(favorites=listOf(Song("local:1","Private"))).validated());assertNull(batch.copy(version=2).validated())
        assertNull(snap.copy(left=1).safe());assertNull(snap.copy(songs=listOf(Song("local:1","Private"))).safe())
    }
}
