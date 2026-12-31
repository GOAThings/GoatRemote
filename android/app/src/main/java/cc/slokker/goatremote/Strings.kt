package cc.slokker.goatremote

import java.util.Locale

/**
 * O texto na língua do telemóvel (como na app do iPhone): o português está no código; as outras línguas vêm das
 * traduções (ios/RemoteCore/Sources/RemoteCore/Resources/translations, as mesmas no iPhone), procuradas pelo inglês.
 * Sem tradução, fica o inglês.
 */
fun L(en: String, pt: String): String = Translations.pick(en, pt)

/** Como [L], com valores: `{0}`, `{1}`… no texto trocam-se por [args], pela ordem. */
fun Lf(en: String, pt: String, vararg args: Any?): String =
    args.foldIndexed(L(en, pt)) { i, text, value -> text.replace("{$i}", value.toString()) }

object Translations {
    /** O código da língua dos ficheiros de tradução ("en" e "pt" estão no código). */
    fun language(locale: Locale = Locale.getDefault()): String = when (locale.language) {
        "pt" -> if (locale.country == "BR") "pt-BR" else "pt"
        "in", "id" -> "id"
        "zh" -> "zh-Hans"
        else -> locale.language
    }

    private val tables = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()

    /** As traduções de [language] (inglês → texto), lidas uma vez dos recursos; vazio se a língua não tiver. */
    fun table(language: String): Map<String, String> = tables.getOrPut(language) {
        val text = Translations::class.java.getResourceAsStream("/translations/$language.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: return@getOrPut emptyMap()
        runCatching {
            val json = org.json.JSONObject(text)
            json.keys().asSequence().associateWith { json.getString(it) }
        }.getOrDefault(emptyMap())
    }

    fun pick(en: String, pt: String, language: String = language()): String = when (language) {
        "en" -> en
        "pt" -> pt
        // O português do Brasil: a tradução, senão o de Portugal.
        "pt-BR" -> table(language)[en] ?: pt
        else -> table(language)[en] ?: en
    }
}

/**
 * Os textos fixos da app, com os mesmos nomes que no iPhone (RemoteCore Strings) e conferidos por contracts/strings.json.
 * Cada um escolhe a língua quando se lê, como o L() que estava em cada sítio.
 */
object Strings {
    /** On a tablet the texts say "tablet" instead of "phone" (see [Device.isTablet]). */
    @Volatile
    var tablet = false

    /** Like [L], for a text that names the device it runs on; the translations have it for both. */
    private fun device(en: String, pt: String): String =
        if (!tablet) L(en, pt) else L(en.replace("Phone", "Tablet").replace("phone", "tablet"), pt.replace("telemóvel", "tablet"))

    // ---- Conta ----
    val asking: String get() = L("Asking the TV…", "A perguntar à TV…")
    val done: String get() = L("Done.", "Feito.")
    val theTvDidntAnswer: String get() = L("The TV didn't answer. It may be off.", "A TV não respondeu. Pode estar desligada.")
    val couldntDoIt: String get() = L("Couldn't do it", "Não deu")
    val onTheTv: String get() = L("On the TV", "Na TV")
    val onTheTvWhy: String get() = L("What's on, continue watching, sleep timer and family.", "O que está a dar, continuar a ver, temporizador e família.")
    val homeScreen: String get() = L("Home screen", "Ecrã inicial")
    val continueWatching: String get() = L("Continue watching", "Continuar a ver")
    val nothingToContinue: String get() = L("Nothing to continue on this TV.", "Nada para continuar nesta TV.")
    val sleepTimer: String get() = L("Sleep timer", "Temporizador")
    val timerOff: String get() = L("Timer off", "Desligado")
    val family: String get() = L("Family", "Família")
    val screenTimeToday: String get() = L("Screen time today", "Tempo de ecrã hoje")
    val lockTheTvNow: String get() = L("Lock the TV now", "Bloquear a TV agora")
    val tvLocked: String get() = L("Locked. Entering the code on the TV unlocks it.", "Bloqueada. O código na TV desbloqueia-a.")
    val setAParentalCodeFirst: String get() = L("Set a parental code in GoatLauncher's settings on the TV first.", "Primeiro escolhe um código parental nas definições do GoatLauncher na TV.")
    val turnOnLauncherAccessibility: String get() = L("Turn on GoatLauncher's accessibility service on the TV.", "Liga o serviço de acessibilidade do GoatLauncher na TV.")
    val updateGoatlauncherOnTheTv: String get() = L("Update GoatLauncher on the TV.", "Atualiza o GoatLauncher na TV.")
    val sentToTheTv: String get() = L("Sent to the TV", "Enviado para a TV")
    val noTvAppOpensThisLink: String get() = L("No app on the TV opens this link.", "Nenhuma app da TV abre este link.")
    val noLinkToSend: String get() = L("There's no link to send.", "Não há nenhum link para enviar.")
    val itsLockedTheTvAsksForTheCode: String get() = L("It's locked: the TV asks for the code.", "Está bloqueada: a TV pede o código.")
    val connectToATvToSendLinks: String get() = L("Connect to a TV with GoatLauncher to send links.", "Liga-te a uma TV com o GoatLauncher para enviar links.")
    val moveUp: String get() = L("Up", "Cima")
    val moveDown: String get() = L("Down", "Baixo")
    val moveLeft: String get() = L("Left", "Esquerda")
    val moveRight: String get() = L("Right", "Direita")
    val select: String get() = L("Select", "Escolher")
    val aFewMinutes: String get() = L("a few minutes", "uns minutos")
    val addATv: String get() = L("Add a TV", "Juntar uma TV")
    val all: String get() = L("All", "Todos")
    val allApps: String get() = L("All apps", "Todas as apps")
    val allTheTvsAppsHere: String get() = L("All the TV's apps here", "Todas as apps da TV aqui")
    val allowGoatremoteToInstallAppsThen: String get() = L("Allow GoatRemote to install apps, then tap again", "Autoriza o GoatRemote a instalar apps e toca outra vez")
    val androidTvGoogleTvShieldSony: String get() = device("Android TV, Google TV (SHIELD, Sony, Philips, TCL, Chromecast…) and Apple TV. The TV and the phone must be on the same Wi-Fi.", "Android TV, Google TV (SHIELD, Sony, Philips, TCL, Chromecast…) e Apple TV. A TV e o telemóvel têm de estar na mesma rede Wi-Fi.")
    val androidTvsDontShareTheirApp: String get() = L("Android TVs don't share their app list with the remote. Apps show up here as you open them on the TV, or all of them, with their banners, if the TV has GoatLauncher.", "As Android TV não dão a lista de apps ao comando. As apps vão aparecendo aqui à medida que as abres na TV, ou todas, com os banners, se a TV tiver o GoatLauncher.")
    val arrows: String get() = L("Arrows", "Setas")
    val audio: String get() = L("Audio", "Áudio")
    val back: String get() = L("Back", "Voltar")
    val cancel: String get() = L("Cancel", "Cancelar")
    val cantReachIt: String get() = L("Can't reach it", "Sem ligação")
    val cantReachTheTv: String get() = L("Can't reach the TV", "Não chego à TV")
    val changeTheTvsVolumeWhileThe: String get() = L("Change the TV's volume while the app is open", "Mexem no volume da TV com a app aberta")
    val channelDown: String get() = L("Ch −", "Can −")
    val channelUp: String get() = L("Ch +", "Can +")
    val channels: String get() = L("Channels", "Canais")
    val checking: String get() = L("Checking…", "A procurar…")
    val clear: String get() = L("Clear", "Limpar")
    val clearTheDiagnosticsLog: String get() = L("Clear the diagnostics log?", "Limpar o registo de diagnóstico?")
    val connected: String get() = L("connected", "ligada")
    val connecting: String get() = L("Connecting…", "A ligar…")
    val connectingLower: String get() = L("connecting", "a ligar")
    val connectingToTheTv: String get() = L("Connecting to the TV…", "A ligar à TV…")
    val copy: String get() = L("Copy", "Copiar")
    val couldntCheckForUpdates: String get() = L("Couldn't check for updates", "Não deu para procurar atualizações")
    val couldntDownloadTheUpdate: String get() = L("Couldn't download the update", "Não foi possível descarregar a atualização")
    val couldntFindTheTvOnThe: String get() = L("Couldn't find the TV on the network", "Não deu para encontrar a TV na rede")
    val couldntGetTheChannelsFromGoattv: String get() = L("Couldn't get the channels from GoatTV.", "Não deu para ter os canais do GoatTV.")
    val diagnostics: String get() = L("Diagnostics", "Diagnóstico")
    val downloading: String get() = L("Downloading…", "A descarregar…")
    val favourites: String get() = L("Favourites", "Favoritos")
    val forget: String get() = L("Forget", "Esquecer")
    val forward: String get() = L("Forward", "Avançar")
    val goatlauncherIsntRunningOnTheTv: String get() = L("GoatLauncher isn't running on the TV. Open it. If you removed it, forget this TV and pair it again", "O GoatLauncher não está a correr na TV. Abre-o. Se o tiraste, esquece esta TV e emparelha-a outra vez")
    val goattvDidntAnswerTryAgain: String get() = L("GoatTV didn't answer. Try again", "O GoatTV não respondeu. Tenta outra vez")
    val goattvDidntSwitchChannelsCheckThe: String get() = L("GoatTV didn't switch channels. Check the TV and try again", "O GoatTV não mudou de canal. Vê a TV e tenta outra vez")
    val goattvHasToBeOpenOn: String get() = L("GoatTV has to be open on the TV", "O GoatTV tem de estar aberto na TV")
    val goattvIsntOpenOnTheTv: String get() = L("GoatTV isn't open on the TV.", "O GoatTV não está aberto na TV.")
    val guide: String get() = L("Guide", "Guia")
    val home: String get() = L("Home", "Início")
    val howCanWeReachYouOptional: String get() = L("How can we reach you? (optional)", "Como te contactamos? (opcional)")
    val input: String get() = L("Input", "Entrada")
    val isItOnAndOnThe: String get() = L("Is it on and on the same Wi-Fi? ", "Está ligada e na mesma rede Wi-Fi? ")
    val keyboard: String get() = L("Keyboard", "Teclado")
    val lastCh: String get() = L("Last ch", "Último can")
    val lookingForTvsOnThisNetwork: String get() = L("Looking for TVs on this network…", "À procura de TVs nesta rede…")
    val more: String get() = L("More", "Mais")
    val mute: String get() = L("Mute", "Silenciar")
    val neverIncludesPinsCodesOrKeys: String get() = device("Never includes PINs, codes or keys. Nothing is sent until you send or share it.", "Nunca tem PINs, códigos nem chaves. Nada sai do telemóvel até o enviares ou partilhares.")
    val next: String get() = L("Next", "Seguinte")
    val nextChannel: String get() = L("Next channel", "Canal seguinte")
    val noChannelsFound: String get() = L("No channels found", "Nenhum canal encontrado")
    val noPinOnTheTv: String get() = L("No PIN on the TV?", "Não aparece o PIN na TV?")
    val onTheAppleTvOpenSettings: String get() = L("On the Apple TV, open Settings → AirPlay and Apple Home (or HomeKit).", "Na Apple TV, abre Definições → AirPlay e Apple Home (ou HomeKit).")
    val turnAirplayOnAndSetAllow: String get() = L("Turn AirPlay on and set Allow Access to “Anyone on the Same Network”.", "Liga o AirPlay e põe Permitir acesso em “Todos na mesma rede”.")
    val stayOnThatScreenAndTap: String get() = L("Stay on that screen and tap “Show the PIN” here.", "Fica nesse ecrã e toca aqui em “Mostrar o PIN”.")
    val showThePin: String get() = L("Show the PIN", "Mostrar o PIN")
    val stillNoPinRestartTheApple: String get() = L("Still no PIN? Restart the Apple TV (Settings → System → Restart) and try again. After several tries it stops answering for a while.", "O PIN continua sem aparecer? Reinicia a Apple TV (Definições → Sistema → Reiniciar) e tenta outra vez. Depois de várias tentativas, ela deixa de responder durante algum tempo.")
    val notPaired: String get() = L("Not paired", "Não emparelhada")
    val nowPlaying: String get() = L("Now playing", "A dar agora")
    val numberKeys: String get() = L("Number keys", "Teclas numéricas")
    val keys: String get() = L("Keys", "Teclas")
    val keyNames: String get() = L("Key names", "Nomes das teclas")
    val noTvFoundYet: String get() = L("No TV found yet", "Ainda não encontrei nenhuma TV")
    val stillLookingOnThisWifi: String get() = L("Still looking on this Wi-Fi…", "Continuo à procura nesta rede Wi-Fi…")
    val notOnWifi: String get() = L("Not on Wi-Fi. Connect to the same Wi-Fi as the TV.", "Sem Wi-Fi. Liga-te à mesma rede Wi-Fi da TV.")
    val writeWhatHappened: String get() = L("Write what happened before you send it.", "Escreve o que aconteceu antes de enviar.")
    val youJustSentAReport: String get() = L("You just sent a report. Wait a few minutes before sending another one.", "Acabaste de enviar um relatório. Espera uns minutos antes de enviar outro.")
    val turnTheTvOnSameWifi: String get() = device("Turn the TV on and check it's on the same Wi-Fi as this phone.", "Liga a TV e confirma que está na mesma rede Wi-Fi que este telemóvel.")
    val guestWifiKeepsDevicesApart: String get() = L("Guest Wi-Fi and some mesh routers keep devices apart. Try your main Wi-Fi.", "As redes de convidados e alguns routers mesh separam os aparelhos. Experimenta a rede Wi-Fi principal.")
    val orTypeTheTvsIpBelow: String get() = L("Or type the TV's IP address below. You'll find it in the TV's Settings → Network.", "Ou escreve o endereço IP da TV aqui em baixo. Está nas Definições da TV → Rede.")
    val searchAgain: String get() = L("Search again", "Procurar outra vez")
    val typeTheIp: String get() = L("Type the IP", "Escrever o IP")
    val showTheNamesUnderTheKeys: String get() = L("Show the names under the keys at the bottom", "Mostra os nomes por baixo das teclas de baixo")
    val switchSides: String get() = L("Switch sides", "Trocar os lados")
    val moveTheArrowsToTheOther: String get() = L("Move the arrows to the other side", "Passa as setas para o outro lado")
    val theme: String get() = L("Theme", "Tema")
    val themeSystem: String get() = L("System", "Sistema")
    val themeDark: String get() = L("Dark", "Escuro")
    val themeLight: String get() = L("Light", "Claro")
    val numbers: String get() = L("Numbers", "Números")
    val onThisNetwork: String get() = L("On this network", "Nesta rede")
    val openGoattv: String get() = L("Open GoatTV", "Abrir o GoatTV")
    val openedOnThisTv: String get() = L("Opened on this TV", "Abertas nesta TV")
    val options: String get() = L("Options", "Opções")
    val orByIpAddress: String get() = L("Or by IP address", "Ou pelo endereço IP")
    val pair: String get() = L("Pair", "Emparelhar")
    val pairAgainTheTvWillShow: String get() = L("Pair again: the TV will show a code.", "Emparelha outra vez: a TV mostra um código.")
    val pairThisTvAgain: String get() = L("Pair this TV again", "Emparelhar esta TV outra vez")
    val pairedF: String get() = L("Paired", "Emparelhada")
    val pairedM: String get() = L("Paired", "Emparelhado")
    val pairing: String get() = L("Pairing…", "A emparelhar…")
    val phoneVolumeButtons: String get() = device("Phone volume buttons", "Botões de volume do telemóvel")
    val playPause: String get() = L("Play/Pause", "Reproduzir/pausa")
    val power: String get() = L("Power", "Ligar")
    val previous: String get() = L("Previous", "Anterior")
    val previousChannel: String get() = L("Previous channel", "Canal anterior")
    val privacyPolicy: String get() = L("Privacy policy", "Política de privacidade")
    val recentlyOpened: String get() = L("Recently opened", "Abertas há pouco")
    val rewind: String get() = L("Rewind", "Recuar")
    val search: String get() = L("Search", "Pesquisa")
    val searchChannels: String get() = L("Search channels", "Procurar canais")
    val searchPassword: String get() = L("Search, password…", "Pesquisa, palavra-passe…")
    val send: String get() = L("Send", "Enviar")
    val sendAReport: String get() = L("Send a report", "Enviar relatório")
    val sendReport: String get() = L("Send report", "Enviar relatório")
    val sendThisReport: String get() = L("Send this report?", "Enviar este relatório?")
    val acceptGoatRemoteOnTheTv: String get() = L("The TV is asking whether to let GoatRemote in. Accept it with the TV's remote.", "A TV está a perguntar se deixa entrar o GoatRemote. Aceita com o comando da TV.")
    val theTvDidntLetThePhoneIn: String get() = L("The TV didn't let GoatRemote in. Try again and accept it on the TV.", "A TV não deixou entrar o GoatRemote. Tenta outra vez e aceita na TV.")
    val rokuAllowControl: String get() = L("The Roku refused. On the Roku, turn on Settings → System → Advanced system settings → Control by mobile apps.", "O Roku recusou. No Roku, liga Definições → Sistema → Definições avançadas do sistema → Controlo por apps móveis.")
    val alsoOtherBrands: String get() = L("Also Roku, Samsung, LG, VIZIO, Philips, Panasonic, Xiaomi and Fire TV.", "Também Roku, Samsung, LG, VIZIO, Philips, Panasonic, Xiaomi e Fire TV.")
    val sendThisReportWhy: String get() = L("Only send one if something isn't working. It sends what the app did so far to the GoatRemote team.", "Envia só se alguma coisa não estiver a funcionar. Segue para a equipa do GoatRemote o que a app fez até agora.")
    val settings: String get() = L("Settings", "Definições")
    val share: String get() = L("Share", "Partilhar")
    val showTheNumberPadOn: String get() = L("Adds the number pad to the remote (not on Apple TV)", "Junta o teclado numérico ao comando (não na Apple TV)")
    val subtitles: String get() = L("Subtitles", "Legendas")
    val swipeToMoveTapToSelect: String get() = L("Swipe to move · tap to select", "Desliza para andar · toca para escolher")
    val tapTheBinToForgetA: String get() = L("Tap the bin to forget a TV.", "Toca no caixote para esquecer uma TV.")
    val thatCodeDoesntMatchCheckThe: String get() = L("That code doesn't match. Check the one on the TV.", "Esse código não bate certo. Vê o que está na TV.")
    val theAppleTvCantChangeThis: String get() = L("The Apple TV can't change this TV's volume. Use its remote", "A Apple TV não muda o volume desta TV. Usa o comando dela")
    val theAppleTvHasTooMany: String get() = L("The Apple TV has too many paired devices. Remove one in Settings → Remotes and Devices → Remote App and Devices.", "A Apple TV tem demasiados aparelhos emparelhados. Remove um em Definições → Comandos e dispositivos → App Remote e dispositivos.")
    val theAppleTvIsBusyPairing: String get() = L("The Apple TV is busy pairing with another device. Try again in a moment.", "A Apple TV está a emparelhar com outro aparelho. Tenta outra vez daqui a pouco.")
    val theAppleTvIsntAcceptingNew: String get() = L("The Apple TV isn't accepting new devices.", "A Apple TV não está a aceitar aparelhos novos.")
    val theListIsTooLongOnly: String get() = L("The list is too long: only part of it is shown here.", "A lista é longa demais: aqui só aparece uma parte.")
    val thePinWorkedOverAirplayBut: String get() = L("The PIN worked over AirPlay, but this Apple TV doesn't accept it for the remote. Send a report so we can look into it.", "O PIN funcionou pelo AirPlay, mas esta Apple TV não o aceita para o comando. Envia um relatório para vermos.")
    val theTvClosedTheConnection: String get() = L("The TV closed the connection", "A TV fechou a ligação")
    val theTvClosedTheConnectionTry: String get() = L("The TV closed the connection. Try again.", "A TV fechou a ligação. Tenta outra vez.")
    val theTvsCertificateIsUnreadable: String get() = L("The TV's certificate is unreadable", "O certificado da TV não se lê")
    val theTvsLauncherDidntAnswerTry: String get() = L("The TV's launcher didn't answer. Try again", "O launcher da TV não respondeu. Tenta outra vez")
    val thereAreNoChannelsInGoattvs: String get() = L("There are no channels in GoatTV's list", "A lista do GoatTV não tem canais")
    val thisChannelIsntAvailableOnThe: String get() = L("This channel isn't available on the TV", "Este canal não está disponível na TV")
    val thisNetworkCantFindTheGoat: String get() = L("This network can't find the GOAT server (its DNS may be blocking it). Try again on mobile data, or use Share.", "Esta rede não encontra o servidor GOAT (o DNS dela pode estar a bloqueá-lo). Tenta com os dados móveis, ou usa Partilhar.")
    val thisTvDoesntKnowThisPhone: String get() = device("This TV doesn't know this phone", "Esta TV não conhece este telemóvel")
    val toUseItAgainYoullHave: String get() = L("To use it again, you'll have to pair it again.", "Para a voltares a usar, tens de a emparelhar outra vez.")
    val tooManyReportsFromThisNetwork: String get() = L("Too many reports from this network. Try again later, or use Share.", "Demasiados relatórios desta rede. Tenta mais tarde, ou usa Partilhar.")
    val tooManyWrongPinsRestartThe: String get() = L("Too many wrong PINs. Restart the Apple TV and try again.", "Demasiados PINs errados. Reinicia a Apple TV e tenta outra vez.")
    val touchSurface: String get() = L("Touch surface", "Superfície de toque")
    val tryAgain: String get() = L("Try again", "Tentar outra vez")
    val tvIsOff: String get() = L("TV is off", "A TV está desligada")
    val tvs: String get() = L("TVs", "TVs")
    val pickYouTubeOnTheTv: String get() = L("On the TV, pick your YouTube app (choose “Always” so it doesn’t ask again).", "Na TV, escolhe a app do YouTube (escolhe “Sempre” para não voltar a perguntar).")
    val typeOnTheTv: String get() = L("Type on the TV", "Escrever na TV")
    val typeTheCodeShownOnThe: String get() = L("Type the code shown on the TV.", "Escreve o código que aparece na TV.")
    val typeThePinShownOnThe: String get() = L("Type the PIN shown on the TV.", "Escreve o PIN que aparece na TV.")
    val updateGoatlauncherOnTheTvTo: String get() = L("Update GoatLauncher on the TV to change the volume from here", "Atualiza o GoatLauncher na TV para mudares o volume daqui")
    val version: String get() = L("Version", "Versão")
    val vibration: String get() = L("Vibration", "Vibração")
    val volDown: String get() = L("Vol −", "Vol −")
    val volUp: String get() = L("Vol +", "Vol +")
    val whatHappened: String get() = L("What happened?", "O que aconteceu?")
    val whatTheAppDidSoFar: String get() = L("What the app did so far will be gone, and can't be sent in a report.", "O que a app fez até agora desaparece, e já não pode ir num relatório.")
    val whatTheAppDidToSend: String get() = L("What the app did, to send when something fails", "O que a app fez, para mandar quando algo falha")
    val whatTheAppKeepsAndSends: String get() = L("What the app keeps and sends, and why", "O que a app guarda e envia, e porquê")
    val withGoatlauncherOnTheTvAll: String get() = L("With GoatLauncher on the TV, all its apps show up here, with their banners.", "Com o GoatLauncher na TV, aparecem aqui todas as apps dela, com os banners.")
    val wrongPinTryAgainTheTv: String get() = L("Wrong PIN. Try again: the TV will show a new one.", "PIN errado. Tenta outra vez: a TV mostra um novo.")
    val youHaveTheLatestVersion: String get() = L("You have the latest version", "Tens a versão mais recente")

    /** Todos, para o teste que os confere com contracts/strings.json. */
    val table: List<Pair<String, () -> String>> = listOf(
        "moveUp" to { moveUp },
        "moveDown" to { moveDown },
        "moveLeft" to { moveLeft },
        "moveRight" to { moveRight },
        "select" to { select },
        "aFewMinutes" to { aFewMinutes },
        "addATv" to { addATv },
        "all" to { all },
        "allApps" to { allApps },
        "allTheTvsAppsHere" to { allTheTvsAppsHere },
        "allowGoatremoteToInstallAppsThen" to { allowGoatremoteToInstallAppsThen },
        "androidTvGoogleTvShieldSony" to { androidTvGoogleTvShieldSony },
        "androidTvsDontShareTheirApp" to { androidTvsDontShareTheirApp },
        "arrows" to { arrows },
        "audio" to { audio },
        "back" to { back },
        "cancel" to { cancel },
        "cantReachIt" to { cantReachIt },
        "cantReachTheTv" to { cantReachTheTv },
        "changeTheTvsVolumeWhileThe" to { changeTheTvsVolumeWhileThe },
        "channelDown" to { channelDown },
        "channelUp" to { channelUp },
        "channels" to { channels },
        "checking" to { checking },
        "clear" to { clear },
        "clearTheDiagnosticsLog" to { clearTheDiagnosticsLog },
        "connected" to { connected },
        "connecting" to { connecting },
        "connectingLower" to { connectingLower },
        "connectingToTheTv" to { connectingToTheTv },
        "copy" to { copy },
        "couldntCheckForUpdates" to { couldntCheckForUpdates },
        "couldntDownloadTheUpdate" to { couldntDownloadTheUpdate },
        "couldntFindTheTvOnThe" to { couldntFindTheTvOnThe },
        "couldntGetTheChannelsFromGoattv" to { couldntGetTheChannelsFromGoattv },
        "diagnostics" to { diagnostics },
        "downloading" to { downloading },
        "favourites" to { favourites },
        "forget" to { forget },
        "forward" to { forward },
        "goatlauncherIsntRunningOnTheTv" to { goatlauncherIsntRunningOnTheTv },
        "goattvDidntAnswerTryAgain" to { goattvDidntAnswerTryAgain },
        "goattvDidntSwitchChannelsCheckThe" to { goattvDidntSwitchChannelsCheckThe },
        "goattvHasToBeOpenOn" to { goattvHasToBeOpenOn },
        "goattvIsntOpenOnTheTv" to { goattvIsntOpenOnTheTv },
        "guide" to { guide },
        "home" to { home },
        "homeScreen" to { homeScreen },
        "howCanWeReachYouOptional" to { howCanWeReachYouOptional },
        "input" to { input },
        "isItOnAndOnThe" to { isItOnAndOnThe },
        "keyboard" to { keyboard },
        "lastCh" to { lastCh },
        "lookingForTvsOnThisNetwork" to { lookingForTvsOnThisNetwork },
        "more" to { more },
        "mute" to { mute },
        "neverIncludesPinsCodesOrKeys" to { neverIncludesPinsCodesOrKeys },
        "next" to { next },
        "nextChannel" to { nextChannel },
        "noChannelsFound" to { noChannelsFound },
        "noPinOnTheTv" to { noPinOnTheTv },
        "onTheAppleTvOpenSettings" to { onTheAppleTvOpenSettings },
        "turnAirplayOnAndSetAllow" to { turnAirplayOnAndSetAllow },
        "stayOnThatScreenAndTap" to { stayOnThatScreenAndTap },
        "showThePin" to { showThePin },
        "stillNoPinRestartTheApple" to { stillNoPinRestartTheApple },
        "notPaired" to { notPaired },
        "nowPlaying" to { nowPlaying },
        "numberKeys" to { numberKeys },
        "keys" to { keys },
        "keyNames" to { keyNames },
        "noTvFoundYet" to { noTvFoundYet },
        "stillLookingOnThisWifi" to { stillLookingOnThisWifi },
        "notOnWifi" to { notOnWifi },
        "writeWhatHappened" to { writeWhatHappened },
        "youJustSentAReport" to { youJustSentAReport },
        "turnTheTvOnSameWifi" to { turnTheTvOnSameWifi },
        "guestWifiKeepsDevicesApart" to { guestWifiKeepsDevicesApart },
        "orTypeTheTvsIpBelow" to { orTypeTheTvsIpBelow },
        "searchAgain" to { searchAgain },
        "typeTheIp" to { typeTheIp },
        "showTheNamesUnderTheKeys" to { showTheNamesUnderTheKeys },
        "switchSides" to { switchSides },
        "moveTheArrowsToTheOther" to { moveTheArrowsToTheOther },
        "theme" to { theme },
        "themeSystem" to { themeSystem },
        "themeDark" to { themeDark },
        "themeLight" to { themeLight },
        "numbers" to { numbers },
        "onThisNetwork" to { onThisNetwork },
        "openGoattv" to { openGoattv },
        "openedOnThisTv" to { openedOnThisTv },
        "options" to { options },
        "orByIpAddress" to { orByIpAddress },
        "pair" to { pair },
        "pairAgainTheTvWillShow" to { pairAgainTheTvWillShow },
        "pairThisTvAgain" to { pairThisTvAgain },
        "pairedF" to { pairedF },
        "pairedM" to { pairedM },
        "pairing" to { pairing },
        "phoneVolumeButtons" to { phoneVolumeButtons },
        "playPause" to { playPause },
        "power" to { power },
        "previous" to { previous },
        "previousChannel" to { previousChannel },
        "privacyPolicy" to { privacyPolicy },
        "recentlyOpened" to { recentlyOpened },
        "rewind" to { rewind },
        "search" to { search },
        "searchChannels" to { searchChannels },
        "searchPassword" to { searchPassword },
        "send" to { send },
        "sendAReport" to { sendAReport },
        "sendReport" to { sendReport },
        "sendThisReport" to { sendThisReport },
        "sendThisReportWhy" to { sendThisReportWhy },
        "acceptGoatRemoteOnTheTv" to { acceptGoatRemoteOnTheTv },
        "theTvDidntLetThePhoneIn" to { theTvDidntLetThePhoneIn },
        "rokuAllowControl" to { rokuAllowControl },
        "alsoOtherBrands" to { alsoOtherBrands },
        "settings" to { settings },
        "share" to { share },
        "showTheNumberPadOn" to { showTheNumberPadOn },
        "subtitles" to { subtitles },
        "swipeToMoveTapToSelect" to { swipeToMoveTapToSelect },
        "tapTheBinToForgetA" to { tapTheBinToForgetA },
        "thatCodeDoesntMatchCheckThe" to { thatCodeDoesntMatchCheckThe },
        "theAppleTvCantChangeThis" to { theAppleTvCantChangeThis },
        "theAppleTvHasTooMany" to { theAppleTvHasTooMany },
        "theAppleTvIsBusyPairing" to { theAppleTvIsBusyPairing },
        "theAppleTvIsntAcceptingNew" to { theAppleTvIsntAcceptingNew },
        "theListIsTooLongOnly" to { theListIsTooLongOnly },
        "thePinWorkedOverAirplayBut" to { thePinWorkedOverAirplayBut },
        "theTvClosedTheConnection" to { theTvClosedTheConnection },
        "theTvClosedTheConnectionTry" to { theTvClosedTheConnectionTry },
        "theTvsCertificateIsUnreadable" to { theTvsCertificateIsUnreadable },
        "theTvsLauncherDidntAnswerTry" to { theTvsLauncherDidntAnswerTry },
        "thereAreNoChannelsInGoattvs" to { thereAreNoChannelsInGoattvs },
        "thisChannelIsntAvailableOnThe" to { thisChannelIsntAvailableOnThe },
        "thisNetworkCantFindTheGoat" to { thisNetworkCantFindTheGoat },
        "thisTvDoesntKnowThisPhone" to { thisTvDoesntKnowThisPhone },
        "toUseItAgainYoullHave" to { toUseItAgainYoullHave },
        "tooManyReportsFromThisNetwork" to { tooManyReportsFromThisNetwork },
        "tooManyWrongPinsRestartThe" to { tooManyWrongPinsRestartThe },
        "touchSurface" to { touchSurface },
        "tryAgain" to { tryAgain },
        "tvIsOff" to { tvIsOff },
        "tvs" to { tvs },
        "pickYouTubeOnTheTv" to { pickYouTubeOnTheTv },
        "typeOnTheTv" to { typeOnTheTv },
        "typeTheCodeShownOnThe" to { typeTheCodeShownOnThe },
        "typeThePinShownOnThe" to { typeThePinShownOnThe },
        "updateGoatlauncherOnTheTvTo" to { updateGoatlauncherOnTheTvTo },
        "version" to { version },
        "vibration" to { vibration },
        "volDown" to { volDown },
        "volUp" to { volUp },
        "whatHappened" to { whatHappened },
        "whatTheAppDidSoFar" to { whatTheAppDidSoFar },
        "whatTheAppDidToSend" to { whatTheAppDidToSend },
        "whatTheAppKeepsAndSends" to { whatTheAppKeepsAndSends },
        "withGoatlauncherOnTheTvAll" to { withGoatlauncherOnTheTvAll },
        "wrongPinTryAgainTheTv" to { wrongPinTryAgainTheTv },
        "youHaveTheLatestVersion" to { youHaveTheLatestVersion },
        "asking" to { asking },
        "done" to { done },
        "theTvDidntAnswer" to { theTvDidntAnswer },
        "couldntDoIt" to { couldntDoIt },
        "onTheTv" to { onTheTv },
        "onTheTvWhy" to { onTheTvWhy },
        "continueWatching" to { continueWatching },
        "nothingToContinue" to { nothingToContinue },
        "sleepTimer" to { sleepTimer },
        "timerOff" to { timerOff },
        "family" to { family },
        "screenTimeToday" to { screenTimeToday },
        "lockTheTvNow" to { lockTheTvNow },
        "tvLocked" to { tvLocked },
        "setAParentalCodeFirst" to { setAParentalCodeFirst },
        "turnOnLauncherAccessibility" to { turnOnLauncherAccessibility },
        "updateGoatlauncherOnTheTv" to { updateGoatlauncherOnTheTv },
        "sentToTheTv" to { sentToTheTv },
        "noTvAppOpensThisLink" to { noTvAppOpensThisLink },
        "noLinkToSend" to { noLinkToSend },
        "itsLockedTheTvAsksForTheCode" to { itsLockedTheTvAsksForTheCode },
        "connectToATvToSendLinks" to { connectToATvToSendLinks },
    )
}

/** O que o indicador do volume mostra para cada motivo. */
val cc.slokker.goatremote.data.VolumeProblem.text: String
    get() = when (this) {
        cc.slokker.goatremote.data.VolumeProblem.UPDATE_LAUNCHER -> Strings.updateGoatlauncherOnTheTvTo
        cc.slokker.goatremote.data.VolumeProblem.LAUNCHER_NOT_RUNNING -> Strings.goatlauncherIsntRunningOnTheTv
        cc.slokker.goatremote.data.VolumeProblem.NO_ANSWER -> Strings.theTvsLauncherDidntAnswerTry
    }
