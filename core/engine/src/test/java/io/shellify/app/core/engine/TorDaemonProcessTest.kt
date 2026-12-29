package io.shellify.app.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorDaemonProcessTest {

    private fun portIn(listeners: String) =
        LocalTorDaemonProcess.parseSocksPort("250-net/listeners/socks=$listeners\n250 OK\n")

    @Test
    fun `the port is read from the reply`() {
        assertEquals(9050, portIn("\"127.0.0.1:9050\""))
        assertEquals(40_001, portIn("\"unix:/data/socks\" \"127.0.0.1:40001\""))
    }

    @Test
    fun `a daemon without a local listener has no port`() {
        assertNull(portIn(""))
        assertNull(portIn("\"unix:/data/socks\""))
        assertNull(LocalTorDaemonProcess.parseSocksPort("552 Unrecognized key\n"))
    }
}
