package com.prism.desktop

import com.prism.music.data.PlaylistFolder
import com.prism.music.data.ReplayBuckets

import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.ListSerializer

class DesktopLibraryDatabaseTest {
    private val json = Json { encodeDefaults = true }
    private fun fixture(block: (File) -> Unit) {
        val root = Files.createTempDirectory("prism-library-test").toFile()
        try { block(File(root, "library.sqlite3")) } finally { root.deleteRecursively() }
    }
    private fun playlist(id: String, timestamp: Long, tracks: List<String>) = DesktopPlaylist(id, "Title $id", tracks, 1L, timestamp)
    private fun legacy(playlists: List<DesktopPlaylist>, plays: List<DesktopPlay>) =
        json.encodeToString(ListSerializer(DesktopPlaylist.serializer()), playlists) to
            json.encodeToString(ListSerializer(DesktopPlay.serializer()), plays)

    @Test fun migrationKeepsOrderAndLocalPathsAndDoesNotResurrectDeletedRows() = fixture { db ->
        val p = playlist("p", 2L, listOf("ytm:abcdefghijk", "C:\\Music\\song.mp3", "ytm:abcdefghijk"))
        val e = DesktopPlay("abcdefghijk", 100L, 3500L)
        var migrations = 0
        val repo = DesktopLibrary(db, { migrations++; legacy(listOf(p), listOf(e)) })
        assertEquals(listOf(p), repo.playlists())
        assertEquals(listOf(e), repo.plays())
        assertEquals(emptyList(), repo.remove(p.id))
        val reopened = DesktopLibrary(db, { migrations++; legacy(listOf(p), listOf(e)) })
        assertEquals(emptyList(), reopened.playlists())
        assertEquals(listOf(e), reopened.plays())
        assertEquals(1, migrations)
        DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}").use { c ->
            c.createStatement().use { s -> s.executeQuery("SELECT count(*) FROM playlist_tracks").use { r -> r.next(); assertEquals(0, r.getInt(1)) } }
        }
    }

    @Test fun transactionMergeAndTrackEditsUseCurrentData() = fixture { db ->
        val repo = DesktopLibrary(db, { "[]" to "[]" }, now = { 30L })
        val original = playlist("p", 12L, listOf("a", "b"))
        assertEquals(listOf(original), repo.merge(listOf(original)))
        assertEquals(listOf(original), repo.merge(listOf(playlist("p", 12L, listOf("ignored")), playlist("p", 11L, listOf("older")))))
        assertEquals(listOf("a", "b", "c"), repo.addTrack("p", "c").single().tracks)
        assertEquals(listOf("a", "b", "c", "d"), repo.addTrack("p", "d").single().tracks)
        assertEquals(listOf("a", "c", "d"), repo.removeTrack("p", "b").single().tracks)
        assertEquals(listOf("a", "c", "d"), repo.addTrack("p", "a").single().tracks)
        assertTrue(repo.playlists().single().updatedAt > 30L)
        val inserted = DesktopPlay("abcdefghijk", 100L, 500L)
        repo.mergePlays(listOf(inserted, inserted.copy(playedMs = 900L), DesktopPlay("invalid", 0L, -1L)))
        assertEquals(listOf(inserted), repo.plays())
    }

    @Test fun malformedLegacyDoesNotMarkMigrationComplete() = fixture { db ->
        assertFails { DesktopLibrary(db, { "invalid JSON" to "[]" }).playlists() }
        val p = playlist("p", 1L, listOf("song"))
        assertEquals(listOf(p), DesktopLibrary(db, { legacy(listOf(p), emptyList()) }).playlists())
    }

    @Test fun folderUpgradeAndRepeatedImportKeepLocalNamesAndPlacements() = fixture { db ->
        val repo = DesktopLibrary(db, { "[]" to "[]" })
        val playlist = playlist("PLfirst", 12L, listOf("a"))
        repo.merge(listOf(playlist))
        DriverManager.getConnection("jdbc:sqlite:${db.absolutePath}").use { c ->
            c.createStatement().use { s ->
                s.execute("DROP TABLE folder_entries")
                s.execute("DROP TABLE spotify_matches")
                s.execute("DROP TABLE folders")
                s.execute("DROP TABLE song_tags")
                s.execute("ALTER TABLE playlists DROP COLUMN smart")
                s.execute("PRAGMA user_version=1")
            }
        }
        val reopened = DesktopLibrary(db, { error("Schema 1 must not replay legacy data") })
        assertEquals(listOf(playlist), reopened.playlists())
        reopened.createFolder("Local")
        val local = reopened.folders().single()
        reopened.moveToFolder("VLPLfirst", local.id)
        val imported = listOf(
            local.copy(name = "Remote", playlists = listOf("PLsecond", "VLPLsecond")),
            PlaylistFolder("other", "Other", listOf("PLfirst", "PLthird"), 1)
        )
        repeat(2) { reopened.merge(emptyList(), imported) }
        assertEquals(local.copy(playlists = listOf("VLPLfirst", "PLsecond")), reopened.folders().single { it.id == local.id })
        assertEquals(listOf("PLthird"), reopened.folders().single { it.id == "other" }.playlists)
        reopened.remove("PLfirst")
        assertEquals(listOf("PLsecond"), reopened.folders().single { it.id == local.id }.playlists)
    }

    @Test fun portableBackupRestoresFoldersIntoAnotherProfile() = fixture { db ->
        val source = DesktopStore(File(db.parentFile, "source"))
        val target = DesktopStore(File(db.parentFile, "target"))
        try {
            val original = DesktopLibrary(source)
            val list = original.create("Weekend", emptyList()).single()
            original.createFolder("Saved")
            original.moveToFolder(list.id, original.folders().single().id)
            original.recordListening(File(db.parentFile, "private-track.mp3").absolutePath, 100, 300)
            assertEquals(300L, original.plays().single().playedMs)
            val archive = File(db.parentFile, "portable.zip")
            DesktopBackup(source, DesktopCatalog(source), original)
                .export(archive, emptySet(), emptyList(), emptyMap(), emptyMap())
            java.util.zip.ZipFile(archive).use { zip ->
                val history = zip.getInputStream(zip.getEntry("bring/history.json")).bufferedReader().use { it.readText() }
                assertTrue("private-track" !in history)
            }
            val restored = DesktopLibrary(target)
            val backup = DesktopBackup(target, DesktopCatalog(target), restored)
            repeat(2) { backup.importBackup(archive) }
            assertEquals(original.playlistBackup(), restored.playlistBackup())
        } finally {
            source.close()
            target.close()
        }
    }

    @Test fun replayUsesCalendarBoundariesAndIgnoresRepeatedHistoryImports() = fixture { db ->
        val library = DesktopLibrary(db, { "[]" to "[]" })
        val zone = java.time.ZoneId.of("America/Toronto")
        val now = java.time.Instant.parse("2026-11-02T18:00:00Z").toEpochMilli()
        val days = ReplayBuckets.lastDays(2, now, zone)
        assertEquals(25L * 3_600_000L, days.first().end - days.first().start)
        val first = "abcdefghijk"
        val second = "mnopqrstuvw"
        val events = listOf(
            DesktopPlay(first, days.first().start - 1, 20),
            DesktopPlay(first, days.first().start, 30),
            DesktopPlay(second, days.last().start - 1, 40),
            DesktopPlay(first, days.last().start, 50),
            DesktopPlay(second, days.last().end, 60)
        )
        repeat(2) { library.mergePlays(events) }
        val report = library.replay(days, zone)
        assertEquals(listOf(70L, 50L), report.durations)
        assertEquals(listOf(first to 80L, second to 40L), report.songs)
        assertEquals(2, report.habits.longestStreak)
        assertEquals(70L, report.habits.biggestDayMs)
    }
}
