import Foundation
import RemoteCore

/// A Samsung TV (Tizen, 2016 on) over its remote-control WebSocket: wss on 8002 with a token the TV gives once its owner
/// accepts the phone on screen; the older models only speak ws on 8001, without a token. The same as Android's
/// SamsungLink.
final class SamsungLink: BrandLink, @unchecked Sendable {
    static let port = 8001
    static let securePort = 8002
    /// Pairing: the owner has this long to accept the phone on the TV.
    static let approvalSeconds: TimeInterval = 30

    private let host: String
    private let answerSeconds: TimeInterval
    private let lock = NSLock()
    private var socket: BrandSocket?
    private var appTypes: [String: Int] = [:]
    private var waiter: CheckedContinuation<String, Never>?
    private var answered: String?
    private(set) var token: String?

    init(tv: SavedTV, token: String?, answerSeconds: TimeInterval = 8) {
        host = tv.host
        self.token = token
        self.answerSeconds = answerSeconds
        super.init(name: "Samsung")
    }

    override func connect() async throws {
        let socket = try await open()
        lock.lock()
        self.socket = socket
        lock.unlock()
        if closed { return socket.close() }
        Task { [weak self] in await self?.read(socket) }
        let timer = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64((self?.answerSeconds ?? 8) * 1_000_000_000))
            self?.answer("no answer from the TV")
        }
        let refused = await waitForAnswer()
        timer.cancel()
        if !refused.isEmpty {
            socket.close()
            DebugLog.add("Samsung: \(refused)")
            throw RemoteLink.Failure.notPaired
        }
        DebugLog.add("Samsung: connected\(token != nil ? " (token kept)" : "")")
        Task { [weak self] in await self?.power() }
        emit("ed.installedApp.get")
    }

    private func waitForAnswer() async -> String {
        await withCheckedContinuation { (cont: CheckedContinuation<String, Never>) in
            lock.lock()
            if let answered {
                lock.unlock()
                cont.resume(returning: answered)
            } else {
                waiter = cont
                lock.unlock()
            }
        }
    }

    /// The TV's answer to the connection: "" = let in, else why not. Only the first counts.
    private func answer(_ why: String) {
        lock.lock()
        guard answered == nil else { return lock.unlock() }
        answered = why
        let cont = waiter
        waiter = nil
        lock.unlock()
        cont?.resume(returning: why)
    }

    private func open() async throws -> BrandSocket {
        let name = Data("GoatRemote".utf8).base64EncodedString()
        var query = "name=" + (name.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? name)
        if let token { query += "&token=" + (token.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? token) }
        let path = "/api/v2/channels/samsung.remote.control?" + query
        do {
            return try await BrandSocket.open(URL(string: "wss://\(host):\(Self.securePort)\(path)")!)
        } catch {
            DebugLog.add("Samsung: no wss on \(Self.securePort) (\(error)), trying ws on \(Self.port)")
            do {
                return try await BrandSocket.open(URL(string: "ws://\(host):\(Self.port)\(path)")!)
            } catch {
                throw RemoteLink.Failure.unreachable("\(error)")
            }
        }
    }

    private func read(_ socket: BrandSocket) async {
        while let text = await socket.receive() { handle(text) }
        answer("closed by the TV")
        dropped("closed")
    }

    private func handle(_ text: String) {
        guard let message = (try? JSONSerialization.jsonObject(with: Data(text.utf8))) as? [String: Any] else { return }
        let data = message["data"]
        let event = message["event"] as? String ?? ""
        switch event {
        case "ms.channel.connect":
            if let t = (data as? [String: Any])?["token"] as? String, !t.isEmpty {
                lock.lock()
                token = t
                lock.unlock()
            }
            answer("")
        case "ms.channel.unauthorized":
            answer("the TV refused the phone")
        case "ms.channel.timeOut":
            answer("no one answered on the TV")
        case "ms.remote.imeStart":
            setState {
                $0.keyboardRequests += 1
                $0.textValue = ""
            }
        case "ed.installedApp.get":
            installed((data as? [String: Any])?["data"] as? [[String: Any]] ?? [])
        default:
            if !event.isEmpty { DebugLog.add("Samsung: \(event)") }
        }
    }

    private func installed(_ list: [[String: Any]]) {
        var types: [String: Int] = [:]
        let found = list.compactMap { app -> TVApp? in
            guard let id = app["appId"] as? String, !id.isEmpty else { return nil }
            types[id] = app["app_type"] as? Int ?? 2
            let label = app["name"] as? String ?? ""
            return TVApp(package: id, label: label.isEmpty ? id : label, banner: false, color: nil)
        }
        lock.lock()
        appTypes.merge(types) { $1 }
        lock.unlock()
        apps(found.sorted { $0.label.localizedCaseInsensitiveCompare($1.label) == .orderedAscending })
    }

    /// 2019 models and later say whether the screen is on (in standby the TV still answers on the network).
    private func power() async {
        guard let body = await BrandHTTP.call(BrandHTTP.url(host, Self.port, "api/v2/")).body,
              let json = (try? JSONSerialization.jsonObject(with: Data(body.utf8))) as? [String: Any],
              let device = json["device"] as? [String: Any] else { return }
        let power = device["PowerState"] as? String
        setState {
            $0.isOn = power.map { $0 == "on" }
            $0.model = device["modelName"] as? String
            $0.vendor = "Samsung"
        }
    }

    override func key(_ key: Key, _ direction: KeyDirection) {
        guard let name = BrandKeys.samsung(key) else { return DebugLog.add("Samsung: no key for \(key)") }
        let cmd: String
        switch direction {
        case .short: cmd = "Click"
        case .startLong: cmd = "Press"
        case .endLong: cmd = "Release"
        }
        send(["method": "ms.remote.control",
              "params": ["Cmd": cmd, "DataOfCmd": name, "Option": "false", "TypeOfRemote": "SendRemoteKey"]])
    }

    /// The whole text: the TV puts it in the field it opened.
    override func text(_ text: String) {
        send(["method": "ms.remote.control",
              "params": ["Cmd": Data(text.utf8).base64EncodedString(), "DataOfCmd": "base64", "TypeOfRemote": "SendInputString"]])
    }

    override func openApp(_ id: String) {
        lock.lock()
        let type = appTypes[id] ?? 2
        lock.unlock()
        emit("ed.apps.launch", ["appId": id, "action_type": type == 4 ? "NATIVE_LAUNCH" : "DEEP_LINK"])
    }

    private func emit(_ event: String, _ data: [String: Any]? = nil) {
        var params: [String: Any] = ["event": event, "to": "host"]
        if let data { params["data"] = data }
        send(["method": "ms.channel.emit", "params": params])
    }

    private func send(_ message: [String: Any]) {
        lock.lock()
        let socket = self.socket
        lock.unlock()
        guard let socket, let data = try? JSONSerialization.data(withJSONObject: message) else { return }
        let text = String(decoding: data, as: UTF8.self)
        queue { [weak self] in
            do {
                try await socket.send(text)
            } catch {
                socket.close()
                self?.dropped("couldn't send: \(error)")
            }
        }
    }

    override func closeConnection() {
        lock.lock()
        let socket = self.socket
        self.socket = nil
        lock.unlock()
        socket?.close()
        answer("closed by the app")
    }
}
