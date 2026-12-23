import RemoteCore
import SwiftUI

/// O comando, com o visual do GoatTV: em cima o nome da TV (tocar escolhe outra), som e ligar; o canal do GoatTV quando
/// ele está a dar; ao meio a superfície de toque ou as setas; em baixo play/pausa, voltar e início, e por cima destes
/// uma fila com teclado, apps, recuar/avançar e mais. On an iPad the rest is beside the pad instead of in sheets: see
/// `TabletRemoteView`.
struct RemoteView: View {
    @Environment(RemoteModel.self) private var model
    /// The window's size picks the layout.
    let window: CGSize
    /// A folha aberta por cima do comando (uma de cada vez). O teclado e o emparelhamento vêm do modelo e substituem-na.
    @State private var sheet: RemoteSheet?
    @State private var volumeVisible = false
    @State private var volumeToken = 0

    var body: some View {
        @Bindable var model = model
        let shape = RemoteShape.of(width: window.width, height: window.height)
        ZStack {
            if shape == .phone {
                PhoneRemote(volumeVisible: volumeVisible) { sheet = $0 }
            } else {
                TabletRemoteView(shape: shape, shortSide: min(window.width, window.height), volumeVisible: volumeVisible) { sheet = $0 }
            }
        }
        .background {
            if model.volumeButtons, model.status == .connected {
                VolumeButtonsHost { up in model.press(up ? .volumeUp : .volumeDown) }
                    .frame(width: 1, height: 1)
                    .allowsHitTesting(false)
            }
        }
        .onChange(of: model.volumeChanged) { _, _ in showVolume() }
        .onChange(of: model.closeSheets) { _, _ in
            sheet = nil
            model.showKeyboard = false
        }
        .onChange(of: model.showKeyboard) { _, show in
            // A TV pediu o teclado com outra folha aberta: fecha-se essa e abre-se o teclado a seguir.
            guard show, sheet != nil else { return }
            model.showKeyboard = false
            sheet = nil
            Task {
                try? await Task.sleep(nanoseconds: SheetHandoff.nanoseconds)
                model.showKeyboard = true
            }
        }
        .sheet(isPresented: $model.showKeyboard) { KeyboardSheet().presentationDetents([.height(250)]).presentationBackground(Theme.surface) }
        .sheet(isPresented: shown(.apps)) { AppsSheet().presentationDetents([.medium, .large]).presentationBackground(Theme.surface) }
        .sheet(isPresented: shown(.channels)) { ChannelsSheet().presentationDetents([.medium, .large]).presentationBackground(Theme.surface) }
        .sheet(isPresented: shown(.more)) { MoreSheet().presentationDetents([.medium, .large]).presentationBackground(Theme.surface) }
        .sheet(isPresented: shown(.tvs)) { TVsSheet().presentationDetents([.medium, .large]).presentationBackground(Theme.surface) }
        .sheet(isPresented: shown(.tvPanel)) { PageSheet { TVPanelPage() }.presentationBackground(Theme.surface) }
        .sheet(isPresented: shown(.diagnostics)) { PageSheet { DiagnosticsView() }.presentationBackground(Theme.surface) }
    }

    /// Aberta enquanto for esta a folha; fechá-la (deslizar para baixo) deixa o comando sem folha.
    private func shown(_ which: RemoteSheet) -> Binding<Bool> {
        Binding(get: { sheet == which }, set: { open in
            if open { sheet = which } else if sheet == which { sheet = nil }
        })
    }

    private func showVolume() {
        volumeToken += 1
        let token = volumeToken
        withAnimation(.easeOut(duration: 0.15)) { volumeVisible = true }
        Task {
            try? await Task.sleep(nanoseconds: Gestures.nanoseconds(Gestures.volumeHudMs))
            guard token == volumeToken else { return }
            withAnimation(.easeIn(duration: 0.3)) { volumeVisible = false }
        }
    }
}

/// The remote on an iPhone: one column, with the rest in sheets.
private struct PhoneRemote: View {
    @Environment(RemoteModel.self) private var model
    let volumeVisible: Bool
    let onSheet: (RemoteSheet) -> Void

    var body: some View {
        let now = model.nowPlaying
        VStack(spacing: 0) {
            RemoteHeader { onSheet(.tvs) }
                .padding(.bottom, now == nil ? 12 : 14)
            if let now {
                NowCard(channel: now)
                    .padding(.bottom, 12)
            }
            Pad(volumeVisible: volumeVisible)
                .padding(.bottom, 12)
            // As teclas pequenas, com o nome por baixo (Mais → Opções → Nomes das teclas), direto no fundo.
            HStack {
                SmallKey(symbol: "keyboard", label: Strings.keyboard, id: "keyboard") { model.showKeyboard = true }
                Spacer(minLength: 0)
                SmallKey(symbol: "square.grid.3x3.fill", label: "Apps", id: "apps") { onSheet(.apps) }
                Spacer(minLength: 0)
                // Com o GoatTV a dar um canal, a lista abre-se no cartão dele.
                if model.hasChannels {
                    SmallKey(symbol: "text.line.first.and.arrowtriangle.forward", label: Strings.channels, id: "channels") { onSheet(.channels) }
                    Spacer(minLength: 0)
                }
                SmallKey(symbol: "backward.fill", label: Strings.rewind, id: "key:rewind") { model.press(.rewind) } onHold: { model.hold(.rewind, down: $0) }
                Spacer(minLength: 0)
                SmallKey(symbol: "forward.fill", label: Strings.forward, id: "key:fastForward") { model.press(.fastForward) } onHold: { model.hold(.fastForward, down: $0) }
                Spacer(minLength: 0)
                SmallKey(symbol: "ellipsis", label: Strings.more, id: "more") { onSheet(.more) }
            }
            .padding(.horizontal, 4)
            .padding(.bottom, 10)
            HStack(alignment: .center) {
                GlassKey(symbol: "playpause", size: 70, cornerRadius: Shapes.key, label: Strings.playPause, id: "key:playPause") { model.press(.playPause) }
                Spacer()
                GlassKey(symbol: "chevron.left", size: 91, filled: true, cornerRadius: Shapes.panel, label: Strings.back, id: "key:back") { model.press(.back) } onHold: { model.hold(.back, down: $0) }
                Spacer()
                GlassKey(symbol: "house", size: 70, cornerRadius: Shapes.key, label: Strings.home, id: "key:home") { model.press(.home) } onHold: { model.hold(.home, down: $0) }
            }
            .padding(.horizontal, 10)
        }
        .padding(.horizontal, 18)
        .padding(.top, 8)
        .padding(.bottom, 12)
    }
}

/// Ao centro, o nome da TV (tocar abre as TVs) com o estado por baixo; o som à esquerda e ligar à direita.
struct RemoteHeader: View {
    @Environment(RemoteModel.self) private var model
    var scale: CGFloat = 1
    var corner = Shapes.key
    let onTVs: () -> Void

    var body: some View {
        HStack(alignment: .center, spacing: 8) {
            GlassKey(symbol: model.state.muted == true ? "speaker.slash.fill" : "speaker.slash", size: 42 * scale,
                     tint: model.state.muted == true ? Theme.accent : Theme.text, cornerRadius: corner, label: Strings.mute, id: "key:mute") {
                model.press(.mute)
            }
            Button(action: onTVs) {
                VStack(spacing: 2) {
                    HStack(spacing: 4) {
                        Text(model.current?.name ?? "GoatRemote")
                            .font(.goat(25 * scale, .bold))
                            .tracking(-0.6)
                            .foregroundStyle(Theme.text)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                        Image(systemName: "chevron.down").font(.system(size: 14 * scale, weight: .bold)).foregroundStyle(Theme.dim)
                    }
                    HStack(spacing: 7) {
                        Circle().fill(statusColor).frame(width: 8, height: 8)
                        Text(subtitle).font(.goat(15 * scale, .medium)).foregroundStyle(Theme.dim).lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("tv-menu")
            GlassKey(symbol: "power", size: 42 * scale, tint: model.state.isOn == false ? Theme.dim : Theme.power, cornerRadius: corner,
                     label: Strings.power, id: "key:power") { model.press(.power) }
        }
        .clearOfWindowButtons()
    }

    private var statusColor: Color {
        switch model.status {
        case .connected: return model.state.isOn == false ? Theme.dim : Theme.green
        case .connecting: return .orange
        case .noTV: return Theme.dim
        default: return Theme.power
        }
    }

    private var subtitle: String {
        switch model.status {
        case .connected: return screenLabel(model)
        case .connecting: return Strings.connecting
        case .notPaired: return Strings.notPaired
        case .unreachable: return Strings.cantReachIt
        case .noTV: return ""
        }
    }
}

private extension View {
    /// In a window of its own (iPadOS 26) the buttons that close and resize it are in the top left corner: what would be
    /// under them moves aside.
    @ViewBuilder
    func clearOfWindowButtons() -> some View {
        if #available(iOS 26, *), Device.isPad {
            containerCornerOffset(.leading, sizeToFit: true)
        } else {
            self
        }
    }
}

/// O meio do comando: a superfície, as setas ou os números, com o interruptor dos modos no canto e o volume por cima.
/// On an iPad (`largest` is bigger) the arrows grow, and the numbers are left to the tab they have there.
struct Pad: View {
    @Environment(RemoteModel.self) private var model
    let volumeVisible: Bool
    var largest = DPad.phone
    var scale: CGFloat = 1

    var body: some View {
        let tablet = largest > DPad.phone
        let connected = model.status == .connected
        // A ligar (a abrir a app, a voltar de segundo plano) fica o comando escolhido, esbatido até a TV responder.
        let live = connected || model.status == .connecting
        let layout = tablet && model.shownLayout == .numbers ? .dpad : model.shownLayout
        Group {
            if live, layout == .dpad {
                DPad(ready: connected, largest: largest)
            } else if live, layout == .numbers {
                NumberPad(ready: connected)
            } else {
                TouchSurface().overlay { SurfaceInfo() }
            }
        }
        .overlay(alignment: .topTrailing) {
            if live { LayoutSwitch(shown: layout, numbers: model.numbersAvailable && !tablet, scale: scale).padding(12 * scale) }
        }
        // On an iPad the volume goes in the free corner, level with the switch: over the bigger wheel it would hide an arrow.
        .overlay(alignment: tablet ? .topLeading : .top) {
            if volumeVisible {
                VolumeHUD()
                    .frame(minHeight: tablet ? 36 * scale : nil)
                    .padding(tablet ? EdgeInsets(top: 12 * scale, leading: 12 * scale, bottom: 0, trailing: 100 * scale)
                                    : EdgeInsets(top: 60, leading: 0, bottom: 0, trailing: 0))
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
    }
}

/// Dentro da superfície: a app aberta em marca-d'água, ou o que se passa com a ligação (com o que fazer).
struct SurfaceInfo: View {
    @Environment(RemoteModel.self) private var model

    var body: some View {
        switch model.status {
        case .connected:
            VStack(spacing: 10) {
                Spacer()
                Image(systemName: symbol).font(.system(size: 46, weight: .light))
                Text(title).font(.goat(19, .semibold))
                Spacer()
                Text(Strings.swipeToMoveTapToSelect)
                    .font(.goat(.caption))
                    .foregroundStyle(Theme.faint.opacity(0.6))
                    .padding(.bottom, 16)
            }
            .foregroundStyle(Theme.text.opacity(0.16))
            .multilineTextAlignment(.center)
            .padding(.horizontal, 20)
            .allowsHitTesting(false)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("status")
        case .connecting:
            VStack(spacing: 12) {
                ProgressView().tint(Theme.dim)
                Text(Strings.connectingToTheTv).font(.goat(.footnote)).foregroundStyle(Theme.dim)
            }
            .allowsHitTesting(false)
        case .notPaired:
            notice(symbol: "link", title: Strings.thisTvDoesntKnowThisPhone,
                   detail: Strings.pairAgainTheTvWillShow,
                   button: Strings.pair) { model.repairCurrent() }
        case .unreachable(let why):
            notice(symbol: "wifi.exclamationmark", title: Strings.cantReachTheTv,
                   detail: Strings.isItOnAndOnThe + why,
                   button: Strings.tryAgain) { model.reconnect() }
        case .noTV:
            EmptyView()
        }
    }

    private var symbol: String {
        switch onScreen(model) {
        case .off: return "moon.zzz"
        case .app: return model.state.currentApp.flatMap { AppCatalog.app($0)?.symbol } ?? "play.tv"
        case .appleTV: return "appletv"
        case .home: return "house"
        }
    }

    private var title: String { screenLabel(model) }

    private func notice(symbol: String, title: String, detail: String, button: String, action: @escaping () -> Void) -> some View {
        VStack(spacing: 12) {
            Image(systemName: symbol).font(.system(size: 34, weight: .light)).foregroundStyle(Theme.gradient)
            Text(title).font(.goat(17, .semibold)).foregroundStyle(Theme.text)
            Text(detail).font(.goat(.footnote)).foregroundStyle(Theme.dim).multilineTextAlignment(.center).lineLimit(4)
            Button(button, action: action)
                .buttonStyle(.borderedProminent)
                .tint(Theme.accent)
                .padding(.top, 4)
        }
        .padding(28)
    }
}

/// O volume da TV por um bocado, quando muda.
struct VolumeHUD: View {
    @Environment(RemoteModel.self) private var model

    var body: some View {
        if let problem = model.volumeProblem {
            Label(problem.text, systemImage: "exclamationmark.triangle.fill")
                .font(.goat(.footnote))
                .foregroundStyle(Theme.text)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .liquidGlass(Capsule(), interactive: false)
                .padding(.horizontal, 16)
                .accessibilityIdentifier("volume-hud")
        } else if !model.state.volumeControl {
            Label(Strings.theAppleTvCantChangeThis, systemImage: "speaker.slash.fill")
                .font(.goat(.footnote))
                .foregroundStyle(Theme.text)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .liquidGlass(Capsule(), interactive: false)
                .padding(.horizontal, 16)
                .accessibilityIdentifier("volume-hud")
        } else if let key = model.volumePressed {
            // Sem valor para mostrar (HDMI-CEC): só o que se carregou.
            Image(systemName: key == .mute ? "speaker.slash.fill" : key == .volumeUp ? "speaker.wave.3.fill" : "speaker.wave.1.fill")
                .font(.goat(.footnote))
                .foregroundStyle(Theme.text)
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .liquidGlass(Capsule(), interactive: false)
                .accessibilityIdentifier("volume-hud")
        } else {
            level
        }
    }

    @ViewBuilder
    private var level: some View {
        let max = Double(model.state.maxVolume ?? 100)
        let level = max > 0 ? Swift.min(Swift.max(Double(model.state.volume ?? 0) / max, 0), 1) : 0
        let muted = model.state.muted == true
        HStack(spacing: 10) {
            Image(systemName: muted ? "speaker.slash.fill" : "speaker.wave.2.fill").font(.goat(.footnote))
            GeometryReader { geo in
                Capsule().fill(Theme.faint)
                    .overlay(alignment: .leading) {
                        Capsule().fill(muted ? AnyShapeStyle(Theme.dim) : AnyShapeStyle(Theme.gradient)).frame(width: geo.size.width * level)
                    }
            }
            .frame(width: 120, height: 5)
            // O número da TV (o mesmo que ela mostra), não uma percentagem.
            Text("\(model.state.volume ?? 0)").font(.footnote.monospacedDigit()).frame(width: 28, alignment: .trailing)
        }
        .foregroundStyle(Theme.text)
        .padding(.horizontal, 14)
        .frame(height: 30)
        .liquidGlass(Capsule(), interactive: false)
        .accessibilityIdentifier("volume-hud")
    }
}

/// A superfície de toque. Deslizar anda (um passo por cada bocado de dedo), tocar é OK, manter é OK longo.
struct TouchSurface: View {
    @Environment(RemoteModel.self) private var model
    @Environment(\.panelCorner) private var corner
    @State private var ripples: [Ripple] = []
    @State private var last: CGPoint?
    @State private var moved = false
    @State private var holding: Key?
    @State private var holdTask: Task<Void, Never>?
    @State private var repeatTask: Task<Void, Never>?
    private let step = CGFloat(Gestures.Touch.stepDistance)

    struct Ripple: Identifiable {
        let id = UUID()
        let point: CGPoint
        var strong = false
    }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                TrayBackground()
                ForEach(ripples) { ripple in
                    RippleView(strong: ripple.strong).position(ripple.point)
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: corner, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: corner, style: .continuous))
            .gesture(drag(in: geo.size))
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Strings.touchSurface)
        // O VoiceOver não faz os gestos (U10): as mesmas teclas como ações.
        .accessibilityAction(named: Strings.moveUp) { model.press(.up) }
        .accessibilityAction(named: Strings.moveDown) { model.press(.down) }
        .accessibilityAction(named: Strings.moveLeft) { model.press(.left) }
        .accessibilityAction(named: Strings.moveRight) { model.press(.right) }
        .accessibilityAction(named: Strings.select) { model.press(.center) }
        .accessibilityAddTraits(.allowsDirectInteraction)
        .accessibilityIdentifier("touchpad")
        .onDisappear { model.keyHold.end() }
    }

    private func drag(in size: CGSize) -> some Gesture {
        DragGesture(minimumDistance: 0)
            .onChanged { value in
                if last == nil {
                    last = value.startLocation
                    let key = Key.center
                    holdTask = model.keyHold.later { @MainActor in
                        try? await Task.sleep(nanoseconds: Gestures.nanoseconds(Gestures.Touch.holdMs))
                        guard !Task.isCancelled, !moved else { return }
                        holding = key
                        model.hold(key, down: true)
                        model.keyHold.longStarted(key) { model.hold($0, down: false) }
                        addRipple(value.startLocation, strong: true)
                    }
                }
                guard holding == nil, let anchor = last else { return }
                let dx = value.location.x - anchor.x
                let dy = value.location.y - anchor.y
                if abs(dx) >= step || abs(dy) >= step {
                    holdTask?.cancel()
                    repeatTask?.cancel()
                    let direction: Key = abs(dx) > abs(dy) ? (dx > 0 ? .right : .left) : (dy > 0 ? .down : .up)
                    model.press(direction)
                    addRipple(value.location)
                    last = value.location
                    moved = true
                    // Dedo parado depois de deslizar: a mesma direção repete-se, cada vez mais depressa.
                    let location = value.location
                    repeatTask = model.keyHold.later { @MainActor in
                        try? await Task.sleep(nanoseconds: Gestures.nanoseconds(Gestures.Touch.repeatAfterMs))
                        guard !Task.isCancelled else { return }
                        model.repeatStarted()
                        var interval = Gestures.Touch.repeatStartMs
                        while !Task.isCancelled {
                            model.press(direction, haptic: false)
                            addRipple(location)
                            try? await Task.sleep(nanoseconds: Gestures.nanoseconds(interval))
                            interval = max(Gestures.Touch.repeatMinMs, interval - Gestures.Touch.repeatStepMs)
                        }
                    }
                }
            }
            .onEnded { value in
                holdTask?.cancel()
                repeatTask?.cancel()
                if let key = holding {
                    model.keyHold.longEnded()
                    model.hold(key, down: false)
                } else if !moved {
                    model.press(.center)
                    addRipple(value.startLocation, strong: true)
                }
                last = nil
                moved = false
                holding = nil
            }
    }

    private func addRipple(_ point: CGPoint, strong: Bool = false) {
        let ripple = Ripple(point: point, strong: strong)
        ripples.append(ripple)
        Task {
            try? await Task.sleep(nanoseconds: 500_000_000)
            ripples.removeAll { $0.id == ripple.id }
        }
    }
}

/// O círculo que se expande e desvanece onde se tocou.
struct RippleView: View {
    let strong: Bool
    @State private var grown = false

    var body: some View {
        Circle()
            .fill(Theme.text.opacity(strong ? 0.16 : 0.10))
            .frame(width: 96, height: 96)
            .scaleEffect(grown ? 1.25 : 0.35)
            .opacity(grown ? 0 : 1)
            .onAppear { withAnimation(.easeOut(duration: 0.45)) { grown = true } }
            .allowsHitTesting(false)
    }
}

/// O logótipo de um canal do GoatTV (vem da TV), ou um símbolo enquanto não vem.
struct ChannelLogoView: View {
    @Environment(RemoteModel.self) private var model
    let channel: TVChannel
    var size = CGSize(width: 52, height: 36)
    var background: Color = Theme.surfaceHigh

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 9, style: .continuous).fill(background)
            if let url = model.channelLogoURL(channel) {
                RemoteImage(url: url, limit: GoatTVChannels.maxLogoBytes, maxPixelSize: GoatTVChannels.logoSide) { image in
                    if let image {
                        image.resizable().scaledToFit().padding(4).accessibilityIdentifier("logo")
                    } else {
                        Image(systemName: "tv").foregroundStyle(Theme.dim)
                    }
                }
            } else {
                Image(systemName: "tv").foregroundStyle(Theme.dim)
            }
        }
        .frame(width: size.width, height: size.height)
        .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
    }
}

/// The channel GoatTV is playing, on one line: logo, programme (or channel), number · channel · time left, and the
/// previous/next channel keys. The programme's progress runs as a thin line along the bottom edge. The list opens from
/// the Channels key below.
struct NowCard: View {
    @Environment(RemoteModel.self) private var model
    @Environment(\.panelCorner) private var corner
    let channel: TVChannel

    var body: some View {
        // Com o /now do GoatTV: o programa, quanto falta e a barra; sem ele, só o canal.
        TimelineView(.periodic(from: .now, by: 15)) { context in
            card(at: Int64(context.date.timeIntervalSince1970 * 1000))
        }
        .accessibilityIdentifier("now-card")
    }

    private func card(at now: Int64) -> some View {
        let programme = model.nowInfo.flatMap { $0.current == channel.key ? $0.now : nil }.flatMap { $0.startMs <= now && $0.endMs > now ? $0 : nil }
        let parts: [String] = programme.map { p in
            [channel.num.map { String($0) }, channel.name, Lf("{0} min left", "faltam {0} min", (p.endMs - now) / 60_000 + 1)].compactMap { $0 }
        } ?? ["GoatTV", channel.num.map { String($0) }].compactMap { $0 }
        return HStack(spacing: 0) {
            ChannelLogoView(channel: channel, size: CGSize(width: 48, height: 34), background: Theme.surfaceHigh)
                .padding(.trailing, 12)
            VStack(alignment: .leading, spacing: 1) {
                Text(programme?.title ?? channel.name).font(.goat(16, .semibold)).foregroundStyle(Theme.text).lineLimit(1)
                Text(parts.joined(separator: " · ")).font(.goat(13)).foregroundStyle(Theme.dim).lineLimit(1)
                    .accessibilityIdentifier(programme != nil ? "now-programme" : "now-channel")
            }
            Spacer(minLength: 8)
            zapKey("chevron.down", Strings.previousChannel, "zap:previous") { model.zap(-1) }
            zapKey("chevron.up", Strings.nextChannel, "zap:next") { model.zap(1) }
                .padding(.leading, 6)
        }
        .padding(.horizontal, 10).padding(.top, 10).padding(.bottom, 13)
        .background(TrayBackground())
        .overlay(alignment: .bottom) {
            if let programme {
                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        Rectangle().fill(Theme.line)
                        Rectangle().fill(Theme.accent).frame(width: geo.size.width * programme.progress(now: now))
                    }
                }
                .frame(height: 3)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: corner, style: .continuous))
    }

    private func zapKey(_ symbol: String, _ label: String, _ id: String, action: @escaping () -> Void) -> some View {
        PressArea(onTap: action) { pressed in
            Image(systemName: symbol).font(.system(size: 17, weight: .bold)).foregroundStyle(Theme.text)
                .frame(width: 46, height: 46)
                .liquidGlass(RoundedRectangle(cornerRadius: Shapes.key, style: .continuous), pressed: pressed)
        }
        .accessibilityElement()
        .accessibilityAddTraits(.isButton)
        .accessibilityLabel(label)
        .accessibilityIdentifier(id)
    }
}

/// Superfície de toque, setas ou números; a escolha fica guardada.
private struct LayoutSwitch: View {
    @Environment(RemoteModel.self) private var model
    let shown: RemoteLayout
    let numbers: Bool
    let scale: CGFloat

    var body: some View {
        HStack(spacing: 2) {
            option(.touch, "hand.point.up.left", Strings.touchSurface)
            option(.dpad, "dpad", Strings.arrows)
            if numbers {
                option(.numbers, "circle.grid.3x3", Strings.numbers)
            }
        }
        .padding(3)
        .background(RoundedRectangle(cornerRadius: Shapes.key, style: .continuous).fill(Theme.chip))
    }

    private func option(_ layout: RemoteLayout, _ symbol: String, _ label: String) -> some View {
        let on = shown == layout
        return Button { model.layout = layout } label: {
            Image(systemName: symbol).font(.system(size: 14 * scale, weight: .semibold)).foregroundStyle(on ? Theme.onPrimary : Theme.dim)
                .frame(width: 38 * scale, height: 30 * scale)
                .background(RoundedRectangle(cornerRadius: 6, style: .continuous).fill(on ? Theme.primary : Color.clear))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityIdentifier("layout:\(layout.rawValue)")
    }
}

/// Os números, como num comando físico, com o último canal e o guia ao lado do 0 (antes estavam no Mais). Ficam ao
/// centro do espaço por baixo do interruptor dos modos (48 pt: 12 de margem + 36 dele), com a mesma folga em cima e em baixo.
private struct NumberPad: View {
    let ready: Bool

    var body: some View {
        NumberGrid(ready: ready)
            .padding(.horizontal, 20)
            .padding(.top, 60)
            .padding(.bottom, 12)
            .background(TrayBackground())
    }
}

/// The twelve number keys in the middle of the space they get, up to `largest` each.
struct NumberGrid: View {
    @Environment(RemoteModel.self) private var model
    /// false enquanto liga: as teclas ficam esbatidas.
    let ready: Bool
    var gap: CGFloat = 26
    var largest: CGFloat = 72

    var body: some View {
        GeometryReader { geo in
            let side = max(0, min((geo.size.width - 2 * gap) / 3, (geo.size.height - 3 * gap) / 4, largest))
            VStack(spacing: gap) {
                ForEach(0..<3, id: \.self) { row in
                    HStack(spacing: gap) {
                        ForEach(1...3, id: \.self) { col in digit(row * 3 + col, side) }
                    }
                }
                HStack(spacing: gap) {
                    labelled(.lastChannel, "arrow.uturn.backward.circle", Strings.lastCh, side)
                    digit(0, side)
                    labelled(.guide, "list.bullet.rectangle", Strings.guide, side)
                }
            }
            .opacity(ready ? 1 : 0.4)
            .frame(width: geo.size.width, height: geo.size.height)
        }
    }

    private func digit(_ n: Int, _ side: CGFloat) -> some View {
        Button { model.press(Key(rawValue: Key.num0.rawValue + n)!) } label: {
            Text("\(n)").font(.goat(side * 0.32, .semibold)).foregroundStyle(Theme.text)
                .frame(width: side, height: side)
        }
        .buttonStyle(PadKeyStyle())
        .accessibilityLabel("\(n)")
        .accessibilityIdentifier("num:\(n)")
    }

    private func labelled(_ key: Key, _ symbol: String, _ label: String, _ side: CGFloat) -> some View {
        Button { model.press(key) } label: {
            Image(systemName: symbol).font(.system(size: side * 0.28, weight: .semibold)).foregroundStyle(Theme.text)
                .frame(width: side, height: side)
        }
        .buttonStyle(PadKeyStyle())
        .accessibilityLabel(label)
        .accessibilityIdentifier("key:\(key)")
    }
}

/// Uma tecla redonda do teclado dos números: mais clara enquanto se carrega.
private struct PadKeyStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .background(Circle().fill(configuration.isPressed ? Theme.surfacePressed : Theme.surfaceHigh))
            .overlay(Circle().strokeBorder(Theme.wheel, lineWidth: 1))
            .contentShape(Circle())
    }
}

/// As setas e o OK, como num comando físico. Manter uma seta repete-a, cada vez mais depressa; manter o OK é o OK longo.
struct DPad: View {
    @Environment(RemoteModel.self) private var model
    @State private var pressed: Key?
    @State private var held = false
    @State private var task: Task<Void, Never>?
    /// A tecla acesa e o brilho dela: acende ao tocar e apaga devagar ao largar, nunca antes de 0,12 s (num toque
    /// rápido, só enquanto o dedo estava em cima, mal se via).
    @State private var lit: Key?
    @State private var glow = 0.0
    @State private var fade: Task<Void, Never>?
    @State private var downAt = Date()
    /// false enquanto liga: a roda fica esbatida.
    let ready: Bool
    /// The biggest the wheel gets: this on an iPhone, more on an iPad, where the arrows and the OK grow with it.
    let largest: CGFloat
    static let phone: CGFloat = 320
    /// O raio do OK, em fração do raio das setas.
    private static let inner = CGFloat(Gestures.Dpad.okRadius)
    /// O contorno da roda e as divisões entre as setas.
    private static let line = Theme.wheel

    var body: some View {
        GeometryReader { geo in
            let room = min(geo.size.width, geo.size.height)
            let side = min(largest > Self.phone ? room * 0.88 : room, largest)
            let scale = max(side / Self.phone, 1)
            ZStack {
                Circle().fill(Theme.wheelFill)
                if let start = sectorStart {
                    Sector(start: .degrees(start), inner: Self.inner).fill(Theme.text.opacity(0.14 * glow))
                }
                ForEach([45.0, 135.0, 225.0, 315.0], id: \.self) { angle in
                    Path { p in
                        let a = angle * .pi / 180
                        let r = side / 2
                        p.move(to: CGPoint(x: r + cos(a) * r * Self.inner, y: r + sin(a) * r * Self.inner))
                        p.addLine(to: CGPoint(x: r + cos(a) * r, y: r + sin(a) * r))
                    }
                    .stroke(Self.line, lineWidth: 1.5)
                }
                Circle().strokeBorder(Self.line, lineWidth: 1.5)
                Circle().fill(Theme.surfaceHigh).overlay(Circle().fill(Theme.text.opacity(lit == .center ? 0.10 * glow : 0)))
                    .overlay(Circle().strokeBorder(Self.line, lineWidth: 1.5))
                    .frame(width: side * Self.inner, height: side * Self.inner)
                Text("OK").font(.goat(22 * scale, .bold)).tracking(0.5).foregroundStyle(Theme.text)
                Group {
                    Image(systemName: "chevron.up").position(x: side / 2, y: side * 0.11)
                    Image(systemName: "chevron.down").position(x: side / 2, y: side * 0.89)
                    Image(systemName: "chevron.left").position(x: side * 0.11, y: side / 2)
                    Image(systemName: "chevron.right").position(x: side * 0.89, y: side / 2)
                }
                .font(.system(size: 22 * scale, weight: .bold))
                .foregroundStyle(Theme.text)
            }
            .frame(width: side, height: side)
            // Left is left in Arabic too.
            .environment(\.layoutDirection, .leftToRight)
            .opacity(ready ? 1 : 0.4)
            .contentShape(Circle())
            .gesture(drag(side))
            .position(x: geo.size.width / 2, y: geo.size.height / 2)
        }
        .padding(largest > Self.phone ? 0 : 20)
        .background(TrayBackground())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Strings.arrows)
        // O VoiceOver não faz os gestos (U10): as mesmas teclas como ações.
        .accessibilityAction(named: Strings.moveUp) { model.press(.up) }
        .accessibilityAction(named: Strings.moveDown) { model.press(.down) }
        .accessibilityAction(named: Strings.moveLeft) { model.press(.left) }
        .accessibilityAction(named: Strings.moveRight) { model.press(.right) }
        .accessibilityAction(named: Strings.select) { model.press(.center) }
        .accessibilityAddTraits(.allowsDirectInteraction)
        .accessibilityIdentifier("dpad")
        .onDisappear { model.keyHold.end() }
    }

    private var sectorStart: Double? {
        switch lit {
        case .right: return -45
        case .down: return 45
        case .left: return 135
        case .up: return 225
        default: return nil
        }
    }

    private func keyAt(_ point: CGPoint, side: CGFloat) -> Key? {
        let r = side / 2
        let dx = point.x - r
        let dy = point.y - r
        let distance = hypot(dx, dy)
        if distance > r { return nil }
        if distance < r * Self.inner { return .center }
        if abs(dx) > abs(dy) { return dx > 0 ? .right : .left }
        return dy > 0 ? .down : .up
    }

    private func drag(_ side: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 0)
            .onChanged { value in
                guard pressed == nil, let key = keyAt(value.startLocation, side: side) else { return }
                pressed = key
                held = false
                fade?.cancel()
                lit = key
                glow = 1
                downAt = Date()
                task = model.keyHold.later { @MainActor in
                    if key == .center {
                        try? await Task.sleep(nanoseconds: Gestures.nanoseconds(Gestures.Dpad.centreHoldMs))
                        guard !Task.isCancelled else { return }
                        held = true
                        model.hold(.center, down: true)
                        model.keyHold.longStarted(.center) { model.hold($0, down: false) }
                    } else {
                        try? await Task.sleep(nanoseconds: Gestures.nanoseconds(Gestures.Dpad.repeatAfterMs))
                        guard !Task.isCancelled else { return }
                        held = true
                        model.repeatStarted()
                        var interval = Gestures.Dpad.repeatStartMs
                        while !Task.isCancelled {
                            model.press(key, haptic: false)
                            try? await Task.sleep(nanoseconds: Gestures.nanoseconds(interval))
                            interval = max(Gestures.Dpad.repeatMinMs, interval - Gestures.Dpad.repeatStepMs)
                        }
                    }
                }
            }
            .onEnded { _ in
                task?.cancel()
                task = nil
                if let key = pressed {
                    if !held {
                        model.press(key)
                    } else if key == .center {
                        model.keyHold.longEnded()
                        model.hold(.center, down: false)
                    }
                }
                pressed = nil
                held = false
                let wait = max(0, Double(Gestures.Dpad.litMinMs) / 1000 - Date().timeIntervalSince(downAt))
                fade = Task { @MainActor in
                    try? await Task.sleep(nanoseconds: UInt64(wait * 1_000_000_000))
                    guard !Task.isCancelled else { return }
                    withAnimation(.easeOut(duration: Double(Gestures.Dpad.fadeMs) / 1000)) { glow = 0 }
                }
            }
    }
}

/// Um quarto do anel (a seta carregada), a começar em [start] e no sentido dos ponteiros. Fica de fora do OK, que é transparente.
private struct Sector: Shape {
    let start: Angle
    /// O raio do OK, em fração do raio da roda.
    let inner: CGFloat

    func path(in rect: CGRect) -> Path {
        var p = Path()
        let c = CGPoint(x: rect.midX, y: rect.midY)
        let r = rect.width / 2
        p.addArc(center: c, radius: r, startAngle: start, endAngle: start + .degrees(90), clockwise: false)
        p.addArc(center: c, radius: r * inner, startAngle: start + .degrees(90), endAngle: start, clockwise: true)
        p.closeSubpath()
        return p
    }
}

@MainActor
private func onScreen(_ model: RemoteModel) -> OnScreen {
    OnScreen.of(isOn: model.state.isOn, currentApp: model.state.currentApp, kind: model.current?.kind)
}

/// O que está no ecrã da TV: o subtítulo do cabeçalho e a marca-d'água da superfície dizem o mesmo.
@MainActor
private func screenLabel(_ model: RemoteModel) -> String {
    switch onScreen(model) {
    case .off: return Strings.tvIsOff
    case .app:
        // Other brands give app ids ("12" is Netflix on a Roku): the TV's own list names them.
        let id = model.state.currentApp ?? ""
        return model.installedApps.first { $0.package == id }?.label ?? AppCatalog.name(id)
    // A Apple TV não diz que app está aberta.
    case .appleTV: return "Apple TV"
    case .home: return Strings.homeScreen
    }
}

/// As folhas do comando: só uma de cada vez. Uma folha nova junta-se aqui, e o teclado e o emparelhamento fecham-na
/// sem mais listas (antes havia quatro booleanos repetidos em dois sítios, U2).
enum RemoteSheet: Equatable {
    case apps, channels, more, tvs
    /// Only on an iPad: on an iPhone these two open inside More.
    case tvPanel, diagnostics
}

/// A page in a sheet of its own.
private struct PageSheet<Page: View>: View {
    @Environment(\.dismiss) private var dismiss
    @ViewBuilder let page: Page

    var body: some View {
        NavigationStack {
            page.toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(Strings.close) { dismiss() } }
            }
        }
    }
}

/// O SwiftUI não mostra uma folha enquanto outra está a fechar: o teclado e o emparelhamento esperam isto.
enum SheetHandoff {
    static let delayMs = 650
    static var nanoseconds: UInt64 { UInt64(delayMs) * 1_000_000 }
}

/// Uma tecla pequena por baixo da área das setas: o símbolo e, com os nomes ligados (Mais → Opções), o nome por baixo.
/// Sem fundo, como nas maquetas; só acende ao carregar.
struct SmallKey: View {
    @Environment(RemoteModel.self) private var model
    let symbol: String
    let label: String
    let id: String
    var scale: CGFloat = 1
    var width: CGFloat = 56
    let onTap: () -> Void
    var onHold: ((Bool) -> Void)?

    var body: some View {
        PressArea(onTap: onTap, onHold: onHold) { pressed in
            VStack(spacing: 4 * scale) {
                Image(systemName: symbol).font(.system(size: 16 * scale, weight: .medium)).foregroundStyle(Theme.text)
                    .frame(height: 22 * scale)
                if model.keyNames {
                    Text(label).font(.goat(10 * scale, .medium)).foregroundStyle(Theme.dim).lineLimit(1).minimumScaleFactor(0.8)
                }
            }
            .frame(width: width, height: (model.keyNames ? 52 : 48) * scale)
            .background(RoundedRectangle(cornerRadius: Shapes.key, style: .continuous).fill(pressed ? Theme.surfaceHigh : Color.clear))
        }
        .accessibilityElement()
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier(id)
        .accessibilityLabel(label)
    }
}
