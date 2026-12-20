package cc.slokker.goatremote.brands

import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.data.LanHttp
import cc.slokker.goatremote.data.TvApp
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.KeyDirection
import cc.slokker.goatremote.tv.NotPairedException
import cc.slokker.goatremote.tv.UnreachableException
import java.net.URLEncoder
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * A Samsung TV (Tizen, 2016 on) over its remote-control WebSocket: wss on 8002 with a token the TV gives once its owner
 * accepts the phone on screen; the older models only speak ws on 8001, without a token.
 */
class SamsungLink(
    private val host: String,
    /** The token from the first time; null when pairing (the TV asks its owner). */
    token: String?,
    private val name: String = "GoatRemote",
    /** How long to wait for the TV's answer: long while its owner is looking at the question. */
    private val answerMs: Long = 8_000,
    private val port: Int = PORT,
    private val securePort: Int = SECURE_PORT,
    log: (String) -> Unit = DebugLog::add,
) : BrandLink(log) {
    /** The token the TV gave in this connection (keep it: next time the TV doesn't ask). */
    @Volatile var token: String? = token
        private set
    @Volatile private var socket: WebSocket? = null
    private val connected = CompletableDeferred<String?>()
    /** The type of each app (2 = web app, opened as a deep link; 4 = native). */
    private val appTypes = HashMap<String, Int>()

    override suspend fun connect() {
        val socket = withContext(Dispatchers.IO) { open() }
        this.socket = socket
        if (closed) return socket.close()
        scope.launch { read(socket) }
        // The TV answers ms.channel.connect once it lets the phone in (at once when the token is known).
        val refused = withTimeoutOrNull(answerMs) { connected.await() }
            ?: run { socket.close(); throw NotPairedException() }
        if (refused.isNotEmpty()) {
            socket.close()
            log("Samsung: $refused")
            throw NotPairedException()
        }
        log("Samsung: connected${if (token != null) " (token kept)" else ""}")
        scope.launch { power() }
        emit("ed.installedApp.get")
    }

    private fun open(): WebSocket {
        val query = "name=" + URLEncoder.encode(Base64.getEncoder().encodeToString(name.toByteArray()), "UTF-8") +
            (token?.let { "&token=" + URLEncoder.encode(it, "UTF-8") } ?: "")
        val path = "/api/v2/channels/samsung.remote.control?$query"
        return try {
            WebSocket.open("wss://$host:$securePort$path")
        } catch (e: Exception) {
            log("Samsung: no wss on $securePort ($e), trying ws on $port")
            try {
                WebSocket.open("ws://$host:$port$path")
            } catch (e2: Exception) {
                throw UnreachableException(e2.message ?: e2.javaClass.simpleName)
            }
        }
    }

    private fun read(socket: WebSocket) {
        try {
            socket.setTimeout(0)
            while (true) handle(socket.receive() ?: break)
        } catch (e: Exception) {
            if (!closed) log("Samsung: read failed ($e)")
        }
        connected.complete("closed by the TV")
        dropped("closed")
    }

    private fun handle(text: String) {
        val message = runCatching { JSONObject(text) }.getOrNull() ?: return
        val data = message.opt("data")
        when (val event = message.optString("event")) {
            "ms.channel.connect" -> {
                (data as? JSONObject)?.optString("token")?.ifEmpty { null }?.let { token = it }
                connected.complete("")
            }
            "ms.channel.unauthorized" -> connected.complete("the TV refused the phone")
            "ms.channel.timeOut" -> connected.complete("no one answered on the TV")
            "ms.remote.imeStart" -> _state.value = _state.value.let { it.copy(keyboardRequests = it.keyboardRequests + 1, textValue = "") }
            "ed.installedApp.get" -> apps((data as? JSONObject)?.optJSONArray("data"))
            else -> if (event.isNotEmpty()) log("Samsung: $event")
        }
    }

    private fun apps(list: JSONArray?) {
        list ?: return
        val apps = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.mapNotNull { app ->
            val id = app.optString("appId").ifEmpty { return@mapNotNull null }
            synchronized(appTypes) { appTypes[id] = app.optInt("app_type", 2) }
            TvApp(id, app.optString("name").ifEmpty { id })
        }
        if (apps.isNotEmpty()) onApps?.invoke(apps.sortedBy { it.label.lowercase() })
    }

    /** 2019 models and later say whether the screen is on (in standby the TV still answers on the network). */
    private suspend fun power() {
        val body = BrandHttp.call(LanHttp.url(host, port, "api/v2/"), timeoutMs = 3000).body ?: return
        val device = runCatching { JSONObject(body).optJSONObject("device") }.getOrNull() ?: return
        val power = device.optString("PowerState").ifEmpty { null }
        _state.value = _state.value.copy(
            isOn = power?.let { it == "on" },
            model = device.optString("modelName").ifEmpty { null },
            vendor = "Samsung",
        )
    }

    override fun key(key: Key, direction: KeyDirection) {
        val name = BrandKeys.samsung(key) ?: return log("Samsung: no key for $key")
        val cmd = when (direction) {
            KeyDirection.SHORT -> "Click"
            KeyDirection.START_LONG -> "Press"
            KeyDirection.END_LONG -> "Release"
        }
        send(JSONObject().put("method", "ms.remote.control").put("params", JSONObject()
            .put("Cmd", cmd).put("DataOfCmd", name).put("Option", "false").put("TypeOfRemote", "SendRemoteKey")))
    }

    /** The whole text: the TV puts it in the field it opened. */
    override fun text(text: String) {
        send(JSONObject().put("method", "ms.remote.control").put("params", JSONObject()
            .put("Cmd", Base64.getEncoder().encodeToString(text.toByteArray())).put("DataOfCmd", "base64")
            .put("TypeOfRemote", "SendInputString")))
    }

    override fun openApp(id: String) {
        val type = synchronized(appTypes) { appTypes[id] } ?: 2
        emit("ed.apps.launch", JSONObject().put("appId", id).put("action_type", if (type == 4) "NATIVE_LAUNCH" else "DEEP_LINK"))
    }

    private fun emit(event: String, data: JSONObject? = null) {
        val params = JSONObject().put("event", event).put("to", "host")
        if (data != null) params.put("data", data)
        send(JSONObject().put("method", "ms.channel.emit").put("params", params))
    }

    private fun send(message: JSONObject) {
        val socket = socket ?: return
        queue {
            try {
                socket.send(message.toString())
            } catch (e: Exception) {
                socket.close()
                dropped("couldn't send: $e")
            }
        }
    }

    override fun closeConnection() {
        socket?.close()
        socket = null
    }

    companion object {
        const val PORT = 8001
        const val SECURE_PORT = 8002
        /** Pairing: the owner has this long to accept the phone on the TV. */
        const val APPROVAL_MS = 30_000L
    }
}
