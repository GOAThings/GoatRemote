import Foundation
@testable import RemoteCore

/// As traduções (Resources/translations, as mesmas que o Android lê): todas as línguas com todos os textos. O mesmo que
/// o TranslationsTest do Android.
extension CoreTests {
    static let translationCodes = ["ar", "de", "es", "fr", "hi", "id", "it", "ja", "ko", "pt-BR", "ru", "tr", "zh-Hans", "pl", "nl", "ro", "uk", "el", "sv"]

    static func placeholders(_ text: String) -> [String] {
        var out: [String] = []
        var rest = Substring(text)
        while let open = rest.firstIndex(of: "{") {
            let after = rest[rest.index(after: open)...]
            if let close = after.firstIndex(of: "}"), after[after.startIndex..<close].allSatisfy(\.isNumber), close > after.startIndex {
                out.append(String(rest[open...close]))
                rest = rest[rest.index(after: close)...]
            } else {
                rest = after
            }
        }
        return out.sorted()
    }

    static func translations() throws {
        let json = try Contracts.object("strings.json")
        guard let strings = json["strings"] as? [String: [String: Any]] else { throw Failed(description: "strings.json") }
        var english = Set<String>()
        for entry in strings.values {
            for text in [entry["en"] as? String, (entry["android"] as? [String: String])?["en"], (entry["ios"] as? [String: String])?["en"]] {
                if let text { english.insert(text.replacingOccurrences(of: "{phone}", with: "phone")) }
            }
        }
        let first = Set(Translations.table(translationCodes[0]).keys)
        if first.isEmpty { throw Failed(description: "sem traduções (Bundle.module ou REMOTECORE_TRANSLATIONS)") }
        for code in translationCodes {
            let table = Translations.table(code)
            try expect("\(code): \(Set(table.keys) == first)", "\(code): true")
            for (en, text) in table {
                if text.trimmingCharacters(in: .whitespaces).isEmpty { throw Failed(description: "\(code): vazio em \(en)") }
                try expect("\(code) \(en): \(placeholders(text))", "\(code) \(en): \(placeholders(en))")
            }
        }
        let missing = english.filter { !first.contains($0) && !first.contains($0.replacingOccurrences(of: "phone", with: "iPhone")) }
        try expect(missing.sorted(), [])
        // A text that names the device is there for an iPad too.
        let named = first.filter { $0.contains("iPhone") }
        if named.count < 5 { throw Failed(description: "iPhone: \(named)") }
        try expect(named.filter { !first.contains($0.replacingOccurrences(of: "iPhone", with: "iPad")) }.sorted(), [])
        defer { Strings.language = nil }
        Strings.language = "de-DE"
        try expect(Strings.moveUp, Translations.table("de")["Up"] ?? "?")
        try expect(Strings.format("Forget {0}?", "Esquecer {0}?", "Sala"), (Translations.table("de")["Forget {0}?"] ?? "?").replacingOccurrences(of: "{0}", with: "Sala"))
        Strings.tablet = true
        defer { Strings.tablet = false }
        try expect(Strings.phoneVolumeButtons, Translations.table("de")["iPad volume buttons"] ?? "?")
        Strings.language = "pt-BR"
        try expect(Strings.pick("No such text", "Não há"), "Não há")
        Strings.language = "pt-PT"
        try expect(Strings.format("Forget {0}?", "Esquecer {0}?", "Sala"), "Esquecer Sala?")
        Strings.language = "xx"
        try expect(Strings.moveUp, "Up")
        try expect(Translations.code("zh-Hans-CN"), "zh-Hans")
        try expect(Translations.code("in-ID"), "id")
        try expect(Translations.code("pt_BR"), "pt-BR")
    }
}
