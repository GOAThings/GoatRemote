import Foundation
import RemoteCore

/// A Philips TV that isn't an Android TV (Titan OS, and the older Linux ones) over JointSpace: HTTPS on 1926 with
/// Digest sign-in after a 4-digit PIN, or plain HTTP on 1925 without one on older sets. Android-based Philips TVs are
/// Android TVs and are paired as such. What is kept: {"api", "secure", "user", "pass"} (ha-philipsjs and pylips, MIT).
/// The same as Android's PhilipsLink.
final class PhilipsLink: BrandLink, PinPairing, @unchecked Sendable {
    static let port = 1925
    static let securePort = 1926
    private static let watchSeconds: UInt64 = 3

    private let host: String
    private var api = 6
    private var secure = true
    private var user: String?
    private var pass: String?
    private var timestamp: Int64 = 0
    private var device: [String: Any]?
    private let lock = NSLock()
    private var intents: [String: [String: Any]] = [:]
    private var digest: Digest.Challenge?
    private var nonceCount = 0
    private var watcher: Task<Void, Never>?

    init(tv: SavedTV, kept: String?) {
        host = tv.host
        super.init(name: "Philips")
        if let kept, let k = try? JSONSerialization.jsonObject(with: Data(kept.utf8)) as? [String: Any] {
            api = LooseJSON.int(k, "api") ?? 6
            secure = (k["secure"] as? Bool) ?? true
            user = LooseJSON.string(k, "user")
            pass = LooseJSON.string(k, "pass")
        }
    }

    var keep: String? {
        let k: [String: Any] = ["api": api, "secure": secure, "user": user ?? "", "pass": pass ?? ""]
        return (try? JSONSerialization.data(withJSONObject: k)).map { String(decoding: $0, as: UTF8.self) }
    }

    private func url(_ path: String) -> URL? {
        secure ? BrandHTTP.url(host, Self.securePort, "\(api)/\(path)", secure: true) : BrandHTTP.url(host, Self.port, "\(api)/\(path)")
    }

    private static func text(_ json: [String: Any]?) -> String? {
        json.flatMap { try? JSONSerialization.data(withJSONObject: $0) }.map { String(decoding: $0, as: UTF8.self) }
    }

    /// A call with the Digest sign-in when there is one: the TV's challenge is kept and reused while it lasts.
    private func call(_ path: String, method: String = "GET", body: [String: Any]? = nil, timeout: TimeInterval = 4) async -> BrandHTTP.Reply {
        let uri = "/\(api)/\(path)"
        var headers: [String: String] = [:]
        if body != nil { headers["Content-Type"] = "application/json" }
        let text = Self.text(body)
        if let user, let pass, let challenge = currentDigest() {
            headers["Authorization"] = Digest.header(challenge, user: user, pass: pass, method: method, uri: uri, count: nextCount())
        }
        var reply = await BrandHTTP.call(url(path), method: method, body: text, headers: headers, timeout: timeout, insecure: true)
        if reply.status == 401, let user, let pass, let challenge = Digest.parse(reply.headers["www-authenticate"]) {
            lock.lock()
            digest = challenge
            nonceCount = 0
            lock.unlock()
            headers["Authorization"] = Digest.header(challenge, user: user, pass: pass, method: method, uri: uri, count: nextCount())
            reply = await BrandHTTP.call(url(path), method: method, body: text, headers: headers, timeout: timeout, insecure: true)
        }
        return reply
    }

    private func currentDigest() -> Digest.Challenge? {
        lock.lock()
        defer { lock.unlock() }
        return digest
    }

    private func nextCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        nonceCount += 1
        return nonceCount
    }

    /// Finds how the TV talks (HTTPS 1926 or HTTP 1925, API 6 or 5) from its system answer.
    private func system() async -> [String: Any]? {
        for (secure, api) in [(true, 6), (false, 6), (false, 5)] {
            let url = secure ? BrandHTTP.url(host, Self.securePort, "\(api)/system", secure: true) : BrandHTTP.url(host, Self.port, "\(api)/system")
            guard let json = await BrandHTTP.call(url, timeout: 2.5, insecure: true).json else { continue }
            self.secure = secure
            self.api = LooseJSON.int(json["api_version"], "Major") ?? api
            return json
        }
        return nil
    }

    func showPin() async throws -> Bool {
        guard let system = await system() else { throw RemoteLink.Failure.unreachable("no answer on \(Self.securePort) or \(Self.port)") }
        let pairing = LooseJSON.string(LooseJSON.value(system["featuring"], "systemfeatures"), "pairing_type")
        guard pairing == "digest_auth_pairing" else {
            DebugLog.add("Philips: no pairing needed (API \(api), \(secure ? "HTTPS" : "HTTP"))")
            return false
        }
        secure = true
        let id = (0..<8).map { _ in String(format: "%02x", UInt8.random(in: 0...255)) }.joined()
        let device: [String: Any] = ["device_name": "GoatRemote", "device_os": "iOS", "app_id": "app.id", "app_name": "GoatRemote",
                                     "type": "native", "id": id]
        let scope = ["read", "write", "control"]
        let request: [String: Any] = ["scope": scope, "access": ["scope": scope], "device": device]
        let reply = await BrandHTTP.call(url("pair/request"), method: "POST", body: Self.text(request),
                                         headers: ["Content-Type": "application/json"], timeout: 5, insecure: true)
        guard let json = reply.json else { throw RemoteLink.Failure.unreachable("HTTP \(reply.status)") }
        guard LooseJSON.string(json, "error_id") == "SUCCESS" else {
            throw RemoteLink.Failure.unreachable("the TV refused: \(LooseJSON.string(json, "error_id") ?? "?")")
        }
        self.device = device
        timestamp = Int64(LooseJSON.string(json, "timestamp") ?? "") ?? 0
        user = id
        pass = LooseJSON.string(json, "auth_key")
        lock.lock()
        digest = nil
        lock.unlock()
        return true
    }

    func sendPin(_ pin: String) async throws {
        guard let device else { throw RemoteLink.Failure.unreachable("no pairing started") }
        let auth: [String: Any] = ["auth_AppId": "1", "auth_appId": "1", "pin": pin, "auth_timestamp": timestamp,
                                   "auth_signature": PhilipsSignature.make(timestamp: timestamp, pin: pin)]
        let reply = await call("pair/grant", method: "POST", body: ["auth": auth, "device": device], timeout: 5)
        guard LooseJSON.string(reply.json, "error_id") == "SUCCESS" else {
            DebugLog.add("Philips: pairing refused (HTTP \(reply.status) \(LooseJSON.string(reply.json, "error_id") ?? ""))")
            throw WrongPIN()
        }
    }

    override func connect() async throws {
        let reply = await call("powerstate")
        switch reply.status {
        case 200: break
        case 401, 403: throw RemoteLink.Failure.notPaired
        case 0: throw RemoteLink.Failure.unreachable("no answer on \(secure ? Self.securePort : Self.port)")
        default: throw RemoteLink.Failure.unreachable("HTTP \(reply.status)")
        }
        power(reply.json)
        setState {
            $0.vendor = "Philips"
            $0.volumeControl = true
        }
        DebugLog.add("Philips: connected (API \(api))")
        Task { [weak self] in await self?.loadApps() }
        watcher = Task { [weak self] in await self?.watch() }
    }

    private func power(_ json: [String: Any]?) {
        guard let state = LooseJSON.string(json, "powerstate") else { return }
        setState { $0.isOn = state.lowercased() == "on" }
    }

    private static func package(_ intent: Any?) -> String? { LooseJSON.string(LooseJSON.value(intent, "component"), "packageName") }

    private func loadApps() async {
        guard let list = LooseJSON.value(await call("applications").json, "applications") as? [[String: Any]] else { return }
        var found: [TVApp] = []
        var map: [String: [String: Any]] = [:]
        for app in list {
            guard let id = LooseJSON.string(app, "id") else { continue }
            if let intent = app["intent"] as? [String: Any] { map[id] = intent }
            found.append(TVApp(package: id, label: LooseJSON.string(app, "label") ?? id, banner: true, color: nil))
        }
        lock.lock()
        intents = map
        lock.unlock()
        apps(found.sorted { $0.label.lowercased() < $1.label.lowercased() })
    }

    private func knownIntents() -> [String: [String: Any]] {
        lock.lock()
        defer { lock.unlock() }
        return intents
    }

    /// Volume, power and the open app every few seconds; three misses = gone.
    private func watch() async {
        var round = 0
        var failures = 0
        while !closed, !Task.isCancelled {
            try? await Task.sleep(nanoseconds: Self.watchSeconds * 1_000_000_000)
            guard !closed else { return }
            let volume = await call("audio/volume", timeout: 3)
            guard volume.status == 200 else {
                failures += 1
                if failures >= 3 { return dropped("no answer for \(failures * Int(Self.watchSeconds)) s") }
                continue
            }
            failures = 0
            if let v = volume.json {
                setState {
                    $0.volume = LooseJSON.int(v, "current")
                    $0.maxVolume = LooseJSON.int(v, "max").flatMap { $0 > 0 ? $0 : nil }
                    $0.muted = v["muted"] as? Bool
                }
            }
            round += 1
            if round % 3 == 0 { power(await call("powerstate", timeout: 3).json) }
            let intents = knownIntents()
            if !intents.isEmpty {
                let pkg = Self.package(await call("activities/current", timeout: 3).json)
                let app = pkg.flatMap { p in intents.first { Self.package($0.value) == p }?.key }
                setState { $0.currentApp = app }
            }
        }
    }

    override func key(_ key: Key, _ direction: KeyDirection) {
        guard direction != .endLong else { return }
        guard let name = BrandKeys.philips(key) else { return DebugLog.add("Philips: no key for \(key)") }
        queue { [weak self] in
            guard let self else { return }
            let reply = await self.call("input/key", method: "POST", body: ["key": name], timeout: 3)
            if !(200...299).contains(reply.status) { DebugLog.add("Philips: key \(name) → HTTP \(reply.status)") }
        }
    }

    override func text(_ text: String) {
        DebugLog.add("Philips: no typing on this TV")
    }

    override func openApp(_ id: String) {
        guard let intent = knownIntents()[id] else { return DebugLog.add("Philips: unknown app \(id)") }
        queue { [weak self] in _ = await self?.call("activities/launch", method: "POST", body: ["intent": intent]) }
    }

    override func closeConnection() {
        watcher?.cancel()
    }
}
