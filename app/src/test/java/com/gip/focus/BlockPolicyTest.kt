package com.gip.focus

import org.junit.Assert.assertEquals
import org.junit.Test

class BlockPolicyTest {
    private val policy = BlockPolicy(Mode.ALLOW_ONLY, setOf("notes"), setOf("dialer"), "home")

    private fun check(expected: Verdict, vararg visible: String, launching: Boolean = false) =
        assertEquals(expected, policy.judge(visible.toSet(), launching))

    @Test fun `selected and critical apps are allowed`() {
        check(Verdict.ALLOW, "notes")
        check(Verdict.ALLOW, "dialer")
    }

    @Test fun `other apps are closed`() = check(Verdict.COVER_AND_GO_HOME, "video")

    @Test fun `split screen does not get around the block`() =
        check(Verdict.COVER_AND_GO_HOME, "notes", "video")

    @Test fun `home is covered unless an app is launching`() {
        check(Verdict.COVER, "home")
        check(Verdict.UNKNOWN, "home", launching = true)
        check(Verdict.COVER_AND_GO_HOME, "video", launching = true)
    }

    @Test fun `block mode closes only the chosen apps`() {
        val policy = BlockPolicy(Mode.BLOCK, setOf("video", "dialer"), setOf("dialer"), "home")
        fun judge(vararg visible: String) = policy.judge(visible.toSet(), launching = false)
        assertEquals(Verdict.COVER_AND_GO_HOME, judge("video"))
        assertEquals(Verdict.COVER_AND_GO_HOME, judge("notes", "video"))
        assertEquals(Verdict.ALLOW, judge("notes"))
        assertEquals(Verdict.ALLOW, judge("home"))
        assertEquals("critical apps can never be blocked", Verdict.ALLOW, judge("dialer"))
    }

    @Test fun `unidentified screens change nothing`() = check(Verdict.UNKNOWN)
}
