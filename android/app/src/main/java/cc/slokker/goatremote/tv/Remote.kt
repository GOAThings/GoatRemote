package cc.slokker.goatremote.tv

/** As teclas que se mandam (os códigos do Android, KeyEvent.KEYCODE_*). */
enum class Key(val code: Int) {
    HOME(3), BACK(4),
    NUM0(7), NUM1(8), NUM2(9), NUM3(10), NUM4(11), NUM5(12), NUM6(13), NUM7(14), NUM8(15), NUM9(16),
    UP(19), DOWN(20), LEFT(21), RIGHT(22), CENTER(23),
    VOLUME_UP(24), VOLUME_DOWN(25), POWER(26),
    ENTER(66), DELETE(67),
    MENU(82), SEARCH(84),
    PLAY_PAUSE(85), STOP(86), NEXT(87), PREVIOUS(88), REWIND(89), FAST_FORWARD(90),
    MUTE(164), INFO(165), CHANNEL_UP(166), CHANNEL_DOWN(167), GUIDE(172),
    CAPTIONS(175), SETTINGS(176), INPUT(178),
    AUDIO_TRACK(222), WAKEUP(224), LAST_CHANNEL(229);

    /** O nome partilhado com o iPhone (o caso do enum Key de lá): "VOLUME_UP" → "volumeUp". Usado nos ids dos testes. */
    val id: String
        get() = name.lowercase().split('_').mapIndexed { i, part -> if (i == 0) part else part.replaceFirstChar { it.uppercase() } }.joinToString("")

    companion object {
        fun digit(n: Int): Key = entries.first { it.code == NUM0.code + n }
    }
}

/** Carregar e largar, ou carregar e manter (início e fim do toque longo). */
enum class KeyDirection(val code: Int) { START_LONG(1), END_LONG(2), SHORT(3) }

/** O volume pelo GoatLauncher (POST /volume/…). */
object LauncherVolume {
    enum class Outcome {
        DONE,
        /** Não há launcher nesta TV: a tecla é segura. */
        NO_LAUNCHER,
        /** Pode haver launcher e ele não respondeu: nunca a tecla, que podia reiniciar a TV. */
        DIDNT_ANSWER,
    }

    /** O fim do caminho no launcher para uma tecla de volume; null nas outras. */
    fun path(key: Key): String? = when (key) {
        Key.VOLUME_UP -> "up"
        Key.VOLUME_DOWN -> "down"
        Key.MUTE -> "mute"
        else -> null
    }

    /**
     * O que fazer com a resposta, sabendo o que está guardado sobre o launcher. Um 404 ou uma recusa só querem dizer
     * que não há launcher numa TV onde nunca se viu nenhum.
     */
    fun outcome(known: Boolean?, status: Int, refused: Boolean): Outcome = when {
        status == 200 -> Outcome.DONE
        (status == 404 || refused) && known != true -> Outcome.NO_LAUNCHER
        else -> Outcome.DIDNT_ANSWER
    }
}

/** O que a TV conta: ligada ou não, volume, app aberta. */
data class TvState(
    val isOn: Boolean? = null,
    val volume: Int? = null,
    val maxVolume: Int? = null,
    val muted: Boolean? = null,
    /** Se dá para mudar o volume (a Apple TV só consegue com HDMI-CEC ou colunas dela). */
    val volumeControl: Boolean = true,
    val currentApp: String? = null,
    val model: String? = null,
    val vendor: String? = null,
    /** Sobe cada vez que a TV abre uma caixa de texto (o telemóvel mostra o teclado). */
    val keyboardRequests: Int = 0,
    /** O que a caixa de texto já tem e o nome dela (ex.: "Pesquisar"). */
    val textValue: String = "",
    val textLabel: String? = null,
    /** A TV diz o que a caixa de texto tem (o Nuvio, os teclados do sistema). Sem isto (o YouTube) não se sabe. */
    val textShared: Boolean = false,
)

/**
 * O comando (porta 6466), sem a ligação: recebe as mensagens da TV, devolve as respostas e guarda o estado.
 *
 * RemoteMessage: remote_configure 1 {code1 1, device_info 2 {model 1, vendor 2, unknown1 3, unknown2 4,
 * package_name 5, app_version 6}}, remote_set_active 2 {active 1}, remote_error 3, remote_ping_request 8 {val1 1},
 * remote_ping_response 9 {val1 1}, remote_key_inject 10 {key_code 1, direction 2}, remote_ime_key_inject 20
 * {app_info 1 {app_package 12}}, remote_ime_show_request 22 {remote_text_field_status 2 {value 2, label 6}},
 * remote_ime_batch_edit 21 {ime_counter 1, field_counter 2, edit_info 3 {insert 1,
 * text_field_status 2 {start 1, end 2, value 3}}}, remote_start 40 {started 1}, remote_set_volume_level 50
 * {player_model 3, volume_max 6, volume_level 7, volume_muted 8}, remote_app_link_launch_request 90 {app_link 1}.
 */
class RemoteProtocol(private val model: String, private val appVersion: String) {
    var state = TvState()
        private set

    /** Já se pode mandar teclas (a TV mandou set_active e respondemos). */
    var ready = false
        private set

    private var imeCounter = 0
    private var fieldCounter = 0

    /** O que a caixa de texto da TV tem, segundo nós (o que lá estava mais o que já escrevemos). */
    private var typed = ""

    /** Os últimos textos que mandámos: a TV confirma cada edição com atraso, e esses ecos não são novidade. */
    private val sent = ArrayDeque<String>()

    /** O teclado da TV está aberto (para não reabrir a folha do telemóvel a cada eco de uma edição). */
    private var imeOpen = false

    /** O texto que se quer na TV e ainda não foi todo (null: nada por mandar). */
    private var wanted: String? = null

    /** Quando foi a edição cuja confirmação se espera (0: não se espera nenhuma). */
    private var waitingSince = 0L
    /** Sem teclado aberto na TV: se o último passo foi Apagar, e quando foi (ver pump). */
    private var lastBlindDelete: Boolean? = null
    private var lastBlindAt = 0L

    /** Há texto por mandar: quem liga tem de chamar [pump] quando a espera pela confirmação acabar. */
    val pending get() = wanted != null

    /** As funções que a TV aceita e nós também (a resposta ao configure e ao set_active). */
    private var active = FEATURES

    /** Trata uma mensagem da TV; devolve o que há a responder (ou o texto que esperava pela confirmação). */
    fun handle(frame: ByteArray, now: Long = nowMs()): List<ByteArray> {
        val m = ProtoMessage.parse(frame)
        when {
            m.has(1) -> {
                val configure = m.message(1)
                val info = configure.message(2)
                state = state.copy(model = info.string(1).ifEmpty { null }, vendor = info.string(2).ifEmpty { null })
                active = FEATURES and configure.int(1)
                return listOf(
                    ProtoWriter().message(1) {
                        varint(1, active)
                        message(2) {
                            string(1, model); string(2, "Android"); varint(3, 1); string(4, "1")
                            string(5, "cc.slokker.goatremote"); string(6, appVersion)
                        }
                    }.toByteArray(),
                )
            }
            m.has(2) -> {
                ready = true
                return listOf(ProtoWriter().message(2) { varint(1, active) }.toByteArray())
            }
            m.has(8) -> return listOf(ProtoWriter().message(9) { varint(1, m.message(8).long(1)) }.toByteArray())
            m.has(40) -> state = state.copy(isOn = m.message(40).bool(1))
            m.has(50) -> {
                val v = m.message(50)
                state = state.copy(maxVolume = volume(v.long(6)), volume = volume(v.long(7)), muted = v.bool(8))
            }
            m.has(20) -> {
                val ime = m.message(20)
                val app = ime.message(1)
                if (isPackageName(app.string(12))) state = state.copy(currentApp = app.string(12))
                // Com o campo de texto: o teclado da TV abriu (o Nuvio, por exemplo, só manda esta). Os contadores
                // daqui são os que a TV aceita nas edições: com outros, ignora o que se escreve.
                if (ime.has(2)) {
                    imeCounter = app.int(1)
                    return textField(ime.message(2), now)
                } else {
                    keyboardClosed()
                }
            }
            m.has(21) -> {
                val edit = m.message(21)
                if (edit.has(3)) {
                    imeCounter = edit.int(1)
                    fieldCounter = edit.int(2)
                } else {
                    // Sem edições: a TV fechou o teclado (os contadores que traz não servem para escrever).
                    keyboardClosed()
                }
            }
            // O campo abriu, ou a TV confirma uma edição (com um contador novo, que a edição seguinte tem de levar).
            m.has(22) -> return textField(m.message(22).message(2), now)
        }
        return emptyList()
    }

    /**
     * O teclado fechou ou mudou-se de app: o texto que se sabia era daquele campo. Esquece-se, para a folha do
     * telemóvel não abrir com o texto de outra app (e a primeira tecla não apagar o que lá não está).
     */
    private fun keyboardClosed() {
        imeOpen = false
        typed = ""
        sent.clear()
        wanted = null
        waitingSince = 0
        state = state.copy(textValue = "", textLabel = null, textShared = false)
    }

    /**
     * A folha do teclado abriu. Se a TV não diz o que a caixa tem (o YouTube), não se sabe se o que se escreveu da
     * outra vez ainda lá está: começa-se do zero, para nunca se mandar um Apagar a mais (com a caixa vazia, o YouTube
     * trata-o como Voltar e sai da pesquisa).
     */
    fun startTyping() {
        if (imeOpen) return
        typed = ""
        sent.clear()
        wanted = null
        waitingSince = 0
        lastBlindDelete = null
        state = state.copy(textValue = "")
    }

    private fun textField(field: ProtoMessage, now: Long): List<ByteArray> {
        if (field.has(1)) fieldCounter = field.int(1)
        val value = field.string(2)
        // Um eco atrasado de algo que já mandámos não muda nada; o resto mudou na TV (o campo abriu, a app limpou-o…).
        val echo = imeOpen && value in sent
        if (!echo) {
            typed = value
            sent.clear()
        }
        state = state.copy(
            textValue = wanted ?: typed,
            textLabel = field.string(6).ifEmpty { null } ?: state.textLabel.takeIf { imeOpen },
            keyboardRequests = state.keyboardRequests + if (imeOpen) 0 else 1,
            textShared = true,
        )
        imeOpen = true
        // Confirmada: já se pode mandar o passo seguinte.
        waitingSince = 0
        return pump(now)
    }

    fun key(key: Key, direction: KeyDirection = KeyDirection.SHORT): ByteArray =
        ProtoWriter().message(10) { varint(1, key.code); varint(2, direction.code) }.toByteArray()

    /**
     * Põe [text] no campo de texto aberto na TV. A TV não substitui o campo: insere o que recebe no cursor.
     * Por isso manda-se só a diferença para o que já lá está: Apagar por cada letra a menos, e o texto novo.
     *
     * Com o teclado da TV aberto, cada edição muda o contador do campo, e a TV deita fora uma edição que chegue com
     * o contador antigo. Por isso manda-se um passo de cada vez e espera-se pela confirmação (que traz o contador
     * novo); o que se escrever entretanto junta-se ao passo seguinte. Sem teclado aberto (a TV não confirma nada,
     * ex. o YouTube) vai tudo de uma vez.
     */
    fun text(text: String, now: Long = nowMs()): List<ByteArray> {
        wanted = text
        state = state.copy(textValue = text)
        return pump(now)
    }

    /** Manda o que falta de [text], se já não se está à espera de uma confirmação (ou se ela já tardou demais). */
    fun pump(now: Long = nowMs()): List<ByteArray> {
        val target = wanted ?: return emptyList()
        if (waitingSince != 0L && now - waitingSince < CONFIRM_MS) return emptyList()
        waitingSince = 0
        val out = mutableListOf<ByteArray>()
        while (true) {
            if (typed == target) {
                wanted = null
                return out
            }
            if (!imeOpen) {
                // Sem teclado aberto (o YouTube), os Apagar e as letras seguem caminhos diferentes na TV e trocam de
                // ordem ("lion king", 4 Apagar e "cub" deu "lion kin"). Entre um e outro espera-se um pouco.
                val deleting = deletes(target)
                if (lastBlindDelete != null && deleting != lastBlindDelete && now - lastBlindAt < CONFIRM_MS) {
                    waitingSince = lastBlindAt
                    return out
                }
                lastBlindDelete = deleting
                lastBlindAt = now
            }
            out += nextEdit(target) ?: run {
                wanted = null
                return out
            }
            if (imeOpen) {
                waitingSince = now
                return out
            }
        }
    }

    /** O próximo passo para [target] é Apagar. */
    private fun deletes(target: String): Boolean {
        var same = typed.commonPrefixWith(target).length
        if (same > 0 && target[same - 1].isHighSurrogate()) same--
        return same < typed.length
    }

    /** Um passo para ir de [typed] a [target]: Apagar a última letra que sobra, ou inserir o que falta. */
    private fun nextEdit(target: String): ByteArray? {
        if (typed == target) return null
        var same = typed.commonPrefixWith(target).length
        if (same > 0 && target[same - 1].isHighSurrogate()) same--
        val edit = if (same < typed.length) {
            typed = typed.substring(0, typed.offsetByCodePoints(typed.length, -1))
            key(Key.DELETE)
        } else {
            insert(target.substring(same)).also { typed = target }
        }
        sent.addLast(typed)
        if (sent.size > 64) sent.removeFirst()
        return edit
    }

    private fun insert(text: String): ByteArray {
        // O cursor no fim (em caracteres Unicode, como o cliente de referência).
        val end = maxOf(text.codePointCount(0, text.length) - 1, 0)
        return ProtoWriter().message(21) {
            varint(1, imeCounter)
            varint(2, fieldCounter)
            message(3) {
                varint(1, 1)
                message(2) { varint(1, end); varint(2, end); string(3, text) }
            }
        }.toByteArray()
    }

    /** Abre uma app por link (ex.: https://www.youtube.com, market://launch?id=…). */
    fun appLink(link: String): ByteArray = ProtoWriter().message(90) { string(1, link) }.toByteArray()

    companion object {
        const val PORT = 6466

        /** Quanto se espera pela confirmação de uma edição antes de mandar a seguinte na mesma. */
        const val CONFIRM_MS = 400L

        private fun nowMs() = System.nanoTime() / 1_000_000
        /** PING, KEY, IME, POWER, VOLUME, APP_LINK. */
        const val FEATURES = 1 or 2 or 4 or 32 or 64 or 512

        private const val MAX_PACKAGE_NAME = 255
        private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*")

        /** O que a TV diz ser a app aberta só conta se for um nome de pacote, de tamanho razoável (fica guardado). */
        fun isPackageName(value: String) = value.length <= MAX_PACKAGE_NAME && PACKAGE_NAME.matches(value)

        /** Um volume da TV é um número pequeno; o que vier fora disso fica no limite. */
        private fun volume(value: Long): Int = value.coerceIn(0L, 100_000L).toInt()

        /** Se a mensagem é um erro da TV, os campos do pedido que ela recusou. Não acaba com a ligação: a TV continua lá. */
        fun reportedError(frame: ByteArray): String? {
            val m = runCatching { ProtoMessage.parse(frame) }.getOrNull() ?: return null
            return if (m.has(3)) m.message(3).message(2).toString() else null
        }

        /** Como as Android TV se anunciam na rede. */
        const val SERVICE = "_androidtvremote2._tcp"
    }
}
