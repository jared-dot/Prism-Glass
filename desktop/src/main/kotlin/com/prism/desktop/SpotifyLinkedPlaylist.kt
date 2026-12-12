package com.prism.desktop

import com.prism.music.data.spotify.SpotifyTrack

/** Account-scoped source record. An observed snapshot may be newer than the published playlist. */
internal data class SpotifyLinkedPlaylist(
    val account: String, val spotifyId: String, val localId: String,
    val title: String, val snapshot: String, val acceptedSnapshot: String?,
    val sourceTracks: List<SpotifyTrack>, val unresolved: Int, val checkedAt: Long,
    val deleted: Boolean = false,
)

internal data class SpotifyLinkResult(val link: SpotifyLinkedPlaylist, val playlists: List<DesktopPlaylist>)

/** Keep duplicates and source order; no best-guess recording is ever published. */
internal fun orderedSpotifyMatches(tracks: List<SpotifyTrack>, matches: Map<String, String>): List<String>? {
    return tracks.map { matches[it.uri]?.takeIf(DesktopCatalog::isOnline) ?: return null }
}
