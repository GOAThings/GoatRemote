import Foundation
import RemoteCore

/// A Panasonic VIERA TV over its network remote (SOAP on HTTP port 55000). Sets from 2019 on encrypt every command:
/// they show a 4-digit PIN once and give an application id and a key to keep ("appId\nkey"); older sets need nothing.
/// The encryption is panasonic-viera's (MIT). The same as Android's PanasonicLink.
final class PanasonicLink: BrandLink, PinPairing, @unchecked Sendable {
    static let port = 55000
    private static let watchSeconds: UInt64 = 4
    private static let nrc = "nrc/control_0"
    private static let dmr = "dmr/control_0"
    private static let network = "panasonic-com:service:p00NetworkControl:1"
    private static let rendering = "schemas-upnp-org:service:RenderingControl:1"

    private let host: String
    private var appID: String?
    private var keyword: String?
    private var challenge: [UInt8]?
    private var session: VieraCrypto.Session?
    private var sessionID: String?
    private var sequence = 0
    private var playing = false
    private var watcher: Task<Void, Never>?
    /// One SOAP call at a time: the encrypted ones are numbered.
    private let calls = SerialCalls()

    init(tv: SavedTV, kept: String?) {
        host = tv.host
        super.init(name: "Panasonic")
        let parts = kept?.components(separatedBy: "\n") ?? []
        if parts.count == 2, !parts[0].isEmpty {
            appID = parts[0]
            keyword = parts[1]
        }
    }

    var keep: String? {
        if let appID, let keyword { return "\(appID)\n\(keyword)" }
        return ""
    }

    private func url(_ path: String) -> URL? { BrandHTTP.url(host, Self.port, path) }

    private func encrypted() async -> Bool {
        await BrandHTTP.call(url("nrc/sdd_0.xml")).body?.contains("X_GetEncryptSessionId") == true
    }

    func showPin() async throws -> Bool {
        guard await encrypted() else {
            DebugLog.add("Panasonic: no pairing needed (older set)")
            return false
        }
        let reply = await soap(Self.nrc, Self.network, "X_DisplayPinCode", "<X_DeviceName>GoatRemote</X_DeviceName>", element: "u", plain: true)
        guard reply.status == 200 else { throw RemoteLink.Failure.unreachable(Self.soapError(reply) ?? "HTTP \(reply.status)") }
        guard let key = TinyXML.tag(reply.body ?? "", "X_ChallengeKey"), let data = Data(base64Encoded: key), data.count >= 16 else {
            throw RemoteLink.Failure.unreachable("no challenge")
        }
        challenge = [UInt8](data.prefix(16))
        return true
    }

    func sendPin(_ pin: String) async throws {
        guard let iv = challenge else { throw RemoteLink.Failure.unreachable("no pairing started") }
        let keys = VieraCrypto.pinKeys(iv)
        let info = VieraCrypto.encrypt("<X_PinCode>\(pin)</X_PinCode>", keys)
        let reply = await soap(Self.nrc, Self.network, "X_RequestAuth", "<X_AuthInfo>\(info)</X_AuthInfo>", element: "u", plain: true)
        guard reply.status == 200, let result = TinyXML.tag(reply.body ?? "", "X_AuthResult") else {
            DebugLog.add("Panasonic: pairing refused (\(Self.soapError(reply) ?? "HTTP \(reply.status)"))")
            throw WrongPIN()
        }
        let data = VieraCrypto.decrypt(result, keys)
        guard let id = TinyXML.tag(data, "X_ApplicationId"), let key = TinyXML.tag(data, "X_Keyword") else { throw WrongPIN() }
        appID = id
        keyword = key
    }

    override func connect() async throws {
        if let id = appID, let key = keyword {
            guard let keys = VieraCrypto.sessionKeys(key) else { throw RemoteLink.Failure.notPaired }
            let info = VieraCrypto.encrypt("<X_ApplicationId>\(id)</X_ApplicationId>", keys)
            let reply = await soap(Self.nrc, Self.network, "X_GetEncryptSessionId",
                                   "<X_ApplicationId>\(id)</X_ApplicationId><X_EncInfo>\(info)</X_EncInfo>", element: "u", plain: true)
            switch reply.status {
            case 200: break
            case 0: throw RemoteLink.Failure.unreachable("no answer on \(Self.port)")
            default: throw RemoteLink.Failure.notPaired
            }
            guard let result = TinyXML.tag(reply.body ?? "", "X_EncResult"),
                  let sid = TinyXML.tag(VieraCrypto.decrypt(result, keys), "X_SessionId") else { throw RemoteLink.Failure.notPaired }
            sessionID = sid
            session = keys
            sequence = 1
        } else {
            if await encrypted() { throw RemoteLink.Failure.notPaired }
            if await volume() == nil { throw RemoteLink.Failure.unreachable("no answer on \(Self.port)") }
        }
        setState {
            $0.vendor = "Panasonic"
            $0.volumeControl = true
            $0.isOn = true
        }
        DebugLog.add("Panasonic: connected\(session != nil ? " (encrypted)" : "")")
        Task { [weak self] in await self?.loadApps() }
        watcher = Task { [weak self] in await self?.watch() }
    }

    private func volume() async -> Int? {
        let reply = await soap(Self.dmr, Self.rendering, "GetVolume", "<InstanceID>0</InstanceID><Channel>Master</Channel>", plain: true, timeout: 3)
        return reply.status == 200 ? TinyXML.tag(reply.body ?? "", "CurrentVolume").flatMap { Int($0) } : nil
    }

    private func watch() async {
        var failures = 0
        while !closed, !Task.isCancelled {
            try? await Task.sleep(nanoseconds: Self.watchSeconds * 1_000_000_000)
            guard !closed else { return }
            guard let volume = await volume() else {
                failures += 1
                if failures >= 3 { return dropped("no answer for \(failures * Int(Self.watchSeconds)) s") }
                continue
            }
            failures = 0
            let mute = await soap(Self.dmr, Self.rendering, "GetMute", "<InstanceID>0</InstanceID><Channel>Master</Channel>", plain: true, timeout: 3)
            let muted = TinyXML.tag(mute.body ?? "", "CurrentMute").map { $0 != "0" }
            setState {
                $0.volume = volume
                $0.maxVolume = 100
                $0.muted = muted
            }
        }
    }

    /// "vc_app" entries: product_id=<16 characters>'<name>'.
    private func loadApps() async {
        guard let body = await soap(Self.nrc, Self.network, "X_GetAppList", "").body else { return }
        let pattern = try! NSRegularExpression(pattern: "product_id=([0-9A-Fa-f]+)(?:&apos;|')([^&'<]*)")
        let ns = body as NSString
        var seen = Set<String>()
        var found: [TVApp] = []
        for match in pattern.matches(in: body, range: NSRange(location: 0, length: ns.length)) {
            let id = ns.substring(with: match.range(at: 1))
            guard seen.insert(id).inserted else { continue }
            let name = TinyXML.unescape(ns.substring(with: match.range(at: 2)))
            found.append(TVApp(package: id, label: name.isEmpty ? id : name, banner: true, color: nil))
        }
        apps(found.sorted { $0.label.lowercased() < $1.label.lowercased() })
    }

    override func key(_ key: Key, _ direction: KeyDirection) {
        guard direction != .endLong else { return }
        guard var name = BrandKeys.panasonic(key) else { return DebugLog.add("Panasonic: no key for \(key)") }
        if key == .playPause {
            playing.toggle()
            if !playing { name = "NRC_PAUSE-ONOFF" }
        }
        queue { [weak self] in
            guard let self else { return }
            let reply = await self.soap(Self.nrc, Self.network, "X_SendKey", "<X_KeyEvent>\(name)</X_KeyEvent>", timeout: 3)
            if reply.status != 200 { DebugLog.add("Panasonic: key \(name) → HTTP \(reply.status)") }
        }
    }

    override func text(_ text: String) {
        DebugLog.add("Panasonic: no typing on this TV")
    }

    override func openApp(_ id: String) {
        queue { [weak self] in
            _ = await self?.soap(Self.nrc, Self.network, "X_LaunchApp",
                                 "<X_AppType>vc_app</X_AppType><X_LaunchKeyword>product_id=\(id)</X_LaunchKeyword>")
        }
    }

    /// One SOAP call. With a session (encrypted sets), the network remote's commands go inside X_EncryptedCommand and
    /// their answer comes back encrypted; [plain] calls (pairing, volume) go as they are.
    private func soap(_ path: String, _ urn: String, _ action: String, _ params: String, element: String = "m", plain: Bool = false,
                      timeout: TimeInterval = 5) async -> BrandHTTP.Reply {
        await calls.run { [self] in
            var name = action
            var body = params
            var tag = element
            var keys: VieraCrypto.Session?
            if !plain, urn == Self.network, let session, let sessionID {
                keys = session
                sequence += 1
                let inner = "<X_SessionId>\(sessionID)</X_SessionId><X_SequenceNumber>\(String(format: "%08d", sequence))</X_SequenceNumber>"
                    + "<X_OriginalCommand><u:\(action) xmlns:u=\"urn:\(urn)\">\(params)</u:\(action)></X_OriginalCommand>"
                name = "X_EncryptedCommand"
                body = "<X_ApplicationId>\(appID ?? "")</X_ApplicationId><X_EncInfo>\(VieraCrypto.encrypt(inner, session))</X_EncInfo>"
                tag = "u"
            }
            let envelope = #"<?xml version="1.0" encoding="utf-8"?>"#
                + #"<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">"#
                + "<s:Body><\(tag):\(name) xmlns:\(tag)=\"urn:\(urn)\">\(body)</\(tag):\(name)></s:Body></s:Envelope>"
            let reply = await BrandHTTP.call(url(path), method: "POST", body: envelope,
                                             headers: ["Content-Type": "text/xml; charset=utf-8", "SOAPACTION": "\"urn:\(urn)#\(name)\""],
                                             timeout: timeout)
            guard let keys else { return reply }
            if reply.status != 200 {
                sequence -= 1
                return reply
            }
            guard let result = TinyXML.tag(reply.body ?? "", "X_EncResult") else { return reply }
            return BrandHTTP.Reply(status: 200, body: VieraCrypto.decrypt(result, keys), headers: reply.headers)
        }
    }

    private static func soapError(_ reply: BrandHTTP.Reply) -> String? {
        let body = reply.body ?? ""
        return TinyXML.tag(body, "errorDescription") ?? TinyXML.tag(body, "errorCode")
    }

    override func closeConnection() {
        watcher?.cancel()
    }
}

/// Runs async jobs one after another (an async mutex): each waits for the one before it to finish.
actor SerialCalls {
    private var last: Task<Void, Never>?

    func run<T: Sendable>(_ job: @escaping @Sendable () async -> T) async -> T {
        let previous = last
        let task = Task<T, Never> {
            await previous?.value
            return await job()
        }
        last = Task { _ = await task.value }
        return await task.value
    }
}
