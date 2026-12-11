import Foundation
import RemoteCore

/// O que o comando faz à TV (no iPhone, só Android TV / Google TV; a Apple TV usa o comando da Apple).
protocol TVControl: AnyObject {
    var onState: (@MainActor (TVState) -> Void)? { get set }
    var onClose: (@MainActor () -> Void)? { get set }
    var state: TVState { get }
    func connect() async throws
    func key(_ key: Key, _ direction: KeyDirection)
    func text(_ text: String)
    /// A folha do teclado abriu no iPhone.
    func startTyping()
    /// Abre uma app pelo pacote.
    func openApp(_ id: String)
    func close()
}

extension TVControl {
    func key(_ key: Key) { self.key(key, .short) }
    func startTyping() {}
}

extension RemoteLink: TVControl {}
