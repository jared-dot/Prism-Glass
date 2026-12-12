package com.prism.desktop

import com.prism.music.data.imports.MatchResult
import com.prism.music.data.imports.MatchStatus
import com.prism.music.data.model.Song
import com.prism.music.data.spotify.SpotifyTrack
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable

@Serializable
internal data class SpotifyRecordingMatch(
    val status: MatchStatus,
    val checkedAt: Long,
    val song: Song? = null,
    val candidates: List<Song> = emptyList()
)

internal data class SpotifyReviewItem(val track: SpotifyTrack, val candidates: List<Song>)

internal class SpotifyImportMatches(private val library: DesktopLibrary, private val now: () -> Long = System::currentTimeMillis) {
    suspend fun resolve(
        account: String,
        tracks: List<SpotifyTrack>,
        lookup: suspend (SpotifyTrack) -> MatchResult,
        review: suspend (List<SpotifyReviewItem>) -> Map<String, String>,
        progress: (String) -> Unit
    ): Map<String, Song> {
        require(account.isNotBlank())
        val unique = tracks.distinctBy { it.uri }
        val saved = library.spotifyMatches(account, unique.map { it.uri }).toMutableMap()
        val pending = mutableMapOf<String, SpotifyRecordingMatch>()
        val uncertain = mutableListOf<SpotifyReviewItem>()
        for ((index, track) in unique.withIndex()) {
            currentCoroutineContext().ensureActive()
            progress("Matching ${index + 1} of ${unique.size}")
            var match = saved[track.uri]
            if (match == null || match.status == MatchStatus.NONE && now() - match.checkedAt >= 7 * 86_400_000L) {
                val result = lookup(track)
                match = SpotifyRecordingMatch(result.status, now(), result.song?.takeIf { result.status.matched }, result.candidates.takeIf { result.status == MatchStatus.REVIEW }.orEmpty())
                pending[track.uri] = match
                saved[track.uri] = match
                if (pending.size >= 50) {
                    library.saveSpotifyMatches(account, pending)
                    pending.clear()
                }
            }
            if (match.status == MatchStatus.REVIEW && match.candidates.isNotEmpty()) {
                uncertain += SpotifyReviewItem(track, match.candidates)
            }
        }
        library.saveSpotifyMatches(account, pending)
        if (uncertain.isNotEmpty()) {
            val choices = review(uncertain)
            val confirmed = mutableMapOf<String, SpotifyRecordingMatch>()
            for (item in uncertain) {
                val chosenId = choices[item.track.uri] ?: continue
                val song = item.candidates.singleOrNull { it.id == chosenId } ?: continue
                confirmed[item.track.uri] = SpotifyRecordingMatch(MatchStatus.FIXED, now(), song)
            }
            library.saveSpotifyMatches(account, confirmed)
            saved.putAll(confirmed)
        }
        return saved.mapNotNull { (uri, match) -> match.song?.takeIf { match.status.matched }?.let { uri to it } }.toMap()
    }
}
