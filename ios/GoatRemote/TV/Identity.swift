import Foundation
import RemoteCore
import Security

/// A identidade deste iPhone perante as TVs: uma chave RSA e um certificado auto-assinado, no Keychain. A TV guarda o
/// certificado quando se emparelha e daí em diante só aceita o comando com ele.
enum Identity {
    struct Loaded {
        let identity: SecIdentity
        let certificate: [UInt8]
        let key: RSAKey
        /// O nome do certificado ("GoatRemote 3f9a1c2e"; só "GoatRemote" nas de antes da 1.0.1).
        var name: String? = nil
    }

    enum Failure: Error {
        case keychain(OSStatus)
        case keyGeneration(String)
    }

    private static let label = "GoatRemote"
    private static let tag = Data("cc.slokker.goatremote.identity".utf8)
    private static let lock = NSLock()
    private static var cached: Loaded?

    /// A identidade (feita na primeira vez).
    static func load() throws -> Loaded {
        lock.lock()
        defer { lock.unlock() }
        if let cached { return cached }
        var loaded = try existing() ?? create()
        // Até à 1.0.0 todos os telemóveis tinham o certificado com o mesmo nome, e a TV (o serviço do comando da
        // Google) guarda um emparelhamento por nome: emparelhar um segundo telemóvel apagava o primeiro ("Deleting
        // entry … (CN=GoatRemote)" no registo da SHIELD), que passava a ser "unknown device". Troca-se uma vez por um
        // nome só deste iPhone; as TVs pedem para o emparelhar uma última vez.
        if loaded.name == label {
            DebugLog.add("Phone identity \(id(of: loaded.certificate)) has the shared name: replacing it")
            remove(loaded)
            loaded = try create()
        }
        cached = loaded
        return loaded
    }

    /// Apaga do Keychain o certificado e a chave desta identidade.
    private static func remove(_ old: Loaded) {
        var cert: SecCertificate?
        if SecIdentityCopyCertificate(old.identity, &cert) == errSecSuccess, let cert {
            SecItemDelete([kSecClass: kSecClassCertificate, kSecValueRef: cert] as CFDictionary)
        }
        var key: SecKey?
        if SecIdentityCopyPrivateKey(old.identity, &key) == errSecSuccess, let key {
            SecItemDelete([kSecClass: kSecClassKey, kSecValueRef: key] as CFDictionary)
        }
    }

    private static func existing() throws -> Loaded? {
        let query: [CFString: Any] = [
            kSecClass: kSecClassIdentity,
            kSecReturnRef: true,
            kSecMatchLimit: kSecMatchLimitAll,
        ]
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let items = result as? [SecIdentity] else { throw Failure.keychain(status) }
        // A deste iPhone é a da chave com a etiqueta `tag`; as que vieram de outros telemóveis pela conta (0.3.0) têm
        // "…identity.<id>" (e a lista delas, nas preferências, perde-se se a app for instalada outra vez).
        var tagged: [Loaded] = []
        var untagged: [Loaded] = []
        for identity in items {
            var cert: SecCertificate?
            guard SecIdentityCopyCertificate(identity, &cert) == errSecSuccess, let cert,
                  let name = SecCertificateCopySubjectSummary(cert) as String?,
                  name == label || name.hasPrefix(label + " ") else { continue }
            let der = Array(SecCertificateCopyData(cert) as Data)
            guard let key = RSAKey(certificate: der) else { continue }
            let loaded = Loaded(identity: identity, certificate: der, key: key, name: name)
            if hasOwnTag(identity) {
                tagged.append(loaded)
            } else if !importedIDs.contains(id(of: der)) {
                untagged.append(loaded)
            }
        }
        // Com o nome só deste iPhone primeiro (se apagar a antiga falhou, não se volta a ela).
        let mine = (tagged + untagged).sorted { ($0.name != label ? 0 : 1) < ($1.name != label ? 0 : 1) }
        let chosen = mine.first
        DebugLog.add("Phone identity: \(chosen.map { "\(id(of: $0.certificate)) \"\($0.name ?? "?")\"" } ?? "none") (\(mine.count) found)")
        return chosen
    }

    /// A chave privada desta identidade tem a etiqueta deste iPhone (`tag`)?
    private static func hasOwnTag(_ identity: SecIdentity) -> Bool {
        var key: SecKey?
        guard SecIdentityCopyPrivateKey(identity, &key) == errSecSuccess, let key,
              let attributes = SecKeyCopyAttributes(key) as? [CFString: Any] else { return false }
        return attributes[kSecAttrApplicationTag] as? Data == tag
    }

    private static func create() throws -> Loaded {
        var error: Unmanaged<CFError>?
        let attributes: [CFString: Any] = [
            kSecAttrKeyType: kSecAttrKeyTypeRSA,
            kSecAttrKeySizeInBits: 2048,
            kSecPrivateKeyAttrs: [
                kSecAttrIsPermanent: true,
                kSecAttrApplicationTag: tag,
                kSecAttrLabel: label,
                // Os Atalhos/Siri podem mandar teclas com o iPhone bloqueado.
                kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            ] as [CFString: Any],
        ]
        guard let privateKey = SecKeyCreateRandomKey(attributes as CFDictionary, &error),
              let publicKey = SecKeyCopyPublicKey(privateKey),
              let pkcs1 = SecKeyCopyExternalRepresentation(publicKey, &error) as Data? else {
            throw Failure.keyGeneration(error.map { String(describing: $0.takeRetainedValue()) } ?? "?")
        }
        var serial = [UInt8](repeating: 0, count: 8)
        _ = SecRandomCopyBytes(kSecRandomDefault, serial.count, &serial)
        serial[0] &= 0x7F
        let now = Date()
        // Um nome só deste iPhone (a TV guarda um emparelhamento por nome): "GoatRemote 3f9a1c2e".
        var suffix = [UInt8](repeating: 0, count: 4)
        _ = SecRandomCopyBytes(kSecRandomDefault, suffix.count, &suffix)
        let name = label + " " + suffix.map { String(format: "%02x", $0) }.joined()
        let tbs = Certificate.tbs(publicKey: Array(pkcs1), commonName: name, serial: serial,
                                  notBefore: now.addingTimeInterval(-86_400), notAfter: now.addingTimeInterval(20 * 365 * 86_400))
        guard let signature = SecKeyCreateSignature(privateKey, .rsaSignatureMessagePKCS1v15SHA256, Data(tbs) as CFData, &error) as Data? else {
            throw Failure.keyGeneration(error.map { String(describing: $0.takeRetainedValue()) } ?? "assinatura")
        }
        let der = Certificate.assemble(tbs: tbs, signature: Array(signature))
        guard let cert = SecCertificateCreateWithData(nil, Data(der) as CFData) else { throw Failure.keyGeneration("certificado") }
        let add: [CFString: Any] = [
            kSecClass: kSecClassCertificate,
            kSecValueRef: cert,
            kSecAttrLabel: label,
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let status = SecItemAdd(add as CFDictionary, nil)
        guard status == errSecSuccess || status == errSecDuplicateItem else { throw Failure.keychain(status) }
        guard let loaded = try existing() else { throw Failure.keychain(errSecItemNotFound) }
        return loaded
    }
}
