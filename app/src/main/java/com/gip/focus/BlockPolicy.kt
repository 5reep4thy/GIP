package com.gip.focus

enum class Verdict {
    /** Everything on screen is permitted. */
    ALLOW,

    /** Only the home screen is showing: cover it, there is nothing to close. */
    COVER,

    /** A blocked app is showing: cover it and send it to the background. */
    COVER_AND_GO_HOME,

    /** Nothing could be identified, for example during an animation: leave things as they are. */
    UNKNOWN,
}

class BlockPolicy(
    private val mode: Mode,
    private val apps: Set<String>,
    private val critical: Set<String>,
    private val launcher: String?,
) {
    fun isAllowed(pkg: String) = pkg in critical || (pkg in apps) == (mode == Mode.ALLOW_ONLY)

    /**
     * Every visible app must be allowed, so split screen is not a way around the block.
     * [launching] is true just after an allowed app was tapped, while home is still animating away.
     */
    fun judge(visible: Set<String>, launching: Boolean): Verdict {
        if (visible.isEmpty()) return Verdict.UNKNOWN
        val blocked = visible.filterNot(::isAllowed)
        return when {
            blocked.isEmpty() -> Verdict.ALLOW
            blocked.any { it != launcher } -> Verdict.COVER_AND_GO_HOME
            launching -> Verdict.UNKNOWN
            else -> Verdict.COVER
        }
    }
}
