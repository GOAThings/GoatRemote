import Foundation
import Network
import SwiftUI
import Observation
import Security
import RemoteCore
import UIKit

/// O estado da app: as TVs, a ligação à escolhida e o emparelhamento.
@MainActor
@Observable
final class RemoteModel {
    enum Status: Equatable {
        case noTV
        case connecting
        case connected
        /// A TV não aceita este iPhone: emparelhar (outra vez).
        case notPaired
        case unreachable(String)
    }

    private(set) var tvs: [SavedTV] = []
    private(set) var current: SavedTV?
    /// A conta GOAT (opcional): TVs partilhadas entre os telemóveis e o comando fora de casa.
    /// A sessão da TV escolhida: tudo o que é dela (ver TVSession).
    private var session = TVSession(tvID: nil, status: .noTV, recents: [], hasChannels: false)

    private(set) var status: Status {
        get { session.status }
        set {
            if newValue != session.status { DebugLog.add("Status: \(newValue)" + (current.map { " (\($0.name), \($0.kind))" } ?? "")) }
            session.status = newValue
        }
    }
    private(set) var state: TVState {
        get { session.state }
        set { session.state = newValue }
    }
    /// As apps que se viu abertas nesta TV (as mais recentes primeiro), para as abrir com um toque.
    private(set) var recentApps: [String] {
        get { session.recentApps }
        set { session.recentApps = newValue }
    }
    /// As apps instaladas na TV, se ela tiver o GoatLauncher (que as dá na rede de casa); vazio sem ele.
    private(set) var installedApps: [TVApp] {
        get { session.installedApps }
        set { session.installedApps = newValue }
    }

    /// A TV tem o GoatTV com os canais para o telemóvel (já respondeu a /channels): mostra-se o botão Canais.
    private(set) var hasChannels: Bool {
        get { session.hasChannels }
        set { session.hasChannels = newValue }
    }
    /// A lista de canais do GoatTV (nil enquanto não veio, ou com o GoatTV fechado).
    private(set) var channels: ChannelList? {
        get { session.channels }
        set { session.channels = newValue }
    }
    private(set) var channelsStatus: ChannelsStatus {
        get { session.channelsStatus }
        set { session.channelsStatus = newValue }
    }
    /// A abrir o GoatTV na TV, à espera de que dê os canais.
    private(set) var openingGoatTV: Bool {
        get { session.openingGoatTV }
        set { session.openingGoatTV = newValue }
    }
    /// Porque é que o último canal não mudou (nil: nada a dizer).
    private(set) var playProblem: String? {
        get { session.playProblem }
        set { session.playProblem = newValue }
    }
    /// O programa do canal que o GoatTV está a dar (nil sem guia, ou num GoatTV antigo, sem o /now).
    private(set) var nowInfo: NowInfo? {
        get { session.nowInfo }
        set { session.nowInfo = newValue }
    }
    /// O que dá agora e a seguir em cada canal (nil sem guia, ou num GoatTV antigo, sem o /guide).
    private(set) var guide: ChannelGuide? {
        get { session.guide }
        set { session.guide = newValue }
    }

    /// O emparelhamento em curso (a folha mostra-o).
    var pairing: PairingModel?
    /// A TV abriu uma caixa de texto: mostra-se o teclado.
    var showKeyboard = false
    /// Pede ao comando que feche as folhas abertas (as TVs, as apps, …): o emparelhamento abre por cima de tudo, e
    /// com outra folha aberta o iOS só o mostrava depois de a fechar, já com o código na TV cancelado.
    var closeSheets = 0
    /// Muda quando o volume da TV muda (o indicador aparece um bocado).
    private(set) var volumeChanged = 0

    // Opções (Mais → Opções).
    @ObservationIgnored private let options: Options
    var haptics: Bool {
        get { options.haptics }
        set { options.haptics = newValue }
    }
    /// An iPad has nothing to vibrate with.
    var canVibrate: Bool { !Device.isPad }
    /// Os botões de volume do iPhone mexem no volume da TV (com a app aberta).
    var volumeButtons: Bool {
        get { options.volumeButtons }
        set { options.volumeButtons = newValue }
    }
    /// Superfície de toque ou setas (D-pad).
    var layout: RemoteLayout {
        get { options.layout }
        set { options.layout = newValue }
    }
    /// Number keys (Mais → Opções): the Numbers layout, off by default.
    var numberKeys: Bool {
        get { options.numberKeys }
        set { options.numberKeys = newValue }
    }
    /// The Numbers layout is offered when switched on, and never for an Apple TV (it has no number keys).
    var numbersAvailable: Bool { numberKeys && numberKeysApply }
    /// Number keys only means something for an Android TV: the option is hidden while an Apple TV is chosen.
    var numberKeysApply: Bool { current?.kind != .apple }
    /// Key names (Mais → Opções): the names under the keys at the bottom of the remote, on by default.
    var keyNames: Bool {
        get { options.keyNames }
        set { options.keyNames = newValue }
    }
    /// Switch sides (Settings, on an iPad on its side): the arrows on the right, off by default.
    var switchSides: Bool {
        get { options.switchSides }
        set { options.switchSides = newValue }
    }
    /// Dark, white or following the iPhone (Mais → Opções → Tema).
    var theme: ThemeChoice {
        get { options.theme }
        set { options.theme = newValue }
    }
    /// The layout on screen: Numbers falls back to the arrows where it isn't offered (the choice stays saved).
    var shownLayout: RemoteLayout { layout == .numbers && !numbersAvailable ? .dpad : layout }

    private var link: TVControl? {
        get { session.link }
        set {
            // A ligação mudou: o teclado fecha-se e o que lá estava escrito não passa para a próxima.
            guard newValue !== session.link else { return }
            session.link = newValue
            showKeyboard = false
            state.textValue = ""
            state.textLabel = nil
            state.keyboardRequests = 0
        }
    }
    /// As teclas mantidas da TV escolhida: os controlos do ecrã chamam keyHold.end() quando saem.
    var keyHold: KeyHold { session.keyHold }
    /// Ícones das apps da Apple TV (da App Store, por bundle id).
    private var appleArtwork: [String: URL] {
        get { session.appleArtwork }
        set { session.appleArtwork = newValue }
    }
    @ObservationIgnored private let lightHaptics = UIImpactFeedbackGenerator(style: .light)
    @ObservationIgnored private let heavyHaptics = UIImpactFeedbackGenerator(style: .medium)

    init() {
        #if DEBUG
        // Testes de interface: começa sem TVs.
        if CommandLine.arguments.contains("-UITestReset"), let id = Bundle.main.bundleIdentifier {
            UserDefaults.standard.removePersistentDomain(forName: id)
        }
        #endif
        Strings.tablet = Device.isPad
        options = Options()
        tvs = TVStore.all
        current = TVStore.current
        session = TVSession(tvID: current?.id, status: .noTV, recents: Self.loadRecents(current?.id), hasChannels: Self.hasGoatTV(current?.id))
        watchNow()
        Self.forgetOldAccount()
        watchNetwork()
    }

    /// A conta GOAT saiu da app (a 0.3.0 tinha-a): apaga a sessão que lá ficou guardada.
    private static func forgetOldAccount() {
        let query: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: "cc.slokker.goatremote.account"]
        SecItemDelete(query as CFDictionary)
        for key in ["account.email", "account.refreshedAt", "account.synced", "account.forgetting"] {
            UserDefaults.standard.removeObject(forKey: key)
        }
    }

    // MARK: Ligação

    /// Liga à TV escolhida. Uma falha que não seja "não emparelhado" tenta mais uma vez daí a 1,5 s: a SHIELD, por
    /// exemplo, recusa a primeira ligação logo a seguir a emparelhar.
    func connect(retry: Bool = true, wake: Bool = false, quiet: Bool = false) {
        guard let tv = current else {
            status = .noTV
            return
        }
        if link != nil, status == .connected || status == .connecting { return }
        session.autoReconnect?.cancel()
        link?.close()
        DebugLog.add("Connecting to \(tv.name) (\(tv.kind), \(tv.host)\(tv.port.map { ":\($0)" } ?? ""))\(quiet ? " quietly" : "")")
        // Em silêncio (já se mostra que não chega à TV): o aviso fica até ligar mesmo.
        if !quiet { status = .connecting }
        let link = Self.makeLink(tv)
        // Só a ligação atual conta: uma antiga que ainda fale não mexe no estado da TV escolhida agora.
        link.onState = { [weak self, weak link] state in
            guard let self, let link, self.link === link else { return }
            self.update(state)
        }
        (link as? AppleTVLink)?.onApps = { [weak self] apps in self?.appleApps(apps, for: tv) }
        (link as? BrandLink)?.onApps = { [weak self] apps in
            guard let self, self.current?.id == tv.id else { return }
            self.installedApps = apps
        }
        link.onClose = { [weak self, weak link] in
            guard let self, let link, self.link === link else { return }
            self.link = nil
            // Fechou logo a seguir a um link market://: esta TV recusa-os (a SHIELD), não se mandam mais.
            if let sent = session.marketLinkSentAt {
                session.marketLinkSentAt = nil
                if AppLinks.refused(closedAfterMs: Int(Date().timeIntervalSince(sent) * 1000)) {
                    AppLinkMemory.setRefused(tv.id)
                    DebugLog.add("\(tv.name) closed the connection after an app link: no more app links to it")
                }
            }
            // Liga outra vez sem incomodar; se voltar a fechar logo a seguir, aí sim mostra-se o aviso.
            let since = Int(Date().timeIntervalSince(session.lastAutoReconnect) * 1000)
            if case .retry(let delay, let retry) = ConnectPolicy.next(.closed, notPairedRetries: session.notPairedRetries, retry: true,
                                                                      kind: tv.kind, sinceAutoReconnectMs: since) {
                session.lastAutoReconnect = Date()
                DebugLog.add("Reconnecting to \(tv.name)")
                self.status = .connecting
                self.retryLater(tv, delayMs: delay, retry: retry)
                return
            }
            self.status = .unreachable(Strings.theTvClosedTheConnection)
            self.keepTrying(tv)
        }
        self.link = link
        Task {
            do {
                try await link.connect()
                guard self.link === link else { return }
                session.notPairedRetries = 0
                self.status = .connected
                self.session.withoutNow = false
                self.session.withoutGuide = false
                self.update(link.state)
                self.refreshApps()
                self.refreshChannels()
            } catch let error where Self.isNotPaired(error) {
                DebugLog.add("Connect: not paired (\(error))")
                guard self.link === link else { return }
                self.link = nil
                // A TV às vezes recusa uma ligação de um iPhone que conhece: a SHIELD, logo a seguir a mudar de canal,
                // fecha a ligação e recusa as seguintes durante uns segundos. Só se pede para emparelhar se ainda
                // recusar passados uns 12 s (três tentativas).
                if case .retry(let delay, let again) = ConnectPolicy.next(.notPaired, notPairedRetries: session.notPairedRetries, retry: retry,
                                                                           kind: tv.kind, sinceAutoReconnectMs: 0) {
                    session.notPairedRetries += 1
                    DebugLog.add("Not paired: trying again (\(session.notPairedRetries))")
                    self.retryLater(tv, delayMs: delay, retry: again)
                    return
                }
                session.notPairedRetries = 0
                self.status = .notPaired
            } catch {
                DebugLog.add("Connect failed\(retry ? " (will retry)" : ""): \(error)")
                guard self.link === link else { return }
                // Só quando foi a pessoa a ligar (abrir a app): uma tentativa automática não acorda a TV que se desligou.
                if wake { self.wakeIfAsleep(tv) }
                self.link = nil
                link.close()
                switch ConnectPolicy.next(.failed, notPairedRetries: session.notPairedRetries, retry: retry, kind: tv.kind, sinceAutoReconnectMs: 0) {
                case .retry(let delay, let again): self.retryLater(tv, delayMs: delay, retry: again)
                case .give:
                    self.status = .unreachable(Self.describe(error))
                    self.keepTrying(tv)
                }
            }
        }
    }

    /// No autoReconnect: ir para segundo plano (disconnect) ou mudar de TV cancela esta tentativa.
    private func retryLater(_ tv: SavedTV, delayMs: Int, retry: Bool) {
        session.autoReconnect = Task {
            try? await Task.sleep(nanoseconds: UInt64(delayMs) * 1_000_000)
            guard !Task.isCancelled, self.link == nil, self.current?.id == tv.id else { return }
            var quiet = false
            if case .unreachable = self.status { quiet = true }
            self.connect(retry: retry, quiet: quiet)
        }
    }

    /// Sem chegar à TV: com a app aberta, tenta outra vez em silêncio a cada 10 s (o aviso fica até ligar).
    private func keepTrying(_ tv: SavedTV) {
        retryLater(tv, delayMs: ConnectPolicy.keepTryingMs, retry: false)
    }

    /// A app ficou à frente: liga (e, se a TV não responder, acorda-a pela rede).
    func appStarted() {
        inFront = true
        connect(wake: true)
    }

    /// A app foi para segundo plano: larga a TV até voltar (o iOS não deixa a ligação aberta).
    func appStopped() {
        inFront = false
        disconnect()
    }

    @ObservationIgnored private var inFront = false
    @ObservationIgnored private var pathMonitor: NWPathMonitor?
    @ObservationIgnored private var networkUp = true

    /// O Wi-Fi voltou (ou mudou): sem ligação, liga já, sem esperar pela próxima tentativa.
    private func watchNetwork() {
        let monitor = NWPathMonitor()
        monitor.pathUpdateHandler = { [weak self] path in
            let up = path.status == .satisfied
            Task { @MainActor in
                guard let self else { return }
                let back = up && !self.networkUp
                self.networkUp = up
                guard back, self.inFront, self.current != nil, self.link == nil, self.status != .notPaired else { return }
                DebugLog.add("Network available: reconnecting")
                var quiet = false
                if case .unreachable = self.status { quiet = true }
                self.connect(quiet: quiet)
            }
        }
        monitor.start(queue: DispatchQueue(label: "goatremote.path"))
        pathMonitor = monitor
    }

    func disconnect() {
        session.autoReconnect?.cancel()
        link?.close()
        link = nil
        if current != nil { status = .connecting }
    }

    func reconnect() {
        link?.close()
        link = nil
        connect()
    }


    private func update(_ new: TVState) {
        let old = state
        state = new
        if new.keyboardRequests > old.keyboardRequests { showKeyboard = true }
        // Ao ligar, a TV manda vários valores seguidos (na SHIELD, com HDMI-CEC, acaba em 0): isso não é mudar o volume.
        if old.volume == nil, new.volume != nil { session.volumeSettlesAt = Date().addingTimeInterval(Double(VolumeRoute.settleMs) / 1000) }
        if VolumeRoute.changed(old: (old.volume, old.muted), new: (new.volume, new.muted), unknown: volumeUnknown,
                               settled: Date() >= session.volumeSettlesAt) { volumeChanged += 1 }
        // O YouTube voltou depois de a TV perguntar que app usar: a pesquisa vazia ainda está a abrir.
        if youTubeTyping, new.currentApp != old.currentApp, YouTubeSearch.handles(new.currentApp), !YouTubeSearch.handles(old.currentApp) {
            typeReadyAt = Date().addingTimeInterval(YouTubeSearch.readySeconds)
        }
        // O GoatTV veio para a frente: o canal que está a dar pode ter mudado.
        if new.currentApp == GoatTVChannels.androidPackage, old.currentApp != new.currentApp, hasChannels { refreshChannels() }
        // Só muda (e só se escreve) se a app não for já a primeira: antes reescrevia a cada volume ou tecla (D3).
        if let recents = RecentApps.push(recentApps, new.currentApp) {
            recentApps = recents
            if let id = current?.id { UserDefaults.standard.set(recents, forKey: StoreKeys.perTV(StoreKeys.recents, id)) }
        }
    }

    private static func loadRecents(_ id: String?) -> [String] {
        guard let id else { return [] }
        let saved = UserDefaults.standard.stringArray(forKey: StoreKeys.perTV(StoreKeys.recents, id)) ?? []
        // O que não for um nome de pacote não volta a ler-se.
        let recents = RecentApps.sanitize(saved)
        if recents != saved { UserDefaults.standard.set(recents, forKey: StoreKeys.perTV(StoreKeys.recents, id)) }
        return recents
    }

    static func describe(_ error: Error) -> String {
        switch error {
        case RemoteLink.Failure.unreachable(let why): return why
        case Identity.Failure.keychain(let status): return "Keychain \(status)"
        case Identity.Failure.keyGeneration(let why): return why
        default: return error.localizedDescription
        }
    }

    /// A ligação certa para o tipo de TV.
    static func makeLink(_ tv: SavedTV) -> TVControl { makeTVLink(tv) }

    static func isNotPaired(_ error: Error) -> Bool {
        if case RemoteLink.Failure.notPaired = error { return true }
        if case AppleTVLink.Failure.notPaired = error { return true }
        return false
    }

    // MARK: Apps da TV (GoatLauncher; na Apple TV, a própria TV)

    /// A lista que a Apple TV dá (sem ícones): os ícones vêm da App Store, pelo bundle id.
    private func appleApps(_ apps: [String: String], for tv: SavedTV) {
        guard current?.id == tv.id else { return }
        installedApps = apps.map { TVApp(package: $0.key, label: $0.value.replacingOccurrences(of: "\u{00A0}", with: " "), banner: false, color: nil) }
            .sorted { $0.label.localizedCaseInsensitiveCompare($1.label) == .orderedAscending }
        for app in installedApps where appleArtwork[app.package] == nil && !app.package.hasPrefix("com.apple.") {
            Task {
                guard let artURL = await AppStoreArtwork.lookup(app.package) else { return }
                appleArtwork[app.package] = artURL
            }
        }
    }

    /// Abre uma app da lista (Android: pelo pacote; Apple TV: pelo bundle id).
    func launch(_ app: TVApp, haptic: Bool = true) {
        guard let tv = current, tv.kind == .android, Self.hasLauncher(tv.id) != false,
              LanHttp.url(tv.host, LauncherApps.port, "open/\(app.package)") != nil else {
            return open(current?.kind == .apple || current?.kind.isBrand == true ? app.package : app.link, haptic: haptic)
        }
        // Pelo GoatLauncher: a SHIELD recusa o link do comando e fecha a ligação. A dormir, a TV não deixa as apps usar
        // a rede (o launcher não responde): acorda-se primeiro. Um 409 é o launcher sem poder abrir apps a partir do
        // fundo: o Home põe-no à frente. Insiste-se um pouco antes de ir ao link.
        if haptic, haptics { lightHaptics.impactOccurred() }
        DebugLog.add("Open app via launcher: \(app.package)")
        if state.isOn == false, let remote = link, status == .connected {
            DebugLog.add("The TV is asleep: waking it first")
            remote.key(.wakeup)
        }
        let session = session
        session.launchTask?.cancel()
        session.launchTask = Task {
            let started = Date()
            var status = 0
            var pressedHome = false
            while true {
                status = await LauncherApi(host: tv.host).open(app.package) ?? 0
                if Task.isCancelled || current?.id != tv.id { return }
                let elapsed = Int(Date().timeIntervalSince(started) * 1000)
                guard LauncherApps.openRetries(status: status), elapsed + LauncherApps.openRetryMs < LauncherApps.openPatienceMs else { break }
                if LauncherApps.pressesHome(status: status), !pressedHome, let remote = link, self.status == .connected {
                    pressedHome = true
                    DebugLog.add("Launcher can't open apps from the background (HTTP \(status)): pressing Home first")
                    remote.key(.home)
                } else {
                    DebugLog.add("Launcher didn't open it yet (HTTP \(status)), trying again")
                }
                try? await Task.sleep(nanoseconds: UInt64(LauncherApps.openRetryMs) * 1_000_000)
                if Task.isCancelled { return }
            }
            if !LauncherApps.openFallsBack(status: status) { return }
            if AppLinkMemory.refuses(tv.id) {
                DebugLog.add("Launcher didn't open it (HTTP \(status)); this TV refuses the remote's app links")
                return
            }
            DebugLog.add("Launcher didn't open it (HTTP \(status)), using the remote's link")
            open(app.link, haptic: false)
        }
    }

    /// Pede a lista de apps ao GoatLauncher da TV (porta 6470). Sem ele, fica vazia e usam-se as apps vistas.
    func refreshApps() {
        // The Apple TV and the other brands give their own list (onApps), when connected.
        guard current?.kind == .android else { return }
        guard let tv = current, LanHttp.url(tv.host, LauncherApps.port, "apps") != nil else { return }
        Task {
            guard let apps = await LauncherApi(host: tv.host).apps() else { return }
            Self.setLauncher(tv.id, true)
            if case .json(let json) = await LauncherApi(host: tv.host).command("status") { MacMemory.set(tv.id, TVStatus(json).mac) }
            guard current?.id == tv.id else { return }
            installedApps = apps
        }
    }

    // MARK: GoatLauncher as the TV's companion (port 6470)

    /// Asks the launcher of the TV in use: status, continue, sleep_timer, family…
    func askTV(_ name: String, _ args: [String: String] = [:]) async -> TVReply {
        guard let tv = current else { return .failed("no_tv") }
        guard tv.kind == .android else { return .failed("no_launcher") }
        let reply = await LauncherApi(host: tv.host).command(name, args)
        if name == "status", case .json(let json) = reply { MacMemory.set(tv.id, TVStatus(json).mac) }
        return reply
    }

    /// True when the TV in use has GoatLauncher (or might: not known yet).
    var tvHasLauncher: Bool {
        guard let tv = current, tv.kind == .android else { return false }
        return Self.hasLauncher(tv.id) != false
    }

    @ObservationIgnored private var lastWake = Date.distantPast

    /// The TV didn't answer: if its address is known, wakes it over the network (at most once every 20 s).
    private func wakeIfAsleep(_ tv: SavedTV, force: Bool = false) {
        guard tv.kind == .android, force || Date().timeIntervalSince(lastWake) > 20 else { return }
        lastWake = Date()
        MacMemory.wake(tv.id, host: tv.host)
    }

    /// O banner (ou ícone) de uma app, dado pelo GoatLauncher (ou, na Apple TV, o da App Store).
    func iconURL(_ package: String) -> URL? {
        guard let tv = current else { return nil }
        if tv.kind == .apple { return appleArtwork[package] }
        if tv.kind.isBrand { return (link as? BrandLink)?.iconURL(package) }
        return LauncherApi(host: tv.host).iconURL(package)
    }

    // MARK: Canais do GoatTV (porta 6471)

    enum ChannelsStatus: Equatable {
        case unknown
        case ready
        /// Ligação recusada ou 503: o GoatTV não está aberto (ou ainda não carregou a lista).
        case closed
        case failed
    }

    /// O pedido da lista em curso, e de que TV: trocar de TV substitui-o em vez de esperar por ele.

    private static func hasGoatTV(_ tvID: String?) -> Bool {
        tvID.map { UserDefaults.standard.bool(forKey: StoreKeys.perTV(StoreKeys.goatTV, $0)) } ?? false
    }

    /// Pede a lista ao GoatTV da TV. Ao ligar e ao abrir a folha.
    func refreshChannels() {
        // GoatTV runs on Android TV and Apple TV only.
        guard let tv = current, !tv.kind.isBrand else { return }
        let session = session
        if session.channelsTask != nil { return }
        let id = UUID()
        let task = Task {
            await loadChannels(tv)
            if session.channelsTask?.id == id { session.channelsTask = nil }
        }
        session.channelsTask = (id, task)
    }

    /// Pede o guia ao GoatTV (o que dá agora e a seguir em cada canal), com a folha dos canais aberta: ao abrir e de
    /// minuto a minuto. Um GoatTV antigo (404) não se volta a perguntar até ligar outra vez; com outra falha fica o que havia.
    func refreshGuide() {
        guard let tv = current, channels != nil else { return }
        let session = session
        if session.withoutGuide || session.guideTask != nil { return }
        session.guideTask = Task {
            defer { session.guideTask = nil }
            guard let fetched = await GoatTvApi(host: tv.host).guide(), current?.id == tv.id else { return }
            if let value = fetched.value {
                guide = value
            } else if fetched.status == 404 {
                DebugLog.add("GoatTV on \(tv.name) has no /guide")
                session.withoutGuide = true
            } else if let error = fetched.error {
                DebugLog.add("Guide: \(error)")
            }
        }
    }

    /// true se veio a lista.
    @discardableResult
    private func loadChannels(_ tv: SavedTV) async -> Bool {
        guard let fetched = await GoatTvApi(host: tv.host).channels() else { return false }
        if let error = fetched.error { DebugLog.add("Channels: \(error)") }
        let list = fetched.value
        guard current?.id == tv.id else { return false }
        switch ChannelsOutcome.of(status: fetched.status, refused: fetched.refused, parsed: list != nil, hadList: channels != nil) {
        case .ready:
            if let list {
                if !hasChannels { DebugLog.add("GoatTV channels on \(tv.name): \(list.channels.count)") }
                channels = list
            }
            channelsStatus = .ready
            hasChannels = true
            UserDefaults.standard.set(true, forKey: StoreKeys.perTV(StoreKeys.goatTV, tv.id))
        case .closed:
            channels = nil
            channelsStatus = .closed
        case .keep:
            // Outra resposta (ou nenhuma): fica a lista que já havia.
            break
        case .failed:
            channelsStatus = .failed
        }
        return list != nil
    }

    /// Pergunta ao GoatTV o que está a dar (GET /now, pequeno). Se o canal mudou (pelo comando da TV, por exemplo), o
    /// cartão muda; um canal que a lista não tem pede a lista outra vez. Fechado (Apple TV em segundo plano), o cartão sai.
    private func pollNow(_ tv: SavedTV) async {
        guard !session.withoutNow, let fetched = await GoatTvApi(host: tv.host).now() else { return }
        let info = fetched.value
        let status = fetched.status
        let refused = fetched.refused
        guard current?.id == tv.id else { return }
        switch NowOutcome.of(status: status, refused: refused, parsed: info != nil) {
        case .update:
            nowInfo = info
            guard let info, let list = channels else { return }
            switch NowOutcome.list(nowCurrent: info.current, listCurrent: list.current, inList: list.channels.contains(where: { $0.key == info.current })) {
            case .same: break
            case .setCurrent: channels?.current = info.current
            case .refetch: refreshChannels()
            }
        case .noNow:
            DebugLog.add("GoatTV on \(tv.name) has no /now")
            session.withoutNow = true
        case .close:
            channels = nil
            channelsStatus = .closed
            nowInfo = nil
        case .nothing:
            break
        }
    }

    /// Com o GoatTV à frente e a lista dele, a cada 3 s: o canal pode mudar pelo comando da TV.
    private func watchNow() {
        Task { [weak self] in
            while true {
                try? await Task.sleep(nanoseconds: 3_000_000_000)
                guard let self else { return }
                guard let tv = current, status == .connected, channels != nil,
                      tv.kind == .apple || state.currentApp == GoatTVChannels.androidPackage else { continue }
                await pollNow(tv)
            }
        }
    }

    /// Como abrir o GoatTV nesta TV: na Android TV pelo GoatLauncher (só se se sabe que o tem); na Apple TV pela
    /// própria ligação, se ele estiver na lista de apps dela. nil: só se pode pedir para o abrirem na TV.
    var goatTVApp: TVApp? {
        guard let tv = current else { return nil }
        switch tv.kind {
        case .android:
            return Self.hasLauncher(tv.id) == true ? Self.androidGoatTV : nil
        case .apple:
            let apps = Dictionary(installedApps.map { ($0.package, $0.label) }, uniquingKeysWith: { a, _ in a })
            return GoatTVChannels.appleApp(apps).map { TVApp(package: $0, label: "GoatTV", banner: false, color: nil) }
        default:
            return nil
        }
    }

    private static let androidGoatTV = TVApp(package: GoatTVChannels.androidPackage, label: "GoatTV", banner: false, color: nil)

    /// O canal que o GoatTV está a dar, se ele estiver à frente (na Android TV pela app aberta; a Apple TV não diz qual
    /// é, por isso vale a última lista que veio).
    var nowPlaying: TVChannel? {
        guard let list = channels else { return nil }
        if current?.kind == .android, state.currentApp != GoatTVChannels.androidPackage { return nil }
        return list.channels.first { $0.key == list.current }
    }

    /// Canal seguinte ou anterior, no grupo do que está a dar (como o zapping na TV).
    func zap(_ delta: Int) {
        guard let list = channels else { return }
        // Um toque que ainda não chegou à TV conta como o canal que está a dar (ver Zap).
        guard let from = session.zapTarget ?? nowPlaying?.key else { return }
        if let next = Zap.next(list.channels, from: from, delta: delta) { play(next) }
    }

    var goatTVClosedLine: String { Strings.goattvHasToBeOpenOn }

    /// "Abrir o GoatTV" na folha dos canais: abre-o e espera (até 10 s) que dê a lista.
    func openGoatTV() {
        guard let tv = current, let app = goatTVApp else { return }
        DebugLog.add("Opening GoatTV for the channels")
        launch(app)
        openingGoatTV = true
        Task {
            defer { if current?.id == tv.id { openingGoatTV = false } }
            for _ in 0..<10 {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                guard current?.id == tv.id else { return }
                if await loadChannels(tv) { return }
            }
        }
    }

    func channelLogoURL(_ channel: TVChannel) -> URL? {
        guard let tv = current, channel.logo else { return nil }
        return GoatTvApi(host: tv.host).logoURL(channel.key)
    }

    /// Muda de canal no GoatTV. Se ele não estiver à frente (409, 503 ou ligação recusada), abre-se e tenta-se outra
    /// vez a cada segundo, até 10 s. Um toque novo cancela o anterior (para fazer zapping).
    func play(_ channel: TVChannel) {
        guard let tv = current else { return }
        if haptics { lightHaptics.impactOccurred() }
        playProblem = nil
        let number = channel.num.map { String($0) } ?? "-"
        DebugLog.add("Play channel \(number) via GoatTV")
        let s = session
        s.playTask?.cancel()
        s.playSeq += 1
        let seq = s.playSeq
        s.zapTarget = channel.key
        s.playTask = Task {
            defer { if s.playSeq == seq { s.zapTarget = nil } }
            var deadline: Date?
            while !Task.isCancelled {
                let (status, refused) = await Self.postPlay(tv, channel.key)
                guard !Task.isCancelled, current?.id == tv.id else { return }
                let app = goatTVApp ?? (tv.kind == .android ? Self.androidGoatTV : nil)
                let inFront = tv.kind == .android && state.currentApp == GoatTVChannels.androidPackage
                switch PlayStep.of(GoatTVChannels.playOutcome(status: status, refused: refused), waiting: deadline != nil,
                                   timedOut: deadline.map { Date() >= $0 } ?? false, inFront: inFront, canOpen: app != nil) {
                case .done:
                    channels?.current = channel.key
                    try? await Task.sleep(nanoseconds: UInt64(PlayStep.nowAfterMs) * 1_000_000)
                    await pollNow(tv)
                    return
                case .notFound:
                    playProblem = Strings.thisChannelIsntAvailableOnThe
                    refreshChannels()
                    return
                case .failed:
                    DebugLog.add("Play: GoatTV answered HTTP \(status)")
                    playProblem = Strings.goattvDidntAnswerTryAgain
                    return
                case .startWaiting:
                    // Já está à frente, só ainda não pode (a meio de mudar de canal): abri-lo outra vez não ajuda,
                    // e o link pelo comando faz a SHIELD fechar a ligação.
                    DebugLog.add("Play: GoatTV is in front but answered \(refused ? "refused" : "HTTP \(status)"), waiting")
                    deadline = Date().addingTimeInterval(Double(PlayStep.waitMs) / 1000)
                case .openAndWait:
                    guard let app else { return }
                    DebugLog.add("Play: GoatTV isn't in front (\(refused ? "refused" : "HTTP \(status)")), opening it")
                    launch(app, haptic: false)
                    deadline = Date().addingTimeInterval(Double(PlayStep.waitMs) / 1000)
                case .cannotOpen:
                    playProblem = goatTVClosedLine
                    return
                case .timedOut:
                    playProblem = Strings.goattvDidntSwitchChannelsCheckThe
                    return
                case .keepWaiting:
                    break
                }
                try? await Task.sleep(nanoseconds: UInt64(PlayStep.retryEveryMs) * 1_000_000)
            }
        }
    }

    /// POST /play/<key> no GoatTV da TV: o estado HTTP e se a ligação foi recusada.
    static func postPlay(_ tv: SavedTV, _ key: String) async -> (status: Int, refused: Bool) {
        await GoatTvApi(host: tv.host).play(key)
    }

    /// Fecha a sessão da TV que estava e começa a de `tv`: nada passa de uma TV para a outra.
    private func startSession(_ tv: SavedTV?, status: Status) {
        session.close()
        showKeyboard = false
        session = TVSession(tvID: tv?.id, status: status, recents: Self.loadRecents(tv?.id), hasChannels: Self.hasGoatTV(tv?.id))
    }

    // MARK: TVs

    func select(_ tv: SavedTV) {
        guard tv.id != current?.id else { return }
        current = tv
        TVStore.currentID = tv.id
        startSession(tv, status: status)
        connect()
    }

    func forget(_ tv: SavedTV) {
        if tv.kind == .apple { CompanionCredentials.delete(tv.id) }
        if tv.kind.isBrand { BrandTokens.delete(tv.id) }
        TVStore.remove(tv.id)
        for key in StoreKeys.perTVKeys(tv.id) { UserDefaults.standard.removeObject(forKey: key) }
        tvs = TVStore.all
        if current?.id == tv.id {
            current = TVStore.current
            startSession(current, status: current == nil ? .noTV : .connecting)
            connect()
        }
    }

    /// Emparelhar uma TV encontrada na rede.
    func startPairing(_ found: FoundTV) {
        startPairing(name: found.name, id: found.id, host: found.host, endpoint: found.host == nil ? found.endpoint : nil, kind: found.kind,
                     port: found.brandPort, closed: found.closed)
    }

    /// An address typed by hand: an Android TV if its pairing port answers (as before), else whichever other brand
    /// answers there; with nothing answering it goes on as an Android TV, which then says it can't reach it. The same
    /// as on Android.
    func pairAddress(_ ip: String) {
        Task {
            let android = await BrandScan.isOpen(ip, Int(Pairing.port), 1.5)
            var brand: FoundTV?
            if !android { brand = await BrandScan.probe(ip) }
            DebugLog.add("Address typed: \(brand.map { "\($0.kind)" } ?? (android ? "Android TV" : "nothing answered"))")
            if let brand {
                startPairing(name: brand.name, id: brand.id, host: ip, endpoint: nil, kind: brand.kind, port: brand.brandPort)
            } else {
                startPairing(name: ip, id: ip, host: ip, endpoint: nil)
            }
        }
    }

    /// Emparelhar uma TV encontrada na rede ou escrita à mão (IP).
    func startPairing(name: String, id: String, host: String?, endpoint: NWEndpoint?, kind: TVKind = .android, port: UInt16? = nil,
                      closed: Bool = false) {
        pairing?.cancel()
        pairing = nil
        let model = PairingModel(name: name, id: id, host: host, endpoint: endpoint, kind: kind, port: port, closed: closed,
                                 onPaired: { [weak self] tv in self?.paired(tv) },
                                 onDone: { [weak self] done in if self?.pairing === done { self?.pairing = nil } })
        // Sem TVs, o ecrã de juntar é o principal e não há folhas por cima.
        guard !tvs.isEmpty else {
            pairing = model
            return model.start()
        }
        closeSheets += 1
        Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: SheetHandoff.nanoseconds)
            self?.pairing = model
            model.start()
        }
    }

    /// Quando se viu cada TV guardada na procura (para não perguntar o endereço a cada mudança da lista).
    @ObservationIgnored private var relocated: [String: Date] = [:]

    /// A procura encontrou TVs guardadas: se alguma mudou de IP (ou de porta, na Apple TV), o endereço guardado muda,
    /// para voltar a ligar e para "Emparelhar esta TV outra vez" irem ao sítio certo. Conta o id com que se guardou
    /// (o nome com que se anuncia), o mesmo que marca "Emparelhada".
    func relocate(_ found: [FoundTV]) {
        for tv in found {
            guard tvs.contains(where: { $0.id == tv.id }),
                  Date().timeIntervalSince(relocated[tv.id] ?? .distantPast) > 60 else { continue }
            relocated[tv.id] = Date()
            Task {
                // The other brands were found at an address already; the others are resolved from Bonjour.
                var resolved: (host: String, port: UInt16)? = tv.host.map { ($0, 0) }
                if resolved == nil { resolved = await TVFinder.resolveHostPort(tv.endpoint) }
                guard let resolved,
                      let saved = TVStore.all.first(where: { $0.id == tv.id }),
                      let moved = SavedTV.moved(saved, host: resolved.host, port: resolved.port) else { return }
                DebugLog.add("\(saved.name) moved to \(moved.host)\(moved.port.map { ":\($0)" } ?? "")")
                TVStore.save(moved)
                tvs = TVStore.all
                guard current?.id == moved.id else { return }
                current = moved
                if case .unreachable = status { connect() }
            }
        }
    }

    /// Emparelhar outra vez a TV escolhida (a TV esqueceu este iPhone).
    func repairCurrent() {
        guard let tv = current else { return }
        startPairing(name: tv.name, id: tv.id, host: tv.host, endpoint: nil, kind: tv.kind, port: tv.port)
    }

    private func paired(_ tv: SavedTV) {
        TVStore.save(tv)
        TVStore.currentID = tv.id
        tvs = TVStore.all
        current = tv
        startSession(tv, status: .connecting)
        connect()
    }

    // MARK: Comando

    /// [haptic] false nas repetições de uma tecla mantida: vibrava a cada passo, mais do que a TV avançava.
    func press(_ key: Key, haptic: Bool = true) {
        if haptic, haptics { lightHaptics.impactOccurred() }
        guard let link, status == .connected else {
            // Power on a TV that doesn't answer: wake it over the network too (Wake-on-LAN, if its address is known).
            if key == .power, let tv = current { wakeIfAsleep(tv, force: true) }
            return reconnectIfNeeded()
        }
        switch VolumeRouter.route(current, key, .tap, volumeControl: state.volumeControl) {
        case .key: link.key(key)
        case .launcher: if let tv = current { volumeViaLauncher(tv, key) }
        case .explain: volumeChanged += 1
        case .nothing: break
        }
    }

    /// Se a TV tem o GoatLauncher (fica guardado por TV: nil enquanto não se sabe). Com ele, ou sem se saber, o
    /// volume nunca vai como tecla: as teclas de volume do protocolo rebentam o Android 11 da SHIELD quando o
    /// GoatLauncher vê as teclas (botões a abrir apps). Só se manda tecla quando se tem a certeza de que não há
    /// launcher: 404, ou ligação recusada na porta dele, numa TV onde nunca se viu nenhum. Onde já se viu, isso é só não
    /// ter respondido; esquecer a TV limpa o que se sabe, se o launcher saiu mesmo de lá. A regra está em VolumeRoute e
    /// no VolumeRouter, por onde passa todo o volume.
    static func hasLauncher(_ tvID: String) -> Bool? { LauncherMemory.known(tvID) }

    static func setLauncher(_ tvID: String, _ value: Bool) { LauncherMemory.set(tvID, value) }

    /// Com HDMI-CEC, o volume está na TV e a box não sabe o valor: o que reporta não diz nada. Descobre-se ao
    /// carregar: o launcher mudou o volume e o valor não mexeu. Fica guardado por TV.
    private var volumeUnknown: Bool {
        current.map { UserDefaults.standard.bool(forKey: StoreKeys.perTV(StoreKeys.volumeUnknown, $0.id)) } ?? false
    }

    /// The TV tells its volume and the number means something, so an iPad can show it all the time. While an Android TV
    /// is still connecting its place is kept, so that the keys don't move when it answers.
    var showsVolume: Bool {
        state.volumeControl && volumePressed == nil && !volumeUnknown &&
            (state.volume != nil || (status == .connecting && current?.kind == .android))
    }

    /// A última tecla, para o indicador numa TV sem valor de volume (nil: mostra-se a barra).
    private(set) var volumePressed: Key? {
        get { session.volumePressed }
        set { session.volumePressed = newValue }
    }

    /// Mostrado no indicador de volume quando o launcher não respondeu (nil: nada a dizer).
    private(set) var volumeProblem: VolumeProblem? {
        get { session.volumeProblem }
        set { session.volumeProblem = newValue }
    }

    /// O volume pelo GoatLauncher (POST /volume/…) em vez de tecla. A tecla só vai se ele disser que não há launcher.
    private func volumeViaLauncher(_ tv: SavedTV, _ key: Key) {
        let before = (volume: state.volume, muted: state.muted)
        Task {
            guard let sent = await VolumeRouter.viaLauncher(tv, key) else { return }
            switch sent.outcome {
            case .done:
                volumeProblem = nil
                try? await Task.sleep(for: .milliseconds(VolumeRoute.learnAfterMs))
                guard current?.id == tv.id else { return }
                let still = VolumeRoute.learnUnknown(before: before, after: (state.volume, state.muted))
                // A TV whose number is known to move stays known at 0 and at the top, where a press moves nothing.
                let saved = StoreKeys.perTV(StoreKeys.volumeUnknown, tv.id)
                let moves = UserDefaults.standard.object(forKey: saved) as? Bool == false
                let unknown = still && !(moves && VolumeRoute.atEnd(key, volume: before.volume, max: state.maxVolume))
                UserDefaults.standard.set(unknown, forKey: saved)
                volumePressed = unknown ? key : nil
                if still { volumeChanged += 1 }
            case .noLauncher:
                if current?.id == tv.id { link?.key(key) }
            case .didntAnswer:
                guard current?.id == tv.id else { return }
                volumeProblem = VolumeProblem.of(status: sent.status, refused: sent.refused)
                volumeChanged += 1
            }
        }
    }

    /// Carregar e manter: início e fim. Pelo GoatLauncher não há "manter": cada toque é um passo.
    func hold(_ key: Key, down: Bool) {
        if down { repeatStarted() }
        guard let link, status == .connected else { return reconnectIfNeeded() }
        switch VolumeRouter.route(current, key, down ? .holdDown : .holdUp, volumeControl: state.volumeControl) {
        case .key: link.key(key, down ? .startLong : .endLong)
        case .launcher: if let tv = current { volumeViaLauncher(tv, key) }
        case .explain: volumeChanged += 1
        case .nothing: break
        }
    }

    /// A folha do teclado abriu.
    /// A folha do teclado abriu. No YouTube abre-se primeiro a pesquisa vazia (o link limpa a caixa e mostra o teclado
    /// do YouTube): a app não diz o que a caixa tem, mas assim sabe-se que está vazia e o que se escreve fica igual ao
    /// do iPhone. As letras esperam até a página estar pronta, e até se escolher a app se a TV perguntar qual usar.
    func startTyping(youtube: Bool) {
        link?.startTyping()
        typeTask?.cancel()
        youTubeTyping = youtube
        if youtube {
            open(YouTubeSearch.link(""), haptic: false)
            typeReadyAt = Date().addingTimeInterval(YouTubeSearch.readySeconds)
        }
    }

    @ObservationIgnored private var youTubeTyping = false
    @ObservationIgnored private var typeReadyAt = Date.distantPast
    @ObservationIgnored private var typeTask: Task<Void, Never>?

    private var typingReady: Bool {
        !youTubeTyping || (Date() >= typeReadyAt && YouTubeSearch.handles(state.currentApp))
    }

    /// Pesquisar no YouTube pelo iPhone: a app não diz o que a caixa tem e o OK carrega na tecla do ecrã que tiver o
    /// foco. A caixa é limpa ao abrir (startTyping) e o Enviar abre a pesquisa por link com o texto do iPhone.
    /// (Numa TV com outra app de links, ex. o Downloader, a TV pergunta qual usar: escolher a do YouTube e "Sempre".)
    var searchesYouTube: Bool {
        current?.kind == .android && !state.textShared && YouTubeSearch.handles(state.currentApp)
    }

    func searchYouTube(_ text: String) {
        open(YouTubeSearch.link(text))
    }

    func type(_ text: String) {
        typeTask?.cancel()
        guard typingReady else {
            // A pesquisa vazia ainda está a abrir (ou a TV pergunta que app usar): vai o texto todo quando estiver pronta.
            typeTask = Task { [weak self] in
                let giveUp = Date().addingTimeInterval(60)
                while let self, !self.typingReady, Date() < giveUp {
                    try? await Task.sleep(nanoseconds: 100_000_000)
                    if Task.isCancelled { return }
                }
                guard let self, self.typingReady else { return }
                self.sendText(text)
            }
            return
        }
        sendText(text)
    }

    private func sendText(_ text: String) {
        guard let link, status == .connected else { return }
        link.text(text)
    }

    func open(_ link: String, haptic: Bool = true) {
        if haptic, haptics { lightHaptics.impactOccurred() }
        guard let remote = self.link, status == .connected else { return reconnectIfNeeded() }
        if AppLinks.isMarket(link), let tv = current {
            // A TV fecharia a ligação: não se manda.
            if AppLinkMemory.refuses(tv.id) { return DebugLog.add("Not opening \(link): this TV refuses app links") }
            session.marketLinkSentAt = Date()
        }
        DebugLog.add("Open app: \(link)")
        remote.openApp(link)
    }

    /// Começou a manter uma tecla (o OK longo, ou uma seta a repetir): uma vibração forte, só esta.
    func repeatStarted() {
        if haptics { heavyHaptics.impactOccurred() }
    }

    /// Uma tecla sem ligação: liga já (sem esperar pela próxima tentativa), se não houver uma a meio.
    private func reconnectIfNeeded() {
        guard link == nil, current != nil, status != .notPaired else { return }
        connect()
    }
}

extension TVApp {
    var tint: Color {
        guard let color, color.hasPrefix("#"), let value = UInt32(color.dropFirst(), radix: 16) else { return Theme.surfaceHigh }
        return Color(hex: value)
    }
}
