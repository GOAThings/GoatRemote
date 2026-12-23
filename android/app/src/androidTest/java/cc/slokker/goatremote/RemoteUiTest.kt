package cc.slokker.goatremote

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Emparelha com a TV falsa (tools/AtvTool.java, a correr no computador: 10.0.2.2 visto do emulador) pelo IP e usa o
 * comando, com um screenshot a cada passo. No fim confere no registo da TV falsa (porta 7000) que as teclas, o texto
 * e a app chegaram, e que o canal mudou. O mesmo percurso do teste do iPhone.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RemoteUiTest : FakeTvTest() {
    @Test
    fun pairAndControl() {
        assumeFalse("A tablet has its own layout: TabletUiTest", Device.largeScreen(rule.activity))
        pair()

        // A superfície: tocar, deslizar nos quatro sentidos, manter.
        val pad = rule.onNodeWithTag("touchpad")
        pad.performClick()
        pause(0.4)
        pad.performTouchInput { swipeUp() }
        pad.performTouchInput { swipeDown() }
        pad.performTouchInput { swipeLeft() }
        pad.performTouchInput { swipeRight() }
        pad.performTouchInput { longClick(durationMillis = 1200) }
        pause(0.4)

        // Os botões.
        for (tag in listOf("key:playPause", "key:back", "key:home", "key:mute")) {
            rule.onNodeWithTag(tag).performClick()
            pause(0.35)
        }
        shot("volume")

        // Mais: volume e pesquisa (a TV pede o teclado sozinha).
        rule.onNodeWithTag("more").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("key:volumeUp"), 5_000)
        rule.onNodeWithTag("key:volumeUp").performClick()
        pause(0.5)
        shot("more")
        rule.onNodeWithTag("key:search").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("keyboard-field"), 8_000)
        pause(0.6)
        rule.onNodeWithTag("keyboard-field").performTextInput("hello")
        pause(0.5)
        shot("keyboard")
        rule.onNodeWithTag("send-text").performClick()
        pause(0.8)

        // As setas: em cima e à direita, e de volta à superfície de toque.
        rule.onNodeWithTag("layout:dpad").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("dpad"), 5_000)
        rule.onNodeWithTag("dpad").performTouchInput {
            click(Offset(width / 2f, 12f))
            click(Offset(width - 12f, height / 2f))
        }
        pause(0.4)
        shot("dpad")
        rule.onNodeWithTag("layout:touch").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("touchpad"), 5_000)

        // Number keys: hidden until switched on in More → Options, then a third layout.
        assertEquals(0, rule.onAllNodesWithTag("layout:numbers").fetchSemanticsNodes().size)
        rule.onNodeWithTag("more").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("key:volumeUp"), 5_000)
        rule.onNodeWithTag("tab:options").performClick()
        rule.onNodeWithTag("more-grid").performScrollToNode(hasTestTag("opt:numberKeys"))
        rule.onNodeWithTag("opt:numberKeys").performClick()
        pause(0.4)
        shot("number-keys-option")
        androidx.test.espresso.Espresso.pressBack()
        rule.waitUntilExactlyOneExists(hasTestTag("layout:numbers"), 5_000)
        rule.onNodeWithTag("layout:numbers").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("numbers"), 5_000)
        pause(0.4)
        shot("numbers")
        rule.onNodeWithTag("layout:touch").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("touchpad"), 5_000)

        // A lista vem do "GoatLauncher" da TV falsa (porta 6470): também tem apps que o comando nunca viu abertas.
        rule.onNodeWithTag("apps").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("app:YouTube"), 8_000)
        rule.waitUntilAtLeastOneExists(hasTestTag("app:Kodi"), 5_000)
        // Os banners (dentro do botão de cada app, por isso na árvore não fundida).
        rule.waitUntil(8_000) { rule.onAllNodesWithTag("image", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        pause(0.5)
        shot("apps")
        rule.onAllNodesWithTag("app:YouTube")[0].performClick()
        pause(1.5)
        shot("after-app")

        // Os canais vêm do "GoatTV" da TV falsa (porta 6471). O primeiro /play dá 409: abre-se o GoatTV pelo launcher e
        // tenta-se outra vez. A chave do canal ("news 24/hd") vai codificada no caminho.
        rule.waitUntilExactlyOneExists(hasTestTag("channels"), 10_000)
        rule.onNodeWithTag("channels").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("channel:RTP 1"), 8_000)
        rule.waitUntil(8_000) { rule.onAllNodesWithTag("logo", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        pause(0.5)
        shot("channels")
        // Search and groups sit above the list (they do not scroll with it).
        rule.onNodeWithTag("group:News").performClick()
        rule.onNodeWithTag("channels-list").performScrollToNode(hasTestTag("channel:News 24"))
        rule.onAllNodesWithTag("channel:News 24")[0].performClick()
        // Espera pela segunda tentativa (a seguir a abrir o GoatTV); a folha fica aberta, com o canal novo como atual.
        rule.waitUntil(15_000) { "goattv /play/news 24/hd" in tvLog() }
        rule.onNodeWithTag("channels-list").assertExists()
        pause(0.5)
        shot("channel-played")

        // O que a TV falsa recebeu.
        val lines = tvLog()
        val log = lines.joinToString("\n")
        File(shotsDir, "fake-tv-log.txt").writeText(log)
        val expected = listOf(
            "emparelhado", "tecla DPAD_CENTER", "tecla DPAD_UP", "tecla DPAD_DOWN", "tecla DPAD_LEFT", "tecla DPAD_RIGHT",
            "tecla DPAD_CENTER (início)", "tecla DPAD_CENTER (fim)", "tecla MEDIA_PLAY_PAUSE", "tecla BACK", "tecla HOME",
            "launcher /volume/mute", "launcher /volume/up", "tecla SEARCH", "texto hello", "tecla ENTER",
            "launcher /open/com.google.android.youtube.tv", "launcher /apps", "launcher /icon/cc.slokker.itv",
        )
        val missing = expected.filterNot { log.contains(it) }
        assertTrue("Falta no registo da TV: $missing", missing.isEmpty())
        // Linhas inteiras: o primeiro /play deu 409, o launcher abriu o GoatTV e o segundo mudou de canal.
        val channelsMissing = listOf("goattv /channels", "goattv /logo/rtp1", "goattv /play/news 24/hd 409",
            "launcher /open/cc.slokker.itv", "goattv /play/news 24/hd").filterNot { it in lines }
        assertTrue("Falta no registo da TV: $channelsMissing", channelsMissing.isEmpty())
        assertTrue("O GoatTV não se abriu antes de tentar outra vez",
            lines.indexOf("goattv /play/news 24/hd 409") < lines.indexOf("launcher /open/cc.slokker.itv") &&
                lines.indexOf("launcher /open/cc.slokker.itv") < lines.lastIndexOf("goattv /play/news 24/hd"))
    }
}
