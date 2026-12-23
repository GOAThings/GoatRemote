import Foundation

/// The remote's keys in each other brand's own names. A key a brand has no name for is nil: it is left out (and
/// logged), never sent as something else. The same tables as on Android (BrandKeys.kt); contracts/brand-keys.json keeps
/// the two the same.
public enum BrandKeys {
    /// Roku External Control Protocol: POST /keypress/<name>.
    public static func roku(_ key: Key) -> String? {
        switch key {
        case .home: return "Home"
        case .back: return "Back"
        case .up: return "Up"
        case .down: return "Down"
        case .left: return "Left"
        case .right: return "Right"
        case .center: return "Select"
        case .enter: return "Enter"
        case .delete: return "Backspace"
        case .volumeUp: return "VolumeUp"
        case .volumeDown: return "VolumeDown"
        case .mute: return "VolumeMute"
        case .power: return "Power"
        case .wakeup: return "PowerOn"
        case .menu, .info, .settings: return "Info"
        case .search: return "Search"
        case .playPause: return "Play"
        case .rewind, .previous: return "Rev"
        case .fastForward, .next: return "Fwd"
        case .lastChannel: return "InstantReplay"
        case .channelUp: return "ChannelUp"
        case .channelDown: return "ChannelDown"
        case .input: return "InputTuner"
        default: return digit(key).map { "Lit_\($0)" }
        }
    }

    /// Samsung Tizen (ms.remote.control, SendRemoteKey).
    public static func samsung(_ key: Key) -> String? {
        switch key {
        case .home: return "KEY_HOME"
        case .back: return "KEY_RETURN"
        case .up: return "KEY_UP"
        case .down: return "KEY_DOWN"
        case .left: return "KEY_LEFT"
        case .right: return "KEY_RIGHT"
        case .center, .enter: return "KEY_ENTER"
        case .volumeUp: return "KEY_VOLUP"
        case .volumeDown: return "KEY_VOLDOWN"
        case .mute: return "KEY_MUTE"
        case .power: return "KEY_POWER"
        case .menu, .settings: return "KEY_MENU"
        case .info: return "KEY_INFO"
        case .guide: return "KEY_GUIDE"
        case .playPause: return "KEY_PLAY"
        case .stop: return "KEY_STOP"
        case .rewind, .previous: return "KEY_REWIND"
        case .fastForward, .next: return "KEY_FF"
        case .channelUp: return "KEY_CHUP"
        case .channelDown: return "KEY_CHDOWN"
        case .lastChannel: return "KEY_PRECH"
        case .captions: return "KEY_CAPTION"
        case .input: return "KEY_SOURCE"
        default: return digit(key).map { "KEY_\($0)" }
        }
    }

    /// LG webOS: the pointer input socket's buttons ("type:button\nname:<name>").
    public static func lg(_ key: Key) -> String? {
        switch key {
        case .home: return "HOME"
        case .back: return "BACK"
        case .up: return "UP"
        case .down: return "DOWN"
        case .left: return "LEFT"
        case .right: return "RIGHT"
        case .center, .enter: return "ENTER"
        case .volumeUp: return "VOLUMEUP"
        case .volumeDown: return "VOLUMEDOWN"
        case .mute: return "MUTE"
        case .menu, .settings: return "MENU"
        case .info: return "INFO"
        case .guide: return "GUIDE"
        case .playPause: return "PLAY"
        case .stop: return "STOP"
        case .rewind, .previous: return "REWIND"
        case .fastForward, .next: return "FASTFORWARD"
        case .channelUp: return "CHANNELUP"
        case .channelDown: return "CHANNELDOWN"
        case .captions: return "CC"
        default: return digit(key).map { "\($0)" }
        }
    }

    /// VIZIO SmartCast: "codeset,code" for PUT /key_command/. Play/pause is "play"; the link sends pause every other time.
    public static func vizio(_ key: Key) -> String? {
        let name: String?
        switch key {
        case .home: name = "4,15"
        case .back: name = "4,0"
        case .up: name = "3,8"
        case .down: name = "3,0"
        case .left: name = "3,1"
        case .right: name = "3,7"
        case .center, .enter: name = "3,2"
        case .volumeUp: name = "5,1"
        case .volumeDown: name = "5,0"
        case .mute: name = "5,4"
        case .power: name = "11,2"
        case .wakeup: name = "11,1"
        case .menu, .settings: name = "4,8"
        case .info: name = "4,6"
        case .playPause: name = "2,3"
        case .rewind, .previous: name = "2,1"
        case .fastForward, .next: name = "2,0"
        case .channelUp: name = "8,1"
        case .channelDown: name = "8,0"
        case .lastChannel: name = "8,2"
        case .captions: name = "4,4"
        case .input: name = "7,1"
        default: name = nil
        }
        return name
    }

    /// Philips (JointSpace): POST input/key {"key": <name>}.
    public static func philips(_ key: Key) -> String? {
        let name: String?
        switch key {
        case .home: name = "Home"
        case .back: name = "Back"
        case .up: name = "CursorUp"
        case .down: name = "CursorDown"
        case .left: name = "CursorLeft"
        case .right: name = "CursorRight"
        case .center, .enter: name = "Confirm"
        case .volumeUp: name = "VolumeUp"
        case .volumeDown: name = "VolumeDown"
        case .mute: name = "Mute"
        case .power: name = "Standby"
        case .menu: name = "Options"
        case .settings: name = "Adjust"
        case .info: name = "Info"
        case .search: name = "Find"
        case .playPause: name = "PlayPause"
        case .stop: name = "Stop"
        case .rewind: name = "Rewind"
        case .fastForward: name = "FastForward"
        case .previous: name = "Previous"
        case .next: name = "Next"
        case .channelUp: name = "ChannelStepUp"
        case .channelDown: name = "ChannelStepDown"
        case .captions: name = "Subtitle"
        case .input: name = "Source"
        default: name = digit(key).map { "Digit\($0)" }
        }
        return name
    }

    /// Panasonic VIERA: the X_SendKey event. Play/pause is "play"; the link sends pause every other time.
    public static func panasonic(_ key: Key) -> String? {
        let name: String?
        switch key {
        case .home: name = "HOME"
        case .back: name = "RETURN"
        case .up: name = "UP"
        case .down: name = "DOWN"
        case .left: name = "LEFT"
        case .right: name = "RIGHT"
        case .center, .enter: name = "ENTER"
        case .volumeUp: name = "VOLUP"
        case .volumeDown: name = "VOLDOWN"
        case .mute: name = "MUTE"
        case .power: name = "POWER"
        case .menu, .settings: name = "MENU"
        case .info: name = "INFO"
        case .guide: name = "EPG"
        case .playPause: name = "PLAY"
        case .stop: name = "STOP"
        case .rewind: name = "REW"
        case .fastForward: name = "FF"
        case .previous: name = "SKIP_PREV"
        case .next: name = "SKIP_NEXT"
        case .channelUp: name = "CH_UP"
        case .channelDown: name = "CH_DOWN"
        case .lastChannel: name = "R_TUNE"
        case .captions: name = "STTL"
        case .input: name = "CHG_INPUT"
        default: name = digit(key).map { "D\($0)" }
        }
        return name.map { "NRC_\($0)-ONOFF" }
    }

    /// Xiaomi's own remote service (older Mi TVs and Mi Boxes, port 6095): keyevent&keycode=<name>.
    public static func xiaomi(_ key: Key) -> String? {
        let name: String?
        switch key {
        case .home: name = "home"
        case .back: name = "back"
        case .up: name = "up"
        case .down: name = "down"
        case .left: name = "left"
        case .right: name = "right"
        case .center, .enter: name = "enter"
        case .volumeUp: name = "volumeup"
        case .volumeDown: name = "volumedown"
        case .power: name = "power"
        case .menu, .settings: name = "menu"
        default: name = nil
        }
        return name
    }

    /// Fire TV (the official Fire TV app's API): the action of POST /v1/FireTV?action=<name>; "media:" ones go to
    /// /v1/media (play toggles; back/forward start a rewind or fast-forward that play stops).
    public static func fireTV(_ key: Key) -> String? {
        let name: String?
        switch key {
        case .home: name = "home"
        case .back: name = "back"
        case .up: name = "dpad_up"
        case .down: name = "dpad_down"
        case .left: name = "dpad_left"
        case .right: name = "dpad_right"
        case .center, .enter: name = "select"
        case .volumeUp: name = "volume_up"
        case .volumeDown: name = "volume_down"
        case .mute: name = "mute"
        case .power: name = "sleep"
        case .menu, .settings: name = "menu"
        case .guide: name = "epg"
        case .playPause: name = "media:play"
        case .rewind, .previous: name = "media:back"
        case .fastForward, .next: name = "media:forward"
        default: name = nil
        }
        return name
    }

    private static func digit(_ key: Key) -> Int? {
        let n = key.rawValue - Key.num0.rawValue
        return (0...9).contains(n) ? n : nil
    }
}

/// Typing on a TV that only takes "delete one" and "add these letters" (Roku, LG): from what was sent so far to what
/// the phone's text box holds now. The same as on Android (BrandText.kt).
public enum BrandText {
    public struct Edit: Equatable, Sendable {
        public var deletes: Int
        public var insert: String
        public init(deletes: Int, insert: String) {
            self.deletes = deletes
            self.insert = insert
        }
    }

    /// Counted in Unicode scalars, like Android's code points, so an emoji is one delete on both.
    public static func edit(sent: String, wanted: String) -> Edit {
        let a = Array(sent.unicodeScalars)
        let b = Array(wanted.unicodeScalars)
        var same = 0
        while same < a.count, same < b.count, a[same] == b[same] { same += 1 }
        var insert = String.UnicodeScalarView()
        insert.append(contentsOf: b[same...])
        return Edit(deletes: a.count - same, insert: String(insert))
    }
}

/// One of the iPhone's own IPv4 addresses, as the system lists them.
public struct OwnAddress: Equatable {
    public let interface: String
    public let ip: String
    public let prefix: Int
    /// It has neighbours: Wi-Fi, a cable, the iPhone's own hotspot. Mobile data and VPNs have none.
    public let shared: Bool

    public init(interface: String, ip: String, prefix: Int, shared: Bool) {
        self.interface = interface
        self.ip = ip
        self.prefix = prefix
        self.shared = shared
    }

    /// The iPhone gave it to itself (169.254…): the other end of that cable has no network to offer.
    public var selfAssigned: Bool { ip.hasPrefix("169.254.") }

    /// For the diagnostics log: the interface and the size of its network. 192.0.0.0/29 is what a phone gives itself where
    /// there is only IPv6 (RFC 7335), so it isn't a home network's.
    public var label: String { "\(interface) /\(prefix)" + (ip.hasPrefix("192.0.0.") ? " (IPv6 only)" : "") }
}

/// The addresses the brand scan asks: the phone's /24 (or smaller network), without the phone itself. The same as on
/// Android (BrandScan.hosts).
public enum BrandScanHosts {
    /// The ones on a home network. Never by the interface's name: the Wi-Fi is en0 on most iPhones, but Apple doesn't
    /// promise it, and there are iPhones where it is another.
    public static func home(_ own: [OwnAddress]) -> [OwnAddress] { own.filter { $0.shared && !$0.selfAssigned } }

    /// The addresses to ask on all of the home networks, each once.
    public static func hosts(_ home: [OwnAddress]) -> [String] {
        var seen = Set(home.map(\.ip))
        return home.flatMap { hosts(ip: $0.ip, prefix: $0.prefix) }.filter { seen.insert($0).inserted }
    }

    public static func hosts(ip: String, prefix: Int) -> [String] {
        let parts = ip.split(separator: ".").compactMap { Int($0) }
        guard parts.count == 4, parts.allSatisfy({ (0...255).contains($0) }) else { return [] }
        let own = parts.reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
        let bits = min(max(prefix, 24), 30)
        let mask = UInt32.max << UInt32(32 - bits)
        let network = own & mask
        let size = UInt32(1) << UInt32(32 - bits)
        return (1..<(size - 1)).map { network + $0 }.filter { $0 != own }.map { n in
            "\(n >> 24 & 255).\(n >> 16 & 255).\(n >> 8 & 255).\(n & 255)"
        }
    }

    /// The prefix length of a netmask such as 255.255.255.0.
    public static func prefix(netmask: String) -> Int {
        netmask.split(separator: ".").compactMap { UInt8($0) }.reduce(0) { $0 + $1.nonzeroBitCount }
    }
}

/// Just enough XML for the TVs' small answers (Roku's device-info, apps). The same as on Android (Xml in RokuLink.kt).
public enum TinyXML {
    public static func tag(_ xml: String, _ name: String) -> String? {
        guard let m = firstMatch("<\(name)(?:\\s[^>]*)?>([^<]*)</\(name)>", in: xml) else { return nil }
        return unescape(m[1]).trimmingCharacters(in: .whitespaces)
    }

    public static func attribute(_ xml: String, element: String, attribute: String) -> String? {
        firstMatch("<\(element)\\s[^>]*\\b\(attribute)=\"([^\"]*)\"", in: xml).map { unescape($0[1]) }
    }

    /// Each <name …>text</name>: its attributes and text.
    public static func elements(_ xml: String, _ name: String) -> [(attributes: [String: String], text: String)] {
        allMatches("<\(name)(\\s[^>]*)?>([^<]*)</\(name)>", in: xml).map { m in
            var attributes: [String: String] = [:]
            for a in allMatches("(\\w[\\w-]*)=\"([^\"]*)\"", in: m[1]) { attributes[a[1]] = unescape(a[2]) }
            return (attributes, m[2])
        }
    }

    public static func unescape(_ s: String) -> String {
        s.replacingOccurrences(of: "&lt;", with: "<").replacingOccurrences(of: "&gt;", with: ">")
            .replacingOccurrences(of: "&quot;", with: "\"").replacingOccurrences(of: "&apos;", with: "'")
            .replacingOccurrences(of: "&amp;", with: "&")
    }

    private static func firstMatch(_ pattern: String, in text: String) -> [String]? {
        allMatches(pattern, in: text).first
    }

    private static func allMatches(_ pattern: String, in text: String) -> [[String]] {
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return [] }
        let ns = text as NSString
        return regex.matches(in: text, range: NSRange(location: 0, length: ns.length)).map { m in
            (0..<m.numberOfRanges).map { i in
                let r = m.range(at: i)
                return r.location == NSNotFound ? "" : ns.substring(with: r)
            }
        }
    }
}
