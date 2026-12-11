import Foundation
import RemoteCore

/// O GoatLauncher de uma TV (porta 6470; contracts/launcher-6470): os pedidos, sem decidir nada. O que fazer com
/// cada resposta fica com quem chama (o volume, por exemplo, decide-se em LauncherVolume).
struct LauncherApi {
    let host: String

    private func url(_ path: String) -> URL? { LanHttp.url(host, LauncherApps.port, path) }

    /// GET /apps: a lista, ou nil se não respondeu com uma (sem launcher, ou ainda a arrancar).
    func apps() async -> [TVApp]? {
        guard let url = url("apps") else { return nil }
        guard let body = await LanHttp.get(url, timeout: 4, limit: LauncherApps.maxBytes).body else { return nil }
        return try? LauncherApps.parse(body)
    }

    /// POST /open/<pacote>: o estado HTTP (0 sem resposta, ou nil se o endereço não dá um URL).
    func open(_ package: String) async -> Int? {
        guard let url = url("open/\(package)") else { return nil }
        let r = await LanHttp.post(url, timeout: 3)
        if r.refused { DebugLog.add("Open via launcher: connection refused") }
        if let error = r.error { DebugLog.add("Open via launcher failed: \(error.localizedDescription)") }
        return r.status
    }

    /// POST /volume/…: o estado HTTP e se a ligação foi recusada. Um endereço que não dá um URL conta como recusa (o
    /// launcher não se alcança).
    func volume(_ what: String) async -> (status: Int, refused: Bool) {
        guard let url = url("volume/\(what)") else { return (0, true) }
        let r = await LanHttp.post(url, timeout: 3)
        if let error = r.error { DebugLog.add("Volume via launcher failed: \(error)") }
        return (r.status, r.refused)
    }

    /// O banner (ou ícone) de uma app.
    func iconURL(_ package: String) -> URL? { url("icon/\(package)") }

    /// POST /command/<name>?…: a GoatRemote command (GoatLauncher RemoteCommands). JSON
    /// or a JPEG; a 409 is the TV's reason; a 404 an older launcher ("update_launcher"); no answer "tv_offline".
    func command(_ name: String, _ args: [String: String] = [:]) async -> TVReply {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        let query = args.sorted { $0.key < $1.key }.map { k, v in
            (k.addingPercentEncoding(withAllowedCharacters: allowed) ?? "") + "=" + (v.addingPercentEncoding(withAllowedCharacters: allowed) ?? "")
        }.joined(separator: "&")
        guard let url = url("command/\(name)" + (query.isEmpty ? "" : "?\(query)")) else { return .failed("tv_offline") }
        let r = await LanHttp.postReading(url, timeout: 15, limit: LauncherApps.maxBytes)
        switch r.status {
        case 200:
            guard let body = r.body else { return .failed("empty") }
            if r.type?.hasPrefix("image/") == true { return .image(body) }
            guard let json = (try? JSONSerialization.jsonObject(with: body)) as? [String: Any] else { return .failed("bad_result") }
            return .json(json)
        case 409:
            let reason = r.body.map { String(decoding: $0, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
            return .failed(reason.range(of: "^[a-z0-9_]{1,32}$", options: .regularExpression) != nil ? reason : "failed")
        case 404: return .failed("update_launcher")
        case 0: return .failed("tv_offline")
        default: return .failed("http_\(r.status)")
        }
    }
}

/// The TV's network address that GoatLauncher reports ("mac.<id>"), for Wake-on-LAN.
enum MacMemory {
    static func get(_ tvID: String) -> String? { UserDefaults.standard.string(forKey: StoreKeys.perTV(StoreKeys.mac, tvID)) }

    static func set(_ tvID: String, _ mac: String?) {
        guard WakeOnLan.isMac(mac), get(tvID) != mac else { return }
        UserDefaults.standard.set(mac, forKey: StoreKeys.perTV(StoreKeys.mac, tvID))
        DebugLog.add("Saved the TV's network address for Wake-on-LAN")
    }

    /// Sends the magic packet to the TV's last address (ports 9 and 7). iOS only lets apps broadcast with an entitlement
    /// Apple grants on request, so this goes straight to the TV: it works while the router still knows where it is.
    static func wake(_ tvID: String, host: String) {
        guard let mac = get(tvID), let packet = WakeOnLan.packet(mac) else { return }
        DispatchQueue.global(qos: .userInitiated).async {
            let fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP)
            guard fd >= 0 else { return }
            defer { close(fd) }
            var sent = false
            for port in [UInt16(9), 7] {
                var addr = sockaddr_in()
                addr.sin_family = sa_family_t(AF_INET)
                addr.sin_port = port.bigEndian
                guard inet_pton(AF_INET, host, &addr.sin_addr) == 1 else { return }
                let n = withUnsafePointer(to: &addr) { ptr in
                    ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sendto(fd, packet, packet.count, 0, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
                }
                if n == packet.count { sent = true }
            }
            DebugLog.add(sent ? "Wake-on-LAN sent" : "Wake-on-LAN couldn't be sent")
        }
    }
}

/// O que se sabe do GoatLauncher de cada TV ("launcher.<id>"): true se já respondeu, false se se viu que não há, nil
/// enquanto não se sabe. É disto que depende mandar ou não o volume como tecla (ver LauncherVolume.outcome).
enum LauncherMemory {
    static func known(_ tvID: String) -> Bool? {
        UserDefaults.standard.object(forKey: StoreKeys.perTV(StoreKeys.launcher, tvID)) as? Bool
    }

    static func set(_ tvID: String, _ value: Bool) {
        UserDefaults.standard.set(value, forKey: StoreKeys.perTV(StoreKeys.launcher, tvID))
    }
}

/// Se uma TV aceita links market:// ("appLinks.<id>"): false depois de fechar a ligação logo a seguir a um (ver
/// AppLinks), sem nada enquanto não se sabe.
enum AppLinkMemory {
    static func refuses(_ tvID: String) -> Bool {
        (UserDefaults.standard.object(forKey: StoreKeys.perTV(StoreKeys.appLinks, tvID)) as? Bool) == false
    }

    static func setRefused(_ tvID: String) {
        UserDefaults.standard.set(false, forKey: StoreKeys.perTV(StoreKeys.appLinks, tvID))
    }
}

/// GoatLauncher's answer to a phone command (POST /command/<name>).
enum TVReply {
    case json([String: Any])
    case image(Data)
    /// The TV answered that it couldn't (its reason), or the request didn't arrive.
    case failed(String)
}
