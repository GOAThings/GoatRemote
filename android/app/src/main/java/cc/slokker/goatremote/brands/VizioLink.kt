package cc.slokker.goatremote.brands

import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.data.TvApp
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.KeyDirection
import cc.slokker.goatremote.tv.NotPairedException
import cc.slokker.goatremote.tv.UnreachableException
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * A VIZIO SmartCast TV over its own API: HTTPS (self-signed) on port 7345, or 9000 on older firmware. The TV shows a
 * 4-digit PIN once and gives a token to keep. It doesn't list its apps: the common ones are known by their ids (from
 * pyvizio's list). It has no typing.
 */
class VizioLink(
    private val host: String,
    token: String?,
    private val port: Int = PORT,
    log: (String) -> Unit = DebugLog::add,
    /** "http" only in tests. */
    private val scheme: String = "https",
) : BrandLink(log), PinPairing {
    /** What the TV gave when it let the phone in. */
    var token: String? = token
        private set

    private val deviceId = "goatremote-" + UUID.randomUUID().toString().take(8)
    private var pairingToken: Long? = null
    private var challengeType = 1
    private var playing = false
    private var failures = 0

    private fun url(path: String) = "$scheme://$host:$port/$path"

    private suspend fun call(path: String, method: String = "GET", body: JSONObject? = null, timeoutMs: Int = 4000): BrandHttp.Reply {
        val headers = buildMap {
            token?.let { put("AUTH", it) }
            if (body != null) put("Content-Type", "application/json")
        }
        return BrandHttp.call(url(path), method, body?.toString(), headers, timeoutMs, insecure = true)
    }

    override suspend fun showPin(): Boolean {
        val reply = call("pairing/start", "PUT", JSONObject().put("DEVICE_ID", deviceId).put("DEVICE_NAME", NAME))
        val json = reply.json() ?: throw UnreachableException("no answer on $port (HTTP ${reply.status})")
        if (!json.success()) throw UnreachableException("the TV refused: ${json.result()}")
        val item = json.ci("ITEM") as? JSONObject ?: throw UnreachableException("no pairing token")
        pairingToken = item.ciLong("PAIRING_REQ_TOKEN")
        challengeType = item.ciLong("CHALLENGE_TYPE")?.toInt() ?: 1
        return true
    }

    override val keep: String? get() = token

    override suspend fun sendPin(pin: String) {
        val body = JSONObject().put("DEVICE_ID", deviceId).put("CHALLENGE_TYPE", challengeType)
            .put("RESPONSE_VALUE", pin).put("PAIRING_REQ_TOKEN", pairingToken ?: 0)
        val json = call("pairing/pair", "PUT", body).json() ?: throw UnreachableException("no answer")
        if (!json.success()) {
            log("VIZIO: pairing refused (${json.result()})")
            throw WrongPinException()
        }
        val auth = (json.ci("ITEM") as? JSONObject)?.ciString("AUTH_TOKEN") ?: throw WrongPinException()
        token = auth
    }

    override suspend fun connect() {
        if (token == null) throw NotPairedException()
        // A settings read needs the token: the TV says whether it still knows this phone.
        val reply = call("menu_native/dynamic/tv_settings/devices/current_input")
        val json = reply.json()
        when {
            reply.status == 0 -> throw UnreachableException("no answer on $port")
            reply.status == 403 || json?.result()?.contains("PAIR", ignoreCase = true) == true -> throw NotPairedException()
            json == null -> throw UnreachableException("HTTP ${reply.status}")
        }
        _state.value = _state.value.copy(vendor = "VIZIO", volumeControl = true)
        log("VIZIO: connected")
        onApps?.invoke(APPS.map { TvApp(it.id, it.name) })
        scope.launch { info() }
        scope.launch { watch() }
    }

    private suspend fun info() {
        val item = (call("state/device/deviceinfo").json()?.ci("ITEMS") as? JSONArray)?.optJSONObject(0) ?: return
        val value = item.ci("VALUE") as? JSONObject ?: return
        val model = value.ciString("MODEL_NAME") ?: (value.ci("SYSTEM_INFO") as? JSONObject)?.ciString("MODEL_NAME")
        _state.value = _state.value.copy(model = model)
    }

    /** The open app and the power every few seconds (VIZIO tells nothing by itself); three misses = gone. */
    private suspend fun watch() {
        var round = 0
        while (!closed) {
            if (round++ % 4 == 0) {
                val power = (call("state/device/power_mode").json()?.ci("ITEMS") as? JSONArray)?.optJSONObject(0)
                power?.ci("VALUE")?.let { _state.value = _state.value.copy(isOn = it.toString() == "1") }
            }
            val reply = call("app/current", timeoutMs = 3000)
            val json = reply.json()
            if (json == null) {
                if (++failures >= 3) return dropped("no answer for ${failures * WATCH_MS / 1000} s")
            } else {
                failures = 0
                val value = (json.ci("ITEM") as? JSONObject)?.ci("VALUE") as? JSONObject
                _state.value = _state.value.copy(currentApp = value?.let { appOf(it.ciLong("NAME_SPACE")?.toInt(), it.ciString("APP_ID"), it.ciString("MESSAGE")) })
            }
            delay(WATCH_MS)
        }
    }

    override fun key(key: Key, direction: KeyDirection) {
        var code = BrandKeys.vizio(key) ?: return log("VIZIO: no key for $key")
        if (key == Key.PLAY_PAUSE) {
            // VIZIO has play and pause, no toggle: the phone takes turns.
            playing = !playing
            if (!playing) code = PAUSE
        }
        val (set, number) = code.split(',').map { it.toInt() }
        val action = when (direction) {
            KeyDirection.SHORT -> "KEYPRESS"
            KeyDirection.START_LONG -> "KEYDOWN"
            KeyDirection.END_LONG -> "KEYUP"
        }
        val body = JSONObject().put("KEYLIST", JSONArray().put(JSONObject().put("CODESET", set).put("CODE", number).put("ACTION", action)))
        queue {
            val reply = call("key_command/", "PUT", body, 3000)
            if (reply.status != 200) log("VIZIO: key $code → HTTP ${reply.status}")
        }
    }

    override fun text(text: String) = log("VIZIO: no typing on this TV")

    override fun openApp(id: String) {
        val app = APPS.firstOrNull { it.id == id } ?: return log("VIZIO: unknown app $id")
        val value = JSONObject().put("NAME_SPACE", app.nameSpace).put("APP_ID", app.appId).put("MESSAGE", app.message ?: JSONObject.NULL)
        queue { call("app/launch", "PUT", JSONObject().put("VALUE", value), 4000) }
    }

    /** A known app's id ("2:4" = Prime Video); namespaces 2 and 4 are the same apps. SmartCast home is no app. */
    private fun appOf(nameSpace: Int?, appId: String?, message: String?): String? {
        if (nameSpace == null || appId == null) return null
        if (nameSpace == 4 && appId == "1" && message?.endsWith("main.html") == true) return null
        return APPS.firstOrNull { it.nameSpace == nameSpace && it.appId == appId && (it.message == null || it.message == message) }?.id
            ?: APPS.firstOrNull { it.appId == appId && it.nameSpace in SAME && nameSpace in SAME }?.id
            ?: "$nameSpace:$appId"
    }

    class App(val name: String, val nameSpace: Int, val appId: String, val message: String? = null) {
        val id: String get() = "$nameSpace:$appId" + (message?.let { "#" + it.substringAfterLast('#') } ?: "")
    }

    companion object {
        const val PORT = 7345
        const val OLD_PORT = 9000
        private const val NAME = "GoatRemote"
        private const val PAUSE = "2,2"
        private const val WATCH_MS = 3000L
        private val SAME = setOf(2, 4)

        /** The common apps' launch ids (pyvizio's apps.json, MIT). */
        val APPS = listOf(
            App("Netflix", 3, "1"),
            App("YouTube", 5, "1"),
            App("YouTube TV", 5, "3"),
            App("Prime Video", 2, "4"),
            App("Disney+", 2, "75"),
            App("Hulu", 2, "3"),
            App("Apple TV", 3, "4"),
            App("Paramount+", 2, "37"),
            App("Peacock", 2, "88"),
            App("Tubi", 2, "61"),
            App("Plex", 2, "9"),
            App("Sling TV", 2, "150"),
            App("WatchFree+", 2, "3014", "http://127.0.0.1:12345/scfs/sctv/main.html#/watchfreeplus"),
        )
    }
}

private fun BrandHttp.Reply.json(): JSONObject? = body?.let { runCatching { JSONObject(it) }.getOrNull() }

/** VIZIO's keys are upper-case on new firmware and lower-case on old: read either. */
private fun JSONObject.ci(name: String): Any? = keys().asSequence().firstOrNull { it.equals(name, ignoreCase = true) }?.let { opt(it) }
private fun JSONObject.ciString(name: String): String? = ci(name)?.takeIf { it != JSONObject.NULL }?.toString()?.ifEmpty { null }
private fun JSONObject.ciLong(name: String): Long? = ci(name)?.toString()?.toLongOrNull()
private fun JSONObject.result(): String? = (ci("STATUS") as? JSONObject)?.ciString("RESULT")
private fun JSONObject.success(): Boolean = result().equals("SUCCESS", ignoreCase = true)
