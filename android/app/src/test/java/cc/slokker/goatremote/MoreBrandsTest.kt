package cc.slokker.goatremote

import cc.slokker.goatremote.brands.Digest
import cc.slokker.goatremote.brands.FireTvLink
import cc.slokker.goatremote.brands.PanasonicLink
import cc.slokker.goatremote.brands.PhilipsLink
import cc.slokker.goatremote.brands.VieraCrypto
import cc.slokker.goatremote.brands.VizioLink
import cc.slokker.goatremote.brands.WrongPinException
import cc.slokker.goatremote.brands.XiaomiLink
import cc.slokker.goatremote.brands.Xml
import cc.slokker.goatremote.data.TvKind
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.NotPairedException
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** VIZIO, Philips, Panasonic, Xiaomi and Fire TV: each link against a small fake TV, and the sign-in and encryption. */
class MoreBrandsTest {
    private val quiet: (String) -> Unit = { println(it) }

    /** A fake TV: [handle] answers each request (status, body); every request is recorded as "METHOD path body". */
    private class Fake(private val handle: (method: String, path: String, body: String, ex: HttpExchange) -> Pair<Int, String>) : AutoCloseable {
        val seen = LinkedBlockingQueue<String>()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
                val path = ex.requestURI.rawPath + (ex.requestURI.rawQuery?.let { "?$it" } ?: "")
                seen.add("${ex.requestMethod} $path $body".trim())
                val (status, reply) = handle(ex.requestMethod, path, body, ex)
                val bytes = reply.toByteArray()
                ex.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
            }
            start()
        }
        val port get() = server.address.port
        fun next(): String = seen.poll(3, TimeUnit.SECONDS) ?: error("nothing arrived")
        /** The next request whose line starts with [prefix] (the links also poll in the background). */
        fun next(prefix: String): String {
            while (true) {
                val line = next()
                if (line.startsWith(prefix)) return line
            }
        }
        override fun close() = server.stop(0)
    }

    @Test
    fun kinds() {
        assertEquals(TvKind.FIRE_TV, TvKind.fromSaved("firetv"))
        assertEquals("firetv", TvKind.FIRE_TV.saved)
        assertTrue(TvKind.VIZIO.usesPin && TvKind.APPLE.usesPin && !TvKind.ANDROID.usesPin && !TvKind.XIAOMI.usesPin)
    }

    // ---- VIZIO ----

    @Test
    fun vizioPairsWithThePin() = runBlocking {
        val ok = "\"STATUS\":{\"RESULT\":\"SUCCESS\"}"
        Fake { _, path, body, ex ->
            when {
                path == "/pairing/start" -> 200 to "{$ok,\"ITEM\":{\"PAIRING_REQ_TOKEN\":4321,\"CHALLENGE_TYPE\":1}}"
                path == "/pairing/pair" && body.contains("\"RESPONSE_VALUE\":\"1234\"") -> 200 to "{$ok,\"ITEM\":{\"AUTH_TOKEN\":\"Ztoken\"}}"
                path == "/pairing/pair" -> 200 to "{\"STATUS\":{\"RESULT\":\"INVALID_PARAMETER\"}}"
                ex.requestHeaders.getFirst("AUTH") != "Ztoken" -> 200 to "{\"STATUS\":{\"RESULT\":\"REQUIRES_PAIRING\"}}"
                path == "/app/current" -> 200 to "{$ok,\"ITEM\":{\"VALUE\":{\"NAME_SPACE\":4,\"APP_ID\":\"4\",\"MESSAGE\":null}}}"
                path == "/state/device/power_mode" -> 200 to "{$ok,\"ITEMS\":[{\"VALUE\":1}]}"
                else -> 200 to "{$ok}"
            }
        }.use { tv ->
            // Not paired yet: the TV says so.
            val stranger = VizioLink("127.0.0.1", "old", tv.port, quiet, "http")
            try { stranger.connect(); fail() } catch (_: NotPairedException) {}
            stranger.close()

            val wrong = VizioLink("127.0.0.1", null, tv.port, quiet, "http")
            assertTrue(wrong.showPin())
            try { wrong.sendPin("0000"); fail() } catch (_: WrongPinException) {}
            wrong.close()

            val link = VizioLink("127.0.0.1", null, tv.port, quiet, "http")
            var apps = emptyList<String>()
            link.onApps = { list -> apps = list.map { it.pkg } }
            link.showPin()
            link.sendPin("1234")
            assertEquals("Ztoken", link.keep)
            tv.seen.clear()
            link.connect()
            assertTrue("Netflix's id", "3:1" in apps)
            link.key(Key.UP)
            tv.next("PUT /key_command/").let { assertTrue(it, it.contains("\"CODESET\":3") && it.contains("\"CODE\":8") && it.contains("KEYPRESS")) }
            // Play and pause take turns.
            link.key(Key.PLAY_PAUSE)
            tv.next("PUT /key_command/").let { assertTrue(it, it.contains("\"CODESET\":2") && it.contains("\"CODE\":3")) }
            link.key(Key.PLAY_PAUSE)
            tv.next("PUT /key_command/").let { assertTrue(it, it.contains("\"CODESET\":2") && it.contains("\"CODE\":2")) }
            link.openApp("2:4")
            assertTrue(tv.next("PUT /app/launch").contains("\"APP_ID\":\"4\""))
            // Namespace 4 is the same app as 2: Prime Video.
            Thread.sleep(500)
            assertEquals("2:4", link.state.value.currentApp)
            link.close()
        }
    }

    // ---- Philips ----

    @Test
    fun digestMatchesTheRfcExample() {
        // RFC 2617, 3.5.
        val challenge = Digest.parse("Digest realm=\"testrealm@host.com\", qop=\"auth,auth-int\", nonce=\"dcd98b7102dd2f0e8b11d0f600bfb0c093\", opaque=\"5ccc069c403ebaf9f0171e9517f40e41\"")!!
        val header = Digest.header(challenge, "Mufasa", "Circle Of Life", "GET", "/dir/index.html", 1, "0a4f113b")
        assertTrue(header, header.contains("response=\"6629fae49393a05397450978507c4ef1\""))
        assertTrue(header.contains("nc=00000001") && header.contains("opaque=\"5ccc069c403ebaf9f0171e9517f40e41\""))
    }

    @Test
    fun philipsSignatureIsBase64OfTheHmac() {
        val signature = PhilipsLink.signature(1234567, "5678")
        assertEquals(20, Base64.getDecoder().decode(signature).size)
    }

    @Test
    fun philipsWithoutPairing() = runBlocking {
        Fake { method, path, _, _ ->
            when (path) {
                "/6/system" -> 200 to "{\"name\":\"Living room\",\"api_version\":{\"Major\":6}}"
                "/6/powerstate" -> 200 to "{\"powerstate\":\"On\"}"
                "/6/audio/volume" -> 200 to "{\"current\":12,\"max\":60,\"muted\":false}"
                else -> if (method == "POST") 200 to "" else 404 to ""
            }
        }.use { tv ->
            val link = PhilipsLink("127.0.0.1", null, quiet, port = tv.port, securePort = 1)
            assertEquals(false, link.showPin())
            val kept = JSONObject(link.keep!!)
            assertEquals(false, kept.getBoolean("secure"))
            val again = PhilipsLink("127.0.0.1", link.keep, quiet, port = tv.port, securePort = 1)
            again.connect()
            assertEquals(true, again.state.value.isOn)
            again.key(Key.UP)
            assertEquals("POST /6/input/key {\"key\":\"CursorUp\"}", tv.next("POST /6/input/key"))
            again.close()
            link.close()
        }
    }

    // ---- Panasonic ----

    @Test
    fun vieraEncryptionRoundTrip() {
        val keys = VieraCrypto.sessionKeys(Base64.getEncoder().encodeToString(ByteArray(16) { it.toByte() }))
        val text = "<X_SessionId>7</X_SessionId><X_SequenceNumber>00000002</X_SequenceNumber>"
        assertEquals(text, VieraCrypto.decrypt(VieraCrypto.encrypt(text, keys), keys))
        // A text that fills its blocks exactly (12 + 4 + 16 bytes): no zeros before the HMAC.
        assertEquals("0123456789abcdef", VieraCrypto.decrypt(VieraCrypto.encrypt("0123456789abcdef", keys), keys))
        // The session key is the keyword's bytes swapped in pairs.
        assertEquals(listOf<Byte>(2, 3, 0, 1, 6, 7, 4, 5), keys.key.take(8))
        assertEquals(32, keys.hmacKey.size)
    }

    /** An encrypted Panasonic: PIN pairing, the session, and a key inside X_EncryptedCommand (the fake TV decrypts). */
    @Test
    fun panasonicEncrypted() = runBlocking {
        val challenge = ByteArray(16) { (it * 7 + 3).toByte() }
        val keyword = Base64.getEncoder().encodeToString(ByteArray(16) { (it * 11 + 1).toByte() })
        val commands = LinkedBlockingQueue<String>()
        Fake { _, path, body, ex ->
            val action = ex.requestHeaders.getFirst("SOAPACTION").orEmpty().substringAfter('#').trim('"')
            fun soap(inner: String) = 200 to "<s:Envelope><s:Body><u:${action}Response>$inner</u:${action}Response></s:Body></s:Envelope>"
            when {
                path == "/nrc/sdd_0.xml" -> 200 to "<actionList><action><name>X_GetEncryptSessionId</name></action></actionList>"
                action == "X_DisplayPinCode" -> soap("<X_ChallengeKey>${Base64.getEncoder().encodeToString(challenge)}</X_ChallengeKey>")
                action == "X_RequestAuth" -> {
                    val keys = VieraCrypto.pinKeys(challenge)
                    val pin = Xml.tag(VieraCrypto.decrypt(Xml.tag(body, "X_AuthInfo")!!, keys), "X_PinCode")
                    if (pin != "4321") 500 to "<errorCode>600</errorCode>"
                    else soap("<X_AuthResult>${VieraCrypto.encrypt("<X_ApplicationId>APP1</X_ApplicationId><X_Keyword>$keyword</X_Keyword>", keys)}</X_AuthResult>")
                }
                action == "X_GetEncryptSessionId" -> {
                    val keys = VieraCrypto.sessionKeys(keyword)
                    assertEquals("APP1", Xml.tag(VieraCrypto.decrypt(Xml.tag(body, "X_EncInfo")!!, keys), "X_ApplicationId"))
                    soap("<X_EncResult>${VieraCrypto.encrypt("<X_SessionId>77</X_SessionId>", keys)}</X_EncResult>")
                }
                action == "X_EncryptedCommand" -> {
                    val keys = VieraCrypto.sessionKeys(keyword)
                    commands.add(VieraCrypto.decrypt(Xml.tag(body, "X_EncInfo")!!, keys))
                    soap("<X_EncResult>${VieraCrypto.encrypt("<X_Result>ok</X_Result>", keys)}</X_EncResult>")
                }
                action == "GetVolume" -> soap("<CurrentVolume>20</CurrentVolume>")
                else -> soap("")
            }
        }.use { tv ->
            val wrong = PanasonicLink("127.0.0.1", null, tv.port, quiet)
            assertTrue(wrong.showPin())
            try { wrong.sendPin("0000"); fail() } catch (_: WrongPinException) {}
            wrong.close()

            val link = PanasonicLink("127.0.0.1", null, tv.port, quiet)
            assertTrue(link.showPin())
            link.sendPin("4321")
            assertEquals("APP1\n$keyword", link.keep)
            val paired = PanasonicLink("127.0.0.1", link.keep, tv.port, quiet)
            paired.connect()
            paired.key(Key.VOLUME_UP)
            // The apps list goes first (also encrypted), then the key, numbered after it.
            val key = generateSequence { commands.poll(3, TimeUnit.SECONDS) }.first { it.contains("X_SendKey") }
            assertTrue(key, key.contains("<X_SessionId>77</X_SessionId>") && key.contains("<X_KeyEvent>NRC_VOLUP-ONOFF</X_KeyEvent>"))
            paired.close()
            link.close()

            // A set that forgot the phone: no session, so it asks to pair again.
            val forgotten = PanasonicLink("127.0.0.1", "APP1\n" + Base64.getEncoder().encodeToString(ByteArray(16)), tv.port, quiet)
            try { forgotten.connect(); fail() } catch (_: Exception) {}
            forgotten.close()
        }
    }

    // ---- Xiaomi ----

    @Test
    fun xiaomi() = runBlocking {
        Fake { _, path, _, _ ->
            when {
                path.startsWith("/controller?action=getinstalledapp") ->
                    200 to "{\"data\":{\"AppInfo\":[{\"PackageName\":\"com.netflix.ninja\",\"AppName\":\"Netflix\"}]}}"
                else -> 200 to "{\"status\":0}"
            }
        }.use { tv ->
            val link = XiaomiLink("127.0.0.1", tv.port, quiet)
            var apps = emptyList<String>()
            link.onApps = { list -> apps = list.map { it.pkg } }
            link.connect()
            link.key(Key.CENTER)
            assertEquals("GET /controller?action=keyevent&keycode=enter", tv.next("GET /controller?action=keyevent"))
            link.text("a")
            assertEquals("GET /controller?action=keyevent&keycode=a", tv.next("GET /controller?action=keyevent"))
            link.openApp("com.netflix.ninja")
            assertEquals("GET /controller?action=startapp&type=packagename&packagename=com.netflix.ninja", tv.next("GET /controller?action=startapp"))
            assertEquals(listOf("com.netflix.ninja"), apps)
            link.close()
        }
    }

    // ---- Fire TV ----

    @Test
    fun fireTvPairsAndPresses() = runBlocking {
        var verifies = 0
        Fake { _, path, body, ex ->
            val token = ex.requestHeaders.getFirst("X-Client-Token")
            when {
                ex.requestHeaders.getFirst("X-Api-Key") != "0987654321" && !path.startsWith("/apps/") -> 403 to "{\"description\":\"missing api key\"}"
                path == "/apps/FireTVRemote" -> 201 to ""
                path == "/v1/FireTV/pin/display" -> 200 to "{\"description\":\"OK\"}"
                // The first answer is "OK" (not yet), then the token.
                path == "/v1/FireTV/pin/verify" && body.contains("\"2468\"") -> 200 to if (verifies++ == 0) "{\"description\":\"OK\"}" else "{\"description\":\"tok42\"}"
                path == "/v1/FireTV/pin/verify" -> 400 to "{\"description\":\"wrong\"}"
                token != "tok42" -> 403 to "{\"description\":\"missing client token\"}"
                path == "/v1/FireTV" -> 200 to "{\"isVolumeControlsSupported\":false}"
                path == "/v1/FireTV/appsV2" -> 200 to "[{\"appId\":\"com.netflix.ninja\",\"name\":\"Netflix\",\"isInstalled\":true}]"
                else -> 200 to "{\"description\":\"OK\"}"
            }
        }.use { tv ->
            fun link(token: String?) = FireTvLink("127.0.0.1", token, quiet, port = tv.port, dialPort = tv.port, scheme = "http")
            val stranger = link("nope")
            try { stranger.connect(); fail() } catch (_: NotPairedException) {}
            stranger.close()

            val wrong = link(null)
            wrong.showPin()
            try { wrong.sendPin("1111"); fail() } catch (_: WrongPinException) {}
            wrong.close()

            val pairing = link(null)
            assertTrue(pairing.showPin())
            pairing.sendPin("2468")
            assertEquals("tok42", pairing.keep)
            pairing.close()

            val remote = link("tok42")
            remote.connect()
            remote.key(Key.UP)
            assertEquals("POST /v1/FireTV?action=dpad_up", tv.next("POST /v1/FireTV?action"))
            remote.key(Key.PLAY_PAUSE)
            assertEquals("POST /v1/media?action=play", tv.next("POST /v1/media"))
            remote.text("hi")
            assertEquals("POST /v1/FireTV/text {\"text\":\"h\"}", tv.next("POST /v1/FireTV/text"))
            assertEquals("POST /v1/FireTV/text {\"text\":\"i\"}", tv.next("POST /v1/FireTV/text"))
            Thread.sleep(300)
            assertEquals(false, remote.state.value.volumeControl)
            remote.close()
        }
    }
}
