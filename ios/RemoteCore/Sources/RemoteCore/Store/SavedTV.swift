import Foundation

/// Android TV / Google TV (protocolo da app Google TV), Apple TV (protocolo Companion), or a TV of another brand, each
/// with its own protocol on the home network (TV/Brands in the app).
public enum TVKind: String, Codable, CaseIterable, Sendable {
    case android, apple, roku, samsung, lg, vizio, philips, panasonic, xiaomi
    case fireTV = "firetv"

    /// A TV of another brand (not Android TV, not Apple TV): no GoatLauncher, GoatTV or app links.
    public var isBrand: Bool { self != .android && self != .apple }

    /// Paired by typing the PIN the TV shows (Apple TV, VIZIO, Philips, Panasonic, Fire TV); Android TV shows a code.
    public var usesPin: Bool { [.apple, .vizio, .philips, .panasonic, .fireTV].contains(self) }

    /// The brand's name, shown under the TV in the lists (the same as on Android).
    public var label: String {
        switch self {
        case .android: return "Android TV · Google TV"
        case .apple: return "Apple TV"
        case .roku: return "Roku"
        case .samsung: return "Samsung"
        case .lg: return "LG webOS"
        case .vizio: return "VIZIO SmartCast"
        case .philips: return "Philips"
        case .panasonic: return "Panasonic VIERA"
        case .xiaomi: return "Xiaomi"
        case .fireTV: return "Fire TV"
        }
    }

    /// TVs saved before there were other kinds have no "kind"; a kind from a newer app is read as Android TV too,
    /// rather than losing every saved TV.
    public static func fromSaved(_ value: String?) -> TVKind {
        value.flatMap(TVKind.init(rawValue:)) ?? .android
    }
}

/// Uma TV guardada (emparelhada). [id] é o nome com que se anuncia na rede ("apple:" + nome nas Apple TV), ou o IP
/// se foi juntada à mão. Fica em UserDefaults "tvs" (contracts/persisted/ios/tvs.json): os nomes dos campos não mudam.
public struct SavedTV: Codable, Identifiable, Hashable, Sendable {
    public var id: String
    public var name: String
    public var host: String
    public var kind: TVKind = .android
    /// A porta do comando, se não for a de sempre (a Apple TV escolhe uma).
    public var port: UInt16?
    /// O SHA-256 do certificado do comando da TV (Android TV), guardado na primeira ligação depois de emparelhar.
    public var certificate: String?
    /// A identidade com que foi emparelhada, se não for a deste iPhone (TV partilhada pela conta; ver Identity).
    public var identity: String?

    public init(id: String, name: String, host: String, kind: TVKind = .android, port: UInt16? = nil, certificate: String? = nil,
                identity: String? = nil) {
        self.id = id
        self.name = name
        self.host = host
        self.kind = kind
        self.port = port
        self.certificate = certificate
        self.identity = identity
    }

    // As TVs guardadas antes de haver Apple TV não têm "kind".
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        name = try c.decode(String.self, forKey: .name)
        host = try c.decode(String.self, forKey: .host)
        kind = TVKind.fromSaved(try c.decodeIfPresent(String.self, forKey: .kind))
        port = try c.decodeIfPresent(UInt16.self, forKey: .port)
        certificate = try c.decodeIfPresent(String.self, forKey: .certificate)
        identity = try c.decodeIfPresent(String.self, forKey: .identity)
    }

    /// A mesma TV num endereço novo (visto na procura), ou nil se não mudou. Só a Apple TV guarda a porta: a da Android
    /// TV é sempre a mesma. O certificado fica: continua a ser a mesma TV.
    public static func moved(_ tv: SavedTV, host: String, port: UInt16?) -> SavedTV? {
        let newPort = tv.kind == .apple ? port ?? tv.port : tv.port
        guard !host.isEmpty, host != tv.host || newPort != tv.port else { return nil }
        var moved = tv
        moved.host = host
        moved.port = newPort
        return moved
    }
}
