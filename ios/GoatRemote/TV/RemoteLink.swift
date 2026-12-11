import Foundation
import RemoteCore

extension TVKind {
    var symbol: String { self == .apple ? "appletv.fill" : "tv" }
}

/// O comando ligado a uma TV (porta 6466): negocia, responde aos pings e conta o estado da TV.
final class RemoteLink: @unchecked Sendable {
    enum Failure: Error {
        /// A TV recusou este iPhone: é preciso emparelhar (outra vez).
        case notPaired
        case unreachable(String)
    }

    let tv: SavedTV
    /// Mudanças de estado e o fim da ligação (na fila principal).
    var onState: (@MainActor (TVState) -> Void)?
    var onClose: (@MainActor () -> Void)?

    private var connection: TVConnection?
    private var proto: RemoteProtocol
    private let lock = NSLock()
    private var loop: Task<Void, Never>?
    private var watchdog: Task<Void, Never>?
    /// A última vez que a TV disse alguma coisa (manda um ping a cada 5 s).
    private var heardAt = Date()
    /// Depois de close() esta ligação não faz mais nada, mesmo que ainda estivesse a abrir.
    private var closed = false

    init(tv: SavedTV) {
        self.tv = tv
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1"
        proto = RemoteProtocol(model: "iPhone", appVersion: version)
    }

    var state: TVState {
        lock.lock()
        defer { lock.unlock() }
        return proto.state
    }

    /// Liga e espera que a TV aceite teclas.
    func connect() async throws {
        let identity = try Identity.load(for: tv.identity)
        let connection = TVConnection(host: tv.host, port: RemoteProtocol.port, identity: identity.identity)
        do {
            try await connection.open()
        } catch TVConnection.Failure.closed {
            DebugLog.add("Android TV: TLS closed by the TV (not paired?)")
            throw Failure.notPaired
        } catch TVConnection.Failure.unreachable(let why) {
            throw Failure.unreachable(why)
        }
        // Tem de ser a TV emparelhada, antes de ler ou mandar o que quer que seja.
        let seen = connection.serverCertificate.map(Certificate.fingerprint)
        let pinned = TVStore.certificate(of: tv.id)
        guard Certificate.matches(pinned: pinned, seen: seen) else {
            DebugLog.add("Android TV: not the certificate saved for this TV")
            connection.close()
            throw Failure.notPaired
        }
        guard attach(connection) else {
            connection.close()
            throw Failure.unreachable("closed")
        }
        // Até a TV mandar set_active (com um limite: se fechar antes, não estamos emparelhados).
        let ready: Bool = await withTaskGroup(of: Bool.self) { group in
            group.addTask { [self] in
                do {
                    while !isReady, !isClosed { try await handle(try await connection.receive()) }
                    return !isClosed
                } catch {
                    return false
                }
            }
            group.addTask {
                try? await Task.sleep(nanoseconds: 6_000_000_000)
                return false
            }
            let first = await group.next() ?? false
            group.cancelAll()
            // A leitura à espera só acaba com a ligação fechada, e o grupo espera por ela.
            if !first { connection.close() }
            return first
        }
        guard ready else {
            DebugLog.add("Android TV: no set_active from the TV (not paired?)")
            connection.close()
            throw Failure.notPaired
        }
        if pinned == nil, let seen { TVStore.pinCertificate(tv.id, seen) }
        // A TV manda um ping a cada 5 s: sem nada em 15 s, a ligação caiu (o Wi-Fi foi-se sem a fechar). Fecha-se, e a
        // leitura acaba e avisa (onClose), como no Android (o tempo limite de 15 s da leitura).
        watchdog = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 5_000_000_000)
                guard let self, !Task.isCancelled, !self.isClosed else { return }
                if self.silentFor > 15 {
                    DebugLog.add("Android TV: nothing from the TV for 15 s, reconnecting")
                    connection.close()
                    return
                }
            }
        }
        loop = Task { [weak self] in
            while let self, !Task.isCancelled {
                do {
                    try await self.handle(try await connection.receive())
                } catch {
                    if !Task.isCancelled { DebugLog.add("Android TV: connection ended: \(error)") }
                    break
                }
            }
            connection.close()
            if !Task.isCancelled, let onClose = self?.onClose { await onClose() }
        }
    }

    private var isReady: Bool {
        lock.lock()
        defer { lock.unlock() }
        return proto.ready
    }

    private var silentFor: TimeInterval {
        lock.lock()
        defer { lock.unlock() }
        return Date().timeIntervalSince(heardAt)
    }

    private var isClosed: Bool {
        lock.lock()
        defer { lock.unlock() }
        return closed
    }

    /// Fica com a ligação aberta; false se close() já foi chamado.
    private func attach(_ connection: TVConnection) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        if closed { return false }
        self.connection = connection
        return true
    }

    private func handle(_ frame: [UInt8]) async throws {
        guard !isClosed else { return }
        lock.lock()
        heardAt = Date()
        lock.unlock()
        if let refused = RemoteProtocol.reportedError(frame) { DebugLog.add("Android TV: the TV reported an error about \(refused)") }
        lock.lock()
        let before = proto.state
        let replies: [Data]
        do {
            replies = try proto.handle(frame)
        } catch {
            lock.unlock()
            // Uma mensagem que não se percebe não é razão para largar a TV.
            DebugLog.add("Android TV: unreadable message: \(error)")
            return
        }
        let after = proto.state
        lock.unlock()
        for reply in replies { try await connection?.send(reply) }
        if after != before, !isClosed, let onState { await onState(after) }
    }

    private func send(_ build: (RemoteProtocol) -> Data) {
        lock.lock()
        let data = build(proto)
        lock.unlock()
        sendNow(data)
    }

    /// Manda; se não der, a ligação morreu (o Wi-Fi caiu, a TV foi-se): fecha-se já, e a leitura acaba e avisa
    /// (onClose), em vez de esperar até 15 s pelo fim do ping.
    private func sendNow(_ data: Data) {
        Task { [weak self] in
            guard let self, let connection = self.connection else { return }
            do {
                try await connection.send(data)
            } catch {
                guard !self.isClosed else { return }
                DebugLog.add("Android TV: couldn't send (\(error)), reconnecting")
                connection.close()
            }
        }
    }

    func key(_ key: Key, _ direction: KeyDirection = .short) { send { $0.key(key, direction) } }

    func text(_ text: String) {
        // Os Apagar e o texto vão juntos, para chegarem por ordem.
        lock.lock()
        let data = proto.text(text)
        lock.unlock()
        guard !data.isEmpty else { return }
        sendNow(data)
    }

    func openApp(_ link: String) { send { $0.appLink(link) } }

    func close() {
        lock.lock()
        closed = true
        let connection = self.connection
        self.connection = nil
        lock.unlock()
        loop?.cancel()
        watchdog?.cancel()
        connection?.close()
    }

    /// Para os Atalhos e a Siri: uma tecla, e o volume pelo mesmo caminho que no comando (VolumeRouter).
    @MainActor
    static func press(_ key: Key) async throws {
        if let tv = TVStore.current, VolumeRouter.route(tv, key, .tap, volumeControl: true) == .launcher,
           let sent = await VolumeRouter.viaLauncher(tv, key) {
            switch sent.outcome {
            case .done:
                return
            case .noLauncher:
                break
            case .didntAnswer:
                throw Failure.unreachable(Strings.theTvsLauncherDidntAnswer)
            }
        }
        try await once { $0.key(key) }
    }

    /// Para os Atalhos: liga, manda e desliga.
    @MainActor
    static func once(_ action: (TVControl) -> Void) async throws {
        guard let tv = TVStore.current else { throw Failure.unreachable(Strings.noTvPairedYetOpenGoatremote) }
        let link = makeTVLink(tv)
        try await link.connect()
        action(link)
        try? await Task.sleep(nanoseconds: 400_000_000)
        link.close()
    }
}

/// A ligação certa para o tipo de TV.
func makeTVLink(_ tv: SavedTV) -> TVControl {
    tv.kind == .apple ? AppleTVLink(tv: tv) : RemoteLink(tv: tv)
}
