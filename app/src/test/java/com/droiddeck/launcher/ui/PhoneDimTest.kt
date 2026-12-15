package com.droiddeck.launcher.ui

import android.app.Activity
import android.os.Looper
import android.view.KeyEvent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class PhoneDimTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val dim = PhoneDim(activity)

    @After fun clear() = dim.stop()

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
    private fun key(action: Int, code: Int = KeyEvent.KEYCODE_DPAD_DOWN) = dim.onMenuKey(KeyEvent(action, code))

    @Test fun theScreenGoesDarkAfterTheDelay() {
        dim.start()
        pass(29)
        assertFalse(dim.dimmed)
        pass(1)
        assertTrue(dim.dimmed)
    }

    @Test fun aDelayChosenOnAnotherScreenAppliesAtTheNextStart() {
        val companion = PhoneDim(activity)
        companion.cycle()
        assertEquals(60, companion.seconds)
        dim.start()
        assertEquals(60, dim.seconds)
        pass(30)
        assertFalse(dim.dimmed)
        pass(30)
        assertTrue(dim.dimmed)
    }

    @Test fun keysInAMenuKeepTheScreenLit() {
        dim.start()
        pass(20)
        assertFalse(key(KeyEvent.ACTION_DOWN))
        assertFalse(key(KeyEvent.ACTION_UP))
        pass(20)
        assertFalse(dim.dimmed)
    }

    @Test fun theKeyThatWakesTheScreenIsSwallowedWithItsRelease() {
        dim.start()
        pass(30)
        assertTrue(key(KeyEvent.ACTION_DOWN))
        assertFalse(dim.dimmed)
        assertTrue(key(KeyEvent.ACTION_UP))
        assertFalse(key(KeyEvent.ACTION_DOWN))
        assertFalse(key(KeyEvent.ACTION_UP))
    }

    @Test fun anOpenDialogKeepsTheScreenLitUntilItCloses() {
        dim.start()
        PhoneDim.keepLit()
        pass(95)
        assertFalse(dim.dimmed)
        PhoneDim.letDim()
        pass(29)
        assertFalse(dim.dimmed)
        pass(1)
        assertTrue(dim.dimmed)
    }

    @Test fun aWindowThatOpensOverADarkScreenLightsIt() {
        dim.start()
        pass(30)
        assertTrue(dim.dimmed)
        PhoneDim.keepLit()
        assertFalse(dim.dimmed)
        PhoneDim.letDim()
    }

    @Test fun aStoppedScreenIsNotStartedByAWindowOpeningOrClosing() {
        dim.start()
        dim.stop()
        PhoneDim.keepLit()
        PhoneDim.letDim()
        pass(200)
        assertFalse(dim.dimmed)
    }

    @Test fun aScreenThatIsNotDimmingIgnoresMenuKeys() {
        assertFalse(dim.wake())
        assertFalse(key(KeyEvent.ACTION_DOWN))
        assertFalse(key(KeyEvent.ACTION_UP))
    }
}
