import ImageIO
import OSLog
import RemoteCore
import SwiftUI
import UIKit

/// Escrever no campo de texto aberto na TV (aparece sozinho quando a TV abre um).
struct KeyboardSheet: View {
    @Environment(RemoteModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    /// O que a TV já tem na caixa: põe-se no campo mas não se manda de volta.
    @State private var seeded: String?
    @FocusState private var focused: Bool
    /// No YouTube o Enviar abre a pesquisa com o texto daqui (ver searchesYouTube).
    @State private var youtube = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(youtube ? "YouTube" : model.state.textLabel ?? Strings.typeOnTheTv).font(.goat(.headline))
            // A TV pergunta que app abre o link (ex. com o Downloader): as letras esperam pela escolha.
            if youtube, model.state.currentApp == YouTubeSearch.chooser {
                Text(Strings.pickYouTubeOnTheTv).font(.goat(.subheadline)).foregroundStyle(Theme.accent)
                    .accessibilityIdentifier("pick-youtube")
            }
            TextField(Strings.searchPassword, text: $text)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .focused($focused)
                .padding(14)
                .liquidGlass(RoundedRectangle(cornerRadius: Corners.field, style: .continuous), interactive: false)
                .submitLabel(.send)
                .onSubmit(send)
                .onChange(of: text) { _, new in
                    defer { seeded = nil }
                    if new != seeded { model.type(new) }
                }
                .accessibilityIdentifier("keyboard-field")
            HStack {
                Button(Strings.clear) { text = "" }
                    .disabled(text.isEmpty)
                Spacer()
                Button(Strings.send, action: send)
                    .buttonStyle(.borderedProminent)
                    .buttonBorderShape(.capsule)
                    .tint(Theme.accent)
                    .accessibilityIdentifier("send-text")
            }
        }
        .padding(20)
        .onAppear {
            youtube = model.searchesYouTube
            // O cursor no fim do que já está na TV. Se a TV não diz o que lá está, começa vazio.
            let known = model.state.textShared ? model.state.textValue : ""
            model.startTyping(youtube: youtube)
            seeded = known
            text = known
            focused = true
        }
    }

    private func send() {
        if !youtube {
            model.press(.enter)
        } else if !text.trimmingCharacters(in: .whitespaces).isEmpty {
            // Sem texto não há pesquisa; o OK carregaria numa tecla qualquer do ecrã.
            model.searchYouTube(text)
        }
        dismiss()
    }
}

/// Abrir apps. Com o GoatLauncher na TV: as instaladas, com os banners dela. Sem ele, só as que já se viu abertas
/// nesta TV (nunca uma lista inventada de apps que a TV pode não ter).
struct AppsSheet: View {
    @Environment(RemoteModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                AppsGrid(count: 2) { dismiss() }
                    .padding(18)
            }
            .navigationTitle(Strings.apps)
            .navigationBarTitleDisplayMode(.inline)
        }
        .onAppear { model.refreshApps() }
    }
}

/// The apps themselves, `count` to a row: in their sheet on an iPhone, in a tab on an iPad.
struct AppsGrid: View {
    @Environment(RemoteModel.self) private var model
    let count: Int
    var onLaunched: () -> Void = {}

    private var columns: [GridItem] { Array(repeating: GridItem(.flexible(), spacing: 12), count: count) }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            if model.installedApps.isEmpty {
                seenOnly
            } else {
                installed
            }
        }
    }

    /// As apps da TV, as abertas há pouco primeiro.
    @ViewBuilder
    private var installed: some View {
        let byPackage = Dictionary(model.installedApps.map { ($0.package, $0) }, uniquingKeysWith: { a, _ in a })
        // Two rows on an iPhone, one on an iPad.
        let recent = model.recentApps.compactMap { byPackage[$0] }.prefix(count == 2 ? 4 : count)
        if !recent.isEmpty {
            section(Strings.recentlyOpened)
            LazyVGrid(columns: columns, spacing: 12) {
                ForEach(Array(recent)) { app in tile(app) }
            }
            section(Strings.allApps).padding(.top, 6)
        }
        LazyVGrid(columns: columns, spacing: 12) {
            ForEach(model.installedApps) { app in tile(app) }
        }
    }

    /// Sem GoatLauncher: as apps vistas nesta TV e como ter a lista toda.
    @ViewBuilder
    private var seenOnly: some View {
        if !model.recentApps.isEmpty {
            section(Strings.openedOnThisTv)
            LazyVGrid(columns: columns, spacing: 12) {
                ForEach(model.recentApps, id: \.self) { package in
                    let known = AppCatalog.app(package)
                    tile(TVApp(package: package, label: AppCatalog.name(package), banner: false,
                               color: known.map { String(format: "#%06X", $0.color) }), symbol: known?.symbol ?? "app.fill", remoteImage: false)
                }
            }
        }
        VStack(alignment: .leading, spacing: 8) {
            Label(Strings.allTheTvsAppsHere, systemImage: "square.grid.2x2")
                .font(.goat(16, .semibold))
            Text(model.recentApps.isEmpty
                 ? Strings.androidTvsDontShareTheirApp
                 : Strings.withGoatlauncherOnTheTvAll)
                .font(.goat(.footnote))
                .foregroundStyle(Theme.dim)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .liquidGlass(RoundedRectangle(cornerRadius: Corners.card, style: .continuous), interactive: false)
        .padding(.top, 4)
    }

    private func section(_ title: String) -> some View {
        Text(title).font(.goat(.subheadline, .semibold)).foregroundStyle(Theme.dim)
    }

    private func tile(_ app: TVApp, symbol: String = "app.fill", remoteImage: Bool = true) -> some View {
        Button {
            model.launch(app)
            onLaunched()
        } label: {
            ZStack {
                RoundedRectangle(cornerRadius: Corners.section, style: .continuous)
                    .fill(LinearGradient(colors: [app.tint, app.tint.opacity(0.6)], startPoint: .topLeading, endPoint: .bottomTrailing))
                if remoteImage, let url = model.iconURL(app.package) {
                    RemoteImage(url: url) { image in
                        if let image {
                            if app.banner {
                                image.resizable().scaledToFill().accessibilityIdentifier("banner")
                            } else {
                                VStack(spacing: 6) {
                                    image.resizable().scaledToFit().frame(width: 46, height: 46).accessibilityIdentifier("banner")
                                    Text(app.label).font(.goat(.caption, .semibold)).foregroundStyle(.white).lineLimit(1)
                                }
                            }
                        } else {
                            fallback(app, symbol: symbol)
                        }
                    }
                } else {
                    fallback(app, symbol: symbol)
                }
            }
            .aspectRatio(16 / 9, contentMode: .fit)
            .clipShape(RoundedRectangle(cornerRadius: Corners.section, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("app:\(app.label)")
    }

    private func fallback(_ app: TVApp, symbol: String) -> some View {
        VStack(spacing: 6) {
            Image(systemName: symbol).font(.system(size: 24, weight: .semibold))
            Text(app.label).font(.goat(.caption, .semibold)).lineLimit(1)
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 8)
    }
}

/// Os canais do GoatTV: o que está a dar, os favoritos, a pesquisa e os grupos, e a lista. Tocar muda de canal e a folha
/// fica aberta, para fazer zapping.
struct ChannelsSheet: View {
    @Environment(RemoteModel.self) private var model
    @State private var query = ""
    /// nil: todos; "g:<id>": um grupo; "l:<id>": uma lista de favoritos.
    @State private var filter: String?
    /// A hora dos programas: anda de 30 em 30 segundos.
    @State private var clock = Date()

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(Strings.channels).font(.goat(26, .heavy)).foregroundStyle(Theme.text)
                .padding(.horizontal, 18).padding(.top, 22).padding(.bottom, 12)
                .accessibilityAddTraits(.isHeader)
            // Search and groups stay at the top, so you can type or pick a group straight away; the list scrolls below.
            if let list = model.channels, !list.channels.isEmpty {
                searchField.padding(.horizontal, 18)
                if !list.groups.isEmpty || !list.lists.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 7) {
                            chip(Strings.all, selected: filter == nil, id: "group:*") { filter = nil }
                            // As listas de favoritos primeiro, com a estrela, como no GoatTV (a seguir aos Favoritos).
                            ForEach(list.lists) { l in
                                chip("★ " + l.name, selected: filter == "l:" + l.id, id: "list:\(l.name)") { filter = "l:" + l.id }
                            }
                            ForEach(list.groups) { g in
                                chip(g.name, selected: filter == "g:" + g.id, id: "group:\(g.name)") { filter = "g:" + g.id }
                            }
                        }
                        .padding(.horizontal, 18)
                    }
                    .padding(.top, 10)
                }
            }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if let problem = model.playProblem {
                        Text(problem).font(.goat(.footnote)).foregroundStyle(.orange).padding(.bottom, 6)
                            .accessibilityIdentifier("channels-problem")
                    }
                    if let list = model.channels {
                        content(list)
                    } else {
                        state
                    }
                }
                .padding(.horizontal, 18).padding(.top, 12).padding(.bottom, 24)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .onAppear { model.refreshChannels() }
        // O guia pede-se quando a lista chega e de minuto a minuto.
        .task(id: model.channels != nil) {
            while model.channels != nil, !Task.isCancelled {
                model.refreshGuide()
                try? await Task.sleep(for: .seconds(60))
            }
        }
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(30))
                clock = Date()
            }
        }
    }

    private var now: Int64 { Int64(clock.timeIntervalSince1970 * 1000) }

    /// The channel search: a flat field in the card colour, like the rest of the sheet.
    private var searchField: some View {
        HStack(spacing: 9) {
            Image(systemName: "magnifyingglass").font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.dim)
            TextField(Strings.searchChannels, text: $query)
                .font(.goat(16))
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .accessibilityIdentifier("channels-search")
        }
        .padding(.horizontal, 13)
        .frame(height: 44)
        .background(RoundedRectangle(cornerRadius: Corners.field, style: .continuous).fill(Theme.card))
    }

    @ViewBuilder
    private func content(_ list: ChannelList) -> some View {
        let groupNames = Dictionary(list.groups.map { ($0.id, $0.name) }, uniquingKeysWith: { a, _ in a })
        // While searching or in a group, only the matching channels.
        let browsing = query.trimmingCharacters(in: .whitespaces).isEmpty && filter == nil
        if browsing, let current = list.channels.first(where: { $0.key == list.current }) {
            nowPlaying(current, programme: showing(current))
        }
        let favorites = list.channels.filter(\.favorite)
        if browsing, !favorites.isEmpty {
            section(Strings.favourites)
            // Its own ids per section: a channel in Favourites and in the list would otherwise share one, and the lazy
            // stack mixed their rows up (gaps, missing channels, two marked as playing).
            ForEach(Array(favorites.enumerated()).map { Numbered(id: "f:" + $0.element.key, index: $0.offset, channel: $0.element) }) { item in
                let ch = item.channel, i = item.index
                row(ch, current: ch.key == list.current, group: ch.group.flatMap { groupNames[$0] }, programme: showing(ch), index: i, count: favorites.count)
            }
        }
        section(heading(list, groupNames))
        let shown = filtered(list)
        if shown.isEmpty {
            Text(list.channels.isEmpty ? Strings.thereAreNoChannelsInGoattvs
                                       : Strings.noChannelsFound)
                .font(.goat(.subheadline)).foregroundStyle(Theme.dim).padding(.vertical, 12)
        }
        ForEach(Array(shown.enumerated()).map { Numbered(id: "l:" + $0.element.key, index: $0.offset, channel: $0.element) }) { item in
            let ch = item.channel, i = item.index
            row(ch, current: ch.key == list.current, group: ch.group.flatMap { groupNames[$0] }, programme: showing(ch), index: i, count: shown.count)
        }
        if list.truncated {
            Text(Strings.theListIsTooLongOnly)
                .font(.goat(.caption)).foregroundStyle(Theme.dim).padding(.vertical, 8)
        }
    }

    /// The full list's heading: the chip that is picked (All, a list or a group).
    private func heading(_ list: ChannelList, _ groupNames: [String: String]) -> String {
        guard let filter else { return Strings.all }
        let id = String(filter.dropFirst(2))
        if filter.hasPrefix("l:") { return "★ " + (list.lists.first { $0.id == id }?.name ?? "") }
        return groupNames[id] ?? Strings.all
    }

    private func filtered(_ list: ChannelList) -> [TVChannel] {
        let q = query.trimmingCharacters(in: .whitespaces)
        let pool: [TVChannel]
        if let filter, filter.hasPrefix("l:") {
            let keys = list.lists.first { "l:" + $0.id == filter }?.keys ?? []
            let byKey = Dictionary(list.channels.map { ($0.key, $0) }, uniquingKeysWith: { a, _ in a })
            pool = keys.compactMap { byKey[$0] }
        } else {
            pool = list.channels.filter { filter == nil || $0.group.map { "g:" + $0 } == filter }
        }
        return pool.filter { ch in
            q.isEmpty || ch.name.localizedCaseInsensitiveContains(q) || (ch.num.map { String($0).hasPrefix(q) } ?? false)
        }
    }

    /// O programa que está a dar no canal, se o GoatTV deu o guia.
    private func showing(_ channel: TVChannel) -> Programme? {
        model.guide?.items[channel.key]?.showing(at: Int64(clock.timeIntervalSince1970 * 1000))
    }

    /// Sem lista: a carregar, o GoatTV fechado (com "Abrir o GoatTV" se der para o abrir daqui) ou uma falha.
    @ViewBuilder
    private var state: some View {
        VStack(spacing: 10) {
            if model.openingGoatTV || model.channelsStatus == .unknown {
                ProgressView().tint(Theme.dim)
            } else if model.channelsStatus == .closed {
                if model.goatTVApp != nil {
                    Text(Strings.goattvIsntOpenOnTheTv).font(.goat(.subheadline)).foregroundStyle(Theme.dim)
                    Button(Strings.openGoattv) { model.openGoatTV() }
                        .buttonStyle(.borderedProminent)
                        .buttonBorderShape(.capsule)
                        .tint(Theme.accent)
                        .accessibilityIdentifier("open-goattv")
                } else {
                    Text(model.goatTVClosedLine).font(.goat(.subheadline)).foregroundStyle(Theme.dim)
                        .accessibilityIdentifier("goattv-closed")
                }
            } else {
                Text(Strings.couldntGetTheChannelsFromGoattv).font(.goat(.subheadline)).foregroundStyle(Theme.dim)
                Button(Strings.tryAgain) { model.refreshChannels() }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity)
        .liquidGlass(RoundedRectangle(cornerRadius: Corners.card, style: .continuous), interactive: false)
    }

    private func section(_ title: String) -> some View {
        Text(title.uppercased(with: Locale(identifier: Locale.preferredLanguages.first ?? "en"))).font(.goat(12, .bold)).tracking(0.8).foregroundStyle(Theme.dim)
            .padding(.horizontal, 6).padding(.top, 18).padding(.bottom, 7)
    }

    /// What's on the TV, in its own panel at the top of the list: tap to play it again.
    private func nowPlaying(_ channel: TVChannel, programme: Programme?) -> some View {
        Button {
            model.play(channel)
        } label: {
            HStack(spacing: 12) {
                ChannelLogoView(channel: channel, size: CGSize(width: 48, height: 34), background: Theme.surfaceHigh)
                VStack(alignment: .leading, spacing: 1) {
                    Text(Strings.nowPlaying + (channel.num.map { " · \($0)" } ?? ""))
                        .font(.goat(12.5, .semibold)).foregroundStyle(Theme.accent).lineLimit(1)
                    Text(channel.name).font(.goat(16, .semibold)).foregroundStyle(Theme.text).lineLimit(1)
                    if let programme {
                        let left = max(1, (programme.endMs - now) / 60_000 + 1)
                        Text(programme.title + " · " + Lf("{0} min left", "faltam {0} min", left))
                            .font(.goat(13)).foregroundStyle(Theme.dim).lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
                Image(systemName: "play.fill").font(.system(size: 17)).foregroundStyle(Theme.accent)
            }
            .padding(.leading, 10).padding(.trailing, 14).padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: Corners.section, style: .continuous).fill(Theme.card))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("channel:\(channel.name)")
    }

    private func chip(_ title: String, selected: Bool, id: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(.goat(14, .semibold)).lineLimit(1)
                .foregroundStyle(selected ? Theme.onPrimary : Theme.dim)
                .padding(.horizontal, 14)
                .frame(height: 32)
                .background(Capsule().fill(selected ? Theme.primary : Theme.card))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityIdentifier(id)
    }

    /// One channel in a flat panel: rows [index] of [count] share it, with a line between them after the logo.
    private func row(_ channel: TVChannel, current: Bool, group: String?, programme: Programme?, index: Int, count: Int) -> some View {
        let round = CGFloat(Corners.section)
        let top = index == 0 ? round : 0
        let bottom = index == count - 1 ? round : 0
        return Button {
            model.play(channel)
        } label: {
            HStack(spacing: 0) {
                Text(channel.num.map { String($0) } ?? "")
                    .font(.goat(13, .semibold).monospacedDigit()).foregroundStyle(Theme.faint)
                    .frame(width: 26)
                ChannelLogoView(channel: channel, size: CGSize(width: 44, height: 32), background: Theme.surfaceHigh)
                    .padding(.leading, 6).padding(.trailing, 12)
                VStack(alignment: .leading, spacing: 1) {
                    Text(channel.name).font(.goat(16, .semibold)).foregroundStyle(current ? Theme.accent : Theme.text).lineLimit(1)
                    // Com guia, o programa que está a dar e quanto já passou; sem guia, o grupo.
                    if let programme {
                        Text(programme.title).font(.goat(13)).foregroundStyle(Theme.dim).lineLimit(1)
                            .accessibilityIdentifier("programme:\(channel.name)")
                        ZStack(alignment: .leading) {
                            Capsule().fill(Theme.line).frame(width: 110, height: 3)
                            Capsule().fill(Theme.accent).frame(width: 110 * programme.progress(now: now), height: 3)
                        }
                        .padding(.top, 4)
                    } else if let group {
                        Text(group).font(.goat(13)).foregroundStyle(Theme.dim).lineLimit(1)
                    }
                }
                Spacer(minLength: 8)
                if current {
                    Image(systemName: "play.fill").font(.system(size: 16)).foregroundStyle(Theme.accent)
                } else if channel.favorite {
                    Image(systemName: "star.fill").font(.system(size: 15)).foregroundStyle(Theme.favorite)
                }
            }
            .padding(.leading, 6).padding(.trailing, 14).padding(.vertical, 9)
            .background(UnevenRoundedRectangle(topLeadingRadius: top, bottomLeadingRadius: bottom, bottomTrailingRadius: bottom,
                                               topTrailingRadius: top, style: .continuous).fill(Theme.card))
            .overlay(alignment: .top) {
                if index > 0 { Rectangle().fill(Theme.line).frame(height: 1).padding(.leading, 88) }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("channel:\(channel.name)")
    }
}

/// As teclas que não cabem no comando e as opções, cada uma no seu separador.
struct MoreSheet: View {
    @Environment(RemoteModel.self) private var model
    @State private var tab = 0
    private let columns = Array(repeating: GridItem(.flexible(), spacing: 8), count: 4)

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    SegmentedTabs(labels: [(Strings.keys, "tab:keys"), (Strings.options, "tab:options")], selected: $tab, fill: true)
                        .frame(height: 44)
                        .padding(.top, 26)
                    if tab == 0 {
                        LazyVGrid(columns: columns, spacing: 8) {
                            ForEach(moreKeys(model)) { MoreKey(key: $0) }
                        }
                        .padding(8)
                        .liquidGlass(RoundedRectangle(cornerRadius: Corners.section, style: .continuous), interactive: false)
                    } else {
                        OptionsList()
                            .padding(.horizontal, 14)
                            .liquidGlass(RoundedRectangle(cornerRadius: Corners.section, style: .continuous), interactive: false)
                    }
                }
                .padding(.horizontal, 18)
                .padding(.bottom, 18)
            }
            .toolbar(.hidden, for: .navigationBar)
        }
    }
}

/// The options: in More on an iPhone, in the Settings tab on an iPad. There the numbers have their own tab, so the
/// option that shows them on the pad is left out. `sides`: the pad and the panel are side by side, and can switch.
struct OptionsList: View {
    @Environment(RemoteModel.self) private var model
    /// On an iPad, what opens the TV's page and the diagnostics in their own sheets (nil: pushed, inside More).
    var onSheet: ((RemoteSheet) -> Void)?
    var sides = false
    /// A política de privacidade do GoatRemote (pública, no site).
    private static let privacyURL = URL(string: "https://thegoat.systems/privacy")!

    var body: some View {
        @Bindable var model = model
        VStack(spacing: 0) {
            if model.tvHasLauncher {
                TVPanelRow(open: onSheet.map { open in { open(.tvPanel) } })
                Divider()
            }
            if model.canVibrate {
                toggle("iphone.radiowaves.left.and.right", Theme.green, Strings.vibration, nil, $model.haptics, id: "opt:haptics")
                Divider()
            }
            toggle("speaker.wave.2.fill", Theme.accent2, Strings.phoneVolumeButtons, Strings.changeTheTvsVolumeWhileThe,
                   $model.volumeButtons, id: "opt:volumeButtons")
            Divider()
            // Number keys only for an Android TV: an Apple TV has no number keys.
            if model.numberKeysApply, onSheet == nil {
                toggle("circle.grid.3x3.fill", Theme.orange, Strings.numberKeys, Strings.showTheNumberPadOn, $model.numberKeys, id: "numberKeys")
                Divider()
            }
            toggle("captions.bubble.fill", Theme.teal, Strings.keyNames, Strings.showTheNamesUnderTheKeys, $model.keyNames, id: "opt:keyNames")
            Divider()
            if sides {
                toggle("arrow.left.arrow.right", Theme.orange, Strings.switchSides, Strings.moveTheArrowsToTheOther,
                       $model.switchSides.animation(.easeInOut(duration: 0.3)), id: "opt:switchSides")
                Divider()
            }
            // Where there's no room for both, the choices go under the name.
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 8) {
                    themeName
                    Spacer(minLength: 4)
                    themeChoices
                }
                VStack(alignment: .leading, spacing: 8) {
                    themeName
                    themeChoices.frame(maxWidth: .infinity, alignment: .trailing)
                }
            }
            .padding(.vertical, 10)
            .accessibilityIdentifier("opt:theme")
            Divider()
            // A versão do TestFlight atualiza-se pelo TestFlight: só mostra o número (sem a IPA do GitHub,
            // que a Apple não aceita).
            #if TESTFLIGHT
            HStack(spacing: 8) {
                OptionIcon(symbol: "arrow.down.circle", tint: Theme.accent)
                VStack(alignment: .leading, spacing: 2) {
                    Text(Strings.version).font(.goat(16, .medium)).foregroundStyle(Theme.text)
                    Text(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "")
                        .font(.goat(12.5)).foregroundStyle(Theme.dim)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, 12)
            #else
            UpdateRow()
            #endif
            Divider()
            Group {
                let label = link("text.alignleft", Strings.diagnostics, Strings.whatTheAppDidToSend, arrow: "chevron.right")
                if let onSheet {
                    Button { onSheet(.diagnostics) } label: { label }
                } else {
                    NavigationLink { DiagnosticsView() } label: { label }
                }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("opt:diagnostics")
            Divider()
            // A política de privacidade abre no Safari (a app não tem conta). Igual no Android (Sheets.kt).
            Link(destination: Self.privacyURL) {
                link("shield.fill", Strings.privacyPolicy, Strings.whatTheAppKeepsAndSends, arrow: "arrow.up.right")
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("opt:privacy")
        }
        .tint(Theme.accent)
    }

    private var themeName: some View {
        HStack(spacing: 8) {
            OptionIcon(symbol: "circle.lefthalf.filled", tint: Theme.dim)
            Text(Strings.theme).font(.goat(16, .medium)).foregroundStyle(Theme.text)
        }
    }

    private var themeChoices: some View {
        SegmentedTabs(labels: [(Strings.themeSystem, "theme:system"), (Strings.themeDark, "theme:dark"), (Strings.themeLight, "theme:light")],
                      selected: Binding(get: { ThemeChoice.allCases.firstIndex(of: model.theme) ?? 0 },
                                        set: { model.theme = ThemeChoice.allCases[$0] }))
            .frame(height: 36)
    }

    private func toggle(_ symbol: String, _ tint: Color, _ title: String, _ detail: String?, _ isOn: Binding<Bool>, id: String) -> some View {
        Toggle(isOn: isOn) {
            HStack(spacing: 8) {
                OptionIcon(symbol: symbol, tint: tint)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.goat(16, .medium)).foregroundStyle(Theme.text)
                    if let detail { Text(detail).font(.goat(12.5)).foregroundStyle(Theme.dim) }
                }
            }
        }
        .padding(.vertical, 10)
        .accessibilityIdentifier(id)
    }

    private func link(_ symbol: String, _ title: String, _ detail: String, arrow: String) -> some View {
        HStack(spacing: 8) {
            OptionIcon(symbol: symbol, tint: Theme.dim)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.goat(16, .medium)).foregroundStyle(Theme.text)
                Text(detail).font(.goat(12.5)).foregroundStyle(Theme.dim)
            }
            Spacer()
            Image(systemName: arrow).font(.footnote.weight(.semibold)).foregroundStyle(Theme.dim)
        }
        .padding(.vertical, 12)
        .contentShape(Rectangle())
    }
}

/// A key of the Keys tab. On an iPad the keyboard and the channels can be among them.
struct PanelKey: Identifiable {
    let symbol: String
    let title: String
    let id: String
    let onTap: () -> Void
    var onHold: ((Bool) -> Void)?
}

/// As teclas do separador Teclas, quatro por linha.
@MainActor
func moreKeys(_ model: RemoteModel) -> [PanelKey] {
    func key(_ key: Key, _ symbol: String, _ title: String) -> PanelKey {
        PanelKey(symbol: symbol, title: title, id: "key:\(key)", onTap: { model.press(key) }, onHold: { model.hold(key, down: $0) })
    }
    return [
        key(.volumeDown, "speaker.minus.fill", Strings.volDown),
        key(.volumeUp, "speaker.plus.fill", Strings.volUp),
        key(.channelDown, "chevron.down.2", Strings.channelDown),
        key(.channelUp, "chevron.up.2", Strings.channelUp),
        key(.search, "magnifyingglass", Strings.search),
        key(.menu, "line.3.horizontal", "Menu"),
        key(.guide, "list.bullet.rectangle", Strings.guide),
        key(.info, "info.circle", "Info"),
        key(.captions, "captions.bubble", Strings.subtitles),
        key(.audioTrack, "waveform", Strings.audio),
        key(.lastChannel, "arrow.uturn.backward.circle", Strings.lastCh),
        key(.input, "rectangle.connected.to.line.below", Strings.input),
        key(.settings, "gearshape", Strings.settings),
        key(.stop, "stop.fill", "Stop"),
        key(.previous, "backward.end.fill", Strings.previous),
        key(.next, "forward.end.fill", Strings.next),
    ]
}

struct MoreKey: View {
    let key: PanelKey
    /// On an iPad the key fills the room it gets, and what is in it grows by this.
    var scale: CGFloat?

    var body: some View {
        let grown = scale ?? 1
        PressArea(onTap: key.onTap, onHold: key.onHold) { pressed in
            VStack(spacing: 6 * grown) {
                Image(systemName: key.symbol).font(.system(size: 20 * grown, weight: .medium)).foregroundStyle(Theme.text)
                    .frame(height: 26 * grown)
                Text(key.title).font(.goat(12 * grown, .medium)).foregroundStyle(Theme.dim).lineLimit(1)
                    .minimumScaleFactor(scale == nil ? 1 : 0.75)
            }
            .padding(.horizontal, scale == nil ? 0 : 4)
            .frame(maxWidth: .infinity, minHeight: scale == nil ? 68 : 0, maxHeight: scale == nil ? nil : .infinity)
            .liquidGlass(RoundedRectangle(cornerRadius: scale == nil ? 8 : 12, style: .continuous), pressed: pressed)
        }
        .accessibilityElement()
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier(key.id)
        .accessibilityLabel(key.title)
    }
}

/// O símbolo de uma opção, num quadrado da cor dele.
struct OptionIcon: View {
    let symbol: String
    let tint: Color

    var body: some View {
        Image(systemName: symbol).font(.system(size: 15, weight: .semibold)).foregroundStyle(tint)
            .frame(width: 34, height: 34)
            .background(RoundedRectangle(cornerRadius: Corners.plate, style: .continuous).fill(tint.opacity(0.16)))
            .padding(.trailing, 4)
    }
}

/// Escolher um de poucos: os separadores do Mais ([fill]: ocupam a largura toda) e o tema.
struct SegmentedTabs: View {
    let labels: [(String, String)]
    @Binding var selected: Int
    var fill = false

    var body: some View {
        HStack(spacing: 2) {
            ForEach(labels.indices, id: \.self) { i in
                Button { selected = i } label: {
                    Text(labels[i].0).font(.goat(fill ? 15 : 14, .semibold))
                        .foregroundStyle(i == selected ? Theme.onPrimary : Theme.dim)
                        .lineLimit(1)
                        .padding(.horizontal, fill ? 0 : 11)
                        .frame(maxWidth: fill ? .infinity : nil, maxHeight: .infinity)
                        .background(Capsule().fill(i == selected ? Theme.primary : Color.clear))
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(i == selected ? .isSelected : [])
                .accessibilityIdentifier(labels[i].1)
            }
        }
        .padding(3)
        .background(Capsule().fill(fill ? Theme.card : Theme.chip))
    }
}

/// O registo de diagnóstico (DebugLog): ver, copiar, partilhar ou limpar. Não sai do telemóvel a não ser que se partilhe.
struct DiagnosticsView: View {
    @State private var text = ""
    @State private var message = ""
    @State private var contact = ""
    @State private var sending = false
    @State private var result: String?
    @State private var confirmClear = false
    @State private var confirmSend = false
    @State private var online = true
    @State private var sinceSent: Int?

    /// No report without Wi-Fi, without a word about what happened, or right after another one.
    private var gate: ReportGate { ReportGate.of(online: online, sinceSent: sinceSent, message: message) }

    private func look() {
        online = !BrandScanHosts.home(BrandScan.ownAddresses()).isEmpty
        sinceSent = DebugLog.sinceSent
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                VStack(alignment: .leading, spacing: 10) {
                    TextField(Strings.whatHappened, text: $message, axis: .vertical)
                        .lineLimit(2...5)
                        .accessibilityIdentifier("diagnostics:message")
                    Divider()
                    TextField(Strings.howCanWeReachYouOptional, text: $contact)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    Button {
                        confirmSend = true
                    } label: {
                        HStack {
                            if sending { ProgressView().tint(.white) }
                            Text(Strings.sendReport).fontWeight(.semibold)
                        }
                        .frame(maxWidth: .infinity, minHeight: 44)
                    }
                    .buttonStyle(.borderedProminent)
                    .buttonBorderShape(.capsule)
                    .tint(Theme.accent)
                    .disabled(sending || gate != .ready)
                    .accessibilityIdentifier("diagnostics:send")
                    if let result {
                        Text(result).font(.goat(.footnote)).foregroundStyle(Theme.text)
                    }
                    if !sending, let why = gate.text {
                        Text(why).font(.goat(.footnote)).foregroundStyle(Theme.dim)
                            .accessibilityIdentifier("diagnostics:why")
                    }
                }
                .padding(16)
                .liquidGlass(RoundedRectangle(cornerRadius: Corners.card, style: .continuous), interactive: false)
                Text(Strings.neverIncludesPinsCodesOrKeys)
                    .font(.goat(.footnote)).foregroundStyle(Theme.dim)
                Text(text)
                    .font(.system(.caption2, design: .monospaced))
                    .foregroundStyle(Theme.text)
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityIdentifier("diagnostics:text")
            }
            .padding(18)
        }
        .scrollDismissesKeyboard(.interactively)
        .navigationTitle(Strings.diagnostics)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button { UIPasteboard.general.string = text } label: { Image(systemName: "doc.on.doc") }
                    .accessibilityLabel(Strings.copy)
                ShareLink(item: text) { Image(systemName: "square.and.arrow.up") }
                    .accessibilityIdentifier("diagnostics:share")
            }
            ToolbarItem(placement: .bottomBar) {
                Button(Strings.clear, role: .destructive) { confirmClear = true }
                    .accessibilityIdentifier("diagnostics:clear")
            }
        }
        // Havia quem enviasse relatórios sem querer: pergunta sempre antes.
        .alert(Strings.sendThisReport, isPresented: $confirmSend) {
            Button(Strings.sendReport) { Task { await send() } }
                .accessibilityIdentifier("confirm")
            Button(Strings.cancel, role: .cancel) {}
        } message: {
            Text(Strings.sendThisReportWhy)
        }
        .alert(Strings.clearTheDiagnosticsLog, isPresented: $confirmClear) {
            Button(Strings.clear, role: .destructive) {
                DebugLog.clear()
                text = DebugLog.text
            }
            Button(Strings.cancel, role: .cancel) {}
        } message: {
            Text(Strings.whatTheAppDidSoFar)
        }
        .onAppear {
            text = DebugLog.text
            look()
        }
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(2))
                look()
            }
        }
    }

    private func send() async {
        sending = true
        defer {
            look()
            sending = false
        }
        do {
            let id = try await DebugLog.send(message: message, contact: contact)
            result = Lf("Sent. Report {0}.", "Enviado. Relatório {0}.", id)
            message = ""
        } catch DebugLog.SendFailure.tooMany {
            result = Strings.tooManyReportsFromThisNetwork
        } catch let error as URLError where error.code == .cannotFindHost || error.code == .dnsLookupFailed {
            // Visto num iPhone: o DNS da rede (filtro no router ou no fornecedor) não encontrava o servidor.
            result = Strings.thisNetworkCantFindTheGoat
        } catch DebugLog.SendFailure.http(let status) {
            result = Lf("Couldn't send (HTTP {0}). Use Share instead.", "Não deu para enviar (HTTP {0}). Usa Partilhar.", status)
        } catch {
            result = Lf("Couldn't send: {0}", "Não deu para enviar: {0}", error.localizedDescription)
        }
        text = DebugLog.text
    }
}

/// As TVs: escolher, juntar, emparelhar outra vez e esquecer.
struct TVsSheet: View {
    @Environment(RemoteModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @StateObject private var finder = TVFinder()
    @State private var adding = false
    /// A TV que se vai esquecer, à espera da confirmação.
    @State private var forgetting: SavedTV?

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(model.tvs) { tv in
                        Button {
                            model.select(tv)
                            dismiss()
                        } label: {
                            HStack(spacing: 12) {
                                IconTile(symbol: tv.kind.symbol, tint: tv.id == model.current?.id ? Theme.green : Theme.accent)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(tv.name).font(.goat(16, .semibold)).foregroundStyle(Theme.text)
                                    Text(subtitle(tv)).font(.goat(.footnote)).foregroundStyle(Theme.faint).lineLimit(1)
                                }
                                Spacer()
                                if tv.id == model.current?.id { Image(systemName: "checkmark").foregroundStyle(Theme.accent) }
                            }
                        }
                        // Sem o deslizar até ao fim: esquecer pede sempre confirmação.
                        .swipeActions(allowsFullSwipe: false) {
                            Button(role: .destructive) { forgetting = tv } label: { Label(Strings.forget, systemImage: "trash") }
                        }
                        .listRowBackground(Theme.card)
                    }
                } footer: {
                    Text(Strings.swipeLeftOnATvTo)
                }
                let unpaired = finder.found.filter { found in !model.tvs.contains { $0.id == found.id } }
                if !unpaired.isEmpty {
                    Section(Strings.onThisNetwork) {
                        ForEach(unpaired) { found in FoundTVRow(found: found).listRowBackground(Theme.card) }
                    }
                }
                Section {
                    Button { adding = true } label: { actionLabel(Strings.addATv, "plus") }
                        .listRowBackground(Theme.card)
                    if model.current != nil {
                        Button {
                            model.repairCurrent()
                        } label: { actionLabel(Strings.pairThisTvAgain, "link") }
                            .listRowBackground(Theme.card)
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .navigationTitle(Strings.tvs)
            .navigationBarTitleDisplayMode(.inline)
            .sheet(isPresented: $adding) { AddTVView(onDone: { adding = false }).sheetCorners() }
            .alert(forgetting.map { Lf("Forget {0}?", "Esquecer {0}?", $0.name) } ?? "",
                   isPresented: Binding(get: { forgetting != nil }, set: { if !$0 { forgetting = nil } }),
                   presenting: forgetting) { tv in
                Button(Strings.forget, role: .destructive) { model.forget(tv) }
                Button(Strings.cancel, role: .cancel) {}
            } message: { _ in
                Text(Strings.toUseItAgainYoullHave)
            }
        }
        .onAppear { finder.start() }
        .onDisappear { finder.stop() }
        .onChange(of: finder.found) { _, found in model.relocate(found) }
    }

    private func actionLabel(_ title: String, _ symbol: String) -> some View {
        HStack(spacing: 12) {
            IconTile(symbol: symbol, tint: Theme.accent)
            Text(title).font(.goat(16, .semibold)).foregroundStyle(Theme.text)
        }
    }

    private func subtitle(_ tv: SavedTV) -> String {
        guard tv.id == model.current?.id else { return tv.host }
        var parts = [tv.host]
        if let vendor = model.state.vendor, let m = model.state.model { parts.append("\(vendor) \(m)") }
        switch model.status {
        case .connected: parts.append(Strings.connected)
        case .connecting: parts.append(Strings.connectingLower)
        default: break
        }
        return parts.joined(separator: " · ")
    }
}

/// Uma TV encontrada na rede e ainda por emparelhar: tocar emparelha.
struct FoundTVRow: View {
    @Environment(RemoteModel.self) private var model
    let found: FoundTV

    var body: some View {
        Button {
            model.startPairing(found)
        } label: {
            HStack(spacing: 12) {
                IconTile(symbol: found.kind.symbol, tint: Theme.accent2)
                VStack(alignment: .leading, spacing: 2) {
                    Text(found.name).font(.goat(16, .semibold)).foregroundStyle(Theme.text)
                    Text(found.kind.label).font(.goat(.footnote)).foregroundStyle(Theme.faint)
                }
                Spacer()
                Text(Strings.pair).font(.goat(.subheadline, .semibold)).foregroundStyle(Theme.accent)
            }
        }
        .accessibilityIdentifier("found:\(found.name)")
    }
}

/// Um símbolo num quadrado com a cor dele, como nas Definições do GoatTV.
struct IconTile: View {
    let symbol: String
    let tint: Color

    var body: some View {
        Image(systemName: symbol).font(.system(size: 16, weight: .semibold)).foregroundStyle(tint)
            .frame(width: 38, height: 38)
            .background(RoundedRectangle(cornerRadius: Corners.plate, style: .continuous).fill(tint.opacity(0.16)))
    }
}

/// A channel with its place in a section and an id of that section's own (see ChannelsSheet.content).
private struct Numbered: Identifiable {
    let id: String
    let index: Int
    let channel: TVChannel
}
