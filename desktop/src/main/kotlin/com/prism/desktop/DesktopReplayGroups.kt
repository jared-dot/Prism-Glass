package com.prism.desktop

internal data class ReplayGroupKey(val id: String, val label: String)
internal data class ReplayGroup(val id: String, val label: String, val milliseconds: Long, val keys: List<String>)
/** Rank known metadata by actual recorded listening time; a track contributes once to each grouping. */
internal fun replayGroups(songs: List<Pair<String,Long>>, identify: (String) -> ReplayGroupKey?): List<ReplayGroup> {
    val groups = linkedMapOf<String,ReplayGroup>()
    for ((key,ms) in songs) {
        val group = identify(key) ?: continue
        val old = groups[group.id]
        groups[group.id] = ReplayGroup(group.id,old?.label ?: group.label,(old?.milliseconds ?: 0L)+ms,old?.keys.orEmpty()+key)
    }
    return groups.values.sortedWith(compareByDescending<ReplayGroup>{it.milliseconds}.thenBy{it.label}.thenBy{it.id})
}
