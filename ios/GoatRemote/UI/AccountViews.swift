import RemoteCore
import SwiftUI
import UIKit

/// A linha da conta em Mais: o estado e, ao tocar, o ecrã da conta. Igual no Android (AccountSheet.kt).
struct AccountRow: View {
    @Environment(RemoteModel.self) private var model

    var body: some View {
        let account = model.account
        NavigationLink {
            AccountView()
        } label: {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(Strings.account).foregroundStyle(.white)
                    Text(account.signedIn ? account.email ?? Strings.sharedTvs : Strings.notSignedIn)
                        .font(.footnote).foregroundStyle(Theme.dim)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.dim)
            }
            .padding(.vertical, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("opt:account")
    }
}

struct AccountView: View {
    @Environment(RemoteModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var confirmOut = false

    var body: some View {
        let account = model.account
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                if account.signedIn {
                    Text(account.email ?? "").accessibilityIdentifier("account:email")
                    Text(Strings.sharedTvs).font(.footnote).foregroundStyle(Theme.dim)
                    Text(Strings.awayFromHome.uppercased()).font(.system(size: 12, weight: .bold)).tracking(0.7)
                        .foregroundStyle(Theme.faint).padding(.top, 8)
                    Text(Strings.awayWhy).font(.footnote).foregroundStyle(Theme.dim)
                    if account.awayTVs.isEmpty {
                        Text(Strings.noAwayTvs).font(.subheadline).foregroundStyle(Theme.dim)
                    } else {
                        VStack(spacing: 0) {
                            ForEach(Array(account.awayTVs.enumerated()), id: \.element.id) { i, tv in
                                if i > 0 { Divider() }
                                NavigationLink {
                                    AwayView(tv: tv)
                                } label: {
                                    HStack(spacing: 10) {
                                        Circle().fill(tv.online ? Color.green : Theme.dim).frame(width: 8, height: 8)
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(tv.name).foregroundStyle(.white)
                                            Text(tv.online ? Strings.online : Strings.offline).font(.footnote).foregroundStyle(Theme.dim)
                                        }
                                        Spacer()
                                        Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.dim)
                                    }
                                    .padding(.vertical, 12)
                                    .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("away:\(tv.name)")
                            }
                        }
                        .padding(.horizontal, 16)
                        .liquidGlass(RoundedRectangle(cornerRadius: 16, style: .continuous), interactive: false)
                    }
                    Button(role: .destructive) { confirmOut = true } label: {
                        Text(Strings.signOut).frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.bordered)
                    .padding(.top, 16)
                    .accessibilityIdentifier("account:signout")
                } else if let pending = account.pending {
                    Text(Strings.enterThisCode).font(.subheadline).foregroundStyle(Theme.dim)
                    Text(pending.code).font(.system(size: 34, weight: .bold, design: .monospaced))
                        .frame(maxWidth: .infinity).accessibilityIdentifier("account:code")
                    Button { openURL(pending.url) } label: {
                        Text(Strings.openTheWebsite).frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .accessibilityIdentifier("account:open")
                    HStack(spacing: 8) {
                        ProgressView().controlSize(.small)
                        Text(Strings.waitingForApproval).font(.footnote).foregroundStyle(Theme.dim)
                    }
                    Button(Strings.cancel) { account.cancelSignIn() }
                } else {
                    Text(Strings.accountWhy)
                    if let problem = account.problem {
                        Text(problem).font(.footnote).foregroundStyle(Theme.power)
                    }
                    Button { account.signIn() } label: {
                        Text(Strings.signIn).frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .padding(.top, 8)
                    .accessibilityIdentifier("account:signin")
                }
            }
            .padding(18)
            .tint(Theme.accent)
        }
        .navigationTitle(Strings.account)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { account.refreshAwayTVs() }
        .onDisappear { account.cancelSignIn() }
        .alert(Strings.signOut + "?", isPresented: $confirmOut) {
            Button(Strings.signOut, role: .destructive) { account.signOut() }
            Button(Strings.cancel, role: .cancel) {}
        } message: {
            Text(Strings.signOutWhy)
        }
    }
}

/// Uma TV fora de casa: o que está a dar, os canais do GoatTV, a imagem do ecrã e desligar.
struct AwayView: View {
    @Environment(RemoteModel.self) private var model
    let tv: AwayTV
    @State private var busy = false
    @State private var text: String?
    @State private var image: UIImage?
    @State private var channels: [TVChannel]?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                // The same page as at home (what's on, continue watching, sleep timer, family), through the account.
                TVPanel(ask: { name, args in await model.account.ask(tv.id, name, args.isEmpty ? nil : args) })
                    .padding(.bottom, 8)
                HStack(spacing: 8) {
                    action(Strings.whatsOn) { ask("status") }
                    action(Strings.channels) {
                        ask("channels") { json in
                            let data = try? JSONSerialization.data(withJSONObject: json)
                            channels = data.flatMap { try? GoatTVChannels.parse($0).channels }
                            image = nil
                            if channels?.isEmpty ?? true { text = Self.failure("no_goattv") }
                        }
                    }
                    action(Strings.screenshot) { ask("screenshot") }
                    action(Strings.turnOff) { ask("sleep") { _ in text = Strings.done } }
                }
                if busy {
                    HStack(spacing: 8) {
                        ProgressView().controlSize(.small)
                        Text(Strings.asking).font(.footnote).foregroundStyle(Theme.dim)
                    }
                }
                if let text { Text(text).accessibilityIdentifier("away:text") }
                if let image { Image(uiImage: image).resizable().scaledToFit().clipShape(RoundedRectangle(cornerRadius: 10)) }
                if let channels, !channels.isEmpty {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        ForEach(channels, id: \.key) { channel in
                            Button { ask("play", ["key": channel.key]) { _ in text = Strings.done } } label: {
                                HStack(spacing: 10) {
                                    Text(channel.num.map(String.init) ?? "").font(.footnote).foregroundStyle(Theme.dim)
                                    Text(channel.name).foregroundStyle(.white)
                                    Spacer()
                                }
                                .padding(.vertical, 10)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(18)
        }
        .navigationTitle(tv.name)
        .navigationBarTitleDisplayMode(.inline)
    }

    private func action(_ title: String, _ run: @escaping () -> Void) -> some View {
        Button(action: run) {
            Text(title).font(.caption).lineLimit(2).multilineTextAlignment(.center).frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.bordered)
        .tint(Theme.text)
        .disabled(busy)
        .accessibilityIdentifier("away:\(title)")
    }

    private func ask(_ name: String, _ args: [String: Any]? = nil, onJSON: (([String: Any]) -> Void)? = nil) {
        guard !busy else { return }
        busy = true
        text = nil
        Task {
            switch await model.account.ask(tv.id, name, args) {
            case .json(let json):
                if let onJSON { onJSON(json) } else { text = Self.describe(json) }
            case .image(let data):
                image = UIImage(data: data)
                channels = nil
            case .failed(let reason):
                text = Self.failure(reason)
            }
            busy = false
        }
    }

    /// O que a TV respondeu a "status": a app à frente e, no GoatTV, o canal e o programa.
    private static func describe(_ json: [String: Any]) -> String {
        func value(_ key: String) -> String? { (json[key] as? String).flatMap { $0.isEmpty ? nil : $0 } }
        let parts = [value("label") ?? value("app"), value("channel"), value("programme")].compactMap { $0 }
        return parts.isEmpty ? Strings.done : parts.joined(separator: " · ")
    }

    private static func failure(_ reason: String) -> String {
        switch reason {
        case "tv_offline", "command_expired": return Strings.theTvDidntAnswer
        case "no_goattv": return Strings.noGoatTvOnThisTv
        // O launcher só manda o ecrã inicial (como o site): com uma app à frente, protetor ou TV bloqueada recusa.
        case "app", "screensaver", "locked": return Strings.onlyTheHomeScreen
        case "offline": return Strings.couldntReachTheGoatAccount
        default: return Strings.couldntDoIt + " (\(reason))"
        }
    }
}
