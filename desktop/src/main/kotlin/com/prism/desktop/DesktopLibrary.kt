package com.prism.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import com.prism.music.data.SmartRules
import com.prism.music.data.SmartQuery
import com.prism.music.data.SmartSort
import com.prism.music.data.PlaylistFolder
import com.prism.music.data.PlaylistFolders
import com.prism.music.data.ReplayBuckets
import com.prism.music.data.listeningHabits
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID

// These types and the public repository API are intentionally unchanged: DesktopBackup and
// existing UI continue using their original data semantics while persistence becomes transactional.
@Serializable internal data class DesktopPlaylist(val id: String, val title: String, val tracks: List<String>, val createdAt: Long, val updatedAt: Long, val smart: SmartRules? = null)
@Serializable internal data class DesktopPlay(val songId: String, val timestamp: Long, val playedMs: Long)

/** A normalized, versioned SQLite store for playlists and audible listening history.
 * Call from Dispatchers.IO. Connections are short lived; no JDBC object is held by Compose or the
 * playback callback. Legacy properties are read once, inside the schema creation transaction;
 * their original bytes are deliberately retained for recovery, not written by this repository.
 */
internal class DesktopLibrary(
    private val database: File,
    private val legacy: () -> Pair<String, String>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    constructor(store: DesktopStore) : this(store.libraryDatabaseFile(), {
        store.get("playlists", "[]") to store.get("portablePlays", "[]")
    })

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val playlistSerializer = ListSerializer(DesktopPlaylist.serializer())
    private val playSerializer = ListSerializer(DesktopPlay.serializer())
    private val playChanges = MutableStateFlow(0L)
    val listeningRevision = playChanges.asStateFlow()
    private val folderChanges = MutableStateFlow(0L)
    val folderRevision = folderChanges.asStateFlow()
    private val mirrorChanges = MutableStateFlow(0L)
    val mirrorRevision = mirrorChanges.asStateFlow()
    private val analysisChanges = MutableStateFlow(0L)
    val analysisRevision = analysisChanges.asStateFlow()

    @Synchronized
    private fun <T> transaction(block: (Connection) -> T): T {
        val parent = requireNotNull(database.absoluteFile.parentFile)
        check(parent.isDirectory || parent.mkdirs() || parent.isDirectory) { "Cannot create library directory" }
        DriverManager.getConnection("jdbc:sqlite:${database.absolutePath}").use { c ->
            c.createStatement().use { s ->
                s.execute("PRAGMA foreign_keys = ON")
                s.execute("PRAGMA busy_timeout = 5000")
            }
            c.autoCommit = false
            try {
                migrate(c)
                val result = block(c)
                c.commit()
                return result
            } catch (failure: Throwable) {
                try { c.rollback() } catch (rollback: Throwable) { failure.addSuppressed(rollback) }
                throw failure
            }
        }
    }

    private fun migrate(c: Connection) {
        val version = c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { r -> r.next(); r.getInt(1) } }
        check(version in 0..SCHEMA_VERSION) { "Unsupported Prism desktop library schema $version" }
        if (version == SCHEMA_VERSION) return
        if (version == 0) migrateLegacy(c)
        c.createStatement().use { s ->
            if (version < 2) {
                s.execute("CREATE TABLE folders (id TEXT PRIMARY KEY NOT NULL,name TEXT NOT NULL,created_at INTEGER NOT NULL)")
                s.execute("CREATE TABLE folder_entries (folder_id TEXT NOT NULL REFERENCES folders(id) ON DELETE CASCADE, ordinal INTEGER NOT NULL, playlist_id TEXT NOT NULL, PRIMARY KEY(folder_id,ordinal))")
            }
            if (version < 3) s.execute("CREATE TABLE spotify_matches (account TEXT NOT NULL, uri TEXT NOT NULL, recording TEXT NOT NULL, PRIMARY KEY(account,uri))")
            if (version < 4) {
                s.execute("ALTER TABLE folders ADD COLUMN parent_id TEXT")
                if (version != 0) s.execute("ALTER TABLE playlists ADD COLUMN smart TEXT")
                s.execute("CREATE TABLE song_tags (songId TEXT NOT NULL, tag TEXT NOT NULL COLLATE NOCASE, addedAt INTEGER NOT NULL, PRIMARY KEY(songId,tag))")
                s.execute("CREATE INDEX song_tags_name ON song_tags(tag)")
            }
            if (version < 5) {
                s.execute("CREATE TABLE IF NOT EXISTS spotify_links (account TEXT NOT NULL, spotify_id TEXT NOT NULL, local_id TEXT NOT NULL UNIQUE, title TEXT NOT NULL, snapshot TEXT NOT NULL, accepted_snapshot TEXT, tracks TEXT NOT NULL, unresolved INTEGER NOT NULL, checked_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(account,spotify_id))")
            }
            if(version < 6) s.execute("CREATE TABLE IF NOT EXISTS track_analysis (track TEXT PRIMARY KEY NOT NULL, identity TEXT NOT NULL, value TEXT NOT NULL)")
            s.execute("PRAGMA user_version = $SCHEMA_VERSION")
        }
    }

    private fun migrateLegacy(c: Connection) {
        val (oldPlaylists, oldPlays) = legacy()
        // Fail closed on malformed JSON. In particular, do not mark migration complete or turn
        // a parse error into an empty library. The entire operation can be retried after recovery.
        val playlists = json.decodeFromString(playlistSerializer, oldPlaylists)
        val plays = json.decodeFromString(playSerializer, oldPlays)
        c.createStatement().use { s ->
            s.executeUpdate("CREATE TABLE playlists (id TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, smart TEXT)")
            s.executeUpdate("CREATE INDEX playlist_updated_idx ON playlists(updated_at DESC)")
            s.executeUpdate("CREATE TABLE playlist_tracks (playlist_id TEXT NOT NULL REFERENCES playlists(id) ON DELETE CASCADE, ordinal INTEGER NOT NULL CHECK(ordinal >= 0), track TEXT NOT NULL, PRIMARY KEY(playlist_id, ordinal))")
            s.executeUpdate("CREATE TABLE listening_events (song_id TEXT NOT NULL, played_at INTEGER NOT NULL, played_ms INTEGER NOT NULL, PRIMARY KEY(song_id, played_at))")
            s.executeUpdate("CREATE INDEX listening_time_idx ON listening_events(played_at, song_id)")
        }
        playlists.forEach { mergePlaylist(c, it) }
        // Migration preserves existing records; normal new-event validation remains below.
        insertPlays(c, plays)

    }

    private fun readPlaylists(c: Connection): List<DesktopPlaylist> {
        val rows = linkedMapOf<String, DesktopPlaylist>()
        c.createStatement().use { s ->
            s.executeQuery("SELECT id,title,created_at,updated_at,smart FROM playlists ORDER BY updated_at DESC,rowid ASC").use { r ->
                while (r.next()) {
                    val id = r.getString(1)
                    rows[id] = DesktopPlaylist(id, r.getString(2), emptyList(), r.getLong(3), r.getLong(4), r.getString(5)?.let { json.decodeFromString<SmartRules>(it) })
                }
            }
        }
        val tracks = mutableMapOf<String, MutableList<String>>()
        c.createStatement().use { s ->
            s.executeQuery("SELECT playlist_id,track FROM playlist_tracks ORDER BY playlist_id,ordinal").use { r ->
                while (r.next()) tracks.getOrPut(r.getString(1)) { mutableListOf() }.add(r.getString(2))
            }
        }
        return rows.values.map { it.copy(tracks = tracks[it.id]?.toList().orEmpty()) }
    }

    private fun readPlaylist(c: Connection, id: String): DesktopPlaylist? {
        val record = c.prepareStatement("SELECT title,created_at,updated_at,smart FROM playlists WHERE id = ?").use { s ->
            s.setString(1, id)
            s.executeQuery().use { r ->
                if (r.next()) DesktopPlaylist(id, r.getString(1), emptyList(), r.getLong(2), r.getLong(3), r.getString(4)?.let { json.decodeFromString<SmartRules>(it) }) else null
            }
        } ?: return null
        val tracks = c.prepareStatement("SELECT track FROM playlist_tracks WHERE playlist_id = ? ORDER BY ordinal").use { s ->
            s.setString(1, id)
            s.executeQuery().use { r -> buildList { while (r.next()) add(r.getString(1)) } }
        }
        return record.copy(tracks = tracks)
    }

    private fun mergePlaylist(c: Connection, playlist: DesktopPlaylist) {
        // Existing winner is retained on equal timestamps, as in the original maxBy merge.
        val accepted = c.prepareStatement("""
            INSERT INTO playlists(id,title,created_at,updated_at,smart) VALUES(?,?,?,?,?)
            ON CONFLICT(id) DO UPDATE SET title=excluded.title,created_at=excluded.created_at,updated_at=excluded.updated_at,smart=excluded.smart
            WHERE excluded.updated_at > playlists.updated_at
        """.trimIndent()).use { s ->
            s.setString(1, playlist.id); s.setString(2, playlist.title)
            s.setLong(3, playlist.createdAt); s.setLong(4, playlist.updatedAt); s.setString(5, playlist.smart?.let { json.encodeToString(SmartRules.serializer(),it) })
            s.executeUpdate() != 0
        }
        if (!accepted) return
        c.prepareStatement("DELETE FROM playlist_tracks WHERE playlist_id = ?").use { s -> s.setString(1, playlist.id); s.executeUpdate() }
        c.prepareStatement("INSERT INTO playlist_tracks(playlist_id,ordinal,track) VALUES(?,?,?)").use { s ->
            playlist.tracks.forEachIndexed { i, track ->
                s.setString(1, playlist.id); s.setInt(2, i); s.setString(3, track); s.addBatch()
            }
            if (playlist.tracks.isNotEmpty()) s.executeBatch()
        }
    }

    private fun readFolders(c: Connection): List<PlaylistFolder> {
        val members = mutableMapOf<String, MutableList<String>>()
        c.createStatement().use { statement ->
            statement.executeQuery("SELECT folder_id, playlist_id FROM folder_entries ORDER BY folder_id, ordinal").use { r ->
                while (r.next()) members.getOrPut(r.getString(1)) { mutableListOf() }.add(r.getString(2))
            }
            return statement.executeQuery("SELECT id,name,created_at,parent_id FROM folders ORDER BY created_at,rowid").use { r ->
                buildList { while (r.next()) add(PlaylistFolder(r.getString(1), r.getString(2), members[r.getString(1)].orEmpty(), r.getLong(3), r.getString(4))) }
            }
        }
    }

    fun folders(): List<PlaylistFolder> = transaction(::readFolders)

    private fun writeFolder(c: Connection, folder: PlaylistFolder) {
        c.prepareStatement("INSERT INTO folders(id,name,created_at,parent_id) VALUES(?,?,?,?) ON CONFLICT(id) DO UPDATE SET name=excluded.name,parent_id=excluded.parent_id").use { s ->
            s.setString(1,folder.id); s.setString(2,folder.name); s.setLong(3,folder.createdAt); s.setString(4,folder.parentId); s.executeUpdate()
        }
        c.prepareStatement("DELETE FROM folder_entries WHERE folder_id=?").use { it.setString(1,folder.id); it.executeUpdate() }
        c.prepareStatement("INSERT INTO folder_entries(folder_id,ordinal,playlist_id) VALUES(?,?,?)").use { s ->
            folder.playlists.forEachIndexed { ordinal, key -> s.setString(1,folder.id); s.setInt(2,ordinal); s.setString(3,key); s.addBatch() }
            s.executeBatch()
        }
    }

    fun createFolder(name: String, parent: String? = null) = transaction { c ->
        require(parent == null || readFolders(c).any { it.id == parent })
        require(name.isNotBlank())
        writeFolder(c, PlaylistFolder("folder:" + UUID.randomUUID().toString().replace("-","").take(10), name.trim(), createdAt = now(), parentId = parent))
    } .also { folderChanges.update { it + 1 } }
    fun renameFolder(id: String, name: String) = transaction { c ->
        require(name.isNotBlank())
        c.prepareStatement("UPDATE folders SET name=? WHERE id=?").use { it.setString(1,name.trim()); it.setString(2,id); it.executeUpdate() }
    } .also { folderChanges.update { it + 1 } }
    fun moveFolder(id: String, parent: String?) = transaction { c ->
        val folders = readFolders(c)
        require(PlaylistFolders.canMove(folders,id,parent)) { "Cannot move folder into itself or its descendants" }
        writeFolder(c, folders.first { it.id == id }.copy(parentId = parent))
    } .also { folderChanges.update { it + 1 } }
    fun deleteFolder(id: String) = transaction { c ->
        val before = readFolders(c).associateBy { it.id }
        PlaylistFolders.remove(before.values.toList(), id).forEach { if (it != before[it.id]) writeFolder(c,it) }
        c.prepareStatement("DELETE FROM folders WHERE id=?").use { it.setString(1,id); it.executeUpdate() }
    } .also { folderChanges.update { it + 1 } }
    fun moveToFolder(playlist: String, id: String?) = transaction { c ->
        val before = readFolders(c)
        require(id == null || before.any { it.id == id })
        PlaylistFolders.move(before, playlist, id).forEachIndexed { i, folder -> if (before[i] != folder) writeFolder(c, folder) }
    } .also { folderChanges.update { it + 1 } }

    fun playlists(): List<DesktopPlaylist> = transaction(::readPlaylists)
    fun playlistBackup() = transaction { c -> readPlaylists(c) to readFolders(c) }
    fun merge(values: List<DesktopPlaylist>, folders: List<PlaylistFolder> = emptyList()): List<DesktopPlaylist> = transaction { c ->
        values.filterNot { linkedLocal(c,it.id) }.forEach { mergePlaylist(c, it) }
        if (folders.isNotEmpty()) {
            val existing = readFolders(c)
            val byId = existing.associateBy { it.id }
            for (folder in PlaylistFolders.merge(existing, folders)) {
                if (folder != byId[folder.id]) writeFolder(c, folder)
            }
        }
        readPlaylists(c)
    } .also { folderChanges.update { it + 1 } }
    fun create(title: String, tracks: List<String>): List<DesktopPlaylist> {
        require(title.isNotBlank())
        val timestamp = now()
        return merge(listOf(DesktopPlaylist("prism:${UUID.randomUUID()}", title.trim().take(200), tracks.distinct(), timestamp, timestamp)))
    }
    private fun changeTracks(id: String, change: (List<String>) -> List<String>): List<DesktopPlaylist> = transaction { c ->
        val old = readPlaylist(c, id)
        if (old != null && old.smart == null && !linkedLocal(c,id)) {
            val updated = change(old.tracks).distinct()
            if (updated != old.tracks) {
                check(old.updatedAt < Long.MAX_VALUE) { "Invalid playlist timestamp" }
                mergePlaylist(c, old.copy(tracks = updated, updatedAt = maxOf(now(), old.updatedAt + 1)))
            }
        }
        readPlaylists(c)
    }
    fun update(id: String, tracks: List<String>) = changeTracks(id) { tracks }
    // Resolve against the actual current transaction, not a potentially stale UI snapshot.
    fun addTrack(id: String, track: String) = changeTracks(id) { it + track }
    fun removeTrack(id: String, track: String) = changeTracks(id) { it.filterNot { t -> t == track } }
    fun remove(id: String): List<DesktopPlaylist> = transaction { c ->
        c.prepareStatement("UPDATE spotify_links SET deleted=1 WHERE local_id=?").use { it.setString(1,id);it.executeUpdate() }
        val plainId = id.removePrefix("VL")
        c.prepareStatement("DELETE FROM folder_entries WHERE playlist_id IN (?, ?)").use {
            it.setString(1, plainId)
            it.setString(2, "VL" + plainId)
            it.executeUpdate()
        }
        c.prepareStatement("DELETE FROM playlists WHERE id = ?").use { s -> s.setString(1, id); s.executeUpdate() }
        readPlaylists(c)
    } .also { folderChanges.update { it + 1 }; mirrorChanges.update { it + 1 } }

    fun plays(): List<DesktopPlay> = transaction { c ->
        c.createStatement().use { s ->
            s.executeQuery("SELECT song_id,played_at,played_ms FROM listening_events ORDER BY played_at,rowid").use { r ->
                buildList { while (r.next()) add(DesktopPlay(r.getString(1), r.getLong(2), r.getLong(3))) }
            }
        }
    }
    private fun insertPlays(c: Connection, values: List<DesktopPlay>) {
        if (values.isEmpty()) return
        c.prepareStatement("INSERT OR IGNORE INTO listening_events(song_id,played_at,played_ms) VALUES(?,?,?)").use { s ->
            values.forEach { e -> s.setString(1, e.songId); s.setLong(2, e.timestamp); s.setLong(3, e.playedMs); s.addBatch() }
            s.executeBatch()
        }
    }
    fun recordListening(key: String, startedAt: Long, elapsed: Long) {
        if (startedAt <= 0 || elapsed !in 1..86_400_000L) return
        val id = when {
            DesktopCatalog.isOnline(key) -> key.removePrefix("ytm:")
            File(key).isAbsolute -> key
            else -> return
        }
        transaction { c -> insertPlays(c, listOf(DesktopPlay(id, startedAt, elapsed))) }
        playChanges.update { it + 1 }
    }

    fun mergePlays(values: List<DesktopPlay>) {
        val valid = values.filter { DesktopCatalog.isVideoId(it.songId) && it.timestamp > 0 && it.playedMs in 1..86_400_000L }
        if (valid.isEmpty()) return
        transaction { c -> insertPlays(c, valid) }
        playChanges.update { it + 1 }
    }

    fun replay(buckets: List<ReplayBuckets.Bucket>, zone: ZoneId): ReplayListening = transaction { c ->
        val times = mutableListOf<Long>()
        val durations = mutableListOf<Long>()
        val totals = mutableMapOf<String, Long>()
        c.prepareStatement("SELECT song_id, played_at, played_ms FROM listening_events WHERE played_at >= ? AND played_at < ? ORDER BY played_at").use { s ->
            s.setLong(1, buckets.first().start)
            s.setLong(2, buckets.last().end)
            s.executeQuery().use { rows ->
                while (rows.next()) {
                    val song = rows.getString(1)
                    val duration = rows.getLong(3)
                    times += rows.getLong(2)
                    durations += duration
                    totals[song] = totals.getOrDefault(song, 0L) + duration
                }
            }
        }
        ReplayListening(ReplayBuckets.sum(buckets, times.toLongArray(), durations.toLongArray()),
            totals.toList().sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first }),
            listeningHabits(times.indices, zone, times::get, durations::get))
    }
    fun spotifyMatches(account: String, uris: List<String>): Map<String, SpotifyRecordingMatch> = transaction { c ->
        buildMap {
            for (batch in uris.chunked(500)) {
                val slots = batch.joinToString(",") { "?" }
                c.prepareStatement("SELECT uri,recording FROM spotify_matches WHERE account=? AND uri IN ($slots)").use { s ->
                    s.setString(1, account)
                    batch.forEachIndexed { index, uri -> s.setString(index + 2, uri) }
                    s.executeQuery().use { rows ->
                        while (rows.next()) put(rows.getString(1), json.decodeFromString(SpotifyRecordingMatch.serializer(), rows.getString(2)))
                    }
                }
            }
        }
    }

    fun saveSpotifyMatches(account: String, matches: Map<String, SpotifyRecordingMatch>) {
        if (matches.isEmpty()) return
        transaction { c ->
            c.prepareStatement("INSERT INTO spotify_matches(account,uri,recording) VALUES(?,?,?) ON CONFLICT(account,uri) DO UPDATE SET recording=excluded.recording").use { s ->
                for ((uri, match) in matches) {
                    s.setString(1, account)
                    s.setString(2, uri)
                    s.setString(3, json.encodeToString(SpotifyRecordingMatch.serializer(), match))
                    s.addBatch()
                }
                s.executeBatch()
            }
        }
    }
    private fun linkedLocal(c: Connection, id: String): Boolean = c.prepareStatement("SELECT 1 FROM spotify_links WHERE local_id=?").use { s ->
        s.setString(1,id);s.executeQuery().use { it.next() }
    }
    private val spotifyTrackSerializer = ListSerializer(com.prism.music.data.spotify.SpotifyTrack.serializer())
    private fun readLinks(c: Connection): List<SpotifyLinkedPlaylist> = c.createStatement().use { s ->
        s.executeQuery("SELECT account,spotify_id,local_id,title,snapshot,accepted_snapshot,tracks,unresolved,checked_at,deleted FROM spotify_links ORDER BY checked_at").use { rows ->
            buildList { while(rows.next()) add(SpotifyLinkedPlaylist(rows.getString(1),rows.getString(2),rows.getString(3),rows.getString(4),rows.getString(5),rows.getString(6),json.decodeFromString(spotifyTrackSerializer,rows.getString(7)),rows.getInt(8),rows.getLong(9),rows.getBoolean(10))) }
        }
    }
    fun spotifyLinks(): List<SpotifyLinkedPlaylist> = transaction(::readLinks)

    /** Publish a complete snapshot and its local playlist in a single transaction. A failed or unresolved
     * refresh never destroys the previously published tracks. A local removal during a read wins. */
    fun acceptSpotifyLink(account: String, spotifyId: String, title: String, snapshot: String,
                          tracks: List<com.prism.music.data.spotify.SpotifyTrack>, matches: Map<String,String>,
                          expected: SpotifyLinkedPlaylist?, explicit: Boolean): SpotifyLinkResult? = transaction { c ->
        require(account.isNotBlank() && spotifyId.isNotBlank() && snapshot.isNotBlank())
        val before=readLinks(c).firstOrNull { it.account==account && it.spotifyId==spotifyId }
        if(before!=expected || (before?.deleted==true && !explicit)) return@transaction null
        val id=before?.takeUnless { it.deleted }?.localId ?: "prism:${UUID.randomUUID()}"
        val old=readPlaylist(c,id)
        val time=now()
        val ordered=orderedSpotifyMatches(tracks,matches)
        val unresolved=tracks.count { matches[it.uri]?.let(DesktopCatalog::isOnline)!=true }
        val accepted=if(ordered!=null) snapshot else before?.takeUnless { it.deleted }?.acceptedSnapshot
        if(ordered!=null || old==null) {
            val newTracks=ordered ?: emptyList()
            if(old==null || old.title!=title || old.tracks!=newTracks) {
                mergePlaylist(c,DesktopPlaylist(id,title.ifBlank { "Spotify playlist" },newTracks,old?.createdAt?:time,maxOf(time,(old?.updatedAt?:0L)+1)))
            }
        }
        val result=SpotifyLinkedPlaylist(account,spotifyId,id,title,snapshot,accepted,tracks,unresolved,time)
        c.prepareStatement("INSERT INTO spotify_links(account,spotify_id,local_id,title,snapshot,accepted_snapshot,tracks,unresolved,checked_at,deleted) VALUES(?,?,?,?,?,?,?,?,?,0) ON CONFLICT(account,spotify_id) DO UPDATE SET local_id=excluded.local_id,title=excluded.title,snapshot=excluded.snapshot,accepted_snapshot=excluded.accepted_snapshot,tracks=excluded.tracks,unresolved=excluded.unresolved,checked_at=excluded.checked_at,deleted=0").use { s ->
            s.setString(1,account);s.setString(2,spotifyId);s.setString(3,id);s.setString(4,title);s.setString(5,snapshot);s.setString(6,accepted);s.setString(7,json.encodeToString(spotifyTrackSerializer,tracks));s.setInt(8,unresolved);s.setLong(9,time);s.executeUpdate()
        }
        SpotifyLinkResult(result,readPlaylists(c))
    }.also { if(it!=null) mirrorChanges.update { n -> n+1 } }

    fun trackAnalysis(key: String): DesktopTrackAnalysis? = transaction { c ->
        c.prepareStatement("SELECT identity,value FROM track_analysis WHERE track=?").use { s ->
            s.setString(1,key);s.executeQuery().use { row ->
                if(row.next() && row.getString(1)==analysisIdentity(key)) json.decodeFromString<DesktopTrackAnalysis>(row.getString(2)) else null
            }
        }
    }
    fun saveTrackAnalysis(key: String, identity: String, value: DesktopTrackAnalysis) = transaction { c ->
        require(identity==analysisIdentity(key)) { "Track changed during analysis" }
        c.prepareStatement("INSERT INTO track_analysis(track,identity,value) VALUES(?,?,?) ON CONFLICT(track) DO UPDATE SET identity=excluded.identity,value=excluded.value").use { s ->
            s.setString(1,key);s.setString(2,identity);s.setString(3,json.encodeToString(DesktopTrackAnalysis.serializer(),value));s.executeUpdate()
        }
    }.also { analysisChanges.update { it+1 } }

    fun saveSmart(id: String?, title: String, rules: SmartRules): List<DesktopPlaylist> = transaction { c ->
        require(title.isNotBlank())
        require(rules.limit?.let { it in 1..10000 } != false)
        val old = id?.let { readPlaylist(c,it) ?: error("Playlist missing") }
        require(old == null || old.smart != null)
        val time = now()
        mergePlaylist(c, DesktopPlaylist(old?.id ?: "prism:${UUID.randomUUID()}", title.trim().take(200),
            old?.tracks.orEmpty(), old?.createdAt ?: time, maxOf(time,(old?.updatedAt ?: 0L)+1),rules))
        readPlaylists(c)
    }

    fun tags(): List<DesktopTag> = transaction { c ->
        c.createStatement().use { s -> s.executeQuery("SELECT songId,tag,addedAt FROM song_tags ORDER BY addedAt DESC,tag").use { rows ->
            buildList { while(rows.next()) add(DesktopTag(rows.getString(1),rows.getString(2),rows.getLong(3))) }
        } }
    }
    fun addTag(key: String, typed: String) = transaction { c ->
        val typedName = cleanDesktopTag(typed) ?: error("Empty tag")
        val name = c.prepareStatement("SELECT tag FROM song_tags WHERE tag=? COLLATE NOCASE LIMIT 1").use { s ->
            s.setString(1,typedName);s.executeQuery().use { if(it.next()) it.getString(1) else typedName }
        }
        require(key.isNotBlank())
        c.prepareStatement("INSERT OR IGNORE INTO song_tags(songId,tag,addedAt) VALUES(?,?,?)").use { s ->
            s.setString(1,key); s.setString(2,name); s.setLong(3,now()); s.executeUpdate()
        }
    }
    fun removeTag(key: String, tag: String) = transaction { c ->
        c.prepareStatement("DELETE FROM song_tags WHERE songId=? AND tag=? COLLATE NOCASE").use { s -> s.setString(1,key); s.setString(2,tag); s.executeUpdate() }
    }
    fun renameTag(old: String, typed: String) = transaction { c ->
        val name=cleanDesktopTag(typed)?:error("Empty tag")
        val target=c.prepareStatement("SELECT tag FROM song_tags WHERE tag=? COLLATE NOCASE AND tag<>? COLLATE NOCASE LIMIT 1").use { s ->
            s.setString(1,name);s.setString(2,old);s.executeQuery().use{if(it.next())it.getString(1)else name}
        }
        val entries=c.prepareStatement("SELECT songId,addedAt FROM song_tags WHERE tag=? COLLATE NOCASE").use { s ->
            s.setString(1,old);s.executeQuery().use { rows -> buildList { while(rows.next())add(rows.getString(1) to rows.getLong(2)) } }
        }
        c.prepareStatement("DELETE FROM song_tags WHERE tag=? COLLATE NOCASE").use{it.setString(1,old);it.executeUpdate()}
        c.prepareStatement("INSERT INTO song_tags(songId,tag,addedAt) VALUES(?,?,?) ON CONFLICT(songId,tag) DO UPDATE SET addedAt=min(song_tags.addedAt,excluded.addedAt)").use { s ->
            entries.forEach{(key,time)->s.setString(1,key);s.setString(2,target);s.setLong(3,time);s.addBatch()};s.executeBatch()
        }
        readPlaylists(c).forEach { playlist ->
            val rules=playlist.smart?:return@forEach
            val next=rules.copy(rules=rules.rules.map { rule -> if(rule.field==com.prism.music.data.SmartField.TAG && rule.text?.equals(old,true)==true)rule.copy(text=target)else rule })
            if(next!=rules)mergePlaylist(c,playlist.copy(smart=next,updatedAt=maxOf(now(),playlist.updatedAt+1)))
        }
    }
    fun mergeTags(tags: List<DesktopTag>) = transaction { c ->
        c.prepareStatement("INSERT OR IGNORE INTO song_tags(songId,tag,addedAt) VALUES(?,?,?)").use { s ->
            tags.forEach { t -> val name=cleanDesktopTag(t.tag) ?: return@forEach; if (!DesktopCatalog.isOnline(t.key)) return@forEach
                s.setString(1,t.key);s.setString(2,name);s.setLong(3,t.at);s.addBatch() }
            s.executeBatch()
        }
    }

    /** Cache the result without moving the playlist's edit timestamp, as Android keepFound does. */
    fun keepSmartTracks(id: String, rules: SmartRules, tracks: List<String>) = transaction { c ->
        val playlist = readPlaylist(c,id) ?: return@transaction
        if (playlist.smart != rules || playlist.tracks == tracks) return@transaction
        c.prepareStatement("DELETE FROM playlist_tracks WHERE playlist_id=?").use { it.setString(1,id);it.executeUpdate() }
        c.prepareStatement("INSERT INTO playlist_tracks(playlist_id,ordinal,track) VALUES(?,?,?)").use { s ->
            tracks.forEachIndexed { i,key -> s.setString(1,id);s.setInt(2,i);s.setString(3,key);s.addBatch() };s.executeBatch()
        }
    }

    /** Adapt the existing Android SmartQuery to a transaction-local desktop catalogue snapshot. */
    fun smartTracks(rules: SmartRules, candidates: List<DesktopSmartSong>): List<String> = transaction { c ->
        require(desktopSupports(rules)) { "This playlist needs unavailable genre or added-date data" }
        c.createStatement().use { s ->
            s.execute("CREATE TEMP TABLE songs(id TEXT PRIMARY KEY,title TEXT,artistName TEXT,albumTitle TEXT,liked INTEGER,likedAt INTEGER,lastPlayed INTEGER)")
            s.execute("CREATE TEMP TABLE song_traits(songId TEXT PRIMARY KEY,bpm REAL,energy REAL,lufs REAL,camelot TEXT)")
            s.execute("CREATE TEMP TABLE smart_have(id TEXT PRIMARY KEY,down INTEGER,local INTEGER,genre TEXT)")
            s.execute("CREATE TEMP VIEW play_events AS SELECT CASE WHEN length(song_id)=11 AND song_id NOT GLOB '*[^A-Za-z0-9_-]*' THEN 'ytm:'||song_id ELSE song_id END AS songId, played_at AS timestamp FROM listening_events")
        }
        c.prepareStatement("INSERT INTO songs VALUES(?,?,?,?,?,0,0)").use { s ->
            candidates.distinctBy { it.key }.forEach { song -> s.setString(1,song.key);s.setString(2,song.title);s.setString(3,song.artist);s.setString(4,song.album);s.setBoolean(5,song.liked);s.addBatch() };s.executeBatch()
        }
        c.prepareStatement("INSERT INTO smart_have VALUES(?,?,?,NULL)").use { s ->
            candidates.distinctBy { it.key }.filter { it.downloaded || it.local }.forEach { song -> s.setString(1,song.key);s.setBoolean(2,song.downloaded);s.setBoolean(3,song.local);s.addBatch() };s.executeBatch()
        }
        val candidateKeys=candidates.map{it.key}.toHashSet()
        c.createStatement().use { statement -> statement.executeQuery("SELECT track,identity,value FROM track_analysis").use { rows ->
            c.prepareStatement("INSERT INTO song_traits VALUES(?,?,?,?,?)").use { insert ->
                while(rows.next()){
                    val key=rows.getString(1)
                    if(key !in candidateKeys || rows.getString(2)!=analysisIdentity(key))continue
                    val measured=json.decodeFromString<DesktopTrackAnalysis>(rows.getString(3))
                    insert.setString(1,key);insert.setObject(2,measured.tempo?.takeIf{it.steady}?.bpm)
                    insert.setObject(3,measured.energy);insert.setObject(4,measured.lufs);insert.setString(5,measured.key?.takeIf{it.sure}?.camelot);insert.addBatch()
                }
                insert.executeBatch()
            }
        }}
        val clock = now()
        val query = SmartQuery.songs(rules,clock)
        val result = c.prepareStatement(query.sql).use { s ->
            query.args.forEachIndexed { index, value -> s.setObject(index+1,value) }
            s.executeQuery().use { rows -> buildList { while(rows.next()) add(rows.getString("id")) } }
        }
        if(rules.sort == SmartSort.RANDOM) result.shuffled(kotlin.random.Random(clock/86_400_000L)).let { rules.limit?.let(it::take) ?: it } else result
    }
    private companion object { const val SCHEMA_VERSION = 6 }
}
