package com.prism.music.data

import kotlinx.serialization.Serializable

@Serializable
data class PlaylistFolder(val id: String, val name: String, val playlists: List<String> = emptyList(), val createdAt: Long, val parentId: String? = null)

object PlaylistFolders {
    fun samePlaylist(a: String, b: String) = a.removePrefix("VL") == b.removePrefix("VL")

    fun move(folders: List<PlaylistFolder>, playlistId: String, folderId: String?): List<PlaylistFolder> =
        folders.map { folder ->
            val without = folder.playlists.filterNot { samePlaylist(it, playlistId) }
            folder.copy(playlists = if (folder.id == folderId) without + playlistId else without)
        }

    /** Flatten invalid imported links without dropping folders or their playlists. */
    fun normalize(folders: List<PlaylistFolder>): List<PlaylistFolder> {
        val byId = folders.associateBy { it.id }
        return folders.map { folder ->
            if (folder.parentId == null || canMove(folder.id, folder.parentId, byId)) folder
            else folder.copy(parentId = null)
        }
    }

    fun canMove(folders: List<PlaylistFolder>, id: String, parent: String?): Boolean =
        canMove(id, parent, folders.associateBy { it.id })

    private fun canMove(id: String, parent: String?, byId: Map<String, PlaylistFolder>): Boolean {
        if (id !in byId) return false
        val seen = hashSetOf(id)
        var cursor = parent
        while (cursor != null) {
            if (!seen.add(cursor)) return false
            val next = byId[cursor] ?: return false
            cursor = next.parentId
        }
        return true
    }

    /** Removing a folder retains children and playlists; children move to the removed folder's parent. */
    fun remove(folders: List<PlaylistFolder>, id: String): List<PlaylistFolder> {
        val removed = folders.firstOrNull { it.id == id } ?: return folders
        return normalize(folders.filterNot { it.id == id }.map {
            if (it.parentId == id) it.copy(parentId = removed.parentId) else it
        })
    }

    fun path(folders: List<PlaylistFolder>, id: String): String {
        val byId = folders.associateBy { it.id }
        val names = mutableListOf<String>()
        val seen = hashSetOf<String>()
        var cursor: String? = id
        while (cursor != null && seen.add(cursor)) {
            val folder = byId[cursor] ?: break
            names += folder.name
            cursor = folder.parentId
        }
        return names.asReversed().joinToString(" / ")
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
        return normalize(folders.values.toList())
    }
}
