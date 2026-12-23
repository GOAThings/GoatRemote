import XCTest

/// The remote on an iPad (skipped on an iPhone): the pad with the tabs beside it, on its side and upright, with a
/// screenshot of each tab. At the end the pretend TV's log must have what each tab sent. The same as on Android
/// (TabletUiTest.kt).
final class TabletUITests: FakeTVTestCase {
    override func tearDown() {
        XCUIDevice.shared.orientation = .portrait
    }

    func testEveryTabBothWaysUp() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "An iPhone has its own layout: GoatRemoteUITests")
        XCUIDevice.shared.orientation = .landscapeLeft
        pair()
        app.buttons["layout:dpad"].tap()

        for upright in [false, true] {
            turn(upright)
            let way = upright ? "upright" : "side"
            // What is always there, whatever the tab. The keyboard and the channels are on the Keys tab when upright.
            for id in ["key:mute", "key:power", "key:rewind", "key:fastForward", "key:playPause", "key:back", "key:home"] {
                XCTAssertTrue(app.buttons[id].isHittable, "\(id), \(way)")
            }
            XCTAssertTrue(app.descendants(matching: .any)["dpad"].isHittable, "dpad, \(way)")

            // The volume stays in sight and follows the TV.
            open("tab:keys", app.buttons["key:volumeUp"])
            XCTAssertTrue(app.buttons["keyboard"].isHittable, "keyboard, \(way)")
            app.buttons["key:volumeUp"].tap()
            let bar = app.descendants(matching: .any)["volume-bar"]
            let until = Date().addingTimeInterval(5)
            var number = "", shown = ""
            repeat {
                pause(0.3)
                number = fetch("state").flatMap { $0.firstMatch(of: #/volume=(\d+)/#) }.map { String($0.1) } ?? ""
                shown = bar.exists ? bar.label : ""
            } while (number.isEmpty || shown != number) && Date() < until
            XCTAssertFalse(number.isEmpty)
            XCTAssertEqual(shown, number, "The volume bar, \(way)")
            shot("\(way)-keys")

            open("tab:apps", app.buttons["app:Kodi"].firstMatch)
            _ = app.images["banner"].firstMatch.waitForExistence(timeout: 10)
            pause(1)
            shot("\(way)-apps")

            open("tab:numbers", app.buttons["num:5"])
            XCTAssertFalse(app.buttons["key:volumeUp"].exists, "The keys are still there under the numbers")
            app.buttons[upright ? "num:7" : "num:5"].tap()
            pause(0.4)
            shot("\(way)-numbers")

            // The numbers have their tab, so the option for them is an iPhone's.
            open("tab:settings", app.buttons["opt:diagnostics"])
            XCTAssertFalse(app.switches["numberKeys"].exists)
            XCTAssertFalse(app.switches["opt:haptics"].exists)
            shot("\(way)-settings")

            // The arrows go to the right and back. Upright there are no sides to switch.
            let sides = app.switches["opt:switchSides"]
            XCTAssertEqual(sides.exists, !upright)
            if !upright {
                let pad = app.descendants(matching: .any)["dpad"], back = app.buttons["key:back"]
                XCTAssertLessThan(pad.frame.midX, back.frame.midX)
                sides.switches.firstMatch.tap()
                pause(1)
                XCTAssertGreaterThan(pad.frame.midX, back.frame.midX)
                shot("side-switched")
                sides.switches.firstMatch.tap()
                pause(1)
                XCTAssertLessThan(pad.frame.midX, back.frame.midX)
            }
        }

        // Turning keeps the tab, and an app opened from its tab leaves it open.
        turn(false)
        XCTAssertTrue(app.buttons["opt:diagnostics"].exists)
        open("tab:apps", app.buttons["app:YouTube"].firstMatch)
        app.buttons["app:YouTube"].firstMatch.tap()
        pause(1)
        XCTAssertTrue(app.buttons["app:YouTube"].firstMatch.isHittable)

        // The keyboard opens over the remote.
        app.buttons["keyboard"].tap()
        let keyboard = app.textFields["keyboard-field"]
        XCTAssertTrue(keyboard.waitForExistence(timeout: 8))
        keyboard.typeText("hello")
        pause(1)
        shot("keyboard")

        attachLog()
        let log = Set(tvLog())
        // Android's key codes of 5 and 7.
        for expected in ["launcher /volume/up", "tecla 12", "tecla 14", "launcher /open/com.google.android.youtube.tv"] {
            XCTAssertTrue(log.contains(expected), "Missing from the TV's log: \(expected)")
        }
    }

    /// Opens a tab and waits for something in it.
    private func open(_ tab: String, _ content: XCUIElement) {
        app.buttons[tab].tap()
        XCTAssertTrue(content.waitForExistence(timeout: 8), tab)
    }

    private func turn(_ upright: Bool) {
        XCUIDevice.shared.orientation = upright ? .portrait : .landscapeLeft
        let until = Date().addingTimeInterval(8)
        repeat { pause(0.5) } while (app.frame.height > app.frame.width) != upright && Date() < until
        XCTAssertEqual(app.frame.height > app.frame.width, upright, "The iPad doesn't turn")
        pause(1)
    }
}
