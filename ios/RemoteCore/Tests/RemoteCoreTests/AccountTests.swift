import Foundation
#if canImport(CryptoKit)
import CryptoKit
#endif
@testable import RemoteCore

/// A conta GOAT: as chaves cifradas, as TVs guardadas na conta e como o telemóvel se acerta com elas. Os mesmos
/// ficheiros (contracts/account) que o AccountTest do Android lê.
extension CoreTests {
    static let account: [(String, () throws -> Void)] = [
        ("accountSecrets", accountSecrets),
        ("accountEntries", accountEntries),
        ("accountPlans", accountPlans),
    ]

    static func accountSecrets() throws {
        let secrets = try Contracts.object("account/secrets.json")
        try expect(AccountSecrets.keyText, secrets["keyText"] as? String ?? "")
        for bad in secrets["unreadable"] as? [String] ?? [] where bad.hasPrefix("v1:") && bad.count < 40 {
            if AccountSecrets.parts(bad) != nil { throw Failed(description: "\(bad) devia ser ilegível") }
        }
        #if canImport(CryptoKit)
        try expect(SHA256.hash(data: Data(AccountSecrets.keyText.utf8)).map { String(format: "%02x", $0) }.joined(),
                   secrets["keySha256"] as? String ?? "")
        let opened = AccountSecrets.open(secrets["sealed"] as? String ?? "").map { String(decoding: $0, as: UTF8.self) }
        try expect(opened, secrets["plain"] as? String)
        for bad in secrets["unreadable"] as? [String] ?? [] {
            if AccountSecrets.open(bad) != nil { throw Failed(description: "\(bad) abriu") }
        }
        let plain = Data("olá TV".utf8)
        let a = AccountSecrets.seal(plain) ?? ""
        let b = AccountSecrets.seal(plain) ?? ""
        if a == b { throw Failed(description: "o mesmo IV duas vezes") }
        try expect(AccountSecrets.open(a), plain)
        try expect(AccountSecrets.open(b), plain)
        #endif
    }

    static func accountEntries() throws {
        let tvs = try Contracts.object("account/tvs.json")
        for e in tvs["entries"] as? [[String: Any]] ?? [] {
            let id = e["id"] as? String ?? ""
            let value = e["value"] as? [String: Any] ?? [:]
            let tv = AccountTV(id: id, json: value)
            try expect("\(id): \(tv != nil)", "\(id): \(e["valid"] as? Bool ?? false)")
            guard let tv else { continue }
            try expect(tv.name, value["name"] as? String ?? "")
            try expect(tv.kind.rawValue, value["kind"] as? String ?? "")
            let port = e.keys.contains("port") ? e["port"] as? Int : value["port"] as? Int
            try expect("\(id): \(tv.port.map { Int($0) } as Int?)", "\(id): \(port as Int?)")
            if e.keys.contains("cert") { try expect(tv.cert, e["cert"] as? String) }
            try expect(AccountTV(id: tv.id, json: tv.json), tv)
        }
    }

    static func accountPlans() throws {
        let tvs = try Contracts.object("account/tvs.json")
        for p in tvs["plans"] as? [[String: Any]] ?? [] {
            let name = p["name"] as? String ?? ""
            func ids(_ key: String) -> [String] { p[key] as? [String] ?? [] }
            let local = ids("local").map { SavedTV(id: $0, name: $0, host: "1.2.3.4") }
            var account: [String: AccountTV] = [:]
            for id in ids("account") { account[id] = AccountTV(id: id, name: id, kind: .android, host: "1.2.3.4", port: nil, sealed: "v1:AAAA") }
            let plan = SharedTVs.plan(local: local, account: account, synced: Set(ids("synced")), forgetting: Set(ids("forgetting")))
            try expect("\(name): \(plan.importing.map(\.id))", "\(name): \(ids("import"))")
            try expect("\(name): \(plan.upload.map(\.id))", "\(name): \(ids("upload"))")
            try expect("\(name): \(plan.forget.map(\.id))", "\(name): \(ids("forget"))")
            try expect("\(name): \(SharedTVs.syncedAfter(plan, local: local, account: account).sorted())", "\(name): \(ids("syncedAfter").sorted())")
        }
    }
}
