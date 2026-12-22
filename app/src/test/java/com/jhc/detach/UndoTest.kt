package com.jhc.detach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoTest {
    private fun entry(added: List<String> = emptyList(), removed: List<String> = emptyList()) =
        HistoryEntry(0, HistorySource.MANUAL, added, removed)

    @Test
    fun goesBackThroughLaterChanges() {
        // a, b -> +c -> -a -> +a +d, newest first
        val entries = listOf(entry(listOf("a", "d")), entry(removed = listOf("a")), entry(listOf("c")))
        val now = listOf("b", "c", "a", "d")
        assertEquals(setOf("b", "c"), History.listBefore(now, entries, 0))
        assertEquals(setOf("a", "b", "c"), History.listBefore(now, entries, 1))
        assertEquals(setOf("a", "b"), History.listBefore(now, entries, 2))
    }

    @Test
    fun oneUpdateEndsWithTheUpdateOrAfterAnHour() {
        val waiting = UpdateOnce.Waiting(updated = 5, since = 1000)
        val hour = 60 * 60 * 1000L
        assertFalse(UpdateOnce.isOver(waiting, updated = 5, now = 1000 + hour - 1))
        assertTrue(UpdateOnce.isOver(waiting, updated = 6, now = 2000))
        assertTrue(UpdateOnce.isOver(waiting, updated = 5, now = 1000 + hour))
        // removed, or the clock was set back
        assertTrue(UpdateOnce.isOver(waiting, updated = null, now = 2000))
        assertTrue(UpdateOnce.isOver(waiting, updated = 5, now = 500))
    }
}
