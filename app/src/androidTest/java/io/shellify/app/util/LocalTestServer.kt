package io.shellify.app.util

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.cert.Certificate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ServerSocketFactory
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/**
 * Minimal HTTP/1.1 server on the device's loopback interface. It lets a test observe what a page
 * really sends, on any engine: GeckoView cannot return JavaScript results to the app.
 *
 * With [TestTls] sockets it speaks HTTPS and tells which client certificate a request came with.
 */
class LocalTestServer(
    sockets: ServerSocketFactory,
    private val respond: (Request) -> Response,
) : Closeable {

    constructor(respond: (Request) -> Response) : this(ServerSocketFactory.getDefault(), respond)

    class Request(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray,
        val clientCertificate: Certificate? = null,
    ) {
        val bodyText: String get() = body.toString(Charsets.ISO_8859_1)
    }

    class Response(
        val body: ByteArray = ByteArray(0),
        val contentType: String = "text/html; charset=utf-8",
        val status: String = "200 OK",
        val headers: Map<String, String> = emptyMap(),
    )

    private val socket = sockets.createServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1"))
    private val requests = LinkedBlockingQueue<Request>()

    val baseUrl: String = "${if (socket is SSLServerSocket) "https" else "http"}://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: IOException) { break }
                thread(isDaemon = true) { runCatching { client.use(::serve) } }
            }
        }
    }

    /** Waits for the next request matching [method] and [path]; earlier non-matching ones are dropped. */
    fun awaitRequest(method: String, path: String, timeoutSeconds: Long = 15): Request? {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (true) {
            val request = requests.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS) ?: return null
            if (request.method == method && request.path == path) return request
        }
    }

    /** Forgets every request that came in so far. */
    fun clearRequests() = requests.clear()

    override fun close() = socket.close()

    private fun serve(client: Socket) {
        val input = BufferedInputStream(client.getInputStream())
        val requestLine = readLine(input).split(' ')
        if (requestLine.size < 2) return
        val headers = generateSequence { readLine(input).takeIf { it.isNotEmpty() } }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val body = readBody(input, headers["content-length"]?.toInt() ?: 0)
        val request = Request(requestLine[0], requestLine[1], headers, body, client.certificate())
        val response = respond(request)
        requests.add(request)
        val head = buildString {
            append("HTTP/1.1 ${response.status}\r\nContent-Type: ${response.contentType}\r\n")
            append("Connection: close\r\n")
            // A test may announce a different length to simulate a dropped connection.
            if ("Content-Length" !in response.headers) append("Content-Length: ${response.body.size}\r\n")
            response.headers.forEach { (name, value) -> append("$name: $value\r\n") }
            append("\r\n")
        }
        client.getOutputStream().apply {
            write(head.toByteArray())
            write(response.body)
            flush()
        }
    }

    private fun Socket.certificate(): Certificate? = try {
        (this as? SSLSocket)?.session?.peerCertificates?.firstOrNull()
    } catch (_: SSLPeerUnverifiedException) {
        null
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

    private fun readBody(input: InputStream, length: Int): ByteArray {
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = input.read(body, read, length - read)
            if (count == -1) break
            read += count
        }
        return body
    }

    private companion object {
        const val BACKLOG = 10
    }
}
