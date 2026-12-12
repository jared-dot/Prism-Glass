package com.prism.music.data

import kotlinx.serialization.Serializable

@Serializable
data class PlaylistFolder(val id: String, val name: String, val playlists: List<String> = emptyList(), val createdAt: Long)

object PlaylistFolders {
    fun samePlaylist(a: String, b: String) = a.removePrefix("VL") == b.removePrefix("VL")

    fun move(folders: List<PlaylistFolder>, playlistId: String, folderId: String?): List<PlaylistFolder> =
        folders.map { folder ->
            val without = folder.playlists.filterNot { samePlaylist(it, playlistId) }
            folder.copy(playlists = if (folder.id == folderId) without + playlistId else without)
        }

    /** Preserve local names and placements and append new members in backup order. */
    fun merge(existing: List<PlaylistFolder>, incoming: List<PlaylistFolder>): List<PlaylistFolder> {
        val folders = existing.associateByTo(linkedMapOf()) { it.id }
        val placed = existing.flatMap { it.playlists }.mapTo(hashSetOf()) { it.removePrefix("VL") }
        for (folder in incoming.take(5_000)) {
            if (folder.id.length > 80) continue
            val local = folders[folder.id]
            val fresh = folder.playlists.filter { it.length <= 120 && placed.add(it.removePrefix("VL")) }
            folders[folder.id] = local?.copy(playlists = local.playlists + fresh)
                ?: folder.copy(name = folder.name.take(100), playlists = fresh)
        }
        return folders.values.toList()
    }
}
