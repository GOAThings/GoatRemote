package cc.slokker.goatremote

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cc.slokker.goatremote.apple.AirPlayPairing
import cc.slokker.goatremote.apple.AppleTvLink
import cc.slokker.goatremote.apple.AppleTvPairing
import cc.slokker.goatremote.apple.CompanionConnection
import cc.slokker.goatremote.apple.CompanionCredentials
import cc.slokker.goatremote.apple.RawHttp
import cc.slokker.goatremote.brands.BrandLink
import cc.slokker.goatremote.brands.BrandLinks
import cc.slokker.goatremote.brands.PinPairing
import cc.slokker.goatremote.brands.WrongPinException
import cc.slokker.goatremote.brands.BrandTokens
import cc.slokker.goatremote.brands.LgLink
import cc.slokker.goatremote.brands.RokuLink
import cc.slokker.goatremote.brands.SamsungLink
import cc.slokker.goatremote.data.SavedTv
import cc.slokker.goatremote.data.TvKind
import cc.slokker.goatremote.tv.IdentityStore
import cc.slokker.goatremote.tv.NotPairedException
import cc.slokker.goatremote.tv.Pairing
import cc.slokker.goatremote.tv.RsaKey
import cc.slokker.goatremote.tv.TvSocket
import cc.slokker.goatremote.tv.UnreachableException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Em que passo vai um emparelhamento. */
sealed interface Phase {
    data object Connecting : Phase
    data class WaitingCode(val retry: Boolean) : Phase
    data object Checking : Phase
    /** Other brands: the TV asks its owner to accept the phone, on screen. */
    data object WaitingApproval : Phase
    /** Apple TV: no PIN on its screen, so what to change in its settings. [closed]: it said that it takes no new devices. */
    data class NoPin(val closed: Boolean) : Phase
    data object Done : Phase
    data class Failed(val why: String) : Phase
}

/** Um emparelhamento: liga à TV, a TV mostra o código e espera-se que a pessoa o escreva. */
class PairingModel(
    val name: String,
    private val tvId: String,
    private var host: String?,
    val kind: TvKind,
    private var port: Int?,
    /** Apple TV: it announces that it takes no new devices. */
    private val closed: Boolean,
    /** Onde corre (o do view model: sobrevive às folhas). */
    private val scope: CoroutineScope,
    /** Para as credenciais da Apple TV. */
    private val context: Context,
    private val identities: IdentityStore,
    private val deviceName: () -> String,
    /** O _i estável que a Apple TV vê. */
    private val stableId: () -> String,
    /** Emparelhada: guardar e ligar. */
    private val onPaired: (SavedTv) -> Unit,
    /** O diálogo fecha-se (0,7 s depois de emparelhar, para se ver o "feito"). */
    private val onDone: (PairingModel) -> Unit,
) {
    private var phaseValue by mutableStateOf<Phase>(Phase.Connecting)
    var phase: Phase
        get() = phaseValue
        private set(value) {
            if (value != phaseValue) DebugLog.add("Pairing $name: $value")
            phaseValue = value
        }

    /** O código que a TV mostra: 6 caracteres hexadecimais (Android TV) ou um PIN de 4 algarismos (Apple TV e outras marcas). */
    val codeLength: Int get() = if (kind.usesPin) 4 else Pairing.CODE_LENGTH

    /** Apple TV: ask for the PIN over AirPlay (see [noPin]). */
    private var usingAirPlay = false
    /** How many times the help for a missing PIN was shown. */
    var noPinCount by mutableIntStateOf(0)
        private set

    private var code: CompletableDeferred<String>? = null
    private var job: Job? = null
    private var socket: TvSocket? = null
    private var airPlay: RawHttp? = null

    fun start() {
        DebugLog.add("Pairing $name ($kind) started")
        // Don't ask for a PIN that won't show up: first, what to change.
        if (closed && noPinCount == 0) return noPin(closed = true)
        job = scope.launch {
            when {
                kind == TvKind.APPLE -> runApple()
                kind.isBrand -> runBrand()
                else -> runAndroid()
            }
        }
    }

    private suspend fun runAndroid() {
        try {
            val host = host ?: throw UnreachableException(Strings.couldntFindTheTvOnThe)
            DebugLog.add("Pairing: TV at $host:${Pairing.PORT}")
            val identity = withContext(Dispatchers.IO) { identities.get() }
            val socket = TvSocket.open(host, Pairing.PORT, identity)
            DebugLog.add("Pairing: TLS open")
            this.socket = socket
            val server = socket.serverCertificate?.let(RsaKey::of)
                ?: throw UnreachableException(Strings.theTvsCertificateIsUnreadable)
            val client = RsaKey.of(identity.certificate)!!
            Pairing.run(
                clientName = deviceName(),
                client = client,
                server = server,
                send = { socket.send(it) },
                receive = { withContext(Dispatchers.IO) { socket.receive() } },
                askCode = { retry -> askCode(retry) },
            )
            socket.close()
            phase = Phase.Done
            onPaired(SavedTv(tvId, name, host))
            delay(DONE_SHOWN_MS)
            onDone(this)
        } catch (e: kotlinx.coroutines.CancellationException) {
            socket?.close()
        } catch (e: Exception) {
            DebugLog.add("Pairing failed: $e")
            socket?.close()
            if (currentCoroutineContext().isActive) phase = Phase.Failed(explain(e))
        }
    }

    /**
     * Other brands. Roku and Xiaomi let any phone in; Samsung and LG ask their owner on the TV; the others show a PIN. The
     * connection made here only pairs: the remote then connects as usual.
     */
    private suspend fun runBrand() {
        var link: BrandLink? = null
        try {
            val host = host ?: throw UnreachableException(Strings.couldntFindTheTvOnThe)
            DebugLog.add("Pairing: $kind at $host")
            val tokens = BrandTokens.of(context)
            when (kind) {
                TvKind.ROKU -> {
                    link = RokuLink(host)
                    link.connect()
                }
                TvKind.SAMSUNG -> {
                    phase = Phase.WaitingApproval
                    val samsung = SamsungLink(host, tokens.get(tvId), answerMs = SamsungLink.APPROVAL_MS).also { link = it }
                    samsung.connect()
                    samsung.token?.let { tokens.put(tvId, it) }
                }
                TvKind.LG -> {
                    phase = Phase.WaitingApproval
                    val lg = LgLink(host, tokens.get(tvId), answerMs = LgLink.APPROVAL_MS).also { link = it }
                    lg.connect()
                    lg.clientKey?.let { tokens.put(tvId, it) }
                }
                else -> {
                    // VIZIO, Philips, Panasonic and Fire TV show a PIN (some older sets need none); Xiaomi lets any
                    // phone in.
                    val made = BrandLinks.make(kind, host, port, null).also { link = it }
                    if (made is PinPairing) {
                        if (made.showPin()) made.sendPin(askCode(false))
                        phase = Phase.Checking
                        tokens.put(tvId, made.keep.orEmpty())
                    }
                    made.connect()
                }
            }
            link?.close()
            phase = Phase.Done
            onPaired(SavedTv(tvId, name, host, kind, port))
            delay(DONE_SHOWN_MS)
            onDone(this)
        } catch (e: kotlinx.coroutines.CancellationException) {
            link?.close()
        } catch (e: Exception) {
            DebugLog.add("Pairing failed: $e")
            link?.close()
            if (currentCoroutineContext().isActive) {
                phase = Phase.Failed(if (e is NotPairedException) Strings.theTvDidntLetThePhoneIn else explain(e))
            }
        }
    }

    /** Apple TV: SRP com o PIN, e as credenciais ficam guardadas. */
    private suspend fun runApple() {
        try {
            val host = host
            val port = port
            if (host == null || port == null) {
                throw UnreachableException(Strings.couldntFindTheTvOnThe)
            }
            DebugLog.add("Pairing: Apple TV at $host:$port${if (usingAirPlay) " (via AirPlay)" else ""}")
            if (usingAirPlay) {
                val previous = CompanionCredentials.load(context, tvId)
                val http = RawHttp(host, AirPlayPairing.PORT).also { airPlay = it }
                val creds = AirPlayPairing.pair(http, deviceName()) { askCode(false) }
                CompanionCredentials.save(context, tvId, creds)
                // A experiência: a chave do AirPlay serve no Companion (o comando)? Liga-se já para saber.
                phase = Phase.Checking
                val link = AppleTvLink(host, port, { CompanionCredentials.load(context, tvId) },
                    { CompanionCredentials.save(context, tvId, it) }, deviceName(), stableId())
                try {
                    link.connect()
                    link.close()
                    DebugLog.add("AirPlay pairing: the Apple TV accepts the AirPlay key for the remote")
                } catch (e: Exception) {
                    link.close()
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    // Uma tentativa falhada não estraga um emparelhamento que já funcionava.
                    if (previous != null) CompanionCredentials.save(context, tvId, previous)
                    else CompanionCredentials.delete(context, tvId)
                    DebugLog.add("AirPlay pairing: the Apple TV doesn't accept the AirPlay key for the remote: $e")
                    throw AirPlayPairing.NotForRemote()
                }
            } else {
                val creds = AppleTvPairing.pair(host, port, deviceName()) { askCode(false) }
                CompanionCredentials.save(context, tvId, creds)
            }
            phase = Phase.Done
            onPaired(SavedTv(tvId, name, host, TvKind.APPLE, port))
            delay(DONE_SHOWN_MS)
            onDone(this)
        } catch (e: kotlinx.coroutines.CancellationException) {
            DebugLog.add("Pairing cancelled")
            return
        } catch (e: Exception) {
            DebugLog.add("Pairing failed: $e")
            // Um "tentar outra vez" (ou o AirPlay) já começou outro: este não mexe no ecrã.
            if (!currentCoroutineContext().isActive) return
            // It takes no new devices: what to change, instead of only saying so.
            if (e is AppleTvPairing.Refused && e.code == 6) return noPin(closed = true)
            // Asked for the PIN, the TV didn't even answer, or AirPlay is switched off there: the same help.
            if (e is AppleTvPairing.NoAnswer || usingAirPlay && phase == Phase.Connecting) return noPin()
            // What AirPlay gave doesn't work for the remote: trying again that way would end the same.
            if (e is AirPlayPairing.NotForRemote) usingAirPlay = false
            phase = Phase.Failed(explain(e))
        }
    }

    private suspend fun askCode(retry: Boolean): String {
        val deferred = CompletableDeferred<String>()
        code = deferred
        phase = Phase.WaitingCode(retry)
        return deferred.await()
    }

    /** O código que a pessoa escreveu. */
    fun submit(value: String) {
        val deferred = code ?: return
        code = null
        phase = Phase.Checking
        deferred.complete(value)
    }

    /**
     * "No PIN on the TV?": what to change on the Apple TV. Then [showPin] asks for it again: first the same way, and if it
     * still doesn't show up, in turns over AirPlay (see [AirPlayPairing]), because some Apple TVs only show it one of the two
     * ways. Not at once, because what AirPlay gives may not work for the remote. [closed]: it lets no new devices in.
     */
    fun noPin(closed: Boolean = false) {
        cancel()
        noPinCount++
        usingAirPlay = !closed && noPinCount > 1 && !usingAirPlay
        phase = Phase.NoPin(closed)
    }

    fun showPin() {
        DebugLog.add("Pairing: asking for the PIN again ($noPinCount)")
        phase = Phase.Connecting
        start()
    }

    /** Recomeça (a TV volta a mostrar um código novo). */
    fun retry() {
        cancel()
        phase = Phase.Connecting
        start()
    }

    fun cancel() {
        code?.cancel()
        code = null
        job?.cancel()
        socket?.close()
        airPlay?.close()
    }

    private companion object {
        /** O "feito" fica à vista um bocado antes de o diálogo fechar (o mesmo que no iPhone). */
        const val DONE_SHOWN_MS = 700L
    }

    private fun explain(e: Exception): String = when (e) {
        is Pairing.Rejected -> Lf("The TV refused ({0}). Try again.", "A TV recusou ({0}). Tenta outra vez.", e.status)
        is NotPairedException, is java.io.EOFException ->
            Strings.theTvClosedTheConnectionTry
        is java.net.SocketTimeoutException -> Strings.theTvDidntAnswer
        is AppleTvPairing.WrongPin, is WrongPinException -> Strings.wrongPinTryAgainTheTv
        is AppleTvPairing.Refused -> appleRefusal(e.code, e.retryAfter)
        is AirPlayPairing.NotForRemote ->
            Strings.thePinWorkedOverAirplayBut
        is CompanionConnection.TvError -> Lf("The TV refused: {0}", "A TV recusou: {0}", e.message)
        else -> describe(e)
    }
}

/** O que quer dizer cada recusa da Apple TV (códigos de erro do emparelhamento HomeKit). */
private fun appleRefusal(code: Int, retryAfter: Int?): String = when (code) {
    3 -> {
        val wait = retryAfter?.let { if (it >= 90) Lf("{0} minutes", "{0} minutos", (it + 59) / 60) else Lf("{0} seconds", "{0} segundos", it) }
            ?: Strings.aFewMinutes
        Lf("After several tries, the Apple TV is blocking pairing for a while. Wait {0} (or restart the Apple TV) and try again with the Apple TV awake and on screen.",
            "Depois de várias tentativas, a Apple TV bloqueou o emparelhamento por um bocado. Espera {0} (ou reinicia a Apple TV) e tenta outra vez com a Apple TV ligada e no ecrã.", wait)
    }
    4 -> Strings.theAppleTvHasTooMany
    5 -> Strings.tooManyWrongPinsRestartThe
    7 -> Strings.theAppleTvIsBusyPairing
    else -> Lf("The Apple TV refused (code {0}). Try again.", "A Apple TV recusou (código {0}). Tenta outra vez.", code)
}
