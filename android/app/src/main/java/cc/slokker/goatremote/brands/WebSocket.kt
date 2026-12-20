package cc.slokker.goatremote.brands

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * A small WebSocket client (RFC 6455) for the TVs that speak it on the home network (Samsung, LG): text messages only,
 * answers pings, no extensions. wss:// accepts the TV's self-signed certificate, as every remote app for these TVs
 * does: the TV has no name a certificate could prove.
 *
 * Blocking: open and receive off the main thread. send can be called from any thread.
 */
class WebSocket private constructor(private val socket: Socket) {
    private val input: InputStream = socket.getInputStream().buffered()
    private val output: OutputStream = socket.getOutputStream()
    private val random = SecureRandom()
    private val writeLock = Any()

    /** Sends one text message. */
    fun send(text: String) = write(OP_TEXT, text.toByteArray(Charsets.UTF_8))

    /** The next text message; null when the other side closed. Pings are answered on the way. */
    fun receive(): String? {
        val message = java.io.ByteArrayOutputStream()
        while (true) {
            val b0 = input.read()
            if (b0 < 0) return null
            val b1 = input.readOrThrow()
            val fin = b0 and 0x80 != 0
            val op = b0 and 0x0F
            var length = (b1 and 0x7F).toLong()
            if (length == 126L) length = ((input.readOrThrow() shl 8) or input.readOrThrow()).toLong()
            else if (length == 127L) {
                length = 0
                repeat(8) { length = (length shl 8) or input.readOrThrow().toLong() }
            }
            if (length > MAX_MESSAGE) throw IOException("message too long ($length)")
            val mask = if (b1 and 0x80 != 0) ByteArray(4) { input.readOrThrow().toByte() } else null
            val payload = ByteArray(length.toInt())
            var read = 0
            while (read < payload.size) {
                val n = input.read(payload, read, payload.size - read)
                if (n < 0) throw EOFException()
                read += n
            }
            if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            when (op) {
                OP_PING -> write(OP_PONG, payload)
                OP_PONG -> Unit
                OP_CLOSE -> return null
                OP_TEXT, OP_BINARY, OP_CONTINUATION -> {
                    message.write(payload)
                    if (message.size() > MAX_MESSAGE) throw IOException("message too long")
                    if (fin) return message.toString(Charsets.UTF_8.name())
                }
            }
        }
    }

    fun setTimeout(millis: Int) {
        socket.soTimeout = millis
    }

    /** Off the caller's thread: links are closed from the main thread, where Android allows no network. */
    fun close() {
        Thread({
            runCatching { write(OP_CLOSE, ByteArray(0)) }
            runCatching { socket.close() }
        }, "ws-close").start()
    }

    private fun write(op: Int, payload: ByteArray) = synchronized(writeLock) {
        val frame = java.io.ByteArrayOutputStream(payload.size + 14)
        frame.write(0x80 or op)
        when {
            payload.size < 126 -> frame.write(0x80 or payload.size)
            payload.size < 65536 -> {
                frame.write(0x80 or 126)
                frame.write(payload.size shr 8)
                frame.write(payload.size and 0xFF)
            }
            else -> {
                frame.write(0x80 or 127)
                for (shift in 56 downTo 0 step 8) frame.write(((payload.size.toLong() shr shift) and 0xFF).toInt())
            }
        }
        val mask = ByteArray(4).also(random::nextBytes)
        frame.write(mask)
        frame.write(ByteArray(payload.size) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() })
        output.write(frame.toByteArray())
        output.flush()
    }

    companion object {
        private const val OP_CONTINUATION = 0
        private const val OP_TEXT = 1
        private const val OP_BINARY = 2
        private const val OP_CLOSE = 8
        private const val OP_PING = 9
        private const val OP_PONG = 10
        private const val MAX_MESSAGE = 4L * 1024 * 1024

        /** Opens ws:// or wss:// [url]; throws on anything but "101 Switching Protocols". */
        fun open(url: String, timeoutMs: Int = 5000): WebSocket {
            val uri = URI(url)
            val secure = uri.scheme == "wss"
            val port = if (uri.port > 0) uri.port else if (secure) 443 else 80
            val plain = Socket()
            try {
                plain.connect(InetSocketAddress(uri.host, port), timeoutMs)
                plain.soTimeout = timeoutMs
                val socket = if (secure) {
                    val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(TrustAny), null) }
                    (context.socketFactory.createSocket(plain, uri.host, port, true) as SSLSocket).also { it.startHandshake() }
                } else plain
                handshake(socket, uri, port)
                return WebSocket(socket)
            } catch (e: Exception) {
                runCatching { plain.close() }
                throw e
            }
        }

        private fun handshake(socket: Socket, uri: URI, port: Int) {
            val key = Base64.getEncoder().encodeToString(ByteArray(16).also(SecureRandom()::nextBytes))
            val path = (uri.rawPath?.ifEmpty { null } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
            val request = "GET $path HTTP/1.1\r\nHost: ${uri.host}:$port\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n"
            socket.getOutputStream().apply { write(request.toByteArray(Charsets.US_ASCII)); flush() }
            // The answer's head, byte by byte: what follows it is already the first message.
            val input = socket.getInputStream()
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) {
                val b = input.read()
                if (b < 0) throw EOFException("closed during the handshake")
                head.append(b.toChar())
                if (head.length > 8192) throw IOException("handshake answer too long")
            }
            val status = head.lineSequence().first()
            if (!status.contains(" 101")) throw IOException("handshake refused: $status")
        }

        private fun InputStream.readOrThrow(): Int = read().also { if (it < 0) throw EOFException() }

        private object TrustAny : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
    }
}
