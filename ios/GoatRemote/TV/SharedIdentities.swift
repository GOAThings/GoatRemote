import Foundation
import RemoteCore
import Security

/// As identidades de outros telemóveis da conta GOAT: uma TV emparelhada noutro telemóvel aceita a chave com que foi
/// emparelhada, e essa vem (cifrada) com a TV partilhada. Ficam no Keychain como a deste iPhone, marcadas pelo id.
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

    /// Guarda a identidade de outro telemóvel (chave RSA PKCS#1 e certificado DER) e devolve o id; nil se não servir.
    static func importShared(key pkcs1: Data, certificate der: Data) -> String? {
        let cert = [UInt8](der)
        let id = id(of: cert)
        guard let own = try? load() else { return nil }
        if id == Self.id(of: own.certificate) { return id }
        if find(id) != nil { return id }
        // Marca-se antes de entrar no Keychain: daí em diante `existing()` nunca a toma pela deste iPhone.
        var imported = importedIDs
        imported.insert(id)
        UserDefaults.standard.set(Array(imported).sorted(), forKey: importedKey)
        let attributes: [CFString: Any] = [kSecAttrKeyType: kSecAttrKeyTypeRSA, kSecAttrKeyClass: kSecAttrKeyClassPrivate]
        guard let key = SecKeyCreateWithData(pkcs1 as CFData, attributes as CFDictionary, nil),
              let certificate = SecCertificateCreateWithData(nil, der as CFData) else { return nil }
        let addKey: [CFString: Any] = [
            kSecClass: kSecClassKey,
            kSecValueRef: key,
            kSecAttrApplicationTag: Data("cc.slokker.goatremote.identity.\(id)".utf8),
            kSecAttrLabel: "GoatRemote \(id)",
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let keyStatus = SecItemAdd(addKey as CFDictionary, nil)
        let addCert: [CFString: Any] = [
            kSecClass: kSecClassCertificate,
            kSecValueRef: certificate,
            kSecAttrLabel: "GoatRemote \(id)",
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let certStatus = SecItemAdd(addCert as CFDictionary, nil)
        guard keyStatus == errSecSuccess || keyStatus == errSecDuplicateItem,
              certStatus == errSecSuccess || certStatus == errSecDuplicateItem, find(id) != nil else {
            DebugLog.add("Account: couldn't keep another phone's key (\(keyStatus), \(certStatus))")
            return nil
        }
        return id
    }

    /// A chave (PKCS#1) e o certificado (DER) da identidade `id` (nil: a deste iPhone), para a conta.
    static func export(_ id: String?) -> (key: Data, certificate: Data)? {
        guard let loaded = try? load(for: id) else { return nil }
        var key: SecKey?
        guard SecIdentityCopyPrivateKey(loaded.identity, &key) == errSecSuccess, let key,
              let pkcs1 = SecKeyCopyExternalRepresentation(key, nil) as Data? else { return nil }
        return (pkcs1, Data(loaded.certificate))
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
