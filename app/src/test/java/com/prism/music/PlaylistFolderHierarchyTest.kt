package com.prism.music

import com.prism.music.data.PlaylistFolder
import com.prism.music.data.PlaylistFolders
import org.junit.Test
import org.junit.Assert.*

class PlaylistFolderHierarchyTest {
    private fun folder(id:String,parent:String?=null)=PlaylistFolder(id,id,listOf("p:$id"),1L,parent)
    @Test fun nestingAndCycleSafety() {
        val folders=listOf(folder("a"),folder("b","a"),folder("c","b"))
        assertFalse(PlaylistFolders.canMove(folders,"a","c"))
        assertFalse(PlaylistFolders.canMove(folders,"a","missing"))
        assertTrue(PlaylistFolders.canMove(folders,"c",null))
        assertEquals("a / b / c",PlaylistFolders.path(folders,"c"))
        assertEquals("a",PlaylistFolders.remove(folders,"b").last().parentId)
    }
    @Test fun invalidBackupLinksAreFlattenedWithoutLosingPlaylists() {
        val folders=listOf(folder("a","b"),folder("b","a"),folder("c","missing"))
        val result=PlaylistFolders.normalize(folders)
        assertTrue(result.all{it.parentId==null})
        assertEquals(folders.map{it.playlists},result.map{it.playlists})
    }
}
