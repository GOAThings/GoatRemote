import Foundation
@testable import RemoteCore

/// GoatLauncher as the TV's companion: its answers, the shared link and Wake-on-LAN (the same as Android CompanionTest).
extension CoreTests {
    static let companion: [(String, () throws -> Void)] = [
        ("magicPacket", magicPacket),
        ("macAddresses", macAddresses),
        ("sharedLinks", sharedLinks),
        ("launcherAnswers", launcherAnswers),
        ("appleTvTakesNewDevices", appleTvTakesNewDevices),
    ]

    /// What Apple TVs announced with "Anyone on the Same Network" and with "Only People Sharing This Home" (pyatv).
    static func appleTvTakesNewDevices() throws {
        for open in ["0x36782", "0x367A2", "0x3678A", "0x62792"] { try expect(CompanionFlags.closed(open), false) }
        for closed in ["0x627B6", "0X627b6"] { try expect(CompanionFlags.closed(closed), true) }
        for unknown in [nil, "", "627B6", "0x", "0xZZ"] { try expect(CompanionFlags.closed(unknown), false) }
    }

    static func magicPacket() throws {
        let p = WakeOnLan.packet("00:11:22:aa:BB:cc")!
        try expect(p.count, 102)
        try expect(Array(p.prefix(6)), [UInt8](repeating: 0xFF, count: 6))
        for i in 0..<16 { try expect(Array(p[(6 + i * 6)..<(12 + i * 6)]), [0x00, 0x11, 0x22, 0xAA, 0xBB, 0xCC]) }
    }

    static func macAddresses() throws {
        try expect(WakeOnLan.isMac("00-11-22-33-44-55"), true)
        try expect(WakeOnLan.isMac("02:00:00:00:00:00"), false)
        try expect(WakeOnLan.isMac("00:00:00:00:00:00"), false)
        try expect(WakeOnLan.isMac("00:11:22:33:44"), false)
        try expect(WakeOnLan.isMac(nil), false)
    }

    static func sharedLinks() throws {
        try expect(ShareLinks.find("Watch this! https://youtu.be/abc?t=3"), "https://youtu.be/abc?t=3")
        try expect(ShareLinks.find("(https://example.com/a)."), "https://example.com/a")
        try expect(ShareLinks.find("no link here"), nil)
        try expect(ShareLinks.find("ftp://x.y/z"), nil)
    }

    static func launcherAnswers() throws {
        let status = TVStatus(["app": "com.netflix.ninja", "label": "Netflix", "previous": ["app": "cc.slokker.itv", "label": "GoatTV"],
                               "sleep_at": NSNumber(value: Int64(1_700_000_000_000)), "pin": true, "mac": "00:11:22:33:44:55"])
        try expect(status.label, "Netflix")
        try expect(status.previousLabel, "GoatTV")
        try expect(status.sleepAt, 1_700_000_000_000)
        try expect(status.pin, true)
        let items = ContinueItem.parse(["items": [["id": "7", "title": "Show", "subtitle": "S1 E2", "progress": NSNumber(value: 0.5), "image": true],
                                                  ["id": "", "title": "x"]]])
        try expect(items.count, 1)
        try expect(items[0].progress, 0.5)
        let family = FamilyState(["pin": true, "used_min": NSNumber(value: 80), "limit_min": NSNumber(value: 120)])
        try expect(family.limitMin, 120)
        try expect(family.usedMin, 80)
    }
}
