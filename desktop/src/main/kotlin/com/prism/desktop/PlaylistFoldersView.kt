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
                                folders: List<PlaylistFolder>, selected: String?, select: (String?) -> Unit,
                                open: (String) -> Unit, remove: (String) -> Unit) {
    var editId by remember { mutableStateOf<String?>(null) }
    var removeFolder by remember { mutableStateOf(false) }
    var moveFolder by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun change(action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                error = ""
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { error = "Could not save playlist folders." }
            finally { busy = false }
        }
    }
    val folder = folders.find { it.id == selected }
    LaunchedEffect(folders, selected) {
        if (selected != null && folders.isNotEmpty() && folder == null) select(null)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (folder != null) {
            TextButton(onClick = { select(folder.parentId) }) { Text("‹ Up") }
            Text(PlaylistFolders.path(folders, folder.id), Modifier.weight(1f))
            TextButton(onClick = { editId = folder.id; name = folder.name; editing = true }) { Text("Rename") }
            Box {
                TextButton(enabled = !busy, onClick = { moveFolder = true }) { Text("Move folder") }
                DropdownMenu(moveFolder, { moveFolder = false }) {
                    if (folder.parentId != null) DropdownMenuItem(text = { Text("Root") }, onClick = {
                        moveFolder = false; change { library.moveFolder(folder.id, null) }
                    })
                    folders.filter { it.id != folder.parentId && PlaylistFolders.canMove(folders, folder.id, it.id) }.forEach { target ->
                        DropdownMenuItem(text = { Text(PlaylistFolders.path(folders,target.id)) }, onClick = {
                            moveFolder = false; change { library.moveFolder(folder.id, target.id) }
                        })
                    }
                }
            }
            TextButton(enabled = !busy, onClick = { removeFolder = true }) { Text("Remove folder") }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = !busy, onClick = { editId = null; name = ""; editing = true }) { Text(if (folder == null) "New folder" else "New subfolder") }
    }
    if (error.isNotBlank()) Text(error)
    val rows = if (folder == null) playlists.filter { p -> folders.none { f -> f.playlists.any { PlaylistFolders.samePlaylist(it, p.id) } } }
        else folder.playlists.mapNotNull { id -> playlists.find { PlaylistFolders.samePlaylist(id, it.id) } }
    LazyColumn {
        items(folders.filter { it.parentId == folder?.id }, key = { "folder:${it.id}" }) { f ->
            TextButton(onClick = { select(f.id) }) { Text(f.name + " · " + f.playlists.size + " playlists · " + folders.count { it.parentId == f.id } + " folders") }
        }
        items(rows, key = { it.id }) { p ->
            var move by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.title + if (p.smart != null) "  ·  Smart" else "", Modifier.weight(1f).clickable { open(p.id) })
                Text("${p.tracks.size} tracks")
                if (folders.isNotEmpty()) Box {
                    TextButton(enabled = !busy, onClick = { move = true }) { Text("Move") }
                    DropdownMenu(move, { move = false }) {
                        if (folder != null) DropdownMenuItem(text = { Text("Outside folders") }, onClick = {
                            move = false; change { library.moveToFolder(p.id, null) }
                        })
                        folders.filter { it.id != folder?.id }.forEach { target ->
                            DropdownMenuItem(text = { Text(PlaylistFolders.path(folders,target.id)) }, onClick = {
                                move = false; change { library.moveToFolder(p.id, target.id) }
                            })
                        }
                    }
                }
                TextButton(onClick = { remove(p.id) }) { Text("Remove") }
            }
        }
    }
    if (removeFolder && folder != null) AlertDialog(onDismissRequest = { removeFolder=false }, title={Text("Remove ${folder.name}?")},
        text={Text("Playlists return to the library and child folders move up one level. No playlist or song is deleted.")},
        confirmButton={TextButton(onClick={removeFolder=false;val parent=folder.parentId;change { library.deleteFolder(folder.id) };select(parent)}){Text("Remove folder")}},
        dismissButton={TextButton(onClick={removeFolder=false}){Text("Cancel")}})
    if (editing) AlertDialog(onDismissRequest = { editing = false },
        title = { Text(if (editId == null) "New folder" else "Rename folder") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Folder name") }, singleLine = true) },
        confirmButton = { TextButton(enabled = !busy && name.isNotBlank(), onClick = {
            val id = editId
            val title = name
            editing = false
            val parent = selected
            change { if (id == null) library.createFolder(title,parent) else library.renameFolder(id, title) }
        }) { Text("Save") } }, dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } })
}
