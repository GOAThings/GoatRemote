import Foundation
import RemoteCore

/// An Amazon Fire TV over the API of Amazon's own Fire TV app: HTTPS (self-signed) on port 8080, a fixed API key, and
/// a client token the TV gives once its 4-digit PIN is typed. Nothing to switch on in the TV's settings. A Fire TV
/// that went idle closes 8080 and is woken over DIAL on 8009. The same as Android's FireTvLink.
final class FireTVLink: BrandLink, PinPairing, @unchecked Sendable {
    static let port = 8080
    static let dialPort = 8009
    /// The same on every Fire TV; the client token is what lets the phone in.
    private static let apiKey = "0987654321"
    private static let watchSeconds: UInt64 = 4
    private static let wakeSeconds: UInt64 = 3

    private let host: String
    private(set) var token: String?
    private let lock = NSLock()
    private var icons: [String: String] = [:]
    private var typed = ""
    private var watcher: Task<Void, Never>?

    var keep: String? { token }

    init(tv: SavedTV, token: String?) {
        host = tv.host
        self.token = token
        super.init(name: "Fire TV")
    }

    private func call(_ path: String, method: String = "POST", body: [String: Any]? = nil, timeout: TimeInterval = 4) async -> BrandHTTP.Reply {
        var headers = ["X-Api-Key": Self.apiKey, "Content-Type": "application/json"]
        if let token { headers["X-Client-Token"] = token }
        var text: String? = method == "POST" ? "" : nil
        if let body, let data = try? JSONSerialization.data(withJSONObject: body) { text = String(decoding: data, as: UTF8.self) }
        return await BrandHTTP.call(BrandHTTP.url(host, Self.port, path, secure: true), method: method, body: text, headers: headers,
                                    timeout: timeout, insecure: true)
    }

    /// Wakes a sleeping Fire TV (DIAL on 8009, which answers while it sleeps).
    func wake() async {
        _ = await BrandHTTP.call(BrandHTTP.url(host, Self.dialPort, "apps/FireTVRemote"), method: "POST", body: "", timeout: 3)
    }

    func showPin() async throws -> Bool {
        await wake()
        var reply = await call("v1/FireTV/pin/display", body: ["friendlyName": "GoatRemote"], timeout: 6)
        if reply.status == 0 {
            try? await Task.sleep(nanoseconds: Self.wakeSeconds * 1_000_000_000)
            reply = await call("v1/FireTV/pin/display", body: ["friendlyName": "GoatRemote"], timeout: 6)
        }
        guard (200...299).contains(reply.status) else {
            throw RemoteLink.Failure.unreachable(reply.status == 0 ? "no answer on \(Self.port)" : "HTTP \(reply.status)")
        }
        return true
    }

    /// The token comes back as the "description"; "OK" means not yet (asked again, up to three times).
    func sendPin(_ pin: String) async throws {
        for attempt in 0..<4 {
            let reply = await call("v1/FireTV/pin/verify", body: ["pin": pin], timeout: 6)
            guard (200...299).contains(reply.status) else {
                DebugLog.add("Fire TV: PIN refused (HTTP \(reply.status))")
                throw WrongPIN()
            }
            if let description = LooseJSON.string(reply.json, "description"), description != "OK" {
                token = description
                return
            }
            if attempt < 3 { try? await Task.sleep(nanoseconds: 1_000_000_000) }
        }
        throw WrongPIN()
    }

    override func connect() async throws {
        guard token != nil else { throw RemoteLink.Failure.notPaired }
        var reply = await call("v1/FireTV/status", method: "GET")
        if reply.status == 0 {
            DebugLog.add("Fire TV: no answer, waking it")
            await wake()
            try? await Task.sleep(nanoseconds: Self.wakeSeconds * 1_000_000_000)
            reply = await call("v1/FireTV/status", method: "GET", timeout: 5)
        }
        switch reply.status {
        case 200...299: break
        case 401, 403: throw RemoteLink.Failure.notPaired
        case 0: throw RemoteLink.Failure.unreachable("no answer on \(Self.port)")
        default: throw RemoteLink.Failure.unreachable("HTTP \(reply.status)")
        }
        setState {
            $0.vendor = "Amazon"
            $0.isOn = true
        }
        DebugLog.add("Fire TV: connected")
        Task { [weak self] in await self?.capabilities() }
        Task { [weak self] in await self?.loadApps() }
        watcher = Task { [weak self] in await self?.watch() }
    }

    /// Some Fire TVs can't change the TV's volume: the device says so, and only an explicit no hides the keys.
    private func capabilities() async {
        guard let json = await call("v1/FireTV", method: "GET").json, let supported = json["isVolumeControlsSupported"] as? Bool else { return }
        setState { $0.volumeControl = supported }
    }

    private func loadApps() async {
        guard let body = await call("v1/FireTV/appsV2", method: "GET", timeout: 6).body,
              let list = try? JSONSerialization.jsonObject(with: Data(body.utf8)) as? [[String: Any]] else { return }
        var seen = Set<String>()
        var found: [TVApp] = []
        var art: [String: String] = [:]
        for app in list {
            if let installed = app["isInstalled"] as? Bool, !installed { continue }
            guard let id = LooseJSON.string(app, "appId"), seen.insert(id).inserted else { continue }
            if let icon = LooseJSON.string(app, "tvIconArt") { art[id] = icon }
            found.append(TVApp(package: id, label: LooseJSON.string(app, "name") ?? id, banner: true, color: nil))
        }
        lock.lock()
        icons = art
        lock.unlock()
        apps(found)
    }

    override func iconURL(_ id: String) -> URL? {
        lock.lock()
        defer { lock.unlock() }
        return icons[id].flatMap { $0.hasPrefix("http") ? URL(string: $0) : nil }
    }

    private func watch() async {
        var failures = 0
        while !closed, !Task.isCancelled {
            try? await Task.sleep(nanoseconds: Self.watchSeconds * 1_000_000_000)
            guard !closed else { return }
            // An idle Fire TV closes the port: that is the end of this connection (the remote connects again, waking it).
            if await call("v1/FireTV/status", method: "GET").status == 0 {
                failures += 1
                if failures >= 3 { return dropped("no answer for \(failures * Int(Self.watchSeconds)) s") }
            } else {
                failures = 0
            }
        }
    }

    override func key(_ key: Key, _ direction: KeyDirection) {
        guard let action = BrandKeys.fireTV(key) else { return DebugLog.add("Fire TV: no key for \(key)") }
        if action == "media:play" {
            if direction != .endLong { post("v1/media?action=play") }
        } else if action.hasPrefix("media:") {
            if direction != .endLong {
                post("v1/media?action=scan", ["direction": String(action.dropFirst(6)), "durationInSeconds": "10", "speed": "1"])
            }
        } else if action == "select", direction != .short {
            // A held OK is the TV's long press: down now, up when let go. Arrows are never left held (the TV would
            // keep scrolling if the phone went away): a hold is repeated presses.
            post("v1/FireTV?action=select", ["keyActionType": direction == .startLong ? "keyDown" : "keyUp"])
        } else if direction != .endLong {
            post("v1/FireTV?action=\(action)")
        }
    }

    override func startTyping() {
        typed = ""
    }

    /// One request per letter, as Amazon's app does; there is no delete.
    override func text(_ text: String) {
        let edit = BrandText.edit(sent: typed, wanted: text)
        typed = text
        if edit.deletes > 0 { DebugLog.add("Fire TV: can't delete from the phone") }
        for scalar in edit.insert.unicodeScalars { post("v1/FireTV/text", ["text": String(scalar)]) }
    }

    override func openApp(_ id: String) {
        post("v1/FireTV/app/" + (id.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "._"))) ?? id))
    }

    private func post(_ path: String, _ body: [String: Any]? = nil) {
        let body = body.flatMap { try? JSONSerialization.data(withJSONObject: $0) }
        queue { [weak self] in
            guard let self else { return }
            let json = body.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
            let reply = await self.call(path, body: json, timeout: 3)
            if !(200...299).contains(reply.status) { DebugLog.add("Fire TV: \(path) → HTTP \(reply.status)") }
        }
    }

    override func closeConnection() {
        watcher?.cancel()
    }
}
