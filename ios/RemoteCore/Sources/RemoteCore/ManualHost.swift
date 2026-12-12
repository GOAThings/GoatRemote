import Foundation

/// O "Ou pelo endereço IP": o endereço com que se emparelha, ou nil se o texto não é um (o botão fica desligado). O
/// mesmo que o Android (data/ManualHost.kt), conferido dos dois lados por contracts/manual-host.json.
public enum ManualHost {
    public static func parse(_ text: String) -> String? {
        var s = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if let scheme = s.range(of: "://") { s = String(s[scheme.upperBound...]) }
        if let slash = s.firstIndex(of: "/") { s = String(s[..<slash]) }
        if s.hasPrefix("["), let close = s.firstIndex(of: "]") {
            s = String(s[s.index(after: s.startIndex)..<close])
        } else if s.filter({ $0 == ":" }).count == 1, let colon = s.firstIndex(of: ":") {
            // Um IPv4 ou um nome com a porta (a porta não conta: o emparelhamento tem a sua).
            s = String(s[..<colon])
        }
        guard !s.isEmpty, s.utf8.count <= 253 else { return nil }
        if s.contains(":") { return ipv6(s) ? s : nil }
        if s.allSatisfy({ $0.isASCII && ($0.isNumber || $0 == ".") }) { return ipv4(s) ? s : nil }
        return hostname(s) ? s : nil
    }

    private static func ipv4(_ s: String) -> Bool {
        let parts = s.split(separator: ".", omittingEmptySubsequences: false)
        return parts.count == 4 && parts.allSatisfy { !$0.isEmpty && $0.count <= 3 && (Int($0) ?? 256) <= 255 }
    }

    private static func ipv6(_ s: String) -> Bool {
        let parts = s.split(separator: "%", maxSplits: 1, omittingEmptySubsequences: false)
        let address = parts[0]
        guard address.filter({ $0 == ":" }).count >= 2,
              address.allSatisfy({ $0.isASCII && ($0.isHexDigit || $0 == ":" || $0 == ".") }) else { return false }
        guard parts.count == 2 else { return true }
        return !parts[1].isEmpty && parts[1].allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber) }
    }

    private static func hostname(_ s: String) -> Bool {
        s.split(separator: ".", omittingEmptySubsequences: false).allSatisfy { label in
            !label.isEmpty && label.count <= 63 && !label.hasPrefix("-") && !label.hasSuffix("-")
                && label.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-") }
        }
    }
}
