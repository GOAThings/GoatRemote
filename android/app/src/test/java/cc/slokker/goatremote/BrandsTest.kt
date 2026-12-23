package cc.slokker.goatremote

import cc.slokker.goatremote.brands.BrandKeys
import cc.slokker.goatremote.brands.BrandScan
import cc.slokker.goatremote.brands.PortProbe
import cc.slokker.goatremote.brands.BrandText
import cc.slokker.goatremote.brands.LgLink
import cc.slokker.goatremote.brands.RokuLink
import cc.slokker.goatremote.brands.SamsungLink
import cc.slokker.goatremote.brands.Xml
import cc.slokker.goatremote.data.FoundTv
import cc.slokker.goatremote.data.SavedTv
import cc.slokker.goatremote.data.TvKind
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.KeyDirection
import cc.slokker.goatremote.tv.NotPairedException
import com.sun.net.httpserver.HttpServer
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The other brands: the key names, typing, the scan's addresses, and each link against a small fake TV. */
class BrandsTest {
    private val quiet: (String) -> Unit = { println(it) }

    @Test
    fun keys() {
        assertEquals("Select", BrandKeys.roku(Key.CENTER))
        assertEquals("Lit_7", BrandKeys.roku(Key.NUM7))
        assertEquals("KEY_VOLUP", BrandKeys.samsung(Key.VOLUME_UP))
        assertEquals("KEY_0", BrandKeys.samsung(Key.NUM0))
        assertEquals("ENTER", BrandKeys.lg(Key.CENTER))
        assertEquals("9", BrandKeys.lg(Key.NUM9))
        // A key a brand has no name for is left out, never sent as another.
        assertNull(BrandKeys.lg(Key.INPUT))
        assertNull(BrandKeys.samsung(Key.DELETE))
    }

    /** The tables are the same on the iPhone (BrandKeys.swift): contracts/brand-keys.json. */
    @Test
    fun keysContract() {
        val json = Contracts.obj("brand-keys.json")
        for ((brand, table) in listOf(
            "roku" to BrandKeys::roku, "samsung" to BrandKeys::samsung, "lg" to BrandKeys::lg, "vizio" to BrandKeys::vizio,
            "philips" to BrandKeys::philips, "panasonic" to BrandKeys::panasonic, "xiaomi" to BrandKeys::xiaomi, "fireTv" to BrandKeys::fireTv,
        )) {
            val expected = json.getJSONObject(brand)
            for (key in Key.entries) {
                assertEquals("$brand ${key.id}", expected.optString(key.id).ifEmpty { null }, table(key))
            }
        }
    }

    @Test
    fun text() {
        assertEquals(BrandText.Edit(0, "abc"), BrandText.edit("", "abc"))
        assertEquals(BrandText.Edit(1, "d"), BrandText.edit("abc", "abd"))
        assertEquals(BrandText.Edit(2, ""), BrandText.edit("abc", "a"))
        // An emoji is one character to delete.
        assertEquals(BrandText.Edit(1, ""), BrandText.edit("a😀", "a"))
    }

    @Test
    fun hosts() {
        val hosts = BrandScan.hosts("192.168.1.20", 24)
        assertEquals(253, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        assertTrue("192.168.1.20" !in hosts)
        // A bigger network is cut to the phone's /24.
        assertEquals(253, BrandScan.hosts("10.0.5.9", 16).size)
        assertEquals(listOf("10.0.0.2"), BrandScan.hosts("10.0.0.1", 30))
        assertEquals(emptyList<String>(), BrandScan.hosts("nope", 24))
        // Wi-Fi and a cable on the same network: each address is asked once, and never the phone's own two.
        val both = BrandScan.hosts(listOf("192.168.1.20" to 24, "192.168.1.30" to 24))
        assertEquals(252, both.size)
        assertEquals(252, both.toSet().size)
        assertTrue("192.168.1.20" !in both && "192.168.1.30" !in both)
        assertEquals(emptyList<String>(), BrandScan.hosts(emptyList()))
    }

    /** Of many ports asked together, the ones that answer; a whole batch takes the time limit at most. */
    @Test
    fun portProbe() {
        java.net.ServerSocket(0).use { tv ->
            val closed = java.net.ServerSocket(0).use { it.localPort }
            val here = PortProbe.Target("127.0.0.1", tv.localPort)
            assertEquals(listOf(here), PortProbe.answering(listOf(PortProbe.Target("127.0.0.1", closed), here), 2000))
            assertEquals(emptyList<PortProbe.Target>(), PortProbe.answering(emptyList(), 2000))
            // 192.0.2.x is nobody's (kept for examples): no answer, so the limit counts.
            val start = System.nanoTime()
            val many = (1..30).map { PortProbe.Target("192.0.2.$it", 8060) } + here
            assertEquals(listOf(here), PortProbe.answering(many, 300))
            assertTrue((System.nanoTime() - start) / 1_000_000 < 1500)
        }
    }

    @Test
    fun ids() {
        assertEquals("roku:X123", FoundTv("Living room", TvKind.ROKU, "192.168.1.9", 8060, brandId = "X123").id)
        assertEquals("lg:192.168.1.9", FoundTv("LG TV", TvKind.LG, "192.168.1.9", 3000).id)
        val saved = SavedTv("samsung:abc", "Samsung", "192.168.1.9", TvKind.SAMSUNG)
        assertEquals(saved, SavedTv.fromJson(saved.toJson()))
        assertEquals("samsung", saved.toJson().getString("kind"))
        // TVs saved before there were kinds are Android TVs; a kind from a newer app is too, rather than lost.
        assertEquals(TvKind.ANDROID, TvKind.fromSaved(null))
        assertEquals(TvKind.ANDROID, TvKind.fromSaved("hologram"))
    }

    @Test
    fun xml() {
        val info = "<device-info><user-device-name>Sala &amp; Co</user-device-name><model-name>Roku Ultra</model-name>" +
            "<power-mode>PowerOn</power-mode></device-info>"
        assertEquals("Sala & Co", Xml.tag(info, "user-device-name"))
        assertEquals("12", Xml.attribute("<active-app><app id=\"12\" type=\"appl\">Netflix</app></active-app>", "app", "id"))
        val apps = Xml.elements("<apps><app id=\"12\" type=\"appl\">Netflix</app><app id=\"837\">YouTube</app></apps>", "app")
        assertEquals(listOf("12" to "Netflix", "837" to "YouTube"), apps.map { it.first["id"] to it.second })
    }

    // ---- Roku ----

    @Test
    fun roku() = runBlocking {
        val posts = LinkedBlockingQueue<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        fun reply(body: String) = { ex: com.sun.net.httpserver.HttpExchange ->
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/query/device-info", reply("<device-info><model-name>Roku Express</model-name><power-mode>PowerOn</power-mode></device-info>"))
        server.createContext("/query/active-app", reply("<active-app><app id=\"12\">Netflix</app></active-app>"))
        server.createContext("/query/apps", reply("<apps><app id=\"12\">Netflix</app></apps>"))
        server.createContext("/") { ex ->
            posts.add(ex.requestMethod + " " + ex.requestURI.rawPath)
            ex.sendResponseHeaders(200, -1)
            ex.close()
        }
        server.start()
        val link = RokuLink("127.0.0.1", server.address.port, quiet)
        var apps = emptyList<String>()
        link.onApps = { list -> apps = list.map { it.pkg } }
        try {
            link.connect()
            assertEquals("Roku Express", link.state.value.model)
            assertEquals(true, link.state.value.isOn)
            link.key(Key.UP)
            link.key(Key.RIGHT, KeyDirection.START_LONG)
            link.key(Key.RIGHT, KeyDirection.END_LONG)
            link.text("a b")
            link.text("a")
            link.openApp("12")
            val expected = listOf("POST /keypress/Up", "POST /keydown/Right", "POST /keyup/Right", "POST /keypress/Lit_a",
                "POST /keypress/Lit_%20", "POST /keypress/Lit_b", "POST /keypress/Backspace", "POST /keypress/Backspace",
                "POST /launch/12")
            assertEquals(expected, List(expected.size) { posts.poll(3, TimeUnit.SECONDS) })
            assertEquals(listOf("12"), apps)
        } finally {
            link.close()
            server.stop(0)
        }
    }

    // ---- Samsung ----

    @Test
    fun samsungPairsAndKeepsTheToken() = runBlocking {
        FakeWs { path, ws ->
            assertTrue(path, path.startsWith("/api/v2/channels/samsung.remote.control?name="))
            if (!path.contains("token=")) {
                ws.send("""{"event":"ms.channel.connect","data":{"id":"x","token":"T42"}}""")
            } else {
                ws.send("""{"event":"ms.channel.connect","data":{"id":"x"}}""")
            }
            ws.receiveAll()
        }.use { tv ->
            val link = SamsungLink("127.0.0.1", null, port = tv.port, securePort = closedPort(), log = quiet)
            link.connect()
            assertEquals("T42", link.token)
            link.key(Key.VOLUME_UP)
            link.key(Key.LEFT, KeyDirection.START_LONG)
            link.text("hi")
            val first = JSONObject(tv.messages.poll(3, TimeUnit.SECONDS)!!)
            // The app list is asked as soon as it connects.
            assertEquals("ed.installedApp.get", first.getJSONObject("params").getString("event"))
            val key = JSONObject(tv.messages.poll(3, TimeUnit.SECONDS)!!).getJSONObject("params")
            assertEquals("Click", key.getString("Cmd"))
            assertEquals("KEY_VOLUP", key.getString("DataOfCmd"))
            val press = JSONObject(tv.messages.poll(3, TimeUnit.SECONDS)!!).getJSONObject("params")
            assertEquals("Press", press.getString("Cmd"))
            val text = JSONObject(tv.messages.poll(3, TimeUnit.SECONDS)!!).getJSONObject("params")
            assertEquals("SendInputString", text.getString("TypeOfRemote"))
            assertEquals("hi", String(Base64.getDecoder().decode(text.getString("Cmd"))))
            link.close()
            // Next time the token goes with it, and the TV lets it in at once.
            val again = SamsungLink("127.0.0.1", "T42", port = tv.port, securePort = closedPort(), log = quiet)
            again.connect()
            assertEquals("T42", again.token)
            again.close()
            assertTrue(tv.paths.last(), tv.paths.last().contains("token=T42"))
        }
    }

    @Test
    fun samsungRefused() = runBlocking {
        FakeWs { _, ws ->
            ws.send("""{"event":"ms.channel.unauthorized"}""")
            ws.receiveAll()
        }.use { tv ->
            val link = SamsungLink("127.0.0.1", null, port = tv.port, securePort = closedPort(), log = quiet)
            try {
                link.connect()
                fail("connected")
            } catch (e: NotPairedException) {
            } finally {
                link.close()
            }
        }
    }

    // ---- LG ----

    @Test
    fun lgRegistersAndPresses() = runBlocking {
        lateinit var pointerPort: () -> Int
        val buttons = LinkedBlockingQueue<String>()
        val pointer = FakeWs { _, ws -> while (true) buttons.add(ws.receive() ?: break) }
        pointerPort = { pointer.port }
        FakeWs { _, ws ->
            while (true) {
                val message = JSONObject(ws.receive() ?: break)
                val id = message.optString("id")
                when (message.optString("type")) {
                    "register" -> {
                        val known = message.getJSONObject("payload").optString("client-key")
                        if (known.isEmpty()) ws.send("""{"type":"response","id":"$id","payload":{"pairingType":"PROMPT"}}""")
                        ws.send("""{"type":"registered","id":"$id","payload":{"client-key":"K9"}}""")
                    }
                    "subscribe" -> if (message.getString("uri") == "ssap://audio/getVolume") {
                        ws.send("""{"type":"response","id":"$id","payload":{"volumeStatus":{"volume":12,"muteStatus":false}}}""")
                    }
                    "request" -> when (message.getString("uri")) {
                        "ssap://com.webos.service.networkinput/getPointerInputSocket" ->
                            ws.send("""{"type":"response","id":"$id","payload":{"socketPath":"ws://127.0.0.1:${pointerPort()}/pointer"}}""")
                        else -> ws.send("""{"type":"response","id":"$id","payload":{"returnValue":true}}""")
                    }
                }
            }
        }.use { tv ->
            pointer.use {
                val link = LgLink("127.0.0.1", null, port = tv.port, securePort = closedPort(), log = quiet)
                link.connect()
                assertEquals("K9", link.clientKey)
                // The pointer socket opens right after.
                val deadline = System.currentTimeMillis() + 3000
                while (link.state.value.volume == null && System.currentTimeMillis() < deadline) Thread.sleep(20)
                assertEquals(12, link.state.value.volume)
                Thread.sleep(300)
                link.key(Key.UP)
                link.key(Key.NUM5)
                assertEquals("type:button\nname:UP\n\n", buttons.poll(3, TimeUnit.SECONDS))
                assertEquals("type:button\nname:5\n\n", buttons.poll(3, TimeUnit.SECONDS))
                link.close()
            }
        }
    }

    @Test
    fun lgDenied() = runBlocking {
        FakeWs { _, ws ->
            val message = JSONObject(ws.receive() ?: return@FakeWs)
            ws.send("""{"type":"error","id":"${message.optString("id")}","error":"403 User denied access"}""")
            ws.receiveAll()
        }.use { tv ->
            val link = LgLink("127.0.0.1", null, port = tv.port, securePort = closedPort(), log = quiet)
            try {
                link.connect()
                fail("connected")
            } catch (e: NotPairedException) {
            } finally {
                link.close()
            }
        }
    }

    private fun closedPort(): Int = ServerSocket(0).use { it.localPort }
}

/**
 * A WebSocket server for the tests: each connection runs [serve] with the path asked for and the socket. What the
 * phone sends is in [messages] when [serve] calls receiveAll.
 */
class FakeWs(private val serve: (String, Conn) -> Unit) : AutoCloseable {
    private val server = ServerSocket(0)
    val port: Int get() = server.localPort
    val messages = LinkedBlockingQueue<String>()
    val paths = CopyOnWriteArrayList<String>()

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    runCatching {
                        val conn = Conn(socket, messages)
                        val path = conn.handshake()
                        paths.add(path)
                        serve(path, conn)
                    }
                    runCatching { socket.close() }
                }
            }
        }
    }

    override fun close() = server.close()

    class Conn(private val socket: Socket, private val messages: LinkedBlockingQueue<String>) {
        private val input: InputStream = socket.getInputStream()
        private val output: OutputStream = socket.getOutputStream()

        fun handshake(): String {
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) head.append(input.read().also { if (it < 0) error("closed") }.toChar())
            val lines = head.lines()
            val key = lines.first { it.startsWith("Sec-WebSocket-Key:") }.substringAfter(':').trim()
            val accept = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
            output.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
            return lines.first().split(' ')[1]
        }

        fun send(text: String) {
            val bytes = text.toByteArray()
            val frame = java.io.ByteArrayOutputStream()
            frame.write(0x81)
            if (bytes.size < 126) frame.write(bytes.size) else {
                frame.write(126); frame.write(bytes.size shr 8); frame.write(bytes.size and 0xFF)
            }
            frame.write(bytes)
            synchronized(this) { output.write(frame.toByteArray()); output.flush() }
        }

        /** The next text message from the phone (null when it closed). */
        fun receive(): String? {
            while (true) {
                val b0 = input.read()
                if (b0 < 0) return null
                val b1 = input.read()
                var length = b1 and 0x7F
                if (length == 126) length = (input.read() shl 8) or input.read()
                val mask = ByteArray(4) { input.read().toByte() }
                val payload = ByteArray(length) { (input.read() xor mask[it % 4].toInt()).toByte() }
                when (b0 and 0x0F) {
                    8 -> return null
                    1 -> return String(payload)
                }
            }
        }

        fun receiveAll() {
            while (true) messages.add(receive() ?: return)
        }
    }
}
