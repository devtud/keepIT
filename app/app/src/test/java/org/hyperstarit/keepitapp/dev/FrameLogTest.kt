package org.hyperstarit.keepitapp.dev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The test builds' measurements: which frames belong to what, and what the numbers say. */
class FrameLogTest {
    private val ms = 1_000_000L
    private val log = FrameLog()

    private fun frame(endMs: Long, tookMs: Long, deadlineMs: Long = 8) =
        log.frame(endMs * ms, tookMs * ms, deadlineMs * ms, LongArray(FrameLog.Part.entries.size) { it * ms })

    /** The numbers of the row that starts with [name], in the part of the report called [table]. */
    private fun row(table: String, name: String): List<String> =
        log.report(emptyList()).substringAfter(table).substringBefore("\n\n").lines()
            .first { it.startsWith(name) }.removePrefix(name).trim().split(Regex("\\s+"))

    @Test
    fun `a frame belongs to what was going on when it was done`() {
        log.screen("Notes", 0)
        log.action("Notes, scrolling", 100 * ms, Long.MAX_VALUE)
        log.actionEnds("Notes, scrolling", 200 * ms)
        log.screen("Editor", 300 * ms)

        frame(50, 4)
        frame(150, 4)
        frame(160, 4)
        frame(250, 4)
        // Reported after the editor opened, but done before.
        frame(290, 4)
        frame(310, 4)

        assertEquals("3", row("FRAMES", "Notes ")[0])
        assertEquals("2", row("FRAMES", "Notes, scrolling")[0])
        assertEquals("1", row("FRAMES", "Editor")[0])
    }

    @Test
    fun `typing on makes one stretch of it, and something else ends it`() {
        log.screen("Editor", 0)
        log.action("Typing", 100 * ms, 400 * ms)
        log.action("Typing", 300 * ms, 600 * ms)
        frame(590, 4)
        frame(610, 4)
        log.action("Typing", 700 * ms, 1000 * ms)
        log.action("Dragging", 800 * ms, Long.MAX_VALUE)
        frame(900, 4)

        assertEquals("1", row("FRAMES", "Typing")[0])
        assertEquals("1", row("FRAMES", "Dragging")[0])
        assertEquals("1", row("FRAMES", "Editor")[0])
    }

    @Test
    fun `late frames, and the times most frames stayed within`() {
        log.screen("Notes", 0)
        repeat(98) { frame(10, 4) }
        frame(10, 20)
        frame(10, 60)

        // count, late, half, 95%, 99%, worst, over 50 ms. Times are counted by the half millisecond.
        assertEquals(listOf("100", "2.0%", "4.5", "4.5", "20.5", "60.0", "1"), row("FRAMES", "Notes"))
        assertTrue(log.report(emptyList()).contains("waiting 0.0, touch 1.0, composing 2.0"))
    }

    @Test
    fun `work is counted and averaged, and the start is taken once`() {
        log.timed("Parsing", 2 * ms)
        log.timed("Parsing", 4 * ms)
        log.count("Composed")
        log.count("Composed")
        log.mark("Start", 500 * ms)
        log.mark("Start", 900 * ms)

        assertEquals(listOf("2", "3.0", "4.0"), row("WORK", "Parsing"))
        assertEquals(listOf("2"), row("DONE AGAIN", "Composed"))
        assertTrue(log.report(emptyList()).contains("Start: 500 ms"))

        log.clear()
        assertTrue(log.report(emptyList()).contains("none yet"))
        assertTrue(log.report(emptyList()).contains("Start: 500 ms"))
    }
}
