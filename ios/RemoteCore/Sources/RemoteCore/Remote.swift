import Foundation

/// As teclas que se mandam (os códigos do Android, KeyEvent.KEYCODE_*).
public enum Key: Int, CaseIterable, Sendable {
    case home = 3, back = 4
    case num0 = 7, num1, num2, num3, num4, num5, num6, num7, num8, num9
    case up = 19, down = 20, left = 21, right = 22, center = 23
    case volumeUp = 24, volumeDown = 25, power = 26
    case enter = 66, delete = 67
    case menu = 82, search = 84
    case playPause = 85, stop = 86, next = 87, previous = 88, rewind = 89, fastForward = 90
    case mute = 164, info = 165, channelUp = 166, channelDown = 167, guide = 172
    case captions = 175, settings = 176, input = 178
    case audioTrack = 222, wakeup = 224, lastChannel = 229
}

/// Carregar e largar, ou carregar e manter (início e fim do toque longo).
public enum KeyDirection: Int, Sendable {
    case startLong = 1, endLong = 2, short = 3
}

/// O que a TV conta: ligada ou não, volume, app aberta.
public struct TVState: Equatable, Sendable {
    public var isOn: Bool?
    public var volume: Int?
    public var maxVolume: Int?
    public var muted: Bool?
    /// Se dá para mudar o volume (a Apple TV só consegue com HDMI-CEC ou colunas dela; por infravermelhos é o
    /// comando físico que fala com a TV).
    public var volumeControl = true
    public var currentApp: String?
    public var model: String?
    public var vendor: String?
    /// Sobe cada vez que a TV abre uma caixa de texto (o iPhone mostra o teclado).
    public var keyboardRequests = 0
    /// O que a caixa de texto já tem e o nome dela (ex.: "Pesquisar").
    public var textValue = ""
    public var textLabel: String?
    /// A TV diz o que a caixa de texto tem (o Nuvio, os teclados do sistema). Sem isto (o YouTube) não se sabe.
    public var textShared = false

    public init() {}
}

/// O comando (porta 6466), sem a ligação: recebe as mensagens da TV, devolve as respostas e guarda o estado.
///
/// RemoteMessage: remote_configure 1 {code1 1, device_info 2 {model 1, vendor 2, unknown1 3, unknown2 4,
/// package_name 5, app_version 6}}, remote_set_active 2 {active 1}, remote_error 3, remote_ping_request 8 {val1 1},
/// remote_ping_response 9 {val1 1}, remote_key_inject 10 {key_code 1, direction 2}, remote_ime_key_inject 20
/// {app_info 1 {app_package 12}}, remote_ime_show_request 22 {remote_text_field_status 2 {value 2, label 6}},
/// remote_ime_batch_edit 21 {ime_counter 1, field_counter 2, edit_info 3 {insert 1,
/// text_field_status 2 {start 1, end 2, value 3}}}, remote_start 40 {started 1}, remote_set_volume_level 50
/// {player_model 3, volume_max 6, volume_level 7, volume_muted 8}, remote_app_link_launch_request 90 {app_link 1}.
public struct RemoteProtocol: Sendable {
    public static let port: UInt16 = 6466
    /// PING, KEY, IME, POWER, VOLUME, APP_LINK.
    public static let features = 1 | 2 | 4 | 32 | 64 | 512

    public private(set) var state = TVState()
    /// Já se pode mandar teclas (a TV mandou set_active e respondemos).
    public private(set) var ready = false
    private var imeCounter = 0
    /// As funções que a TV aceita e nós também (a resposta ao configure e ao set_active).
    private var active = RemoteProtocol.features
    private var fieldCounter = 0
    /// O que a caixa de texto da TV tem, segundo nós (o que lá estava mais o que já escrevemos).
    private var typed = ""
    /// Os últimos textos que mandámos: a TV confirma cada edição com atraso, e esses ecos não são novidade.
    private var sent: [String] = []
    /// O teclado da TV está aberto (para não reabrir a folha do telemóvel a cada eco de uma edição).
    private var imeOpen = false
    /// O texto que se quer na TV e ainda não foi todo (nil: nada por mandar).
    private var wanted: String?
    /// Quando foi a edição cuja confirmação se espera (0: não se espera nenhuma).
    private var waitingSince = 0
    /// Sem teclado aberto na TV: se o último passo foi Apagar, e quando foi (ver pumpFrames).
    private var lastBlindDelete: Bool?
    private var lastBlindAt = 0
    /// Há texto por mandar: quem liga tem de chamar pump quando a espera pela confirmação acabar.
    public var pending: Bool { wanted != nil }
    /// Quanto se espera pela confirmação de uma edição antes de mandar a seguinte na mesma (ms).
    public static let confirmMs = 400

    public static func nowMs() -> Int { Int(DispatchTime.now().uptimeNanoseconds / 1_000_000) }
    private let model: String
    private let appVersion: String

    public init(model: String, appVersion: String) {
        self.model = model
        self.appVersion = appVersion
    }

    /// Trata uma mensagem da TV; devolve o que há a responder (ou o texto que esperava pela confirmação).
    public mutating func handle(_ frame: [UInt8], now: Int = RemoteProtocol.nowMs()) throws -> [Data] {
        let m = try ProtoMessage(frame)
        if m.has(1) {
            let configure = m.message(1)
            let info = configure.message(2)
            state.model = info.string(1).isEmpty ? nil : info.string(1)
            state.vendor = info.string(2).isEmpty ? nil : info.string(2)
            active = Self.features & configure.int(1)
            let device = Proto().string(1, model).string(2, "Apple").varint(3, 1).string(4, "1")
                .string(5, "cc.slokker.goatremote").string(6, appVersion)
            return [Frame.encode(Proto().message(1, Proto().varint(1, active).message(2, device)))]
        }
        if m.has(2) {
            ready = true
            return [Frame.encode(Proto().message(2, Proto().varint(1, active)))]
        }
        if m.has(8) {
            return [Frame.encode(Proto().message(9, Proto().varint(1, m.message(8).int(1))))]
        }
        if m.has(40) {
            state.isOn = m.message(40).bool(1)
        } else if m.has(50) {
            let v = m.message(50)
            state.maxVolume = Self.volume(v.int(6))
            state.volume = Self.volume(v.int(7))
            state.muted = v.bool(8)
        } else if m.has(20) {
            let ime = m.message(20)
            let app = ime.message(1)
            if Self.isPackageName(app.string(12)) { state.currentApp = app.string(12) }
            // Com o campo de texto: o teclado da TV abriu (o Nuvio, por exemplo, só manda esta). Os contadores
            // daqui são os que a TV aceita nas edições: com outros, ignora o que se escreve.
            if ime.has(2) {
                imeCounter = app.int(1)
                return textField(ime.message(2), now: now)
            }
            keyboardClosed()
        } else if m.has(21) {
            let edit = m.message(21)
            if edit.has(3) {
                imeCounter = edit.int(1)
                fieldCounter = edit.int(2)
            } else {
                // Sem edições: a TV fechou o teclado (os contadores que traz não servem para escrever).
                keyboardClosed()
            }
        } else if m.has(22) {
            // O campo abriu, ou a TV confirma uma edição (com um contador novo, que a edição seguinte tem de levar).
            return textField(m.message(22).message(2), now: now)
        }
        return []
    }

    /// O teclado fechou ou mudou-se de app: o texto que se sabia era daquele campo. Esquece-se, para a folha do
    /// telemóvel não abrir com o texto de outra app (e a primeira tecla não apagar o que lá não está).
    private mutating func keyboardClosed() {
        imeOpen = false
        typed = ""
        sent.removeAll()
        wanted = nil
        waitingSince = 0
        state.textValue = ""
        state.textLabel = nil
        state.textShared = false
    }

    /// A folha do teclado abriu. Se a TV não diz o que a caixa tem (o YouTube), não se sabe se o que se escreveu da
    /// outra vez ainda lá está: começa-se do zero, para nunca se mandar um Apagar a mais (com a caixa vazia, o YouTube
    /// trata-o como Voltar e sai da pesquisa).
    public mutating func startTyping() {
        guard !imeOpen else { return }
        typed = ""
        sent.removeAll()
        wanted = nil
        waitingSince = 0
        lastBlindDelete = nil
        state.textValue = ""
    }

    private mutating func textField(_ field: ProtoMessage, now: Int) -> [Data] {
        if field.has(1) { fieldCounter = field.int(1) }
        let value = field.string(2)
        // Um eco atrasado de algo que já mandámos não muda nada; o resto mudou na TV (o campo abriu, a app limpou-o…).
        let echo = imeOpen && sent.contains { $0.unicodeScalars.elementsEqual(value.unicodeScalars) }
        if !echo {
            typed = value
            sent.removeAll()
        }
        state.textValue = wanted ?? typed
        let label = field.string(6)
        state.textLabel = label.isEmpty ? (imeOpen ? state.textLabel : nil) : label
        if !imeOpen { state.keyboardRequests += 1 }
        state.textShared = true
        imeOpen = true
        // Confirmada: já se pode mandar o passo seguinte.
        waitingSince = 0
        return pumpFrames(now)
    }

    /// O que a TV diz ser a app aberta só conta se for um nome de pacote, de tamanho razoável (fica guardado).
    public static func isPackageName(_ value: String) -> Bool {
        guard !value.utf8.isEmpty, value.utf8.count <= 255 else { return false }
        var previous = UInt8(ascii: ".")
        for c in value.utf8 {
            switch c {
            case 0x30...0x39, 0x41...0x5A, 0x5F, 0x61...0x7A: break
            case 0x2E where previous != 0x2E: break
            default: return false
            }
            previous = c
        }
        return previous != 0x2E
    }

    /// Um volume da TV é um número pequeno; o que vier fora disso fica no limite.
    static func volume(_ value: Int) -> Int { min(max(value, 0), 100_000) }

    /// Se a mensagem é um erro da TV, os campos do pedido que ela recusou. Não acaba com a ligação: a TV continua lá.
    public static func reportedError(_ frame: [UInt8]) -> String? {
        guard let m = try? ProtoMessage(frame), m.has(3) else { return nil }
        return m.message(3).message(2).description
    }

    public func key(_ key: Key, _ direction: KeyDirection = .short) -> Data {
        keyCode(key.rawValue, direction)
    }

    public func keyCode(_ code: Int, _ direction: KeyDirection = .short) -> Data {
        Frame.encode(Proto().message(10, Proto().varint(1, code).varint(2, direction.rawValue)))
    }

    /// Põe [text] no campo de texto aberto na TV. A TV não substitui o campo: insere o que recebe no cursor.
    /// Por isso manda-se só a diferença para o que já lá está: Apagar por cada letra a menos, e o texto novo.
    ///
    /// Com o teclado da TV aberto, cada edição muda o contador do campo, e a TV deita fora uma edição que chegue com
    /// o contador antigo. Por isso manda-se um passo de cada vez e espera-se pela confirmação (que traz o contador
    /// novo); o que se escrever entretanto junta-se ao passo seguinte. Sem teclado aberto (a TV não confirma nada,
    /// ex. o YouTube) vai tudo de uma vez.
    public mutating func text(_ text: String, now: Int = RemoteProtocol.nowMs()) -> Data {
        wanted = text
        state.textValue = text
        return pump(now: now)
    }

    /// Manda o que falta do texto, se já não se está à espera de uma confirmação (ou se ela já tardou demais).
    public mutating func pump(now: Int = RemoteProtocol.nowMs()) -> Data {
        pumpFrames(now).reduce(Data(), +)
    }

    private mutating func pumpFrames(_ now: Int) -> [Data] {
        guard let target = wanted else { return [] }
        if waitingSince != 0, now - waitingSince < Self.confirmMs { return [] }
        waitingSince = 0
        var out: [Data] = []
        while true {
            if typed == target {
                wanted = nil
                return out
            }
            if !imeOpen {
                // Sem teclado aberto (o YouTube), os Apagar e as letras seguem caminhos diferentes na TV e trocam de
                // ordem ("lion king", 4 Apagar e "cub" deu "lion kin"). Entre um e outro espera-se um pouco.
                let deleting = deletes(target)
                if let last = lastBlindDelete, deleting != last, now - lastBlindAt < Self.confirmMs {
                    waitingSince = lastBlindAt
                    return out
                }
                lastBlindDelete = deleting
                lastBlindAt = now
            }
            guard let edit = nextEdit(target) else {
                wanted = nil
                return out
            }
            out.append(edit)
            if imeOpen {
                waitingSince = now
                return out
            }
        }
    }

    /// O próximo passo para [target] é Apagar.
    private func deletes(_ target: String) -> Bool {
        let old = Array(typed.unicodeScalars), new = Array(target.unicodeScalars)
        var same = 0
        while same < old.count, same < new.count, old[same] == new[same] { same += 1 }
        return same < old.count
    }

    /// Um passo para ir de typed a [target]: Apagar a última letra que sobra, ou inserir o que falta.
    private mutating func nextEdit(_ target: String) -> Data? {
        let old = Array(typed.unicodeScalars), new = Array(target.unicodeScalars)
        if old == new { return nil }
        var same = 0
        while same < old.count, same < new.count, old[same] == new[same] { same += 1 }
        let edit: Data
        if same < old.count {
            typed = String(String.UnicodeScalarView(old.dropLast()))
            edit = key(.delete)
        } else {
            edit = insert(String(String.UnicodeScalarView(new[same...])))
            typed = target
        }
        sent.append(typed)
        if sent.count > 64 { sent.removeFirst() }
        return edit
    }

    private func insert(_ text: String) -> Data {
        // O cursor no fim (em caracteres Unicode, como o cliente de referência).
        let end = max(text.unicodeScalars.count - 1, 0)
        let status = Proto().varint(1, end).varint(2, end).string(3, text)
        let edit = Proto().varint(1, imeCounter).varint(2, fieldCounter).message(3, Proto().varint(1, 1).message(2, status))
        return Frame.encode(Proto().message(21, edit))
    }

    /// Abre uma app por link (ex.: https://www.youtube.com, market://launch?id=…).
    public func appLink(_ link: String) -> Data {
        Frame.encode(Proto().message(90, Proto().string(1, link)))
    }
}

/// O volume pelo GoatLauncher (POST /volume/…): as mesmas regras no comando e nos Atalhos.
public enum LauncherVolume {
    public enum Outcome: Equatable, Sendable {
        case done
        /// Não há launcher nesta TV: a tecla é segura.
        case noLauncher
        /// Pode haver launcher e ele não respondeu: nunca a tecla, que podia reiniciar a TV.
        case didntAnswer
    }

    /// O fim do caminho no launcher para uma tecla de volume; nil nas outras.
    public static func path(_ key: Key) -> String? {
        switch key {
        case .volumeUp: return "up"
        case .volumeDown: return "down"
        case .mute: return "mute"
        default: return nil
        }
    }

    /// O que fazer com a resposta, sabendo o que está guardado sobre o launcher. Um 404 ou uma recusa só querem dizer
    /// que não há launcher numa TV onde nunca se viu nenhum.
    public static func outcome(known: Bool?, status: Int, refused: Bool) -> Outcome {
        if status == 200 { return .done }
        return (status == 404 || refused) && known != true ? .noLauncher : .didntAnswer
    }
}

/// Como as TVs se anunciam na rede (Bonjour).
public enum Discovery {
    public static let serviceType = "_androidtvremote2._tcp"
}
