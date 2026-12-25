import RemoteCore
import SwiftUI

/// Escolher uma TV para emparelhar: as que se anunciam na rede, ou um IP escrito à mão.
struct AddTVView: View {
    @Environment(RemoteModel.self) private var model
    @StateObject private var finder = TVFinder()
    @State private var manualIP = ""
    /// Each "Search again" starts a new round; after 10 s with nothing found, the spinner turns into the tips card.
    @State private var round = 0
    @State private var slow = false
    @FocusState private var ipFocused: Bool
    /// The whole width of an iPad would stretch the list: it stays in the middle, this wide at most.
    private static let widest: CGFloat = 640
    let room: CGFloat
    var onDone: (() -> Void)?

    init(room: CGFloat = 0, onDone: (() -> Void)? = nil) {
        self.room = room
        self.onDone = onDone
    }

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
            List {
                Section {
                    if finder.found.isEmpty, finder.blocked {
                        // Sem a autorização da rede local, o iOS não deixa procurar: diz-se onde a dar.
                        VStack(alignment: .leading, spacing: 8) {
                            Text(Strings.goatremoteCantLookForTvsAllow)
                                .foregroundStyle(Theme.dim)
                            Button(Strings.openSettings) {
                                if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                            }
                            .foregroundStyle(Theme.accent)
                            .accessibilityIdentifier("add:settings")
                        }
                    } else if finder.found.isEmpty, finder.offline {
                        HStack(spacing: 12) {
                            Image(systemName: "wifi.slash").foregroundStyle(Theme.accent2)
                            Text(Strings.notOnWifi).foregroundStyle(Theme.dim)
                        }
                        .accessibilityElement(children: .combine)
                        .accessibilityIdentifier("add:no-wifi")
                    } else if finder.found.isEmpty, slow {
                        NoTVFound {
                            finder.stop()
                            finder.start()
                            round += 1
                        } onTypeIP: {
                            withAnimation { proxy.scrollTo("ip", anchor: .center) }
                            ipFocused = true
                        }
                    } else if finder.found.isEmpty {
                        HStack(spacing: 12) {
                            ProgressView()
                            Text(Strings.lookingForTvsOnThisNetwork).foregroundStyle(Theme.dim)
                        }
                    }
                    ForEach(finder.found) { tv in
                        if model.tvs.contains(where: { $0.id == tv.id }) {
                            HStack(spacing: 12) {
                                Image(systemName: tv.kind.symbol).foregroundStyle(Theme.accent).frame(width: 28)
                                Text(tv.name).foregroundStyle(Theme.text)
                                Spacer()
                                Text(Strings.pairedF).font(.goat(.caption)).foregroundStyle(Theme.dim)
                            }
                        } else {
                            FoundTVRow(found: tv)
                        }
                    }
                } header: {
                    Text(Strings.onThisNetwork)
                } footer: {
                    Text(Strings.androidTvGoogleTvShieldSony + " " + Strings.alsoOtherBrands)
                }
                Section(Strings.orByIpAddress) {
                    HStack {
                        TextField("192.168.1.50", text: $manualIP)
                            .keyboardType(.numbersAndPunctuation)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .accessibilityIdentifier("manual-ip")
                            .focused($ipFocused)
                        // Só um endereço vai para a TV: um texto colado (o diagnóstico, por exemplo) deixa o botão desligado.
                        Button(Strings.pair) {
                            guard let ip = ManualHost.parse(manualIP) else { return }
                            model.pairAddress(ip)
                        }
                        .disabled(ManualHost.parse(manualIP) == nil)
                    }
                    .id("ip")
                }
            }
            }
            .contentMargins(.horizontal, room > Self.widest ? (room - Self.widest) / 2 : nil, for: .scrollContent)
            .navigationTitle(Strings.addATv)
            .navigationBarTitleDisplayMode(room > Self.widest ? .inline : .automatic)
            .toolbar {
                if let onDone, !model.tvs.isEmpty {
                    ToolbarItem(placement: .cancellationAction) { Button(Strings.close, action: onDone) }
                }
                // Antes de haver uma TV não há o Mais: o diagnóstico fica aqui também.
                ToolbarItem(placement: .topBarTrailing) {
                    NavigationLink { DiagnosticsView() } label: { Image(systemName: "ladybug") }
                        .accessibilityLabel(Strings.diagnostics)
                        .accessibilityIdentifier("add:diagnostics")
                }
            }
        }
        .onAppear { finder.start() }
        // On Wi-Fi again: a search from the start, with its spinner first.
        .onChange(of: finder.offline) { _, offline in if !offline { round += 1 } }
        .task(id: round) {
            slow = false
            try? await Task.sleep(for: .seconds(10))
            if !Task.isCancelled { slow = true }
        }
        .onDisappear { finder.stop() }
        .onChange(of: finder.found) { _, found in model.relocate(found) }
        .onChange(of: model.current?.id) { _, _ in if model.pairing == nil { onDone?() } }
    }
}

/// No TV has answered for a while: the likely reasons, a new search, and the way to type the IP. The search keeps going.
struct NoTVFound: View {
    let onSearchAgain: () -> Void
    let onTypeIP: () -> Void
    /// "tv.slash" where the iPhone has it, else a plain TV.
    private static let symbol = UIImage(systemName: "tv.slash") != nil ? "tv.slash" : "tv"

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                OptionIcon(symbol: Self.symbol, tint: Theme.accent2)
                VStack(alignment: .leading, spacing: 1) {
                    Text(Strings.noTvFoundYet).font(.goat(16, .semibold)).foregroundStyle(Theme.text)
                    Text(Strings.stillLookingOnThisWifi).font(.goat(13)).foregroundStyle(Theme.dim)
                }
            }
            Rectangle().fill(Theme.line).frame(height: 1).padding(.top, 12).padding(.bottom, 10)
            ForEach(Array([Strings.turnTheTvOnSameWifi, Strings.guestWifiKeepsDevicesApart, Strings.orTypeTheTvsIpBelow].enumerated()),
                    id: \.offset) { i, tip in
                HStack(alignment: .top, spacing: 10) {
                    Text("\(i + 1)").font(.goat(12, .bold)).foregroundStyle(Theme.dim)
                        .frame(width: 20, height: 20)
                        .background(Circle().fill(Theme.chip))
                        .padding(.top, 1)
                    Text(tip).font(.goat(14)).foregroundStyle(Theme.text).fixedSize(horizontal: false, vertical: true)
                }
                .padding(.vertical, 4)
            }
            HStack(spacing: 8) {
                button(Strings.searchAgain, primary: false, id: "add:search-again", action: onSearchAgain)
                button(Strings.typeTheIp, primary: true, id: "add:type-ip", action: onTypeIP)
            }
            .padding(.top, 12)
        }
        .padding(.vertical, 4)
        .accessibilityIdentifier("add:no-tv")
    }

    private func button(_ title: String, primary: Bool, id: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(.goat(15, .semibold))
                .foregroundStyle(primary ? Theme.onPrimary : Theme.accent)
                .frame(maxWidth: .infinity, minHeight: 42)
                .background(Capsule().fill(primary ? Theme.primary : Theme.chip))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }
}

/// No PIN on the Apple TV's screen: what to change there, and a button that asks for it again. The same as on Android.
private struct NoPinHelp: View {
    let pairing: PairingModel
    /// The Apple TV said that it takes no new devices.
    let closed: Bool
    let onReport: () -> Void

    var body: some View {
        VStack(spacing: 20) {
            Text(closed ? Strings.theAppleTvIsntAcceptingNew : Strings.noPinOnTheTv)
                .font(.goat(.headline))
                .foregroundStyle(Theme.dim)
                .multilineTextAlignment(.center)
            VStack(alignment: .leading, spacing: 14) {
                ForEach(Array([Strings.onTheAppleTvOpenSettings, Strings.turnAirplayOnAndSetAllow, Strings.stayOnThatScreenAndTap].enumerated()), id: \.offset) { i, step in
                    HStack(alignment: .firstTextBaseline, spacing: 12) {
                        Text("\(i + 1)").font(.goat(16, .semibold)).foregroundStyle(Theme.accent).frame(minWidth: 11, alignment: .leading)
                        Text(step).font(.goat(16)).foregroundStyle(Theme.text).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
            .background(RoundedRectangle(cornerRadius: Corners.card, style: .continuous).fill(Theme.surface))
            Button(Strings.showThePin) { pairing.showPin() }
                .buttonStyle(.borderedProminent)
                .buttonBorderShape(.capsule)
                .tint(Theme.accent)
                .accessibilityIdentifier("pairing:show-pin")
            if pairing.noPinCount > 1 {
                Text(Strings.stillNoPinRestartTheApple)
                    .font(.goat(.subheadline))
                    .foregroundStyle(Theme.dim)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                Button(Strings.sendAReport, action: onReport)
                    .font(.goat(.subheadline))
                    .foregroundStyle(Theme.accent)
                    .accessibilityIdentifier("pairing:report")
            }
        }
    }
}

/// O emparelhamento: a TV mostra um código de 6 caracteres e escreve-se aqui.
struct PairingSheet: View {
    @Environment(RemoteModel.self) private var model
    let pairing: PairingModel
    @State private var code = ""
    @State private var diagnostics = false
    @FocusState private var focused: Bool

    init(pairing: PairingModel) {
        self.pairing = pairing
    }

    var body: some View {
        VStack(spacing: 22) {
            if !pairing.phase.isNoPin {
                Image(systemName: "tv.and.mediabox").font(.system(size: 44)).foregroundStyle(Theme.gradient)
            }
            Text(pairing.name).font(.goat(.title2, .semibold)).multilineTextAlignment(.center)
            switch pairing.phase {
            case .connecting:
                ProgressView(Strings.connectingToTheTv)
            case .waitingCode(let retry):
                Text(retry
                     ? Strings.thatCodeDoesntMatchCheckThe
                     : pairing.kind.usesPin
                        ? Strings.typeThePinShownOnThe
                        : Strings.typeTheCodeShownOnThe)
                    .foregroundStyle(retry ? Theme.power : Theme.dim)
                    .multilineTextAlignment(.center)
                codeField
                // Algumas Apple TV (tvOS 26/27) entram em modo de PIN mas não o mostram: diz-se o que mudar nela.
                if pairing.kind == .apple {
                    Button(Strings.noPinOnTheTv) { pairing.noPin() }
                        .font(.goat(.subheadline))
                        .foregroundStyle(Theme.accent)
                        .accessibilityIdentifier("pairing:no-pin")
                }
            case .noPin(let closed):
                ScrollView { NoPinHelp(pairing: pairing, closed: closed) { diagnostics = true } }
                    .scrollBounceBehavior(.basedOnSize)
            case .checking:
                ProgressView(Strings.pairing)
            case .waitingApproval:
                Text(Strings.acceptGoatRemoteOnTheTv)
                    .foregroundStyle(Theme.dim)
                    .multilineTextAlignment(.center)
                ProgressView()
            case .done:
                Label(Strings.pairedM, systemImage: "checkmark.circle.fill").foregroundStyle(.green).font(.goat(.title3))
            case .failed(let why):
                Text(why).foregroundStyle(Theme.power).multilineTextAlignment(.center)
                Button(Strings.tryAgain) { pairing.retry() }
                    .buttonStyle(.borderedProminent)
                    .buttonBorderShape(.capsule)
                    .tint(Theme.accent)
                Button(Strings.sendAReport) { diagnostics = true }
                    .font(.goat(.subheadline))
                    .foregroundStyle(Theme.accent)
                    .accessibilityIdentifier("pairing:report")
            }
            if !pairing.phase.isNoPin { Spacer() }
            Button(Strings.cancel) {
                DebugLog.add("Pairing: Cancel tapped")
                pairing.cancel()
                model.pairing = nil
            }
            .foregroundStyle(Theme.dim)
        }
        .padding(28)
        .presentationDetents([pairing.phase.isNoPin ? .large : .medium])
        .sheet(isPresented: $diagnostics) {
            NavigationStack { DiagnosticsView() }
                .preferredColorScheme(model.theme.scheme)
                .sheetCorners()
        }
        .interactiveDismissDisabled(pairing.phase == .checking)
        .onDisappear {
            guard pairing.phase != .done else { return }
            DebugLog.add("Pairing: sheet closed (\(pairing.phase))")
            pairing.cancel()
        }
        .onChange(of: pairing.phase) { _, phase in
            if case .waitingCode = phase {
                code = ""
                focused = true
            }
        }
    }

    private var codeField: some View {
        TextField(pairing.kind.usesPin ? "1234" : "A1B2C3", text: $code)
            .font(.system(size: 34, weight: .semibold, design: .monospaced))
            .multilineTextAlignment(.center)
            .textInputAutocapitalization(.characters)
            .autocorrectionDisabled()
            .keyboardType(pairing.kind.usesPin ? .numberPad : .asciiCapable)
            .focused($focused)
            .padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: Corners.field, style: .continuous).fill(Theme.surface))
            .onAppear { focused = true }
            .onChange(of: code) { _, new in
                let allowed: (Character) -> Bool = pairing.kind.usesPin ? { $0.isNumber } : { $0.isHexDigit }
                let clean = String(new.uppercased().filter(allowed).prefix(pairing.codeLength))
                if clean != new { code = clean }
                if clean.count == pairing.codeLength { pairing.submit(clean) }
            }
            .accessibilityIdentifier("code-field")
    }
}
