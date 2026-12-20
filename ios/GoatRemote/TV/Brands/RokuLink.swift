import Foundation
import RemoteCore

/// A Roku (sticks, boxes and Roku TVs) over its External Control Protocol: plain HTTP on port 8060, no pairing. The
/// Roku must allow it: Settings → System → Advanced system settings → Control by mobile apps (on by default). The same
/// as Android's RokuLink.
final class RokuLink: BrandLink, @unchecked Sendable {
    static let port = 8060
    private static let watchSeconds: UInt64 = 3

    private let host: String
    private var typed = ""
    private var watcher: Task<Void, Never>?

    init(tv: SavedTV) {
        host = tv.host
        super.init(name: "Roku")
    }

    private func url(_ path: String) -> URL? { BrandHTTP.url(host, Self.port, path) }

    override func connect() async throws {
        let info = await BrandHTTP.call(url("query/device-info"), timeout: 4)
        switch info.status {
        case 200: break
        case 403: throw RemoteLink.Failure.unreachable(Strings.rokuAllowControl)
        case 0: throw RemoteLink.Failure.unreachable("no answer on \(Self.port)")
        default: throw RemoteLink.Failure.unreachable("HTTP \(info.status)")
        }
        apply(info.body ?? "")
        DebugLog.add("Roku: connected (\(state.model ?? "?"))")
        watcher = Task { [weak self] in await self?.watch() }
        Task { [weak self] in await self?.loadApps() }
    }

    private func apply(_ info: String) {
        let power = TinyXML.tag(info, "power-mode")
        setState {
            // "PowerOn"; a Roku TV in standby says "DisplayOff", "Ready" or "Headless".
            $0.isOn = power.map { $0 == "PowerOn" }
            $0.model = TinyXML.tag(info, "model-name")
            $0.vendor = TinyXML.tag(info, "vendor-name")
        }
    }

    /// Asks for the open app every few seconds (Roku tells nothing by itself); three misses in a row = gone.
    private func watch() async {
        var failures = 0
        var round = 0
        while !closed, !Task.isCancelled {
            try? await Task.sleep(nanoseconds: Self.watchSeconds * 1_000_000_000)
            guard !closed else { return }
            let app = await BrandHTTP.call(url("query/active-app"))
            guard app.status == 200 else {
                failures += 1
                if failures >= 3 { return dropped("no answer for \(failures * Int(Self.watchSeconds)) s") }
                continue
            }
            failures = 0
            let id = TinyXML.attribute(app.body ?? "", element: "app", attribute: "id")
            setState { $0.currentApp = (id?.isEmpty ?? true) ? nil : id }
            round += 1
            if round % 4 == 0, let body = await BrandHTTP.call(url("query/device-info")).body { apply(body) }
        }
    }

    private func loadApps() async {
        guard let body = await BrandHTTP.call(url("query/apps"), timeout: 4).body else { return }
        let list = TinyXML.elements(body, "app").compactMap { element -> TVApp? in
            guard let id = element.attributes["id"] else { return nil }
            let label = TinyXML.unescape(element.text).trimmingCharacters(in: .whitespaces)
            return TVApp(package: id, label: label.isEmpty ? id : label, banner: true, color: nil)
        }
        apps(list)
    }

    override func iconURL(_ id: String) -> URL? {
        url("query/icon/" + (id.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? id))
    }

    override func key(_ key: Key, _ direction: KeyDirection) {
        guard let name = BrandKeys.roku(key) else { return DebugLog.add("Roku: no key for \(key)") }
        let verb: String
        switch direction {
        case .short: verb = "keypress"
        case .startLong: verb = "keydown"
        case .endLong: verb = "keyup"
        }
        post("\(verb)/\(name)")
    }

    override func text(_ text: String) {
        let edit = BrandText.edit(sent: typed, wanted: text)
        typed = text
        for _ in 0..<edit.deletes { post("keypress/Backspace") }
        for scalar in edit.insert.unicodeScalars {
            let letter = String(scalar).addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
            post("keypress/Lit_" + letter)
        }
    }

    override func startTyping() {
        typed = ""
    }

    override func openApp(_ id: String) {
        post("launch/" + (id.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? id))
    }

    private func post(_ path: String) {
        let url = url(path)
        queue {
            let reply = await BrandHTTP.call(url, method: "POST")
            if !(200...299).contains(reply.status) { DebugLog.add("Roku: \(path) → HTTP \(reply.status)") }
        }
    }

    override func closeConnection() {
        watcher?.cancel()
    }
}
