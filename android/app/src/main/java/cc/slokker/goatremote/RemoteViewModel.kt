package cc.slokker.goatremote

import cc.slokker.goatremote.data.TvReply
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cc.slokker.goatremote.apple.AirPlayPairing
import cc.slokker.goatremote.apple.AppleTvLink
import cc.slokker.goatremote.apple.AppleTvPairing
import cc.slokker.goatremote.apple.CompanionConnection
import cc.slokker.goatremote.apple.CompanionCredentials
import cc.slokker.goatremote.apple.RawHttp
import cc.slokker.goatremote.data.AppCatalog
import cc.slokker.goatremote.data.AppStoreArtwork
import cc.slokker.goatremote.data.ChannelGuide
import cc.slokker.goatremote.data.GoatTvApi
import cc.slokker.goatremote.data.LauncherApi
import cc.slokker.goatremote.data.WakeOnLan
import cc.slokker.goatremote.data.ChannelList
import cc.slokker.goatremote.data.FoundTv
import cc.slokker.goatremote.data.GoatTvChannels
import cc.slokker.goatremote.data.AppLinks
import cc.slokker.goatremote.data.LauncherApps
import cc.slokker.goatremote.data.LauncherMemory
import cc.slokker.goatremote.data.ChannelsOutcome
import cc.slokker.goatremote.data.ConnectPolicy
import cc.slokker.goatremote.data.NowOutcome
import cc.slokker.goatremote.data.PlayStep
import cc.slokker.goatremote.data.RecentApps
import cc.slokker.goatremote.data.VolumeRoute
import cc.slokker.goatremote.data.VolumeRouter
import cc.slokker.goatremote.data.VolumeProblem
import cc.slokker.goatremote.data.Zap
import cc.slokker.goatremote.data.NowInfo
import cc.slokker.goatremote.data.PrefKeys
import cc.slokker.goatremote.data.SavedTv
import cc.slokker.goatremote.data.TvApp
import cc.slokker.goatremote.data.TvChannel
import cc.slokker.goatremote.data.TvFinder
import cc.slokker.goatremote.data.TvKind
import cc.slokker.goatremote.data.YouTubeSearch
import cc.slokker.goatremote.data.TvStore
import cc.slokker.goatremote.tv.AndroidTvLink
import cc.slokker.goatremote.brands.BrandLink
import cc.slokker.goatremote.brands.BrandScan
import cc.slokker.goatremote.brands.BrandTokens
import cc.slokker.goatremote.brands.BrandLinks
import cc.slokker.goatremote.tv.IdentityStore
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.tv.KeyDirection
import cc.slokker.goatremote.tv.LauncherVolume
import cc.slokker.goatremote.tv.NotPairedException
import cc.slokker.goatremote.tv.Pairing
import cc.slokker.goatremote.tv.RemoteProtocol
import cc.slokker.goatremote.tv.RsaKey
import cc.slokker.goatremote.tv.TvControl
import cc.slokker.goatremote.tv.TvSocket
import cc.slokker.goatremote.tv.TvState
import cc.slokker.goatremote.tv.UnreachableException
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** O meio do comando: a superfície de toque (deslizar), as setas com o OK ou os números, como num comando físico. */
enum class RemoteLayout {
    TOUCH, DPAD, NUMBERS;

    companion object {
        /** O guardado (o nome, "TOUCH" ou "DPAD"); sem ele, quem tinha as "setas nas bordas" ligadas começa nas setas. */
        fun saved(value: String?, dpadTaps: Boolean): RemoteLayout =
            value?.let { saved -> entries.firstOrNull { it.name == saved } } ?: if (dpadTaps) DPAD else TOUCH
    }
}

/** O estado da app: as TVs, a ligação à escolhida e o emparelhamento. */
class RemoteViewModel(app: Application) : AndroidViewModel(app) {
    sealed interface Status {
        data object NoTv : Status
        data object Connecting : Status
        data object Connected : Status
        /** A TV não aceita este telemóvel: emparelhar (outra vez). */
        data object NotPaired : Status
        data class Unreachable(val why: String) : Status
    }

    internal val appContext: Context get() = getApplication()
    private val context: Context get() = appContext
    private val store = TvStore(app)
    private val prefs = app.getSharedPreferences(PrefKeys.OPTIONS_PREFS, Context.MODE_PRIVATE)
    private val launcherMemory = LauncherMemory(prefs)
    internal val identities = IdentityStore(File(app.filesDir, "identity"))
    val finder = TvFinder(app)


    var tvs by mutableStateOf(store.all)
        private set
    var current by mutableStateOf(store.current)
        private set
    /** A sessão da TV escolhida: tudo o que é dela (ver [TvSession]). */
    private var session by mutableStateOf(TvSession(store.current?.id, loadRecents(store.current?.id), hasGoatTv(store.current?.id)))

    var status: Status
        get() = session.status
        private set(value) {
            if (value != session.status) DebugLog.add("Status: $value" + (current?.let { " (${it.name}, ${it.kind})" } ?: ""))
            session.status = value
        }
    var state: TvState
        get() = session.state
        private set(value) { session.state = value }
    /** As apps que se viu abertas nesta TV (as mais recentes primeiro), para as abrir com um toque. */
    var recentApps: List<String>
        get() = session.recentApps
        private set(value) { session.recentApps = value }
    /** As apps instaladas na TV, se ela tiver o GoatLauncher (que as dá na rede de casa); vazio sem ele. */
    var installedApps: List<TvApp>
        get() = session.installedApps
        private set(value) { session.installedApps = value }

    /** A TV tem o GoatTV com os canais para o telemóvel (já respondeu a /channels): mostra-se o botão Canais. */
    var hasChannels: Boolean
        get() = session.hasChannels
        private set(value) { session.hasChannels = value }
    /** A lista de canais do GoatTV (null enquanto não veio, ou com o GoatTV fechado). */
    var channels: ChannelList?
        get() = session.channels
        private set(value) { session.channels = value }
    var channelsStatus: ChannelsStatus
        get() = session.channelsStatus
        private set(value) { session.channelsStatus = value }
    /** A abrir o GoatTV na TV, à espera de que dê os canais. */
    var openingGoatTv: Boolean
        get() = session.openingGoatTv
        private set(value) { session.openingGoatTv = value }
    /** O programa do canal que o GoatTV está a dar (null sem guia, ou num GoatTV antigo, sem o /now). */
    var nowInfo: NowInfo?
        get() = session.nowInfo
        private set(value) { session.nowInfo = value }
    /** O que dá agora e a seguir em cada canal (null sem guia, ou num GoatTV antigo, sem o /guide). */
    var guide: ChannelGuide?
        get() = session.guide
        private set(value) { session.guide = value }
    /** Porque é que o último canal não mudou (null: nada a dizer). */
    var playProblem: String?
        get() = session.playProblem
        private set(value) { session.playProblem = value }

    /** O emparelhamento em curso (o diálogo mostra-o). */
    var pairing by mutableStateOf<PairingModel?>(null)
    /** A TV abriu uma caixa de texto: mostra-se o teclado. */
    var showKeyboard by mutableStateOf(false)
    /** Pede ao comando que feche as folhas abertas antes de mostrar o emparelhamento. */
    var closeSheets by mutableIntStateOf(0)
        private set
    /** Muda quando o volume da TV muda (o indicador aparece um bocado). */
    var volumeChanged by mutableIntStateOf(0)
        private set

    // Opções (Mais → Opções).
    private val options = Options(prefs)
    val haptics: Boolean get() = options.haptics
    /** Os botões de volume do telemóvel mexem no volume da TV (com a app aberta). */
    val volumeButtons: Boolean get() = options.volumeButtons
    /** Superfície de toque ou setas (D-pad). */
    val layout: RemoteLayout get() = options.layout
    /** Number keys (Mais → Opções): the Numbers layout, off by default. */
    val numberKeys: Boolean get() = options.numberKeys
    /** The Numbers layout is offered when switched on, and never for an Apple TV (it has no number keys). */
    val numbersAvailable: Boolean get() = numberKeys && numberKeysApply
    /** Number keys only means something for an Android TV: the option is hidden while an Apple TV is chosen. */
    val numberKeysApply: Boolean get() = current?.kind != TvKind.APPLE
    /** The layout on screen: Numbers falls back to the arrows where it isn't offered (the choice stays saved). */
    val shownLayout: RemoteLayout get() = if (layout == RemoteLayout.NUMBERS && !numbersAvailable) RemoteLayout.DPAD else layout

    fun changeHaptics(on: Boolean) = options.changeHaptics(on)
    fun changeNumberKeys(on: Boolean) = options.changeNumberKeys(on)
    /** Key names (Mais → Opções): the names under the keys at the bottom of the remote, on by default. */
    val keyNames: Boolean get() = options.keyNames
    fun changeKeyNames(on: Boolean) = options.changeKeyNames(on)
    /** Switch sides (Settings, on a tablet on its side): the arrows on the right, off by default. */
    val switchSides: Boolean get() = options.switchSides
    fun changeSwitchSides(on: Boolean) = options.changeSwitchSides(on)
    /** Dark, white or following the phone (Mais → Opções → Tema). */
    val theme: ThemeChoice get() = options.theme
    fun changeTheme(new: ThemeChoice) = options.changeTheme(new)
    fun changeVolumeButtons(on: Boolean) = options.changeVolumeButtons(on)
    fun changeLayout(new: RemoteLayout) = options.changeLayout(new)

    private var link: TvControl?
        get() = session.link
        set(value) {
            // A ligação mudou: o teclado fecha-se e o que lá estava escrito não passa para a próxima.
            if (value !== session.link) {
                showKeyboard = false
                state = state.copy(textValue = "", textLabel = null, keyboardRequests = 0)
            }
            session.link = value
        }
    private var autoReconnect: Job?
        get() = session.autoReconnect
        set(value) { session.autoReconnect = value }
    private val appleArtwork get() = session.appleArtwork
    /** As teclas mantidas da TV escolhida: os controlos do ecrã chamam [KeyHold.end] quando saem. */
    val keyHold: KeyHold get() = session.keyHold
    private val scope get() = session.scope

    /** Fecha a sessão da TV que estava e começa a de [tv]: nada passa de uma TV para a outra. */
    private fun startSession(tv: SavedTv?) {
        session.close()
        showKeyboard = false
        session = TvSession(tv?.id, loadRecents(tv?.id), hasGoatTv(tv?.id))
        watchNow()
    }

    private fun hasGoatTv(tvId: String?) = tvId?.let { prefs.getBoolean(PrefKeys.goatTv(it), false) } ?: false

    private val vibrator = app.getSystemService(Vibrator::class.java)

    /** Many tablets have nothing to vibrate with: there the option is left out. */
    val canVibrate: Boolean get() = vibrator?.hasVibrator() == true

    val deviceName: String
        get() = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL

    // ---- Ligação ----

    /**
     * Liga à TV escolhida. Uma falha que não seja "não emparelhado" tenta mais uma vez daí a pouco: a SHIELD, por
     * exemplo, recusa a primeira ligação logo a seguir a emparelhar. "Não emparelhado" tenta mais três vezes (uns 12 s)
     * antes de se mostrar: a TV às vezes recusa um telemóvel que conhece (a SHIELD, logo a seguir a mudar de canal,
     * fecha a ligação e recusa as seguintes durante uns segundos).
     */
    fun connect(retry: Boolean = true, wake: Boolean = false, quiet: Boolean = false) {
        val tv = current ?: run { status = Status.NoTv; return }
        if (link != null && (status == Status.Connected || status == Status.Connecting)) return
        autoReconnect?.cancel()
        link?.close()
        DebugLog.add("Connecting to ${tv.name} (${tv.kind}, ${tv.host}${tv.port?.let { ":$it" } ?: ""})${if (quiet) " quietly" else ""}")
        // Em silêncio (já se mostra que não chega à TV): o aviso fica até ligar mesmo.
        if (!quiet) status = Status.Connecting
        val link = makeLink(tv)
        this.link = link
        val session = session
        (link as? AppleTvLink)?.onApps = { apps -> scope.launch { appleApps(apps, tv) } }
        link.onClose = {
            session.scope.launch {
                if (this@RemoteViewModel.link === link) {
                    this@RemoteViewModel.link = null
                    // Fechou logo a seguir a um link market://: esta TV recusa-os (a SHIELD), não se mandam mais.
                    val sent = session.marketLinkSentAt
                    session.marketLinkSentAt = 0L
                    if (sent != 0L && AppLinks.refused(System.currentTimeMillis() - sent)) {
                        launcherMemory.setRefusesAppLinks(tv.id)
                        DebugLog.add("${tv.name} closed the connection after an app link: no more app links to it")
                    }
                    // Liga outra vez sem incomodar; se voltar a fechar logo a seguir, aí sim mostra-se o aviso.
                    val decision = ConnectPolicy.next(ConnectPolicy.Failure.CLOSED, session.notPairedRetries, true, tv.kind,
                        System.currentTimeMillis() - session.lastAutoReconnect)
                    if (decision is ConnectPolicy.Decision.Retry) {
                        session.lastAutoReconnect = System.currentTimeMillis()
                        DebugLog.add("Reconnecting to ${tv.name}")
                        status = Status.Connecting
                        retryLater(tv, decision)
                    } else {
                        status = Status.Unreachable(Strings.theTvClosedTheConnection)
                        keepTrying(tv)
                    }
                }
            }
        }
        session.stateJob?.cancel()
        session.stateJob = scope.launch { link.state.collect { if (this@RemoteViewModel.link === link) update(it) } }
        scope.launch {
            try {
                link.connect()
                if (this@RemoteViewModel.link !== link) return@launch
                (link as? AndroidTvLink)?.certificate?.let { store.pinCertificate(tv.id, it) }
                session.notPairedRetries = 0
                status = Status.Connected
                session.withoutNow = false
                session.withoutGuide = false
                update(link.state.value)
                refreshApps()
                refreshChannels()
            } catch (e: NotPairedException) {
                DebugLog.add("Connect: not paired ($e)")
                if (this@RemoteViewModel.link !== link) return@launch
                this@RemoteViewModel.link = null
                val decision = ConnectPolicy.next(ConnectPolicy.Failure.NOT_PAIRED, session.notPairedRetries, retry, tv.kind, 0)
                if (decision is ConnectPolicy.Decision.Retry) {
                    session.notPairedRetries++
                    DebugLog.add("Not paired: trying again (${session.notPairedRetries})")
                    retryLater(tv, decision)
                    return@launch
                }
                session.notPairedRetries = 0
                status = Status.NotPaired
            } catch (e: Exception) {
                DebugLog.add("Connect failed${if (retry) " (will retry)" else ""}: $e")
                if (this@RemoteViewModel.link !== link) return@launch
                // Só quando foi a pessoa a ligar (abrir a app): uma tentativa automática não acorda a TV que se desligou.
                if (wake && tv.kind == TvKind.ANDROID) wakeIfAsleep(tv)
                this@RemoteViewModel.link = null
                link.close()
                when (val decision = ConnectPolicy.next(ConnectPolicy.Failure.FAILED, session.notPairedRetries, retry, tv.kind, 0)) {
                    is ConnectPolicy.Decision.Retry -> retryLater(tv, decision)
                    is ConnectPolicy.Decision.Give -> {
                        status = Status.Unreachable(describe(e))
                        keepTrying(tv)
                    }
                }
            }
        }
    }

    /** No autoReconnect: ir para segundo plano (disconnect) ou mudar de TV cancela esta tentativa. */
    private fun retryLater(tv: SavedTv, decision: ConnectPolicy.Decision.Retry) {
        autoReconnect = scope.launch {
            delay(decision.delayMs)
            if (this@RemoteViewModel.link == null && current?.id == tv.id)
                connect(retry = decision.retryOnFailure, quiet = status is Status.Unreachable)
        }
    }

    /** Sem chegar à TV: com a app aberta, tenta outra vez em silêncio a cada 10 s (o aviso fica até ligar). */
    private fun keepTrying(tv: SavedTv) = retryLater(tv, ConnectPolicy.Decision.Retry(ConnectPolicy.KEEP_TRYING_MS, retryOnFailure = false))

    /** A app ficou à frente: liga (e, se a TV não responder, acorda-a pela rede). */
    fun appStarted() {
        inFront = true
        connect(wake = true)
    }

    /** A app foi para segundo plano: larga a TV até voltar. */
    fun appStopped() {
        inFront = false
        disconnect()
    }

    private var inFront = false

    /** O Wi-Fi voltou (ou mudou): sem ligação, liga já, sem esperar pela próxima tentativa. */
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            viewModelScope.launch {
                if (!inFront || current == null || link != null || status is Status.NotPaired) return@launch
                DebugLog.add("Network available: reconnecting")
                connect(quiet = status is Status.Unreachable)
            }
        }
    }

    init {
        val wifi = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build()
        runCatching { app.getSystemService(ConnectivityManager::class.java)?.registerNetworkCallback(wifi, networkCallback) }
            .onFailure { DebugLog.add("Network callback: $it") }
    }

    fun disconnect() {
        autoReconnect?.cancel()
        link?.close()
        link = null
        if (current != null) status = Status.Connecting
    }

    fun reconnect() {
        link?.close()
        link = null
        connect()
    }

    private fun update(new: TvState) {
        val old = state
        state = new
        if (new.keyboardRequests > old.keyboardRequests) showKeyboard = true
        // Ao ligar, a TV manda vários valores seguidos (na SHIELD, com HDMI-CEC, acaba em 0): isso não é mudar o volume.
        if (old.volume == null && new.volume != null) session.volumeSettlesAt = System.currentTimeMillis() + VolumeRoute.SETTLE_MS
        if (VolumeRoute.changed(old.volume to old.muted, new.volume to new.muted, volumeUnknown,
                System.currentTimeMillis() >= session.volumeSettlesAt)) volumeChanged++
        val app = new.currentApp
        // O YouTube voltou depois de a TV perguntar que app usar: a pesquisa vazia ainda está a abrir.
        if (youTubeTyping && app != old.currentApp && YouTubeSearch.handles(app) && !YouTubeSearch.handles(old.currentApp)) {
            typeReadyAt = System.currentTimeMillis() + YouTubeSearch.READY_MS
        }
        // O GoatTV veio para a frente: o canal que está a dar pode ter mudado.
        if (app == GoatTvChannels.ANDROID_PACKAGE && app != old.currentApp && hasChannels) refreshChannels()
        if (app != old.currentApp) RecentApps.push(recentApps, app)?.let { recents ->
            recentApps = recents
            current?.id?.let { prefs.edit().putString(PrefKeys.recents(it), JSONArray(recents).toString()).apply() }
        }
    }

    private fun loadRecents(id: String?): List<String> {
        id ?: return emptyList()
        val saved = runCatching {
            val array = JSONArray(prefs.getString(PrefKeys.recents(id), "[]"))
            (0 until array.length()).map { array.getString(it) }
        }.getOrNull() ?: return emptyList()
        // O que não for um nome de pacote não volta a ler-se.
        val recents = RecentApps.sanitize(saved)
        if (recents != saved) prefs.edit().putString(PrefKeys.recents(id), JSONArray(recents).toString()).apply()
        return recents
    }

    /** A ligação certa para o tipo de TV. */
    private fun makeLink(tv: SavedTv): TvControl = when (tv.kind) {
        TvKind.APPLE -> AppleTvLink(tv.host, tv.port ?: AppleTvLink.DEFAULT_PORT, { CompanionCredentials.load(context, tv.id) },
            { CompanionCredentials.save(context, tv.id, it) }, deviceName, stableId())
        TvKind.ANDROID -> AndroidTvLink(tv.host, { identities.get(tv.identity) }, BuildConfig.VERSION_NAME, Build.MODEL, store.certificate(tv.id))
        else -> BrandLinks.make(tv.kind, tv.host, tv.port, BrandTokens.of(context).get(tv.id))
    }.also { link ->
        (link as? BrandLink)?.onApps = { apps -> scope.launch { if (current?.id == tv.id) installedApps = apps } }
    }

    internal fun stableId(): String = prefs.getString(PrefKeys.COMPANION_ID, null) ?: (0 until 6)
        .joinToString("") { "%02x".format((0..255).random()) }
        .also { prefs.edit().putString(PrefKeys.COMPANION_ID, it).apply() }

    // ---- Apps da TV (GoatLauncher; na Apple TV, a própria TV) ----

    /** A lista que a Apple TV dá (sem ícones): os ícones vêm da App Store, pelo bundle id. */
    private fun appleApps(apps: Map<String, String>, tv: SavedTv) {
        if (current?.id != tv.id) return
        installedApps = apps.map { (id, name) -> TvApp(id, name.replace(' ', ' ')) }.sortedBy { it.label.lowercase() }
        for (app in installedApps) {
            if (appleArtwork.containsKey(app.pkg) || app.pkg.startsWith("com.apple.")) continue
            scope.launch {
                val art = AppStoreArtwork.lookup(app.pkg)
                if (!art.isNullOrEmpty()) appleArtwork[app.pkg] = art
            }
        }
    }

    /** Abre uma app da lista (Android: pelo pacote; Apple TV: pelo bundle id). */
    fun launch(app: TvApp, haptic: Boolean = true) {
        val tv = current
        if (tv == null || tv.kind != TvKind.ANDROID || hasLauncher(tv.id) == false) {
            return open(if (tv?.kind == TvKind.APPLE || tv?.kind?.isBrand == true) app.pkg else app.link, haptic)
        }
        // Pelo GoatLauncher: a SHIELD recusa o link do comando e fecha a ligação. A dormir, a TV não deixa as apps usar
        // a rede (o launcher não responde): acorda-se primeiro. Um 409 é o launcher sem poder abrir apps a partir do
        // fundo: o Home põe-no à frente. Insiste-se um pouco antes de ir ao link.
        if (haptic && haptics) vibrate(false)
        DebugLog.add("Open app via launcher: ${app.pkg}")
        if (state.isOn == false && status == Status.Connected) {
            DebugLog.add("The TV is asleep: waking it first")
            link?.key(Key.WAKEUP)
        }
        val session = session
        session.launchJob?.cancel()
        session.launchJob = scope.launch {
            val started = System.currentTimeMillis()
            var answer: Int
            var pressedHome = false
            while (true) {
                answer = LauncherApi(tv.host).open(app.pkg)
                if (current?.id != tv.id) return@launch
                val elapsed = System.currentTimeMillis() - started
                if (!LauncherApps.openRetries(answer) || elapsed + LauncherApps.OPEN_RETRY_MS >= LauncherApps.OPEN_PATIENCE_MS) break
                val remote = link
                if (LauncherApps.pressesHome(answer) && !pressedHome && remote != null && status == Status.Connected) {
                    pressedHome = true
                    DebugLog.add("Launcher can't open apps from the background (HTTP $answer): pressing Home first")
                    remote.key(Key.HOME)
                } else {
                    DebugLog.add("Launcher didn't open it yet (HTTP $answer), trying again")
                }
                delay(LauncherApps.OPEN_RETRY_MS)
            }
            if (!LauncherApps.openFallsBack(answer)) return@launch
            if (launcherMemory.refusesAppLinks(tv.id)) {
                DebugLog.add("Launcher didn't open it (HTTP $answer); this TV refuses the remote's app links")
                return@launch
            }
            DebugLog.add("Launcher didn't open it (HTTP $answer), using the remote's link")
            open(app.link, haptic = false)
        }
    }

    /** Pede a lista de apps ao GoatLauncher da TV (porta 6470). Sem ele, fica vazia e usam-se as apps vistas. */
    fun refreshApps() {
        val tv = current ?: return
        // The Apple TV and the other brands give their own list (onApps), when connected.
        if (tv.kind != TvKind.ANDROID) return
        scope.launch {
            val apps = LauncherApi(tv.host).apps()
            if (apps != null) setLauncher(tv.id, true)
            if (apps != null && current?.id == tv.id) installedApps = apps
            if (apps != null) learnMac(tv)
        }
    }

    // ---- GoatLauncher as the TV's companion (port 6470) ----

    /** Asks the launcher of the TV in use (see LauncherApi.command): status, continue, sleep_timer, family… */
    suspend fun askTv(name: String, args: Map<String, String> = emptyMap()): TvReply {
        val tv = current ?: return TvReply.Failed("no_tv")
        if (tv.kind != TvKind.ANDROID) return TvReply.Failed("no_launcher")
        val reply = LauncherApi(tv.host).command(name, args)
        if (name == "status" && reply is TvReply.Json) saveMac(tv, reply.value.optString("mac"))
        return reply
    }

    /** True when the TV in use has GoatLauncher (or might: not known yet). */
    val tvHasLauncher: Boolean get() = current?.let { it.kind == TvKind.ANDROID && hasLauncher(it.id) != false } == true

    /** GoatLauncher's status carries the TV's network address: kept for Wake-on-LAN (see [wakeIfAsleep]). */
    private suspend fun learnMac(tv: SavedTv) {
        val reply = LauncherApi(tv.host).command("status")
        if (reply is TvReply.Json) saveMac(tv, reply.value.optString("mac"))
    }

    private fun saveMac(tv: SavedTv, mac: String?) {
        if (!WakeOnLan.isMac(mac) || prefs.getString(PrefKeys.mac(tv.id), null) == mac) return
        prefs.edit().putString(PrefKeys.mac(tv.id), mac).apply()
        DebugLog.add("Saved the TV's network address for Wake-on-LAN")
    }

    private var lastWake = 0L

    /** The TV didn't answer: if its address is known, wakes it over the network (at most once every 20 s). */
    private fun wakeIfAsleep(tv: SavedTv) {
        val mac = prefs.getString(PrefKeys.mac(tv.id), null) ?: return
        if (System.currentTimeMillis() - lastWake < WAKE_EVERY_MS) return
        lastWake = System.currentTimeMillis()
        scope.launch {
            val sent = WakeOnLan.send(mac, tv.host)
            DebugLog.add(if (sent) "Wake-on-LAN sent to ${tv.name}" else "Wake-on-LAN couldn't be sent")
        }
    }

    /** O banner (ou ícone) de uma app, dado pelo GoatLauncher (ou, na Apple TV, o da App Store). */
    fun iconUrl(pkg: String): String? {
        val tv = current ?: return null
        return when {
            tv.kind == TvKind.APPLE -> appleArtwork[pkg]
            tv.kind.isBrand -> (link as? BrandLink)?.iconUrl(pkg)
            else -> LauncherApi(tv.host).iconUrl(pkg)
        }
    }

    // ---- Canais do GoatTV (porta 6471) ----

    enum class ChannelsStatus {
        UNKNOWN,
        READY,
        /** Ligação recusada ou 503: o GoatTV não está aberto (ou ainda não carregou a lista). */
        CLOSED,
        FAILED,
    }


    /** Pede a lista ao GoatTV da TV. Ao ligar e ao abrir a folha. */
    fun refreshChannels() {
        val tv = current ?: return
        // GoatTV runs on Android TV and Apple TV only.
        if (tv.kind.isBrand) return
        if (session.channelsJob?.isActive == true) return
        session.channelsJob = scope.launch { loadChannels(tv) }
    }

    /**
     * Pede o guia ao GoatTV (o que dá agora e a seguir em cada canal), com a folha dos canais aberta: ao abrir e de
     * minuto a minuto. Um GoatTV antigo (404) não se volta a perguntar até ligar outra vez; com outra falha fica o que havia.
     */
    fun refreshGuide() {
        val tv = current ?: return
        if (session.withoutGuide || session.guideJob?.isActive == true || channels == null) return
        session.guideJob = scope.launch {
            val fetched = GoatTvApi(tv.host).guide()
            if (current?.id != tv.id) return@launch
            val value = fetched.value
            when {
                value != null -> guide = value
                fetched.status == 404 -> {
                    DebugLog.add("GoatTV on ${tv.name} has no /guide")
                    session.withoutGuide = true
                }
                else -> fetched.error?.let { DebugLog.add("Guide: $it") }
            }
        }
    }

    /** true se veio a lista. */
    private suspend fun loadChannels(tv: SavedTv): Boolean {
        val fetched = GoatTvApi(tv.host).channels()
        fetched.error?.let { DebugLog.add("Channels: $it") }
        val list = fetched.value
        val refused = fetched.refused
        val status = fetched.status
        if (current?.id != tv.id) return false
        when (ChannelsOutcome.of(status, refused, list != null, channels != null)) {
            ChannelsOutcome.READY -> {
                list!!
                channels = list
                channelsStatus = ChannelsStatus.READY
                if (!hasChannels) DebugLog.add("GoatTV channels on ${tv.name}: ${list.channels.size}")
                hasChannels = true
                prefs.edit().putBoolean(PrefKeys.goatTv(tv.id), true).apply()
            }
            ChannelsOutcome.CLOSED -> {
                channels = null
                channelsStatus = ChannelsStatus.CLOSED
            }
            // Outra resposta (ou nenhuma): fica a lista que já havia.
            ChannelsOutcome.KEEP -> Unit
            ChannelsOutcome.FAILED -> channelsStatus = ChannelsStatus.FAILED
        }
        return list != null
    }

    /**
     * Como abrir o GoatTV nesta TV: na Android TV pelo GoatLauncher (só se se sabe que o tem); na Apple TV pela
     * própria ligação, se ele estiver na lista de apps dela. null: só se pode pedir para o abrirem na TV.
     */
    val goatTvApp: TvApp?
        get() {
            val tv = current ?: return null
            return when (tv.kind) {
                TvKind.ANDROID -> if (hasLauncher(tv.id) == true) TvApp(GoatTvChannels.ANDROID_PACKAGE, "GoatTV") else null
                TvKind.APPLE -> GoatTvChannels.appleApp(installedApps.associate { it.pkg to it.label })?.let { TvApp(it, "GoatTV") }
                else -> null
            }
        }

    /** "Abrir o GoatTV" na folha dos canais: abre-o e espera (até 10 s) que dê a lista. */
    fun openGoatTv() {
        val tv = current ?: return
        val app = goatTvApp ?: return
        DebugLog.add("Opening GoatTV for the channels")
        launch(app)
        openingGoatTv = true
        scope.launch {
            try {
                repeat(10) {
                    delay(1000)
                    if (current?.id != tv.id || loadChannels(tv)) return@launch
                }
            } finally {
                if (current?.id == tv.id) openingGoatTv = false
            }
        }
    }

    /**
     * O canal que o GoatTV está a dar, se ele estiver à frente (na Android TV pela app aberta; a Apple TV não diz qual
     * é, por isso vale a última lista que veio).
     */
    val nowPlaying: TvChannel?
        get() {
            val list = channels ?: return null
            if (current?.kind == TvKind.ANDROID && state.currentApp != GoatTvChannels.ANDROID_PACKAGE) return null
            return list.channels.firstOrNull { it.key == list.current }
        }

    /**
     * Pergunta ao GoatTV o que está a dar (GET /now, pequeno). Se o canal mudou (pelo comando da TV, por exemplo), o
     * cartão muda; um canal que a lista não tem pede a lista outra vez. Fechado (Apple TV em segundo plano), o cartão sai.
     */
    private suspend fun pollNow(tv: SavedTv) {
        if (session.withoutNow) return
        val fetched = GoatTvApi(tv.host).now()
        val info = fetched.value
        val status = fetched.status
        val refused = fetched.refused
        if (current?.id != tv.id) return
        when (NowOutcome.of(status, refused, info != null)) {
            NowOutcome.UPDATE -> {
                info!!
                nowInfo = info
                val list = channels ?: return
                when (NowOutcome.list(info.current, list.current, list.channels.any { it.key == info.current })) {
                    NowOutcome.List.SAME -> Unit
                    NowOutcome.List.SET_CURRENT -> channels = list.copy(current = info.current)
                    NowOutcome.List.REFETCH -> refreshChannels()
                }
            }
            NowOutcome.NO_NOW -> {
                DebugLog.add("GoatTV on ${tv.name} has no /now")
                session.withoutNow = true
            }
            NowOutcome.CLOSE -> {
                channels = null
                channelsStatus = ChannelsStatus.CLOSED
                nowInfo = null
            }
            NowOutcome.NOTHING -> Unit
        }
    }

    init {
        // Uma TV guardada que a procura encontrou noutro IP: guarda-se o novo, para voltar a ligar e para "Emparelhar
        // esta TV outra vez" irem ao sítio certo.
        viewModelScope.launch { finder.found.collect(::relocate) }
    }

    private fun relocate(found: List<FoundTv>) {
        for (tv in SavedTv.moved(store.all, found)) {
            DebugLog.add("${tv.name} moved to ${tv.host}${tv.port?.let { ":$it" } ?: ""}")
            store.save(tv)
            tvs = store.all
            if (current?.id != tv.id) continue
            current = tv
            if (status is Status.Unreachable) connect()
        }
    }

    init {
        watchNow()
        // As credenciais da Apple TV que ainda estão em claro passam para o Keystore (C6), fora da thread principal.
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { cc.slokker.goatremote.apple.CompanionStore.of(appContext).migrateAll() }
    }

    /** Com o GoatTV à frente e a lista dele, a cada 3 s: o canal pode mudar pelo comando da TV. Um por sessão. */
    private fun watchNow() {
        scope.launch {
            while (true) {
                delay(NOW_EVERY_MS)
                val tv = current ?: continue
                val front = tv.kind == TvKind.APPLE || state.currentApp == GoatTvChannels.ANDROID_PACKAGE
                if (status == Status.Connected && channels != null && front) pollNow(tv)
            }
        }
    }

    /** Canal seguinte ou anterior, no grupo do que está a dar (como o zapping na TV). */
    fun zap(delta: Int) {
        val list = channels ?: return
        // Um toque que ainda não chegou à TV conta como o canal que está a dar (ver Zap).
        val from = session.zapTarget ?: nowPlaying?.key ?: return
        Zap.next(list.channels, from, delta)?.let(::play)
    }

    fun goatTvClosedLine() = Strings.goattvHasToBeOpenOn

    fun channelLogoUrl(channel: TvChannel): String? {
        val tv = current ?: return null
        return if (channel.logo) GoatTvApi(tv.host).logoUrl(channel.key) else null
    }

    /**
     * Muda de canal no GoatTV. Se ele não estiver à frente (409, 503 ou ligação recusada), abre-se e tenta-se outra vez
     * a cada segundo, até 10 s. Um toque novo cancela o anterior (para fazer zapping).
     */
    fun play(channel: TvChannel) {
        val tv = current ?: return
        if (haptics) vibrate(false)
        playProblem = null
        DebugLog.add("Play channel ${channel.num ?: "-"} via GoatTV")
        val s = session
        s.playJob?.cancel()
        val seq = ++s.playSeq
        s.zapTarget = channel.key
        s.playJob = scope.launch {
            try {
                playUntilDone(tv, channel)
            } finally {
                if (s.playSeq == seq) s.zapTarget = null
            }
        }
    }

    /** O ciclo de [play]: POST /play, abrir o GoatTV se não estiver à frente, e tentar outra vez até 10 s. */
    private suspend fun playUntilDone(tv: SavedTv, channel: TvChannel) {
        var deadline = 0L
        while (true) {
            val (status, refused) = postPlay(tv, channel.key)
            if (current?.id != tv.id) return
            val app = goatTvApp ?: if (tv.kind == TvKind.ANDROID) TvApp(GoatTvChannels.ANDROID_PACKAGE, "GoatTV") else null
            val inFront = tv.kind == TvKind.ANDROID && state.currentApp == GoatTvChannels.ANDROID_PACKAGE
            when (PlayStep.of(GoatTvChannels.playOutcome(status, refused), deadline != 0L,
                System.currentTimeMillis() >= deadline, inFront, app != null)) {
                PlayStep.DONE -> {
                    channels = channels?.copy(current = channel.key)
                    delay(PlayStep.NOW_AFTER_MS)
                    pollNow(tv)
                    return
                }
                PlayStep.NOT_FOUND -> {
                    playProblem = Strings.thisChannelIsntAvailableOnThe
                    refreshChannels()
                    return
                }
                PlayStep.FAILED -> {
                    DebugLog.add("Play: GoatTV answered HTTP $status")
                    playProblem = Strings.goattvDidntAnswerTryAgain
                    return
                }
                PlayStep.START_WAITING -> {
                    // Já está à frente, só ainda não pode (a meio de mudar de canal): abri-lo outra vez não
                    // ajuda, e o link pelo comando faz a SHIELD fechar a ligação.
                    DebugLog.add("Play: GoatTV is in front but answered ${if (refused) "refused" else "HTTP $status"}, waiting")
                    deadline = System.currentTimeMillis() + PlayStep.WAIT_MS
                }
                PlayStep.OPEN_AND_WAIT -> {
                    DebugLog.add("Play: GoatTV isn't in front (${if (refused) "refused" else "HTTP $status"}), opening it")
                    launch(app!!, haptic = false)
                    deadline = System.currentTimeMillis() + PlayStep.WAIT_MS
                }
                PlayStep.CANNOT_OPEN -> {
                    playProblem = goatTvClosedLine()
                    return
                }
                PlayStep.TIMED_OUT -> {
                    playProblem = Strings.goattvDidntSwitchChannelsCheckThe
                    return
                }
                PlayStep.KEEP_WAITING -> Unit
            }
            delay(PlayStep.RETRY_EVERY_MS)
        }
    }

    private suspend fun postPlay(tv: SavedTv, key: String): Pair<Int, Boolean> {
        val r = GoatTvApi(tv.host).play(key)
        r.error?.let { DebugLog.add("Play failed: $it") }
        return r.status to r.refused
    }

    // ---- TVs ----

    fun select(tv: SavedTv) {
        if (tv.id == current?.id) return
        current = tv
        store.currentId = tv.id
        startSession(tv)
        connect()
    }

    fun forget(tv: SavedTv) {
        if (tv.kind == TvKind.APPLE) CompanionCredentials.delete(context, tv.id)
        if (tv.kind.isBrand) BrandTokens.of(context).delete(tv.id)
        store.remove(tv.id)
        val edit = prefs.edit()
        PrefKeys.perTvKeys(tv.id).forEach { edit.remove(it) }
        edit.apply()
        tvs = store.all
        if (current?.id == tv.id) {
            current = store.current
            startSession(current)
            connect()
        }
    }

    init {
        // A conta GOAT saiu da app (0.3.0 tinha-a): apaga a sessão que lá ficou guardada.
        app.deleteSharedPreferences("account")
    }

    fun startPairing(found: FoundTv) = startPairing(found.name, found.id, found.host, found.kind, found.port, found.closed)

    /** Emparelhar uma TV encontrada na rede ou escrita à mão (IP). */
    fun startPairing(name: String, id: String, host: String?, kind: TvKind = TvKind.ANDROID, port: Int? = null, closed: Boolean = false) {
        pairing?.cancel()
        pairing = null
        val model = PairingModel(name, id, host, kind, port, closed, viewModelScope, appContext, identities, { deviceName }, ::stableId,
            onPaired = ::paired, onDone = { if (pairing === it) pairing = null })
        if (tvs.isNotEmpty()) closeSheets++
        pairing = model
        model.start()
    }

    /**
     * An address typed by hand: an Android TV if its pairing port answers (as before), else whichever other brand
     * answers there; with nothing answering it goes on as an Android TV, which then says it can't reach it.
     */
    fun pairAddress(ip: String) {
        viewModelScope.launch {
            val android = withContext(Dispatchers.IO) { BrandScan.isOpen(ip, cc.slokker.goatremote.tv.Pairing.PORT, 1500) }
            val brand = if (android) null else BrandScan.probe(ip)
            DebugLog.add("Address typed: ${brand?.kind ?: if (android) "Android TV" else "nothing answered"}")
            if (brand != null) startPairing(brand.name, brand.id, ip, brand.kind, brand.port) else startPairing(ip, ip, ip)
        }
    }

    /** Emparelhar outra vez a TV escolhida (a TV esqueceu este telemóvel). */
    fun repairCurrent() {
        val tv = current ?: return
        startPairing(tv.name, tv.id, tv.host, tv.kind, tv.port)
    }

    internal fun paired(tv: SavedTv) {
        store.save(tv)
        store.currentId = tv.id
        tvs = store.all
        current = tv
        startSession(tv)
        connect()
    }

    // ---- Comando ----

    /** [haptic] false nas repetições de uma tecla mantida: vibrava a cada passo, mais do que a TV avançava. */
    fun press(key: Key, haptic: Boolean = true) {
        if (haptic && haptics) vibrate(false)
        val link = link
        if (link == null || status != Status.Connected) {
            // Power on a TV that doesn't answer: wake it over the network too (Wake-on-LAN, if its address is known).
            if (key == Key.POWER) current?.takeIf { it.kind == TvKind.ANDROID }?.let { lastWake = 0L; wakeIfAsleep(it) }
            return reconnectIfNeeded()
        }
        when (volume.route(current, key, VolumeRoute.Press.TAP, state.volumeControl)) {
            VolumeRoute.KEY -> link.key(key)
            VolumeRoute.LAUNCHER -> volumeViaLauncher(current!!, key)
            VolumeRoute.EXPLAIN -> volumeChanged++
            VolumeRoute.NOTHING -> Unit
        }
    }

    /**
     * Se a TV tem o GoatLauncher (fica guardado por TV: null enquanto não se sabe). Com ele, ou sem se saber, o
     * volume nunca vai como tecla: as teclas de volume do protocolo rebentam o Android 11 da SHIELD quando o
     * GoatLauncher vê as teclas (botões a abrir apps). Só se manda tecla quando se tem a certeza de que não há
     * launcher: 404, ou ligação recusada na porta dele, numa TV onde nunca se viu nenhum. Onde já se viu, isso é só não
     * ter respondido; esquecer a TV limpa o que se sabe, se o launcher saiu mesmo de lá. A regra está em [VolumeRoute]
     * e no [VolumeRouter], por onde passa todo o volume.
     */
    private fun hasLauncher(tvId: String): Boolean? = launcherMemory.known(tvId)

    private fun setLauncher(tvId: String, value: Boolean) = launcherMemory.set(tvId, value)

    private val volume = VolumeRouter(launcherMemory)

    /**
     * Com HDMI-CEC, o volume está na TV e a box não sabe o valor: o que reporta não diz nada. Descobre-se ao
     * carregar: o launcher mudou o volume e o valor não mexeu. Fica guardado por TV.
     */
    private val volumeUnknown: Boolean
        get() = current?.let { prefs.getBoolean(PrefKeys.volumeUnknown(it.id), false) } ?: false

    /**
     * The TV tells its volume and the number means something, so a tablet can show it all the time. While an Android TV
     * is still connecting its place is kept, so that the keys don't move when it answers.
     */
    val showsVolume: Boolean
        get() = state.volumeControl && volumePressed == null && !volumeUnknown &&
            (state.volume != null || (status == Status.Connecting && current?.kind == TvKind.ANDROID))


    /** A última tecla, para o indicador numa TV sem valor de volume (null: mostra-se a barra). */
    var volumePressed: Key?
        get() = session.volumePressed
        private set(value) { session.volumePressed = value }

    /** Mostrado no indicador de volume quando o launcher não respondeu (null: nada a dizer). */
    var volumeProblem: VolumeProblem?
        get() = session.volumeProblem
        private set(value) { session.volumeProblem = value }

    /** O volume pelo GoatLauncher (POST /volume/…) em vez de tecla. A tecla só vai se ele disser que não há launcher. */
    private fun volumeViaLauncher(tv: SavedTv, key: Key) {
        val beforeVolume = state.volume
        val beforeMuted = state.muted
        scope.launch {
            val sent = volume.viaLauncher(tv, key) ?: return@launch
            when (sent.outcome) {
                LauncherVolume.Outcome.DONE -> {
                    volumeProblem = null
                    delay(VolumeRoute.LEARN_AFTER_MS)
                    if (current?.id == tv.id) {
                        val still = VolumeRoute.learnUnknown(beforeVolume, beforeMuted, state.volume, state.muted)
                        // A TV whose number is known to move stays known at 0 and at the top, where a press moves nothing.
                        val saved = PrefKeys.volumeUnknown(tv.id)
                        val moves = prefs.contains(saved) && !prefs.getBoolean(saved, false)
                        val unknown = still && !(moves && VolumeRoute.atEnd(key, beforeVolume, state.maxVolume))
                        prefs.edit().putBoolean(saved, unknown).apply()
                        volumePressed = if (unknown) key else null
                        if (still) volumeChanged++
                    }
                }
                LauncherVolume.Outcome.NO_LAUNCHER -> if (current?.id == tv.id) link?.key(key)
                LauncherVolume.Outcome.DIDNT_ANSWER -> if (current?.id == tv.id) {
                    volumeProblem = VolumeProblem.of(sent.status, sent.refused)
                    volumeChanged++
                }
            }
        }
    }

    /** Carregar e manter: início e fim. Pelo GoatLauncher não há "manter": cada toque é um passo. */
    fun hold(key: Key, down: Boolean) {
        if (down) repeatStarted()
        val link = link
        if (link == null || status != Status.Connected) return reconnectIfNeeded()
        val press = if (down) VolumeRoute.Press.HOLD_DOWN else VolumeRoute.Press.HOLD_UP
        when (volume.route(current, key, press, state.volumeControl)) {
            VolumeRoute.KEY -> link.key(key, if (down) KeyDirection.START_LONG else KeyDirection.END_LONG)
            VolumeRoute.LAUNCHER -> volumeViaLauncher(current!!, key)
            VolumeRoute.EXPLAIN -> volumeChanged++
            VolumeRoute.NOTHING -> Unit
        }
    }

    /**
     * A folha do teclado abriu. No YouTube abre-se primeiro a pesquisa vazia (o link limpa a caixa e mostra o teclado
     * do YouTube): a app não diz o que a caixa tem, mas assim sabe-se que está vazia e o que se escreve fica igual ao
     * do telemóvel. As letras esperam até a página estar pronta, e até se escolher a app se a TV perguntar qual usar.
     */
    fun startTyping(youtube: Boolean) {
        link?.startTyping()
        typeJob?.cancel()
        youTubeTyping = youtube
        if (youtube) {
            open(YouTubeSearch.link(""), haptic = false)
            typeReadyAt = System.currentTimeMillis() + YouTubeSearch.READY_MS
        }
    }

    private var youTubeTyping = false
    private var typeReadyAt = 0L
    private var typeJob: Job? = null

    private val typingReady: Boolean
        get() = !youTubeTyping || (System.currentTimeMillis() >= typeReadyAt && YouTubeSearch.handles(state.currentApp))

    /**
     * Pesquisar no YouTube pelo telemóvel: a app não diz o que a caixa tem e o OK carrega na tecla do ecrã que tiver
     * o foco. A caixa é limpa ao abrir (startTyping) e o Enviar abre a pesquisa por link com o texto do telemóvel.
     * (Numa TV com outra app de links, ex. o Downloader, a TV pergunta qual usar: escolher a do YouTube e "Sempre".)
     */
    val searchesYouTube: Boolean
        get() = current?.kind == TvKind.ANDROID && !state.textShared && YouTubeSearch.handles(state.currentApp)

    fun searchYouTube(text: String) = open(YouTubeSearch.link(text))

    fun type(text: String) {
        typeJob?.cancel()
        if (!typingReady) {
            // A pesquisa vazia ainda está a abrir (ou a TV pergunta que app usar): vai o texto todo quando estiver pronta.
            typeJob = viewModelScope.launch {
                val giveUp = System.currentTimeMillis() + 60_000
                while (!typingReady && System.currentTimeMillis() < giveUp) kotlinx.coroutines.delay(100)
                if (typingReady) sendText(text)
            }
            return
        }
        sendText(text)
    }

    private fun sendText(text: String) {
        val link = link ?: return
        if (status == Status.Connected) link.text(text)
    }

    fun open(target: String, haptic: Boolean = true) {
        if (haptic && haptics) vibrate(false)
        val link = link
        if (link == null || status != Status.Connected) return reconnectIfNeeded()
        val tv = current
        if (AppLinks.isMarket(target) && tv != null) {
            // A TV fecharia a ligação: não se manda.
            if (launcherMemory.refusesAppLinks(tv.id)) return DebugLog.add("Not opening $target: this TV refuses app links")
            session.marketLinkSentAt = System.currentTimeMillis()
        }
        DebugLog.add("Open app: $target")
        link.openApp(target)
    }

    /** Uma tecla sem ligação: liga já (sem esperar pela próxima tentativa), se não houver uma a meio. */
    private fun reconnectIfNeeded() {
        if (link != null || current == null || status is Status.NotPaired) return
        connect()
    }

    /** Começou a manter uma tecla (o OK longo, ou uma seta a repetir): uma vibração forte, só esta. */
    fun repeatStarted() {
        if (haptics) vibrate(true)
    }

    private fun vibrate(strong: Boolean) {
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT >= 29) {
            v.vibrate(VibrationEffect.createPredefined(if (strong) VibrationEffect.EFFECT_HEAVY_CLICK else VibrationEffect.EFFECT_TICK))
        } else {
            v.vibrate(VibrationEffect.createOneShot(if (strong) 30 else 12, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    override fun onCleared() {
        runCatching { appContext.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(networkCallback) }
        session.close()
        pairing?.cancel()
        finder.stop()
    }

    internal fun describe(e: Throwable): String = cc.slokker.goatremote.describe(e)

    private companion object {
        const val NOW_EVERY_MS = 3000L
    }
}

/** Um erro em texto curto (a mensagem, ou o nome da classe). */
private const val WAKE_EVERY_MS = 20_000L

internal fun describe(e: Throwable): String = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
