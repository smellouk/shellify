package io.shellify.app.util

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Stands in for Tor and for the internet, and records which way every request came.
 *
 * A web server listens on the device's own network address (Gecko never proxies loopback), and a SOCKS
 * proxy on [torPort] answers for that server itself. Whatever reaches the server's own socket has
 * therefore bypassed the proxy. Connections stay open between requests, so reuse is visible as well.
 * A path ending in `.bin` is served as a file to download.
 */
class FakeTorNetwork(private val page: (path: String) -> String) : Closeable {

    enum class Route { DIRECT, PROXIED }

    class Request(val route: Route, val path: String)

    /** Counts UDP packets sent to one address, as WebRTC does to find a route. SOCKS cannot carry them, so all are direct. */
    inner class StunBeacon : Closeable {
        private val socket = DatagramSocket(0)
        private val received = AtomicInteger()
        val url = "stun:$address:${socket.localPort}"
        val packets: Int get() = received.get()

        init {
            thread(isDaemon = true) {
                val packet = DatagramPacket(ByteArray(PACKET_SIZE), PACKET_SIZE)
                while (!socket.isClosed) {
                    try { socket.receive(packet) } catch (_: IOException) { break }
                    received.incrementAndGet()
                }
            }
        }

        override fun close() = socket.close()
    }

    private val address: String = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .first { it is Inet4Address }.hostAddress.orEmpty()
    private val server = ServerSocket(0)
    private val proxy = ServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1"))
    private val received = CopyOnWriteArrayList<Request>()

    val torPort: Int get() = proxy.localPort
    val baseUrl = "http://$address:${server.localPort}"

    init {
        accept(server) { serveHttp(it, Route.DIRECT) }
        accept(proxy) {
            acceptSocksRequest(it)
            serveHttp(it, Route.PROXIED)
        }
    }

    fun count(route: Route, pathPrefix: String): Int = received.count { it.route == route && it.path.startsWith(pathPrefix) }

    override fun close() {
        server.close()
        proxy.close()
    }

    private fun accept(socket: ServerSocket, serve: (Socket) -> Unit) = thread(isDaemon = true) {
        while (!socket.isClosed) {
            val client = try { socket.accept() } catch (_: IOException) { break }
            thread(isDaemon = true) { runCatching { client.use(serve) } }
        }
    }

    private fun serveHttp(client: Socket, route: Route) {
        val input = BufferedInputStream(client.getInputStream())
        while (true) {
            val path = readLine(input).split(' ').getOrNull(1) ?: return
            while (readLine(input).isNotEmpty()) Unit
            received += Request(route, path)
            val body = page(path).toByteArray()
            val type = if (path.endsWith(".bin")) "application/octet-stream" else "text/html"
            val head = "HTTP/1.1 200 OK\r\nContent-Type: $type\r\nCache-Control: no-store\r\nContent-Length: ${body.size}\r\n\r\n"
            client.getOutputStream().apply {
                write(head.toByteArray() + body)
                flush()
            }
        }
    }

    // Gecko speaks SOCKS 5 when configured by preference, and SOCKS 4 when it finds the proxy in the system settings.
    @Suppress("MagicNumber")
    private fun acceptSocksRequest(client: Socket) {
        val input = client.getInputStream()
        val output = client.getOutputStream()
        if (input.read() == 5) {
            input.skipBytes(input.read())
            output.write(byteArrayOf(5, 0))
            input.skipBytes(3)
            when (input.read()) {
                1 -> input.skipBytes(4)
                3 -> input.skipBytes(input.read())
                else -> input.skipBytes(16)
            }
            input.skipBytes(2)
            output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        } else {
            input.skipBytes(3)
            val ip = List(4) { input.read() }
            input.skipString()
            if (ip.take(3).all { it == 0 }) input.skipString()
            output.write(byteArrayOf(0, 0x5a, 0, 0, 0, 0, 0, 0))
        }
        output.flush()
    }

    private fun InputStream.skipBytes(count: Int) = repeat(count) { read() }

    private fun InputStream.skipString() {
        while (read() > 0) Unit
    }

    private fun readLine(input: InputStream): String {
        val line = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte == -1 || byte == '\n'.code) break
            if (byte != '\r'.code) line.write(byte)
        }
        return line.toString()
    }

    private companion object {
        const val BACKLOG = 50
        const val PACKET_SIZE = 1500
    }
}
