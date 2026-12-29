package io.shellify.app.core.recovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopRuleTest {

    @Test
    fun `three crashes in a row soon after the start are a loop`() {
        var crashes = 0
        repeat(3) {
            assertFalse(LoopRule.isLoop(crashes))
            crashes = LoopRule.afterCrash(crashes, isAppCreated = true, sinceActivityMs = 2_000)
        }
        assertTrue(LoopRule.isLoop(crashes))
    }

    @Test
    fun `a crash later on starts the count over`() {
        assertEquals(0, LoopRule.afterCrash(2, isAppCreated = true, sinceActivityMs = 30_001))
        assertEquals(3, LoopRule.afterCrash(2, isAppCreated = true, sinceActivityMs = 30_000))
    }

    @Test
    fun `a crash in the background does not count`() {
        assertEquals(1, LoopRule.afterCrash(1, isAppCreated = true, sinceActivityMs = null))
    }

    @Test
    fun `a crash while the app is created counts whatever started it`() {
        assertEquals(2, LoopRule.afterCrash(1, isAppCreated = false, sinceActivityMs = null))
    }

    @Test
    fun `a run that was closed or killed by the system starts the count over`() {
        assertEquals(0, LoopRule.afterSilentEnd(RunState(2, pid = 1, activityAt = 1_000), nativeCrashAt = null))
    }

    @Test
    fun `a native crash counts like any other`() {
        val state = RunState(2, pid = 1, activityAt = 1_000)
        assertEquals(3, LoopRule.afterSilentEnd(state, nativeCrashAt = 5_000))
        assertEquals(0, LoopRule.afterSilentEnd(state, nativeCrashAt = 60_000))
    }

    @Test
    fun `a run without a screen changes nothing`() {
        assertEquals(2, LoopRule.afterSilentEnd(RunState(2, pid = 1), nativeCrashAt = 5_000))
    }
}
