package org.hyperstarit.keepitapp.dev

import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import org.hyperstarit.keepitapp.BuildConfig

/**
 * Measures how the app draws, in test builds only ([BuildConfig.DEV]): a release has the calls
 * compiled away. The numbers stay on the phone, in memory, until the user sends them from
 * [PerformanceScreen].
 *
 * Names are "Where, doing what", and the same piece of work always goes by the same name, so that
 * one round can be held against the next.
 */
object Perf {
    val log = FrameLog()

    private val reports by lazy { Handler(HandlerThread("frame-metrics").apply { start() }.looper) }

    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ -> record(metrics) }

    /** Android's own account of each frame of this window, from when it was due to when it was done. */
    fun watch(activity: Activity) {
        if (!BuildConfig.DEV) return
        activity.window.addOnFrameMetricsAvailableListener(listener, reports)
    }

    private fun record(metrics: FrameMetrics) {
        fun of(metric: Int) = metrics.getMetric(metric).coerceAtLeast(0)
        val took = of(FrameMetrics.TOTAL_DURATION)
        val end = of(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) + took
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) {
            // A window's first frame is slow for reasons of its own, and is the start instead.
            markStart("Start, to the first frame", end)
            return
        }
        log.frame(
            end = end,
            took = took,
            deadline = of(FrameMetrics.DEADLINE),
            // In the order of [FrameLog.Part].
            parts = longArrayOf(
                of(FrameMetrics.UNKNOWN_DELAY_DURATION),
                of(FrameMetrics.INPUT_HANDLING_DURATION),
                of(FrameMetrics.ANIMATION_DURATION),
                of(FrameMetrics.LAYOUT_MEASURE_DURATION) + of(FrameMetrics.DRAW_DURATION),
                of(FrameMetrics.SYNC_DURATION) + of(FrameMetrics.COMMAND_ISSUE_DURATION) +
                    of(FrameMetrics.SWAP_BUFFERS_DURATION),
                of(FrameMetrics.GPU_DURATION),
            ),
        )
    }

    /** The notes are on screen for the first time. */
    fun notesShown() {
        if (BuildConfig.DEV) markStart("Start, to the notes", System.nanoTime())
    }

    private fun markStart(name: String, at: Long) {
        val took = at - Process.getStartRequestedUptimeMillis() * 1_000_000
        // Longer, and the app was running already: for a reminder, or the widget.
        if (took in 0..STARTED_FOR_THIS) log.mark(name, took)
    }

    /** The user does [what] now, and frames belong to it for [forMs] more. */
    fun action(what: String, forMs: Long = 300) {
        if (!BuildConfig.DEV) return
        val now = System.nanoTime()
        log.action(what, now, now + forMs * 1_000_000)
    }

    /** The user starts ([on]) or stops doing [what]. */
    fun during(what: String, on: Boolean) {
        if (!BuildConfig.DEV) return
        val now = System.nanoTime()
        if (on) log.action(what, now, Long.MAX_VALUE) else log.actionEnds(what, now)
    }

    fun count(name: String) {
        if (BuildConfig.DEV) log.count(name)
    }

    /** Runs [block], and remembers how long it took. */
    inline fun <T> time(name: String, block: () -> T): T {
        if (!BuildConfig.DEV) return block()
        val from = System.nanoTime()
        val result = block()
        log.timed(name, System.nanoTime() - from)
        return result
    }

    fun uptimeMs(): Long = SystemClock.uptimeMillis() - Process.getStartUptimeMillis()

    private const val STARTED_FOR_THIS = 10_000_000_000L
}

/** Frames belong to the screen called [name] from here on. */
@Composable
fun PerfScreen(name: String) {
    if (!BuildConfig.DEV) return
    LaunchedEffect(name) { Perf.log.screen(name, System.nanoTime()) }
}

/** Frames belong to [what] while [state] scrolls. */
@Composable
fun PerfScrolling(what: String, state: ScrollableState) {
    if (!BuildConfig.DEV) return
    LaunchedEffect(what, state) {
        snapshotFlow { state.isScrollInProgress }.collect { Perf.during(what, it) }
    }
}
