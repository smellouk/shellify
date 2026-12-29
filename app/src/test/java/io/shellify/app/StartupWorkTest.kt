package io.shellify.app

import org.junit.Assert.assertEquals
import org.junit.Test

class StartupWorkTest {

    private val packageName = "io.shellify.app.debug"

    private fun workOf(processName: String?) = StartupWork.of(packageName, processName)

    @Test
    fun `the main process does everything`() =
        assertEquals(StartupWork(shouldLoadGecko = true, shouldPruneDatabase = true), workOf(packageName))

    @Test
    fun `the Tor and reopen processes do nothing`() = listOf(":tor", ":reopen").forEach {
        assertEquals(it, StartupWork(shouldLoadGecko = false, shouldPruneDatabase = false), workOf(packageName + it))
    }

    @Test
    fun `GeckoView's own processes only load its libraries`() = listOf(":tab0", ":tab39", ":gpu", ":socket", ":media", ":crashhelper").forEach {
        assertEquals(it, StartupWork(shouldLoadGecko = true, shouldPruneDatabase = false), workOf(packageName + it))
    }

    @Test
    fun `a process without a known name still gets the GeckoView libraries`() =
        assertEquals(StartupWork(shouldLoadGecko = true, shouldPruneDatabase = false), workOf(null))
}
