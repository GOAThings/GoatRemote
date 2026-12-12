package cc.slokker.goatremote.data

import org.json.JSONArray
import org.json.JSONObject

/** Um canal do GoatTV, como ele o dá na rede de casa (porta 6471). */
data class TvChannel(
    val key: String,
    val num: Int?,
    val name: String,
    val group: String?,
    val logo: Boolean,
    val favorite: Boolean,
)

data class ChannelGroup(val id: String, val name: String)

/** Um programa do guia do GoatTV (horas em ms). */
data class Programme(val title: String, val startMs: Long, val endMs: Long) {
    fun progress(now: Long): Float = ((now - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f)
}

/** O que o GoatTV está a dar (GET /now): o canal e, se ele tiver guia, o programa e o seguinte. */
data class NowInfo(val current: String?, val now: Programme?, val next: Programme?)

/** Uma lista de favoritos extra do GoatTV (além dos Favoritos), com os canais pela ordem dela. */
data class FavoriteListInfo(val id: String, val name: String, val keys: List<String>)

/** A lista ativa do GoatTV: grupos e canais pela ordem dele, e o canal que está a dar. */
data class ChannelList(
    val playlist: String?,
    val current: String?,
    val groups: List<ChannelGroup>,
    val channels: List<TvChannel>,
    /** A lista não veio toda (cortada pelo GoatTV, ou aqui, acima do limite de canais). */
    val truncated: Boolean,
    /** As listas de favoritos extra (GoatTV 0.25 ou mais novo, com a opção ligada), só com canais desta lista. */
    val lists: List<FavoriteListInfo> = emptyList(),
)

/** O programa a dar e o seguinte de um canal, tal como o GoatTV os deu. */
data class NowNext(val now: Programme?, val next: Programme?) {
    /** O que está a dar às [t]: o "agora", ou o "a seguir" se o "agora" já acabou (o guia veio há uns minutos). */
    fun showing(t: Long): Programme? = when {
        now != null && t >= now.startMs && t < now.endMs -> now
        next != null && t >= next.startMs && t < next.endMs -> next
        else -> null
    }
}

/** O guia da lista do GoatTV (GET /guide): o que dá agora e a seguir em cada canal com guia. */
data class ChannelGuide(val at: Long, val items: Map<String, NowNext>, val truncated: Boolean)

/** Os canais do GoatTV na TV (GET /channels, GET /logo/<key>, POST /play/<key>). O mesmo que o iPhone faz. */
object GoatTvChannels {
    const val PORT = 6471
    /** O GoatTV numa Android TV (abre-se pelo GoatLauncher). */
    const val ANDROID_PACKAGE = "cc.slokker.itv"
    /** O GoatTV na Apple TV; quem assina a IPA pode mudar o bundle id, por isso também se procura pelo nome. */
    const val APPLE_BUNDLE = "systems.thegoat.goattv"
    const val MAX_BYTES = 8 shl 20
    const val MAX_LOGO_BYTES = 1 shl 20
    /** Os logótipos mostram-se pequenos: reduzem-se mais do que os banners. */
    const val LOGO_SIDE = 256
    const val MAX_CHANNELS = 50_000
    const val MAX_GROUPS = 5_000
    const val MAX_KEY = 1024
    const val MAX_NAME = 200
    const val MAX_NUM = 999_999
    /** O /now é pequeno: mais do que isto não é o GoatTV. */
    const val MAX_NOW_BYTES = 64 shl 10
    const val MAX_TITLE = 300
    const val MAX_LISTS = 50
    /** O /guide: uns 150 bytes por canal. */
    const val MAX_GUIDE_BYTES = 4 shl 20

    enum class Play {
        DONE,
        /** Canal desconhecido, escondido ou bloqueado. */
        NOT_FOUND,
        /** O GoatTV não está à frente (ou ainda não carregou): abre-se e tenta-se outra vez. */
        RETRY,
        FAILED,
    }

    fun playOutcome(status: Int, refused: Boolean): Play = when {
        status == 200 -> Play.DONE
        status == 404 -> Play.NOT_FOUND
        status == 409 || status == 503 || refused -> Play.RETRY
        else -> Play.FAILED
    }

    /** O caminho de um pedido: a chave vai codificada (tudo menos letras e algarismos ASCII, "-", "_" e "~"). */
    fun url(host: String, what: String, key: String? = null): String =
        LanHttp.url(host, PORT, what + (key?.let { "/" + encodeKey(it) } ?: ""))

    fun encodeKey(key: String): String {
        val out = StringBuilder()
        for (b in key.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if (c in 'A'.code..'Z'.code || c in 'a'.code..'z'.code || c in '0'.code..'9'.code || c == '-'.code || c == '_'.code || c == '~'.code) {
                out.append(c.toChar())
            } else {
                out.append('%').append(HEX[c shr 4]).append(HEX[c and 0xF])
            }
        }
        return out.toString()
    }

    private const val HEX = "0123456789ABCDEF"

    /**
     * O GoatTV na lista de apps da Apple TV (bundle id → nome): pelo bundle id, ou pelo nome se a IPA foi assinada com
     * outro. null se não estiver lá.
     */
    fun appleApp(apps: Map<String, String>): String? =
        if (APPLE_BUNDLE in apps) APPLE_BUNDLE
        // Por ordem, para que a escolha não dependa da ordem da lista.
        else apps.filterValues { it.trim().equals("GoatTV", ignoreCase = true) }.keys.minOrNull()

    /**
     * Lê a resposta de /channels. O que não for um objeto dá erro; um canal ou grupo estragado só fica de fora. Chaves
     * repetidas ficam só a primeira vez (a lista usa-as como identificador).
     */
    fun parse(text: String): ChannelList {
        val json = JSONObject(text)
        val groups = mutableListOf<ChannelGroup>()
        val groupIds = HashSet<String>()
        (json.opt("groups") as? JSONArray)?.let { array ->
            for (i in 0 until array.length()) {
                if (groups.size >= MAX_GROUPS) break
                val o = array.opt(i) as? JSONObject ?: continue
                val id = o.opt("id") as? String ?: continue
                val name = o.opt("name") as? String ?: continue
                if (id.isEmpty() || id.length > MAX_KEY || !groupIds.add(id)) continue
                groups.add(ChannelGroup(id, name.take(MAX_NAME)))
            }
        }
        val channels = mutableListOf<TvChannel>()
        val keys = HashSet<String>()
        var truncated = json.opt("truncated") == true
        (json.opt("channels") as? JSONArray)?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.opt(i) as? JSONObject ?: continue
                val key = o.opt("key") as? String ?: continue
                val name = o.opt("name") as? String ?: continue
                if (key.isEmpty() || key.length > MAX_KEY || key in keys) continue
                if (channels.size >= MAX_CHANNELS) {
                    truncated = true
                    break
                }
                keys.add(key)
                val num = (o.opt("num") as? Number)?.toDouble()?.takeIf { it >= 0 && it <= MAX_NUM && it == Math.floor(it) }?.toInt()
                val group = (o.opt("group") as? String)?.takeIf { it.isNotEmpty() && it.length <= MAX_KEY }
                channels.add(TvChannel(key, num, name.take(MAX_NAME), group, o.opt("logo") == true, o.opt("favorite") == true))
            }
        }
        val playlist = (json.opt("playlist") as? JSONObject)?.let { it.opt("name") as? String }?.take(MAX_NAME)
        val current = (json.opt("current") as? String)?.takeIf { it in keys }
        val lists = mutableListOf<FavoriteListInfo>()
        val listIds = HashSet<String>()
        (json.opt("lists") as? JSONArray)?.let { array ->
            for (i in 0 until array.length()) {
                if (lists.size >= MAX_LISTS) break
                val o = array.opt(i) as? JSONObject ?: continue
                val id = o.opt("id") as? String ?: continue
                val name = (o.opt("name") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                if (id.isEmpty() || id.length > MAX_KEY || !listIds.add(id)) continue
                val wanted = o.opt("keys") as? JSONArray ?: continue
                // Só os canais que a lista tem, cada um uma vez, pela ordem da lista.
                val listKeys = LinkedHashSet<String>()
                for (j in 0 until wanted.length()) (wanted.opt(j) as? String)?.takeIf { it in keys }?.let(listKeys::add)
                if (listKeys.isNotEmpty()) lists.add(FavoriteListInfo(id, name.take(MAX_NAME), listKeys.toList()))
            }
        }
        return ChannelList(playlist, current, groups, channels, truncated, lists)
    }

    /** Lê a resposta de /guide. O que não for um objeto dá erro; um canal ou programa estragado só fica de fora. */
    fun parseGuide(text: String): ChannelGuide {
        val json = JSONObject(text)
        val at = (json.opt("at") as? Number)?.toLong() ?: 0L
        val items = HashMap<String, NowNext>()
        var truncated = json.opt("truncated") == true
        (json.opt("guide") as? JSONArray)?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.opt(i) as? JSONObject ?: continue
                val key = (o.opt("key") as? String)?.takeIf { it.isNotEmpty() && it.length <= MAX_KEY } ?: continue
                if (key in items) continue
                if (items.size >= MAX_CHANNELS) {
                    truncated = true
                    break
                }
                val now = programme(o.opt("now"))
                val next = programme(o.opt("next"))
                if (now != null || next != null) items[key] = NowNext(now, next)
            }
        }
        return ChannelGuide(at, items, truncated)
    }

    /** Um programa do GoatTV ({title, start, end}); sem título ou com as horas trocadas, null. */
    private fun programme(value: Any?): Programme? {
        val o = value as? JSONObject ?: return null
        val title = (o.opt("title") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val start = (o.opt("start") as? Number)?.toLong() ?: return null
        val end = (o.opt("end") as? Number)?.toLong() ?: return null
        return if (end > start) Programme(title.take(MAX_TITLE), start, end) else null
    }

    /** Lê a resposta de /now. O que não for um objeto dá erro; um programa estragado (sem título, horas trocadas) fica null. */
    fun parseNow(text: String): NowInfo {
        val json = JSONObject(text)
        val current = (json.opt("current") as? String)?.takeIf { it.isNotEmpty() && it.length <= MAX_KEY }
        return NowInfo(current, programme(json.opt("now")), programme(json.opt("next")))
    }
}
