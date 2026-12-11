import Foundation

/// A conta GOAT do comando (opcional): o iPhone entra com um código do site, como o GoatLauncher, e o token só serve
/// para as rotas /api/remote/… (as TVs partilhadas e o controlo fora de casa). O mesmo que o Android (AccountApi.kt).
struct AccountAPI {
    /// Uma resposta: o estado HTTP (0 sem ligação), o corpo, o tipo. Nunca lança.
    struct Reply {
        var status: Int
        var body: Data?
        var type: String?
        var ok: Bool { (200..<300).contains(status) }
        var json: [String: Any]? { body.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] } }
        /// O `code` de um erro do servidor ({status, message, code}).
        var code: String? { (json?["code"] as? String).flatMap { $0.isEmpty ? nil : $0 } }
    }

    static let base = URL(string: "https://thegoat.systems/")!
    static let app = "remote"
    /// A maior resposta (a imagem do ecrã é até 300 KB, a lista de canais até 256 KB).
    static let maxBytes = 1 << 20
    static var client: String {
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1"
        return "goatremote/\(version) (ios)"
    }

    var token: () -> String?

    private static let session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 15
        config.urlCache = nil
        return URLSession(configuration: config, delegate: NoRedirects(), delegateQueue: nil)
    }()

    func start(deviceName: String) async -> Reply {
        await send("POST", "api/devices/start", ["app": Self.app, "device_name": deviceName], auth: false)
    }

    func poll(secret: String) async -> Reply { await send("POST", "api/devices/poll", ["device_secret": secret], auth: false) }

    func refresh() async -> Reply { await send("POST", "api/collections/devices/auth-refresh") }

    func logout(_ oldToken: String) async -> Reply { await send("POST", "api/devices/logout", authToken: oldToken) }

    func settings() async -> Reply { await send("GET", "api/remote/settings") }

    /// JSON Merge Patch em `account`, contra `rev` (409 com o estado atual se outro telemóvel mudou entretanto).
    func patchSettings(_ merge: [String: Any], rev: Int64?) async -> Reply {
        var body: [String: Any] = ["account_merge": merge]
        if let rev { body["account_rev"] = rev }
        return await send("PATCH", "api/remote/settings", body)
    }

    /// As TVs da conta com o GoatLauncher (as que se podem comandar fora de casa).
    func tvs() async -> Reply { await send("GET", "api/remote/tvs") }

    func command(device: String, name: String, args: [String: Any]? = nil) async -> Reply {
        var body: [String: Any] = ["device": device, "name": name]
        if let args { body["args"] = args }
        return await send("POST", "api/remote/command", body)
    }

    /// Espera (até 25 s) pela resposta da TV a um pedido: 200 com ela, 202 ainda não, 422 falhou, 410 expirou.
    func result(_ id: String) async -> Reply {
        let safe = id.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? id
        return await send("GET", "api/remote/command/" + safe, timeout: 35)
    }

    private func send(_ method: String, _ path: String, _ body: [String: Any]? = nil, auth: Bool = true, authToken: String? = nil,
                      timeout: TimeInterval = 15) async -> Reply {
        guard let url = URL(string: path, relativeTo: Self.base) else { return Reply(status: 0) }
        var request = URLRequest(url: url, timeoutInterval: timeout)
        request.httpMethod = method
        request.setValue(Self.client, forHTTPHeaderField: "X-Goat-Client")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let t = authToken ?? (auth ? token() : nil) { request.setValue(t, forHTTPHeaderField: "Authorization") }
        if let body {
            request.httpBody = try? JSONSerialization.data(withJSONObject: body)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        do {
            let (data, response) = try await Self.session.data(for: request)
            guard let http = response as? HTTPURLResponse, data.count <= Self.maxBytes else { return Reply(status: 0) }
            return Reply(status: http.statusCode, body: data, type: http.value(forHTTPHeaderField: "Content-Type"))
        } catch {
            return Reply(status: 0)
        }
    }

    /// O token não segue redireções para outro sítio.
    private final class NoRedirects: NSObject, URLSessionTaskDelegate {
        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                        newRequest request: URLRequest) async -> URLRequest? { nil }
    }
}
