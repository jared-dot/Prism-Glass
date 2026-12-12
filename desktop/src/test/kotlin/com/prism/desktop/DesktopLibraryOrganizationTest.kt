package com.prism.desktop

import com.prism.music.data.*
import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import kotlin.test.*

class DesktopLibraryOrganizationTest {
    private fun fixture(block:(File)->Unit) {
        val dir=Files.createTempDirectory("prism-organize-").toFile()
        try { block(File(dir,"library.sqlite3")) } finally { dir.deleteRecursively() }
    }
    @Test fun nestedFoldersSurviveReopenAndRejectCycles()=fixture { db ->
        val repo=DesktopLibrary(db,{"[]" to "[]"})
        val playlist=repo.create("Weekend",listOf("ytm:abcdefghijk")).single()
        repo.createFolder("Root");val root=repo.folders().single().id
        repo.createFolder("Child",root);val child=repo.folders().single{it.parentId==root}.id
        repo.createFolder("Grandchild",child);val grand=repo.folders().single{it.parentId==child}.id
        repo.moveToFolder(playlist.id,grand)
        assertFails { repo.moveFolder(root,grand) }
        val reopened=DesktopLibrary(db,{error("must not repeat legacy migration")})
        assertEquals("Root / Child / Grandchild",PlaylistFolders.path(reopened.folders(),grand))
        reopened.deleteFolder(child)
        assertEquals(root,reopened.folders().single{it.id==grand}.parentId)
        assertEquals(listOf(playlist.id),reopened.folders().single{it.id==grand}.playlists)
        assertEquals(listOf(playlist),reopened.playlists())
    }
    @Test fun smartRulesUseRealHistoryAndTagsAndKeepDefinition()=fixture { db ->
        val repo=DesktopLibrary(db,{"[]" to "[]"},{100000L})
        val a="ytm:abcdefghijk";val b="ytm:mnopqrstuvw";val c="ytm:01234567890"
        repo.addTag(a,"  Gym   mix ");repo.addTag(a,"gym mix");repo.addTag(b,"GYM MIX")
        assertEquals(2,repo.tags().size);assertTrue(repo.tags().all{it.tag=="Gym mix"})
        repo.mergePlays(listOf(DesktopPlay(a.removePrefix("ytm:"),90000L,1000),DesktopPlay(a.removePrefix("ytm:"),91000L,2000)))
        val songs=listOf(DesktopSmartSong(a,"One","Artist","Album",true,false,false),DesktopSmartSong(b,"Two","Artist",null,false,true,false),DesktopSmartSong(c,"Three",null,null,false,false,false))
        val rules=SmartRules(listOf(SmartRule(SmartField.TAG,text="gym mix"),SmartRule(SmartField.PLAYS,min=2.0)))
        assertEquals(listOf(a),repo.smartTracks(rules,songs))
        assertEquals(listOf(b),repo.smartTracks(SmartRules(listOf(SmartRule(SmartField.DOWNLOADED))),songs))
        val p=repo.saveSmart(null,"Gym",rules).single()
        repo.keepSmartTracks(p.id,rules,listOf(a))
        assertEquals(listOf(a),repo.addTrack(p.id,b).single().tracks)
        val saved=DesktopLibrary(db,{error("already migrated")}).playlists().single()
        assertEquals(rules,saved.smart);assertEquals(p.updatedAt,saved.updatedAt)
        assertTrue(repo.smartTracks(SmartRules(listOf(SmartRule(SmartField.BPM,min=120.0))),songs).isEmpty())
    }
    @Test fun schemaThreeUpgradePreservesData()=fixture { db ->
        val repo=DesktopLibrary(db,{"[]" to "[]"})
        val original=repo.create("Original",listOf("ytm:abcdefghijk")).single()
        repo.createFolder("Old folder")
        DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}").use { c -> c.createStatement().use { s ->
            s.execute("DROP TABLE track_analysis");s.execute("DROP TABLE spotify_links");s.execute("DROP TABLE song_tags");s.execute("ALTER TABLE playlists DROP COLUMN smart");s.execute("ALTER TABLE folders DROP COLUMN parent_id");s.execute("PRAGMA user_version=3")
        } }
        val migrated=DesktopLibrary(db,{error("not a legacy migration")})
        assertEquals(original,migrated.playlists().single());assertNull(migrated.folders().single().parentId)
        assertTrue(migrated.tags().isEmpty())
    }
    @Test fun schemaFourUpgradeAndMeasuredSoundRules()=fixture { db ->
        val repo=DesktopLibrary(db,{"[]" to "[]"})
        val a="ytm:abcdefghijk";val b="ytm:mnopqrstuvw"
        val original=repo.create("Keep",listOf(a)).single()
        repo.addTag(a,"Gym");repo.addTag(b,"Training")
        val rules=SmartRules(listOf(SmartRule(SmartField.TAG,text="Gym")))
        val saved=repo.saveSmart(null,"Smart",rules).single{it.smart!=null}
        DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}").use { c -> c.createStatement().use { s ->
            s.execute("DROP TABLE track_analysis");s.execute("DROP TABLE spotify_links");s.execute("PRAGMA user_version=4")
        } }
        val migrated=DesktopLibrary(db,{error("not a legacy migration")})
        assertEquals(original,migrated.playlists().single{it.id==original.id})
        migrated.renameTag("Gym","Training")
        assertEquals(setOf(a,b),migrated.tags().filter{it.tag=="Training"}.map{it.key}.toSet())
        assertEquals("Training",migrated.playlists().single{it.id==saved.id}.smart!!.rules.single().text)
        val tempo=com.prism.music.playback.Tempo(120.0,8.0,0,180000,0,179500)
        val scan=DesktopTrackAnalysis(180000,tempo.encode(),null,-12f,-1f,0.5,null,"Artist")
        migrated.saveTrackAnalysis(a,analysisIdentity(a),scan)
        assertEquals(scan,migrated.trackAnalysis(a))
        val songs=listOf(DesktopSmartSong(a,"A",null,null,false,false,false),DesktopSmartSong(b,"B",null,null,false,false,false))
        assertEquals(listOf(a),migrated.smartTracks(SmartRules(listOf(SmartRule(SmartField.BPM,min=119.0,max=121.0))),songs))
        assertEquals(listOf(a),migrated.smartTracks(SmartRules(listOf(SmartRule(SmartField.LOUDNESS,max=-10.0))),songs))
    }
    @Test fun portableBackupKeepsFolderRulesAndOnlineTagsOnly()=fixture { db ->
        val source=DesktopStore(File(db.parentFile,"source"));val target=DesktopStore(File(db.parentFile,"target"))
        try {
            val library=DesktopLibrary(source);val catalog=DesktopCatalog(source)
            val song=com.prism.music.data.model.Song("abcdefghijk","Example")
            val key=catalog.rememberSongs(listOf(song)).single()
            val rule=SmartRules(listOf(SmartRule(SmartField.TAG,text="Gym")))
            val playlist=library.saveSmart(null,"Gym",rule).single();library.keepSmartTracks(playlist.id,rule,listOf(key))
            library.createFolder("Parent");val parent=library.folders().single().id;library.createFolder("Child",parent)
            library.moveToFolder(playlist.id,library.folders().single { it.parentId==parent }.id)
            library.addTag(key,"Gym");library.addTag(File(db.parentFile,"private.mp3").absolutePath,"Private")
            val zip=File(db.parentFile,"portable.zip");DesktopBackup(source,catalog,library).export(zip,emptySet(),emptyList(),emptyMap(),emptyMap())
            val restored=DesktopLibrary(target);val importer=DesktopBackup(target,DesktopCatalog(target),restored)
            repeat(2){ importer.importBackup(zip) }
            assertEquals(library.playlistBackup(),restored.playlistBackup())
            assertEquals(listOf(key),restored.tags().map{it.key});assertEquals(listOf("Gym"),restored.tags().map{it.tag})
        } finally { source.close();target.close() }
    }
    @Test fun replayGroupsAggregateAndSkipUnknownMetadata() {
        val rows=replayGroups(listOf("a" to 30L,"b" to 50L,"c" to 100L,"d" to 10L)) { key ->
            when(key){"a","b"->ReplayGroupKey("artist:1","Artist");"d"->ReplayGroupKey("artist:2","Artist");else->null}
        }
        assertEquals(listOf(80L,10L),rows.map{it.milliseconds});assertEquals(listOf("a","b"),rows.first().keys)
    }
}
