import UIKit

@MainActor
enum Device {
    /// What the texts call this device. The layout goes by the size of the window instead (RemoteShape).
    static let isPad = UIDevice.current.userInterfaceIdiom == .pad
}
