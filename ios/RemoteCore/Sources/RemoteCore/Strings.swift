import Foundation

/// Os textos fixos da app, com os mesmos nomes que no Android (Strings.kt) e conferidos por contracts/strings.json. Cada
/// um escolhe a língua quando se lê, como o L() que estava em cada sítio (inglês ou português, conforme a língua do iPhone).
public enum Strings {
    /// Só para os testes (em Linux não há língua do iPhone).
    public static var moveUp: String { pick("Up", "Cima") }
    public static var moveDown: String { pick("Down", "Baixo") }
    public static var moveLeft: String { pick("Left", "Esquerda") }
    public static var moveRight: String { pick("Right", "Direita") }
    public static var select: String { pick("Select", "Escolher") }
    public static var language: String?

    /// O texto na língua do iPhone: o português está no código; as outras línguas vêm das traduções (Resources/
    /// translations, as mesmas no Android), procuradas pelo inglês. Sem tradução, fica o inglês.
    public static func pick(_ en: String, _ pt: String) -> String {
        let code = Translations.code(language ?? Locale.preferredLanguages.first ?? "en")
        switch code {
        case "en": return en
        case "pt": return pt
        // O português do Brasil: a tradução, senão o de Portugal.
        case "pt-BR": return Translations.table(code)[en] ?? pt
        default: return Translations.table(code)[en] ?? en
        }
    }

    /// On an iPad (set when the app starts) the texts that name the device say "iPad".
    public static var tablet = false

    /// Like `pick`, for a text that names the device it runs on; the translations have it for both.
    private static func device(_ en: String, _ pt: String) -> String {
        guard tablet else { return pick(en, pt) }
        return pick(en.replacingOccurrences(of: "iPhone", with: "iPad"),
                    pt.replacingOccurrences(of: "iPhone", with: "iPad").replacingOccurrences(of: "telemóvel", with: "iPad"))
    }

    /// Como `pick`, com valores: `{0}`, `{1}`… no texto trocam-se por `args`, pela ordem.
    public static func format(_ en: String, _ pt: String, _ args: CustomStringConvertible...) -> String {
        var text = pick(en, pt)
        for (i, value) in args.enumerated() { text = text.replacingOccurrences(of: "{\(i)}", with: value.description) }
        return text
    }

    public static var aFewMinutes: String { pick("a few minutes", "uns minutos") }
    public static var addATv: String { pick("Add a TV", "Juntar uma TV") }
    public static var all: String { pick("All", "Todos") }
    public static var allApps: String { pick("All apps", "Todas as apps") }
    public static var allTheTvsAppsHere: String { pick("All the TV's apps here", "Todas as apps da TV aqui") }
    public static var androidTvGoogleTvShieldSony: String { device("Android TV, Google TV (SHIELD, Sony, Philips, TCL, Chromecast…) and Apple TV. The TV and the iPhone must be on the same Wi-Fi.", "Android TV, Google TV (SHIELD, Sony, Philips, TCL, Chromecast…) e Apple TV. A TV e o iPhone têm de estar na mesma rede Wi-Fi.") }
    public static var androidTvsDontShareTheirApp: String { pick("Android TVs don't share their app list with the remote. Apps show up here as you open them on the TV, or all of them, with their banners, if the TV has GoatLauncher.", "As Android TV não dão a lista de apps ao comando. As apps vão aparecendo aqui à medida que as abres na TV, ou todas, com os banners, se a TV tiver o GoatLauncher.") }
    public static var apps: String { pick("Apps", "Apps") }
    public static var arrows: String { pick("Arrows", "Setas") }
    public static var audio: String { pick("Audio", "Áudio") }
    public static var back: String { pick("Back", "Voltar") }
    public static var cancel: String { pick("Cancel", "Cancelar") }
    public static var cantReachIt: String { pick("Can't reach it", "Sem ligação") }
    public static var cantReachTheTv: String { pick("Can't reach the TV", "Não chego à TV") }
    public static var changeTheTvsVolumeWhileThe: String { pick("Change the TV's volume while the app is open", "Mexem no volume da TV com a app aberta") }
    public static var channelDown: String { pick("Ch −", "Can −") }
    public static var channelUp: String { pick("Ch +", "Can +") }
    public static var channels: String { pick("Channels", "Canais") }
    public static var checking: String { pick("Checking…", "A procurar…") }
    public static var clear: String { pick("Clear", "Limpar") }
    public static var clearTheDiagnosticsLog: String { pick("Clear the diagnostics log?", "Limpar o registo de diagnóstico?") }
    public static var close: String { pick("Close", "Fechar") }
    public static var connected: String { pick("connected", "ligada") }
    public static var connecting: String { pick("Connecting…", "A ligar…") }
    public static var connectingLower: String { pick("connecting", "a ligar") }
    public static var connectingToTheTv: String { pick("Connecting to the TV…", "A ligar à TV…") }
    public static var copy: String { pick("Copy", "Copiar") }
    public static var couldntCheckForUpdates: String { pick("Couldn't check for updates", "Não deu para procurar atualizações") }
    public static var couldntDownloadTheUpdate: String { pick("Couldn't download the update", "Não foi possível descarregar a atualização") }
    public static var couldntFindTheTvOnThe: String { pick("Couldn't find the TV on the network", "Não deu para encontrar a TV na rede") }
    public static var couldntGetTheChannelsFromGoattv: String { pick("Couldn't get the channels from GoatTV.", "Não deu para ter os canais do GoatTV.") }
    public static var diagnostics: String { pick("Diagnostics", "Diagnóstico") }
    public static var downloading: String { pick("Downloading…", "A descarregar…") }
    public static var favourites: String { pick("Favourites", "Favoritos") }
    public static var forget: String { pick("Forget", "Esquecer") }
    public static var forward: String { pick("Forward", "Avançar") }
    public static var goatlauncherIsntRunningOnTheTv: String { pick("GoatLauncher isn't running on the TV. Open it. If you removed it, forget this TV and pair it again", "O GoatLauncher não está a correr na TV. Abre-o. Se o tiraste, esquece esta TV e emparelha-a outra vez") }
    public static var goatremoteCantLookForTvsAllow: String { device("GoatRemote can't look for TVs. Allow Local Network for GoatRemote in Settings, and check that the iPhone is on Wi-Fi.", "O GoatRemote não consegue procurar TVs. Autoriza a Rede local para o GoatRemote nas Definições, e vê se o iPhone está no Wi-Fi.") }
    public static var goattvDidntAnswerTryAgain: String { pick("GoatTV didn't answer. Try again", "O GoatTV não respondeu. Tenta outra vez") }
    public static var goattvDidntSwitchChannelsCheckThe: String { pick("GoatTV didn't switch channels. Check the TV and try again", "O GoatTV não mudou de canal. Vê a TV e tenta outra vez") }
    public static var goattvHasToBeOpenOn: String { pick("GoatTV has to be open on the TV", "O GoatTV tem de estar aberto na TV") }
    public static var goattvIsntOpenOnTheTv: String { pick("GoatTV isn't open on the TV.", "O GoatTV não está aberto na TV.") }
    public static var guide: String { pick("Guide", "Guia") }
    public static var home: String { pick("Home", "Início") }
    public static var homeScreen: String { pick("Home screen", "Ecrã inicial") }
    public static var howCanWeReachYouOptional: String { pick("How can we reach you? (optional)", "Como te contactamos? (opcional)") }
    public static var input: String { pick("Input", "Entrada") }
    public static var isItOnAndOnThe: String { pick("Is it on and on the same Wi-Fi? ", "Está ligada e na mesma rede Wi-Fi? ") }
    public static var keyboard: String { pick("Keyboard", "Teclado") }
    public static var lastCh: String { pick("Last ch", "Último can") }
    public static var lookingForTvsOnThisNetwork: String { pick("Looking for TVs on this network…", "À procura de TVs nesta rede…") }
    public static var more: String { pick("More", "Mais") }
    public static var mute: String { pick("Mute", "Silenciar") }
    public static var neverIncludesPinsCodesOrKeys: String { device("Never includes PINs, codes or keys. Nothing is sent until you send or share it.", "Nunca tem PINs, códigos nem chaves. Nada sai do telemóvel até o enviares ou partilhares.") }
    public static var next: String { pick("Next", "Seguinte") }
    public static var nextChannel: String { pick("Next channel", "Canal seguinte") }
    public static var noChannelsFound: String { pick("No channels found", "Nenhum canal encontrado") }
    public static var noPinOnTheTv: String { pick("No PIN on the TV?", "Não aparece o PIN na TV?") }
    public static var onTheAppleTvOpenSettings: String { pick("On the Apple TV, open Settings → AirPlay and Apple Home (or HomeKit).", "Na Apple TV, abre Definições → AirPlay e Apple Home (ou HomeKit).") }
    public static var turnAirplayOnAndSetAllow: String { pick("Turn AirPlay on and set Allow Access to “Anyone on the Same Network”.", "Liga o AirPlay e põe Permitir acesso em “Todos na mesma rede”.") }
    public static var stayOnThatScreenAndTap: String { pick("Stay on that screen and tap “Show the PIN” here.", "Fica nesse ecrã e toca aqui em “Mostrar o PIN”.") }
    public static var showThePin: String { pick("Show the PIN", "Mostrar o PIN") }
    public static var stillNoPinRestartTheApple: String { pick("Still no PIN? Restart the Apple TV (Settings → System → Restart) and try again. After several tries it stops answering for a while.", "O PIN continua sem aparecer? Reinicia a Apple TV (Definições → Sistema → Reiniciar) e tenta outra vez. Depois de várias tentativas, ela deixa de responder durante algum tempo.") }
    public static var noTvPairedYetOpenGoatremote: String { pick("No TV paired yet. Open GoatRemote and add one", "Ainda não há TV emparelhada. Abre o GoatRemote e junta uma") }
    public static var notPaired: String { pick("Not paired", "Não emparelhada") }
    public static var nowPlaying: String { pick("Now playing", "A dar agora") }
    public static var numberKeys: String { pick("Number keys", "Teclas numéricas") }
    public static var keys: String { pick("Keys", "Teclas") }
    public static var keyNames: String { pick("Key names", "Nomes das teclas") }
    public static var noTvFoundYet: String { pick("No TV found yet", "Ainda não encontrei nenhuma TV") }
    public static var stillLookingOnThisWifi: String { pick("Still looking on this Wi-Fi…", "Continuo à procura nesta rede Wi-Fi…") }
    public static var notOnWifi: String { pick("Not on Wi-Fi. Connect to the same Wi-Fi as the TV.", "Sem Wi-Fi. Liga-te à mesma rede Wi-Fi da TV.") }
    public static var writeWhatHappened: String { pick("Write what happened before you send it.", "Escreve o que aconteceu antes de enviar.") }
    public static var youJustSentAReport: String { pick("You just sent a report. Wait a few minutes before sending another one.", "Acabaste de enviar um relatório. Espera uns minutos antes de enviar outro.") }
    public static var turnTheTvOnSameWifi: String { device("Turn the TV on and check it's on the same Wi-Fi as this iPhone.", "Liga a TV e confirma que está na mesma rede Wi-Fi que este iPhone.") }
    public static var guestWifiKeepsDevicesApart: String { pick("Guest Wi-Fi and some mesh routers keep devices apart. Try your main Wi-Fi.", "As redes de convidados e alguns routers mesh separam os aparelhos. Experimenta a rede Wi-Fi principal.") }
    public static var orTypeTheTvsIpBelow: String { pick("Or type the TV's IP address below. You'll find it in the TV's Settings → Network.", "Ou escreve o endereço IP da TV aqui em baixo. Está nas Definições da TV → Rede.") }
    public static var searchAgain: String { pick("Search again", "Procurar outra vez") }
    public static var typeTheIp: String { pick("Type the IP", "Escrever o IP") }
    public static var showTheNamesUnderTheKeys: String { pick("Show the names under the keys at the bottom", "Mostra os nomes por baixo das teclas de baixo") }
    public static var switchSides: String { pick("Switch sides", "Trocar os lados") }
    public static var moveTheArrowsToTheOther: String { pick("Move the arrows to the other side", "Passa as setas para o outro lado") }
    public static var theme: String { pick("Theme", "Tema") }
    public static var themeSystem: String { pick("System", "Sistema") }
    public static var themeDark: String { pick("Dark", "Escuro") }
    public static var themeLight: String { pick("Light", "Claro") }
    public static var numbers: String { pick("Numbers", "Números") }
    public static var onThisNetwork: String { pick("On this network", "Nesta rede") }
    public static var openGoattv: String { pick("Open GoatTV", "Abrir o GoatTV") }
    public static var openSettings: String { pick("Open Settings", "Abrir Definições") }
    public static var openedOnThisTv: String { pick("Opened on this TV", "Abertas nesta TV") }
    public static var options: String { pick("Options", "Opções") }
    public static var orByIpAddress: String { pick("Or by IP address", "Ou pelo endereço IP") }
    public static var pair: String { pick("Pair", "Emparelhar") }
    public static var pairAgainTheTvWillShow: String { pick("Pair again: the TV will show a code.", "Emparelha outra vez: a TV mostra um código.") }
    public static var pairThisTvAgain: String { pick("Pair this TV again", "Emparelhar esta TV outra vez") }
    public static var pairedF: String { pick("Paired", "Emparelhada") }
    public static var pairedM: String { pick("Paired", "Emparelhado") }
    public static var pairing: String { pick("Pairing…", "A emparelhar…") }
    public static var phoneVolumeButtons: String { device("iPhone volume buttons", "Botões de volume do iPhone") }
    public static var playPause: String { pick("Play/Pause", "Reproduzir/pausa") }
    public static var power: String { pick("Power", "Ligar") }
    public static var previous: String { pick("Previous", "Anterior") }
    public static var previousChannel: String { pick("Previous channel", "Canal anterior") }
    public static var privacyPolicy: String { pick("Privacy policy", "Política de privacidade") }
    public static var recentlyOpened: String { pick("Recently opened", "Abertas há pouco") }
    public static var rewind: String { pick("Rewind", "Recuar") }
    public static var search: String { pick("Search", "Pesquisa") }
    public static var searchChannels: String { pick("Search channels", "Procurar canais") }
    public static var searchPassword: String { pick("Search, password…", "Pesquisa, palavra-passe…") }
    public static var send: String { pick("Send", "Enviar") }
    public static var sendAReport: String { pick("Send a report", "Enviar relatório") }
    public static var sendReport: String { pick("Send report", "Enviar relatório") }
    public static var sendThisReport: String { pick("Send this report?", "Enviar este relatório?") }
    public static var acceptGoatRemoteOnTheTv: String { pick("The TV is asking whether to let GoatRemote in. Accept it with the TV's remote.", "A TV está a perguntar se deixa entrar o GoatRemote. Aceita com o comando da TV.") }
    public static var theTvDidntLetThePhoneIn: String { pick("The TV didn't let GoatRemote in. Try again and accept it on the TV.", "A TV não deixou entrar o GoatRemote. Tenta outra vez e aceita na TV.") }
    public static var rokuAllowControl: String { pick("The Roku refused. On the Roku, turn on Settings → System → Advanced system settings → Control by mobile apps.", "O Roku recusou. No Roku, liga Definições → Sistema → Definições avançadas do sistema → Controlo por apps móveis.") }
    public static var alsoOtherBrands: String { pick("Also Roku, Samsung, LG, VIZIO, Philips, Panasonic, Xiaomi and Fire TV.", "Também Roku, Samsung, LG, VIZIO, Philips, Panasonic, Xiaomi e Fire TV.") }
    public static var sendThisReportWhy: String { pick("Only send one if something isn't working. It sends what the app did so far to the GoatRemote team.", "Envia só se alguma coisa não estiver a funcionar. Segue para a equipa do GoatRemote o que a app fez até agora.") }
    public static var settings: String { pick("Settings", "Definições") }
    public static var showTheNumberPadOn: String { pick("Adds the number pad to the remote (not on Apple TV)", "Junta o teclado numérico ao comando (não na Apple TV)") }
    public static var subtitles: String { pick("Subtitles", "Legendas") }
    public static var swipeLeftOnATvTo: String { pick("Swipe left on a TV to forget it.", "Desliza uma TV para a esquerda para a esquecer.") }
    public static var swipeToMoveTapToSelect: String { pick("Swipe to move · tap to select", "Desliza para andar · toca para escolher") }
    public static var thatCodeDoesntMatchCheckThe: String { pick("That code doesn't match. Check the one on the TV.", "Esse código não bate certo. Vê o que está na TV.") }
    public static var theAppleTvCantChangeThis: String { pick("The Apple TV can't change this TV's volume. Use its remote", "A Apple TV não muda o volume desta TV. Usa o comando dela") }
    public static var theAppleTvHasTooMany: String { pick("The Apple TV has too many paired devices. Remove one in Settings → Remotes and Devices → Remote App and Devices.", "A Apple TV tem demasiados aparelhos emparelhados. Remove um em Definições → Comandos e dispositivos → App Remote e dispositivos.") }
    public static var theAppleTvIsBusyPairing: String { pick("The Apple TV is busy pairing with another device. Try again in a moment.", "A Apple TV está a emparelhar com outro aparelho. Tenta outra vez daqui a pouco.") }
    public static var theAppleTvIsntAcceptingNew: String { pick("The Apple TV isn't accepting new devices.", "A Apple TV não está a aceitar aparelhos novos.") }
    public static var theListIsTooLongOnly: String { pick("The list is too long: only part of it is shown here.", "A lista é longa demais: aqui só aparece uma parte.") }
    public static var thePinWorkedOverAirplayBut: String { pick("The PIN worked over AirPlay, but this Apple TV doesn't accept it for the remote. Send a report so we can look into it.", "O PIN funcionou pelo AirPlay, mas esta Apple TV não o aceita para o comando. Envia um relatório para vermos.") }
    public static var theTvClosedTheConnection: String { pick("The TV closed the connection", "A TV fechou a ligação") }
    public static var theTvClosedTheConnectionTry: String { pick("The TV closed the connection. Try again.", "A TV fechou a ligação. Tenta outra vez.") }
    public static var theTvsCertificateIsUnreadable: String { pick("The TV's certificate is unreadable", "O certificado da TV não se lê") }
    public static var theTvsLauncherDidntAnswer: String { pick("The TV's launcher didn't answer", "O launcher da TV não respondeu") }
    public static var theTvsLauncherDidntAnswerTry: String { pick("The TV's launcher didn't answer. Try again", "O launcher da TV não respondeu. Tenta outra vez") }
    public static var thereAreNoChannelsInGoattvs: String { pick("There are no channels in GoatTV's list", "A lista do GoatTV não tem canais") }
    public static var thisChannelIsntAvailableOnThe: String { pick("This channel isn't available on the TV", "Este canal não está disponível na TV") }
    public static var thisNetworkCantFindTheGoat: String { pick("This network can't find the GOAT server (its DNS may be blocking it). Try again on mobile data, or use Share.", "Esta rede não encontra o servidor GOAT (o DNS dela pode estar a bloqueá-lo). Tenta com os dados móveis, ou usa Partilhar.") }
    public static var thisTvDoesntKnowThisPhone: String { device("This TV doesn't know this iPhone", "Esta TV não conhece este iPhone") }
    public static var toUseItAgainYoullHave: String { pick("To use it again, you'll have to pair it again.", "Para a voltares a usar, tens de a emparelhar outra vez.") }
    public static var tooManyReportsFromThisNetwork: String { pick("Too many reports from this network. Try again later, or use Share.", "Demasiados relatórios desta rede. Tenta mais tarde, ou usa Partilhar.") }
    public static var tooManyWrongPinsRestartThe: String { pick("Too many wrong PINs. Restart the Apple TV and try again.", "Demasiados PINs errados. Reinicia a Apple TV e tenta outra vez.") }
    public static var touchSurface: String { pick("Touch surface", "Superfície de toque") }
    public static var tryAgain: String { pick("Try again", "Tentar outra vez") }
    public static var tvIsOff: String { pick("TV is off", "A TV está desligada") }
    public static var tvs: String { pick("TVs", "TVs") }
    public static var pickYouTubeOnTheTv: String { pick("On the TV, pick your YouTube app (choose “Always” so it doesn’t ask again).", "Na TV, escolhe a app do YouTube (escolhe “Sempre” para não voltar a perguntar).") }
    public static var typeOnTheTv: String { pick("Type on the TV", "Escrever na TV") }
    public static var typeTheCodeShownOnThe: String { pick("Type the code shown on the TV.", "Escreve o código que aparece na TV.") }
    public static var typeThePinShownOnThe: String { pick("Type the PIN shown on the TV.", "Escreve o PIN que aparece na TV.") }
    public static var updateGoatlauncherOnTheTvTo: String { pick("Update GoatLauncher on the TV to change the volume from here", "Atualiza o GoatLauncher na TV para mudares o volume daqui") }
    public static var version: String { pick("Version", "Versão") }
    public static var vibration: String { pick("Vibration", "Vibração") }
    public static var volDown: String { pick("Vol −", "Vol −") }
    public static var volUp: String { pick("Vol +", "Vol +") }
    public static var whatHappened: String { pick("What happened?", "O que aconteceu?") }
    public static var whatTheAppDidSoFar: String { pick("What the app did so far will be gone, and can't be sent in a report.", "O que a app fez até agora desaparece, e já não pode ir num relatório.") }
    public static var whatTheAppDidToSend: String { pick("What the app did, to send when something fails", "O que a app fez, para mandar quando algo falha") }
    public static var whatTheAppKeepsAndSends: String { pick("What the app keeps and sends, and why", "O que a app guarda e envia, e porquê") }
    public static var withGoatlauncherOnTheTvAll: String { pick("With GoatLauncher on the TV, all its apps show up here, with their banners.", "Com o GoatLauncher na TV, aparecem aqui todas as apps dela, com os banners.") }
    public static var wrongPinTryAgainTheTv: String { pick("Wrong PIN. Try again: the TV will show a new one.", "PIN errado. Tenta outra vez: a TV mostra um novo.") }
    public static var youHaveTheLatestVersion: String { pick("You have the latest version", "Tens a versão mais recente") }

    public static var asking: String { pick("Asking the TV…", "A perguntar à TV…") }
    public static var done: String { pick("Done.", "Feito.") }
    public static var theTvDidntAnswer: String { pick("The TV didn't answer. It may be off.", "A TV não respondeu. Pode estar desligada.") }
    public static var couldntDoIt: String { pick("Couldn't do it", "Não deu") }
    public static var onTheTv: String { pick("On the TV", "Na TV") }
    public static var onTheTvWhy: String { pick("What's on, continue watching, sleep timer and family.", "O que está a dar, continuar a ver, temporizador e família.") }
    public static var continueWatching: String { pick("Continue watching", "Continuar a ver") }
    public static var nothingToContinue: String { pick("Nothing to continue on this TV.", "Nada para continuar nesta TV.") }
    public static var sleepTimer: String { pick("Sleep timer", "Temporizador") }
    public static var timerOff: String { pick("Timer off", "Desligado") }
    public static var family: String { pick("Family", "Família") }
    public static var screenTimeToday: String { pick("Screen time today", "Tempo de ecrã hoje") }
    public static var lockTheTvNow: String { pick("Lock the TV now", "Bloquear a TV agora") }
    public static var tvLocked: String { pick("Locked. Entering the code on the TV unlocks it.", "Bloqueada. O código na TV desbloqueia-a.") }
    public static var setAParentalCodeFirst: String { pick("Set a parental code in GoatLauncher's settings on the TV first.", "Primeiro escolhe um código parental nas definições do GoatLauncher na TV.") }
    public static var turnOnLauncherAccessibility: String { pick("Turn on GoatLauncher's accessibility service on the TV.", "Liga o serviço de acessibilidade do GoatLauncher na TV.") }
    public static var updateGoatlauncherOnTheTv: String { pick("Update GoatLauncher on the TV.", "Atualiza o GoatLauncher na TV.") }
    public static var sentToTheTv: String { pick("Sent to the TV", "Enviado para a TV") }
    public static var noTvAppOpensThisLink: String { pick("No app on the TV opens this link.", "Nenhuma app da TV abre este link.") }
    public static var noLinkToSend: String { pick("There's no link to send.", "Não há nenhum link para enviar.") }
    public static var itsLockedTheTvAsksForTheCode: String { pick("It's locked: the TV asks for the code.", "Está bloqueada: a TV pede o código.") }
    public static var connectToATvToSendLinks: String { pick("Connect to a TV with GoatLauncher to send links.", "Liga-te a uma TV com o GoatLauncher para enviar links.") }

    /// Todos, para o teste que os confere com contracts/strings.json.
    public static let table: [(String, () -> String)] = [
        ("moveUp", { moveUp }),
        ("moveDown", { moveDown }),
        ("moveLeft", { moveLeft }),
        ("moveRight", { moveRight }),
        ("select", { select }),
        ("aFewMinutes", { aFewMinutes }),
        ("addATv", { addATv }),
        ("all", { all }),
        ("allApps", { allApps }),
        ("allTheTvsAppsHere", { allTheTvsAppsHere }),
        ("androidTvGoogleTvShieldSony", { androidTvGoogleTvShieldSony }),
        ("androidTvsDontShareTheirApp", { androidTvsDontShareTheirApp }),
        ("apps", { apps }),
        ("arrows", { arrows }),
        ("audio", { audio }),
        ("back", { back }),
        ("cancel", { cancel }),
        ("cantReachIt", { cantReachIt }),
        ("cantReachTheTv", { cantReachTheTv }),
        ("changeTheTvsVolumeWhileThe", { changeTheTvsVolumeWhileThe }),
        ("channelDown", { channelDown }),
        ("channelUp", { channelUp }),
        ("channels", { channels }),
        ("checking", { checking }),
        ("clear", { clear }),
        ("clearTheDiagnosticsLog", { clearTheDiagnosticsLog }),
        ("close", { close }),
        ("connected", { connected }),
        ("connecting", { connecting }),
        ("connectingLower", { connectingLower }),
        ("connectingToTheTv", { connectingToTheTv }),
        ("copy", { copy }),
        ("couldntCheckForUpdates", { couldntCheckForUpdates }),
        ("couldntDownloadTheUpdate", { couldntDownloadTheUpdate }),
        ("couldntFindTheTvOnThe", { couldntFindTheTvOnThe }),
        ("couldntGetTheChannelsFromGoattv", { couldntGetTheChannelsFromGoattv }),
        ("diagnostics", { diagnostics }),
        ("downloading", { downloading }),
        ("favourites", { favourites }),
        ("forget", { forget }),
        ("forward", { forward }),
        ("goatlauncherIsntRunningOnTheTv", { goatlauncherIsntRunningOnTheTv }),
        ("goatremoteCantLookForTvsAllow", { goatremoteCantLookForTvsAllow }),
        ("goattvDidntAnswerTryAgain", { goattvDidntAnswerTryAgain }),
        ("goattvDidntSwitchChannelsCheckThe", { goattvDidntSwitchChannelsCheckThe }),
        ("goattvHasToBeOpenOn", { goattvHasToBeOpenOn }),
        ("goattvIsntOpenOnTheTv", { goattvIsntOpenOnTheTv }),
        ("guide", { guide }),
        ("home", { home }),
        ("homeScreen", { homeScreen }),
        ("howCanWeReachYouOptional", { howCanWeReachYouOptional }),
        ("input", { input }),
        ("isItOnAndOnThe", { isItOnAndOnThe }),
        ("keyboard", { keyboard }),
        ("lastCh", { lastCh }),
        ("lookingForTvsOnThisNetwork", { lookingForTvsOnThisNetwork }),
        ("more", { more }),
        ("mute", { mute }),
        ("neverIncludesPinsCodesOrKeys", { neverIncludesPinsCodesOrKeys }),
        ("next", { next }),
        ("nextChannel", { nextChannel }),
        ("noChannelsFound", { noChannelsFound }),
        ("noPinOnTheTv", { noPinOnTheTv }),
        ("onTheAppleTvOpenSettings", { onTheAppleTvOpenSettings }),
        ("turnAirplayOnAndSetAllow", { turnAirplayOnAndSetAllow }),
        ("stayOnThatScreenAndTap", { stayOnThatScreenAndTap }),
        ("showThePin", { showThePin }),
        ("stillNoPinRestartTheApple", { stillNoPinRestartTheApple }),
        ("noTvPairedYetOpenGoatremote", { noTvPairedYetOpenGoatremote }),
        ("notPaired", { notPaired }),
        ("nowPlaying", { nowPlaying }),
        ("numberKeys", { numberKeys }),
        ("keys", { keys }),
        ("keyNames", { keyNames }),
        ("noTvFoundYet", { noTvFoundYet }),
        ("stillLookingOnThisWifi", { stillLookingOnThisWifi }),
        ("notOnWifi", { notOnWifi }),
        ("writeWhatHappened", { writeWhatHappened }),
        ("youJustSentAReport", { youJustSentAReport }),
        ("turnTheTvOnSameWifi", { turnTheTvOnSameWifi }),
        ("guestWifiKeepsDevicesApart", { guestWifiKeepsDevicesApart }),
        ("orTypeTheTvsIpBelow", { orTypeTheTvsIpBelow }),
        ("searchAgain", { searchAgain }),
        ("typeTheIp", { typeTheIp }),
        ("showTheNamesUnderTheKeys", { showTheNamesUnderTheKeys }),
        ("switchSides", { switchSides }),
        ("moveTheArrowsToTheOther", { moveTheArrowsToTheOther }),
        ("theme", { theme }),
        ("themeSystem", { themeSystem }),
        ("themeDark", { themeDark }),
        ("themeLight", { themeLight }),
        ("numbers", { numbers }),
        ("onThisNetwork", { onThisNetwork }),
        ("openGoattv", { openGoattv }),
        ("openSettings", { openSettings }),
        ("openedOnThisTv", { openedOnThisTv }),
        ("options", { options }),
        ("orByIpAddress", { orByIpAddress }),
        ("pair", { pair }),
        ("pairAgainTheTvWillShow", { pairAgainTheTvWillShow }),
        ("pairThisTvAgain", { pairThisTvAgain }),
        ("pairedF", { pairedF }),
        ("pairedM", { pairedM }),
        ("pairing", { pairing }),
        ("phoneVolumeButtons", { phoneVolumeButtons }),
        ("playPause", { playPause }),
        ("power", { power }),
        ("previous", { previous }),
        ("previousChannel", { previousChannel }),
        ("privacyPolicy", { privacyPolicy }),
        ("recentlyOpened", { recentlyOpened }),
        ("rewind", { rewind }),
        ("search", { search }),
        ("searchChannels", { searchChannels }),
        ("searchPassword", { searchPassword }),
        ("send", { send }),
        ("sendAReport", { sendAReport }),
        ("sendReport", { sendReport }),
        ("sendThisReport", { sendThisReport }),
        ("sendThisReportWhy", { sendThisReportWhy }),
        ("acceptGoatRemoteOnTheTv", { acceptGoatRemoteOnTheTv }),
        ("theTvDidntLetThePhoneIn", { theTvDidntLetThePhoneIn }),
        ("rokuAllowControl", { rokuAllowControl }),
        ("alsoOtherBrands", { alsoOtherBrands }),
        ("settings", { settings }),
        ("showTheNumberPadOn", { showTheNumberPadOn }),
        ("subtitles", { subtitles }),
        ("swipeLeftOnATvTo", { swipeLeftOnATvTo }),
        ("swipeToMoveTapToSelect", { swipeToMoveTapToSelect }),
        ("thatCodeDoesntMatchCheckThe", { thatCodeDoesntMatchCheckThe }),
        ("theAppleTvCantChangeThis", { theAppleTvCantChangeThis }),
        ("theAppleTvHasTooMany", { theAppleTvHasTooMany }),
        ("theAppleTvIsBusyPairing", { theAppleTvIsBusyPairing }),
        ("theAppleTvIsntAcceptingNew", { theAppleTvIsntAcceptingNew }),
        ("theListIsTooLongOnly", { theListIsTooLongOnly }),
        ("thePinWorkedOverAirplayBut", { thePinWorkedOverAirplayBut }),
        ("theTvClosedTheConnection", { theTvClosedTheConnection }),
        ("theTvClosedTheConnectionTry", { theTvClosedTheConnectionTry }),
        ("theTvsCertificateIsUnreadable", { theTvsCertificateIsUnreadable }),
        ("theTvsLauncherDidntAnswer", { theTvsLauncherDidntAnswer }),
        ("theTvsLauncherDidntAnswerTry", { theTvsLauncherDidntAnswerTry }),
        ("thereAreNoChannelsInGoattvs", { thereAreNoChannelsInGoattvs }),
        ("thisChannelIsntAvailableOnThe", { thisChannelIsntAvailableOnThe }),
        ("thisNetworkCantFindTheGoat", { thisNetworkCantFindTheGoat }),
        ("thisTvDoesntKnowThisPhone", { thisTvDoesntKnowThisPhone }),
        ("toUseItAgainYoullHave", { toUseItAgainYoullHave }),
        ("tooManyReportsFromThisNetwork", { tooManyReportsFromThisNetwork }),
        ("tooManyWrongPinsRestartThe", { tooManyWrongPinsRestartThe }),
        ("touchSurface", { touchSurface }),
        ("tryAgain", { tryAgain }),
        ("tvIsOff", { tvIsOff }),
        ("tvs", { tvs }),
        ("pickYouTubeOnTheTv", { pickYouTubeOnTheTv }),
        ("typeOnTheTv", { typeOnTheTv }),
        ("typeTheCodeShownOnThe", { typeTheCodeShownOnThe }),
        ("typeThePinShownOnThe", { typeThePinShownOnThe }),
        ("updateGoatlauncherOnTheTvTo", { updateGoatlauncherOnTheTvTo }),
        ("version", { version }),
        ("vibration", { vibration }),
        ("volDown", { volDown }),
        ("volUp", { volUp }),
        ("whatHappened", { whatHappened }),
        ("whatTheAppDidSoFar", { whatTheAppDidSoFar }),
        ("whatTheAppDidToSend", { whatTheAppDidToSend }),
        ("whatTheAppKeepsAndSends", { whatTheAppKeepsAndSends }),
        ("withGoatlauncherOnTheTvAll", { withGoatlauncherOnTheTvAll }),
        ("wrongPinTryAgainTheTv", { wrongPinTryAgainTheTv }),
        ("youHaveTheLatestVersion", { youHaveTheLatestVersion }),
        ("asking", { asking }),
        ("done", { done }),
        ("theTvDidntAnswer", { theTvDidntAnswer }),
        ("couldntDoIt", { couldntDoIt }),
        ("onTheTv", { onTheTv }),
        ("onTheTvWhy", { onTheTvWhy }),
        ("continueWatching", { continueWatching }),
        ("nothingToContinue", { nothingToContinue }),
        ("sleepTimer", { sleepTimer }),
        ("timerOff", { timerOff }),
        ("family", { family }),
        ("screenTimeToday", { screenTimeToday }),
        ("lockTheTvNow", { lockTheTvNow }),
        ("tvLocked", { tvLocked }),
        ("setAParentalCodeFirst", { setAParentalCodeFirst }),
        ("turnOnLauncherAccessibility", { turnOnLauncherAccessibility }),
        ("updateGoatlauncherOnTheTv", { updateGoatlauncherOnTheTv }),
        ("sentToTheTv", { sentToTheTv }),
        ("noTvAppOpensThisLink", { noTvAppOpensThisLink }),
        ("noLinkToSend", { noLinkToSend }),
        ("itsLockedTheTvAsksForTheCode", { itsLockedTheTvAsksForTheCode }),
        ("connectToATvToSendLinks", { connectToATvToSendLinks }),
    ]
}
