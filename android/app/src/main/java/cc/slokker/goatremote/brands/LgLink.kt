package cc.slokker.goatremote.brands

import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.data.TvApp
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.KeyDirection
import cc.slokker.goatremote.tv.NotPairedException
import cc.slokker.goatremote.tv.UnreachableException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * An LG TV (webOS, 2014 on) over its second-screen WebSocket (SSAP): wss on 3001, or ws on 3000 on the older ones. The
 * TV asks its owner to accept the phone the first time and gives a client key, sent from then on. The arrows and the
 * other remote keys go through a second socket the TV opens for them (the pointer input socket).
 */
class LgLink(
    private val host: String,
    /** The key from the first time; null when pairing. */
    clientKey: String?,
    /** How long to wait for the TV to let the phone in: long while its owner is looking at the question. */
    private val answerMs: Long = 8_000,
    private val port: Int = PORT,
    private val securePort: Int = SECURE_PORT,
    log: (String) -> Unit = DebugLog::add,
) : BrandLink(log) {
    @Volatile var clientKey: String? = clientKey
        private set
    @Volatile private var socket: WebSocket? = null
    @Volatile private var pointer: WebSocket? = null
    private val ids = AtomicInteger()
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val registered = CompletableDeferred<String>()
    /** What was typed so far in the TV's text field. */
    private var typed = ""
    private var keyboardOpen = false
    /** LG has no play/pause key: the phone remembers which it sent last. */
    private var playing = true

    override suspend fun connect() {
        val socket = withContext(Dispatchers.IO) { open() }
        this.socket = socket
        if (closed) return socket.close()
        scope.launch { read(socket) }
        withContext(Dispatchers.IO) { sendNow(socket, register()) }
        val answer = withTimeoutOrNull(answerMs) { registered.await() }
        if (answer == null || answer.isNotEmpty()) {
            socket.close()
            log("LG: not let in (${answer ?: "no answer in ${answerMs / 1000} s"})")
            throw NotPairedException()
        }
        log("LG: connected")
        subscribe("ssap://audio/getVolume") { volume(it) }
        subscribe("ssap://com.webos.applicationManager/getForegroundAppInfo") { payload ->
            payload.optString("appId").ifEmpty { null }?.let { app -> _state.value = _state.value.copy(currentApp = app, isOn = true) }
        }
        subscribe("ssap://com.webos.service.ime/registerRemoteKeyboard") { keyboard(it) }
        scope.launch { openPointer() }
        scope.launch { apps() }
        scope.launch {
            request("ssap://system/getSystemInfo")?.let { info ->
                _state.value = _state.value.copy(model = info.optString("modelName").ifEmpty { null }, vendor = "LG")
            }
        }
    }

    private fun open(): WebSocket = try {
        WebSocket.open("wss://$host:$securePort/")
    } catch (e: Exception) {
        log("LG: no wss on $securePort ($e), trying ws on $port")
        try {
            WebSocket.open("ws://$host:$port/")
        } catch (e2: Exception) {
            throw UnreachableException(e2.message ?: e2.javaClass.simpleName)
        }
    }

    private fun register(): JSONObject {
        val payload = JSONObject().put("forcePairing", false).put("pairingType", "PROMPT")
            .put("manifest", JSONObject().put("manifestVersion", 1).put("appVersion", "1.1")
                .put("permissions", JSONArray(PERMISSIONS)))
        clientKey?.let { payload.put("client-key", it) }
        return JSONObject().put("type", "register").put("id", "register_0").put("payload", payload)
    }

    private fun read(socket: WebSocket) {
        try {
            socket.setTimeout(0)
            while (true) handle(socket.receive() ?: break)
        } catch (e: Exception) {
            if (!closed) log("LG: read failed ($e)")
        }
        registered.complete("closed by the TV")
        waiting.values.forEach { it.cancel() }
        dropped("closed")
    }

    private fun handle(text: String) {
        val message = runCatching { JSONObject(text) }.getOrNull() ?: return
        val id = message.optString("id")
        val payload = message.optJSONObject("payload") ?: JSONObject()
        when (message.optString("type")) {
            "registered" -> {
                payload.optString("client-key").ifEmpty { null }?.let { clientKey = it }
                registered.complete("")
            }
            "error" -> {
                if (id == "register_0") registered.complete(message.optString("error").ifEmpty { "refused" })
                else log("LG: ${message.optString("error")} ($id)")
                waiting.remove(id)?.complete(JSONObject().put("returnValue", false))
            }
            // The first answer to register says the TV is asking its owner: wait for "registered".
            "response" -> if (id != "register_0") {
                subscriptions[id]?.invoke(payload)
                waiting.remove(id)?.complete(payload)
            }
        }
    }

    private val subscriptions = ConcurrentHashMap<String, (JSONObject) -> Unit>()

    private fun subscribe(uri: String, onChange: (JSONObject) -> Unit) {
        val id = "sub_" + ids.incrementAndGet()
        subscriptions[id] = onChange
        send(JSONObject().put("type", "subscribe").put("id", id).put("uri", uri))
    }

    /** A request and its answer (null without one in 4 s). */
    private suspend fun request(uri: String, payload: JSONObject? = null): JSONObject? {
        val socket = socket ?: return null
        val id = "req_" + ids.incrementAndGet()
        val answer = CompletableDeferred<JSONObject>()
        waiting[id] = answer
        val message = JSONObject().put("type", "request").put("id", id).put("uri", uri)
        if (payload != null) message.put("payload", payload)
        withContext(Dispatchers.IO) { runCatching { socket.send(message.toString()) } }
        return withTimeoutOrNull(4000) { answer.await() }.also { waiting.remove(id) }
    }

    /** A request whose answer doesn't matter, in the order of the keys. */
    private fun fire(uri: String, payload: JSONObject? = null) {
        val id = "req_" + ids.incrementAndGet()
        val message = JSONObject().put("type", "request").put("id", id).put("uri", uri)
        if (payload != null) message.put("payload", payload)
        send(message)
    }

    private fun volume(payload: JSONObject) {
        // Older TVs: volume, muted; newer: volumeStatus {volume, muteStatus}.
        val status = payload.optJSONObject("volumeStatus")
        val volume = (status ?: payload).optInt("volume", -1).takeIf { it >= 0 }
        val muted = if (status != null) status.optBoolean("muteStatus") else payload.optBoolean("muted")
        _state.value = _state.value.copy(volume = volume ?: _state.value.volume, maxVolume = 100, muted = muted)
    }

    private fun keyboard(payload: JSONObject) {
        val focus = payload.optJSONObject("currentWidget")?.optBoolean("focus") ?: return
        if (focus && !keyboardOpen) {
            typed = ""
            _state.value = _state.value.let { it.copy(keyboardRequests = it.keyboardRequests + 1, textValue = "") }
        }
        keyboardOpen = focus
    }

    private suspend fun openPointer() {
        val path = request("ssap://com.webos.service.networkinput/getPointerInputSocket")?.optString("socketPath")
        if (path.isNullOrEmpty()) return log("LG: no pointer socket (the arrows won't work)")
        pointer = withContext(Dispatchers.IO) {
            runCatching { WebSocket.open(path) }.onFailure { log("LG: pointer socket failed ($it)") }.getOrNull()
        }
        if (closed) pointer?.close()
    }

    private suspend fun apps() {
        val list = request("ssap://com.webos.applicationManager/listLaunchPoints")?.optJSONArray("launchPoints") ?: return
        val apps = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.mapNotNull { point ->
            val id = point.optString("id").ifEmpty { return@mapNotNull null }
            icons[id] = point.optString("largeIcon").ifEmpty { point.optString("icon") }
            TvApp(id, point.optString("title").ifEmpty { id })
        }
        if (apps.isNotEmpty()) onApps?.invoke(apps.sortedBy { it.label.lowercase() })
    }

    private val icons = ConcurrentHashMap<String, String>()

    override fun iconUrl(id: String): String? = icons[id]?.takeIf { it.startsWith("http") }

    override fun key(key: Key, direction: KeyDirection) {
        // A held key is sent once: the TV has no "held" for these.
        if (direction == KeyDirection.END_LONG) return
        when (key) {
            Key.POWER -> return fire("ssap://system/turnOff")
            Key.VOLUME_UP -> return fire("ssap://audio/volumeUp")
            Key.VOLUME_DOWN -> return fire("ssap://audio/volumeDown")
            Key.MUTE -> return fire("ssap://audio/setMute", JSONObject().put("mute", _state.value.muted != true))
            Key.PLAY_PAUSE -> {
                playing = !playing
                return fire(if (playing) "ssap://media.controls/play" else "ssap://media.controls/pause")
            }
            else -> Unit
        }
        val name = BrandKeys.lg(key) ?: return log("LG: no key for $key")
        val pointer = pointer ?: return log("LG: no pointer socket for $name")
        queue {
            try {
                pointer.send("type:button\nname:$name\n\n")
            } catch (e: Exception) {
                log("LG: pointer socket closed ($e)")
                this.pointer = null
                scope.launch { openPointer() }
            }
        }
    }

    override fun startTyping() {
        typed = ""
    }

    override fun text(text: String) {
        val edit = BrandText.edit(typed, text)
        typed = text
        if (edit.deletes > 0) fire("ssap://com.webos.service.ime/deleteCharacters", JSONObject().put("count", edit.deletes))
        if (edit.insert.isNotEmpty()) fire("ssap://com.webos.service.ime/insertText", JSONObject().put("text", edit.insert).put("replace", 0))
    }

    override fun openApp(id: String) = fire("ssap://system.launcher/launch", JSONObject().put("id", id))

    private fun send(message: JSONObject) {
        val socket = socket ?: return
        queue { sendNow(socket, message) }
    }

    private fun sendNow(socket: WebSocket, message: JSONObject) {
        try {
            socket.send(message.toString())
        } catch (e: Exception) {
            socket.close()
            dropped("couldn't send: $e")
        }
    }

    override fun closeConnection() {
        pointer?.close()
        socket?.close()
        pointer = null
        socket = null
    }

    companion object {
        const val PORT = 3000
        const val SECURE_PORT = 3001
        const val APPROVAL_MS = 60_000L

        private val PERMISSIONS = listOf(
            "LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CLOSE", "CONTROL_AUDIO", "CONTROL_DISPLAY", "CONTROL_INPUT_JOYSTICK",
            "CONTROL_INPUT_MEDIA_RECORDING", "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TV", "CONTROL_POWER",
            "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD", "READ_APP_STATUS", "READ_CURRENT_CHANNEL",
            "READ_INPUT_DEVICE_LIST", "READ_NETWORK_STATE", "READ_RUNNING_APPS", "READ_TV_CHANNEL_LIST",
            "READ_INSTALLED_APPS", "READ_POWER_STATE", "READ_COUNTRY_INFO", "READ_SETTINGS",
        )
    }
}
