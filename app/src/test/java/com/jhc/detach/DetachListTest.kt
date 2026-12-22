package com.jhc.detach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetachListTest {
    @Test
    fun changesKeepWhatSomethingElseAdded() {
        // the app started with a and b; c was detached automatically since
        val now = listOf("a", "b", "c")
        assertEquals(listOf("a", "c", "d"), DetachList.mergeList(now, add = listOf("d"), remove = listOf("b")))
    }

    @Test
    fun addingTwiceChangesNothing() {
        val now = listOf("a", "b")
        assertEquals(now, DetachList.mergeList(now, add = listOf("b", "a"), remove = listOf("x")))
    }

    @Test
    fun backupHasAHeaderAndSortedNames() {
        val lines = Backup.listText(listOf("b.b", "a.a")).trim().lines()
        assertTrue(lines.first().startsWith("#"))
        assertEquals(listOf("a.a", "b.b"), lines.filterNot { it.startsWith("#") })
    }

    @Test
    fun versionsCompareByNumber() {
        assertTrue(isNewerVersion("1.10", "1.9"))
        assertTrue(isNewerVersion("v1.14.1", "1.14"))
        assertFalse(isNewerVersion("1.0", "v1.0"))
        assertFalse(isNewerVersion("1.0", "1.24.0"))
    }
}
