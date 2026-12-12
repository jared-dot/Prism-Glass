package com.prism.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prism.music.data.ReplayBuckets
import com.prism.music.data.Habits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale

internal data class ReplayListening(val durations: List<Long>, val songs: List<Pair<String, Long>>, val habits: Habits)

private enum class ReplayPeriod(val label: String) {
    MONTHS("This year"), WEEKS("12 weeks"), DAYS("14 days");

    fun buckets(now: Long, zone: ZoneId) = when (this) {
        MONTHS -> ReplayBuckets.monthsSoFar(now, zone)
        WEEKS -> ReplayBuckets.lastWeeks(12, now, zone, WeekFields.of(Locale.getDefault()).firstDayOfWeek)
        DAYS -> ReplayBuckets.lastDays(14, now, zone)
    }
}

private fun duration(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"
        minutes > 0 -> "$minutes min"
        else -> "${ms / 1000} s"
    }
}

@Composable
internal fun DesktopReplayView(library: DesktopLibrary, store: DesktopStore, catalog: DesktopCatalog,
                               play: (List<String>, Int) -> Unit) {
    var period by remember(store) {
        mutableStateOf(ReplayPeriod.entries.find { it.name == store.get("replayGraph") } ?: ReplayPeriod.MONTHS)
    }
    val revision by library.listeningRevision.collectAsState()
    val zone = ZoneId.systemDefault()
    var day by remember(zone) { mutableStateOf(LocalDate.now(zone)) }
    LaunchedEffect(day, zone) {
        val nextDay = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        delay((nextDay - System.currentTimeMillis()).coerceAtLeast(1L))
        day = LocalDate.now(zone)
    }
    val buckets = remember(period, day, zone) { period.buckets(day.atStartOfDay(zone).toInstant().toEpochMilli(), zone) }
    var report by remember(library, buckets) { mutableStateOf<ReplayListening?>(null) }
    var failed by remember(library, buckets) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(library, buckets, revision, retry) {
        failed = false
        try { report = withContext(Dispatchers.IO) { library.replay(buckets, zone) } }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { failed = true }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ReplayPeriod.entries.forEach { option ->
            FilterChip(selected = option == period, onClick = {
                period = option
                store.set("replayGraph", option.name)
            }, label = { Text(option.label) })
        }
    }
    val data = report
    when {
        failed -> TextButton(onClick = { retry++ }) { Text("Retry loading listening history") }
        data == null -> CircularProgressIndicator()
        data.songs.isEmpty() -> Text("No recorded listening in this period.")
        else -> {
            val keys = remember(data) { data.songs.map { (id, _) -> if (DesktopCatalog.isVideoId(id)) "ytm:$id" else id } }
            val listening = remember(data,keys) { keys.zip(data.songs.map { it.second }) }
            val artistGroups = remember(listening) { replayGroups(listening) { key ->
                catalog.song(key)?.artists?.firstOrNull()?.takeIf { it.name.isNotBlank() }?.let { artist ->
                    ReplayGroupKey(artist.id ?: "name:${artist.name.lowercase()}",artist.name)
                }
            } }
            val albumGroups = remember(listening) { replayGroups(listening) { key ->
                val song=catalog.song(key)
                song?.album?.takeIf { it.title.isNotBlank() }?.let { album ->
                    ReplayGroupKey(album.id ?: "title:${album.title.lowercase()}|${song.primaryArtist.lowercase()}",album.title + " · " + song.primaryArtist)
                }
            } }
            val peak = data.durations.maxOrNull()?.coerceAtLeast(1L) ?: 1L
            val formatter = remember(period) { DateTimeFormatter.ofPattern(if (period == ReplayPeriod.MONTHS) "MMMM" else "MMM d") }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { Text("${duration(data.durations.sum())} listened", style = MaterialTheme.typography.titleLarge) }
                item {
                    val habits = data.habits
                    val dayLabel = habits.biggestDay?.format(DateTimeFormatter.ofPattern("MMM d"))
                    Text("Longest streak · ${habits.longestStreak} " + if (habits.longestStreak == 1) "day" else "days")
                    Text("Most listening · $dayLabel · ${duration(habits.biggestDayMs)}")
                }
                itemsIndexed(buckets) { index, bucket ->
                    val start = Instant.ofEpochMilli(bucket.start).atZone(zone)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(formatter.format(start), Modifier.width(92.dp))
                        LinearProgressIndicator(progress = { data.durations[index].toFloat() / peak }, modifier = Modifier.weight(1f))
                        Text(duration(data.durations[index]), modifier = Modifier.width(92.dp))
                    }
                }
                if (artistGroups.isNotEmpty()) {
                    item { Text("Top artists", style=MaterialTheme.typography.titleMedium) }
                    itemsIndexed(artistGroups.take(20),key={_,g->"artist:${g.id}"}) { _,g ->
                        Row(Modifier.fillMaxWidth().clickable { play(g.keys,0) }.padding(vertical=8.dp)) { Text(g.label,Modifier.weight(1f));Text(duration(g.milliseconds)) }
                    }
                }
                if (albumGroups.isNotEmpty()) {
                    item { Text("Top albums", style=MaterialTheme.typography.titleMedium) }
                    itemsIndexed(albumGroups.take(20),key={_,g->"album:${g.id}"}) { _,g ->
                        Row(Modifier.fillMaxWidth().clickable { play(g.keys,0) }.padding(vertical=8.dp)) { Text(g.label,Modifier.weight(1f));Text(duration(g.milliseconds)) }
                    }
                }
                item { Text("Most listened to", style = MaterialTheme.typography.titleMedium) }
                itemsIndexed(data.songs, key = { _, song -> song.first }) { index, song ->
                    Row(Modifier.fillMaxWidth().clickable { play(keys, index) }.padding(vertical = 8.dp)) {
                        Text(catalog.title(keys[index]), Modifier.weight(1f))
                        Text(duration(song.second))
                    }
                }
            }
        }
    }
}
