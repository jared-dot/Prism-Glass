package com.prism.desktop

import com.prism.music.data.spotify.SpotifyTrack
import com.prism.music.data.spotify.SpotifyParse
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class DesktopSpotifyMirrorTest {
    private val a=SpotifyTrack("spotify:track:a","A",listOf("Artist"))
    private val b=SpotifyTrack("spotify:track:b","B",listOf("Artist"))
    private val matches=mapOf(a.uri to "ytm:abcdefghijk",b.uri to "ytm:mnopqrstuvw")
    @Test fun snapshotCommitPreservesOrderAccountAndDeletion() {
        val dir=Files.createTempDirectory("prism-mirror").toFile()
        try {
            val file=File(dir,"db.sqlite3")
            val repo=DesktopLibrary(file,{"[]" to "[]"})
            val first=assertNotNull(repo.acceptSpotifyLink("account1","p","Original","s1",listOf(a,b,a),matches,null,true)).link
            assertEquals(listOf(matches[a.uri],matches[b.uri],matches[a.uri]),repo.playlists().single().tracks)
            val pending=assertNotNull(repo.acceptSpotifyLink("account1","p","Changed","s2",listOf(b,a),mapOf(a.uri to matches.getValue(a.uri)),first,false)).link
            assertEquals("s1",pending.acceptedSnapshot);assertEquals(1,pending.unresolved)
            assertEquals(first.localId,pending.localId);assertEquals(3,repo.playlists().single().tracks.size)
            val applied=assertNotNull(repo.acceptSpotifyLink("account1","p","Changed","s2",listOf(b,a),matches,pending,false)).link
            assertEquals(first.localId,applied.localId);assertEquals("s2",applied.acceptedSnapshot)
            assertEquals(listOf(matches[b.uri],matches[a.uri]),repo.playlists().single().tracks)
            val other=assertNotNull(repo.acceptSpotifyLink("account2","p","Other","s1",listOf(a),matches,null,true)).link
            assertNotEquals(other.localId,first.localId)
            repo.remove(first.localId)
            assertNull(repo.acceptSpotifyLink("account1","p","Changed","s3",listOf(a),matches,applied,false))
            val reopened=DesktopLibrary(file,{error("Legacy migration repeated")})
            val deleted=reopened.spotifyLinks().single{it.account=="account1"};assertTrue(deleted.deleted)
            assertNull(reopened.acceptSpotifyLink("account1","p","Changed","s3",listOf(a),matches,deleted,false))
            assertEquals(other.localId,reopened.playlists().single().id)
        } finally {dir.deleteRecursively()}
    }
    @Test fun strictPagesRejectMissingMetadataAndMalformedRecords() {
        assertEquals(0,SpotifyParse.completePlaylistPage("""{"items":[],"total":0,"next":null}""").total)
        assertFails{SpotifyParse.completePlaylistPage("""{"items":[],"next":null}""")}
        assertFails{SpotifyParse.completePlaylistPage("""{"items":[],"total":1}""")}
        assertFails{SpotifyParse.completePlaylistPage("""{"items":[{"track":{}}],"total":1,"next":null}""")}
    }
}
