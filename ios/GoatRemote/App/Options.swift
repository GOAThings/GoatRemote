import Foundation
import SwiftUI
import Observation
import RemoteCore

/// As opções (Mais → Opções), guardadas em UserDefaults com os nomes de sempre.
@MainActor
@Observable
final class Options {
    var haptics: Bool = UserDefaults.standard.object(forKey: StoreKeys.haptics) as? Bool ?? true {
        didSet { UserDefaults.standard.set(haptics, forKey: StoreKeys.haptics) }
    }
    /// Os botões de volume do iPhone mexem no volume da TV (com a app aberta).
    var volumeButtons: Bool = UserDefaults.standard.object(forKey: StoreKeys.volumeButtons) as? Bool ?? true {
        didSet { UserDefaults.standard.set(volumeButtons, forKey: StoreKeys.volumeButtons) }
    }
    /// The Numbers layout in the layout switch. Off by default; on for whoever was already using it.
    var numberKeys: Bool = UserDefaults.standard.object(forKey: StoreKeys.numberKeys) as? Bool
        ?? (UserDefaults.standard.string(forKey: StoreKeys.layout) == RemoteLayout.numbers.rawValue) {
        didSet { UserDefaults.standard.set(numberKeys, forKey: StoreKeys.numberKeys) }
    }
    /// The names under the keys at the bottom of the remote (Options → Key names): on by default.
    var keyNames: Bool = UserDefaults.standard.object(forKey: StoreKeys.keyNames) as? Bool ?? true {
        didSet { UserDefaults.standard.set(keyNames, forKey: StoreKeys.keyNames) }
    }
    /// On an iPad on its side, the arrows on the right and the panel on the left (Settings → Switch sides).
    var switchSides: Bool = UserDefaults.standard.bool(forKey: StoreKeys.switchSides) {
        didSet { UserDefaults.standard.set(switchSides, forKey: StoreKeys.switchSides) }
    }
    /// Dark, white, or following the iPhone (the default).
    var theme: ThemeChoice = ThemeChoice(rawValue: UserDefaults.standard.string(forKey: StoreKeys.theme) ?? "") ?? .system {
        didSet { UserDefaults.standard.set(theme.rawValue, forKey: StoreKeys.theme) }
    }
    /// Superfície de toque ou setas (D-pad). Quem tinha as "setas nas bordas" ligadas começa nas setas.
    var layout: RemoteLayout = RemoteLayout.saved(UserDefaults.standard.string(forKey: StoreKeys.layout),
                                                  dpadTaps: UserDefaults.standard.bool(forKey: StoreKeys.dpadTaps)) {
        didSet {
            UserDefaults.standard.set(layout.rawValue, forKey: StoreKeys.layout)
            UserDefaults.standard.removeObject(forKey: StoreKeys.dpadTaps)
        }
    }
}

/// The remote's colours: follow the iPhone, or always dark or always white.
enum ThemeChoice: String, CaseIterable {
    case system, dark, light

    /// What SwiftUI's preferredColorScheme takes (nil: the iPhone's own).
    var scheme: ColorScheme? {
        switch self {
        case .system: return nil
        case .dark: return .dark
        case .light: return .light
        }
    }
}
