import CommonCrypto
import CryptoKit
import Foundation

/// HTTP Digest sign-in (RFC 7616, MD5, qop=auth), the way Philips TVs ask for it. The same as Android's Digest.
enum Digest {
    struct Challenge: Sendable {
        var realm: String
        var nonce: String
        var qop: String?
        var opaque: String?
        var algorithm: String?
    }

    static func parse(_ header: String?) -> Challenge? {
        guard let header, header.trimmingCharacters(in: .whitespaces).lowercased().hasPrefix("digest") else { return nil }
        var fields: [String: String] = [:]
        let pattern = try! NSRegularExpression(pattern: #"(\w+)=(?:"([^"]*)"|([^,\s]*))"#)
        let ns = header as NSString
        for match in pattern.matches(in: header, range: NSRange(location: 0, length: ns.length)) {
            let name = ns.substring(with: match.range(at: 1)).lowercased()
            let quoted = match.range(at: 2)
            fields[name] = quoted.location != NSNotFound ? ns.substring(with: quoted) : ns.substring(with: match.range(at: 3))
        }
        guard let nonce = fields["nonce"] else { return nil }
        return Challenge(realm: fields["realm"] ?? "", nonce: nonce, qop: fields["qop"], opaque: fields["opaque"], algorithm: fields["algorithm"])
    }

    static func header(_ c: Challenge, user: String, pass: String, method: String, uri: String, count: Int,
                              cnonce: String = newCnonce()) -> String {
        let ha1 = md5("\(user):\(c.realm):\(pass)")
        let ha2 = md5("\(method):\(uri)")
        let auth = c.qop?.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.contains("auth") ?? false
        let nc = String(format: "%08x", count)
        let response = auth ? md5("\(ha1):\(c.nonce):\(nc):\(cnonce):auth:\(ha2)") : md5("\(ha1):\(c.nonce):\(ha2)")
        var out = "Digest username=\"\(user)\", realm=\"\(c.realm)\", nonce=\"\(c.nonce)\", uri=\"\(uri)\", response=\"\(response)\""
        if auth { out += ", qop=auth, nc=\(nc), cnonce=\"\(cnonce)\"" }
        if let opaque = c.opaque { out += ", opaque=\"\(opaque)\"" }
        if let algorithm = c.algorithm { out += ", algorithm=\(algorithm)" }
        return out
    }

    static func md5(_ s: String) -> String {
        Insecure.MD5.hash(data: Data(s.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    static func newCnonce() -> String {
        (0..<8).map { _ in String(format: "%02x", UInt8.random(in: 0...255)) }.joined()
    }
}

/// Philips' pairing signature: base64 of HMAC-SHA1 over timestamp + PIN, with the key every Philips TV checks it with
/// (the same in every app that pairs one).
enum PhilipsSignature {
    private static let sharedKey = Data(base64Encoded:
        "ZmVay1EQVFOaZhwQ4Kv81ypLAZNczV9sG4KkseXWn1NEk6cXmPKO/MCa9sryslvLCFMnNe4Z4CPXzToowvhHvA==")!

    static func make(timestamp: Int64, pin: String) -> String {
        let mac = HMAC<Insecure.SHA1>.authenticationCode(for: Data("\(timestamp)\(pin)".utf8), using: SymmetricKey(data: sharedKey))
        return Data(mac).base64EncodedString()
    }
}

/// Panasonic's command encryption: AES-128-CBC with zero padding, then HMAC-SHA-256 over the cipher text
/// (panasonic-viera, MIT). The same as Android's VieraCrypto.
enum VieraCrypto {
    struct Session: Sendable {
        var key: [UInt8]
        var iv: [UInt8]
        var hmacKey: [UInt8]
    }

    /// From the TV makers' library (libtvconnect), as panasonic-viera has it.
    private static let mask: [UInt8] = [
        0x15, 0xC9, 0x5A, 0xC2, 0xB0, 0x8A, 0xA7, 0xEB, 0x4E, 0x22, 0x8F, 0x81, 0x1E, 0x34, 0xD0, 0x4F,
        0xA5, 0x4B, 0xA7, 0xDC, 0xAC, 0x98, 0x79, 0xFA, 0x8A, 0xCD, 0xA3, 0xFC, 0x24, 0x4F, 0x38, 0x54,
    ]

    /// The keys for the pairing, from the TV's challenge (key = the challenge's bytes inverted and reordered).
    static func pinKeys(_ iv: [UInt8]) -> Session {
        var key = [UInt8](repeating: 0, count: 16)
        for i in stride(from: 0, to: 16, by: 4) {
            key[i] = ~iv[i + 3]
            key[i + 1] = ~iv[i + 2]
            key[i + 2] = ~iv[i + 1]
            key[i + 3] = ~iv[i]
        }
        var hmac = [UInt8](repeating: 0, count: 32)
        for i in stride(from: 0, to: 32, by: 4) {
            hmac[i] = mask[i] ^ iv[(i + 2) & 0xF]
            hmac[i + 1] = mask[i + 1] ^ iv[(i + 3) & 0xF]
            hmac[i + 2] = mask[i + 2] ^ iv[i & 0xF]
            hmac[i + 3] = mask[i + 3] ^ iv[(i + 1) & 0xF]
        }
        return Session(key: key, iv: iv, hmacKey: hmac)
    }

    /// The keys for the commands, from the keyword the TV gave when paired; nil if it isn't 16 bytes of base64.
    static func sessionKeys(_ keyword: String) -> Session? {
        guard let data = Data(base64Encoded: keyword), data.count >= 16 else { return nil }
        let iv = [UInt8](data.prefix(16))
        var key = [UInt8](repeating: 0, count: 16)
        for i in stride(from: 0, to: 16, by: 4) {
            key[i] = iv[i + 2]
            key[i + 1] = iv[i + 3]
            key[i + 2] = iv[i]
            key[i + 3] = iv[i + 1]
        }
        return Session(key: key, iv: iv, hmacKey: iv + iv)
    }

    /// 12 random bytes, the length (4 bytes, big-endian), the text, zeros to a 16-byte block; then the HMAC.
    static func encrypt(_ text: String, _ s: Session, random: [UInt8]? = nil) -> String {
        let data = [UInt8](text.data(using: .isoLatin1) ?? Data(text.utf8))
        let count = UInt32(data.count)
        var plain = random ?? (0..<12).map { _ in UInt8.random(in: 0...255) }
        plain += [UInt8(count >> 24 & 0xFF), UInt8(count >> 16 & 0xFF), UInt8(count >> 8 & 0xFF), UInt8(count & 0xFF)]
        plain += data
        plain += [UInt8](repeating: 0, count: (16 - plain.count % 16) % 16)
        let cipher = aes(plain, s, encrypt: true)
        let mac = HMAC<SHA256>.authenticationCode(for: Data(cipher), using: SymmetricKey(data: s.hmacKey))
        return (Data(cipher) + Data(mac)).base64EncodedString()
    }

    /// The text after the 16-byte header, as long as the header says (or up to the first zero when the length is off).
    /// The HMAC at the end is not checked, as in the TV's own app.
    static func decrypt(_ base64: String, _ s: Session) -> String {
        guard let data = Data(base64Encoded: base64.trimmingCharacters(in: .whitespacesAndNewlines)) else { return "" }
        let whole = [UInt8](data.prefix(data.count / 16 * 16))
        let plain = aes(whole, s, encrypt: false)
        guard plain.count > 16 else { return "" }
        let text = Array(plain[16...])
        let length = Int(plain[12]) << 24 | Int(plain[13]) << 16 | Int(plain[14]) << 8 | Int(plain[15])
        let end = (0...text.count).contains(length) ? length : (text.firstIndex(of: 0) ?? text.count)
        return String(data: Data(text[..<end]), encoding: .isoLatin1) ?? ""
    }

    private static func aes(_ input: [UInt8], _ s: Session, encrypt: Bool) -> [UInt8] {
        var out = [UInt8](repeating: 0, count: input.count + kCCBlockSizeAES128)
        var moved = 0
        let status = CCCrypt(CCOperation(encrypt ? kCCEncrypt : kCCDecrypt), CCAlgorithm(kCCAlgorithmAES), CCOptions(0),
                             s.key, s.key.count, s.iv, input, input.count, &out, out.count, &moved)
        return status == kCCSuccess ? Array(out.prefix(moved)) : []
    }
}
