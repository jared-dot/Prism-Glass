package com.prism.music.data

import kotlinx.serialization.Serializable

/** Whether a smart playlist's songs meet all of its rules or any one of them. */
@Serializable
enum class SmartMatch { ALL, ANY }

/**
 * What a rule looks at (1.8.3). Sound: what the song scans measured ([com.prism.music.data.db.SongTraitsEntity]);
 * Library: what's yours; Your listening: Prism's own plays.
 */
@Serializable
enum class SmartField(val sound: Boolean = false) {
    /** BPM from [SmartRule.min] to [SmartRule.max] (either open). */
    BPM(sound = true),
    /** The key, as its Camelot code ([SmartRule.text], "8A"). */
    KEY(sound = true),
    /** Keys that mix well with [SmartRule.text]: the same, one step round the wheel, or its relative major/minor. */
    GOES_WITH(sound = true),
    /** Energy 0..1 ([com.prism.music.playback.Energy]). */
    ENERGY(sound = true),
    /** Loudness in LUFS. */
    LOUDNESS(sound = true),
    LIKED, DOWNLOADED,
    /** A music file on the phone. */
    ON_PHONE,
    /** Has the tag [SmartRule.text]. */
    TAG,
    /** In the genre [SmartRule.text], as Prism has it without asking anyone (the genres it has saved). */
    GENRE,
    /** [SmartRule.text] in the song's artists. */
    ARTIST,
    /** [SmartRule.text] in the album's name. */
    ALBUM,
    /** Played at least [SmartRule.min] / at most [SmartRule.max] times (Prism's own plays). */
    PLAYS,
    /** Last played within [SmartRule.min] days; [SmartRule.not]: played, but not in them. */
    LAST_PLAYED,
    /** In the library (liked, or first played) within [SmartRule.min] days; [SmartRule.not]: before them. */
    ADDED,
    NEVER_PLAYED,
}

/** One rule; [not] turns it round ("isn't", "not liked"). */
@Serializable
data class SmartRule(
    val field: SmartField,
    val not: Boolean = false,
    val min: Double? = null,
    val max: Double? = null,
    val text: String? = null,
)

@Serializable
enum class SmartSort { MOST_PLAYED, RECENTLY_ADDED, RECENTLY_PLAYED, LEAST_RECENTLY_PLAYED, BPM, ENERGY, TITLE, RANDOM }

/** A smart playlist's rules, sort and length ([limit] null: all of them). */
@Serializable
data class SmartRules(
    val rules: List<SmartRule> = emptyList(),
    val match: SmartMatch = SmartMatch.ALL,
    val sort: SmartSort = SmartSort.MOST_PLAYED,
    val limit: Int? = 50,
) {
    val usesSound get() = rules.any { it.field.sound }
}

/** A query and its arguments. */
data class SmartSql(val sql: String, val args: List<Any?>)

/**
 * Smart playlists' songs (1.8.3): the rules made into one SQL query over the songs Prism knows as the listener's
 * (liked, played, tagged, downloaded or a file on the phone), their measurements, tags and plays. What isn't in the
 * database (downloads, the phone's files, genres) goes into a temporary table first, in the same transaction.
 */
object SmartQuery {
    const val HAVE = "smart_have"
    private const val DAY = 86_400_000L

    /** The plays of each song: how many, the last, the first. */
    private const val PLAYS = "(SELECT songId, COUNT(*) AS n, MAX(timestamp) AS last, MIN(timestamp) AS first FROM play_events GROUP BY songId)"

    /** The FROM and the songs that count as the listener's, shared by the songs and the not-measured count. */
    private const val FROM = """FROM songs s
        LEFT JOIN song_traits tr ON tr.songId = s.id
        LEFT JOIN $PLAYS p ON p.songId = s.id
        LEFT JOIN $HAVE h ON h.id = s.id
        WHERE (s.liked = 1 OR s.lastPlayed > 0 OR p.n > 0 OR h.id IS NOT NULL OR EXISTS (SELECT 1 FROM song_tags t0 WHERE t0.songId = s.id))"""

    /** Camelot neighbours that mix well: "8A" → 8A, 7A, 9A, 8B. */
    fun goesWith(camelot: String): List<String> {
        val m = Regex("^(\\d{1,2})([AB])$").find(camelot.trim().uppercase()) ?: return emptyList()
        val n = m.groupValues[1].toInt().takeIf { it in 1..12 } ?: return emptyList()
        val l = m.groupValues[2]
        fun wrap(x: Int) = ((x - 1 + 12) % 12) + 1
        return listOf("$n$l", "${wrap(n - 1)}$l", "${wrap(n + 1)}$l", "$n${if (l == "A") "B" else "A"}")
    }

    /** One rule as SQL (null: it can't hold, e.g. an empty tag), its arguments added to [args]. */
    private fun rule(r: SmartRule, now: Long, args: MutableList<Any?>): String {
        fun range(col: String): String {
            val parts = mutableListOf("$col IS NOT NULL")
            r.min?.let { parts += "$col >= ?"; args += it }
            r.max?.let { parts += "$col <= ?"; args += it }
            return parts.joinToString(" AND ")
        }
        fun like(text: String?) = "%" + text.orEmpty().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        val sql = when (r.field) {
            SmartField.BPM -> range("tr.bpm")
            SmartField.ENERGY -> range("tr.energy")
            SmartField.LOUDNESS -> range("tr.lufs")
            SmartField.KEY -> { args += r.text.orEmpty().trim().uppercase(); "tr.camelot = ?" }
            SmartField.GOES_WITH -> {
                val keys = goesWith(r.text.orEmpty())
                if (keys.isEmpty()) "0" else { args.addAll(keys); "tr.camelot IN (${keys.joinToString(",") { "?" }})" }
            }
            SmartField.LIKED -> "s.liked = 1"
            // A song with no row in the flags table has NULLs there: COALESCE, or "isn't" (NOT NULL) would drop it.
            SmartField.DOWNLOADED -> "COALESCE(h.down, 0) = 1"
            // What the phone's files are now (a file's songs row outlives the file).
            SmartField.ON_PHONE -> "COALESCE(h.local, 0) = 1"
            SmartField.TAG -> { args += r.text.orEmpty().trim(); "EXISTS (SELECT 1 FROM song_tags t WHERE t.songId = s.id AND t.tag = ? COLLATE NOCASE)" }
            // Each song's own genre (when it's one a rule asks for), so each Genre rule tests its own.
            SmartField.GENRE -> { args += r.text.orEmpty().trim().lowercase(); "COALESCE(h.genre, '') = ?" }
            SmartField.ARTIST -> { args += like(r.text); "COALESCE(s.artistName, '') LIKE ? ESCAPE '\\'" }
            SmartField.ALBUM -> { args += like(r.text); "COALESCE(s.albumTitle, '') LIKE ? ESCAPE '\\'" }
            SmartField.PLAYS -> {
                val parts = mutableListOf<String>()
                r.min?.let { parts += "COALESCE(p.n, 0) >= ?"; args += it.toLong() }
                r.max?.let { parts += "COALESCE(p.n, 0) <= ?"; args += it.toLong() }
                parts.joinToString(" AND ").ifEmpty { "1" }
            }
            SmartField.LAST_PLAYED -> {
                args += now - ((r.min ?: 30.0) * DAY).toLong()
                // Turned round: played, but not lately (a song never played isn't "played before").
                return if (r.not) "(p.last IS NOT NULL AND p.last < ?)" else "(p.last >= ?)"
            }
            SmartField.ADDED -> {
                args += now - ((r.min ?: 30.0) * DAY).toLong()
                val added = "COALESCE(NULLIF(s.likedAt, 0), p.first)"
                return if (r.not) "($added IS NOT NULL AND $added < ?)" else "($added >= ?)"
            }
            SmartField.NEVER_PLAYED -> "COALESCE(p.n, 0) = 0"
        }
        return if (r.not) "NOT ($sql)" else "($sql)"
    }

    private fun where(rules: SmartRules, now: Long, args: MutableList<Any?>): String {
        if (rules.rules.isEmpty()) return ""
        val joined = rules.rules.joinToString(if (rules.match == SmartMatch.ALL) " AND " else " OR ") { rule(it, now, args) }
        return " AND ($joined)"
    }

    private fun order(sort: SmartSort): String = when (sort) {
        SmartSort.MOST_PLAYED -> "COALESCE(p.n, 0) DESC, p.last DESC"
        SmartSort.RECENTLY_ADDED -> "COALESCE(NULLIF(s.likedAt, 0), p.first, 0) DESC"
        SmartSort.RECENTLY_PLAYED -> "COALESCE(p.last, 0) DESC"
        SmartSort.LEAST_RECENTLY_PLAYED -> "COALESCE(p.last, 0) ASC"
        SmartSort.BPM -> "tr.bpm IS NULL, tr.bpm ASC"
        SmartSort.ENERGY -> "tr.energy IS NULL, tr.energy DESC"
        SmartSort.TITLE -> "s.title COLLATE NOCASE ASC"
        // Shuffled after, all of them (SmartPlaylists.run).
        SmartSort.RANDOM -> "s.id"
    } + ", s.id"

    /** The songs, sorted and cut to the limit (Random: all of them, shuffled and cut after). */
    fun songs(rules: SmartRules, now: Long): SmartSql {
        val args = mutableListOf<Any?>()
        val w = where(rules, now, args)
        val limit = rules.limit?.takeIf { rules.sort != SmartSort.RANDOM }?.let { " LIMIT $it" } ?: ""
        return SmartSql("SELECT s.* $FROM$w ORDER BY ${order(rules.sort)}$limit", args)
    }

    /**
     * How many of the listener's songs the Sound rules can't see yet (no measurement): with "all", those that meet the
     * other rules; with "any", all of them. 0 without Sound rules.
     */
    fun unmeasured(rules: SmartRules, now: Long): SmartSql? {
        if (!rules.usesSound) return null
        val args = mutableListOf<Any?>()
        val others = rules.copy(rules = if (rules.match == SmartMatch.ALL) rules.rules.filter { !it.field.sound } else emptyList())
        val w = where(others, now, args)
        return SmartSql("SELECT COUNT(*) $FROM AND tr.songId IS NULL$w", args)
    }

    /** Ids of the listener's songs with no measurement, the most played first (what "Measure now" scans). */
    fun unmeasuredIds(rules: SmartRules, now: Long, limit: Int): SmartSql? {
        val count = unmeasured(rules, now) ?: return null
        return SmartSql(count.sql.replace("SELECT COUNT(*)", "SELECT s.id") + " ORDER BY COALESCE(p.n, 0) DESC LIMIT $limit", count.args)
    }

    /** The database's songs that count as the listener's, downloads and files aside (for working out genres first). */
    const val KNOWN = """SELECT s.* FROM songs s WHERE s.liked = 1 OR s.lastPlayed > 0
        OR EXISTS (SELECT 1 FROM play_events e WHERE e.songId = s.id) OR EXISTS (SELECT 1 FROM song_tags t0 WHERE t0.songId = s.id)"""
}

