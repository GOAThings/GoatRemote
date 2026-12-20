import Foundation
import RemoteCore

/// What every other-brand link shares (the same as Android's BrandLink): the state, the end of the connection, and one
/// queue for what is sent, so keys reach the TV in the order they were pressed.
class BrandLink: TVControl, @unchecked Sendable {
    var onState: (@MainActor (TVState) -> Void)?
    var onClose: (@MainActor () -> Void)?
    /// The TV's apps, when it can list them (Roku, LG, Samsung).
    var onApps: (@MainActor ([TVApp]) -> Void)?

    private let lock = NSLock()
    private var current = TVState()
    private var isClosed = false
    private var ended = false
    private let outbox: AsyncStream<@Sendable () async -> Void>.Continuation
    private var sender: Task<Void, Never>?
    let name: String

    init(name: String) {
        self.name = name
        var continuation: AsyncStream<@Sendable () async -> Void>.Continuation?
        let stream = AsyncStream<@Sendable () async -> Void> { continuation = $0 }
        outbox = continuation!
        sender = Task {
            for await job in stream { await job() }
        }
    }

    var state: TVState {
        lock.lock()
        defer { lock.unlock() }
        return current
    }

    var closed: Bool {
        lock.lock()
        defer { lock.unlock() }
        return isClosed
    }

    /// Changes the state and tells the remote, when it really changed.
    func setState(_ change: (inout TVState) -> Void) {
        lock.lock()
        var next = current
        change(&next)
        let changed = next != current
        current = next
        lock.unlock()
        if changed, let onState { Task { @MainActor in onState(next) } }
    }

    /// Runs [job] after everything queued before it.
    func queue(_ job: @escaping @Sendable () async -> Void) {
        guard !closed else { return }
        outbox.yield(job)
    }

    /// The connection dropped (once, and never after close()).
    func dropped(_ why: String) {
        lock.lock()
        if ended || isClosed {
            lock.unlock()
            return
        }
        ended = true
        lock.unlock()
        DebugLog.add("\(name): connection ended (\(why))")
        if let onClose { Task { @MainActor in onClose() } }
    }

    func apps(_ apps: [TVApp]) {
        guard !apps.isEmpty, let onApps else { return }
        Task { @MainActor in onApps(apps) }
    }

    /// The picture of an app, when the TV serves one.
    func iconURL(_ id: String) -> URL? { nil }

    func connect() async throws {}
    func key(_ key: Key, _ direction: KeyDirection) {}
    func text(_ text: String) {}
    func startTyping() {}
    func openApp(_ id: String) {}

    func close() {
        lock.lock()
        isClosed = true
        lock.unlock()
        outbox.finish()
        sender?.cancel()
        closeConnection()
    }

    func closeConnection() {}
}

/// HTTP on the home network for the brands that use it, with a body and headers when they need them.
enum BrandHTTP {
    struct Reply: Sendable {
        var status = 0
        var body: String?
        /// The answer's headers, names in lower case.
        var headers: [String: String] = [:]

        /// The body as a JSON object.
        var json: [String: Any]? { body.flatMap { try? JSONSerialization.jsonObject(with: Data($0.utf8)) as? [String: Any] } }
    }

    /// Never throws; status 0 when there was no answer.
    static func call(_ url: URL?, method: String = "GET", body: String? = nil, headers: [String: String] = [:],
                     timeout: TimeInterval = 3, insecure: Bool = false, limit: Int = 256 * 1024) async -> Reply {
        guard let url else { return Reply() }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.timeoutInterval = timeout
        for (k, v) in headers { request.setValue(v, forHTTPHeaderField: k) }
        if let body { request.httpBody = Data(body.utf8) }
        do {
            let (data, response) = try await (insecure ? TrustAnyTLS.session : plain).data(for: request)
            let http = response as? HTTPURLResponse
            var headers: [String: String] = [:]
            for (k, v) in http?.allHeaderFields ?? [:] { headers[String(describing: k).lowercased()] = String(describing: v) }
            return Reply(status: http?.statusCode ?? 0, body: String(decoding: data.prefix(limit), as: UTF8.self), headers: headers)
        } catch {
            return Reply()
        }
    }

    static func url(_ host: String, _ port: Int, _ path: String, secure: Bool = false) -> URL? {
        let h = host.contains(":") && !host.hasPrefix("[") ? "[\(host)]" : host
        return URL(string: "\(secure ? "https" : "http")://\(h):\(port)/\(path)")
    }

    private static let plain: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.httpMaximumConnectionsPerHost = 4
        return URLSession(configuration: config)
    }()
}

/// The TVs' own self-signed certificates (Samsung, LG, Philips, VIZIO): there is no name a certificate could prove,
/// so every remote app for these TVs accepts the one the TV shows.
final class TrustAnyTLS: NSObject, URLSessionDelegate, @unchecked Sendable {
    static let shared = TrustAnyTLS()
    static let session = URLSession(configuration: .ephemeral, delegate: shared, delegateQueue: nil)

    func urlSession(_ session: URLSession, didReceive challenge: URLAuthenticationChallenge,
                    completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void) {
        if challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust, let trust = challenge.protectionSpace.serverTrust {
            completionHandler(.useCredential, URLCredential(trust: trust))
        } else {
            completionHandler(.performDefaultHandling, nil)
        }
    }
}

/// A WebSocket to a TV (Samsung, LG): text messages only. wss accepts the TV's own certificate (TrustAnyTLS).
final class BrandSocket: NSObject, URLSessionWebSocketDelegate, @unchecked Sendable {
    enum Failure: Error {
        case notOpened(String)
    }

    private var session: URLSession?
    private var task: URLSessionWebSocketTask?
    private let lock = NSLock()
    private var opening: CheckedContinuation<Void, Error>?

    /// Opens ws:// or wss:// [url]; throws when it doesn't open within [timeout].
    static func open(_ url: URL, timeout: TimeInterval = 5) async throws -> BrandSocket {
        let socket = BrandSocket()
        try await socket.start(url, timeout: timeout)
        return socket
    }

    private func start(_ url: URL, timeout: TimeInterval) async throws {
        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        self.session = session
        var request = URLRequest(url: url)
        request.timeoutInterval = timeout
        let task = session.webSocketTask(with: request)
        task.maximumMessageSize = 4 * 1024 * 1024
        self.task = task
        let timer = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(timeout * 1_000_000_000))
            self?.finishOpening(Failure.notOpened("no answer in \(Int(timeout)) s"))
        }
        defer { timer.cancel() }
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            lock.lock()
            opening = cont
            lock.unlock()
            task.resume()
        }
    }

    private func finishOpening(_ error: Error?) {
        lock.lock()
        let cont = opening
        opening = nil
        lock.unlock()
        guard let cont else { return }
        if let error {
            task?.cancel()
            cont.resume(throwing: error)
        } else {
            cont.resume()
        }
    }

    func send(_ text: String) async throws {
        guard let task else { throw Failure.notOpened("closed") }
        try await task.send(.string(text))
    }

    /// The next text message; nil when the TV closed.
    func receive() async -> String? {
        guard let task else { return nil }
        do {
            switch try await task.receive() {
            case .string(let text): return text
            case .data(let data): return String(decoding: data, as: UTF8.self)
            @unknown default: return nil
            }
        } catch {
            return nil
        }
    }

    func close() {
        task?.cancel(with: .normalClosure, reason: nil)
        session?.invalidateAndCancel()
        task = nil
    }

    func urlSession(_ session: URLSession, webSocketTask: URLSessionWebSocketTask, didOpenWithProtocol protocol: String?) {
        finishOpening(nil)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        finishOpening(error ?? Failure.notOpened("closed"))
    }

    func urlSession(_ session: URLSession, didReceive challenge: URLAuthenticationChallenge,
                    completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void) {
        TrustAnyTLS.shared.urlSession(session, didReceive: challenge, completionHandler: completionHandler)
    }
}

/// What a TV of another brand gave when its owner let the phone in (Samsung's token, LG's client key): one per TV in
/// the Keychain, only on this device, like the Apple TV credentials.
enum BrandTokens {
    private static let service = "cc.slokker.goatremote.brand-tokens"

    static func get(_ tvID: String) -> String? {
        let query: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: service, kSecAttrAccount: tvID,
                                      kSecReturnData: true, kSecMatchLimit: kSecMatchLimitOne]
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess, let data = result as? Data else { return nil }
        return String(decoding: data, as: UTF8.self)
    }

    static func put(_ tvID: String, _ token: String) {
        let match: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: service, kSecAttrAccount: tvID]
        SecItemDelete(match as CFDictionary)
        var add = match
        add[kSecValueData] = Data(token.utf8)
        add[kSecAttrAccessible] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(add as CFDictionary, nil)
    }

    static func delete(_ tvID: String) {
        let match: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: service, kSecAttrAccount: tvID]
        SecItemDelete(match as CFDictionary)
    }
}

/// A TV that shows a PIN to let the phone in (VIZIO, Philips, Panasonic, Fire TV). [showPin] is false when this TV
/// needs none (older Philips and Panasonic sets); [keep] is what to keep for the next connections.
protocol PinPairing: AnyObject {
    func showPin() async throws -> Bool
    func sendPin(_ pin: String) async throws
    var keep: String? { get }
}

/// The PIN typed was not the one on the TV.
struct WrongPIN: Error {}

/// The link for a TV of another brand, with what was kept when it was paired (token, key, sign-in).
enum BrandLinks {
    static func make(_ tv: SavedTV, kept: String?) -> BrandLink {
        switch tv.kind {
        case .roku: return RokuLink(tv: tv)
        case .samsung: return SamsungLink(tv: tv, token: kept)
        case .lg: return LGLink(tv: tv, clientKey: kept)
        case .vizio: return VizioLink(tv: tv, token: kept)
        case .philips: return PhilipsLink(tv: tv, kept: kept)
        case .panasonic: return PanasonicLink(tv: tv, kept: kept)
        case .xiaomi: return XiaomiLink(tv: tv)
        case .fireTV: return FireTVLink(tv: tv, token: kept)
        case .android, .apple: preconditionFailure("not another brand: \(tv.kind)")
        }
    }
}

/// JSON read loosely: VIZIO's names are upper-case on new firmware and lower-case on old, and numbers come as text.
enum LooseJSON {
    static func value(_ object: Any?, _ name: String) -> Any? {
        guard let dict = object as? [String: Any] else { return nil }
        if let v = dict[name] { return v }
        return dict.first { $0.key.caseInsensitiveCompare(name) == .orderedSame }?.value
    }

    static func string(_ object: Any?, _ name: String) -> String? {
        switch value(object, name) {
        case let s as String: return s.isEmpty ? nil : s
        case let n as NSNumber: return n.stringValue
        default: return nil
        }
    }

    static func int(_ object: Any?, _ name: String) -> Int? {
        switch value(object, name) {
        case let n as NSNumber: return n.intValue
        case let s as String: return Int(s)
        default: return nil
        }
    }

    static func first(_ object: Any?, _ name: String) -> Any? { (value(object, name) as? [Any])?.first }
}
