package com.prism.desktop

import com.prism.music.data.SmartField
import com.prism.music.data.SmartRules
import com.prism.music.data.SmartSort
import com.prism.music.data.TagNames

internal data class DesktopTag(val key: String, val tag: String, val at: Long)
internal data class DesktopSmartSong(val key: String, val title: String, val artist: String?, val album: String?,
    val liked: Boolean, val downloaded: Boolean, val local: Boolean)

internal fun cleanDesktopTag(value: String) = TagNames.clean(value)
internal val desktopSmartFields = SmartField.entries.filter { it !in setOf(SmartField.GENRE, SmartField.ADDED) }
internal val desktopSmartSorts = SmartSort.entries.filter { it !in setOf(SmartSort.RECENTLY_ADDED) }
internal fun desktopSupports(rules: SmartRules): Boolean = rules.rules.size <= 100 &&
    rules.rules.all { it.field in desktopSmartFields && listOfNotNull(it.min,it.max).all { n -> n.isFinite() && n in (when(it.field){SmartField.LOUDNESS -> -100.0..10.0;SmartField.ENERGY -> 0.0..1.0;SmartField.BPM -> 0.0..1000.0;else -> 0.0..365000.0}) } } &&
    rules.sort in desktopSmartSorts && (rules.limit?.let { it in 1..10000 } != false)
