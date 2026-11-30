import Foundation

/// Uma app instalada na TV, como o GoatLauncher a dá.
public struct TVApp: Decodable, Identifiable, Hashable, Sendable {
    public let package: String
    public let label: String
    /// Tem banner de TV (16:9); senão é um ícone sobre a [color].
    public let banner: Bool
    public let color: String?

    public init(package: String, label: String, banner: Bool, color: String?) {
        self.package = package
        self.label = label
        self.banner = banner
        self.color = color
    }

    private enum CodingKeys: String, CodingKey { case package, label, banner, color }

    /// Como no Android: o pacote e o nome são obrigatórios; sem banner (ou com outro tipo) é um ícone, e uma cor que
    /// não se lê fica nil. Uma app mal descrita fica de fora (Lenient), e as outras contam.
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        package = try c.decode(String.self, forKey: .package)
        label = try c.decode(String.self, forKey: .label)
        banner = (try? c.decodeIfPresent(Bool.self, forKey: .banner)) ?? false
        color = (try? c.decodeIfPresent(String.self, forKey: .color)) ?? nil
    }

    public var id: String { package }
    public var link: String { "market://launch?id=\(package)" }
}

/// Um elemento de uma lista que, se não se ler, fica nil em vez de estragar a lista toda.
public struct Lenient<T: Decodable>: Decodable {
    public let value: T?

    public init(from decoder: Decoder) throws {
        value = try? T(from: decoder)
    }
}

/// O que o GoatLauncher da TV dá na porta 6470 (GoatLauncher data/PhoneRoutes.kt; contracts/launcher-6470). O mesmo
/// que o Android faz (data/LauncherApps.kt).
public enum LauncherApps {
    public static let port = 6470
    /// GET /apps: mais do que isto não é o GoatLauncher.
    public static let maxBytes = 2 << 20

    /// Lê a resposta de /apps. O que não for uma lista dá erro; uma app mal descrita fica de fora e as outras contam.
    public static func parse(_ data: Data) throws -> [TVApp] {
        let list = try JSONDecoder().decode([Lenient<TVApp>].self, from: data)
        var seen = Set<String>()
        return list.compactMap(\.value).filter { seen.insert($0.package).inserted }
    }

    /// POST /open/<pacote>: tudo menos 200 (o 409 é o launcher sem o serviço de acessibilidade) abre pelo link do comando.
    public static func openFallsBack(status: Int) -> Bool { status != 200 }

    /// POST /open/<pacote>: sem resposta (a TV a acordar, uma ligação velha, o launcher a arrancar) ou 409 (o serviço de
    /// acessibilidade ainda a ligar-se depois de o launcher arrancar) tenta outra vez antes do link.
    public static func openRetries(status: Int) -> Bool { status == 0 || status == 409 }
    /// 409: o launcher só abre apps a partir do fundo sendo o ecrã inicial com o ecrã vivo, ou à vista. O Home do
    /// comando põe-no assim; carrega-se uma vez antes de tentar outra vez.
    public static func pressesHome(status: Int) -> Bool { status == 409 }
    /// A pausa entre tentativas, e até quando (desde o toque) se insiste no launcher.
    public static let openRetryMs = 1000
    public static let openPatienceMs = 8000
}

/// Os links market://launch do comando. A SHIELD responde com um erro sobre a mensagem 90 e fecha a ligação: uma TV
/// que fecha até [refusalWindowMs] depois de um fica marcada (por TV, "appLinks") e não recebe mais.
public enum AppLinks {
    public static let refusalWindowMs = 3000

    public static func isMarket(_ link: String) -> Bool { link.hasPrefix("market://") }

    public static func refused(closedAfterMs: Int) -> Bool { closedAfterMs >= 0 && closedAfterMs <= refusalWindowMs }
}
