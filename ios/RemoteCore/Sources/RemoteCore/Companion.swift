import Foundation

/// GoatLauncher as the TV's companion: what its commands answer (GoatLauncher RemoteCommands; at home on port 6470
/// as POST /command/<name>, away through the account). The same as Android (ui/TvPanel.kt).
public struct TVStatus: Sendable, Equatable {
    public var app: String?
    public var label: String?
    public var channel: String?
    public var programme: String?
    public var previousApp: String?
    public var previousLabel: String?
    public var sleepAt: Int64?
    public var pin: Bool
    public var mac: String?

    public init(_ o: [String: Any]) {
        func text(_ any: Any?) -> String? { (any as? String).flatMap { $0.isEmpty ? nil : $0 } }
        app = text(o["app"])
        label = text(o["label"])
        channel = text(o["channel"])
        programme = text(o["programme"])
        let previous = o["previous"] as? [String: Any]
        previousApp = text(previous?["app"])
        previousLabel = text(previous?["label"])
        sleepAt = (o["sleep_at"] as? NSNumber)?.int64Value.flatMapPositive
        pin = (o["pin"] as? Bool) ?? false
        mac = text(o["mac"])
    }
}

/// One card of the TV's "Continue watching" row.
public struct ContinueItem: Sendable, Identifiable, Equatable {
    public let id: String
    public let title: String
    public let subtitle: String?
    public let app: String?
    public let progress: Double?
    public let remainingMin: Int?
    public let image: Bool
    public let channel: Bool

    public static func parse(_ o: [String: Any]) -> [ContinueItem] {
        func text(_ any: Any?) -> String? { (any as? String).flatMap { $0.isEmpty ? nil : $0 } }
        return ((o["items"] as? [Any]) ?? []).compactMap { any in
            guard let i = any as? [String: Any], let id = text(i["id"]), let title = text(i["title"]) else { return nil }
            return ContinueItem(id: id, title: title, subtitle: text(i["subtitle"]), app: text(i["app"]),
                                progress: (i["progress"] as? NSNumber).map { min(max($0.doubleValue, 0), 1) },
                                remainingMin: (i["remaining_min"] as? NSNumber)?.intValue,
                                image: (i["image"] as? Bool) ?? false, channel: (i["channel"] as? Bool) ?? false)
        }
    }
}

/// Today's screen time and the parental lock.
public struct FamilyState: Sendable, Equatable {
    public var pin: Bool
    public var usedMin: Int
    public var limitMin: Int?
    public var lockedNow: Bool
    public var timeUp: Bool

    public init(_ o: [String: Any]) {
        pin = (o["pin"] as? Bool) ?? false
        usedMin = (o["used_min"] as? NSNumber)?.intValue ?? 0
        limitMin = (o["limit_min"] as? NSNumber)?.intValue
        lockedNow = (o["locked_now"] as? Bool) ?? false
        timeUp = (o["time_up"] as? Bool) ?? false
    }
}

/// The first http(s) link in shared text ("Title https://…", or only the link).
public enum ShareLinks {
    public static func find(_ text: String?) -> String? {
        guard let text, let range = text.range(of: #"https?://[^\s<>"]+"#, options: [.regularExpression, .caseInsensitive]) else { return nil }
        let link = String(text[range]).trimmingCharacters(in: CharacterSet(charactersIn: ".,)]!?;:"))
        return link.count <= 2048 ? link : nil
    }
}

/// Wake-on-LAN: the "magic packet" (six 0xFF, then the TV's address 16 times).
public enum WakeOnLan {
    public static func isMac(_ text: String?) -> Bool {
        guard let text, text.range(of: #"^[0-9a-fA-F]{2}([:-][0-9a-fA-F]{2}){5}$"#, options: .regularExpression) != nil else { return false }
        let normal = text.lowercased().replacingOccurrences(of: "-", with: ":")
        return !["00:00:00:00:00:00", "02:00:00:00:00:00", "ff:ff:ff:ff:ff:ff"].contains(normal)
    }

    public static func packet(_ mac: String) -> [UInt8]? {
        guard isMac(mac) else { return nil }
        let address = mac.split(whereSeparator: { $0 == ":" || $0 == "-" }).compactMap { UInt8($0, radix: 16) }
        return [UInt8](repeating: 0xFF, count: 6) + (0..<16).flatMap { _ in address }
    }
}

/// "1 h 20 min", "1 h" or "20 min".
public func minutesText(_ min: Int) -> String {
    if min >= 60, min % 60 == 0 { return Strings.format("{0} h", "{0} h", min / 60) }
    return min >= 60 ? Strings.format("{0} h {1} min", "{0} h {1} min", min / 60, min % 60) : Strings.format("{0} min", "{0} min", min)
}

private extension Int64 {
    var flatMapPositive: Int64? { self > 0 ? self : nil }
}
