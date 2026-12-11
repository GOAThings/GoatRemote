import Foundation
#if canImport(CryptoKit)
import CryptoKit
#endif

/// Uma TV guardada na conta GOAT (em `account.tvs.<id>`), para os outros telemóveis da casa: o nome, o tipo, o endereço
/// e, cifradas, as chaves com que foi emparelhada (`sealed`; ver `AccountSecrets`). O mesmo que o Android
/// (data/SharedTvs.kt) e contracts/account/tvs.json.
public struct AccountTV: Equatable, Sendable {
    public static let maxID = 256

    public var id: String
    public var name: String
    public var kind: TVKind
    public var host: String
    public var port: UInt16?
    public var sealed: String
    /// O SHA-256 do certificado da TV (Android TV), para o outro telemóvel só aceitar essa TV.
    public var cert: String?

    public init(id: String, name: String, kind: TVKind, host: String, port: UInt16?, sealed: String, cert: String? = nil) {
        self.id = id
        self.name = name
        self.kind = kind
        self.host = host
        self.port = port
        self.sealed = sealed
        self.cert = cert
    }

    /// Uma entrada de `account.tvs`, ou nil se estiver estragada.
    public init?(id: String, json: [String: Any]) {
        guard !id.isEmpty, id.count <= Self.maxID,
              let name = json["name"] as? String, !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              let kindText = json["kind"] as? String, let kind = TVKind(rawValue: kindText),
              let host = json["host"] as? String, !host.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              let sealed = json["sealed"] as? String, sealed.hasPrefix("v1:") else { return nil }
        var port: UInt16?
        if let n = json["port"] as? NSNumber, !(json["port"] is Bool), (1...65535).contains(n.intValue) { port = UInt16(n.intValue) }
        let cert = (json["cert"] as? String).flatMap { c in c.count == 64 && c.allSatisfy { "0123456789abcdef".contains($0) } ? c : nil }
        self.init(id: id, name: String(name.prefix(200)), kind: kind, host: String(host.prefix(256)), port: port, sealed: sealed, cert: cert)
    }

    public var json: [String: Any] {
        var o: [String: Any] = ["name": name, "kind": kind.rawValue, "host": host, "sealed": sealed]
        if let port { o["port"] = Int(port) }
        if let cert { o["cert"] = cert }
        return o
    }

    /// As TVs de `account.tvs` (as estragadas ficam de fora).
    public static func all(_ account: [String: Any]?) -> [String: AccountTV] {
        guard let tvs = account?["tvs"] as? [String: Any] else { return [:] }
        var out: [String: AccountTV] = [:]
        for (id, value) in tvs {
            if let o = value as? [String: Any], let tv = AccountTV(id: id, json: o) { out[id] = tv }
        }
        return out
    }
}

/// O que fazer para a conta e o telemóvel ficarem com as mesmas TVs.
public struct TVSyncPlan: Equatable, Sendable {
    /// Da conta para o telemóvel.
    public var importing: [AccountTV]
    /// Do telemóvel para a conta.
    public var upload: [SavedTV]
    /// Esquecidas noutro telemóvel: saem também deste.
    public var forget: [SavedTV]
}

public enum SharedTVs {
    /// Compara as TVs do telemóvel com as da conta. `synced` são as que estavam nas duas na última vez: se uma já não
    /// está na conta, foi esquecida noutro telemóvel; uma só deste telemóvel sobe; uma só da conta (que não está a ser
    /// esquecida aqui, em `forgetting`) entra.
    public static func plan(local: [SavedTV], account: [String: AccountTV], synced: Set<String>, forgetting: Set<String> = []) -> TVSyncPlan {
        let localIDs = Set(local.map(\.id))
        return TVSyncPlan(
            importing: account.values.filter { !localIDs.contains($0.id) && !forgetting.contains($0.id) }.sorted { $0.id < $1.id },
            upload: local.filter { account[$0.id] == nil && !synced.contains($0.id) },
            forget: local.filter { account[$0.id] == nil && synced.contains($0.id) }
        )
    }

    /// As TVs que ficam marcadas como estando nas duas, depois de aplicar `plan`.
    public static func syncedAfter(_ plan: TVSyncPlan, local: [SavedTV], account: [String: AccountTV]) -> Set<String> {
        let forgotten = Set(plan.forget.map(\.id))
        return Set(local.map(\.id).filter { account[$0] != nil && !forgotten.contains($0) })
            .union(plan.importing.map(\.id)).union(plan.upload.map(\.id))
    }
}

/// Cifra as chaves de emparelhamento que vão para a conta: `v1:` + Base64(IV de 12 bytes + texto cifrado + etiqueta),
/// AES-256-GCM com a chave da app (a mesma do Android; ver contracts/account/secrets.json).
public enum AccountSecrets {
    static let prefix = "v1:"
    /// Mudá-la torna ilegível o que já está na conta (subir a versão). Igual no Android (SharedTvs.kt).
    static let keyText = "GoatRemote · account secrets · v1 · 3d81c5a7e2"

    /// As partes de um valor guardado (IV e o resto), ou nil se não for v1 ou estiver estragado.
    static func parts(_ sealed: String) -> (iv: Data, body: Data)? {
        guard sealed.hasPrefix(prefix), let bytes = Data(base64Encoded: String(sealed.dropFirst(prefix.count))),
              bytes.count > 12 + 16 else { return nil }
        return (bytes.prefix(12), bytes.dropFirst(12))
    }

    #if canImport(CryptoKit)
    private static let key = SymmetricKey(data: SHA256.hash(data: Data(keyText.utf8)))

    public static func seal(_ plain: Data) -> String? {
        guard let box = try? AES.GCM.seal(plain, using: key), let combined = box.combined else { return nil }
        return prefix + combined.base64EncodedString()
    }

    public static func open(_ sealed: String) -> Data? {
        guard let (iv, body) = parts(sealed), let nonce = try? AES.GCM.Nonce(data: iv),
              let box = try? AES.GCM.SealedBox(nonce: nonce, ciphertext: body.dropLast(16), tag: body.suffix(16)) else { return nil }
        return try? AES.GCM.open(box, using: key)
    }
    #endif
}
