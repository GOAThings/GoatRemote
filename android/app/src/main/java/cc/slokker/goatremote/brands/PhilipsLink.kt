package cc.slokker.goatremote.brands

import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.data.TvApp
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.KeyDirection
import cc.slokker.goatremote.tv.NotPairedException
import cc.slokker.goatremote.tv.UnreachableException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * A Philips TV that isn't an Android TV (Titan OS, and the older Linux ones) over JointSpace: HTTPS on 1926 with
 * Digest sign-in after a 4-digit PIN, or plain HTTP on 1925 without one on older sets. Android-based Philips TVs are
 * Android TVs and are paired as such. What is kept: {"api", "secure", "user", "pass"} (ha-philipsjs and pylips, MIT).
 */
class PhilipsLink(
    private val host: String,
    kept: String?,
    log: (String) -> Unit = DebugLog::add,
    private val port: Int = PORT,
    private val securePort: Int = SECURE_PORT,
) : BrandLink(log), PinPairing {
    private var api = 6
    private var secure = true
    private var user: String? = null
    private var pass: String? = null
    private var timestamp: Long = 0
    private var device: JSONObject? = null
    private var playing = false
    private var failures = 0
    private val intents = ConcurrentHashMap<String, JSONObject>()
    private var digest: Digest.Challenge? = null
    private var nonceCount = 0

    init {
        kept?.let { runCatching { JSONObject(it) }.getOrNull() }?.let { k ->
            api = k.optInt("api", 6)
            secure = k.optBoolean("secure", true)
            user = k.optString("user").ifEmpty { null }
            pass = k.optString("pass").ifEmpty { null }
        }
    }

    override val keep: String?
        get() = JSONObject().put("api", api).put("secure", secure).put("user", user ?: "").put("pass", pass ?: "").toString()

    private fun url(path: String) = if (secure) "https://$host:$securePort/$api/$path" else "http://$host:$port/$api/$path"

    /** A call with the Digest sign-in when there is one: the TV's challenge is kept and reused while it lasts. */
    private suspend fun call(path: String, method: String = "GET", body: JSONObject? = null, timeoutMs: Int = 4000): BrandHttp.Reply {
        val uri = "/$api/$path"
        val headers = HashMap<String, String>()
        if (body != null) headers["Content-Type"] = "application/json"
        val signIn = user != null && pass != null
        if (signIn) digest?.let { headers["Authorization"] = Digest.header(it, user!!, pass!!, method, uri, ++nonceCount) }
        var reply = BrandHttp.call(url(path), method, body?.toString(), headers, timeoutMs, insecure = true)
        if (reply.status == 401 && signIn) {
            val challenge = Digest.parse(reply.headers["www-authenticate"]) ?: return reply
            digest = challenge
            nonceCount = 0
            headers["Authorization"] = Digest.header(challenge, user!!, pass!!, method, uri, ++nonceCount)
            reply = BrandHttp.call(url(path), method, body?.toString(), headers, timeoutMs, insecure = true)
        }
        return reply
    }

    /** Finds how the TV talks (HTTPS 1926 or HTTP 1925, API 6 or 5) from its system answer. */
    private suspend fun system(): JSONObject? {
        for ((secure, api) in listOf(true to 6, false to 6, false to 5)) {
            val url = if (secure) "https://$host:$securePort/$api/system" else "http://$host:$port/$api/system"
            val body = BrandHttp.call(url, timeoutMs = 2500, insecure = true).body ?: continue
            val json = runCatching { JSONObject(body) }.getOrNull() ?: continue
            this.secure = secure
            this.api = json.optJSONObject("api_version")?.optInt("Major", api) ?: api
            return json
        }
        return null
    }

    override suspend fun showPin(): Boolean {
        val system = system() ?: throw UnreachableException("no answer on $securePort or $port")
        val pairing = system.optJSONObject("featuring")?.optJSONObject("systemfeatures")?.optString("pairing_type")
        if (pairing != "digest_auth_pairing") {
            log("Philips: no pairing needed (API $api, ${if (secure) "HTTPS" else "HTTP"})")
            return false
        }
        secure = true
        val id = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val device = JSONObject().put("device_name", "GoatRemote").put("device_os", "Android").put("app_id", "app.id")
            .put("app_name", "GoatRemote").put("type", "native").put("id", id)
        val scope = JSONArray().put("read").put("write").put("control")
        val request = JSONObject().put("scope", scope).put("access", JSONObject().put("scope", scope)).put("device", device)
        val reply = BrandHttp.call(url("pair/request"), "POST", request.toString(), mapOf("Content-Type" to "application/json"), 5000, insecure = true)
        val json = reply.body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: throw UnreachableException("HTTP ${reply.status}")
        if (json.optString("error_id") != "SUCCESS") throw UnreachableException("the TV refused: ${json.optString("error_id")}")
        this.device = device
        timestamp = json.optLong("timestamp")
        user = id
        pass = json.optString("auth_key")
        digest = null
        return true
    }

    override suspend fun sendPin(pin: String) {
        val device = device ?: throw UnreachableException("no pairing started")
        val auth = JSONObject().put("auth_AppId", "1").put("auth_appId", "1").put("pin", pin)
            .put("auth_timestamp", timestamp).put("auth_signature", signature(timestamp, pin))
        val reply = call("pair/grant", "POST", JSONObject().put("auth", auth).put("device", device), 5000)
        val json = reply.body?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (json?.optString("error_id") != "SUCCESS") {
            log("Philips: pairing refused (HTTP ${reply.status} ${json?.optString("error_id")})")
            throw WrongPinException()
        }
    }

    override suspend fun connect() {
        val reply = call("powerstate")
        when (reply.status) {
            200 -> Unit
            401, 403 -> throw NotPairedException()
            0 -> throw UnreachableException("no answer on ${if (secure) securePort else port}")
            else -> throw UnreachableException("HTTP ${reply.status}")
        }
        power(reply.body)
        _state.value = _state.value.copy(vendor = "Philips", volumeControl = true)
        log("Philips: connected (API $api)")
        scope.launch { apps() }
        scope.launch { watch() }
    }

    private fun power(body: String?) {
        val state = body?.let { runCatching { JSONObject(it).optString("powerstate") }.getOrNull() } ?: return
        _state.value = _state.value.copy(isOn = state.equals("On", ignoreCase = true))
    }

    private suspend fun apps() {
        val list = call("applications").body?.let { runCatching { JSONObject(it).optJSONArray("applications") }.getOrNull() } ?: return
        val apps = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.mapNotNull { app ->
            val id = app.optString("id").ifEmpty { return@mapNotNull null }
            app.optJSONObject("intent")?.let { intents[id] = it }
            TvApp(id, app.optString("label").ifEmpty { id })
        }
        if (apps.isNotEmpty()) onApps?.invoke(apps.sortedBy { it.label.lowercase() })
    }

    /** Volume, power and the open app every few seconds; three misses = gone. */
    private suspend fun watch() {
        var round = 0
        while (!closed) {
            delay(WATCH_MS)
            val volume = call("audio/volume", timeoutMs = 3000)
            if (volume.status != 200) {
                if (++failures >= 3) return dropped("no answer for ${failures * WATCH_MS / 1000} s")
                continue
            }
            failures = 0
            runCatching { JSONObject(volume.body!!) }.getOrNull()?.let { v ->
                _state.value = _state.value.copy(volume = v.optInt("current"), maxVolume = v.optInt("max").takeIf { it > 0 },
                    muted = v.optBoolean("muted"))
            }
            if (++round % 3 == 0) power(call("powerstate", timeoutMs = 3000).body)
            if (intents.isNotEmpty()) {
                val current = call("activities/current", timeoutMs = 3000).body?.let { runCatching { JSONObject(it) }.getOrNull() }
                val pkg = current?.optJSONObject("component")?.optString("packageName")?.ifEmpty { null }
                _state.value = _state.value.copy(currentApp = pkg?.let { p ->
                    intents.entries.firstOrNull { it.value.optJSONObject("component")?.optString("packageName") == p }?.key
                })
            }
        }
    }

    override fun key(key: Key, direction: KeyDirection) {
        if (direction == KeyDirection.END_LONG) return
        val name = BrandKeys.philips(key) ?: return log("Philips: no key for $key")
        queue {
            val reply = call("input/key", "POST", JSONObject().put("key", name), 3000)
            if (reply.status !in 200..299) log("Philips: key $name → HTTP ${reply.status}")
        }
    }

    override fun text(text: String) = log("Philips: no typing on this TV")

    override fun openApp(id: String) {
        val intent = intents[id] ?: return log("Philips: unknown app $id")
        queue { call("activities/launch", "POST", JSONObject().put("intent", intent), 4000) }
    }

    companion object {
        const val PORT = 1925
        const val SECURE_PORT = 1926
        private const val WATCH_MS = 3000L

        /** The key every Philips TV uses to check the pairing's signature (the same in every app that pairs one). */
        private val SHARED_KEY = Base64.getDecoder().decode(
            "ZmVay1EQVFOaZhwQ4Kv81ypLAZNczV9sG4KkseXWn1NEk6cXmPKO/MCa9sryslvLCFMnNe4Z4CPXzToowvhHvA==")

        fun signature(timestamp: Long, pin: String): String {
            val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(SHARED_KEY, "HmacSHA1")) }
            return Base64.getEncoder().encodeToString(mac.doFinal((timestamp.toString() + pin).toByteArray()))
        }
    }
}

/** HTTP Digest sign-in (RFC 7616, MD5, qop=auth), the way Philips TVs ask for it. */
object Digest {
    class Challenge(val realm: String, val nonce: String, val qop: String?, val opaque: String?, val algorithm: String?)

    fun parse(header: String?): Challenge? {
        if (header == null || !header.trim().startsWith("Digest", ignoreCase = true)) return null
        val fields = Regex("(\\w+)=(?:\"([^\"]*)\"|([^,\\s]*))").findAll(header).associate {
            it.groupValues[1].lowercase() to it.groupValues[2].ifEmpty { it.groupValues[3] }
        }
        return Challenge(fields["realm"] ?: "", fields["nonce"] ?: return null, fields["qop"], fields["opaque"], fields["algorithm"])
    }

    fun header(c: Challenge, user: String, pass: String, method: String, uri: String, count: Int, cnonce: String = newCnonce()): String {
        val ha1 = md5("$user:${c.realm}:$pass")
        val ha2 = md5("$method:$uri")
        val auth = c.qop?.split(',')?.map { it.trim() }?.contains("auth") == true
        val nc = "%08x".format(count)
        val response = if (auth) md5("$ha1:${c.nonce}:$nc:$cnonce:auth:$ha2") else md5("$ha1:${c.nonce}:$ha2")
        return buildString {
            append("Digest username=\"$user\", realm=\"${c.realm}\", nonce=\"${c.nonce}\", uri=\"$uri\", response=\"$response\"")
            if (auth) append(", qop=auth, nc=$nc, cnonce=\"$cnonce\"")
            c.opaque?.let { append(", opaque=\"$it\"") }
            c.algorithm?.let { append(", algorithm=$it") }
        }
    }

    fun md5(s: String): String = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun newCnonce() = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
}
