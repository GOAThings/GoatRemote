import Foundation
import RemoteCore

/// An LG TV (webOS, 2014 on) over its second-screen WebSocket (SSAP): wss on 3001, or ws on 3000 on the older ones. The
/// TV asks its owner to accept the phone the first time and gives a client key, sent from then on. The arrows and the
/// other remote keys go through a second socket the TV opens for them (the pointer input socket). The same as
/// Android's LgLink.
final class LGLink: BrandLink, @unchecked Sendable {
    static let port = 3000
    static let securePort = 3001
    static let approvalSeconds: TimeInterval = 60

    private static let permissions = [
        "LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CLOSE", "CONTROL_AUDIO", "CONTROL_DISPLAY", "CONTROL_INPUT_JOYSTICK",
        "CONTROL_INPUT_MEDIA_RECORDING", "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TV", "CONTROL_POWER",
        "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD", "READ_APP_STATUS", "READ_CURRENT_CHANNEL",
        "READ_INPUT_DEVICE_LIST", "READ_NETWORK_STATE", "READ_RUNNING_APPS", "READ_TV_CHANNEL_LIST",
        "READ_INSTALLED_APPS", "READ_POWER_STATE", "READ_COUNTRY_INFO", "READ_SETTINGS",
    ]

    private let host: String
    private let answerSeconds: TimeInterval
    private let lock = NSLock()
    private var socket: BrandSocket?
    private var pointer: BrandSocket?
    private var nextID = 0
    private var waiting: [String: CheckedContinuation<[String: Any]?, Never>] = [:]
    private var subscriptions: [String: ([String: Any]) -> Void] = [:]
    private var registerWaiter: CheckedContinuation<String, Never>?
    private var registerAnswer: String?
    private var icons: [String: String] = [:]
    private var typed = ""
    private var keyboardOpen = false
    /// LG has no play/pause key: the phone remembers which it sent last.
    private var playing = true
    private(set) var clientKey: String?

    init(tv: SavedTV, clientKey: String?, answerSeconds: TimeInterval = 8) {
        host = tv.host
        self.clientKey = clientKey
        self.answerSeconds = answerSeconds
        super.init(name: "LG")
    }

    override func connect() async throws {
        let socket = try await open()
        lock.lock()
        self.socket = socket
        lock.unlock()
        if closed { return socket.close() }
        Task { [weak self] in await self?.read(socket) }
        try? await socket.send(Self.json(register()))
        let timer = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64((self?.answerSeconds ?? 8) * 1_000_000_000))
            self?.registered("no answer from the TV")
        }
        let answer = await waitForRegister()
        timer.cancel()
        if !answer.isEmpty {
            socket.close()
            DebugLog.add("LG: not let in (\(answer))")
            throw RemoteLink.Failure.notPaired
        }
        DebugLog.add("LG: connected")
        subscribe("ssap://audio/getVolume") { [weak self] in self?.volume($0) }
        subscribe("ssap://com.webos.applicationManager/getForegroundAppInfo") { [weak self] payload in
            guard let app = payload["appId"] as? String, !app.isEmpty else { return }
            self?.setState {
                $0.currentApp = app
                $0.isOn = true
            }
        }
        subscribe("ssap://com.webos.service.ime/registerRemoteKeyboard") { [weak self] in self?.keyboard($0) }
        Task { [weak self] in await self?.openPointer() }
        Task { [weak self] in await self?.loadApps() }
        Task { [weak self] in
            guard let info = await self?.request("ssap://system/getSystemInfo") else { return }
            self?.setState {
                $0.model = info["modelName"] as? String
                $0.vendor = "LG"
            }
        }
    }

    private func open() async throws -> BrandSocket {
        do {
            return try await BrandSocket.open(URL(string: "wss://\(host):\(Self.securePort)/")!)
        } catch {
            DebugLog.add("LG: no wss on \(Self.securePort) (\(error)), trying ws on \(Self.port)")
            do {
                return try await BrandSocket.open(URL(string: "ws://\(host):\(Self.port)/")!)
            } catch {
                throw RemoteLink.Failure.unreachable("\(error)")
            }
        }
    }

    private func register() -> [String: Any] {
        var payload: [String: Any] = [
            "forcePairing": false, "pairingType": "PROMPT",
            "manifest": ["manifestVersion": 1, "appVersion": "1.1", "permissions": Self.permissions],
        ]
        if let clientKey { payload["client-key"] = clientKey }
        return ["type": "register", "id": "register_0", "payload": payload]
    }

    private func waitForRegister() async -> String {
        await withCheckedContinuation { (cont: CheckedContinuation<String, Never>) in
            lock.lock()
            if let registerAnswer {
                lock.unlock()
                cont.resume(returning: registerAnswer)
            } else {
                registerWaiter = cont
                lock.unlock()
            }
        }
    }

    /// "" = let in, else why not. Only the first counts.
    private func registered(_ why: String) {
        lock.lock()
        guard registerAnswer == nil else { return lock.unlock() }
        registerAnswer = why
        let cont = registerWaiter
        registerWaiter = nil
        lock.unlock()
        cont?.resume(returning: why)
    }

    private func read(_ socket: BrandSocket) async {
        while let text = await socket.receive() { handle(text) }
        registered("closed by the TV")
        lock.lock()
        let pending = waiting
        waiting = [:]
        lock.unlock()
        for (_, cont) in pending { cont.resume(returning: nil) }
        dropped("closed")
    }

    private func handle(_ text: String) {
        guard let message = (try? JSONSerialization.jsonObject(with: Data(text.utf8))) as? [String: Any] else { return }
        let id = message["id"] as? String ?? ""
        let payload = message["payload"] as? [String: Any] ?? [:]
        switch message["type"] as? String {
        case "registered":
            if let key = payload["client-key"] as? String, !key.isEmpty {
                lock.lock()
                clientKey = key
                lock.unlock()
            }
            registered("")
        case "error":
            let error = message["error"] as? String ?? "refused"
            if id == "register_0" { registered(error) } else { DebugLog.add("LG: \(error) (\(id))") }
            answer(id, ["returnValue": false])
        case "response":
            // The first answer to register says the TV is asking its owner: wait for "registered".
            guard id != "register_0" else { return }
            lock.lock()
            let onChange = subscriptions[id]
            lock.unlock()
            onChange?(payload)
            answer(id, payload)
        default:
            break
        }
    }

    private func answer(_ id: String, _ payload: [String: Any]) {
        lock.lock()
        let cont = waiting.removeValue(forKey: id)
        lock.unlock()
        cont?.resume(returning: payload)
    }

    private func newID(_ prefix: String) -> String {
        lock.lock()
        defer { lock.unlock() }
        nextID += 1
        return "\(prefix)_\(nextID)"
    }

    private func subscribe(_ uri: String, _ onChange: @escaping ([String: Any]) -> Void) {
        let id = newID("sub")
        lock.lock()
        subscriptions[id] = onChange
        lock.unlock()
        send(["type": "subscribe", "id": id, "uri": uri])
    }

    /// A request and its answer (nil without one in 4 s).
    private func request(_ uri: String, _ payload: [String: Any]? = nil) async -> [String: Any]? {
        lock.lock()
        let socket = self.socket
        lock.unlock()
        guard let socket else { return nil }
        let id = newID("req")
        var message: [String: Any] = ["type": "request", "id": id, "uri": uri]
        if let payload { message["payload"] = payload }
        let text = Self.json(message)
        let timer = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 4_000_000_000)
            self?.answerTimeout(id)
        }
        defer { timer.cancel() }
        return await withCheckedContinuation { (cont: CheckedContinuation<[String: Any]?, Never>) in
            lock.lock()
            waiting[id] = cont
            lock.unlock()
            Task { try? await socket.send(text) }
        }
    }

    private func answerTimeout(_ id: String) {
        lock.lock()
        let cont = waiting.removeValue(forKey: id)
        lock.unlock()
        cont?.resume(returning: nil)
    }

    /// A request whose answer doesn't matter, in the order of the keys.
    private func fire(_ uri: String, _ payload: [String: Any]? = nil) {
        var message: [String: Any] = ["type": "request", "id": newID("req"), "uri": uri]
        if let payload { message["payload"] = payload }
        send(message)
    }

    private func volume(_ payload: [String: Any]) {
        // Older TVs: volume, muted; newer: volumeStatus {volume, muteStatus}.
        let status = payload["volumeStatus"] as? [String: Any]
        let volume = (status ?? payload)["volume"] as? Int
        let muted = status != nil ? status?["muteStatus"] as? Bool : payload["muted"] as? Bool
        setState {
            if let volume { $0.volume = volume }
            $0.maxVolume = 100
            $0.muted = muted
        }
    }

    private func keyboard(_ payload: [String: Any]) {
        guard let focus = (payload["currentWidget"] as? [String: Any])?["focus"] as? Bool else { return }
        lock.lock()
        let opened = focus && !keyboardOpen
        keyboardOpen = focus
        if opened { typed = "" }
        lock.unlock()
        if opened {
            setState {
                $0.keyboardRequests += 1
                $0.textValue = ""
            }
        }
    }

    private func openPointer() async {
        guard let path = await request("ssap://com.webos.service.networkinput/getPointerInputSocket")?["socketPath"] as? String,
              let url = URL(string: path) else { return DebugLog.add("LG: no pointer socket (the arrows won't work)") }
        do {
            let pointer = try await BrandSocket.open(url)
            lock.lock()
            self.pointer = pointer
            lock.unlock()
            if closed { pointer.close() }
        } catch {
            DebugLog.add("LG: pointer socket failed (\(error))")
        }
    }

    private func loadApps() async {
        guard let points = await request("ssap://com.webos.applicationManager/listLaunchPoints")?["launchPoints"] as? [[String: Any]] else { return }
        var found: [TVApp] = []
        var pictures: [String: String] = [:]
        for point in points {
            guard let id = point["id"] as? String, !id.isEmpty else { continue }
            pictures[id] = (point["largeIcon"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? point["icon"] as? String
            let title = point["title"] as? String ?? ""
            found.append(TVApp(package: id, label: title.isEmpty ? id : title, banner: false, color: nil))
        }
        lock.lock()
        icons.merge(pictures) { $1 }
        lock.unlock()
        apps(found.sorted { $0.label.localizedCaseInsensitiveCompare($1.label) == .orderedAscending })
    }

    override func iconURL(_ id: String) -> URL? {
        lock.lock()
        defer { lock.unlock() }
        guard let icon = icons[id], icon.hasPrefix("http") else { return nil }
        return URL(string: icon)
    }

    override func key(_ key: Key, _ direction: KeyDirection) {
        // A held key is sent once: the TV has no "held" for these.
        if direction == .endLong { return }
        switch key {
        case .power: return fire("ssap://system/turnOff")
        case .volumeUp: return fire("ssap://audio/volumeUp")
        case .volumeDown: return fire("ssap://audio/volumeDown")
        case .mute: return fire("ssap://audio/setMute", ["mute": state.muted != true])
        case .playPause:
            lock.lock()
            playing.toggle()
            let now = playing
            lock.unlock()
            return fire(now ? "ssap://media.controls/play" : "ssap://media.controls/pause")
        default: break
        }
        guard let name = BrandKeys.lg(key) else { return DebugLog.add("LG: no key for \(key)") }
        lock.lock()
        let pointer = self.pointer
        lock.unlock()
        guard let pointer else { return DebugLog.add("LG: no pointer socket for \(name)") }
        let text = "type:button\nname:\(name)\n\n"
        queue { [weak self] in
            do {
                try await pointer.send(text)
            } catch {
                DebugLog.add("LG: pointer socket closed (\(error))")
                guard let self else { return }
                self.lock.lock()
                self.pointer = nil
                self.lock.unlock()
                Task { await self.openPointer() }
            }
        }
    }

    override func startTyping() {
        lock.lock()
        typed = ""
        lock.unlock()
    }

    override func text(_ text: String) {
        lock.lock()
        let edit = BrandText.edit(sent: typed, wanted: text)
        typed = text
        lock.unlock()
        if edit.deletes > 0 { fire("ssap://com.webos.service.ime/deleteCharacters", ["count": edit.deletes]) }
        if !edit.insert.isEmpty { fire("ssap://com.webos.service.ime/insertText", ["text": edit.insert, "replace": 0]) }
    }

    override func openApp(_ id: String) {
        fire("ssap://system.launcher/launch", ["id": id])
    }

    private func send(_ message: [String: Any]) {
        lock.lock()
        let socket = self.socket
        lock.unlock()
        guard let socket else { return }
        let text = Self.json(message)
        queue { [weak self] in
            do {
                try await socket.send(text)
            } catch {
                socket.close()
                self?.dropped("couldn't send: \(error)")
            }
        }
    }

    private static func json(_ object: [String: Any]) -> String {
        guard let data = try? JSONSerialization.data(withJSONObject: object) else { return "{}" }
        return String(decoding: data, as: UTF8.self)
    }

    override func closeConnection() {
        lock.lock()
        let socket = self.socket
        let pointer = self.pointer
        self.socket = nil
        self.pointer = nil
        lock.unlock()
        pointer?.close()
        socket?.close()
        registered("closed by the app")
    }
}
