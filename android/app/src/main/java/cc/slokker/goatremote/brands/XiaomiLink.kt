package cc.slokker.goatremote.brands

import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.data.LanHttp
import cc.slokker.goatremote.data.TvApp
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.KeyDirection
import cc.slokker.goatremote.tv.UnreachableException
import java.net.URLEncoder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Older Xiaomi TVs and boxes with PatchWall (the ones without Google TV) over Xiaomi's own remote service: plain
 * HTTP on port 6095, no pairing (pymitv, mireco). The newer ones are Google TVs and are paired as Android TVs.
 */
class XiaomiLink(
    private val host: String,
    private val port: Int = PORT,
    log: (String) -> Unit = DebugLog::add,
) : BrandLink(log) {
    private var failures = 0

    private fun url(path: String) = LanHttp.url(host, port, path)

    override suspend fun connect() {
        val alive = BrandHttp.call(url("request?action=isalive"), timeoutMs = 4000)
        if (alive.status != 200) throw UnreachableException(if (alive.status == 0) "no answer on $port" else "HTTP ${alive.status}")
        _state.value = _state.value.copy(vendor = "Xiaomi", isOn = true, volumeControl = true)
        log("Xiaomi: connected")
        scope.launch { apps() }
        scope.launch { watch() }
    }

    private suspend fun watch() {
        while (!closed) {
            delay(WATCH_MS)
            val reply = BrandHttp.call(url("general?action=getVolum"), timeoutMs = 3000)
            if (reply.status != 200) {
                if (++failures >= 3) return dropped("no answer for ${failures * WATCH_MS / 1000} s")
                continue
            }
            failures = 0
            // {"data": "{\"volum\": 12, …}"}: the data is JSON inside a string.
            val data = runCatching { JSONObject(reply.body!!).opt("data") }.getOrNull()
            val volume = when (data) {
                is JSONObject -> data
                is String -> runCatching { JSONObject(data) }.getOrNull()
                else -> null
            }?.optInt("volum", -1)?.takeIf { it >= 0 }
            if (volume != null) _state.value = _state.value.copy(volume = volume, maxVolume = 100)
        }
    }

    /** The installed apps: objects with a package name and a name, wherever the answer puts them. */
    private suspend fun apps() {
        val body = BrandHttp.call(url("controller?action=getinstalledapp&count=999&changeIcon=1"), timeoutMs = 5000, limit = 2 * 1024 * 1024).body
            ?: return
        val found = ArrayList<TvApp>()
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val pkg = node.keys().asSequence().firstOrNull { it.equals("PackageName", true) || it.equals("packagename", true) }
                        ?.let { node.optString(it) }?.ifEmpty { null }
                    val name = node.keys().asSequence().firstOrNull { it.equals("AppName", true) || it.equals("name", true) }
                        ?.let { node.optString(it) }?.ifEmpty { null }
                    if (pkg != null) found += TvApp(pkg, name ?: pkg) else node.keys().forEach { walk(node.opt(it)) }
                }
                is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
                is String -> if (node.startsWith("{") || node.startsWith("[")) walk(runCatching { JSONObject(node) }.getOrNull() ?: runCatching { JSONArray(node) }.getOrNull())
            }
        }
        walk(runCatching { JSONObject(body) }.getOrNull())
        val apps = found.distinctBy { it.pkg }
        if (apps.isNotEmpty()) onApps?.invoke(apps.sortedBy { it.label.lowercase() })
    }

    override fun key(key: Key, direction: KeyDirection) {
        if (direction == KeyDirection.END_LONG) return
        val name = BrandKeys.xiaomi(key) ?: return log("Xiaomi: no key for $key")
        send(name)
    }

    private var typed = ""

    override fun startTyping() {
        typed = ""
    }

    /** Each new letter as its own key (the service takes a character as a key code); it has no delete. */
    override fun text(text: String) {
        val edit = BrandText.edit(typed, text)
        typed = text
        if (edit.deletes > 0) log("Xiaomi: can't delete on this TV")
        edit.insert.codePoints().forEach { send(String(Character.toChars(it))) }
    }

    private fun send(code: String) = queue {
        val reply = BrandHttp.call(url("controller?action=keyevent&keycode=" + URLEncoder.encode(code, "UTF-8")), timeoutMs = 3000)
        if (reply.status != 200) log("Xiaomi: key $code → HTTP ${reply.status}")
    }

    override fun openApp(id: String) = queue {
        BrandHttp.call(url("controller?action=startapp&type=packagename&packagename=" + URLEncoder.encode(id, "UTF-8")), timeoutMs = 4000)
    }

    companion object {
        const val PORT = 6095
        private const val WATCH_MS = 4000L
    }
}
