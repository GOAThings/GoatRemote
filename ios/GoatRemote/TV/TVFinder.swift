import Foundation
import Network
import RemoteCore

/// Uma TV que se anuncia na rede: Android TV (_androidtvremote2._tcp) ou Apple TV (_companion-link._tcp).
struct FoundTV: Identifiable, Hashable {
    var name: String
    var endpoint: NWEndpoint
    var kind: TVKind
    /// O modelo, quando a TV o diz (Apple TV: "AppleTV11,1").
    var model: String?
    /// Other brands: the address the scan found it at, and the id the TV gives (serial, uuid), see BrandScan.
    var host: String?
    var brandID: String?
    /// Other brands: the port it answered on, when it can be another than the brand's usual one (VIZIO's older 9000).
    var brandPort: UInt16?
    /// Apple TV: its settings let no new devices in, so it would show no PIN (see CompanionFlags).
    var closed = false

    /// O mesmo id com que fica guardada depois de emparelhada.
    var id: String {
        if kind.isBrand { return "\(kind.rawValue):\(brandID ?? host ?? name)" }
        return kind == .apple ? "apple:" + name : name
    }
}

extension FoundTV {
    /// A TV of another brand, found by the scan at [host].
    init(name: String, kind: TVKind, host: String, model: String? = nil, brandID: String? = nil, port: Int? = nil) {
        self.init(name: name, endpoint: .hostPort(host: NWEndpoint.Host(host), port: 0), kind: kind, model: model,
                  host: host, brandID: brandID, brandPort: port.flatMap { UInt16(exactly: $0) })
    }
}

/// Procura TVs na rede de casa enquanto está ligado.
@MainActor
final class TVFinder: ObservableObject {
    @Published private(set) var found: [FoundTV] = []
    /// A procura não arranca (sem a autorização da rede local, ou sem rede): em vez de "à procura…" para sempre,
    /// mostra-se como resolver.
    @Published private(set) var blocked = false
    /// The iPhone isn't on Wi-Fi: there is nowhere to look. The search goes on by itself once it is.
    @Published private(set) var offline = false
    private var browsers: [NWBrowser] = []
    private var android: [FoundTV] = []
    private var apple: [FoundTV] = []
    private var brands: [FoundTV] = []
    private var scan: Task<Void, Never>?

    func start() {
        guard browsers.isEmpty else { return }
        if scan == nil {
            scan = Task { [weak self] in
                await BrandScan.scan { up in
                    await MainActor.run {
                        guard let self else { return }
                        self.offline = !up
                    }
                } onFound: { tv in
                    await MainActor.run {
                        guard let self else { return }
                        self.brands.removeAll { $0.id == tv.id }
                        self.brands.append(tv)
                        self.merge()
                    }
                }
            }
        }
        let params = NWParameters()
        params.includePeerToPeer = false
        let androidBrowser = NWBrowser(for: .bonjour(type: RemoteCore.Discovery.serviceType, domain: nil), using: params)
        androidBrowser.browseResultsChangedHandler = { [weak self] results, _ in
            let tvs = results.compactMap { result -> FoundTV? in
                guard case .service(let name, _, _, _) = result.endpoint else { return nil }
                return FoundTV(name: name, endpoint: result.endpoint, kind: .android)
            }
            DebugLog.add("Found Android TVs: \(tvs.map(\.name))")
            Task { @MainActor in self?.android = tvs; self?.merge() }
        }
        // O _companion-link também é anunciado por iPhones, iPads, Macs e HomePods: só as Apple TV (rpMd).
        let appleBrowser = NWBrowser(for: .bonjourWithTXTRecord(type: Self.appleService, domain: nil), using: params)
        appleBrowser.browseResultsChangedHandler = { [weak self] results, _ in
            let tvs = results.compactMap { result -> FoundTV? in
                guard case .service(let name, _, _, _) = result.endpoint,
                      case .bonjour(let txt) = result.metadata,
                      let model = txt.dictionary["rpMd"], model.hasPrefix("AppleTV") else { return nil }
                return FoundTV(name: name, endpoint: result.endpoint, kind: .apple, model: model, closed: CompanionFlags.closed(txt.dictionary["rpFl"]))
            }
            // Os outros aparelhos Apple só pelo modelo, para ver se a Apple TV aparece com outro rpMd.
            let others = results.compactMap { result -> String? in
                let model = result.metadata.txtDictionary?["rpMd"] ?? "?"
                return model.hasPrefix("AppleTV") ? nil : model
            }
            // With what each says about pairing (rpFl) and its system's version (rpVr), to understand a PIN that doesn't show up.
            let details = results.compactMap { result -> String? in
                guard case .service(let name, _, _, _) = result.endpoint, let txt = result.metadata.txtDictionary,
                      let model = txt["rpMd"], model.hasPrefix("AppleTV") else { return nil }
                return "\(name) (\(model), rpFl \(txt["rpFl"] ?? "-"), rpVr \(txt["rpVr"] ?? "-"))"
            }
            DebugLog.add("Found Apple TVs: \(details)" + (others.isEmpty ? "" : ", ignored \(others)"))
            Task { @MainActor in self?.apple = tvs; self?.merge() }
        }
        for browser in [androidBrowser, appleBrowser] {
            // Sem a autorização da rede local, o browser fica em "waiting" e nunca encontra nada.
            let what = "\(browser.descriptor)"
            browser.stateUpdateHandler = { [weak self] state in
                DebugLog.add("Browser \(what): \(state)")
                let blocked: Bool?
                switch state {
                case .waiting, .failed: blocked = true
                case .ready: blocked = false
                default: blocked = nil
                }
                if let blocked { Task { @MainActor in self?.blocked = blocked } }
                // Um browser que falhou não volta: o iOS mata-o (DefunctConnection) quando a app sai para as Definições
                // dar a autorização da rede local, e a lista ficava vazia até se fechar a app. Começa-se outro.
                if case .failed = state { Task { @MainActor in self?.restartSoon() } }
            }
            browser.start(queue: .main)
        }
        browsers = [androidBrowser, appleBrowser]
    }

    private func merge() {
        found = (android + apple + brands).sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    private var restarting = false

    private func restartSoon() {
        guard !restarting, !browsers.isEmpty else { return }
        restarting = true
        Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 2_000_000_000)
            guard let self else { return }
            restarting = false
            // Entretanto a procura pode ter parado (o ecrã fechou): aí não se recomeça.
            guard !browsers.isEmpty else { return }
            DebugLog.add("Restarting the TV search")
            stop()
            start()
        }
    }

    func stop() {
        browsers.forEach { $0.cancel() }
        browsers = []
        scan?.cancel()
        scan = nil
    }

    static let appleService = "_companion-link._tcp"

    /// O IP de uma TV anunciada (liga-se ao serviço e vê para onde foi; IPv4 de preferência).
    nonisolated static func resolve(_ endpoint: NWEndpoint) async -> String? {
        await resolveHostPort(endpoint)?.host
    }

    /// O IP e a porta (a Apple TV não tem porta fixa).
    nonisolated static func resolveHostPort(_ endpoint: NWEndpoint) async -> (host: String, port: UInt16)? {
        let params = NWParameters.tcp
        if let ip = params.defaultProtocolStack.internetProtocol as? NWProtocolIP.Options { ip.version = .v4 }
        let connection = NWConnection(to: endpoint, using: params)
        let hostPort: (host: String, port: UInt16)? = await withCheckedContinuation { cont in
            var done = false
            func finish(_ value: (host: String, port: UInt16)?) {
                guard !done else { return }
                done = true
                connection.cancel()
                cont.resume(returning: value)
            }
            connection.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    if case .hostPort(let host, let port)? = connection.currentPath?.remoteEndpoint {
                        var text = "\(host)"
                        if let percent = text.firstIndex(of: "%") { text = String(text[..<percent]) }
                        finish((text, port.rawValue))
                    } else {
                        finish(nil)
                    }
                case .failed, .cancelled:
                    finish(nil)
                default:
                    break
                }
            }
            connection.start(queue: .global())
            DispatchQueue.global().asyncAfter(deadline: .now() + 6) { connection.cancel() }
        }
        return hostPort
    }
}

private extension NWBrowser.Result.Metadata {
    var txtDictionary: [String: String]? {
        if case .bonjour(let txt) = self { return txt.dictionary }
        return nil
    }
}
