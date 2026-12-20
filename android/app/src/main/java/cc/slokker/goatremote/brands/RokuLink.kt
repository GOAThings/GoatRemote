package cc.slokker.goatremote.brands

import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.Strings
import cc.slokker.goatremote.data.LanHttp
import cc.slokker.goatremote.data.TvApp
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.KeyDirection
import cc.slokker.goatremote.tv.UnreachableException
import java.net.URLEncoder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A Roku (sticks, boxes and Roku TVs) over its External Control Protocol: plain HTTP on port 8060, no pairing. The
 * Roku must allow it: Settings → System → Advanced system settings → Control by mobile apps (on by default).
 */
class RokuLink(
    private val host: String,
    private val port: Int = PORT,
    log: (String) -> Unit = DebugLog::add,
) : BrandLink(log) {
    private fun url(path: String) = LanHttp.url(host, port, path)

    /** What was typed so far (Roku has no text field to read back). */
    private var typed = ""
    private var failures = 0

    override suspend fun connect() {
        val info = BrandHttp.call(url("query/device-info"), timeoutMs = 4000)
        when (info.status) {
            200 -> Unit
            403 -> throw UnreachableException(Strings.rokuAllowControl)
            0 -> throw UnreachableException("no answer on $port")
            else -> throw UnreachableException("HTTP ${info.status}")
        }
        apply(info.body.orEmpty())
        log("Roku: connected (${_state.value.model ?: "?"})")
        scope.launch { watch() }
        scope.launch { loadApps() }
    }

    private fun apply(deviceInfo: String) {
        val power = Xml.tag(deviceInfo, "power-mode")
        _state.value = _state.value.copy(
            // "PowerOn"; a Roku TV in standby says "DisplayOff", "Ready" or "Headless".
            isOn = power?.let { it == "PowerOn" },
            model = Xml.tag(deviceInfo, "model-name"),
            vendor = Xml.tag(deviceInfo, "vendor-name"),
            // Only Roku TVs have their own speakers' volume; the keys work on every Roku through HDMI-CEC.
            volumeControl = true,
        )
    }

    /** Asks for the open app every few seconds (Roku tells nothing by itself); three misses in a row = gone. */
    private suspend fun watch() {
        var round = 0
        while (!closed) {
            delay(WATCH_MS)
            val app = BrandHttp.call(url("query/active-app"), timeoutMs = 3000)
            if (app.status != 200) {
                if (++failures >= 3) return dropped("no answer for ${failures * WATCH_MS / 1000} s")
                continue
            }
            failures = 0
            val id = Xml.attribute(app.body.orEmpty(), "app", "id")
            _state.value = _state.value.copy(currentApp = id?.takeIf { it.isNotEmpty() })
            // The power every fourth time: a Roku TV can be turned off with its own remote.
            if (++round % 4 == 0) BrandHttp.call(url("query/device-info"), timeoutMs = 3000).body?.let(::apply)
        }
    }

    private suspend fun loadApps() {
        val body = BrandHttp.call(url("query/apps"), timeoutMs = 4000).body ?: return
        val apps = Xml.elements(body, "app").mapNotNull { (attrs, text) ->
            val id = attrs["id"] ?: return@mapNotNull null
            TvApp(id, Xml.unescape(text).trim().ifEmpty { id }, banner = true)
        }
        if (apps.isNotEmpty()) onApps?.invoke(apps)
    }

    override fun iconUrl(id: String): String = url("query/icon/" + URLEncoder.encode(id, "UTF-8"))

    override fun key(key: Key, direction: KeyDirection) {
        val name = BrandKeys.roku(key) ?: return log("Roku: no key for $key")
        val verb = when (direction) {
            KeyDirection.SHORT -> "keypress"
            KeyDirection.START_LONG -> "keydown"
            KeyDirection.END_LONG -> "keyup"
        }
        post("$verb/$name")
    }

    override fun text(text: String) {
        val edit = BrandText.edit(typed, text)
        typed = text
        repeat(edit.deletes) { post("keypress/Backspace") }
        edit.insert.codePoints().forEach { cp ->
            post("keypress/Lit_" + URLEncoder.encode(String(Character.toChars(cp)), "UTF-8").replace("+", "%20"))
        }
    }

    override fun startTyping() {
        typed = ""
    }

    override fun openApp(id: String) = post("launch/" + URLEncoder.encode(id, "UTF-8"))

    private fun post(path: String) = queue {
        val reply = BrandHttp.call(url(path), "POST", timeoutMs = 3000)
        if (reply.status !in 200..299) log("Roku: $path → HTTP ${reply.status}")
    }

    companion object {
        const val PORT = 8060
        private const val WATCH_MS = 3000L
    }
}

/** Just enough XML for the TVs' small answers (Roku's device-info, apps). */
object Xml {
    fun tag(xml: String, name: String): String? =
        Regex("<$name(?:\\s[^>]*)?>([^<]*)</$name>").find(xml)?.groupValues?.get(1)?.let(::unescape)?.trim()

    fun attribute(xml: String, element: String, attribute: String): String? =
        Regex("<$element\\s[^>]*\\b$attribute=\"([^\"]*)\"").find(xml)?.groupValues?.get(1)?.let(::unescape)

    /** Each <[name] …>text</[name]>: its attributes and text. */
    fun elements(xml: String, name: String): List<Pair<Map<String, String>, String>> =
        Regex("<$name(\\s[^>]*)?>([^<]*)</$name>").findAll(xml).map { m ->
            val attrs = Regex("(\\w[\\w-]*)=\"([^\"]*)\"").findAll(m.groupValues[1]).associate { it.groupValues[1] to unescape(it.groupValues[2]) }
            attrs to m.groupValues[2]
        }.toList()

    fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
