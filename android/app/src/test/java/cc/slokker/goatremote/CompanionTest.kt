package cc.slokker.goatremote

import cc.slokker.goatremote.apple.AppleTvPairing
import cc.slokker.goatremote.apple.CompanionFlags
import cc.slokker.goatremote.data.WakeOnLan
import cc.slokker.goatremote.ui.ContinueItem
import cc.slokker.goatremote.ui.FamilyState
import cc.slokker.goatremote.ui.TvStatus
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** GoatLauncher as the TV's companion: its answers, the shared link and Wake-on-LAN. */
class CompanionTest {
    @Test
    fun magicPacket() {
        val p = WakeOnLan.packet("00:11:22:aa:BB:cc")
        assertEquals(102, p.size)
        assertTrue(p.take(6).all { it == 0xFF.toByte() })
        for (i in 0 until 16) assertEquals(listOf(0x00, 0x11, 0x22, 0xAA, 0xBB, 0xCC).map { it.toByte() }, p.slice(6 + i * 6 until 12 + i * 6))
    }

    @Test
    fun onlyRealAddresses() {
        assertTrue(WakeOnLan.isMac("00-11-22-33-44-55"))
        assertFalse(WakeOnLan.isMac("02:00:00:00:00:00"))
        assertFalse(WakeOnLan.isMac("00:00:00:00:00:00"))
        assertFalse(WakeOnLan.isMac("00:11:22:33:44"))
        assertFalse(WakeOnLan.isMac(null))
    }

    @Test
    fun broadcastTargets() {
        assertEquals(listOf("255.255.255.255", "192.168.1.255"), WakeOnLan.targets("192.168.1.40"))
        assertEquals(listOf("255.255.255.255"), WakeOnLan.targets("tv.local"))
    }

    /** An Apple TV that takes the connection and then says nothing, or hangs up: the phone doesn't wait for good. */
    @Test
    fun appleTvThatDoesntAnswer() {
        for (hangsUp in listOf(false, true)) ServerSocket(0).use { tv ->
            thread { runCatching { tv.accept().use { while (!hangsUp && it.getInputStream().read() >= 0) Unit } } }
            try {
                runBlocking { AppleTvPairing.pair("127.0.0.1", tv.localPort, "Phone", answerMs = 300) { error("There is no PIN to type") } }
                fail("It never answered")
            } catch (_: AppleTvPairing.NoAnswer) {
            }
        }
    }

    /** What Apple TVs announced with "Anyone on the Same Network" and with "Only People Sharing This Home" (pyatv). */
    @Test
    fun appleTvTakesNewDevices() {
        for (open in listOf("0x36782", "0x367A2", "0x3678A", "0x62792")) assertFalse(open, CompanionFlags.closed(open))
        for (closed in listOf("0x627B6", "0X627b6")) assertTrue(closed, CompanionFlags.closed(closed))
        for (unknown in listOf(null, "", "627B6", "0x", "0xZZ")) assertFalse("$unknown", CompanionFlags.closed(unknown))
    }

    @Test
    fun sharedLinks() {
        assertEquals("https://youtu.be/abc?t=3", ShareLinks.find("Watch this! https://youtu.be/abc?t=3"))
        assertEquals("https://example.com/a", ShareLinks.find("(https://example.com/a)."))
        assertNull(ShareLinks.find("no link here"))
        assertNull(ShareLinks.find("ftp://x.y/z"))
    }

    @Test
    fun parsesTheLaunchersAnswers() {
        val status = TvStatus.parse(JSONObject("""{"app":"com.netflix.ninja","label":"Netflix","previous":{"app":"cc.slokker.itv","label":"GoatTV"},"sleep_at":1700000000000,"pin":true}"""))
        assertEquals("Netflix", status.label)
        assertEquals("GoatTV", status.previousLabel)
        assertEquals(1700000000000, status.sleepAt)
        assertTrue(status.pin)
        val items = ContinueItem.parse(JSONObject("""{"items":[{"id":"7","title":"Show","subtitle":"S1 E2","progress":0.5,"image":true},{"id":"","title":"x"}]}"""))
        assertEquals(1, items.size)
        assertEquals(0.5f, items[0].progress)
        val family = FamilyState.parse(JSONObject("""{"pin":true,"used_min":80,"limit_min":120,"locked_now":false,"time_up":false}"""))
        assertEquals(120L, family.limitMin)
        assertEquals(80L, family.usedMin)
    }
}
