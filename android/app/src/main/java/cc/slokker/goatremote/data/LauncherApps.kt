package cc.slokker.goatremote.data

import org.json.JSONArray

/**
 * O que o GoatLauncher da TV dá na porta 6470 (GoatLauncher data/PhoneRoutes.kt; contracts/launcher-6470). O mesmo
 * que o iPhone faz (RemoteCore LauncherApps).
 */
object LauncherApps {
    const val PORT = 6470
    /** GET /apps: mais do que isto não é o GoatLauncher. */
    const val MAX_BYTES = 2 shl 20

    /** Lê a resposta de /apps. O que não for uma lista dá erro; uma app mal descrita fica de fora e as outras contam. */
    fun parse(text: String): List<TvApp> {
        val array = JSONArray(text)
        return (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o = array.getJSONObject(i)
                TvApp(o.getString("package"), o.getString("label"), o.optBoolean("banner"), o.optString("color").ifEmpty { null })
            }.getOrNull()
        }.distinctBy { it.pkg }
    }

    /** POST /open/<pacote>: tudo menos 200 (o 409 é o launcher sem o serviço de acessibilidade) abre pelo link do comando. */
    fun openFallsBack(status: Int) = status != 200

    /**
     * POST /open/<pacote>: sem resposta (a TV a acordar, uma ligação velha, o launcher a arrancar) ou 409 (o serviço de
     * acessibilidade ainda a ligar-se depois de o launcher arrancar) tenta outra vez antes do link.
     */
    fun openRetries(status: Int) = status == 0 || status == 409

    /**
     * 409: o launcher só abre apps a partir do fundo sendo o ecrã inicial com o ecrã vivo, ou à vista. O Home do
     * comando põe-no assim; carrega-se uma vez antes de tentar outra vez.
     */
    fun pressesHome(status: Int) = status == 409

    /** A pausa entre tentativas, e até quando (desde o toque) se insiste no launcher. */
    const val OPEN_RETRY_MS = 1000L
    const val OPEN_PATIENCE_MS = 8000L
}

/**
 * Os links market://launch do comando. A SHIELD responde com um erro sobre a mensagem 90 e fecha a ligação: uma TV que
 * fecha até [REFUSAL_WINDOW_MS] depois de um fica marcada (por TV, "appLinks") e não recebe mais. O mesmo que o iPhone
 * (RemoteCore AppLinks).
 */
object AppLinks {
    const val REFUSAL_WINDOW_MS = 3000L

    fun isMarket(link: String) = link.startsWith("market://")

    fun refused(closedAfterMs: Long) = closedAfterMs in 0..REFUSAL_WINDOW_MS
}
