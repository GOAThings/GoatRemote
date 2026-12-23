package cc.slokker.goatremote

import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule

/**
 * O que os percursos têm em comum: a TV falsa (tools/AtvTool.java, a correr no computador: 10.0.2.2 visto do emulador),
 * o emparelhamento com ela pelo IP e um screenshot a cada passo.
 */
@OptIn(ExperimentalTestApi::class)
abstract class FakeTvTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private var step = 0
    private var alreadyLogged = 0

    /** A TV falsa continua ligada entre testes: o que ela já tinha escrito não conta para este. */
    @Before
    fun startLog() {
        alreadyLogged = fetch("log")?.takeIf { it.isNotEmpty() }?.lines()?.size ?: 0
    }

    /** O que a TV falsa recebeu desde que este teste começou, uma linha por coisa. */
    protected fun tvLog(): List<String> = (fetch("log") ?: "").lines().drop(alreadyLogged)

    /** Juntar a TV pelo IP e emparelhar com o código que ela mostra. */
    protected fun pair() {
        rule.waitUntilExactlyOneExists(hasTestTag("manual-ip"), 10_000)
        shot("start")
        rule.onNodeWithTag("manual-ip").performTextInput(HOST)
        rule.onNodeWithTag("pair-ip").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("code-field"), 20_000)
        shot("code")
        val code = waitFor("code")
        assertEquals("A TV falsa não mostrou código", 6, code.length)
        rule.onNodeWithTag("code-field").performTextInput(code)
        rule.waitUntilExactlyOneExists(hasTestTag("status"), 20_000)
        pause(1.0)
        shot("remote")
    }

    protected fun pause(seconds: Double) {
        rule.waitForIdle()
        Thread.sleep((seconds * 1000).toLong())
    }

    /** O ecrã inteiro (com as folhas e o diálogo, que são janelas à parte). */
    protected fun shot(name: String) {
        rule.waitForIdle()
        step++
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        File(shotsDir, "%02d-%s.png".format(step, name)).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected fun fetch(path: String): String? = runCatching {
        val c = URL("http://$HOST:7000/$path").openConnection() as HttpURLConnection
        c.connectTimeout = 3000
        c.readTimeout = 3000
        try {
            c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    private fun waitFor(path: String, timeoutMs: Long = 15_000): String {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            fetch(path)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            Thread.sleep(500)
        }
        return ""
    }

    companion object {
        /** O computador visto do emulador. */
        const val HOST = "10.0.2.2"

        val shotsDir: File by lazy {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
        }

        /** Começa sem TVs (como uma instalação nova). */
        @BeforeClass
        @JvmStatic
        fun reset() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            for (name in listOf("tvs", "options", "companion")) context.getSharedPreferences(name, 0).edit().clear().commit()
        }
    }
}
