import Foundation
import RemoteCore

/// A VIZIO SmartCast TV over its own API: HTTPS (self-signed) on port 7345, or 9000 on older firmware. The TV shows a
/// 4-digit PIN once and gives a token to keep. It doesn't list its apps: the common ones are known by their ids (from
/// pyvizio's list). It has no typing. The same as Android's VizioLink.
final class VizioLink: BrandLink, PinPairing, @unchecked Sendable {
    static let port = 7345
    static let oldPort = 9000
    private static let watchSeconds: UInt64 = 3
    private static let pause = "2,2"
    private static let same: Set<Int> = [2, 4]

    struct App {
        let name: String
        let nameSpace: Int
        let appID: String
        var message: String?

        var id: String { "\(nameSpace):\(appID)" + (message.map { "#" + ($0.components(separatedBy: "#").last ?? "") } ?? "") }
    }

    /// The common apps' launch ids (pyvizio's apps.json, MIT).
    static let knownApps: [App] = [
        App(name: "Netflix", nameSpace: 3, appID: "1"),
        App(name: "YouTube", nameSpace: 5, appID: "1"),
        App(name: "YouTube TV", nameSpace: 5, appID: "3"),
        App(name: "Prime Video", nameSpace: 2, appID: "4"),
        App(name: "Disney+", nameSpace: 2, appID: "75"),
        App(name: "Hulu", nameSpace: 2, appID: "3"),
        App(name: "Apple TV", nameSpace: 3, appID: "4"),
        App(name: "Paramount+", nameSpace: 2, appID: "37"),
        App(name: "Peacock", nameSpace: 2, appID: "88"),
        App(name: "Tubi", nameSpace: 2, appID: "61"),
        App(name: "Plex", nameSpace: 2, appID: "9"),
        App(name: "Sling TV", nameSpace: 2, appID: "150"),
        App(name: "WatchFree+", nameSpace: 2, appID: "3014", message: "http://127.0.0.1:12345/scfs/sctv/main.html#/watchfreeplus"),
    ]

    private let host: String
    private let port: Int
    private(set) var token: String?
    private let deviceID = "goatremote-" + UUID().uuidString.prefix(8).lowercased()
    private var pairingToken = 0
    private var challengeType = 1
    private var playing = false
    private var watcher: Task<Void, Never>?

    var keep: String? { token }

    init(tv: SavedTV, token: String?) {
        host = tv.host
        port = tv.port.map(Int.init) ?? Self.port
        self.token = token
        super.init(name: "VIZIO")
    }

    private func call(_ path: String, method: String = "GET", body: [String: Any]? = nil, timeout: TimeInterval = 4) async -> BrandHTTP.Reply {
        var headers: [String: String] = [:]
        if let token { headers["AUTH"] = token }
        var text: String?
        if let body, let data = try? JSONSerialization.data(withJSONObject: body) {
            headers["Content-Type"] = "application/json"
            text = String(decoding: data, as: UTF8.self)
        }
        return await BrandHTTP.call(BrandHTTP.url(host, port, path, secure: true), method: method, body: text, headers: headers,
                                    timeout: timeout, insecure: true)
    }

    private static func result(_ json: [String: Any]?) -> String? { LooseJSON.string(LooseJSON.value(json, "STATUS"), "RESULT") }
    private static func success(_ json: [String: Any]?) -> Bool { result(json)?.uppercased() == "SUCCESS" }

    func showPin() async throws -> Bool {
        let reply = await call("pairing/start", method: "PUT", body: ["DEVICE_ID": deviceID, "DEVICE_NAME": "GoatRemote"])
        guard let json = reply.json else { throw RemoteLink.Failure.unreachable("no answer on \(port) (HTTP \(reply.status))") }
        guard Self.success(json) else { throw RemoteLink.Failure.unreachable("the TV refused: \(Self.result(json) ?? "?")") }
        let item = LooseJSON.value(json, "ITEM")
        pairingToken = LooseJSON.int(item, "PAIRING_REQ_TOKEN") ?? 0
        challengeType = LooseJSON.int(item, "CHALLENGE_TYPE") ?? 1
        return true
    }

    func sendPin(_ pin: String) async throws {
        let body: [String: Any] = ["DEVICE_ID": deviceID, "CHALLENGE_TYPE": challengeType, "RESPONSE_VALUE": pin,
                                   "PAIRING_REQ_TOKEN": pairingToken]
        guard let json = await call("pairing/pair", method: "PUT", body: body).json else { throw RemoteLink.Failure.unreachable("no answer") }
        guard Self.success(json), let auth = LooseJSON.string(LooseJSON.value(json, "ITEM"), "AUTH_TOKEN") else {
            DebugLog.add("VIZIO: pairing refused (\(Self.result(json) ?? "?"))")
            throw WrongPIN()
        }
        token = auth
    }

    override func connect() async throws {
        guard token != nil else { throw RemoteLink.Failure.notPaired }
        // A settings read needs the token: the TV says whether it still knows this phone.
        let reply = await call("menu_native/dynamic/tv_settings/devices/current_input")
        if reply.status == 0 { throw RemoteLink.Failure.unreachable("no answer on \(port)") }
        if reply.status == 403 || (Self.result(reply.json)?.uppercased().contains("PAIR") ?? false) { throw RemoteLink.Failure.notPaired }
        guard reply.json != nil else { throw RemoteLink.Failure.unreachable("HTTP \(reply.status)") }
        setState {
            $0.vendor = "VIZIO"
            $0.volumeControl = true
        }
        DebugLog.add("VIZIO: connected")
        apps(Self.knownApps.map { TVApp(package: $0.id, label: $0.name, banner: true, color: nil) })
        Task { [weak self] in await self?.info() }
        watcher = Task { [weak self] in await self?.watch() }
    }

    private func info() async {
        let value = LooseJSON.value(LooseJSON.first(await call("state/device/deviceinfo").json, "ITEMS"), "VALUE")
        let model = LooseJSON.string(value, "MODEL_NAME") ?? LooseJSON.string(LooseJSON.value(value, "SYSTEM_INFO"), "MODEL_NAME")
        setState { $0.model = model }
    }

    /// The open app and the power every few seconds (VIZIO tells nothing by itself); three misses = gone.
    private func watch() async {
        var round = 0
        var failures = 0
        while !closed, !Task.isCancelled {
            if round % 4 == 0, let power = LooseJSON.int(LooseJSON.first(await call("state/device/power_mode").json, "ITEMS"), "VALUE") {
                setState { $0.isOn = power == 1 }
            }
            round += 1
            if let json = await call("app/current", timeout: 3).json {
                failures = 0
                let value = LooseJSON.value(LooseJSON.value(json, "ITEM"), "VALUE")
                let app = Self.appOf(LooseJSON.int(value, "NAME_SPACE"), LooseJSON.string(value, "APP_ID"), LooseJSON.string(value, "MESSAGE"))
                setState { $0.currentApp = app }
            } else {
                failures += 1
                if failures >= 3 { return dropped("no answer for \(failures * Int(Self.watchSeconds)) s") }
            }
            try? await Task.sleep(nanoseconds: Self.watchSeconds * 1_000_000_000)
        }
    }

    /// A known app's id ("2:4" = Prime Video); namespaces 2 and 4 are the same apps. SmartCast home is no app.
    static func appOf(_ nameSpace: Int?, _ appID: String?, _ message: String?) -> String? {
        guard let nameSpace, let appID else { return nil }
        if nameSpace == 4, appID == "1", message?.hasSuffix("main.html") == true { return nil }
        return knownApps.first { $0.nameSpace == nameSpace && $0.appID == appID && ($0.message == nil || $0.message == message) }?.id
            ?? knownApps.first { $0.appID == appID && same.contains($0.nameSpace) && same.contains(nameSpace) }?.id
            ?? "\(nameSpace):\(appID)"
    }

    override func key(_ key: Key, _ direction: KeyDirection) {
        guard var code = BrandKeys.vizio(key) else { return DebugLog.add("VIZIO: no key for \(key)") }
        if key == .playPause {
            // VIZIO has play and pause, no toggle: the phone takes turns.
            playing.toggle()
            if !playing { code = Self.pause }
        }
        let parts = code.split(separator: ",").compactMap { Int($0) }
        guard parts.count == 2 else { return }
        let action: String
        switch direction {
        case .short: action = "KEYPRESS"
        case .startLong: action = "KEYDOWN"
        case .endLong: action = "KEYUP"
        }
        let body: [String: Any] = ["KEYLIST": [["CODESET": parts[0], "CODE": parts[1], "ACTION": action]]]
        queue { [weak self] in
            guard let self else { return }
            let reply = await self.call("key_command/", method: "PUT", body: body, timeout: 3)
            if reply.status != 200 { DebugLog.add("VIZIO: key \(code) → HTTP \(reply.status)") }
        }
    }

    override func text(_ text: String) {
        DebugLog.add("VIZIO: no typing on this TV")
    }

    override func openApp(_ id: String) {
        guard let app = Self.knownApps.first(where: { $0.id == id }) else { return DebugLog.add("VIZIO: unknown app \(id)") }
        let value: [String: Any] = ["NAME_SPACE": app.nameSpace, "APP_ID": app.appID, "MESSAGE": app.message ?? NSNull()]
        queue { [weak self] in _ = await self?.call("app/launch", method: "PUT", body: ["VALUE": value]) }
    }

    override func closeConnection() {
        watcher?.cancel()
    }
}
