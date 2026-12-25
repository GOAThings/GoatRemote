import RemoteCore
import SwiftUI

/// Asks the TV's GoatLauncher on port 6470 (POST /command/<name>).
typealias TVAsk = (_ name: String, _ args: [String: String]) async -> TVReply

/// What a failed ask means for the person.
func companionFailure(_ reason: String) -> String {
    switch reason {
    case "tv_offline", "command_expired": return Strings.theTvDidntAnswer
    case "update_launcher", "unknown": return Strings.updateGoatlauncherOnTheTv
    case "no_accessibility": return Strings.turnOnLauncherAccessibility
    case "no_pin": return Strings.setAParentalCodeFirst
    case "locked": return Strings.itsLockedTheTvAsksForTheCode
    case "no_app": return Strings.noTvAppOpensThisLink
    default: return Strings.couldntDoIt + " (\(reason))"
    }
}

/// A row in the options that opens the TV page (only for TVs that have, or may have, GoatLauncher).
struct TVPanelRow: View {
    /// nil: the page is pushed, inside More.
    let open: (() -> Void)?

    var body: some View {
        Group {
            if let open {
                Button(action: open) { label }
            } else {
                NavigationLink { TVPanelPage() } label: { label }
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("opt:tv")
    }

    private var label: some View {
        HStack(spacing: 8) {
            OptionIcon(symbol: "tv", tint: Theme.accent)
            VStack(alignment: .leading, spacing: 2) {
                Text(Strings.onTheTv).font(.goat(16, .medium)).foregroundStyle(Theme.text)
                Text(Strings.onTheTvWhy).font(.goat(12.5)).foregroundStyle(Theme.dim)
            }
            Spacer()
            Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.dim)
        }
        .padding(.vertical, 12)
        .contentShape(Rectangle())
    }
}

struct TVPanelPage: View {
    @Environment(RemoteModel.self) private var model

    var body: some View {
        ScrollView {
            TVPanel(ask: { name, args in await model.askTV(name, args) }, iconURL: { model.iconURL($0) })
                .padding(18)
        }
        .navigationTitle(model.current?.name ?? Strings.onTheTv)
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// The TV's companion page: what's on (and back to the previous app), the "Continue watching" row, the sleep timer and
/// the family controls. The same at home and away; [iconURL] (home only) shows the app's icon. As on Android (TvPanel.kt).
struct TVPanel: View {
    let ask: TVAsk
    var iconURL: ((String) -> URL?)?

    @State private var status: TVStatus?
    @State private var items: [ContinueItem] = []
    @State private var family: FamilyState?
    @State private var message: String?
    @State private var loading = true
    @State private var busy = false
    @State private var images: [String: UIImage] = [:]

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if loading {
                HStack(spacing: 8) {
                    ProgressView().controlSize(.small)
                    Text(Strings.asking).font(.goat(.footnote)).foregroundStyle(Theme.dim)
                }
            }
            if let message { Text(message).font(.goat(.subheadline)).foregroundStyle(Theme.power).accessibilityIdentifier("tv:message") }
            if let s = status { content(s) }
        }
        .task { await refresh(); loading = false }
    }

    @ViewBuilder
    private func content(_ s: TVStatus) -> some View {
        // What's on now, and back to the app before it.
        HStack(spacing: 12) {
            if let app = s.app, let url = iconURL?(app) {
                RemoteImage(url: url) { image in
                    (image ?? Image(systemName: "tv")).resizable().scaledToFill()
                }
                .frame(width: 64, height: 36)
                .clipShape(RoundedRectangle(cornerRadius: Corners.plate, style: .continuous))
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(s.label ?? Strings.homeScreen).font(.goat(.headline)).foregroundStyle(Theme.text).lineLimit(1).accessibilityIdentifier("tv:app")
                let detail = [s.channel, s.programme].compactMap { $0 }.joined(separator: " · ")
                if !detail.isEmpty { Text(detail).font(.goat(.footnote)).foregroundStyle(Theme.dim).lineLimit(2) }
            }
            Spacer(minLength: 0)
        }
        .padding(14)
        .background(Theme.card, in: RoundedRectangle(cornerRadius: Corners.card, style: .continuous))
        if let prev = s.previousApp {
            Button { act("previous_app") { _ in Task { await refresh() } } } label: {
                Label(Lf("Back to {0}", "Voltar a {0}", s.previousLabel ?? prev), systemImage: "arrow.uturn.backward")
                    .lineLimit(1).frame(maxWidth: .infinity, minHeight: 40)
            }
            .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.text).disabled(busy).accessibilityIdentifier("tv:previous")
        }

        section(Strings.continueWatching)
        if items.isEmpty {
            Text(Strings.nothingToContinue).font(.goat(.subheadline)).foregroundStyle(Theme.dim)
        } else {
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: 10) {
                    ForEach(items) { item in card(item) }
                }
            }
            .accessibilityIdentifier("tv:continue")
        }

        section(Strings.sleepTimer)
        HStack(spacing: 8) {
            ForEach([0, 30, 60, 90], id: \.self) { minutes in
                Button {
                    act("sleep_timer", ["minutes": String(minutes)]) { json in
                        var next = s
                        next.sleepAt = (json["sleep_at"] as? NSNumber)?.int64Value
                        status = next
                    }
                } label: {
                    Text(minutes == 0 ? Strings.timerOff : minutesText(minutes)).font(.goat(.footnote)).lineLimit(1)
                        .frame(maxWidth: .infinity, minHeight: 36)
                        .foregroundStyle(minutes == 0 && s.sleepAt == nil ? Theme.accent : Theme.text)
                }
                .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.text).disabled(busy).accessibilityIdentifier("tv:sleep:\(minutes)")
            }
        }
        if let at = s.sleepAt {
            Text(Lf("The TV sleeps at {0}", "A TV adormece às {0}",
                    Date(timeIntervalSince1970: TimeInterval(at) / 1000).formatted(date: .omitted, time: .shortened)))
                .font(.goat(.footnote)).foregroundStyle(Theme.accent).accessibilityIdentifier("tv:sleepsAt")
        }

        if let f = family {
            section(Strings.family)
            VStack(alignment: .leading, spacing: 6) {
                Text(Strings.screenTimeToday).font(.goat(.footnote)).foregroundStyle(Theme.dim)
                HStack(alignment: .lastTextBaseline, spacing: 8) {
                    Text(minutesText(f.usedMin)).font(.goat(.title2)).foregroundStyle(Theme.text).accessibilityIdentifier("tv:screenTime")
                    if let limit = f.limitMin {
                        Text(Lf("Limit {0}", "Limite {0}", minutesText(limit))).font(.goat(.footnote)).foregroundStyle(f.timeUp ? Theme.power : Theme.dim)
                    }
                }
                if let limit = f.limitMin, limit > 0 {
                    ProgressView(value: min(Double(f.usedMin) / Double(limit), 1)).tint(f.timeUp ? Theme.power : Theme.accent)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
            .background(Theme.card, in: RoundedRectangle(cornerRadius: Corners.card, style: .continuous))
            if !f.pin {
                Text(Strings.setAParentalCodeFirst).font(.goat(.footnote)).foregroundStyle(Theme.dim)
            } else if f.lockedNow {
                Text(Strings.tvLocked).font(.goat(.footnote)).foregroundStyle(Theme.dim).accessibilityIdentifier("tv:locked")
            } else {
                Button {
                    act("lock_now") { _ in
                        var next = f
                        next.lockedNow = true
                        family = next
                    }
                } label: {
                    Label(Strings.lockTheTvNow, systemImage: "lock.fill").frame(maxWidth: .infinity, minHeight: 40)
                }
                .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.power).disabled(busy).accessibilityIdentifier("tv:lock")
            }
        }
    }

    private func card(_ item: ContinueItem) -> some View {
        Button { act("open_continue", ["id": item.id]) } label: {
            VStack(alignment: .leading, spacing: 4) {
                ZStack(alignment: .bottomLeading) {
                    Rectangle().fill(Theme.surfaceHigh)
                    if let image = images[item.id] {
                        Image(uiImage: image).resizable().aspectRatio(contentMode: item.channel ? .fit : .fill)
                    }
                    if let p = item.progress {
                        GeometryReader { g in
                            VStack {
                                Spacer()
                                ZStack(alignment: .leading) {
                                    Capsule().fill(Color.white.opacity(0.35)).frame(height: 3)
                                    Capsule().fill(Theme.accent).frame(width: g.size.width * p, height: 3)
                                }
                            }
                        }
                        // In from the edge: the round corner would hide the start of it.
                        .padding(.horizontal, 10).padding(.bottom, 8)
                    }
                }
                .frame(width: 168, height: 94.5)
                .clipShape(RoundedRectangle(cornerRadius: Corners.section, style: .continuous))
                Text(item.title).font(.goat(.subheadline)).foregroundStyle(Theme.text).lineLimit(1)
                if let line = item.subtitle ?? item.remainingMin.map({ Lf("{0} min left", "faltam {0} min", $0) }) ?? item.app {
                    Text(line).font(.goat(.caption)).foregroundStyle(Theme.dim).lineLimit(1)
                }
            }
            .frame(width: 168, alignment: .leading)
        }
        .buttonStyle(.plain)
        .disabled(busy)
        .accessibilityIdentifier("tv:card:\(item.title)")
        .task(id: item.id) {
            guard item.image, images[item.id] == nil else { return }
            if case .image(let data) = await ask("continue_image", ["id": item.id]), let image = UIImage(data: data) {
                images[item.id] = image
            }
        }
    }

    private func section(_ title: String) -> some View {
        Text(title.uppercased(with: Locale(identifier: Locale.preferredLanguages.first ?? "en"))).font(.goat(12, .bold)).tracking(0.7).foregroundStyle(Theme.faint).padding(.top, 8)
    }

    private func refresh() async {
        switch await ask("status", [:]) {
        case .json(let json): status = TVStatus(json)
        case .failed(let reason): message = companionFailure(reason)
        case .image: break
        }
        guard status != nil else { return }
        if case .json(let json) = await ask("continue", [:]) { items = ContinueItem.parse(json) }
        if case .json(let json) = await ask("family", [:]) { family = FamilyState(json) }
    }

    private func act(_ name: String, _ args: [String: String] = [:], then: @escaping ([String: Any]) -> Void = { _ in }) {
        guard !busy else { return }
        busy = true
        message = nil
        Task {
            switch await ask(name, args) {
            case .json(let json): then(json)
            case .failed(let reason): message = companionFailure(reason)
            case .image: break
            }
            busy = false
        }
    }
}
