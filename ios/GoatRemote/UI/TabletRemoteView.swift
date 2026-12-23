import RemoteCore
import SwiftUI

/// What the panel next to the pad shows.
private enum PanelTab: String, CaseIterable {
    case keys, apps, numbers, settings

    var label: String {
        switch self {
        case .keys: return Strings.keys
        case .apps: return Strings.apps
        case .numbers: return Strings.numbers
        case .settings: return Strings.settings
        }
    }
}

/// The remote on an iPad: the pad as on the iPhone and, always open beside it, a panel with what the iPhone keeps in
/// sheets (the other keys, the apps, the numbers and the settings); Settings → Switch sides puts the pad on the right.
/// Upright the panel goes under the pad. The same on Android tablets (ui/TabletRemote.kt).
struct TabletRemoteView: View {
    @Environment(RemoteModel.self) private var model
    @SceneStorage("tab") private var chosen = PanelTab.keys
    /// The tabs with a list that were opened: they stay, so that the lists are where they were.
    @State private var opened: Set<PanelTab> = []
    let shape: RemoteShape
    /// The shorter side of the window: the keys and the space around them grow with it.
    let shortSide: CGFloat
    let volumeVisible: Bool
    let onSheet: (RemoteSheet) -> Void

    /// The narrowest an app may be in the Apps tab.
    private static let appWidth: CGFloat = 150

    private var beside: Bool { shape == .beside }
    private var scale: CGFloat { (min(max(shortSide / 800, 0.78), 1.2) * 100).rounded() / 100 }
    private var gap: CGFloat { 16 * scale }
    /// An Apple TV has no number keys. The choice is kept for when the TV changes back.
    private var tabs: [PanelTab] { PanelTab.allCases.filter { $0 != .numbers || model.numberKeysApply } }
    private var tab: PanelTab { tabs.contains(chosen) ? chosen : .keys }

    var body: some View {
        VStack(spacing: gap) {
            RemoteHeader(scale: max(1.15 * scale, 1), corner: 10) { onSheet(.tvs) }
            Shares(vertical: !beside, switched: beside && model.switchSides, gap: gap) {
                padColumn
                panel
            }
            if beside {
                Shares(switched: model.switchSides, gap: gap) {
                    HStack(spacing: 0) {
                        Spacer(minLength: 0)
                        sideKey("keyboard", Strings.keyboard, "keyboard") { model.showKeyboard = true }
                        Spacer(minLength: 0)
                        if model.hasChannels {
                            sideKey(Self.channelsSymbol, Strings.channels, "channels") { onSheet(.channels) }
                            Spacer(minLength: 0)
                        }
                        windKey(.rewind)
                        Spacer(minLength: 0)
                        windKey(.fastForward)
                        Spacer(minLength: 0)
                    }
                    HStack(spacing: 0) { mainKeys }
                        .padding(.horizontal, gap)
                }
            } else {
                // The keyboard and the channels are among the keys of the panel, so Back stays in the middle.
                HStack(spacing: 0) {
                    windKey(.rewind)
                    Spacer(minLength: 0)
                    mainKeys
                    Spacer(minLength: 0)
                    windKey(.fastForward)
                }
            }
        }
        .environment(\.panelCorner, 20 * scale)
        .padding(.horizontal, 24 * scale)
        .padding(.top, 10)
        .padding(.bottom, gap)
        .frame(maxWidth: 1400)
        .frame(maxWidth: .infinity)
        // Behind the keyboard's sheet the remote stays as it is.
        .ignoresSafeArea(.keyboard)
    }

    private var padColumn: some View {
        VStack(spacing: gap) {
            if let now = model.nowPlaying { NowCard(channel: now) }
            // The volume bar already shows the number; the pop-up stays for what the bar can't say.
            Pad(volumeVisible: volumeVisible && !(tab == .keys && model.showsVolume && model.volumeProblem == nil),
                largest: 560, scale: max(1.15 * scale, 1))
        }
    }

    // MARK: The panel

    private var panel: some View {
        VStack(spacing: 12 * scale) {
            TabBar(tabs: tabs, selected: tab) { chosen = $0 }
                .frame(height: max(46 * scale, 42))
            ZStack {
                ForEach(tabs.filter { $0 == tab || opened.contains($0) }, id: \.self) { each in
                    content(each)
                        .opacity(each == tab ? 1 : 0)
                        .allowsHitTesting(each == tab)
                        .accessibilityHidden(each != tab)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .padding(.horizontal, 14 * scale)
        .padding(.top, 14 * scale)
        .background(TrayBackground())
        .clipShape(RoundedRectangle(cornerRadius: 20 * scale, style: .continuous))
        .onChange(of: tab, initial: true) { _, tab in
            if tab == .apps || tab == .settings { opened.insert(tab) }
            if tab == .apps { model.refreshApps() }
        }
    }

    @ViewBuilder
    private func content(_ tab: PanelTab) -> some View {
        let bottom = 14 * scale
        switch tab {
        case .keys:
            VStack(spacing: 12 * scale) {
                if model.showsVolume {
                    VolumeBar().padding(.horizontal, 6).padding(.vertical, 2)
                }
                keys
            }
            .padding(.bottom, bottom)
        case .apps:
            GeometryReader { geo in
                ScrollView {
                    AppsGrid(count: max(2, Int((geo.size.width + 12) / (Self.appWidth + 12))))
                        .padding(.bottom, bottom)
                }
            }
        case .numbers:
            NumberGrid(ready: model.status == .connected, gap: 22 * scale, largest: 88 * scale)
                .padding(.top, 4 * scale)
                .padding(.bottom, 20 * scale)
        case .settings:
            ScrollView {
                OptionsList(onSheet: onSheet, sides: beside)
                    .padding(.horizontal, 4)
                    .padding(.bottom, 8)
            }
        }
    }

    /// The keys share the whole panel: four to a row beside the pad; six under it, with the keyboard and the channels.
    private var keys: some View {
        var keys = moreKeys(model)
        if !beside {
            keys.append(PanelKey(symbol: "keyboard", title: Strings.keyboard, id: "keyboard") { model.showKeyboard = true })
            if model.hasChannels {
                keys.append(PanelKey(symbol: Self.channelsSymbol, title: Strings.channels, id: "channels") { onSheet(.channels) })
            }
        }
        let gap = 10 * scale
        let columns = beside ? 4 : 6
        let rows = (keys.count + columns - 1) / columns
        return GeometryReader { [keys] geo in
            let width = max(0, (geo.size.width - gap * CGFloat(columns - 1)) / CGFloat(columns))
            let height = max(0, (geo.size.height - gap * CGFloat(rows - 1)) / CGFloat(rows))
            let grown = (min(max(min(width / 88, height / 60), 0.85), 1.25) * 100).rounded() / 100
            ForEach(Array(keys.enumerated()), id: \.element.id) { i, key in
                MoreKey(key: key, scale: grown)
                    .frame(width: width, height: height)
                    .offset(x: CGFloat(i % columns) * (width + gap), y: CGFloat(i / columns) * (height + gap))
            }
        }
        .opacity(model.status == .connected ? 1 : 0.4)
    }

    // MARK: The keys at the bottom

    private static let channelsSymbol = "text.line.first.and.arrowtriangle.forward"

    /// Play/pause, the big Back and Home, as at the bottom of the iPhone.
    @ViewBuilder
    private var mainKeys: some View {
        GlassKey(symbol: "playpause", size: 84 * scale, cornerRadius: 14, label: Strings.playPause, id: "key:playPause") { model.press(.playPause) }
        Spacer(minLength: 0)
        GlassKey(symbol: "chevron.left", size: 100 * scale, filled: true, cornerRadius: 16, label: Strings.back, id: "key:back") { model.press(.back) } onHold: { model.hold(.back, down: $0) }
        Spacer(minLength: 0)
        GlassKey(symbol: "house", size: 84 * scale, cornerRadius: 14, label: Strings.home, id: "key:home") { model.press(.home) } onHold: { model.hold(.home, down: $0) }
    }

    private func windKey(_ key: Key) -> some View {
        sideKey(key == .rewind ? "backward.fill" : "forward.fill", key == .rewind ? Strings.rewind : Strings.forward, "key:\(key)") {
            model.press(key)
        } onHold: { model.hold(key, down: $0) }
    }

    /// A small key with no background, wider than on an iPhone so that longer names fit.
    private func sideKey(_ symbol: String, _ label: String, _ id: String, onTap: @escaping () -> Void, onHold: ((Bool) -> Void)? = nil) -> some View {
        SmallKey(symbol: symbol, label: label, id: id, scale: max(1.2 * scale, 1), width: 96 * scale, onTap: onTap, onHold: onHold)
    }
}

/// Two views that share the room 1.1 to 1 (the pad gets a little more than the panel), side by side or one under the
/// other; `switched` puts the second one first. The same views stay when the iPad turns and when they switch.
private struct Shares: Layout {
    var vertical = false
    let switched: Bool
    let gap: CGFloat
    private static let first: CGFloat = 1.1 / 2.1

    /// What each of the two may take of `size`.
    private func rooms(_ size: CGSize) -> [CGSize] {
        let room = max(0, (vertical ? size.height : size.width) - gap)
        return [Self.first, 1 - Self.first].map {
            vertical ? CGSize(width: size.width, height: room * $0) : CGSize(width: room * $0, height: size.height)
        }
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) -> CGSize {
        let size = proposal.replacingUnspecifiedDimensions()
        if vertical { return size }
        // Side by side they are as high as the higher one: the pad and the panel take all there is, the keys don't.
        let heights = zip(subviews, rooms(size)).map { $0.sizeThatFits(ProposedViewSize(width: $1.width, height: proposal.height)).height }
        return CGSize(width: size.width, height: heights.max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) {
        var at = bounds.origin
        let each = Array(zip(subviews, rooms(bounds.size)))
        for (view, room) in switched ? each.reversed() : each {
            view.place(at: CGPoint(x: at.x + room.width / 2, y: at.y + room.height / 2), anchor: .center, proposal: ProposedViewSize(room))
            if vertical { at.y += room.height + gap } else { at.x += room.width + gap }
        }
    }
}

/// The TV's volume, always in sight: the number is the TV's own, not a percentage. It only shows it; the keys change it.
private struct VolumeBar: View {
    @Environment(RemoteModel.self) private var model

    var body: some View {
        let muted = model.state.muted == true
        let level = min(max(Double(model.state.volume ?? 0) / Double(max(model.state.maxVolume ?? 100, 1)), 0), 1)
        HStack(spacing: 0) {
            Image(systemName: muted ? "speaker.slash.fill" : "speaker.wave.2.fill").font(.system(size: 16))
                .frame(width: 24, height: 22)
                .padding(.trailing, 12)
                .accessibilityHidden(true)
            GeometryReader { geo in
                Capsule().fill(Theme.wheel)
                    .overlay(alignment: .leading) {
                        Capsule().fill(muted ? AnyShapeStyle(Theme.dim) : AnyShapeStyle(Theme.gradient)).frame(width: geo.size.width * level)
                    }
                    .animation(.easeOut(duration: 0.2), value: level)
            }
            .frame(height: 6)
            Text(model.state.volume.map { "\($0)" } ?? "").font(.goat(15, .medium).monospacedDigit()).lineLimit(1)
                .frame(width: 40, alignment: .trailing)
        }
        .foregroundStyle(Theme.text)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("volume-bar")
    }
}

/// The tabs of the panel, all the same width while the longest name fits; in some languages a long one takes room from
/// the others, and in a narrow panel the letters shrink too.
private struct TabBar: View {
    let tabs: [PanelTab]
    let selected: PanelTab
    let onSelect: (PanelTab) -> Void

    var body: some View {
        GeometryReader { geo in
            let room = geo.size.width
            let share = room / CGFloat(tabs.count)
            let names = tabs.map { GoatFont.width($0.label, 15, .semibold) }
            let all = names.reduce(0, +)
            // 10 points on each side of a name.
            let fit = min(max((room - 20 * CGFloat(tabs.count)) / all, 0.6), 1)
            let even = (names.max() ?? 0) * fit + 20 <= share
            let spare = (room - all * fit) / CGFloat(tabs.count)
            HStack(spacing: 0) {
                ForEach(Array(zip(tabs, names)), id: \.0) { tab, name in
                    let on = tab == selected
                    Button { onSelect(tab) } label: {
                        Text(tab.label).font(.goat(15 * fit, .semibold)).foregroundStyle(on ? Theme.onPrimary : Theme.dim)
                            .lineLimit(1).minimumScaleFactor(0.5)
                            .frame(width: max(0, even ? share : name * fit + spare), height: geo.size.height)
                            .background(RoundedRectangle(cornerRadius: 7, style: .continuous).fill(on ? Theme.primary : Color.clear))
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(on ? .isSelected : [])
                    .accessibilityIdentifier("tab:\(tab.rawValue)")
                }
            }
        }
        .padding(4)
        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.chip))
    }
}
