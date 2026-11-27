package io.github.engmohamedhosny.routerpage.mock

import io.github.engmohamedhosny.routerpage.proxy.HttpHead
import io.github.engmohamedhosny.routerpage.proxy.closeQuietly
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * A router that does exactly what a test says, byte for byte. [script] runs once per connection;
 * the connection closes when it returns.
 */
class ScriptedServer(private val script: ScriptedServer.(InputStream, OutputStream) -> Unit) : Closeable {

    private val server = ServerSocket(0, 20, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    private val sockets = CopyOnWriteArrayList<Socket>()
    private val received = LinkedBlockingQueue<String>()

    val port: Int get() = server.localPort
    val url: String get() = "http://127.0.0.1:$port"

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                sockets += socket
                thread(isDaemon = true) {
                    runCatching { script(this, BufferedInputStream(socket.getInputStream()), socket.getOutputStream()) }
                    socket.closeQuietly()
                }
            }
        }
    }

    val connections: Int get() = sockets.size

    /** Reads the request head and records it. */
    fun head(input: InputStream): HttpHead {
        val head = HttpHead.read(input)!!
        record(head.startLine + "\r\n" + head.headers.joinToString("") { "${it.name}: ${it.value}\r\n" })
        return head
    }

    fun record(text: String) {
        received.put(text)
    }

    /** The next thing recorded, waiting for it. */
    fun received(): String = received.poll(5, TimeUnit.SECONDS) ?: error("the server received nothing")

    fun receivedNothing(): Boolean = received.isEmpty()

    override fun close() {
        server.close()
        sockets.forEach { it.closeQuietly() }
    }

    companion object {
        /** Reads one request head, then answers with [response] exactly. */
        fun replying(response: String): ScriptedServer = ScriptedServer { input, output ->
            head(input)
            output.write(response.toByteArray(Charsets.ISO_8859_1))
            output.flush()
        }

        /** Accepts and never says a word. */
        fun silent(): ScriptedServer = ScriptedServer { input, _ ->
            while (input.read() >= 0) Unit
        }
    }
}
