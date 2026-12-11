package cc.slokker.goatremote.data

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Wake-on-LAN: the "magic packet" that wakes a TV whose network card listens while it sleeps. GoatLauncher reports the
 * TV's address ("mac" in its status), so the phone needs no setup. The same as the iPhone (RemoteCore WakeOnLan).
 */
object WakeOnLan {
    private val MAC = Regex("[0-9a-fA-F]{2}([:-][0-9a-fA-F]{2}){5}")

    fun isMac(text: String?) = text != null && MAC.matches(text) &&
        text.lowercase().replace('-', ':').let { it != "00:00:00:00:00:00" && it != "02:00:00:00:00:00" && it != "ff:ff:ff:ff:ff:ff" }

    /** Six 0xFF, then the address 16 times (102 bytes). */
    fun packet(mac: String): ByteArray {
        require(isMac(mac)) { "not a MAC address" }
        val address = mac.split(':', '-').map { it.toInt(16).toByte() }
        return ByteArray(6) { 0xFF.toByte() } + (1..16).flatMap { address }.toByteArray()
    }

    /**
     * The broadcast addresses to send it to: everyone on the network, and the TV's own subnet (a /24 from its last
     * known IPv4 address, as most home routers use).
     */
    fun targets(host: String?): List<String> {
        val parts = host?.split('.')?.takeIf { p -> p.size == 4 && p.all { it.toIntOrNull() in 0..255 } }
        return listOfNotNull("255.255.255.255", parts?.let { "${it[0]}.${it[1]}.${it[2]}.255" }).distinct()
    }

    /** Sends it (ports 9 and 7, twice). Never throws; false if nothing was sent. */
    suspend fun send(mac: String, host: String?): Boolean = withContext(Dispatchers.IO) {
        val data = runCatching { packet(mac) }.getOrNull() ?: return@withContext false
        var sent = false
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                repeat(2) {
                    for (target in targets(host)) for (port in intArrayOf(9, 7)) {
                        runCatching { socket.send(DatagramPacket(data, data.size, InetAddress.getByName(target), port)) }
                            .onSuccess { sent = true }
                    }
                }
            }
        }
        sent
    }
}
