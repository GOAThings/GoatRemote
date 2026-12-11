package cc.slokker.goatremote.data

import cc.slokker.goatremote.DebugLog

/**
 * O GoatLauncher de uma TV (porta 6470; contracts/launcher-6470): os pedidos, sem decidir nada. O que fazer com cada
 * resposta fica com quem chama (o volume, por exemplo, decide-se em [cc.slokker.goatremote.tv.LauncherVolume]).
 */
/** A resposta do GoatLauncher a um pedido do telemóvel (POST /command/<nome>). */
sealed interface TvReply {
    data class Json(val value: org.json.JSONObject) : TvReply
    class Image(val jpeg: ByteArray) : TvReply
    /** A TV respondeu que não deu ([reason]: o código dela), ou o pedido não chegou. */
    data class Failed(val reason: String) : TvReply
}

class LauncherApi(private val host: String) {
    private fun url(path: String) = LanHttp.url(host, LauncherApps.PORT, path)

    /** GET /apps: a lista, ou null se não respondeu com uma (sem launcher, ou ainda a arrancar). */
    suspend fun apps(): List<TvApp>? {
        val r = LanHttp.request(url("apps"), connectMs = 4000, readMs = 4000, limit = LauncherApps.MAX_BYTES)
        val body = r.body ?: return null
        return runCatching { LauncherApps.parse(String(body, Charsets.UTF_8)) }.getOrNull()
    }

    /** POST /open/<pacote>: o estado HTTP (0 sem resposta). */
    suspend fun open(pkg: String): Int {
        val r = LanHttp.request(url("open/$pkg"), "POST", 3000, 3000)
        if (r.refused) DebugLog.add("Open via launcher: connection refused")
        r.error?.let { DebugLog.add("Open via launcher failed: $it") }
        return r.status
    }

    /** POST /volume/up|down|mute. */
    suspend fun volume(what: String): LanHttp.Result = LanHttp.request(url("volume/$what"), "POST", 3000, 3000)

    /**
     * POST /command/<name>?…: a GoatRemote command, the same as away from home (GoatLauncher RemoteCommands). JSON or a
     * JPEG; a 409 is the TV's reason; a 404 an older launcher ("update_launcher"); no answer "tv_offline".
     */
    suspend fun command(name: String, args: Map<String, String> = emptyMap()): TvReply {
        val query = args.entries.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) }
        val r = LanHttp.request(url("command/$name" + if (query.isEmpty()) "" else "?$query"), "POST", 4000, 15_000,
            limit = LauncherApps.MAX_BYTES, errorLimit = 64)
        return when (r.status) {
            200 -> {
                val body = r.body ?: return TvReply.Failed("empty")
                if (r.type?.startsWith("image/") == true) TvReply.Image(body)
                else runCatching { TvReply.Json(org.json.JSONObject(String(body, Charsets.UTF_8))) }.getOrElse { TvReply.Failed("bad_result") }
            }
            409 -> TvReply.Failed(r.errorBody?.let { String(it, Charsets.UTF_8).trim() }?.takeIf { REASON.matches(it) } ?: "failed")
            404 -> TvReply.Failed("update_launcher")
            0 -> TvReply.Failed("tv_offline")
            else -> TvReply.Failed("http_${r.status}")
        }
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    /** O banner (ou ícone) de uma app. */
    fun iconUrl(pkg: String) = url("icon/$pkg")

    private companion object {
        val REASON = Regex("[a-z0-9_]{1,32}")
    }
}
