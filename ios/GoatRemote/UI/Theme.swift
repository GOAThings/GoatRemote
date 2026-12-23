import CoreText
import RemoteCore
import SwiftUI
import UIKit

/// O visual do GoatTV no telemóvel: fundo azul-noite, cartões opacos e o azul→roxo de destaque; ou o mesmo em branco
/// (Mais → Opções → Tema). As cores seguem o modo do ecrã (o preferredColorScheme da app escolhe-o).
enum Theme {
    typealias L = ThemeTokens.Light
    static let background = dynamic(ThemeTokens.background, L.background)
    /// O fundo das folhas.
    static let surface = dynamic(ThemeTokens.surface, L.surface)
    /// Cartões e tabuleiros (a área das setas, listas, teclas do Mais).
    static let card = dynamic(ThemeTokens.card, L.card)
    /// Botões e o que está dentro de um cartão.
    static let surfaceHigh = dynamic(ThemeTokens.surfaceHigh, L.surfaceHigh)
    static let surfacePressed = dynamic(ThemeTokens.surfacePressed, L.surfacePressed)
    static let accent = Color(hex: ThemeTokens.accent)
    static let accent2 = Color(hex: ThemeTokens.accent2)
    static let power = Color(hex: ThemeTokens.power)
    static let green = Color(hex: ThemeTokens.green)
    static let orange = Color(hex: 0xFF9F0A)
    static let teal = Color(hex: 0x2DD4BF)
    static let text = dynamic(ThemeTokens.text, L.text)
    static let dim = dynamic(ThemeTokens.dim, L.dim, ThemeTokens.dimAlpha, L.dimAlpha)
    static let faint = dynamic(ThemeTokens.dim, L.dim, ThemeTokens.faintAlpha, L.faintAlpha)
    static let line = dynamic(0xFFFFFF, L.line, ThemeTokens.lineAlpha, L.lineAlpha)
    /// O botão principal (voltar) e o que está escolhido: branco no escuro, azul-noite no branco.
    static let primary = dynamic(0xFFFFFF, L.primary)
    static let primaryPressed = dynamic(0xD9DAE0, 0x2C3650)
    static let onPrimary = dynamic(0x000000, 0xFFFFFF)
    /// O contorno da roda das setas e as divisões entre elas.
    static let wheel = dynamic(0xFFFFFF, L.line, 0.13, 0.14)
    /// Dentro da roda das setas.
    static let wheelFill = dynamic(0xFFFFFF, 0xFFFFFF, 0.025, 0.45)
    /// Fundo de um interruptor (os modos do comando, o tema).
    static let chip = dynamic(0x000000, L.line, 0.35, 0.08)
    static let heroTop = dynamic(ThemeTokens.heroTop, L.heroTop)
    static let heroBottom = dynamic(ThemeTokens.heroBottom, L.heroBottom)
    /// A sombra suave dos botões brancos no tema branco (no escuro não há).
    static let keyShadow = dynamic(0x000000, L.line, 0, 0.10)
    /// A estrela dos canais favoritos.
    static let favorite = Color(hex: ThemeTokens.favorite)
    static let gradient = LinearGradient(colors: [accent, accent2], startPoint: .topLeading, endPoint: .bottomTrailing)

    /// Uma cor para o escuro e outra para o branco.
    private static func dynamic(_ dark: UInt32, _ light: UInt32, _ darkAlpha: Double = 1, _ lightAlpha: Double = 1) -> Color {
        Color(uiColor: UIColor { traits in
            traits.userInterfaceStyle == .light ? UIColor(hex: light, alpha: lightAlpha) : UIColor(hex: dark, alpha: darkAlpha)
        })
    }
}

extension UIColor {
    convenience init(hex: UInt32, alpha: Double = 1) {
        self.init(red: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255, blue: CGFloat(hex & 0xFF) / 255,
                  alpha: CGFloat(alpha))
    }
}

/// Os botões do comando: quadrados de cantos redondos, como no GoatTV.
enum Shapes {
    static let key: CGFloat = 8
    /// A área das setas, da superfície e dos números, e o cartão do canal.
    static let panel: CGFloat = 12
}

private struct PanelCornerKey: EnvironmentKey {
    static let defaultValue = Shapes.panel
}

extension EnvironmentValues {
    /// The corners of the pad, the channel card and the panel: rounder on an iPad.
    var panelCorner: CGFloat {
        get { self[PanelCornerKey.self] }
        set { self[PanelCornerKey.self] = newValue }
    }
}

/// O fundo do cartão do que está a dar: o gradiente do GoatTV e um brilho no canto.
struct HeroBackground<S: Shape>: View {
    let shape: S
    var glow = 0.22

    var body: some View {
        shape.fill(LinearGradient(colors: [Theme.heroTop, Theme.heroBottom], startPoint: .topLeading, endPoint: .bottomTrailing))
            .overlay {
                GeometryReader { geo in
                    RadialGradient(colors: [Theme.accent.opacity(glow), .clear], center: UnitPoint(x: 0.8, y: 0.1),
                                   startRadius: 0, endRadius: max(geo.size.width, geo.size.height) * 0.7)
                }
                .clipShape(shape)
            }
    }
}

/// O tabuleiro liso da área das setas, da superfície e dos números.
struct TrayBackground: View {
    @Environment(\.panelCorner) private var corner

    var body: some View {
        RoundedRectangle(cornerRadius: corner, style: .continuous).fill(Theme.card)
    }
}

extension Color {
    init(hex: UInt32) {
        self.init(red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }
}

/// Fundo opaco numa forma qualquer: botão (mais claro enquanto se carrega, com uma sombra suave no branco) ou cartão.
struct GlassBackground<S: InsettableShape>: View {
    let shape: S
    var pressed = false
    var card = false

    var body: some View {
        if card {
            shape.fill(pressed ? Theme.surfaceHigh : Theme.card)
        } else {
            shape.fill(pressed ? Theme.surfacePressed : Theme.surfaceHigh)
                .shadow(color: Theme.keyShadow, radius: 4, y: 2)
        }
    }
}

extension View {
    /// O fundo das peças, como no GoatTV: botões ([interactive]) ou cartões.
    func liquidGlass<S: InsettableShape>(_ shape: S, interactive: Bool = true, pressed: Bool = false) -> some View {
        background(GlassBackground(shape: shape, pressed: pressed, card: !interactive))
    }
}

/// Inter 4 (OFL), the font of every Goat app, read from the app's file: weight and optical size (like SF Pro Text / Display) set through the font's variations.
@MainActor
enum GoatFont {
    private static let descriptor: CTFontDescriptor? = {
        guard let url = Bundle.main.url(forResource: "inter", withExtension: "ttf"),
              let all = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor] else { return nil }
        return all.first
    }()
    private static var cache: [String: Font] = [:]
    /// O eixo "wght" da fonte.
    private static let weightAxis = 0x77676874
    /// The "opsz" axis: Inter's optical size, from 14 (text) to 32 (display).
    private static let opticalSizeAxis = 0x6F70737A

    static func font(_ size: CGFloat, _ weight: Font.Weight) -> Font {
        let key = "\(size)/\(value(weight))"
        if let font = cache[key] { return font }
        let font = coreText(size, weight).map { Font($0) } ?? .system(size: size, weight: weight)
        cache[key] = font
        return font
    }

    private static func coreText(_ size: CGFloat, _ weight: Font.Weight) -> CTFont? {
        guard let descriptor else { return nil }
        let weighted = CTFontDescriptorCreateCopyWithVariation(descriptor, NSNumber(value: weightAxis) as CFNumber, value(weight))
        let varied = CTFontDescriptorCreateCopyWithVariation(weighted, NSNumber(value: opticalSizeAxis) as CFNumber, min(max(size, 14), 32))
        return CTFontCreateWithFontDescriptor(varied, size, nil)
    }

    /// How wide a text on one line is, to share a row between names.
    static func width(_ text: String, _ size: CGFloat, _ weight: Font.Weight) -> CGFloat {
        let font = coreText(size, weight) ?? CTFontCreateWithName("Helvetica" as CFString, size, nil)
        let line = CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: [.init(kCTFontAttributeName as String): font]))
        return CTLineGetTypographicBounds(line, nil, nil, nil)
    }

    private static func value(_ weight: Font.Weight) -> CGFloat {
        switch weight {
        case .ultraLight, .thin, .light: return 300
        case .medium: return 500
        case .semibold: return 600
        case .bold: return 700
        case .heavy, .black: return 800
        default: return 400
        }
    }
}

extension Font {
    /// Inter at a fixed size.
    @MainActor static func goat(_ size: CGFloat, _ weight: Font.Weight = .regular) -> Font { GoatFont.font(size, weight) }

    /// Inter at the size of an iOS text style (grows with Dynamic Type).
    @MainActor static func goat(_ style: Font.TextStyle, _ weight: Font.Weight? = nil) -> Font {
        let (size, ui, base) = metrics(style)
        return GoatFont.font(UIFontMetrics(forTextStyle: ui).scaledValue(for: size).rounded(), weight ?? base)
    }

    private static func metrics(_ style: Font.TextStyle) -> (CGFloat, UIFont.TextStyle, Font.Weight) {
        switch style {
        case .largeTitle: return (34, .largeTitle, .regular)
        case .title: return (28, .title1, .regular)
        case .title2: return (22, .title2, .regular)
        case .title3: return (20, .title3, .regular)
        case .headline: return (17, .headline, .semibold)
        case .subheadline: return (15, .subheadline, .regular)
        case .callout: return (16, .callout, .regular)
        case .footnote: return (13, .footnote, .regular)
        case .caption: return (12, .caption1, .regular)
        case .caption2: return (11, .caption2, .regular)
        default: return (17, .body, .regular)
        }
    }
}

/// Um botão do comando: toque curto, ou carregar e manter (manda o início e o fim do toque longo à TV).
struct PressArea<Label: View>: View {
    let onTap: () -> Void
    var onHold: ((Bool) -> Void)?
    let label: (_ pressed: Bool) -> Label

    @State private var pressed = false
    @State private var holding = false
    @State private var holdTask: Task<Void, Never>?
    /// O que se desenha: num toque rápido o botão acendia e apagava antes de se ver; fica aceso pelo menos 0,12 s.
    @State private var lit = false
    @State private var downAt = Date()
    @State private var release: Task<Void, Never>?

    init(onTap: @escaping () -> Void, onHold: ((Bool) -> Void)? = nil, @ViewBuilder label: @escaping (_ pressed: Bool) -> Label) {
        self.onTap = onTap
        self.onHold = onHold
        self.label = label
    }

    var body: some View {
        label(lit)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        guard !pressed else { return }
                        pressed = true
                        release?.cancel()
                        lit = true
                        downAt = Date()
                        guard let onHold else { return }
                        holdTask = Task { @MainActor in
                            try? await Task.sleep(nanoseconds: Gestures.nanoseconds(Gestures.Key.holdMs))
                            guard !Task.isCancelled, pressed else { return }
                            holding = true
                            onHold(true)
                        }
                    }
                    .onEnded { _ in
                        holdTask?.cancel()
                        if holding { onHold?(false) } else { onTap() }
                        holding = false
                        pressed = false
                        let wait = max(0, Double(Gestures.Key.litMinMs) / 1000 - Date().timeIntervalSince(downAt))
                        release = Task { @MainActor in
                            try? await Task.sleep(nanoseconds: UInt64(wait * 1_000_000_000))
                            guard !Task.isCancelled else { return }
                            lit = false
                        }
                    }
            )
            .animation(.spring(response: 0.22, dampingFraction: 0.6), value: lit)
            // A manter quando o botão sai do ecrã (uma folha que fecha, a TV que se desliga): acaba-se o toque longo (B5).
            .onDisappear {
                holdTask?.cancel()
                if holding { onHold?(false) }
                holding = false
                pressed = false
            }
    }
}

/// Botão com um símbolo, redondo ou de cantos redondos. [filled]: o botão principal (voltar), branco no escuro e azul-noite no branco.
struct GlassKey: View {
    let symbol: String
    var size: CGFloat = 60
    var tint: Color = Theme.text
    var filled = false
    /// nil: redondo; senão, os cantos deste raio.
    var cornerRadius: CGFloat? = nil
    /// O que o VoiceOver diz (o [id] é para os testes de interface).
    let label: String
    let id: String
    let onTap: () -> Void
    var onHold: ((Bool) -> Void)?

    private var shape: RoundedRectangle { RoundedRectangle(cornerRadius: cornerRadius ?? size / 2, style: .continuous) }

    var body: some View {
        PressArea(onTap: onTap, onHold: onHold) { pressed in
            Image(systemName: symbol)
                .font(.system(size: size * 0.34, weight: filled ? .semibold : .medium))
                .foregroundStyle(filled ? Theme.onPrimary : tint)
                .frame(width: size, height: size)
                .background {
                    if filled { shape.fill(pressed ? Theme.primaryPressed : Theme.primary) } else { GlassBackground(shape: shape, pressed: pressed) }
                }
                .scaleEffect(pressed ? 0.92 : 1)
        }
        .accessibilityElement()
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier(id)
        .accessibilityLabel(label)
    }
}
