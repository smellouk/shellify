package io.shellify.app.core.pwa

import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * A web server next to a SOCKS proxy that answers for every host itself, so whatever reaches the web
 * server's own socket has bypassed the proxy.
 *
 * @param respond maps "host/path" as seen by the proxy, or as named in the Host header, to a response.
 */
@Suppress("MagicNumber")
internal class FakeSite(private val respond: (String) -> Response?) : Closeable {

    class Response(val body: ByteArray = ByteArray(0), val redirectTo: String? = null)

    private val loopback = InetAddress.getByName("127.0.0.1")
    private val server = ServerSocket(0, 50, loopback)
    private val socks = ServerSocket(0, 50, loopback)

    /** What was requested directly and through the proxy, as "host/path". */
    val direct = CopyOnWriteArrayList<String>()
    val proxied = CopyOnWriteArrayList<String>()

    val serverHost = "127.0.0.1:${server.localPort}"
    val socksPort: Int get() = socks.localPort
    val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socks.localPort))

    init {
        accept(server) { serve(it, direct) { header -> header } }
        accept(socks) { client ->
            val target = acceptSocks(client)
            serve(client, proxied) { target }
        }
    }

    /** From here on the proxy refuses connections, like a Tor daemon that has died. */
    fun stopProxy() = socks.close()

    override fun close() {
        server.close()
        socks.close()
    }

    private fun accept(socket: ServerSocket, serve: (Socket) -> Unit) = thread(isDaemon = true) {
        while (!socket.isClosed) {
            val client = try { socket.accept() } catch (_: IOException) { break }
            thread(isDaemon = true) { runCatching { client.use(serve) } }
        }
    }

    private fun serve(client: Socket, log: MutableList<String>, hostOf: (String) -> String) {
        val reader = client.getInputStream().bufferedReader()
        while (true) {
            val path = reader.readLine()?.split(' ')?.getOrNull(1) ?: return
            val headers = generateSequence { reader.readLine()?.takeIf { it.isNotEmpty() } }.toList()
            val host = hostOf(headers.first { it.startsWith("Host:") }.removePrefix("Host:").trim())
            log += host + path
            val response = respond(host + path)
            val status = when {
                response == null -> "404 Not Found"
                response.redirectTo != null -> "302 Found\r\nLocation: ${response.redirectTo}"
                else -> "200 OK"
            }
            val body = response?.body ?: ByteArray(0)
            client.getOutputStream().apply {
                write("HTTP/1.1 $status\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray() + body)
                flush()
            }
        }
    }

    /** Returns the target as the client named it, so an address appears here if the client had resolved the name. */
    private fun acceptSocks(client: Socket): String {
        val input = DataInputStream(client.getInputStream())
        val output = client.getOutputStream()
        check(input.readByte().toInt() == 5)
        input.readFully(ByteArray(input.readUnsignedByte()))
        output.write(byteArrayOf(5, 0))
        input.readFully(ByteArray(3))
        val isName = input.readByte().toInt() == 3
        val address = ByteArray(if (isName) input.readUnsignedByte() else 4).also { input.readFully(it) }
        val port = input.readUnsignedShort()
        output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        output.flush()
        val host = if (isName) String(address) else InetAddress.getByAddress(address).hostAddress
        return if (port == 80) "$host" else "$host:$port"
    }
}
