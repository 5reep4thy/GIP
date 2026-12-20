package com.gip.focus

/** A reading of the device clocks. [elapsed] cannot be changed by the user but resets on reboot. */
data class Now(val elapsed: Long, val wall: Long, val bootCount: Int)

enum class Mode {
    /** Only the chosen apps open. */
    ALLOW_ONLY,

    /** Everything opens except the chosen apps. */
    BLOCK,
}

data class Session(
    val mode: Mode,
    val apps: Set<String>,
    val durationMs: Long,
    val bootCount: Int,
    val endElapsed: Long,
    val endWall: Long,
    /** When "End now" becomes available, or null if the user has not asked to leave early. */
    val exitReadyElapsed: Long? = null,
) {
    /**
     * Uses the monotonic clock, so changing the date does not end a session. After a reboot that
     * clock has restarted, so fall back to the wall clock.
     */
    fun remainingMs(now: Now): Long {
        val left = if (now.bootCount == bootCount) endElapsed - now.elapsed else endWall - now.wall
        return left.coerceIn(0, durationMs)
    }

    fun requestExit(now: Now): Session = copy(exitReadyElapsed = now.elapsed + EXIT_DELAY_MS)

    fun cancelExit(): Session = copy(exitReadyElapsed = null)

    /** Milliseconds until leaving is possible, or null if it was not requested during this boot. */
    fun exitWaitMs(now: Now): Long? {
        val ready = exitReadyElapsed ?: return null
        if (now.bootCount != bootCount) return null
        return (ready - now.elapsed).coerceIn(0, EXIT_DELAY_MS)
    }

    /** Re-anchors the session to the current boot so that later exit requests work. */
    fun rebasedTo(now: Now): Session =
        if (now.bootCount == bootCount) this
        else copy(
            bootCount = now.bootCount,
            endElapsed = now.elapsed + remainingMs(now),
            exitReadyElapsed = null,
        )

    companion object {
        const val EXIT_DELAY_MS = 60_000L

        fun start(mode: Mode, apps: Set<String>, durationMs: Long, now: Now) = Session(
            mode = mode,
            apps = apps,
            durationMs = durationMs,
            bootCount = now.bootCount,
            endElapsed = now.elapsed + durationMs,
            endWall = now.wall + durationMs,
        )
    }
}

fun formatTime(ms: Long): String {
    val total = (ms + 999) / 1000
    val h = total / 3600
    val m = total / 60 % 60
    val s = total % 60
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "${two(m)}:${two(s)}"
}
