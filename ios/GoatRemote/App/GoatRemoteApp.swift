import SwiftUI

@main
struct GoatRemoteApp: App {
    @State private var model = RemoteModel()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environment(model)
                .preferredColorScheme(.dark)
                .onChange(of: scenePhase) { _, phase in
                    if phase != .inactive { DebugLog.add("App \(phase == .active ? "active" : "background")") }
                    // O iOS não deixa a ligação aberta em segundo plano: fecha-se e volta-se a abrir.
                    if phase == .active { model.appStarted() }
                    if phase == .background { model.appStopped() }
                }
        }
    }
}

struct ContentView: View {
    @Environment(RemoteModel.self) private var model

    var body: some View {
        @Bindable var model = model
        ZStack {
            Theme.background.ignoresSafeArea()
            if model.tvs.isEmpty {
                AddTVView()
            } else {
                RemoteView()
            }
        }
        .tint(Theme.accent)
        .sheet(item: $model.pairing) { pairing in
            PairingSheet(pairing: pairing)
        }
    }
}
