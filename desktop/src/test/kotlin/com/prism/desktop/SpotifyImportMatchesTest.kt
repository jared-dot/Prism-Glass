package com.prism.desktop

import com.prism.music.data.imports.MatchResult
import com.prism.music.data.imports.MatchStatus
import com.prism.music.data.model.Song
import com.prism.music.data.spotify.SpotifyTrack
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpotifyImportMatchesTest {
    @Test fun reviewSurvivesRestartAndMissingRecordingsAreRetriedAfterAWeek() = runBlocking {
        val dir = Files.createTempDirectory("prism-spotify-review").toFile()
        try {
            var time = 1_000L
            fun service() = SpotifyImportMatches(DesktopLibrary(dir.resolve("library.db"), { "[]" to "[]" })) { time }
            val uncertain = SpotifyTrack("spotify:track:one", "Live", listOf("Artist"))
            val missing = uncertain.copy(uri = "spotify:track:two")
            val song = Song("abcdefghijk", "Live")
            val tracks = listOf(uncertain, missing, uncertain)
            val searches = mutableListOf<String>()
            val lookup: suspend (SpotifyTrack) -> MatchResult = { track ->
                searches += track.uri
                if (track == uncertain) MatchResult(MatchStatus.REVIEW, song, listOf(song))
                else MatchResult(MatchStatus.NONE, null, emptyList())
            }
            val first = service().resolve("account", tracks, lookup, { items ->
                assertEquals(listOf(SpotifyReviewItem(uncertain, listOf(song))), items)
                mapOf(uncertain.uri to "unlisted")
            }, {})
            assertTrue(first.isEmpty())
            assertEquals(listOf(uncertain.uri, missing.uri), searches)
            val fixed = service().resolve("account", tracks, lookup, { mapOf(uncertain.uri to song.id) }, {})
            assertEquals(mapOf(uncertain.uri to song), fixed)
            assertEquals(2, searches.size)
            time += 7 * 86_400_000L
            assertEquals(fixed, service().resolve("account", tracks, lookup, { error("Already confirmed") }, {}))
            assertEquals(listOf(uncertain.uri, missing.uri, missing.uri), searches)
            assertTrue(service().resolve("other", listOf(uncertain), lookup, { emptyMap() }, {}).isEmpty())
            assertEquals(uncertain.uri, searches.last())
        } finally { dir.deleteRecursively() }
    }
}
