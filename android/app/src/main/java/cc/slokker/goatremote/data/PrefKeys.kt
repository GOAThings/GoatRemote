package cc.slokker.goatremote.data

/**
 * Os nomes de tudo o que fica guardado (contracts/persisted/options-keys.json). Quem já tem a app guarda isto: um nome
 * que mude é uma opção, uma TV ou um emparelhamento que se perde.
 */
object PrefKeys {
    /** As SharedPreferences das TVs (ver [TvStore]). */
    const val TVS_PREFS = "tvs"
    const val TVS = "tvs"
    const val CURRENT = "current"

    /** As SharedPreferences das opções e do que se sabe de cada TV. */
    const val OPTIONS_PREFS = "options"
    const val HAPTICS = "haptics"
    const val VOLUME_BUTTONS = "volumeButtons"
    /** The Numbers layout: off by default, never on Apple TV (it has no number keys). */
    const val NUMBER_KEYS = "numberKeys"
    /** The names under the keys at the bottom of the remote: on by default. */
    const val KEY_NAMES = "keyNames"
    /** On a tablet on its side, the arrows on the right and the panel on the left: off by default. */
    const val SWITCH_SIDES = "switchSides"
    /** SYSTEM (follow the phone), DARK or LIGHT. */
    const val THEME = "theme"
    const val LAYOUT = "layout"
    /** As "setas nas bordas" de antes: só se lê sem [LAYOUT], e sai na próxima mudança. */
    const val DPAD_TAPS = "dpadTaps"
    /** When the last diagnostics report was sent, ms since 1970 (see ReportGate). */
    const val REPORT_SENT_AT = "reportSentAt"
    /** O _i estável que a Apple TV vê. */
    const val COMPANION_ID = "companion.id"

    /** As SharedPreferences das credenciais da Apple TV (uma chave por TV, o id dela). */
    const val COMPANION_PREFS = "companion"
    /** As mesmas credenciais, cifradas com uma chave do Android Keystore (ver CompanionStore); as de cima migram para aqui. */
    const val COMPANION_KEYSTORE_PREFS = "companion.keystore"

    const val RECENTS = "recents"
    const val LAUNCHER = "launcher"
    const val VOLUME_UNKNOWN = "volumeUnknown"
    const val GOATTV = "goattv"
    /** false: a TV fechou a ligação logo depois de um link market:// (ver AppLinks); não se mandam mais. */
    const val APP_LINKS = "appLinks"
    /** The TV's network address (aa:bb:cc:dd:ee:ff) that GoatLauncher reports, for Wake-on-LAN. */
    const val MAC = "mac"

    /** O que é de uma TV guarda-se como "<prefixo>.<id da TV>"; esquecê-la apaga todos. */
    val PER_TV = listOf(RECENTS, LAUNCHER, VOLUME_UNKNOWN, GOATTV, APP_LINKS, MAC)

    fun perTv(prefix: String, tvId: String) = "$prefix.$tvId"
    fun recents(tvId: String) = perTv(RECENTS, tvId)
    fun launcher(tvId: String) = perTv(LAUNCHER, tvId)
    fun volumeUnknown(tvId: String) = perTv(VOLUME_UNKNOWN, tvId)
    fun goatTv(tvId: String) = perTv(GOATTV, tvId)
    fun appLinks(tvId: String) = perTv(APP_LINKS, tvId)
    fun mac(tvId: String) = perTv(MAC, tvId)

    /** Todas as chaves de uma TV (para a esquecer). */
    fun perTvKeys(tvId: String) = PER_TV.map { perTv(it, tvId) }
}
