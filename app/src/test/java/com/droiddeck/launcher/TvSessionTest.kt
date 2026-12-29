package com.droiddeck.launcher

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class TvSessionTest {
    private val first = Any()
    private val second = Any()

    @After fun clear() {
        TvSession.release(first)
        TvSession.release(second)
    }

    private fun keeps(
        docked: Boolean = true, gameOnTv: Boolean = true, running: Boolean = true,
        ended: Boolean = false, closing: Boolean = false, leftForHome: Boolean = false,
    ) = TvSession.keepsPicture(docked, gameOnTv, running, ended, closing, leftForHome)

    @Test fun aPhoneAppOverADockedSessionLeavesThePictureOnTheTv() {
        assertTrue(keeps())
        assertFalse(keeps(docked = false))
        assertFalse(keeps(gameOnTv = false))
    }

    @Test fun aSessionThatIsOverOrClosingTakesItsPictureAlong() {
        assertFalse(keeps(running = false))
        assertFalse(keeps(ended = true))
        assertFalse(keeps(closing = true))
    }

    @Test fun homeTakesThePictureOffTheTv() {
        assertFalse(keeps(leftForHome = true))
    }

    @Test fun theOldInstanceOfARelaunchedSessionDoesNotGiveUpTheTv() {
        TvSession.hold(first) {}
        TvSession.hold(second) {}
        assertFalse(TvSession.release(first))
        assertTrue(TvSession.holds)
        assertTrue(TvSession.release(second))
        assertFalse(TvSession.holds)
    }

    @Test fun homeReachesOnlyTheSessionThatHasTheTv() {
        val asked = mutableListOf<String>()
        TvSession.hold(first) { asked += "first" }
        TvSession.hold(second) { asked += "second" }
        TvSession.homePressed()
        TvSession.release(second)
        TvSession.homePressed()
        assertEquals(listOf("second"), asked)
    }

    @Test fun aPadOnTheTvReachesTheSessionOnlyWhileItHasTheTv() {
        val event = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(TvSession.padEvent(event))
        val got = mutableListOf<android.view.InputEvent>()
        TvSession.hold(first, { got += it; true }) {}
        assertTrue(TvSession.padEvent(event))
        TvSession.release(first)
        assertFalse(TvSession.padEvent(event))
        assertEquals(1, got.size)
    }
}
