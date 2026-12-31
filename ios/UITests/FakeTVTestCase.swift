import XCTest

/// O que os percursos têm em comum: a TV falsa (tools/AtvTool.java, anunciada como "Living Room TV"), o emparelhamento
/// com ela e um screenshot a cada passo.
class FakeTVTestCase: XCTestCase {
    let app = XCUIApplication()
    private var step = 0
    private var alreadyLogged = 0

    override func setUp() {
        continueAfterFailure = true
        app.launchArguments = ["-UITestReset", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        // A TV falsa continua ligada entre testes: o que ela já tinha escrito não conta para este.
        alreadyLogged = wholeLog().count
    }

    /// O que a TV falsa recebeu desde que este teste começou, uma linha por coisa.
    func tvLog() -> [String] { Array(wholeLog().dropFirst(alreadyLogged)) }

    private func wholeLog() -> [String] { (fetch("log") ?? "").components(separatedBy: "\n").filter { !$0.isEmpty } }

    /// Opens the app; the question about the local network, if it comes, is answered with a yes.
    func launch() {
        addUIInterruptionMonitor(withDescription: "Rede local") { alert in
            for title in ["Allow", "OK"] where alert.buttons[title].exists {
                alert.buttons[title].tap()
                return true
            }
            return false
        }
        app.launch()
    }

    /// Abre a app, encontra a TV falsa e emparelha com o código que ela mostra.
    func pair() {
        launch()
        let tv = app.buttons["found:Living Room TV"]
        XCTAssertTrue(tv.waitForExistence(timeout: 30), "A TV falsa não apareceu na lista")
        shot("discover")
        tv.tap()
        app.swipeUp() // dá ao monitor do alerta da rede local a vez de atuar, se aparecer
        let field = app.textFields["code-field"]
        // Numa máquina lenta, a procura das outras marcas ocupa a rede ao início e a primeira tentativa não chega à TV.
        let again = app.buttons["Try again"]
        for _ in 0..<4 where !field.waitForExistence(timeout: 12) && again.exists { again.tap() }
        XCTAssertTrue(field.waitForExistence(timeout: 20), "Não chegou a pedir o código")
        shot("code")
        let code = waitFor("code", timeout: 15)
        XCTAssertEqual(code.count, 6, "A TV falsa não mostrou código")
        field.typeText(code)
        XCTAssertTrue(app.descendants(matching: .any)["status"].waitForExistence(timeout: 20), "Não ligou ao comando")
        pause(1)
        shot("remote")
    }

    func pause(_ seconds: Double) { Thread.sleep(forTimeInterval: seconds) }

    func shot(_ name: String) {
        step += 1
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = String(format: "%02d-%@", step, name)
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    func attachLog() {
        let attachment = XCTAttachment(string: tvLog().joined(separator: "\n"))
        attachment.name = "fake-tv-log"
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    /// http://127.0.0.1:7000/<path> da TV falsa.
    func fetch(_ path: String) -> String? {
        var result: String?
        let done = DispatchSemaphore(value: 0)
        URLSession.shared.dataTask(with: URL(string: "http://127.0.0.1:7000/\(path)")!) { data, _, _ in
            result = data.map { String(decoding: $0, as: UTF8.self) }
            done.signal()
        }.resume()
        _ = done.wait(timeout: .now() + 5)
        return result
    }

    private func waitFor(_ path: String, timeout: TimeInterval) -> String {
        let until = Date().addingTimeInterval(timeout)
        while Date() < until {
            if let value = fetch(path)?.trimmingCharacters(in: .whitespacesAndNewlines), !value.isEmpty { return value }
            pause(0.5)
        }
        return ""
    }
}
