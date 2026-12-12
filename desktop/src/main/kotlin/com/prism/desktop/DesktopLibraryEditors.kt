package com.prism.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prism.music.data.*

@Composable private fun <T> Choice(value: T, options: List<T>, label: (T) -> String, select: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(label(value) + " ▾") }
        DropdownMenu(open, { open = false }) {
            options.forEach { option -> DropdownMenuItem(text = { Text(label(option)) }, onClick = { open = false; select(option) }) }
        }
    }
}
private fun fieldLabel(field: SmartField) = when(field) {
    SmartField.ON_PHONE -> "Local file"
    else -> field.name.replace('_',' ').lowercase().replaceFirstChar { it.uppercase() }
}
private fun sortLabel(sort: SmartSort) = sort.name.replace('_',' ').lowercase().replaceFirstChar { it.uppercase() }

@Composable internal fun SmartPlaylistEditor(existing: DesktopPlaylist?, dismiss: () -> Unit,
    save: (String, SmartRules) -> Unit) {
    var title by remember(existing) { mutableStateOf(existing?.title.orEmpty()) }
    var rules by remember(existing) { mutableStateOf(existing?.smart ?: SmartRules(listOf(SmartRule(SmartField.LIKED)))) }
    var limit by remember(existing) { mutableStateOf((existing?.smart?.limit ?: if(existing == null) 50 else null)?.toString().orEmpty()) }
    val count = limit.toIntOrNull()
    val valid = title.isNotBlank() && (limit.isBlank() || count != null && count in 1..10000) && desktopSupports(rules.copy(limit=count)) && rules.rules.all {
        when(it.field) {
            SmartField.TAG, SmartField.ARTIST, SmartField.ALBUM -> !it.text.isNullOrBlank()
            SmartField.KEY, SmartField.GOES_WITH -> SmartQuery.goesWith(it.text.orEmpty()).isNotEmpty()
            SmartField.BPM, SmartField.ENERGY, SmartField.LOUDNESS, SmartField.PLAYS -> (it.min != null || it.max != null) && (it.min ?: -Double.MAX_VALUE) <= (it.max ?: Double.MAX_VALUE)
            SmartField.LAST_PLAYED -> it.min != null
            else -> true
        }
    }
    AlertDialog(onDismissRequest=dismiss,title={Text(if(existing==null) "New smart playlist" else "Edit smart playlist")},text={
        Column(Modifier.fillMaxWidth().heightIn(max=500.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title,{title=it},label={Text("Name")},singleLine=true)
            Row { Text("Match"); Choice(rules.match,SmartMatch.entries,{it.name}) { rules=rules.copy(match=it) } }
            rules.rules.forEachIndexed { index, rule -> key(index,rule.field) {
                fun update(next:SmartRule){rules=rules.copy(rules=rules.rules.mapIndexed { i,r -> if(i==index) next else r })}
                Row { Choice(rule.field,desktopSmartFields,::fieldLabel) { update(SmartRule(it)) };TextButton(onClick={rules=rules.copy(rules=rules.rules.filterIndexed { i,_->i!=index })}){Text("Remove")} }
                Row { Checkbox(rule.not,{update(rule.copy(not=it))});Text("Invert rule") }
                if(rule.field in listOf(SmartField.TAG,SmartField.ARTIST,SmartField.ALBUM,SmartField.KEY,SmartField.GOES_WITH)) OutlinedTextField(rule.text.orEmpty(),{update(rule.copy(text=it))},label={Text("Match text")},singleLine=true)
                if(rule.field==SmartField.PLAYS || rule.field==SmartField.LAST_PLAYED) {
                    val minimum = rule.min?.toLong()?.toString().orEmpty()
                    val maximum = rule.max?.toLong()?.toString().orEmpty()
                    OutlinedTextField(minimum,{if(it.length<=6 && it.all(Char::isDigit)){update(rule.copy(min=it.toDoubleOrNull()))}},label={Text(if(rule.field==SmartField.LAST_PLAYED)"Days" else "Minimum plays (optional)")},singleLine=true)
                    if(rule.field==SmartField.PLAYS) OutlinedTextField(maximum,{if(it.length<=6 && it.all(Char::isDigit)){update(rule.copy(max=it.toDoubleOrNull()))}},label={Text("Maximum plays (optional)")},singleLine=true)
                }
                if(rule.field in listOf(SmartField.BPM,SmartField.ENERGY,SmartField.LOUDNESS)) {
                    var minimum by remember { mutableStateOf(rule.min?.toString().orEmpty()) }
                    var maximum by remember { mutableStateOf(rule.max?.toString().orEmpty()) }
                    OutlinedTextField(minimum,{minimum=it;update(rule.copy(min=it.toDoubleOrNull()))},label={Text("Minimum ${fieldLabel(rule.field)}")},singleLine=true,isError=minimum.isNotBlank()&&minimum.toDoubleOrNull()==null)
                    OutlinedTextField(maximum,{maximum=it;update(rule.copy(max=it.toDoubleOrNull()))},label={Text("Maximum ${fieldLabel(rule.field)}")},singleLine=true,isError=maximum.isNotBlank()&&maximum.toDoubleOrNull()==null)
                }
                HorizontalDivider()
            } }
            TextButton(enabled=rules.rules.size<12,onClick={rules=rules.copy(rules=rules.rules+SmartRule(SmartField.LIKED))}){Text("Add rule")}
            Row { Text("Sort"); Choice(rules.sort,desktopSmartSorts,::sortLabel){rules=rules.copy(sort=it)} }
            OutlinedTextField(limit,{if(it.length<=5 && it.all(Char::isDigit))limit=it},label={Text("Track limit (blank = all)")},singleLine=true)
            Text("Sound rules use measured tracks only. Analyze tracks in Mix & DJ. Genre and added-date rules remain unavailable.",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton(enabled=valid,onClick={save(title,rules.copy(limit=count))}){Text("Save")}},dismissButton={TextButton(onClick=dismiss){Text("Cancel")}})
}

@Composable internal fun TrackTagEditor(title:String, tags:List<String>, dismiss:()->Unit, add:(String)->Unit, remove:(String)->Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest=dismiss,title={Text("Tags · $title")},text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState())) {
        tags.forEach { tag -> Row(Modifier.fillMaxWidth()) { Text(tag,Modifier.weight(1f));TextButton(onClick={remove(tag)}){Text("Remove")} } }
        OutlinedTextField(name,{name=it},label={Text("Tag name")},singleLine=true)
        TextButton(enabled=cleanDesktopTag(name)!=null,onClick={add(name);name=""}){Text("Add tag")}
    }},confirmButton={TextButton(onClick=dismiss){Text("Done")}})
}
