package com.prism.music.data

import com.prism.music.data.db.PrismDatabase
import com.prism.music.data.db.SongEntity
import com.prism.music.data.db.toEntity
import com.prism.music.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * "Measure now" (1.8.3): songs a smart playlist's Sound rules can't see yet, scanned one after another in the background
 * with the scan Normalize and DJ mode use. Songs not on the phone are fetched only on an unmetered network ([unmetered]).
 * [progress]: done of all, while it runs.
 */
class SmartMeasure(
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val measure: suspend (id: String, network: Boolean) -> Unit,
    private val unmetered: () -> Boolean,
) {
    val progress = kotlinx.coroutines.flow.MutableStateFlow<Pair<Int, Int>?>(null)
    private var job: kotlinx.coroutines.Job? = null

    /** Starts on [ids] unless it's already measuring; whether songs not on the phone will be fetched. */
    fun start(ids: List<String>): Boolean {
        val network = unmetered()
        if (job?.isActive == true || ids.isEmpty()) return network
        job = scope.launch(Dispatchers.IO) {
            progress.value = 0 to ids.size
            try {
                ids.forEachIndexed { i, id ->
                    runCatching { measure(id, network) }
                    progress.value = i + 1 to ids.size
                }
            } finally { progress.value = null }
        }
        return network
    }

    fun stop() { job?.cancel() }

    companion object {
        /** The most songs one tap measures (each is a whole song's scan). */
        const val AT_ONCE = 100
    }
}

/** What a smart playlist shows: its songs, and how many of the listener's songs its Sound rules can't see yet. */
data class SmartResult(val songs: List<Song>, val unmeasured: Int)

/**
 * Runs smart playlists' queries ([SmartQuery]) on the database. [downloaded] and [phoneFiles] are what the phone has
 * (not in the database); [genres] works out songs' genres from what's saved (no network).
 */
class SmartPlaylists(
    private val db: PrismDatabase,
    private val downloaded: () -> List<Song>,
    private val phoneFiles: () -> List<Song>,
    private val genres: suspend (List<Song>) -> Map<String, String>,
) {
    /** Downloads and files known to have a songs row. */
    private val hasRow: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** What the temporary table holds (set and read inside the writer's transaction); compared whole, not by hash. */
    @Volatile private var filled: Map<String, Have>? = null

    /** A song's row in the temporary table: downloaded, a file on the phone, its genre when a rule asks for it. */
    private data class Have(val down: Boolean = false, val local: Boolean = false, val genre: String? = null)

    suspend fun run(rules: SmartRules, now: Long = System.currentTimeMillis()): SmartResult = withContext(Dispatchers.IO) {
        val down = downloaded()
        val files = phoneFiles()
        // Downloads and files the database doesn't have a row for yet get one (only what's missing; songs rows are never
        // deleted, so ones seen once needn't be looked up again).
        (down + files).distinctBy { it.id }.filter { it.id !in hasRow }.chunked(500).forEach { part ->
            val have = db.songs().getAll(part.map { it.id }).map { it.id }.toHashSet()
            part.filter { it.id !in have }.takeIf { it.isNotEmpty() }?.let { db.songs().upsertAll(it.map { s -> s.toEntity() }) }
            part.forEach { hasRow += it.id }
        }
        // Genres come from what Prism saved of them (several lookups per song): worked out before the query, for the
        // listener's songs only, and only when a rule asks.
        val genreRules = rules.rules.filter { it.field == SmartField.GENRE }
        val genreOf: Map<String, String> = if (genreRules.isEmpty()) emptyMap() else {
            val known = rows(db.openHelper.readableDatabase, androidx.sqlite.db.SimpleSQLiteQuery(SmartQuery.KNOWN)).map { it.toSong() }
            val wanted = genreRules.mapNotNull { it.text?.trim()?.lowercase() }.toSet()
            genres((known + down + files).distinctBy { it.id }).mapValues { it.value.trim().lowercase() }.filterValues { it in wanted }
        }
        db.runInTransaction<SmartResult> {
            val sql = db.openHelper.writableDatabase
            sql.execSQL("CREATE TEMP TABLE IF NOT EXISTS ${SmartQuery.HAVE} (id TEXT PRIMARY KEY, down INTEGER NOT NULL DEFAULT 0, local INTEGER NOT NULL DEFAULT 0, genre TEXT)")
            // Each song's row worked out here. The table (on the one writer connection) is refilled only when they
            // changed or it lost its rows; in rows of 200 per statement (4 arguments each, under old SQLite's 999).
            val flags = HashMap<String, Have>()
            down.forEach { flags[it.id] = Have(down = true) }
            files.forEach { flags[it.id] = (flags[it.id] ?: Have()).copy(local = true) }
            genreOf.forEach { (id, g) -> flags[id] = (flags[id] ?: Have()).copy(genre = g) }
            val rowsNow = sql.query("SELECT COUNT(*) FROM ${SmartQuery.HAVE}").use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
            if (flags != filled || rowsNow != flags.size) {
                sql.execSQL("DELETE FROM ${SmartQuery.HAVE}")
                flags.entries.chunked(200).forEach { part ->
                    val args = ArrayList<Any?>(part.size * 4)
                    part.forEach { (id, h) -> args += id; args += if (h.down) 1 else 0; args += if (h.local) 1 else 0; args += h.genre }
                    sql.execSQL(
                        "INSERT INTO ${SmartQuery.HAVE} (id, down, local, genre) VALUES " + part.joinToString(",") { "(?,?,?,?)" },
                        args.toTypedArray(),
                    )
                }
                filled = HashMap(flags)
            }
            val q = SmartQuery.songs(rules, now)
            val found = rows(sql, androidx.sqlite.db.SimpleSQLiteQuery(q.sql, q.args.toTypedArray())).map { it.toSong() }
            // Random: the same order all day (a list that reshuffles itself each time it's opened would be no list).
            val songs = if (rules.sort != SmartSort.RANDOM) found
                else found.shuffled(kotlin.random.Random(now / 86_400_000L)).let { s -> rules.limit?.let { s.take(it) } ?: s }
            val unmeasured = SmartQuery.unmeasured(rules, now)?.let { u ->
                sql.query(androidx.sqlite.db.SimpleSQLiteQuery(u.sql, u.args.toTypedArray())).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            } ?: 0
            SmartResult(songs, unmeasured)
        }
    }

    /** Ids of up to [limit] songs the rules' Sound part can't see yet (for "Measure now"). */
    suspend fun unmeasuredIds(rules: SmartRules, limit: Int, now: Long = System.currentTimeMillis()): List<String> = withContext(Dispatchers.IO) {
        val q = SmartQuery.unmeasuredIds(rules, now, limit) ?: return@withContext emptyList()
        db.runInTransaction<List<String>> {
            val sql = db.openHelper.writableDatabase
            sql.execSQL("CREATE TEMP TABLE IF NOT EXISTS ${SmartQuery.HAVE} (id TEXT PRIMARY KEY, down INTEGER NOT NULL DEFAULT 0, local INTEGER NOT NULL DEFAULT 0, genre INTEGER NOT NULL DEFAULT 0)")
            sql.query(androidx.sqlite.db.SimpleSQLiteQuery(q.sql, q.args.toTypedArray())).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        }
    }

    private fun rows(sql: androidx.sqlite.db.SupportSQLiteDatabase, q: androidx.sqlite.db.SupportSQLiteQuery): List<SongEntity> =
        sql.query(q).use { c ->
            fun col(n: String) = c.getColumnIndexOrThrow(n)
            val id = col("id"); val title = col("title"); val artistName = col("artistName"); val artistId = col("artistId")
            val albumTitle = col("albumTitle"); val albumId = col("albumId"); val dur = col("durationSec"); val thumb = col("thumbnail")
            val video = col("isVideo"); val liked = col("liked"); val likedAt = col("likedAt"); val last = col("lastPlayed")
            val smart = col("smartDownload"); val primary = col("primaryArtist"); val json = col("artistsJson")
            buildList {
                while (c.moveToNext()) add(
                    SongEntity(
                        c.getString(id), c.getString(title), c.getString(artistName), c.getString(artistId), c.getString(albumTitle),
                        c.getString(albumId), c.getInt(dur), c.getString(thumb), c.getInt(video) != 0, c.getInt(liked) != 0, c.getLong(likedAt),
                        c.getLong(last), c.getInt(smart) != 0, c.getString(primary).orEmpty(), c.getString(json),
                    ),
                )
            }
        }
}
