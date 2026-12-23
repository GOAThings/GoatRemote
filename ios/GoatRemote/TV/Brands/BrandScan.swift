import Foundation
import Network
import RemoteCore

/// Finds the TVs of other brands on the home network. They don't announce themselves the way Android TV and Apple TV
/// do (or only through SSDP, which an iPhone app can't use without a special permission from Apple), so the iPhone asks
/// each address of its own network (a /24 at most) whether one of their ports is open, then asks what answered. The
/// same as Android's BrandScan; it needs the local network permission, like the rest of the search.
enum BrandScan {
    /// The ports that tell a brand, in the order they are asked (VIZIO and Philips have two).
    static let ports: [(Int, TVKind)] = [
        (RokuLink.port, .roku), (SamsungLink.port, .samsung), (LGLink.port, .lg),
        (VizioLink.port, .vizio), (VizioLink.oldPort, .vizio), (PhilipsLink.securePort, .philips), (PhilipsLink.port, .philips),
        (PanasonicLink.port, .panasonic), (XiaomiLink.port, .xiaomi), (FireTVLink.dialPort, .fireTV),
    ]
    /// Addresses asked at the same time, each on all of its ports.
    private static let parallel = PortProbe.limit / ports.count
    private static let probeSeconds: TimeInterval = 0.4

    /// The iPhone's own IPv4 addresses. A network with neighbours has a broadcast address; mobile data and VPNs lead to
    /// one place only.
    static func ownAddresses() -> [OwnAddress] {
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0, let first = list else { return [] }
        defer { freeifaddrs(list) }
        return sequence(first: first, next: { $0.pointee.ifa_next }).compactMap { pointer in
            let entry = pointer.pointee
            guard let addr = entry.ifa_addr, addr.pointee.sa_family == UInt8(AF_INET), let ip = numeric(addr) else { return nil }
            let flags = Int32(bitPattern: entry.ifa_flags)
            // The netmask often comes without its family and with a shortened length, which getnameinfo refuses:
            // its bytes are read as they are, and a /24 is assumed when there are none.
            return OwnAddress(interface: String(cString: entry.ifa_name), ip: ip, prefix: entry.ifa_netmask.flatMap(prefix(of:)) ?? 24,
                              shared: flags & IFF_BROADCAST != 0 && flags & (IFF_LOOPBACK | IFF_POINTOPOINT) == 0)
        }
    }

    /// The home networks to look on. Without one (the iPhone isn't on Wi-Fi) it says so once and waits for it.
    private static func waitForHome(_ onNetwork: (Bool) async -> Void) async -> [OwnAddress] {
        var own = ownAddresses()
        if BrandScanHosts.home(own).isEmpty {
            let names = own.map { $0.interface + ($0.selfAssigned ? " (self-assigned)" : "") }
            DebugLog.add("Brand scan: not on Wi-Fi, IPv4 on \(names.isEmpty ? "no interface" : names.joined(separator: ", "))")
            await onNetwork(false)
        }
        while BrandScanHosts.home(own).isEmpty {
            try? await Task.sleep(nanoseconds: 2_000_000_000)
            if Task.isCancelled { return [] }
            own = ownAddresses()
        }
        await onNetwork(true)
        return BrandScanHosts.home(own)
    }

    /// The prefix of an IPv4 netmask, from the 4 address bytes of its sockaddr_in (bytes past its length are zeros).
    private static func prefix(of mask: UnsafeMutablePointer<sockaddr>) -> Int? {
        let length = Int(mask.pointee.sa_len)
        guard length > 4 else { return nil }
        var bits = 0
        mask.withMemoryRebound(to: UInt8.self, capacity: 8) { bytes in
            for i in 4..<min(length, 8) { bits += bytes[i].nonzeroBitCount }
        }
        return bits > 0 ? bits : nil
    }

    private static func numeric(_ addr: UnsafeMutablePointer<sockaddr>) -> String? {
        var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
        guard getnameinfo(addr, socklen_t(addr.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 else { return nil }
        return String(cString: host)
    }

    /// Asks every address; each TV found goes to [onFound] as soon as it is known. [onNetwork] hears whether there is a
    /// home network to look on.
    static func scan(onNetwork: @escaping @Sendable (Bool) async -> Void, onFound: @escaping @Sendable (FoundTV) async -> Void) async {
        let home = await waitForHome(onNetwork)
        if home.isEmpty { return }
        let hosts = BrandScanHosts.hosts(home)
        DebugLog.add("Brand scan: \(hosts.count) addresses on \(home.map(\.interface).joined(separator: ", "))")
        let found = await withTaskGroup(of: Bool.self, returning: Int.self) { group in
            // In batches of [parallel] addresses: each batch takes the probe time. What answers is asked who it is
            // meanwhile.
            var start = 0
            while start < hosts.count, !Task.isCancelled {
                let batch = hosts[start..<min(start + parallel, hosts.count)]
                start += parallel
                let open = await PortProbe.answering(batch.flatMap { host in ports.map { .init(host: host, port: $0.0) } }, timeout: probeSeconds)
                for (host, targets) in Dictionary(grouping: open, by: \.host) {
                    group.addTask {
                        guard let tv = await identify(host, open: targets.map(\.port)) else { return false }
                        await onFound(tv)
                        return true
                    }
                }
            }
            return await group.reduce(into: 0) { count, isTV in count += isTV ? 1 : 0 }
        }
        DebugLog.add("Brand scan: done, \(found) found")
    }

    /// Which TV it is, by the ports that answered, in the order of [ports].
    private static func identify(_ host: String, open: [Int]) async -> FoundTV? {
        for (port, kind) in ports where open.contains(port) {
            guard let tv = await identify(host, kind, port: port) else { continue }
            DebugLog.add("Brand scan: \(tv.kind) at \(host)")
            return tv
        }
        DebugLog.add("Brand scan: \(host) answers on \(open.sorted().map(String.init).joined(separator: ", ")), not one of these TVs")
        return nil
    }

    /// What is at [host], for an address typed by hand: nil if none of the brands answers.
    static func probe(_ host: String) async -> FoundTV? {
        for (port, kind) in ports {
            if await isOpen(host, port, 1.5), let tv = await identify(host, kind, port: port) { return tv }
        }
        if await isOpen(host, LGLink.securePort, 1.5) { return await identify(host, .lg) }
        return nil
    }

    /// Whether a TCP connection to host:port opens within [timeout].
    static func isOpen(_ host: String, _ port: Int, _ timeout: TimeInterval) async -> Bool {
        guard let nwPort = NWEndpoint.Port(rawValue: UInt16(port)) else { return false }
        let connection = NWConnection(host: NWEndpoint.Host(host), port: nwPort, using: .tcp)
        return await withCheckedContinuation { (cont: CheckedContinuation<Bool, Never>) in
            let lock = NSLock()
            var done = false
            func finish(_ value: Bool) {
                lock.lock()
                let first = !done
                done = true
                lock.unlock()
                guard first else { return }
                connection.cancel()
                cont.resume(returning: value)
            }
            connection.stateUpdateHandler = { state in
                switch state {
                case .ready: finish(true)
                case .failed, .cancelled: finish(false)
                // A closed port on the home network answers at once; "waiting" is the refusal.
                case .waiting: finish(false)
                default: break
                }
            }
            connection.start(queue: .global())
            DispatchQueue.global().asyncAfter(deadline: .now() + timeout) { finish(false) }
        }
    }

    /// Asks what answered on the brand's port; nil when it isn't that brand's TV.
    static func identify(_ host: String, _ kind: TVKind, port: Int = 0) async -> FoundTV? {
        switch kind {
        case .roku:
            guard let info = await BrandHTTP.call(BrandHTTP.url(host, RokuLink.port, "query/device-info"), timeout: 2.5).body,
                  info.contains("<device-info") else { return nil }
            let user = TinyXML.tag(info, "user-device-name").flatMap { $0.isEmpty ? nil : $0 }
            let name = user ?? TinyXML.tag(info, "friendly-device-name") ?? TinyXML.tag(info, "model-name") ?? "Roku"
            return FoundTV(name: name, kind: .roku, host: host, model: TinyXML.tag(info, "model-name"),
                           brandID: TinyXML.tag(info, "serial-number"))
        case .samsung:
            guard let body = await BrandHTTP.call(BrandHTTP.url(host, SamsungLink.port, "api/v2/"), timeout: 2.5).body,
                  let json = (try? JSONSerialization.jsonObject(with: Data(body.utf8))) as? [String: Any] else { return nil }
            let device = json["device"] as? [String: Any]
            var name = (device?["name"] as? String ?? json["name"] as? String ?? "")
            if name.hasPrefix("[TV] ") { name.removeFirst(5) }
            name = name.trimmingCharacters(in: .whitespaces)
            var id = device?["id"] as? String ?? json["id"] as? String
            if let i = id, i.hasPrefix("uuid:") { id = String(i.dropFirst(5)) }
            return FoundTV(name: name.isEmpty ? "Samsung TV" : name, kind: .samsung, host: host,
                           model: device?["modelName"] as? String, brandID: (id?.isEmpty ?? true) ? nil : id)
        case .lg:
            // LG says nothing before it lets the phone in: the port is all there is.
            return FoundTV(name: "LG TV", kind: .lg, host: host)
        case .vizio:
            guard let json = await BrandHTTP.call(BrandHTTP.url(host, port, "state/device/deviceinfo", secure: true), timeout: 2.5,
                                                  insecure: true).json,
                  LooseJSON.value(json, "STATUS") != nil else { return nil }
            let value = LooseJSON.value(LooseJSON.first(json, "ITEMS"), "VALUE")
            let model = LooseJSON.string(value, "MODEL_NAME")
            let serial = LooseJSON.string(LooseJSON.value(value, "SYSTEM_INFO"), "SERIAL_NUMBER")
            return FoundTV(name: LooseJSON.string(value, "NAME") ?? model.map { "VIZIO \($0)" } ?? "VIZIO TV", kind: .vizio, host: host,
                           model: model, brandID: serial, port: port)
        // An Android-based Philips (or Xiaomi) is an Android TV: it is paired as one, not found twice.
        case .philips:
            if await isOpen(host, Int(Pairing.port), probeSeconds) { return nil }
            let secure = port == PhilipsLink.securePort
            guard let json = await BrandHTTP.call(BrandHTTP.url(host, port, "6/system", secure: secure), timeout: 2.5, insecure: true).json,
                  json["api_version"] != nil || json["name"] != nil else { return nil }
            return FoundTV(name: LooseJSON.string(json, "name") ?? "Philips TV", kind: .philips, host: host,
                           model: LooseJSON.string(json, "model"), port: port)
        case .panasonic:
            guard let xml = await BrandHTTP.call(BrandHTTP.url(host, port, "nrc/ddd.xml"), timeout: 2.5).body,
                  xml.range(of: "Panasonic", options: .caseInsensitive) != nil else { return nil }
            let model = TinyXML.tag(xml, "modelName")
            var udn = TinyXML.tag(xml, "UDN")
            if let u = udn, u.hasPrefix("uuid:") { udn = String(u.dropFirst(5)) }
            return FoundTV(name: TinyXML.tag(xml, "friendlyName") ?? model ?? "Panasonic TV", kind: .panasonic, host: host,
                           model: TinyXML.tag(xml, "modelNumber") ?? model, brandID: udn, port: port)
        case .xiaomi:
            if await isOpen(host, Int(Pairing.port), probeSeconds) { return nil }
            let reply = await BrandHTTP.call(BrandHTTP.url(host, port, "request?action=isalive"), timeout: 2.5)
            guard reply.status == 200 else { return nil }
            let data = LooseJSON.value(reply.json, "data")
            return FoundTV(name: LooseJSON.string(data, "devicename") ?? LooseJSON.string(data, "name") ?? "Mi TV", kind: .xiaomi, host: host,
                           port: port)
        // 8009 is also a Chromecast's (TLS): only a Fire TV answers this over plain HTTP.
        case .fireTV:
            guard let body = await BrandHTTP.call(BrandHTTP.url(host, FireTVLink.dialPort, "apps/FireTVRemote"), timeout: 2.5).body,
                  body.contains("FireTVRemote") else { return nil }
            return FoundTV(name: "Fire TV", kind: .fireTV, host: host, port: FireTVLink.port)
        default:
            return nil
        }
    }
}
