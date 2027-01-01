package org.hyperstarit.keepitapp.dev

import java.util.Locale

/**
 * What a test build has measured since it started, or since [clear]: how long each frame took and
 * what the user was doing at the time, how long some pieces of work took, and how often things were
 * done again. Plain Kotlin, for the JVM tests; [Perf] feeds it. All times are in nanoseconds on the
 * clock of `System.nanoTime()`.
 */
class FrameLog {

    /** What a frame's time went to, in the order it happens. */
    enum class Part(val label: String) {
        /** The main thread was busy with something else when the frame was due. */
        WAITING("waiting"),
        INPUT("touch"),

        /** Compose working out again what is on screen. */
        COMPOSING("composing"),
        DRAWING("layout and drawing"),

        /** The render thread handing the drawing to the GPU. */
        RENDERING("render thread"),
        GPU("GPU"),
    }

    private class Doing(val what: String, val from: Long, var to: Long)

    private class Frames {
        var count = 0
        var late = 0
        var over50 = 0
        var worst = 0L
        val histogram = IntArray(BUCKETS)
        val lateParts = LongArray(Part.entries.size)
    }

    private class Work {
        var count = 0
        var total = 0L
        var worst = 0L
    }

    private val screens = ArrayDeque<Doing>()
    private val actions = ArrayDeque<Doing>()
    private val frames = LinkedHashMap<String, Frames>()
    private val work = LinkedHashMap<String, Work>()
    private val counts = LinkedHashMap<String, Int>()
    private val marks = LinkedHashMap<String, Long>()

    /** From [at] on, frames belong to [name] unless something more particular is going on. */
    @Synchronized
    fun screen(name: String, at: Long) {
        screens.addLast(Doing(name, at, Long.MAX_VALUE))
        if (screens.size > KEPT) screens.removeFirst()
    }

    /** The user does [what] from [at] until [until]; doing it again before then makes it longer. */
    @Synchronized
    fun action(what: String, at: Long, until: Long) {
        val last = actions.lastOrNull()
        if (last != null && last.what == what && at <= last.to) {
            last.to = until
            return
        }
        // One thing at a time: what starts now ends what was going on.
        if (last != null && last.to > at) last.to = at
        actions.addLast(Doing(what, at, until))
        if (actions.size > KEPT) actions.removeFirst()
    }

    /** Ends [what], if that is what is going on. */
    @Synchronized
    fun actionEnds(what: String, at: Long) {
        actions.lastOrNull()?.takeIf { it.what == what && it.to > at }?.to = at
    }

    /** What was going on at a moment. Frames are reported a little late, so this looks back. */
    private fun doingAt(at: Long): String =
        actions.lastOrNull { at in it.from..it.to }?.what
            ?: screens.lastOrNull { it.from <= at }?.what
            ?: "Starting"

    /**
     * A frame that was done at [end], [took] so long and should have been done within [deadline].
     * [parts] is its time by [Part].
     */
    @Synchronized
    fun frame(end: Long, took: Long, deadline: Long, parts: LongArray) {
        val frames = frames.getOrPut(doingAt(end)) { Frames() }
        frames.count++
        frames.histogram[(took / BUCKET).toInt().coerceIn(0, BUCKETS - 1)]++
        if (took > frames.worst) frames.worst = took
        if (took > 50 * MS) frames.over50++
        if (took > deadline) {
            frames.late++
            parts.forEachIndexed { part, time -> frames.lateParts[part] += time }
        }
    }

    @Synchronized
    fun timed(name: String, took: Long) {
        val work = work.getOrPut(name) { Work() }
        work.count++
        work.total += took
        if (took > work.worst) work.worst = took
    }

    @Synchronized
    fun count(name: String) {
        counts[name] = (counts[name] ?: 0) + 1
    }

    /** A time that is only taken once, such as the start; later ones are ignored. */
    @Synchronized
    fun mark(name: String, took: Long) {
        if (name !in marks) marks[name] = took
    }

    /** Starts the numbers again. What is going on stays known, and so do the [mark]s. */
    @Synchronized
    fun clear() {
        frames.clear()
        work.clear()
        counts.clear()
    }

    /** The time that [share] of the frames stayed within. */
    private fun Frames.within(share: Double): Long {
        val wanted = Math.ceil(count * share).toInt()
        var seen = 0
        histogram.forEachIndexed { bucket, n ->
            seen += n
            if (seen >= wanted) return minOf((bucket + 1) * BUCKET, worst)
        }
        return worst
    }

    /** Everything as text, to be read on the phone or sent on. */
    @Synchronized
    fun report(header: List<String>): String = buildString {
        header.forEach(::appendLine)
        marks.forEach { (name, took) -> appendLine("$name: ${took / MS} ms") }

        appendLine()
        appendLine(row("FRAMES (ms)", "count", "late", "half", "95%", "99%", "worst", ">50"))
        if (frames.isEmpty()) appendLine("none yet")
        frames.entries.sortedByDescending { it.value.count }.forEach { (name, f) ->
            val late = String.format(Locale.ROOT, "%.1f%%", 100.0 * f.late / f.count)
            appendLine(row(name, "${f.count}", late, ms(f.within(0.5)), ms(f.within(0.95)), ms(f.within(0.99)), ms(f.worst), "${f.over50}"))
        }

        appendLine()
        appendLine("WHERE LATE FRAMES SPENT THEIR TIME (ms each, on average)")
        frames.entries.filter { it.value.late > 0 }.sortedByDescending { it.value.late }.forEach { (name, f) ->
            appendLine("$name (${f.late})")
            appendLine("  " + Part.entries.joinToString(", ") { "${it.label} ${ms(f.lateParts[it.ordinal] / f.late)}" })
        }

        appendLine()
        appendLine(row("WORK (ms)", "count", "each", "worst"))
        work.forEach { (name, w) -> appendLine(row(name, "${w.count}", ms(w.total / w.count), ms(w.worst))) }

        appendLine()
        appendLine(row("DONE AGAIN", "count"))
        counts.forEach { (name, n) -> appendLine(row(name, "$n")) }
    }.trimEnd()

    private fun row(name: String, vararg values: String) =
        name.padEnd(32) + values.joinToString("") { it.padStart(7) }

    private fun ms(time: Long) = String.format(Locale.ROOT, "%.1f", time / MS.toDouble())

    private companion object {
        const val MS = 1_000_000L

        /** Frame times are counted by the half millisecond, up to half a second. */
        const val BUCKET = MS / 2
        const val BUCKETS = 1000

        /** How much of what went on is remembered, for frames still to be reported. */
        const val KEPT = 64
    }
}
