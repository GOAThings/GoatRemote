package cc.slokker.goatremote.brands

import java.net.InetSocketAddress
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel

/**
 * Asks many addresses at once which of their ports accept a connection, all on one thread. A blocking socket for each
 * had to wait for one of 64 threads, and a whole home network took 16 seconds. The same on the iPhone
 * (PortProbe.swift).
 */
object PortProbe {
    data class Target(val host: String, val port: Int)

    /** The ones that accept a connection within [timeoutMs]; it blocks for that long at most. */
    fun answering(targets: List<Target>, timeoutMs: Int): List<Target> {
        val open = mutableListOf<Target>()
        Selector.open().use { selector ->
            try {
                var waiting = 0
                for (target in targets) {
                    val channel = SocketChannel.open()
                    val started = runCatching {
                        channel.configureBlocking(false)
                        channel.register(selector, SelectionKey.OP_CONNECT, target)
                        channel.connect(InetSocketAddress(target.host, target.port))
                    }
                    if (started.getOrNull() == true) open += target
                    if (started.getOrNull() == false) waiting++ else channel.close()
                }
                val end = System.nanoTime() + timeoutMs * 1_000_000L
                while (waiting > 0) {
                    val left = (end - System.nanoTime()) / 1_000_000
                    if (left <= 0) break
                    selector.select(left)
                    val ready = selector.selectedKeys().toList()
                    selector.selectedKeys().clear()
                    for (key in ready) {
                        // A closed port, or nobody there, throws.
                        val channel = key.channel() as SocketChannel
                        if (runCatching { channel.finishConnect() }.getOrDefault(false)) open += key.attachment() as Target
                        channel.close()
                        waiting--
                    }
                }
            } finally {
                selector.keys().forEach { runCatching { it.channel().close() } }
            }
        }
        return open
    }
}
