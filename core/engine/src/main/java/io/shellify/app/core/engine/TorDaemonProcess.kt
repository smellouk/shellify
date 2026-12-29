package io.shellify.app.core.engine

import android.app.ActivityManager
import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Process
import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.torproject.jni.TorService
import java.io.BufferedReader
import java.io.File
import java.io.IOException

/**
 * The process TorService runs in. Its broadcasts name neither the daemon they are about nor the port it
 * listens on, so [TorManager] asks here instead.
 */
internal interface TorDaemonProcess {

    /**
     * Ends whatever is left of an earlier daemon. Returns true once its process is gone, and with it every
     * circuit, connection and broadcast of that daemon.
     */
    suspend fun end(): Boolean

    /** The SOCKS port of our own running daemon, or null if it does not confirm one. */
    fun socksPort(): Int?
}

/**
 * Talks to the daemon through its control socket. That is a file only this app can open, so whoever
 * answers there is our daemon and not another app's.
 */
internal class LocalTorDaemonProcess(private val context: Context) : TorDaemonProcess {

    private val controlSocket by lazy {
        File(context.getDir(TorService::class.java.simpleName, Context.MODE_PRIVATE), "data/ControlSocket").absolutePath
    }

    override suspend fun end(): Boolean {
        if (processIds().isEmpty()) return true
        // Tor saves its choice of entry relay when it is asked to stop. Losing it would mean a new one each time.
        withTimeoutOrNull(QUIT_TIMEOUT_MS) {
            while (ask("SIGNAL SHUTDOWN") != null) delay(POLL_MS)
        } ?: Log.w(TAG, "Tor did not quit within $QUIT_TIMEOUT_MS ms")
        // TorService does not wait for the daemon either, and would let two of them run in one process.
        processIds().forEach(Process::killProcess)
        return withTimeoutOrNull(KILL_TIMEOUT_MS) {
            while (processIds().isNotEmpty()) delay(POLL_MS)
            true
        } ?: false
    }

    override fun socksPort(): Int? = ask("GETINFO net/listeners/socks")?.let(::parseSocksPort)

    private fun processIds(): List<Int> = context.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
        .filter { it.processName == context.packageName + PROCESS_SUFFIX }
        .map { it.pid }

    /** The daemon's reply to [command], or null if no daemon answers. */
    private fun ask(command: String): String? = try {
        LocalSocket().use { socket ->
            socket.connect(LocalSocketAddress(controlSocket, LocalSocketAddress.Namespace.FILESYSTEM))
            socket.soTimeout = REPLY_TIMEOUT_MS
            val reader = socket.inputStream.bufferedReader()
            listOf("AUTHENTICATE", command).map {
                socket.outputStream.write("$it\r\n".toByteArray())
                readReply(reader)
            }.last()
        }
    } catch (e: IOException) {
        Log.d(TAG, "No reply from Tor: ${e.message}")
        null
    }

    // The last line of a reply has a space after the code.
    private fun readReply(reader: BufferedReader): String = buildString {
        do {
            val line = reader.readLine() ?: throw IOException("Tor hung up")
            appendLine(line)
        } while (line.getOrNull(CODE_LENGTH) != ' ')
    }

    internal companion object {
        private const val TAG = "TorDaemonProcess"

        // As declared in the manifest of the app module.
        private const val PROCESS_SUFFIX = ":tor"
        private const val CODE_LENGTH = 3
        private const val POLL_MS = 50L
        private const val REPLY_TIMEOUT_MS = 2_000
        private const val QUIT_TIMEOUT_MS = 3_000L
        private const val KILL_TIMEOUT_MS = 5_000L

        private val LISTENER = Regex("\"127\\.0\\.0\\.1:(\\d+)\"")

        fun parseSocksPort(reply: String): Int? =
            reply.lineSequence().firstOrNull { "net/listeners/socks=" in it }
                ?.let { LISTENER.find(it) }?.groupValues?.get(1)?.toIntOrNull()
    }
}
