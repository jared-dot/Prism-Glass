package com.prism.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prism.music.data.PlaylistFolder
import com.prism.music.data.PlaylistFolders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PlaylistFoldersView(playlists: List<DesktopPlaylist>, library: DesktopLibrary,
                                open: (String) -> Unit, remove: (String) -> Unit) {
    var folders by remember { mutableStateOf(emptyList<PlaylistFolder>()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var editId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(library, playlists) {
        try { folders = withContext(Dispatchers.IO) { library.folders() } }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { error = "Could not load playlist folders." }
    }
    fun change(action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                folders = withContext(Dispatchers.IO) { action(); library.folders() }
                error = ""
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { error = "Could not save playlist folders." }
            finally { busy = false }
        }
    }
    val folder = folders.find { it.id == selected }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (folder != null) {
            TextButton(onClick = { selected = null }) { Text("All folders") }
            Text(folder.name, Modifier.weight(1f))
            TextButton(onClick = { editId = folder.id; name = folder.name; editing = true }) { Text("Rename") }
            TextButton(enabled = !busy, onClick = { change { library.deleteFolder(folder.id) } }) { Text("Remove folder") }
        } else TextButton(onClick = { editId = null; name = ""; editing = true }) { Text("New folder") }
    }
    if (error.isNotBlank()) Text(error)
    val rows = if (folder == null) playlists.filter { p -> folders.none { f -> f.playlists.any { PlaylistFolders.samePlaylist(it, p.id) } } }
        else folder.playlists.mapNotNull { id -> playlists.find { PlaylistFolders.samePlaylist(id, it.id) } }
    LazyColumn {
        if (folder == null) items(folders, key = { it.id }) { f ->
            TextButton(onClick = { selected = f.id }) { Text(f.name + " (" + f.playlists.size + ")") }
        }
        items(rows, key = { it.id }) { p ->
            var move by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.title, Modifier.weight(1f).clickable { open(p.id) })
                Text("${p.tracks.size} tracks")
                if (folders.isNotEmpty()) Box {
                    TextButton(enabled = !busy, onClick = { move = true }) { Text("Move") }
                    DropdownMenu(move, { move = false }) {
                        if (folder != null) DropdownMenuItem(text = { Text("Outside folders") }, onClick = {
                            move = false; change { library.moveToFolder(p.id, null) }
                        })
                        folders.filter { it.id != folder?.id }.forEach { target ->
                            DropdownMenuItem(text = { Text(target.name) }, onClick = {
                                move = false; change { library.moveToFolder(p.id, target.id) }
                            })
                        }
                    }
                }
                TextButton(onClick = { remove(p.id) }) { Text("Remove") }
            }
        }
    }
    if (editing) AlertDialog(onDismissRequest = { editing = false },
        title = { Text(if (editId == null) "New folder" else "Rename folder") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Folder name") }, singleLine = true) },
        confirmButton = { TextButton(enabled = !busy && name.isNotBlank(), onClick = {
            val id = editId
            val title = name
            editing = false
            change { if (id == null) library.createFolder(title) else library.renameFolder(id, title) }
        }) { Text("Save") } }, dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } })
}
