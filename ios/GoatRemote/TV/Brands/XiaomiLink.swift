import Foundation
import RemoteCore

/// Older Xiaomi TVs and boxes with PatchWall (the ones without Google TV) over Xiaomi's own remote service: plain
/// HTTP on port 6095, no pairing (pymitv, mireco). The newer ones are Google TVs and are paired as Android TVs. The
/// same as Android's XiaomiLink.
final class XiaomiLink: BrandLink, @unchecked Sendable {
    static let port = 6095
    private static let watchSeconds: UInt64 = 4

    private let host: String
    private var typed = ""
    private var watcher: Task<Void, Never>?

    init(tv: SavedTV) {
        host = tv.host
        super.init(name: "Xiaomi")
    }

    private func url(_ path: String) -> URL? { BrandHTTP.url(host, Self.port, path) }

    private static func encoded(_ s: String) -> String { s.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? s }

    override func connect() async throws {
        let alive = await BrandHTTP.call(url("request?action=isalive"), timeout: 4)
        guard alive.status == 200 else {
            throw RemoteLink.Failure.unreachable(alive.status == 0 ? "no answer on \(Self.port)" : "HTTP \(alive.status)")
        }
        setState {
            $0.vendor = "Xiaomi"
            $0.isOn = true
            $0.volumeControl = true
        }
        DebugLog.add("Xiaomi: connected")
        Task { [weak self] in await self?.loadApps() }
        watcher = Task { [weak self] in await self?.watch() }
    }

    private func watch() async {
        var failures = 0
        while !closed, !Task.isCancelled {
            try? await Task.sleep(nanoseconds: Self.watchSeconds * 1_000_000_000)
            guard !closed else { return }
            let reply = await BrandHTTP.call(url("general?action=getVolum"))
            guard reply.status == 200 else {
                failures += 1
                if failures >= 3 { return dropped("no answer for \(failures * Int(Self.watchSeconds)) s") }
                continue
            }
            failures = 0
            // {"data": "{\"volum\": 12, …}"}: the data is JSON inside a string.
            var data = LooseJSON.value(reply.json, "data")
            if let text = data as? String { data = try? JSONSerialization.jsonObject(with: Data(text.utf8)) }
            if let volume = LooseJSON.int(data, "volum"), volume >= 0 {
                setState {
                    $0.volume = volume
                    $0.maxVolume = 100
                }
            }
        }
    }

    /// The installed apps: objects with a package name and a name, wherever the answer puts them.
    private func loadApps() async {
        guard let body = await BrandHTTP.call(url("controller?action=getinstalledapp&count=999&changeIcon=1"), timeout: 5,
                                              limit: 2 * 1024 * 1024).body else { return }
        var found: [TVApp] = []
        func walk(_ node: Any?) {
            switch node {
            case let dict as [String: Any]:
                if let pkg = LooseJSON.string(dict, "PackageName") {
                    found.append(TVApp(package: pkg, label: LooseJSON.string(dict, "AppName") ?? LooseJSON.string(dict, "name") ?? pkg,
                                       banner: true, color: nil))
                } else {
                    dict.values.forEach(walk)
                }
            case let list as [Any]: list.forEach(walk)
            case let text as String where text.hasPrefix("{") || text.hasPrefix("["):
                walk(try? JSONSerialization.jsonObject(with: Data(text.utf8)))
            default: break
            }
        }
        walk(try? JSONSerialization.jsonObject(with: Data(body.utf8)))
        var seen = Set<String>()
        apps(found.filter { seen.insert($0.package).inserted }.sorted { $0.label.lowercased() < $1.label.lowercased() })
    }

    override func key(_ key: Key, _ direction: KeyDirection) {
        guard direction != .endLong else { return }
        guard let name = BrandKeys.xiaomi(key) else { return DebugLog.add("Xiaomi: no key for \(key)") }
        send(name)
    }

    override func startTyping() {
        typed = ""
    }

    /// Each new letter as its own key (the service takes a character as a key code); it has no delete.
    override func text(_ text: String) {
        let edit = BrandText.edit(sent: typed, wanted: text)
        typed = text
        if edit.deletes > 0 { DebugLog.add("Xiaomi: can't delete on this TV") }
        for scalar in edit.insert.unicodeScalars { send(String(scalar)) }
    }

    private func send(_ code: String) {
        let url = url("controller?action=keyevent&keycode=" + Self.encoded(code))
        queue {
            let reply = await BrandHTTP.call(url)
            if reply.status != 200 { DebugLog.add("Xiaomi: key \(code) → HTTP \(reply.status)") }
        }
    }

    override func openApp(_ id: String) {
        let url = url("controller?action=startapp&type=packagename&packagename=" + Self.encoded(id))
        queue { _ = await BrandHTTP.call(url, timeout: 4) }
    }

    override func closeConnection() {
        watcher?.cancel()
    }
}
