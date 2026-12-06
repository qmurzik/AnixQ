package ru.qmods.anixq.mobile.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class PairSenderWindowsTest {
    private val qr = "anixq://pair/0123456789abcdef?k=" + "A".repeat(43)

    @Test
    fun onlyConfirmedWindowsV2PairingIncludesYummy() {
        val windows = requireNotNull(PairSender.parse("$qr&device=windows&v=2"))
        val tv = requireNotNull(PairSender.parse(qr))
        val oldWindows = requireNotNull(PairSender.parse("$qr&device=windows&v=1"))
        assertTrue(windows.windows)
        assertFalse(tv.windows)
        assertFalse(oldWindows.windows)
        for ((target, allowed) in listOf(tv to true, oldWindows to true, windows to false)) {
            val payload = JSONObject()
            PairSender.addWindowsSession(payload, target, allowed, "session", "application")
            assertFalse(payload.has("yummy"))
        }
        val payload = JSONObject()
        PairSender.addWindowsSession(payload, windows, true, "session", null)
        assertFalse(payload.has("yummy"))
        PairSender.addWindowsSession(payload, windows, true, "session", "application")
        assertEquals("session", payload.getJSONObject("yummy").getString("token"))
        assertEquals("application", payload.getJSONObject("yummy").getString("application"))
    }
}
