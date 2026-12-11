package cc.slokker.goatremote.tv

import android.annotation.SuppressLint
import cc.slokker.goatremote.DebugLog
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** O que o comando faz a qualquer TV (Android TV ou Apple TV). */
interface TvControl {
    val state: StateFlow<TvState>
    /** A ligação caiu (não é chamado depois de [close]). */
    var onClose: (() -> Unit)?
    suspend fun connect()
    fun key(key: Key, direction: KeyDirection = KeyDirection.SHORT)
    fun text(text: String)
    /** A folha do teclado abriu no telemóvel. */
    fun startTyping() {}
    /** Abre uma app: o link (Android) ou o bundle id (Apple TV). */
    fun openApp(id: String)
    fun close()
}

/** A TV recusou este telemóvel: é preciso emparelhar (outra vez). */
class NotPairedException : Exception("not paired")

/** Não se chegou à TV (desligada da rede, IP errado). */
class UnreachableException(message: String) : Exception(message)

/**
 * Uma ligação TLS a uma porta da TV (6467 emparelhar, 6466 comando), às mensagens inteiras. A TV tem um certificado
 * auto-assinado: o TLS aceita qualquer um, e o comando compara o da porta 6466 com o da primeira ligação.
 */
class TvSocket private constructor(private val socket: SSLSocket) {
    private val input = socket.inputStream.buffered()
    private val output = socket.outputStream
    private val writeLock = Mutex()

    /** O certificado da TV. */
    val serverCertificate: X509Certificate? = socket.session.peerCertificates.firstOrNull() as? X509Certificate

    suspend fun send(frame: ByteArray) = withContext(Dispatchers.IO) {
        writeLock.withLock { output.writeFrame(frame) }
    }

    /** A próxima mensagem inteira (bloqueia; chamar fora da thread principal). */
    fun receive(): ByteArray = input.readFrame()

    fun setTimeout(millis: Int) {
        socket.soTimeout = millis
    }

    fun close() {
        runCatching { socket.close() }
    }

    companion object {
        /** Liga (fora da thread principal). Recusas de TLS contam como "não emparelhado". */
        suspend fun open(host: String, port: Int, identity: Identity): TvSocket = withContext(Dispatchers.IO) {
            val context = SSLContext.getInstance("TLS").apply { init(arrayOf(OwnKey(identity)), arrayOf(TrustAll), null) }
            val plain = Socket()
            try {
                plain.connect(InetSocketAddress(host, port), 6000)
            } catch (e: IOException) {
                DebugLog.add("Can't connect to $host:$port: $e")
                plain.close()
                throw UnreachableException(e.message ?: e.javaClass.simpleName)
            }
            val socket = context.socketFactory.createSocket(plain, host, port, true) as SSLSocket
            try {
                socket.soTimeout = 8000
                socket.startHandshake()
            } catch (e: IOException) {
                DebugLog.add("TLS $host:$port failed: $e")
                socket.close()
                throw if (e is SSLException || e is EOFException) NotPairedException() else UnreachableException(e.message ?: "")
            }
            TvSocket(socket)
        }
    }

    /** Manda sempre o certificado deste telemóvel, peça a TV os emissores que pedir. */
    private class OwnKey(private val identity: Identity) : X509ExtendedKeyManager() {
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
        override fun getCertificateChain(alias: String?) = arrayOf(identity.certificate)
        override fun getPrivateKey(alias: String?): PrivateKey = identity.privateKey
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = null

        companion object {
            const val ALIAS = "me"
        }
    }

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private object TrustAll : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}

/** O comando ligado a uma Android TV (porta 6466): negocia, responde aos pings e conta o estado da TV. */
class AndroidTvLink(
    private val host: String,
    private val identity: () -> Identity,
    appVersion: String,
    model: String,
    /** O SHA-256 do certificado guardado desta TV; null se ainda não houve ligação desde que foi emparelhada. */
    private val pinned: String? = null,
) : TvControl {
    /** O SHA-256 do certificado visto nesta ligação. */
    var certificate: String? = null
        private set

    private val proto = RemoteProtocol(model, appVersion)
    private val _state = MutableStateFlow(TvState())
    override val state: StateFlow<TvState> = _state
    override var onClose: (() -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * O que há a mandar, pela ordem em que se carregou. Uma tarefa por tecla em [Dispatchers.IO] podia trocar a
     * ordem (duas letras escritas depressa chegavam à TV ao contrário).
     */
    private val outbox = Channel<Pair<TvSocket, List<ByteArray>>>(Channel.UNLIMITED).also { box ->
        scope.launch {
            for ((socket, frames) in box) {
                runCatching { frames.forEach { socket.send(it) }; sentAt = now() }.onFailure { dropped(socket, it) }
            }
        }
    }
    private var socket: TvSocket? = null
    @Volatile private var closed = false
    /** A última vez que a TV disse alguma coisa (manda um ping a cada 5 s). */
    @Volatile private var heardAt = 0L
    /** A última vez que uma tecla (ou texto) chegou a sair. Enquanto se lhe mandam teclas, a TV não manda pings. */
    @Volatile private var sentAt = 0L

    override suspend fun connect() {
        val socket = TvSocket.open(host, RemoteProtocol.PORT, identity())
        // Tem de ser a TV emparelhada, antes de ler ou mandar o que quer que seja.
        val seen = socket.serverCertificate?.sha256()
        if (!certificateMatches(pinned, seen)) {
            DebugLog.add("Android TV: not the certificate saved for this TV")
            socket.close()
            throw NotPairedException()
        }
        certificate = seen
        this.socket = socket
        // Fechada enquanto abria: esta ligação não faz mais nada.
        if (closed) {
            socket.close()
            throw NotPairedException()
        }
        // Até a TV mandar set_active (se fechar antes, não estamos emparelhados).
        try {
            withContext(Dispatchers.IO) {
                socket.setTimeout(6000)
                while (!proto.ready) handle(socket, socket.receive())
                // Daqui em diante quem vê se a ligação caiu é o vigia (abaixo), não um tempo limite da leitura.
                socket.setTimeout(0)
            }
        } catch (e: Exception) {
            DebugLog.add("Android TV: no set_active from the TV: $e")
            socket.close()
            throw if (e is SocketTimeoutException || e is EOFException || e is SSLException) NotPairedException() else e
        }
        // A TV manda um ping a cada 5 s, mas só quando não lhe estão a chegar teclas (com uma seta mantida fica calada:
        // um tempo limite só da leitura cortava a ligação a meio). Sem nada da TV em 15 s, e sem nada mandado nesse
        // tempo, a ligação caiu (o Wi-Fi foi-se sem a fechar): fecha-se, e a leitura acaba e avisa ([onClose]).
        val watchdog = scope.launch {
            while (true) {
                delay(WATCH_EVERY_MS)
                if (now() - maxOf(heardAt, sentAt) > SILENCE_MS) {
                    if (!closed) DebugLog.add("Android TV: nothing to or from the TV for 15 s, reconnecting")
                    socket.close()
                    break
                }
            }
        }
        scope.launch {
            try {
                while (true) handle(socket, socket.receive())
            } catch (e: Exception) {
                if (!closed) DebugLog.add("Android TV: connection ended: $e")
            }
            watchdog.cancel()
            socket.close()
            if (!closed) onClose?.invoke()
        }
    }

    private suspend fun handle(socket: TvSocket, frame: ByteArray) {
        heardAt = now()
        RemoteProtocol.reportedError(frame)?.let { DebugLog.add("Android TV: the TV reported an error about $it") }
        val replies = try {
            synchronized(proto) { proto.handle(frame) }
        } catch (e: ProtocolException) {
            // Uma mensagem que não se percebe não é razão para largar a TV.
            DebugLog.add("Android TV: unreadable message: $e")
            return
        }
        // Pela mesma fila que o resto: o texto que esperava pela confirmação não passa à frente do que já ia.
        if (replies.isNotEmpty()) outbox.trySend(socket to replies)
        _state.value = proto.state
    }

    /** Já há uma tarefa a mandar o resto do texto quando a TV não confirma a tempo (mexe-se com o proto fechado). */
    private var pumping = false

    private fun send(build: (RemoteProtocol) -> ByteArray) {
        val socket = socket ?: return
        val data = synchronized(proto) { build(proto) }
        outbox.trySend(socket to listOf(data))
    }

    /**
     * Não deu para mandar: a ligação morreu (o Wi-Fi caiu, a TV foi-se). Fecha-se já, e a leitura acaba e avisa
     * ([onClose]), em vez de esperar até 15 s pelo fim do ping.
     */
    private fun dropped(socket: TvSocket, e: Throwable) {
        if (closed) return
        DebugLog.add("Android TV: couldn't send ($e), reconnecting")
        socket.close()
    }

    override fun key(key: Key, direction: KeyDirection) = send { it.key(key, direction) }

    override fun startTyping() {
        _state.value = synchronized(proto) { proto.startTyping(); proto.state }
    }

    override fun text(text: String) {
        val socket = socket ?: return
        sendText(socket, synchronized(proto) { proto.text(text) })
    }

    /** Manda um passo do texto e, se ainda falta, volta a tentar quando a espera pela confirmação da TV acabar. */
    private fun sendText(socket: TvSocket, frames: List<ByteArray>) {
        // Os Apagar e o texto vão juntos pela mesma fila, para chegarem por ordem.
        if (frames.isNotEmpty()) outbox.trySend(socket to frames)
        val start = synchronized(proto) { (proto.pending && !pumping).also { if (it) pumping = true } }
        if (!start) return
        scope.launch {
            while (true) {
                delay(RemoteProtocol.CONFIRM_MS)
                val (next, more) = synchronized(proto) {
                    val next = proto.pump()
                    (next to proto.pending).also { if (!it.second) pumping = false }
                }
                if (next.isNotEmpty()) outbox.trySend(socket to next)
                if (!more) break
            }
        }
    }

    override fun openApp(id: String) = send { it.appLink(id) }

    override fun close() {
        closed = true
        socket?.close()
        socket = null
        scope.cancel()
    }

    private companion object {
        /** De quanto em quanto tempo o vigia olha, e quanto silêncio (para os dois lados) quer dizer ligação caída. */
        const val WATCH_EVERY_MS = 5_000L
        const val SILENCE_MS = 15_000L

        fun now() = System.nanoTime() / 1_000_000
    }
}
