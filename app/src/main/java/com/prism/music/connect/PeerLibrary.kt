package com.prism.music.connect

import com.prism.music.data.model.Song
import com.prism.music.playback.together.fromPeer
import kotlinx.serialization.Serializable

/** An explicitly requested, bounded local-library exchange. V1 is additive only: absence never means deletion. */
@Serializable data class PeerListen(val song: Song, val timestamp: Long, val playedMs: Long, val excluded: Boolean = false) {
    val identity get() = Triple(song.id, timestamp, playedMs)
}
@Serializable data class PeerLibraryBatch(val version: Int = 1, val favorites: List<Song> = emptyList(), val listens: List<PeerListen> = emptyList()) {
    fun validated(): PeerLibraryBatch? {
        if (version != 1 || favorites.size > MAX_FAVORITES || listens.size > MAX_LISTENS) return null
        val songs = favorites.map { it.portable() ?: return null }.distinctBy { it.id }
        val history = listens.map { e ->
            if (e.timestamp <= 0 || e.playedMs !in 1..86_400_000L) return null
            e.copy(song = e.song.portable() ?: return null)
        }.distinctBy { it.identity }
        return copy(favorites = songs, listens = history)
    }
    companion object {
        const val MAX_FAVORITES = 500
        const val MAX_LISTENS = 500
        fun Song.portable(): Song? = takeUnless { it.isLocal || it.isUpload || it.isRss || it.isLive || it.isEpisode }?.fromPeer()
            ?.copy(artists = artists.take(10).map { it.copy(name = it.name.take(200), id = it.id?.take(100)) }, album = album?.let { it.copy(title = it.title.take(300), id = it.id?.take(100)) }, thumbnail = null, podcastId = null, durationSec = durationSec.coerceIn(0,86400))
    }
}
