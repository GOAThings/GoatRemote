package cc.slokker.goatremote.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import cc.slokker.goatremote.DebugLog
import cc.slokker.goatremote.apple.AppleTvLink
import cc.slokker.goatremote.apple.CompanionFlags
import cc.slokker.goatremote.brands.BrandScan
import cc.slokker.goatremote.tv.RemoteProtocol
import java.net.Inet4Address
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Android TV / Google TV (protocolo da app Google TV), Apple TV (protocolo Companion), or a TV of another brand, each
 * with its own protocol on the home network (see the brands package).
 */
enum class TvKind {
    ANDROID, APPLE, ROKU, SAMSUNG, LG, VIZIO, PHILIPS, PANASONIC, XIAOMI, FIRE_TV;

    /** The name saved with the TV (contracts/persisted): "android", "apple", "roku"… "firetv". */
    val saved: String get() = name.lowercase().replace("_", "")

    /** A TV of another brand (not Android TV, not Apple TV): no GoatLauncher, GoatTV or app links. */
    val isBrand: Boolean get() = this != ANDROID && this != APPLE

    /** The TV shows a 4-digit PIN to type on the phone (Android TV shows a 6-character code). */
    val usesPin: Boolean get() = this == APPLE || this == VIZIO || this == PHILIPS || this == PANASONIC || this == FIRE_TV

    /** The brand's name, shown under the TV in the lists. */
    val label: String
        get() = when (this) {
            ANDROID -> "Android TV · Google TV"
            APPLE -> "Apple TV"
            ROKU -> "Roku"
            SAMSUNG -> "Samsung"
            LG -> "LG webOS"
            VIZIO -> "VIZIO SmartCast"
            PHILIPS -> "Philips"
            PANASONIC -> "Panasonic VIERA"
            XIAOMI -> "Xiaomi"
            FIRE_TV -> "Fire TV"
        }

    companion object {
        /** TVs saved before there were other kinds have no "kind": they are Android TVs. */
        fun fromSaved(value: String?): TvKind = entries.firstOrNull { it.saved == value } ?: ANDROID
    }
}

/**
 * Uma TV guardada (emparelhada). [id] é o nome com que se anuncia na rede ("apple:" + nome nas Apple TV), ou o IP
 * se foi juntada à mão.
 */
data class SavedTv(
    val id: String,
    val name: String,
    val host: String,
    val kind: TvKind = TvKind.ANDROID,
    /** A porta do comando, se não for a de sempre (a Apple TV escolhe uma). */
    val port: Int? = null,
    /** O SHA-256 do certificado do comando da TV (Android TV), guardado na primeira ligação depois de emparelhar. */
    val certSha256: String? = null,
    /** A identidade com que foi emparelhada, se não for a deste telemóvel (TV partilhada pela conta; ver IdentityStore). */
    val identity: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("host", host)
        .put("kind", kind.saved).apply {
            port?.let { put("port", it) }
            certSha256?.let { put("cert", it) }
            identity?.let { put("identity", it) }
        }

    companion object {
        /**
         * As TVs guardadas que a procura encontrou noutro endereço (pelo id com que se guardaram, o mesmo que as marca
         * "Emparelhada"), já com o IP novo. Só a Apple TV guarda a porta: a da Android TV é sempre a mesma. O
         * certificado fica: continua a ser a mesma TV.
         */
        fun moved(saved: List<SavedTv>, found: List<FoundTv>): List<SavedTv> = saved.mapNotNull { tv ->
            val seen = found.firstOrNull { it.id == tv.id && it.kind == tv.kind } ?: return@mapNotNull null
            val host = seen.host?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val port = if (tv.kind == TvKind.APPLE) seen.port ?: tv.port else tv.port
            if (host == tv.host && port == tv.port) null else tv.copy(host = host, port = port)
        }

        fun fromJson(o: JSONObject) = SavedTv(
            id = o.getString("id"),
            name = o.getString("name"),
            host = o.getString("host"),
            kind = TvKind.fromSaved(o.optString("kind").ifEmpty { null }),
            port = if (o.has("port")) o.getInt("port") else null,
            certSha256 = o.optString("cert").ifEmpty { null },
            identity = o.optString("identity").ifEmpty { null },
        )
    }
}

/** As TVs guardadas e a escolhida. */
class TvStore(context: Context) {
    private val prefs = context.getSharedPreferences(PrefKeys.TVS_PREFS, Context.MODE_PRIVATE)

    var all: List<SavedTv>
        get() = runCatching {
            val array = JSONArray(prefs.getString(PrefKeys.TVS, "[]"))
            (0 until array.length()).map { SavedTv.fromJson(array.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        set(value) {
            prefs.edit().putString(PrefKeys.TVS, JSONArray(value.map { it.toJson() }).toString()).apply()
        }

    var currentId: String?
        get() = prefs.getString(PrefKeys.CURRENT, null)
        set(value) {
            prefs.edit().putString(PrefKeys.CURRENT, value).apply()
        }

    val current: SavedTv?
        get() = all.let { tvs -> tvs.firstOrNull { it.id == currentId } ?: tvs.firstOrNull() }

    fun save(tv: SavedTv) {
        all = all.filterNot { it.id == tv.id } + tv
    }

    /** O certificado guardado de uma TV (sempre o do que está guardado, não o de uma cópia em memória). */
    fun certificate(id: String): String? = all.firstOrNull { it.id == id }?.certSha256

    /** Ainda sem certificado (acabada de emparelhar, ou de antes de se guardar): fica o da primeira ligação bem sucedida. */
    fun pinCertificate(id: String, sha256: String) {
        val tvs = all
        if (tvs.none { it.id == id && it.certSha256 == null }) return
        all = tvs.map { if (it.id == id) it.copy(certSha256 = sha256) else it }
    }

    fun remove(id: String) {
        all = all.filterNot { it.id == id }
        if (currentId == id) currentId = all.firstOrNull()?.id
    }
}

/** Uma TV que se anuncia na rede: Android TV (_androidtvremote2._tcp) ou Apple TV (_companion-link._tcp). */
data class FoundTv(
    val name: String,
    val kind: TvKind,
    val host: String?,
    val port: Int?,
    /** O modelo, quando a TV o diz (Apple TV: "AppleTV11,1"). */
    val model: String? = null,
    /** Other brands: the id the TV gives (serial, uuid) or its address, see BrandScan. */
    val brandId: String? = null,
    /** Apple TV: its settings let no new devices in, so it would show no PIN (see CompanionFlags). */
    val closed: Boolean = false,
) {
    /** O mesmo id com que fica guardada depois de emparelhada. */
    val id: String
        get() = when {
            kind.isBrand -> "${kind.saved}:${brandId ?: host ?: name}"
            kind == TvKind.APPLE -> "apple:$name"
            else -> name
        }
}

/**
 * Procura TVs na rede de casa enquanto está ligado. O _companion-link também é anunciado por iPhones, iPads, Macs e
 * HomePods: só contam as Apple TV (o "rpMd" do anúncio começa por "AppleTV"), por isso cada um é resolvido.
 */
class TvFinder(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val _found = MutableStateFlow<List<FoundTv>>(emptyList())
    val found: StateFlow<List<FoundTv>> = _found
    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val tvs = LinkedHashMap<String, FoundTv>()
    /** Antes do Android 14 só se resolve um serviço de cada vez. */
    private val resolver = Executors.newSingleThreadExecutor()

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var scan: Job? = null
    private val _offline = MutableStateFlow(false)
    /** The phone isn't on Wi-Fi: there is nowhere to look. The search goes on by itself once it is. */
    val offline: StateFlow<Boolean> = _offline

    /**
     * The other brands: the phone asks the addresses of its home network (see BrandScan). Without one it says so once
     * and waits for it.
     */
    private fun scanBrands() {
        scan = CoroutineScope(Dispatchers.IO).launch {
            var home = homeAddresses()
            if (home.isEmpty()) DebugLog.add("Brand scan: not on Wi-Fi")
            while (home.isEmpty()) {
                _offline.value = true
                delay(NETWORK_CHECK_MS)
                home = homeAddresses()
            }
            _offline.value = false
            BrandScan.scan(home, onFound = { tv ->
                synchronized(tvs) {
                    tvs[tv.id] = tv
                    _found.value = tvs.values.sortedBy { it.name.lowercase() }
                }
            })
        }
    }

    /**
     * The phone's addresses on Wi-Fi or a cable, with their prefixes. Not simply the network in use: that can be mobile
     * data or a VPN, and there are no TVs there. A 169.254 address means a cable or Wi-Fi with no network behind it.
     */
    @Suppress("DEPRECATION")
    private fun homeAddresses(): List<Pair<String, Int>> = connectivity?.allNetworks.orEmpty().filter { network ->
        val has = connectivity.getNetworkCapabilities(network) ?: return@filter false
        !has.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            (has.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || has.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }.flatMap { connectivity.getLinkProperties(it)?.linkAddresses.orEmpty() }.mapNotNull { own ->
        val address = own.address as? Inet4Address ?: return@mapNotNull null
        if (address.isLoopbackAddress || address.isLinkLocalAddress) return@mapNotNull null
        address.hostAddress?.let { it to own.prefixLength }
    }

    @Synchronized
    fun start() {
        if (listeners.isNotEmpty()) return
        scanBrands()
        for ((type, kind) in listOf(RemoteProtocol.SERVICE to TvKind.ANDROID, AppleTvLink.SERVICE to TvKind.APPLE)) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onServiceFound(info: NsdServiceInfo) = resolve(info, kind)
                override fun onServiceLost(info: NsdServiceInfo) = lost(info.serviceName, kind)
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = DebugLog.add("Discovery $serviceType failed: $errorCode")
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }
            runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }
                .onSuccess { listeners.add(listener) }
                .onFailure { DebugLog.add("Discovery $type: $it") }
        }
    }

    @Synchronized
    fun stop() {
        listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
        listeners.clear()
        scan?.cancel()
        scan = null
        // Como no iPhone: a próxima procura começa do zero, sem TVs (e endereços) de antes.
        synchronized(tvs) {
            tvs.clear()
            _found.value = emptyList()
        }
    }

    private fun resolve(info: NsdServiceInfo, kind: TvKind) {
        resolver.execute {
            val done = java.util.concurrent.CountDownLatch(1)
            @Suppress("DEPRECATION")
            val ok = runCatching {
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        DebugLog.add("Resolve ${info.serviceName} ($kind) failed: $errorCode")
                        done.countDown()
                    }
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        found(info, kind)
                        done.countDown()
                    }
                })
            }.isSuccess
            if (ok) done.await(6, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    private fun found(info: NsdServiceInfo, kind: TvKind) {
        val model = info.attributes["rpMd"]?.toString(Charsets.UTF_8)
        // Os outros aparelhos Apple só pelo modelo, para ver se a Apple TV aparece com outro rpMd.
        if (kind == TvKind.APPLE && model?.startsWith("AppleTV") != true) return DebugLog.add("Ignored Apple device ($model)")
        val host = hostOf(info)
        fun says(key: String) = info.attributes[key]?.toString(Charsets.UTF_8)
        // With what an Apple TV says about pairing (rpFl) and its system's version (rpVr), to understand a PIN that doesn't show up.
        val about = if (kind == TvKind.APPLE) ", $model, rpFl ${says("rpFl") ?: "-"}, rpVr ${says("rpVr") ?: "-"}" else model?.let { ", $it" } ?: ""
        DebugLog.add("Found ${info.serviceName} ($kind$about) at $host:${info.port}")
        val tv = FoundTv(info.serviceName, kind, host, info.port, model, closed = CompanionFlags.closed(says("rpFl")))
        synchronized(tvs) {
            tvs[tv.id] = tv
            _found.value = tvs.values.sortedBy { it.name.lowercase() }
        }
    }

    private fun lost(name: String, kind: TvKind) {
        val id = if (kind == TvKind.APPLE) "apple:$name" else name
        synchronized(tvs) {
            tvs.remove(id)
            _found.value = tvs.values.sortedBy { it.name.lowercase() }
        }
    }

    /** O IP (IPv4 de preferência). */
    private fun hostOf(info: NsdServiceInfo): String? {
        val addresses = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(@Suppress("DEPRECATION") info.host)
        val best = addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull()
        return best?.hostAddress?.substringBefore('%')
    }

    private companion object {
        /** How often a search without Wi-Fi looks whether there is one now. */
        const val NETWORK_CHECK_MS = 2_000L
    }
}

/** Apps conhecidas: nome e cor, para os atalhos. Abrem-se pelo pacote (market://launch?id=…). */
data class KnownApp(val pkg: String, val name: String, val color: Long)

object AppCatalog {
    val apps = listOf(
        KnownApp("com.google.android.youtube.tv", "YouTube", 0xFF0033),
        KnownApp("io.gh.reisxd.tizentube.cobalt", "TizenTube", 0xFF0033),
        KnownApp("com.liskovsoft.smarttubetv.beta", "SmartTube", 0xFF0033),
        KnownApp("com.teamsmart.videomanager.tv", "SmartTube", 0xFF0033),
        KnownApp("com.nuvio.tv", "Nuvio", 0x7C3AED),
        KnownApp("com.netflix.ninja", "Netflix", 0xE50914),
        KnownApp("com.amazon.amazonvideo.livingroom", "Prime Video", 0x00A8E1),
        KnownApp("com.disney.disneyplus", "Disney+", 0x113CCF),
        KnownApp("com.wbd.stream", "Max", 0x002BE7),
        KnownApp("com.apple.atve.androidtv.appletv", "Apple TV", 0x555555),
        KnownApp("com.spotify.tv.android", "Spotify", 0x1DB954),
        KnownApp("com.plexapp.android", "Plex", 0xE5A00D),
        KnownApp("org.xbmc.kodi", "Kodi", 0x17B2E7),
        KnownApp("tv.twitch.android.app", "Twitch", 0x9146FF),
        KnownApp("cc.slokker.itv", "GoatTV", 0x38BDF8),
        KnownApp("com.android.tv.settings", "Settings", 0x6B7280),
    )

    fun app(pkg: String) = apps.firstOrNull { it.pkg == pkg }

    /** O nome a mostrar de um pacote (o conhecido, ou a última parte do pacote). */
    fun name(pkg: String): String = app(pkg)?.name ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }

    /** O ecrã inicial da TV não conta como app aberta. */
    fun isLauncher(pkg: String) = pkg.lowercase().contains("launcher") || pkg == "com.google.android.apps.tv.launcherx"
}

/** As apps de YouTube da TV: pesquisam-se por link (https://www.youtube.com/results?search_query=…). */
object YouTubeSearch {
    private val apps = setOf(
        "com.google.android.youtube.tv", "com.google.android.youtube.googletv", "com.amazon.firetv.youtube",
        "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv", "com.teamsmart.videomanager.tv",
    )

    fun handles(pkg: String?): Boolean = pkg != null && (pkg in apps || pkg.contains("tizentube"))

    /** Quanto a pesquisa vazia demora a estar pronta para receber letras (na SHIELD chegou 0,8 s). */
    const val READY_MS = 1_000L

    /** A app da janela "Abrir com" da TV (o próprio Android), quando outra app também abre links (ex. o Downloader). */
    const val CHOOSER = "android"

    fun link(query: String): String =
        "https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(query.trim(), "UTF-8")
}

/** O inSampleSize para uma imagem [width] × [height] ficar com [max] píxeis de lado, no máximo. */
fun imageSampleSize(width: Int, height: Int, max: Int): Int {
    var sample = 1
    while (width / sample > max || height / sample > max) sample *= 2
    return sample
}

/** Uma app instalada na TV, como o GoatLauncher a dá (ou a Apple TV, sem banner nem cor). */
data class TvApp(
    val pkg: String,
    val label: String,
    /** Tem banner de TV (16:9); senão é um ícone sobre a [color]. */
    val banner: Boolean = false,
    val color: String? = null,
) {
    val link: String get() = "market://launch?id=$pkg"

    val tint: Long?
        get() = color?.takeIf { it.startsWith("#") }?.drop(1)?.toLongOrNull(16)
}
