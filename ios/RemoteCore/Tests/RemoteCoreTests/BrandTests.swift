import Foundation
@testable import RemoteCore

/// The other brands: the key names (the same as Android's, contracts/brand-keys.json), typing, the scan's addresses
/// and the small XML answers. The same as Android's BrandsTest.
extension CoreTests {
    static let brands: [(String, () throws -> Void)] = [
        ("brandKeys", brandKeys),
        ("brandKeysContract", brandKeysContract),
        ("brandText", brandText),
        ("brandHosts", brandHosts),
        ("brandHome", brandHome),
        ("brandKinds", brandKinds),
        ("tinyXML", tinyXML),
    ]

    static func brandKeys() throws {
        try expect(BrandKeys.roku(.center), "Select")
        try expect(BrandKeys.roku(.num7), "Lit_7")
        try expect(BrandKeys.samsung(.volumeUp), "KEY_VOLUP")
        try expect(BrandKeys.samsung(.num0), "KEY_0")
        try expect(BrandKeys.lg(.center), "ENTER")
        try expect(BrandKeys.lg(.num9), "9")
        try expect(BrandKeys.lg(.input), nil)
        try expect(BrandKeys.samsung(.delete), nil)
    }

    static func brandKeysContract() throws {
        let json = try Contracts.object("brand-keys.json")
        let tables: [(String, (Key) -> String?)] = [
            ("roku", BrandKeys.roku), ("samsung", BrandKeys.samsung), ("lg", BrandKeys.lg), ("vizio", BrandKeys.vizio),
            ("philips", BrandKeys.philips), ("panasonic", BrandKeys.panasonic), ("xiaomi", BrandKeys.xiaomi), ("fireTv", BrandKeys.fireTV),
        ]
        for (brand, table) in tables {
            guard let expected = json[brand] as? [String: String] else { throw Failed(description: "brand-keys.json sem \(brand)") }
            for key in Key.allCases where table(key) != expected["\(key)"] {
                throw Failed(description: "\(brand) \(key): \(table(key) ?? "nil") != \(expected["\(key)"] ?? "nil")")
            }
        }
    }

    static func brandText() throws {
        try expect(BrandText.edit(sent: "", wanted: "abc"), BrandText.Edit(deletes: 0, insert: "abc"))
        try expect(BrandText.edit(sent: "abc", wanted: "abd"), BrandText.Edit(deletes: 1, insert: "d"))
        try expect(BrandText.edit(sent: "abc", wanted: "a"), BrandText.Edit(deletes: 2, insert: ""))
        try expect(BrandText.edit(sent: "a😀", wanted: "a"), BrandText.Edit(deletes: 1, insert: ""))
    }

    static func brandHosts() throws {
        let hosts = BrandScanHosts.hosts(ip: "192.168.1.20", prefix: 24)
        try expect(hosts.count, 253)
        try expect(hosts.first, "192.168.1.1")
        try expect(hosts.last, "192.168.1.254")
        try expect(hosts.contains("192.168.1.20"), false)
        try expect(BrandScanHosts.hosts(ip: "10.0.5.9", prefix: 16).count, 253)
        try expect(BrandScanHosts.hosts(ip: "10.0.0.1", prefix: 30), ["10.0.0.2"])
        try expect(BrandScanHosts.hosts(ip: "nope", prefix: 24), [])
        try expect(BrandScanHosts.prefix(netmask: "255.255.255.0"), 24)
    }

    /// Which of the iPhone's own addresses are on a home network, whatever its interface is called.
    static func brandHome() throws {
        let itself = OwnAddress(interface: "lo0", ip: "127.0.0.1", prefix: 8, shared: false)
        let mobile = OwnAddress(interface: "pdp_ip0", ip: "10.31.7.4", prefix: 32, shared: false)
        let vpn = OwnAddress(interface: "utun4", ip: "10.8.0.2", prefix: 24, shared: false)
        let cable = OwnAddress(interface: "en2", ip: "169.254.17.8", prefix: 16, shared: true)
        let wifi = OwnAddress(interface: "en2", ip: "192.168.1.20", prefix: 24, shared: true)
        try expect(BrandScanHosts.home([itself, mobile, vpn, wifi]), [wifi])
        try expect(BrandScanHosts.home([itself, mobile, vpn, cable]), [])
        try expect(BrandScanHosts.home([]), [])
        // What the diagnostics log says about each: the size of its network, and the reserved one of a phone without IPv4.
        try expect(wifi.label, "en2 /24")
        try expect(OwnAddress(interface: "en2", ip: "192.0.0.2", prefix: 29, shared: true).label, "en2 /29 (IPv6 only)")
        // Wi-Fi and a cable on the same network: each address is asked once, and never the iPhone's own two.
        let wired = OwnAddress(interface: "en5", ip: "192.168.1.30", prefix: 24, shared: true)
        let hosts = BrandScanHosts.hosts([wifi, wired])
        try expect(hosts.count, 252)
        try expect(Set(hosts).count, 252)
        try expect(hosts.contains("192.168.1.20") || hosts.contains("192.168.1.30"), false)
    }

    static func brandKinds() throws {
        try expect(TVKind.fromSaved(nil), .android)
        try expect(TVKind.fromSaved("hologram"), .android)
        try expect(TVKind.fromSaved("lg"), .lg)
        try expect(TVKind.fromSaved("firetv"), .fireTV)
        try expect(TVKind.vizio.usesPin && !TVKind.xiaomi.usesPin && !TVKind.android.usesPin, true)
        let tv = SavedTV(id: "samsung:abc", name: "Samsung", host: "192.168.1.9", kind: .samsung)
        let back = try JSONDecoder().decode(SavedTV.self, from: JSONEncoder().encode(tv))
        try expect(back, tv)
        let unknown = #"{"id":"x","name":"x","host":"1.2.3.4","kind":"hologram"}"#
        try expect(try JSONDecoder().decode(SavedTV.self, from: Data(unknown.utf8)).kind, .android)
    }

    static func tinyXML() throws {
        let info = "<device-info><user-device-name>Sala &amp; Co</user-device-name><model-name>Roku Ultra</model-name></device-info>"
        try expect(TinyXML.tag(info, "user-device-name"), "Sala & Co")
        try expect(TinyXML.attribute("<active-app><app id=\"12\" type=\"appl\">Netflix</app></active-app>", element: "app", attribute: "id"), "12")
        let apps = TinyXML.elements("<apps><app id=\"12\" type=\"appl\">Netflix</app><app id=\"837\">YouTube</app></apps>", "app")
        try expect(apps.map { $0.attributes["id"] ?? "" }, ["12", "837"])
        try expect(apps.map(\.text), ["Netflix", "YouTube"])
    }
}
