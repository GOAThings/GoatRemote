package cc.slokker.goatremote.brands

import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.data.LanHttp
import cc.slokker.goatremote.data.TvApp
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.KeyDirection
import cc.slokker.goatremote.tv.NotPairedException
import cc.slokker.goatremote.tv.UnreachableException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * An Amazon Fire TV over the API of Amazon's own Fire TV app: HTTPS (self-signed) on port 8080, a fixed API key, and
 * a client token the TV gives once its 4-digit PIN is typed. Nothing to switch on in the TV's settings. A Fire TV
 * that went idle closes 8080 and is woken over DIAL on 8009. (Firehose Remote's protocol notes, which were checked on
 * real Fire TVs.)
 */
class FireTvLink(
    private val host: String,
    token: String?,
    log: (String) -> Unit = DebugLog::add,
    private val port: Int = PORT,
    private val dialPort: Int = DIAL_PORT,
    /** "http" only in tests. */
    private val scheme: String = "https",
) : BrandLink(log), PinPairing {
    var token: String? = token
        private set

    private val icons = ConcurrentHashMap<String, String>()
    private var failures = 0

    override val keep: String? get() = token

    private fun url(path: String) = "$scheme://$host:$port/$path"

    private suspend fun call(path: String, method: String = "POST", body: JSONObject? = null, timeoutMs: Int = 4000): BrandHttp.Reply {
        val headers = buildMap {
            put("X-Api-Key", API_KEY)
            put("Content-Type", "application/json")
            token?.let { put("X-Client-Token", it) }
        }
        return BrandHttp.call(url(path), method, body?.toString() ?: if (method == "POST") "" else null, headers, timeoutMs, insecure = true)
    }

    /** Wakes a sleeping Fire TV (DIAL on 8009, which answers while it sleeps). */
    suspend fun wake() {
        BrandHttp.call(LanHttp.url(host, dialPort, "apps/FireTVRemote"), "POST", "", timeoutMs = 3000)
    }

    override suspend fun showPin(): Boolean {
        wake()
        var reply = call("v1/FireTV/pin/display", body = JSONObject().put("friendlyName", "GoatRemote"), timeoutMs = 6000)
        if (reply.status == 0) {
            delay(WAKE_MS)
            reply = call("v1/FireTV/pin/display", body = JSONObject().put("friendlyName", "GoatRemote"), timeoutMs = 6000)
        }
        if (reply.status !in 200..299) throw UnreachableException(if (reply.status == 0) "no answer on $port" else "HTTP ${reply.status}")
        return true
    }

    /** The token comes back as the "description"; "OK" means not yet (asked again, up to three times). */
    override suspend fun sendPin(pin: String) {
        repeat(4) { attempt ->
            val reply = call("v1/FireTV/pin/verify", body = JSONObject().put("pin", pin), timeoutMs = 6000)
            if (reply.status !in 200..299) {
                log("Fire TV: PIN refused (HTTP ${reply.status})")
                throw WrongPinException()
            }
            val description = reply.body?.let { runCatching { JSONObject(it).optString("description") }.getOrNull() }
            if (!description.isNullOrEmpty() && description != "OK") {
                token = description
                return
            }
            if (attempt < 3) delay(1000)
        }
        throw WrongPinException()
    }

    override suspend fun connect() {
        if (token == null) throw NotPairedException()
        var reply = call("v1/FireTV/status", "GET", timeoutMs = 4000)
        if (reply.status == 0) {
            log("Fire TV: no answer, waking it")
            wake()
            delay(WAKE_MS)
            reply = call("v1/FireTV/status", "GET", timeoutMs = 5000)
        }
        when (reply.status) {
            in 200..299 -> Unit
            401, 403 -> throw NotPairedException()
            0 -> throw UnreachableException("no answer on $port")
            else -> throw UnreachableException("HTTP ${reply.status}")
        }
        _state.value = _state.value.copy(vendor = "Amazon", isOn = true)
        log("Fire TV: connected")
        scope.launch { capabilities() }
        scope.launch { apps() }
        scope.launch { watch() }
    }

    /** Some Fire TVs can't change the TV's volume: the device says so, and only an explicit no hides the keys. */
    private suspend fun capabilities() {
        val json = call("v1/FireTV", "GET").body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        if (json.has("isVolumeControlsSupported")) {
            _state.value = _state.value.copy(volumeControl = json.optBoolean("isVolumeControlsSupported", true))
        }
    }

    private suspend fun apps() {
        val body = call("v1/FireTV/appsV2", "GET", timeoutMs = 6000).body ?: return
        val list = runCatching { JSONArray(body) }.getOrNull() ?: return
        val apps = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.mapNotNull { app ->
            if (app.has("isInstalled") && !app.optBoolean("isInstalled")) return@mapNotNull null
            val id = app.optString("appId").ifEmpty { return@mapNotNull null }
            app.optString("tvIconArt").ifEmpty { null }?.let { icons[id] = it }
            TvApp(id, app.optString("name").ifEmpty { id })
        }.distinctBy { it.pkg }
        if (apps.isNotEmpty()) onApps?.invoke(apps)
    }

    override fun iconUrl(id: String): String? = icons[id]?.takeIf { it.startsWith("http") }

    private suspend fun watch() {
        while (!closed) {
            delay(WATCH_MS)
            val reply = call("v1/FireTV/status", "GET", timeoutMs = 4000)
            // An idle Fire TV closes the port: that is the end of this connection (the remote connects again, waking it).
            if (reply.status == 0) {
                if (++failures >= 3) return dropped("no answer for ${failures * WATCH_MS / 1000} s")
            } else {
                failures = 0
            }
        }
    }

    override fun key(key: Key, direction: KeyDirection) {
        val action = BrandKeys.fireTv(key) ?: return log("Fire TV: no key for $key")
        when {
            action == "media:play" -> if (direction != KeyDirection.END_LONG) post("v1/media?action=play")
            action.startsWith("media:") -> if (direction != KeyDirection.END_LONG) {
                val body = JSONObject().put("direction", action.removePrefix("media:")).put("durationInSeconds", "10").put("speed", "1")
                post("v1/media?action=scan", body)
            }
            // A held OK is the TV's long press: down now, up when let go. Arrows are never left held (the TV would
            // keep scrolling if the phone went away): a hold is repeated presses.
            action == "select" && direction != KeyDirection.SHORT ->
                post("v1/FireTV?action=select", JSONObject().put("keyActionType", if (direction == KeyDirection.START_LONG) "keyDown" else "keyUp"))
            direction == KeyDirection.END_LONG -> Unit
            else -> post("v1/FireTV?action=$action")
        }
    }

    private var typed = ""

    override fun startTyping() {
        typed = ""
    }

    /** One request per letter, as Amazon's app does; there is no delete. */
    override fun text(text: String) {
        val edit = BrandText.edit(typed, text)
        typed = text
        if (edit.deletes > 0) log("Fire TV: can't delete from the phone")
        edit.insert.codePoints().forEach { post("v1/FireTV/text", JSONObject().put("text", String(Character.toChars(it)))) }
    }

    override fun openApp(id: String) = post("v1/FireTV/app/" + URLEncoder.encode(id, "UTF-8"))

    private fun post(path: String, body: JSONObject? = null) = queue {
        val reply = call(path, body = body, timeoutMs = 3000)
        if (reply.status !in 200..299) log("Fire TV: $path → HTTP ${reply.status}")
    }

    companion object {
        const val PORT = 8080
        const val DIAL_PORT = 8009
        /** The same on every Fire TV; the client token is what lets the phone in. */
        private const val API_KEY = "0987654321"
        private const val WATCH_MS = 4000L
        private const val WAKE_MS = 3000L
    }
}
