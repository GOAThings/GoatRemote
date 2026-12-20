package cc.slokker.goatremote.brands

import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.tv.TvControl
import cc.slokker.goatremote.tv.TvState
import cc.slokker.goatremote.tv.readLimited
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What every other-brand link shares: the state, the end of the connection, and one queue for what is sent, so keys
 * reach the TV in the order they were pressed.
 */
abstract class BrandLink(protected val log: (String) -> Unit = DebugLog::add) : TvControl {
    protected val _state = MutableStateFlow(TvState())
    override val state: StateFlow<TvState> = _state
    override var onClose: (() -> Unit)? = null
    /** The TV's apps, when it can list them (Roku, LG, Samsung). */
    var onApps: ((List<cc.slokker.goatremote.data.TvApp>) -> Unit)? = null

    /** The picture of an app, when the TV serves one. */
    open fun iconUrl(id: String): String? = null

    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile protected var closed = false
        private set
    private var ended = false

    private val outbox = Channel<suspend () -> Unit>(Channel.UNLIMITED).also { box ->
        scope.launch {
            for (job in box) runCatching { job() }.onFailure { if (!closed) log("${javaClass.simpleName}: couldn't send ($it)") }
        }
    }

    /** Runs [job] after everything queued before it. */
    protected fun queue(job: suspend () -> Unit) {
        if (!closed) outbox.trySend(job)
    }

    /** The connection dropped (once, and never after [close]). */
    protected fun dropped(why: String) {
        synchronized(this) {
            if (ended || closed) return
            ended = true
        }
        log("${javaClass.simpleName}: connection ended ($why)")
        onClose?.invoke()
    }

    override fun close() {
        closed = true
        outbox.close()
        closeConnection()
        scope.cancel()
    }

    protected open fun closeConnection() {}
}

/**
 * A TV that shows a PIN and wants it back before it lets the phone in (VIZIO, Philips, Panasonic, Fire TV). The link
 * keeps what the TV gives, and connects with it right after.
 */
interface PinPairing {
    /** Asks the TV to show its PIN; false when this TV lets the phone in without one. */
    suspend fun showPin(): Boolean

    /** Sends the PIN the person typed. Throws [WrongPinException]. */
    suspend fun sendPin(pin: String)

    /** What to keep for the next connections, once paired (with or without a PIN). */
    val keep: String?
}

class WrongPinException : Exception("wrong PIN")

/** HTTP on the home network for the brands that use it, with a body and headers when they need them. */
object BrandHttp {
    /** [headers] with lower-case names. */
    class Reply(val status: Int, val body: String?, val headers: Map<String, String> = emptyMap())

    /** Never throws (but for cancellation); status 0 when there was no answer. */
    suspend fun call(
        url: String,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 3000,
        limit: Int = 256 * 1024,
        insecure: Boolean = false,
    ): Reply = withContext(Dispatchers.IO) {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            if (insecure && c is javax.net.ssl.HttpsURLConnection) Insecure.apply(c)
            c.requestMethod = method
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = false
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            try {
                val status = c.responseCode
                val stream = if (status in 200..299) c.inputStream else c.errorStream
                val replyHeaders = c.headerFields.orEmpty().entries
                    .filter { it.key != null && !it.value.isNullOrEmpty() }
                    .associate { it.key.lowercase() to it.value.first() }
                Reply(status, stream?.readLimited(limit)?.toString(Charsets.UTF_8), replyHeaders)
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Reply(0, null)
        }
    }

    /** The TVs' own self-signed certificates (Philips, VIZIO, Fire TV): there is no name a certificate could prove. */
    private object Insecure {
        private val factory by lazy {
            val trust = object : javax.net.ssl.X509TrustManager {
                override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
            }
            javax.net.ssl.SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }.socketFactory
        }

        fun apply(c: javax.net.ssl.HttpsURLConnection) {
            c.sslSocketFactory = factory
            c.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
        }
    }
}

/** The link for a TV of another brand, with what was kept when it was paired (token, key, sign-in). */
object BrandLinks {
    fun make(kind: cc.slokker.goatremote.data.TvKind, host: String, port: Int?, kept: String?): BrandLink = when (kind) {
        cc.slokker.goatremote.data.TvKind.ROKU -> RokuLink(host)
        cc.slokker.goatremote.data.TvKind.SAMSUNG -> SamsungLink(host, kept)
        cc.slokker.goatremote.data.TvKind.LG -> LgLink(host, kept)
        cc.slokker.goatremote.data.TvKind.VIZIO -> VizioLink(host, kept, port ?: VizioLink.PORT)
        cc.slokker.goatremote.data.TvKind.PHILIPS -> PhilipsLink(host, kept)
        cc.slokker.goatremote.data.TvKind.PANASONIC -> PanasonicLink(host, kept)
        cc.slokker.goatremote.data.TvKind.XIAOMI -> XiaomiLink(host)
        cc.slokker.goatremote.data.TvKind.FIRE_TV -> FireTvLink(host, kept)
        else -> throw IllegalArgumentException("not another brand: $kind")
    }
}
