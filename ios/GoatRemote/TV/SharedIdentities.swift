import Foundation
import RemoteCore
import Security

/// As identidades de outros telemóveis que vieram pela conta GOAT na 0.3.0: uma TV emparelhada noutro telemóvel aceita
/// a chave com que foi emparelhada. Ficam no Keychain como a deste iPhone, marcadas pelo id.
extension Identity {
    private static let importedKey = "account.importedIdentities"
    private static let sharedLock = NSLock()
    private static var others: [String: Loaded] = [:]

    /// O id de uma identidade: os primeiros 16 algarismos do SHA-256 do certificado (o mesmo que no Android).
    static func id(of certificate: [UInt8]) -> String { String(Certificate.fingerprint(certificate).prefix(16)) }

    /// Os ids das identidades importadas (para `existing()` nunca as tomar pela deste iPhone).
    static var importedIDs: Set<String> {
        Set(UserDefaults.standard.stringArray(forKey: importedKey) ?? [])
    }

    /// A identidade com que a TV foi emparelhada: a deste iPhone (`id` nil ou o dela), ou a de outro telemóvel da conta.
    /// Sem essa no Keychain, a deste.
    static func load(for id: String?) throws -> Loaded {
        let own = try load()
        guard let id, id != Self.id(of: own.certificate) else { return own }
        sharedLock.lock()
        defer { sharedLock.unlock() }
        if let other = others[id] { return other }
        guard let other = find(id) else { return own }
        others[id] = other
        return other
    }

    /// A identidade `id` no Keychain (o certificado e a chave dela emparelhados).
    private static func find(_ id: String) -> Loaded? {
        let query: [CFString: Any] = [kSecClass: kSecClassIdentity, kSecReturnRef: true, kSecMatchLimit: kSecMatchLimitAll]
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess, let items = result as? [SecIdentity] else { return nil }
        for identity in items {
            var cert: SecCertificate?
            guard SecIdentityCopyCertificate(identity, &cert) == errSecSuccess, let cert else { continue }
            let der = Array(SecCertificateCopyData(cert) as Data)
            if Self.id(of: der) == id, let key = RSAKey(certificate: der) { return Loaded(identity: identity, certificate: der, key: key) }
        }
        return nil
    }
}
