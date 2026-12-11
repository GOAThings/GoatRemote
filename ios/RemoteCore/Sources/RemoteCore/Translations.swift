import Foundation

/// As traduções dos textos (Resources/translations/<língua>.json: inglês → texto), as mesmas que o Android lê. O inglês
/// e o português estão no código.
public enum Translations {
    /// O código da língua dos ficheiros a partir de um identificador como "pt-BR", "zh-Hans-CN" ou "id-ID".
    public static func code(_ identifier: String) -> String {
        let parts = identifier.replacingOccurrences(of: "_", with: "-").split(separator: "-").map { String($0) }
        let language = parts.first?.lowercased() ?? "en"
        switch language {
        case "pt": return parts.dropFirst().contains { $0.uppercased() == "BR" } ? "pt-BR" : "pt"
        case "in", "id": return "id"
        case "zh": return "zh-Hans"
        default: return language
        }
    }

    private static let lock = NSLock()
    private static var tables: [String: [String: String]] = [:]

    /// As traduções de `code`, lidas uma vez; vazio se a língua não tiver.
    public static func table(_ code: String) -> [String: String] {
        lock.lock()
        defer { lock.unlock() }
        if let table = tables[code] { return table }
        var table: [String: String] = [:]
        if let url = file(code),
           let data = try? Data(contentsOf: url),
           let decoded = try? JSONDecoder().decode([String: String].self, from: data) {
            table = decoded
        }
        tables[code] = table
        return table
    }

    /// O ficheiro da língua: nos recursos do pacote; no runner de Linux (swiftc sem SwiftPM, sem Bundle.module), na pasta
    /// que o CI diz em REMOTECORE_TRANSLATIONS.
    private static func file(_ code: String) -> URL? {
        #if SWIFT_PACKAGE
        return Bundle.module.url(forResource: code, withExtension: "json", subdirectory: "translations")
        #else
        guard let dir = ProcessInfo.processInfo.environment["REMOTECORE_TRANSLATIONS"] else { return nil }
        let url = URL(fileURLWithPath: dir).appendingPathComponent(code + ".json")
        return FileManager.default.fileExists(atPath: url.path) ? url : nil
        #endif
    }
}
