import Foundation
import Observation
import RemoteCore
import Security
import UIKit

/// Uma TV da conta com o GoatLauncher, que se pode comandar fora de casa.
struct AwayTV: Identifiable, Equatable {
    let id: String
    let name: String
    let online: Bool
}

/// A resposta de uma TV a um pedido feito fora de casa.
enum AwayReply {
    case json([String: Any])
    case image(Data)
    /// A TV respondeu que não deu (o código dela), ou o pedido não chegou (o código do servidor).
    case failed(String)
}

/// A conta GOAT no comando (opcional): entrar com o código do site, as TVs partilhadas por todos os telemóveis da conta
/// (as chaves de emparelhamento vão cifradas, ver AccountSecrets) e o comando fora de casa pelo GoatLauncher das TVs.
/// Sem conta, nada disto corre. O mesmo que o Android (AccountModel.kt).
@MainActor
@Observable
final class AccountModel {
    struct Pending: Equatable {
        let code: String
        let url: URL
    }

    private(set) var signedIn: Bool
    private(set) var email: String?
    private(set) var pending: Pending?
    private(set) var problem: String?
    private(set) var awayTVs: [AwayTV] = []

    /// As TVs guardadas mudaram (vieram da conta, ou foram esquecidas noutro telemóvel).
    @ObservationIgnored var onTVsChanged: (_ forgotten: [String]) -> Void = { _ in }
    @ObservationIgnored private var signInTask: Task<Void, Never>?
    @ObservationIgnored private var syncing = false
    @ObservationIgnored private let api = AccountAPI(token: { AccountModel.token })

    private static let defaults = UserDefaults.standard
    private static let emailKey = "account.email"
    private static let refreshedKey = "account.refreshedAt"
    private static let syncedKey = "account.synced"
    private static let forgettingKey = "account.forgetting"
    private static let tokenAccount = "token"
    private static let tokenService = "cc.slokker.goatremote.account"
    private static let refreshEvery: TimeInterval = 7 * 24 * 3600

    init() {
        signedIn = Self.token != nil
        email = Self.defaults.string(forKey: Self.emailKey)
    }

    // MARK: Token (no Keychain, só neste aparelho)

    nonisolated private static var token: String? {
        let query: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: tokenService, kSecAttrAccount: tokenAccount,
                                      kSecReturnData: true, kSecMatchLimit: kSecMatchLimitOne]
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess, let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private static func saveToken(_ value: String?) {
        let match: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: tokenService, kSecAttrAccount: tokenAccount]
        SecItemDelete(match as CFDictionary)
        guard let value else { return }
        var add = match
        add[kSecValueData] = Data(value.utf8)
        add[kSecAttrAccessible] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(add as CFDictionary, nil)
        defaults.set(Date().timeIntervalSince1970, forKey: refreshedKey)
    }

    // MARK: Entrar e sair

    /// Pede um código ao site e espera que a pessoa o aprove lá (o ecrã abre o endereço no Safari).
    func signIn() {
        signInTask?.cancel()
        problem = nil
        signInTask = Task {
            let start = await api.start(deviceName: UIDevice.current.name)
            guard start.ok, let body = start.json, let code = body["code"] as? String, let secret = body["device_secret"] as? String,
                  let url = ((body["verification_url_complete"] as? String) ?? (body["verification_url"] as? String)).flatMap(URL.init(string:)),
                  url.scheme == "https" else {
                DebugLog.add("Account: start \(start.status) \(start.code ?? "")")
                problem = Strings.couldntReachTheGoatAccount
                return
            }
            pending = Pending(code: code, url: url)
            let expiresAt = Date().addingTimeInterval(TimeInterval((body["expires_in"] as? Int) ?? 600))
            var interval = max((body["interval"] as? Int) ?? 5, 2)
            while Date() < expiresAt {
                try? await Task.sleep(nanoseconds: UInt64(interval) * 1_000_000_000)
                if Task.isCancelled { return }
                let poll = await api.poll(secret: secret)
                switch poll.status {
                case 200:
                    guard let p = poll.json, p["status"] as? String == "approved", let token = p["token"] as? String, !token.isEmpty else { continue }
                    Self.saveToken(token)
                    let mail = (p["user"] as? [String: Any])?["email"] as? String
                    Self.defaults.set(mail, forKey: Self.emailKey)
                    email = mail
                    signedIn = true
                    pending = nil
                    DebugLog.add("Account: signed in")
                    await sync()
                    refreshAwayTVs()
                    return
                case 404, 410: pending = nil; problem = Strings.theCodeExpiredTryAgain; return
                case 429: interval += 5
                default: break
                }
            }
            pending = nil
            problem = Strings.theCodeExpiredTryAgain
        }
    }

    func cancelSignIn() {
        signInTask?.cancel()
        pending = nil
    }

    /// Sai da conta neste iPhone. As TVs ficam (continuam emparelhadas); deixam só de se partilhar daqui.
    func signOut() {
        let old = Self.token
        clear()
        if let old { Task { _ = await api.logout(old) } }
    }

    private func clear() {
        Self.saveToken(nil)
        for key in [Self.emailKey, Self.refreshedKey, Self.syncedKey, Self.forgettingKey] { Self.defaults.removeObject(forKey: key) }
        signedIn = false
        email = nil
        awayTVs = []
    }

    private func signedOutElsewhere() {
        DebugLog.add("Account: this phone was removed from the account")
        clear()
    }

    /// O token renova-se de semana a semana; 401 ou 404 querem dizer que o iPhone foi desligado da conta no site.
    private func refreshIfOld() async {
        let last = Self.defaults.double(forKey: Self.refreshedKey)
        guard Date().timeIntervalSince1970 - last > Self.refreshEvery else { return }
        let reply = await api.refresh()
        if reply.ok, let renewed = reply.json?["token"] as? String, !renewed.isEmpty { Self.saveToken(renewed) }
        else if reply.status == 401 || reply.status == 404 { signedOutElsewhere() }
    }

    // MARK: TVs partilhadas

    /// Põe o iPhone e a conta com as mesmas TVs (ao abrir a app, ao entrar, depois de emparelhar ou esquecer).
    func syncSoon() {
        guard signedIn else { return }
        Task { await sync() }
    }

    private func sync() async {
        guard signedIn, !syncing else { return }
        syncing = true
        defer { syncing = false }
        await refreshIfOld()
        guard signedIn else { return }
        let reply = await api.settings()
        if reply.status == 401 { return signedOutElsewhere() }
        guard reply.ok, let body = reply.json else {
            DebugLog.add("Account: settings \(reply.status) \(reply.code ?? "")")
            return
        }
        let rev = (body["account_rev"] as? NSNumber)?.int64Value
        let account = AccountTV.all(body["account"] as? [String: Any])
        let forgetting = Self.stringSet(Self.forgettingKey)
        let local = TVStore.all
        let plan = SharedTVs.plan(local: local, account: account, synced: Self.stringSet(Self.syncedKey), forgetting: forgetting)
        var merge: [String: Any] = [:]
        for id in forgetting where account[id] != nil { merge[id] = NSNull() }
        for tv in plan.upload { if let entry = entry(for: tv) { merge[tv.id] = entry.json } }
        // O certificado fica guardado na primeira ligação: as que já estavam na conta sem ele levam-no agora.
        for tv in local where tv.certificate != nil && account[tv.id].map({ $0.cert == nil && $0.kind == .android }) == true {
            if let entry = entry(for: tv) { merge[tv.id] = entry.json }
        }
        let imported = plan.importing.compactMap(importTV)
        for tv in plan.forget {
            if tv.kind == .apple { CompanionCredentials.delete(tv.id) }
            TVStore.remove(tv.id)
        }
        if !plan.forget.isEmpty { DebugLog.add("Account: \(plan.forget.count) TV(s) forgotten on another phone") }
        if !imported.isEmpty { DebugLog.add("Account: \(imported.count) TV(s) from the account") }
        var ok = true
        if !merge.isEmpty {
            let patch = await api.patchSettings(["tvs": merge], rev: rev)
            ok = patch.ok
            if !ok { DebugLog.add("Account: save \(patch.status) \(patch.code ?? "")") }
        }
        if ok {
            Self.defaults.set([String](), forKey: Self.forgettingKey)
            Self.defaults.set(Array(SharedTVs.syncedAfter(plan, local: TVStore.all, account: account).subtracting(forgetting)).sorted(),
                              forKey: Self.syncedKey)
        }
        if !imported.isEmpty || !plan.forget.isEmpty { onTVsChanged(plan.forget.map(\.id)) }
    }

    /// Esta TV foi esquecida aqui: sai também da conta (dos outros telemóveis).
    func tvForgotten(_ id: String) {
        guard signedIn else { return }
        Self.defaults.set(Array(Self.stringSet(Self.forgettingKey).union([id])).sorted(), forKey: Self.forgettingKey)
        Self.defaults.set(Array(Self.stringSet(Self.syncedKey).subtracting([id])).sorted(), forKey: Self.syncedKey)
        syncSoon()
    }

    /// A TV que se guarda na conta, com as chaves cifradas; nil se não houver chaves.
    private func entry(for tv: SavedTV) -> AccountTV? {
        let secret: Data?
        switch tv.kind {
        case .android:
            secret = Identity.export(tv.identity).flatMap { exported in
                try? JSONSerialization.data(withJSONObject: ["key": exported.key.base64EncodedString(),
                                                             "cert": exported.certificate.base64EncodedString()])
            }
        case .apple:
            secret = CompanionCredentials.load(tv.id).flatMap { try? JSONEncoder().encode($0) }
        }
        guard let secret, let sealed = AccountSecrets.seal(secret) else { return nil }
        return AccountTV(id: tv.id, name: tv.name, kind: tv.kind, host: tv.host, port: tv.port, sealed: sealed, cert: tv.certificate)
    }

    private func importTV(_ tv: AccountTV) -> SavedTV? {
        guard let plain = AccountSecrets.open(tv.sealed) else { return nil }
        let saved: SavedTV
        switch tv.kind {
        case .android:
            guard let o = try? JSONSerialization.jsonObject(with: plain) as? [String: Any],
                  let key = (o["key"] as? String).flatMap({ Data(base64Encoded: $0) }),
                  let cert = (o["cert"] as? String).flatMap({ Data(base64Encoded: $0) }),
                  let id = Identity.importShared(key: key, certificate: cert),
                  let own = try? Identity.load() else { return nil }
            saved = SavedTV(id: tv.id, name: tv.name, host: tv.host, kind: .android, port: tv.port, certificate: tv.cert,
                            identity: id == Identity.id(of: own.certificate) ? nil : id)
        case .apple:
            guard let creds = try? JSONDecoder().decode(CompanionCredentials.self, from: plain) else { return nil }
            creds.save(tv.id)
            saved = SavedTV(id: tv.id, name: tv.name, host: tv.host, kind: .apple, port: tv.port)
        }
        TVStore.save(saved)
        return saved
    }

    // MARK: Fora de casa

    /// As TVs da conta com o GoatLauncher (e se estão ligadas agora).
    func refreshAwayTVs() {
        guard signedIn else { return }
        Task {
            let reply = await api.tvs()
            if reply.status == 401 { return signedOutElsewhere() }
            guard let items = reply.json?["items"] as? [[String: Any]] else { return }
            awayTVs = items.compactMap { o in
                guard let id = o["id"] as? String, !id.isEmpty else { return nil }
                return AwayTV(id: id, name: (o["name"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "TV", online: o["online"] as? Bool ?? false)
            }
        }
    }

    /// Pede `name` à TV `device` pelo servidor e espera a resposta (até um minuto). Os nomes: status, channels, play
    /// {key}, open_app {package}, sleep, screenshot.
    func ask(_ device: String, _ name: String, _ args: [String: Any]? = nil) async -> AwayReply {
        let sent = await api.command(device: device, name: name, args: args)
        if sent.status == 401 {
            signedOutElsewhere()
            return .failed("signed_out")
        }
        guard sent.ok, let id = sent.json?["id"] as? String, !id.isEmpty else {
            return .failed(sent.code ?? (sent.status == 0 ? "offline" : "http_\(sent.status)"))
        }
        let until = Date().addingTimeInterval(70)
        while Date() < until {
            let r = await api.result(id)
            switch r.status {
            case 200:
                guard let body = r.body else { return .failed("empty") }
                if r.type?.hasPrefix("image/") == true { return .image(body) }
                return r.json.map(AwayReply.json) ?? .failed("bad_result")
            case 202: continue
            case 422: return .failed((r.json?["reason"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? "failed")
            case 0: try? await Task.sleep(nanoseconds: 2_000_000_000)
            default: return .failed(r.code ?? "http_\(r.status)")
            }
        }
        return .failed("command_expired")
    }

    private static func stringSet(_ key: String) -> Set<String> { Set(defaults.stringArray(forKey: key) ?? []) }
}
