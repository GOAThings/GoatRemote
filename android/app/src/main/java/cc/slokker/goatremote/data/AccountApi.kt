package cc.slokker.goatremote.data

import cc.slokker.goatremote.BuildConfig
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * A conta GOAT do comando (opcional): o telemóvel entra com um código do site, como o GoatLauncher, e o token só serve
 * para as rotas /api/remote/… (as TVs partilhadas e o controlo fora de casa). Ver contracts/account/README.md.
 */
class AccountApi(private val token: () -> String?, private val base: String = BASE) {
    /** Uma resposta: o estado HTTP (0 sem ligação), o corpo, o tipo e o ETag. Nunca lança, a não ser cancelado. */
    class Reply(val status: Int, val body: ByteArray?, val type: String?, val etag: String? = null, val error: Exception? = null) {
        val ok get() = status in 200..299
        fun json(): JSONObject? = body?.let { runCatching { JSONObject(String(it, Charsets.UTF_8)) }.getOrNull() }
        /** O `code` de um erro do servidor ({status, message, code}). */
        val code: String? get() = json()?.optString("code")?.ifEmpty { null }
    }

    suspend fun start(deviceName: String) = send("POST", "api/devices/start", JSONObject().put("app", APP).put("device_name", deviceName), auth = false)

    suspend fun poll(secret: String) = send("POST", "api/devices/poll", JSONObject().put("device_secret", secret), auth = false)

    suspend fun refresh() = send("POST", "api/collections/devices/auth-refresh")

    suspend fun logout(oldToken: String) = send("POST", "api/devices/logout", authToken = oldToken)

    suspend fun settings(etag: String?) = send("GET", "api/remote/settings", ifNoneMatch = etag)

    /** JSON Merge Patch em `account`, contra [rev] (409 com o estado atual se outro telemóvel mudou entretanto). */
    suspend fun patchSettings(merge: JSONObject, rev: Long?) =
        send("PATCH", "api/remote/settings", JSONObject().put("account_merge", merge).apply { rev?.let { put("account_rev", it) } })

    /** As TVs da conta com o GoatLauncher (as que se podem comandar fora de casa). */
    suspend fun tvs() = send("GET", "api/remote/tvs")

    suspend fun command(device: String, name: String, args: JSONObject? = null) =
        send("POST", "api/remote/command", JSONObject().put("device", device).put("name", name).apply { args?.let { put("args", it) } })

    /** Espera (até 25 s) pela resposta da TV a um pedido: 200 com ela, 202 ainda não, 422 falhou, 410 expirou. */
    suspend fun result(id: String) = send("GET", "api/remote/command/" + java.net.URLEncoder.encode(id, "UTF-8"), readMs = 35_000)

    private suspend fun send(
        method: String,
        path: String,
        body: JSONObject? = null,
        auth: Boolean = true,
        authToken: String? = null,
        ifNoneMatch: String? = null,
        readMs: Int = 15_000,
    ): Reply = withContext(Dispatchers.IO) {
        try {
            val c = URL(base + path).openConnection() as HttpURLConnection
            // O HttpURLConnection do Android (OkHttp) aceita PATCH.
            c.requestMethod = method
            c.connectTimeout = 10_000
            c.readTimeout = readMs
            c.instanceFollowRedirects = false
            c.setRequestProperty("X-Goat-Client", CLIENT)
            c.setRequestProperty("Accept", "application/json")
            (authToken ?: if (auth) token() else null)?.let { c.setRequestProperty("Authorization", it) }
            ifNoneMatch?.let { c.setRequestProperty("If-None-Match", it) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = c.responseCode
            val stream = if (status >= 400) c.errorStream else runCatching { c.inputStream }.getOrNull()
            val bytes = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) error("resposta grande demais")
                }
                out.toByteArray()
            }
            Reply(status, bytes, c.contentType, c.getHeaderField("ETag")).also { c.disconnect() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Reply(0, null, null, error = e)
        }
    }

    companion object {
        const val BASE = "https://thegoat.systems/"
        const val APP = "remote"
        const val CLIENT = "goatremote/${BuildConfig.VERSION_NAME} (android)"
        /** A maior resposta (a imagem do ecrã é até 300 KB, a lista de canais até 256 KB). */
        const val MAX_BYTES = 1 shl 20
    }
}
