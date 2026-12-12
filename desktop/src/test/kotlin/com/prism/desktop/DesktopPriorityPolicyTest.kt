package com.prism.desktop
import com.prism.desktop.platform.JdkLinkAgreement
import com.prism.music.connect.*
import com.prism.music.data.canvas.*
import kotlin.test.*
class DesktopPriorityPolicyTest {
    @Test fun callbackStateAndDuplicateRejection(){assertEquals("abc",GoogleCallback.code("state=nonce&code=abc","nonce"));assertNull(GoogleCallback.code("state=wrong&code=abc","nonce"));assertNull(GoogleCallback.code("state=nonce&code=a&code=b","nonce"));assertNull(GoogleCallback.code("state=nonce&error=access_denied&code=a","nonce"))}
    @Test fun standardX25519MatchesLegacyAndSealingRejectsReplay(){val a=X25519.newPrivateKey();val b=JdkLinkAgreement.newPrivateKey();assertContentEquals(X25519.publicKey(a),JdkLinkAgreement.publicKey(a));val shared=assertNotNull(X25519.shared(a,JdkLinkAgreement.publicKey(b)));assertContentEquals(shared,JdkLinkAgreement.shared(b,X25519.publicKey(a)));assertNull(JdkLinkAgreement.shared(a,ByteArray(32)));val (x,y)=LinkKeys.sessionKeys(shared,ByteArray(32),"test");val send=SealedChannel(x,y);val receive=SealedChannel(y,x);val sealed=send.seal(byteArrayOf(1,2,3));assertContentEquals(byteArrayOf(1,2,3),receive.open(sealed));assertNull(receive.open(sealed));assertNull(receive.open(send.seal(byteArrayOf(4)).also{it[0]=(it[0].toInt() xor 1).toByte()}))}
    @Test fun originalCanvasRejectsStillAndChoosesMotion(){val still=List(40){Grid(IntArray(Grid.W*Grid.H){100})};assertTrue(FrameJudge.judge(still,2000,80000,null,null) is FrameJudge.Verdict.Still);val moving=List(40){i->Grid(IntArray(Grid.W*Grid.H){j->80+((j+i*18)%100)})};val v=FrameJudge.judge(moving,2000,80000,null,null);assertTrue(v is FrameJudge.Verdict.Loop);assertTrue(v.endMs-v.startMs in 1..8000)}
}
