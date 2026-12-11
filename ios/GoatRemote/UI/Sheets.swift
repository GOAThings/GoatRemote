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
            Text(youtube ? "YouTube" : model.state.textLabel ?? Strings.typeOnTheTv).font(.headline)
            // A TV pergunta que app abre o link (ex. com o Downloader): as letras esperam pela escolha.
            if youtube, model.state.currentApp == YouTubeSearch.chooser {
                Text(Strings.pickYouTubeOnTheTv).font(.subheadline).foregroundStyle(Theme.accent)
                    .accessibilityIdentifier("pick-youtube")
            }
            TextField(Strings.searchPassword, text: $text)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .focused($focused)
                .padding(14)
                .liquidGlass(RoundedRectangle(cornerRadius: 14, style: .continuous), interactive: false)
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
    private let columns = [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    if model.installedApps.isEmpty {
                        seenOnly
                    } else {
                        installed
                    }
                }
                .padding(18)
            }
            .navigationTitle(Strings.apps)
            .navigationBarTitleDisplayMode(.inline)
        }
        .onAppear { model.refreshApps() }
    }

    /// As apps da TV, as abertas há pouco primeiro.
    @ViewBuilder
    private var installed: some View {
        let byPackage = Dictionary(model.installedApps.map { ($0.package, $0) }, uniquingKeysWith: { a, _ in a })
        let recent = model.recentApps.compactMap { byPackage[$0] }.prefix(4)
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
                .font(.system(size: 16, weight: .semibold, design: .rounded))
            Text(model.recentApps.isEmpty
                 ? Strings.androidTvsDontShareTheirApp
                 : Strings.withGoatlauncherOnTheTvAll)
                .font(.footnote)
                .foregroundStyle(Theme.dim)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .liquidGlass(RoundedRectangle(cornerRadius: 18, style: .continuous), interactive: false)
        .padding(.top, 4)
    }

    private func section(_ title: String) -> some View {
        Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.dim)
    }

    private func tile(_ app: TVApp, symbol: String = "app.fill", remoteImage: Bool = true) -> some View {
        Button {
            model.launch(app)
            dismiss()
        } label: {
            ZStack {
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(LinearGradient(colors: [app.tint, app.tint.opacity(0.6)], startPoint: .topLeading, endPoint: .bottomTrailing))
                if remoteImage, let url = model.iconURL(app.package) {
                    RemoteImage(url: url) { image in
                        if let image {
                            if app.banner {
                                image.resizable().scaledToFill().accessibilityIdentifier("banner")
                            } else {
                                VStack(spacing: 6) {
                                    image.resizable().scaledToFit().frame(width: 46, height: 46).accessibilityIdentifier("banner")
                                    Text(app.label).font(.caption.weight(.semibold)).foregroundStyle(.white).lineLimit(1)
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
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("app:\(app.label)")
    }

    private func fallback(_ app: TVApp, symbol: String) -> some View {
        VStack(spacing: 6) {
            Image(systemName: symbol).font(.system(size: 24, weight: .semibold))
            Text(app.label).font(.caption.weight(.semibold)).lineLimit(1)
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
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 4) {
                    if let problem = model.playProblem {
                        Text(problem).font(.footnote).foregroundStyle(.orange).padding(.bottom, 6)
                            .accessibilityIdentifier("channels-problem")
                    }
                    if let list = model.channels {
                        content(list)
                    } else {
                        state
                    }
                }
                .padding(18)
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle(Strings.channels)
            .navigationBarTitleDisplayMode(.inline)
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

    @ViewBuilder
    private func content(_ list: ChannelList) -> some View {
        let groupNames = Dictionary(list.groups.map { ($0.id, $0.name) }, uniquingKeysWith: { a, _ in a })
        if let current = list.channels.first(where: { $0.key == list.current }) {
            nowPlaying(current)
        }
        let favorites = list.channels.filter(\.favorite)
        if !favorites.isEmpty {
            section(Strings.favourites).padding(.top, 10)
            ForEach(favorites) { row($0, current: $0.key == list.current, group: $0.group.flatMap { groupNames[$0] }, programme: showing($0)) }
        }
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(Theme.dim)
            TextField(Strings.searchChannels, text: $query)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .accessibilityIdentifier("channels-search")
        }
        .padding(12)
        .liquidGlass(RoundedRectangle(cornerRadius: 14, style: .continuous), interactive: false)
        .padding(.top, 10)
        if !list.groups.isEmpty || !list.lists.isEmpty {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    chip(Strings.all, selected: filter == nil, id: "group:*") { filter = nil }
                    // As listas de favoritos primeiro, com a estrela, como no GoatTV (a seguir aos Favoritos).
                    ForEach(list.lists) { l in
                        chip("★ " + l.name, selected: filter == "l:" + l.id, id: "list:\(l.name)") { filter = "l:" + l.id }
                    }
                    ForEach(list.groups) { g in
                        chip(g.name, selected: filter == "g:" + g.id, id: "group:\(g.name)") { filter = "g:" + g.id }
                    }
                }
            }
            .padding(.vertical, 6)
        }
        let shown = filtered(list)
        if shown.isEmpty {
            Text(list.channels.isEmpty ? Strings.thereAreNoChannelsInGoattvs
                                       : Strings.noChannelsFound)
                .font(.subheadline).foregroundStyle(Theme.dim).padding(.vertical, 12)
        }
        ForEach(shown) { row($0, current: $0.key == list.current, group: $0.group.flatMap { groupNames[$0] }, programme: showing($0)) }
        if list.truncated {
            Text(Strings.theListIsTooLongOnly)
                .font(.caption).foregroundStyle(Theme.dim).padding(.vertical, 8)
        }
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
                    Text(Strings.goattvIsntOpenOnTheTv).font(.subheadline).foregroundStyle(Theme.dim)
                    Button(Strings.openGoattv) { model.openGoatTV() }
                        .buttonStyle(.borderedProminent)
                        .tint(Theme.accent)
                        .accessibilityIdentifier("open-goattv")
                } else {
                    Text(model.goatTVClosedLine).font(.subheadline).foregroundStyle(Theme.dim)
                        .accessibilityIdentifier("goattv-closed")
                }
            } else {
                Text(Strings.couldntGetTheChannelsFromGoattv).font(.subheadline).foregroundStyle(Theme.dim)
                Button(Strings.tryAgain) { model.refreshChannels() }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity)
        .liquidGlass(RoundedRectangle(cornerRadius: 18, style: .continuous), interactive: false)
    }

    private func section(_ title: String) -> some View {
        Text(title.uppercased()).font(.system(size: 12, weight: .bold)).tracking(0.7).foregroundStyle(Theme.faint)
    }

    /// O canal que está a dar, em cartão no topo da lista.
    private func nowPlaying(_ channel: TVChannel) -> some View {
        Button {
            model.play(channel)
        } label: {
            HStack(spacing: 12) {
                ChannelLogoView(channel: channel, size: CGSize(width: 56, height: 38), background: .black.opacity(0.35))
                VStack(alignment: .leading, spacing: 2) {
                    Text((Strings.nowPlaying + (channel.num.map { " · \($0)" } ?? "")).uppercased())
                        .font(.system(size: 11, weight: .bold)).tracking(0.6).foregroundStyle(Theme.faint).lineLimit(1)
                    Text(channel.name).font(.system(size: 17, weight: .bold)).foregroundStyle(Theme.text).lineLimit(1)
                }
                Spacer(minLength: 0)
                Image(systemName: "play.fill").foregroundStyle(Theme.accent)
            }
            .padding(12)
            .background(HeroBackground(shape: RoundedRectangle(cornerRadius: 18, style: .continuous)))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("channel:\(channel.name)")
    }

    private func chip(_ title: String, selected: Bool, id: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(.subheadline.weight(selected ? .bold : .regular)).lineLimit(1)
                .foregroundStyle(selected ? Color.black : Theme.faint)
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .background(Capsule().fill(selected ? Color.white : Color.clear))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }

    private func row(_ channel: TVChannel, current: Bool, group: String?, programme: Programme? = nil) -> some View {
        Button {
            model.play(channel)
        } label: {
            HStack(spacing: 12) {
                Text(channel.num.map { String($0) } ?? "")
                    .font(.footnote.monospacedDigit()).foregroundStyle(Theme.faint)
                    .frame(width: 36, alignment: .leading)
                ChannelLogoView(channel: channel)
                VStack(alignment: .leading, spacing: 1) {
                    Text(channel.name).font(.system(size: 16, weight: .semibold)).foregroundStyle(current ? Theme.accent : Theme.text).lineLimit(1)
                    // Com guia, o programa que está a dar e quanto já passou; sem guia, o grupo.
                    if let programme {
                        Text(programme.title).font(.footnote).foregroundStyle(Theme.dim).lineLimit(1)
                            .accessibilityIdentifier("programme:\(channel.name)")
                        ZStack(alignment: .leading) {
                            Capsule().fill(Theme.faint.opacity(0.25)).frame(width: 120, height: 3)
                            Capsule().fill(current ? Theme.accent : Theme.dim)
                                .frame(width: 120 * programme.progress(now: Int64(clock.timeIntervalSince1970 * 1000)), height: 3)
                        }
                        .padding(.top, 3)
                    } else if let group {
                        Text(group).font(.footnote).foregroundStyle(Theme.faint).lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
                if current {
                    Image(systemName: "play.fill").foregroundStyle(Theme.accent)
                } else if channel.favorite {
                    Image(systemName: "star.fill").font(.footnote).foregroundStyle(Theme.favorite)
                }
            }
            .padding(.horizontal, 8)
            .padding(.vertical, 7)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(current ? Theme.accent.opacity(0.13) : .clear))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("channel:\(channel.name)")
    }
}

/// As teclas que não cabem no comando, os números e as opções.
struct MoreSheet: View {
    @Environment(RemoteModel.self) private var model
    private let columns = Array(repeating: GridItem(.flexible(), spacing: 10), count: 4)
    /// A política de privacidade do GoatRemote (pública, no site).
    private static let privacyURL = URL(string: "https://thegoat.systems/privacy")!

    var body: some View {
        @Bindable var model = model
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    LazyVGrid(columns: columns, spacing: 10) {
                        key(.volumeDown, "speaker.minus.fill", Strings.volDown)
                        key(.volumeUp, "speaker.plus.fill", Strings.volUp)
                        key(.channelDown, "chevron.down.2", Strings.channelDown)
                        key(.channelUp, "chevron.up.2", Strings.channelUp)
                        key(.search, "magnifyingglass", Strings.search)
                        key(.menu, "line.3.horizontal", "Menu")
                        key(.guide, "list.bullet.rectangle", Strings.guide)
                        key(.info, "info.circle", "Info")
                        key(.captions, "captions.bubble", Strings.subtitles)
                        key(.audioTrack, "waveform", Strings.audio)
                        key(.lastChannel, "arrow.uturn.backward.circle", Strings.lastCh)
                        key(.input, "rectangle.connected.to.line.below", Strings.input)
                        key(.settings, "gearshape", Strings.settings)
                        key(.stop, "stop.fill", "Stop")
                        key(.previous, "backward.end.fill", Strings.previous)
                        key(.next, "forward.end.fill", Strings.next)
                    }
                    Text(Strings.numbers.uppercased()).font(.system(size: 12, weight: .bold)).tracking(0.7).foregroundStyle(Theme.faint)
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: 5), spacing: 10) {
                        ForEach(0..<10) { n in
                            let digit = (n + 1) % 10
                            Button { model.press(Key(rawValue: Key.num0.rawValue + digit)!) } label: {
                                Text("\(digit)").font(.title3.weight(.semibold)).foregroundStyle(.white)
                                    .frame(maxWidth: .infinity, minHeight: 50)
                                    .liquidGlass(RoundedRectangle(cornerRadius: 14, style: .continuous), interactive: false)
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("num:\(digit)")
                        }
                    }
                    Text(Strings.options.uppercased()).font(.system(size: 12, weight: .bold)).tracking(0.7).foregroundStyle(Theme.faint)
                    VStack(spacing: 0) {
                        if model.tvHasLauncher {
                            TVPanelRow()
                            Divider()
                        }
                        Toggle(Strings.vibration, isOn: $model.haptics)
                            .padding(.vertical, 12)
                        Divider()
                        Toggle(isOn: $model.volumeButtons) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(Strings.phoneVolumeButtons)
                                Text(Strings.changeTheTvsVolumeWhileThe)
                                    .font(.footnote).foregroundStyle(Theme.dim)
                            }
                        }
                        .padding(.vertical, 12)
                        Divider()
                        // A versão do TestFlight atualiza-se pelo TestFlight: só mostra o número (sem a IPA do GitHub,
                        // que a Apple não aceita).
                        #if TESTFLIGHT
                        VStack(alignment: .leading, spacing: 2) {
                            Text(Strings.version).foregroundStyle(.white)
                            Text(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "")
                                .font(.footnote).foregroundStyle(Theme.dim)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.vertical, 12)
                        #else
                        UpdateRow()
                        #endif
                        Divider()
                        NavigationLink {
                            DiagnosticsView()
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(Strings.diagnostics).foregroundStyle(.white)
                                    Text(Strings.whatTheAppDidToSend)
                                        .font(.footnote).foregroundStyle(Theme.dim)
                                }
                                Spacer()
                                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.dim)
                            }
                            .padding(.vertical, 12)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("opt:diagnostics")
                        Divider()
                        // A política de privacidade abre no Safari (a app não tem conta). Igual no Android (Sheets.kt).
                        Link(destination: Self.privacyURL) {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(Strings.privacyPolicy).foregroundStyle(.white)
                                    Text(Strings.whatTheAppKeepsAndSends)
                                        .font(.footnote).foregroundStyle(Theme.dim)
                                }
                                Spacer()
                                Image(systemName: "arrow.up.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.dim)
                            }
                            .padding(.vertical, 12)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("opt:privacy")
                    }
                    .padding(.horizontal, 16)
                    .liquidGlass(RoundedRectangle(cornerRadius: 16, style: .continuous), interactive: false)
                    .tint(Theme.accent)
                }
                .padding(18)
            }
            .navigationTitle(Strings.more)
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private func key(_ key: Key, _ symbol: String, _ title: String) -> some View {
        PressArea(onTap: { model.press(key) }, onHold: { model.hold(key, down: $0) }) { pressed in
            VStack(spacing: 7) {
                Image(systemName: symbol).font(.system(size: 20, weight: .medium)).foregroundStyle(Theme.text)
                Text(title).font(.caption).foregroundStyle(Theme.dim).lineLimit(1)
            }
            .frame(maxWidth: .infinity, minHeight: 72)
            .liquidGlass(RoundedRectangle(cornerRadius: 16, style: .continuous), interactive: false, pressed: pressed)
        }
        .accessibilityElement()
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("key:\(key)")
        .accessibilityLabel(title)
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
                        Task { await send() }
                    } label: {
                        HStack {
                            if sending { ProgressView().tint(.white) }
                            Text(Strings.sendReport).fontWeight(.semibold)
                        }
                        .frame(maxWidth: .infinity, minHeight: 44)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(Theme.accent)
                    .disabled(sending)
                    .accessibilityIdentifier("diagnostics:send")
                    if let result {
                        Text(result).font(.footnote).foregroundStyle(.white)
                    }
                }
                .padding(16)
                .liquidGlass(RoundedRectangle(cornerRadius: 16, style: .continuous), interactive: false)
                Text(Strings.neverIncludesPinsCodesOrKeys)
                    .font(.footnote).foregroundStyle(Theme.dim)
                Text(text)
                    .font(.system(.caption2, design: .monospaced))
                    .foregroundStyle(.white)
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
        .alert(Strings.clearTheDiagnosticsLog, isPresented: $confirmClear) {
            Button(Strings.clear, role: .destructive) {
                DebugLog.clear()
                text = DebugLog.text
            }
            Button(Strings.cancel, role: .cancel) {}
        } message: {
            Text(Strings.whatTheAppDidSoFar)
        }
        .onAppear { text = DebugLog.text }
    }

    private func send() async {
        sending = true
        defer { sending = false }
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
                                    Text(tv.name).font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.text)
                                    Text(subtitle(tv)).font(.footnote).foregroundStyle(Theme.faint).lineLimit(1)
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
            .sheet(isPresented: $adding) { AddTVView(onDone: { adding = false }) }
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
            Text(title).font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.text)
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
                    Text(found.name).font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.text)
                    Text(found.kind == .apple ? "Apple TV" : "Android TV · Google TV").font(.footnote).foregroundStyle(Theme.faint)
                }
                Spacer()
                Text(Strings.pair).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.accent)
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
            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(tint.opacity(0.16)))
    }
}
