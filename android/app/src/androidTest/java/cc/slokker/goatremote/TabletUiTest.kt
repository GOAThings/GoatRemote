package cc.slokker.goatremote

import android.app.UiAutomation
import android.content.res.Configuration
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The remote on a tablet (skipped on a phone): the pad with the tabs beside it, on its side and upright, with a
 * screenshot of each tab. At the end the pretend TV's log must have what each tab sent.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TabletUiTest : FakeTvTest() {
    private val device get() = InstrumentationRegistry.getInstrumentation().uiAutomation

    @After
    fun turnBack() {
        device.setRotation(UiAutomation.ROTATION_UNFREEZE)
    }

    @Test
    fun everyTabBothWaysUp() {
        assumeTrue("A phone has its own layout: RemoteUiTest", Device.largeScreen(rule.activity))
        turn(upright = false)
        pair()
        rule.onNodeWithTag("layout:dpad").performClick()

        for (upright in listOf(false, true)) {
            turn(upright)
            val way = if (upright) "upright" else "side"
            // What is always there, whatever the tab. The keyboard and the channels are on the Keys tab when upright.
            for (tag in listOf("key:mute", "key:power", "dpad", "key:rewind", "key:fastForward", "key:playPause", "key:back", "key:home")) {
                rule.onNodeWithTag(tag).assertIsDisplayed()
            }

            // The clock and the battery keep the colour that shows on this theme.
            val night = rule.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val darkIcons = rule.runOnUiThread {
                val window = rule.activity.window
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars
            }
            assertEquals(!night, darkIcons)

            // The volume stays in sight and follows the TV.
            open("tab:keys", "key:volumeUp")
            rule.onNodeWithTag("keyboard").assertIsDisplayed()
            rule.onNodeWithTag("key:volumeUp").performClick()
            rule.waitUntil(5_000) {
                val now = Regex("volume=(\\d+)").find(fetch("state") ?: "")?.groupValues?.get(1)
                now != null && rule.onAllNodes(hasText(now) and hasAnyAncestor(hasTestTag("volume-bar"))).fetchSemanticsNodes().size == 1
            }
            shot("$way-keys")

            open("tab:apps", "app:Kodi")
            rule.waitUntil(8_000) { rule.onAllNodesWithTag("image", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            pause(0.5)
            shot("$way-apps")

            open("tab:numbers", "num:5")
            rule.onNodeWithTag(if (upright) "num:7" else "num:5").performClick()
            pause(0.4)
            shot("$way-numbers")

            // The numbers have their tab, so the option for them is a phone's.
            open("tab:settings", "opt:theme")
            assertEquals(0, rule.onAllNodesWithTag("opt:numberKeys").fetchSemanticsNodes().size)
            shot("$way-settings")

            // The arrows go to the right and back. Upright there are no sides to switch.
            assertEquals(if (upright) 0 else 1, rule.onAllNodesWithTag("opt:switchSides").fetchSemanticsNodes().size)
            if (!upright) {
                assertTrue(middle("dpad") < middle("key:back"))
                rule.onNodeWithTag("opt:switchSides").performClick()
                pause(1.0)
                assertTrue(middle("dpad") > middle("key:back"))
                shot("side-switched")
                rule.onNodeWithTag("opt:switchSides").performClick()
                pause(1.0)
                assertTrue(middle("dpad") < middle("key:back"))
            }
        }

        // Turning keeps the tab, and an app opened from its tab leaves it open.
        turn(upright = false)
        rule.onNodeWithTag("opt:theme").assertExists()
        open("tab:apps", "app:YouTube")
        rule.onAllNodesWithTag("app:YouTube")[0].performClick()
        pause(1.0)
        rule.onNodeWithTag("apps-grid").assertIsDisplayed()

        // The keyboard of the sheet doesn't squeeze the remote behind it.
        val pad = rule.onNodeWithTag("dpad").fetchSemanticsNode().size
        rule.onNodeWithTag("keyboard").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("keyboard-field"), 8_000)
        rule.onNodeWithTag("keyboard-field").performTextInput("hello")
        pause(1.0)
        shot("keyboard")
        assertEquals(pad, rule.onNodeWithTag("dpad").fetchSemanticsNode().size)
        androidx.test.espresso.Espresso.pressBack()

        // KEYCODE_5 and KEYCODE_7.
        val missing = listOf("launcher /volume/up", "tecla 12", "tecla 14", "launcher /open/com.google.android.youtube.tv") - tvLog().toSet()
        assertTrue("Missing from the TV's log: $missing", missing.isEmpty())
    }

    private fun middle(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.center.x

    /** Opens a tab and waits for something in it. */
    private fun open(tab: String, content: String) {
        rule.onNodeWithTag(tab).performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag(content), 8_000)
    }

    /** Turns the tablet until its screen is taller than wide, or the other way round. */
    private fun turn(upright: Boolean) {
        for (rotation in listOf(UiAutomation.ROTATION_FREEZE_0, UiAutomation.ROTATION_FREEZE_90)) {
            device.setRotation(rotation)
            pause(2.0)
            val window = rule.activity.resources.configuration
            if ((window.screenHeightDp > window.screenWidthDp) == upright) return
        }
        throw AssertionError("The tablet doesn't turn")
    }
}
