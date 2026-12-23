/// What an Apple TV says about itself when it announces the remote (_companion-link, "rpFl"). The same on Android
/// (CompanionFlags.kt).
public enum CompanionFlags {
    /// Set when Settings → AirPlay and Apple Home → Allow Access only lets in the Apple TV's own home. Seen by pyatv: 0x627B6
    /// with that setting, 0x36782 and 0x367A2 on Apple TVs that let anyone on the network pair.
    static let homeOnly = 0x04

    /// It takes no new devices, so it would show no PIN.
    public static func closed(_ rpFl: String?) -> Bool {
        guard let rpFl, rpFl.lowercased().hasPrefix("0x"), let flags = Int(rpFl.dropFirst(2), radix: 16) else { return false }
        return flags & homeOnly != 0
    }
}
