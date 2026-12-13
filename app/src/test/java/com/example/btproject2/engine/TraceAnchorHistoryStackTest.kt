package com.example.btproject2.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [TraceAnchorHistoryStack] powering Bloodline Tracing's instant
 * double-tap / bottom-dock node switching & backtrack trail.
 */
class TraceAnchorHistoryStackTest {

    @Test
    fun pushAndPopPrevious_tracksMultiHopBacktrackCleanly() {
        val stack = TraceAnchorHistoryStack()
        assertTrue(stack.isEmpty)

        // Juan -> Roberto -> Kyla
        stack.push("juan", "roberto")
        stack.push("roberto", "kyla")

        assertEquals(2, stack.size)
        assertEquals("roberto", stack.peekPrevious())
        assertEquals("juan", stack.peekStart())
        assertEquals(listOf("juan", "roberto"), stack.snapshot())

        assertEquals("roberto", stack.popPrevious())
        assertEquals(1, stack.size)
        assertEquals("juan", stack.peekPrevious())

        assertEquals("juan", stack.popPrevious())
        assertTrue(stack.isEmpty)
        assertNull(stack.popPrevious())
    }

    @Test
    fun push_ignoresSelfJumpBlanksAndConsecutiveDuplicates() {
        val stack = TraceAnchorHistoryStack()
        stack.push("", "roberto")
        stack.push("juan", "")
        stack.push("juan", "juan")
        assertTrue(stack.isEmpty)

        stack.push("juan", "roberto")
        stack.push("juan", "pedro") // consecutive duplicate previous ignored
        assertEquals(1, stack.size)
        assertEquals(listOf("juan"), stack.snapshot())
    }

    @Test
    fun jumpToStartAndJumpToIndex_rewindMultipleHopsCleanly() {
        val stack = TraceAnchorHistoryStack()
        stack.push("juan", "roberto")
        stack.push("roberto", "ana")
        stack.push("ana", "nicole")

        assertEquals("roberto", stack.jumpToIndex(1))
        assertEquals(listOf("juan"), stack.snapshot())

        stack.push("roberto", "ana")
        assertEquals("juan", stack.jumpToStart())
        assertTrue(stack.isEmpty)
    }

    @Test
    fun maxDepth_evictsOldestEntryWithoutOverflow() {
        val stack = TraceAnchorHistoryStack(maxDepth = 3)
        stack.push("p1", "p2")
        stack.push("p2", "p3")
        stack.push("p3", "p4")
        stack.push("p4", "p5")

        assertEquals(3, stack.size)
        assertEquals(listOf("p2", "p3", "p4"), stack.snapshot())
        assertEquals("p2", stack.peekStart())
        assertEquals("p4", stack.peekPrevious())
    }

    @Test
    fun pruneMissing_removesDeletedRelativesSafely() {
        val stack = TraceAnchorHistoryStack()
        stack.push("juan", "roberto")
        stack.push("roberto", "ana")
        stack.push("ana", "nicole")

        // Simulate Roberto deleted on another device during live tree sync
        stack.pruneMissing(setOf("juan", "ana", "nicole"))
        assertEquals(listOf("juan", "ana"), stack.snapshot())
        assertTrue(stack.hasHistory)

        stack.pruneMissing(emptySet())
        assertFalse(stack.hasHistory)
    }
}
