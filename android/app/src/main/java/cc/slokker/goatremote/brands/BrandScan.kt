package cc.slokker.goatremote.brands

import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.data.FoundTv
import cc.slokker.goatremote.data.LanHttp
import cc.slokker.goatremote.data.TvKind
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Finds the TVs of other brands on the home network. They don't announce themselves the way Android TV and Apple TV
 * do (or only through SSDP, which the iPhone can't use without a special permission from Apple), so the phone asks
 * each address of its own network (a /24 at most) whether one of their ports is open, then asks what answered. The
 * same on the iPhone (BrandScan.swift).
 */
object BrandScan {
    /** The ports that tell a brand, in the order they are asked (VIZIO and Philips have two). */
    val PORTS = listOf(
        RokuLink.PORT to TvKind.ROKU, SamsungLink.PORT to TvKind.SAMSUNG, LgLink.PORT to TvKind.LG,
        VizioLink.PORT to TvKind.VIZIO, VizioLink.OLD_PORT to TvKind.VIZIO,
        PhilipsLink.SECURE_PORT to TvKind.PHILIPS, PhilipsLink.PORT to TvKind.PHILIPS,
        PanasonicLink.PORT to TvKind.PANASONIC, XiaomiLink.PORT to TvKind.XIAOMI, FireTvLink.DIAL_PORT to TvKind.FIRE_TV,
    )

    /** The addresses to ask: the phone's /24 (or smaller network), without the phone itself. */
    fun hosts(ip: String, prefix: Int): List<String> {
        val parts = ip.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return emptyList()
        val own = parts.fold(0L) { acc, p -> (acc shl 8) or p.toLong() }
        val bits = prefix.coerceIn(24, 30)
        val mask = (0xFFFFFFFFL shl (32 - bits)) and 0xFFFFFFFFL
        val network = own and mask
        val size = 1L shl (32 - bits)
        return (1 until size - 1).map { network + it }.filter { it != own }.map { n ->
            "${n shr 24 and 255}.${n shr 16 and 255}.${n shr 8 and 255}.${n and 255}"
        }
    }

    /** Asks every address; each TV found goes to [onFound] as soon as it is known. */
    suspend fun scan(ip: String, prefix: Int, onFound: (FoundTv) -> Unit, log: (String) -> Unit = DebugLog::add) {
        val hosts = hosts(ip, prefix)
        if (hosts.isEmpty()) return
        log("Brand scan: ${hosts.size} addresses")
        val limit = Semaphore(PARALLEL)
        var found = 0
        coroutineScope {
            hosts.map { host ->
                async(Dispatchers.IO) {
                    limit.withPermit {
                        // All of an address's ports at once: an address with nothing on it costs one wait, not ten.
                        val open = coroutineScope {
                            PORTS.map { (port, _) -> async(Dispatchers.IO) { isOpen(host, port, PROBE_MS) } }.awaitAll()
                        }
                        for ((i, entry) in PORTS.withIndex()) {
                            if (!open[i]) continue
                            val tv = identify(host, entry.second, entry.first) ?: continue
                            synchronized(this@BrandScan) { found++ }
                            log("Brand scan: ${tv.kind} at $host")
                            onFound(tv)
                            break
                        }
                    }
                }
            }.awaitAll()
        }
        log("Brand scan: done, $found found")
    }

    /** What is at [host], for an address typed by hand: null if none of the brands answers. */
    suspend fun probe(host: String): FoundTv? = withContext(Dispatchers.IO) {
        for ((port, kind) in PORTS) {
            if (isOpen(host, port, 1500)) identify(host, kind, port)?.let { return@withContext it }
        }
        if (isOpen(host, LgLink.SECURE_PORT, 1500)) return@withContext identify(host, TvKind.LG)
        null
    }

    fun isOpen(host: String, port: Int, timeoutMs: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
        true
    }.getOrDefault(false)

    /** Asks what answered on the brand's port; null when it isn't that brand's TV. */
    suspend fun identify(host: String, kind: TvKind, port: Int = 0): FoundTv? = when (kind) {
        TvKind.VIZIO -> {
            val body = BrandHttp.call("https://$host:$port/state/device/deviceinfo", timeoutMs = 2500, insecure = true).body
            runCatching { JSONObject(body!!) }.getOrNull()?.takeIf { it.has("STATUS") || it.has("status") }?.let { json ->
                val value = (json.optJSONArray("ITEMS") ?: json.optJSONArray("items"))?.optJSONObject(0)
                    ?.let { it.optJSONObject("VALUE") ?: it.optJSONObject("value") }
                val model = value?.optString("MODEL_NAME")?.ifEmpty { null }
                val serial = value?.optJSONObject("SYSTEM_INFO")?.optString("SERIAL_NUMBER")?.ifEmpty { null }
                FoundTv(value?.optString("NAME")?.ifEmpty { null } ?: model?.let { "VIZIO $it" } ?: "VIZIO TV", TvKind.VIZIO, host, port, model, serial)
            }
        }
        // An Android-based Philips (or Xiaomi) is an Android TV: it is paired as one, not found twice.
        TvKind.PHILIPS -> if (isOpen(host, cc.slokker.goatremote.tv.Pairing.PORT, PROBE_MS)) null else {
            val url = if (port == PhilipsLink.SECURE_PORT) "https://$host:$port/6/system" else "http://$host:$port/6/system"
            val body = BrandHttp.call(url, timeoutMs = 2500, insecure = true).body
            runCatching { JSONObject(body!!) }.getOrNull()?.takeIf { it.has("api_version") || it.has("name") }?.let { json ->
                FoundTv(json.optString("name").ifEmpty { "Philips TV" }, TvKind.PHILIPS, host, port, json.optString("model").ifEmpty { null })
            }
        }
        TvKind.PANASONIC -> {
            val body = BrandHttp.call(LanHttp.url(host, port, "nrc/ddd.xml"), timeoutMs = 2500).body
            body?.takeIf { it.contains("Panasonic", ignoreCase = true) }?.let { xml ->
                val model = Xml.tag(xml, "modelName")
                FoundTv(Xml.tag(xml, "friendlyName") ?: model ?: "Panasonic TV", TvKind.PANASONIC, host, port,
                    Xml.tag(xml, "modelNumber") ?: model, Xml.tag(xml, "UDN")?.removePrefix("uuid:"))
            }
        }
        TvKind.XIAOMI -> if (isOpen(host, cc.slokker.goatremote.tv.Pairing.PORT, PROBE_MS)) null else {
            val reply = BrandHttp.call(LanHttp.url(host, port, "request?action=isalive"), timeoutMs = 2500)
            if (reply.status != 200) null else {
                val data = runCatching { JSONObject(reply.body!!).optJSONObject("data") }.getOrNull()
                val name = data?.optString("devicename")?.ifEmpty { null } ?: data?.optString("name")?.ifEmpty { null } ?: "Mi TV"
                FoundTv(name, TvKind.XIAOMI, host, port)
            }
        }
        // 8009 is also a Chromecast's (TLS): only a Fire TV answers this over plain HTTP.
        TvKind.FIRE_TV -> {
            val body = BrandHttp.call(LanHttp.url(host, FireTvLink.DIAL_PORT, "apps/FireTVRemote"), timeoutMs = 2500).body
            if (body?.contains("FireTVRemote") == true) FoundTv("Fire TV", TvKind.FIRE_TV, host, FireTvLink.PORT) else null
        }
        TvKind.ROKU -> {
            val body = BrandHttp.call(LanHttp.url(host, RokuLink.PORT, "query/device-info"), timeoutMs = 2500).body
            body?.takeIf { it.contains("<device-info") }?.let { info ->
                val name = Xml.tag(info, "user-device-name")?.ifEmpty { null } ?: Xml.tag(info, "friendly-device-name")
                    ?: Xml.tag(info, "model-name") ?: "Roku"
                FoundTv(name, TvKind.ROKU, host, RokuLink.PORT, Xml.tag(info, "model-name"), Xml.tag(info, "serial-number"))
            }
        }
        TvKind.SAMSUNG -> {
            val body = BrandHttp.call(LanHttp.url(host, SamsungLink.PORT, "api/v2/"), timeoutMs = 2500).body
            runCatching { JSONObject(body!!) }.getOrNull()?.let { json ->
                val device = json.optJSONObject("device")
                val name = (device?.optString("name") ?: json.optString("name")).removePrefix("[TV] ").trim()
                val id = device?.optString("id")?.ifEmpty { null } ?: json.optString("id").ifEmpty { null }
                FoundTv(name.ifEmpty { "Samsung TV" }, TvKind.SAMSUNG, host, SamsungLink.PORT,
                    device?.optString("modelName")?.ifEmpty { null }, id?.removePrefix("uuid:"))
            }
        }
        // LG says nothing before it lets the phone in: the port is all there is.
        TvKind.LG -> FoundTv("LG TV", TvKind.LG, host, LgLink.PORT)
        else -> null
    }

    private const val PARALLEL = 32
    private const val PROBE_MS = 400
}
