package com.droiddeck.launcher.core

import android.content.Context
import com.droiddeck.launcher.ui.CompanionQuit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class RedmagicOwnModeTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val pkg get() = app.packageName
    private var list = ""
    private var diablo = ""
    private var writes = 0

    @Before fun phone() {
        list = "com.a.game+300,$pkg+300,"
        RedmagicPerformance.ownWrites.clear()
        RedmagicPerformance.phone = { _, command ->
            Regex("settings put global NubiaperformanceMode '(.*)'").matchEntire(command)?.let { list = it.groupValues[1]; writes++; "" }
                ?: "$list\n---droiddeck---\n$diablo\n"
        }
    }

    @After fun back() {
        RedmagicPerformance.phone = WirelessAdbFix::shell
        CompanionQuit.clear()
    }

    private fun own(mode: Int) = app.getSharedPreferences("redmagic_performance", Context.MODE_PRIVATE).edit().putInt("own", mode).commit()
    private fun mode() = RedmagicPerformance.entry(list, pkg)

    @Test fun anOverlayChangeIsUndoneAndOtherAppsKeepTheirs() {
        own(RedmagicPerformance.BALANCE)
        RedmagicPerformance.holdNow(app)
        assertEquals("com.a.game+300,$pkg+200,", list)
        RedmagicPerformance.holdNow(app)
        assertEquals(1, writes)
    }

    @Test fun leavingItToRedmagicWritesNothing() {
        RedmagicPerformance.holdNow(app)
        assertEquals("300", mode())
        assertEquals(0, writes)
    }

    @Test fun aModeLentToTheAppOnTheTvStaysUntilItIsPutBack() {
        own(RedmagicPerformance.BALANCE)
        val lent = app.getSharedPreferences("redmagic-app-modes", Context.MODE_PRIVATE)
        lent.edit().putString(pkg, "100").commit()
        RedmagicPerformance.holdNow(app)
        assertEquals("300", mode())
        lent.edit().clear().commit()
        RedmagicPerformance.holdNow(app)
        assertEquals("200", mode())
    }

    @Test fun aSessionsModeStaysWhileItIsStillToBePutBack() {
        own(RedmagicPerformance.BALANCE)
        app.getSharedPreferences("redmagic-performance-state", Context.MODE_PRIVATE).edit().putBoolean("applied", true).commit()
        RedmagicPerformance.holdNow(app)
        assertEquals("300", mode())
    }

    @Test fun diabloIsLeftAlone() {
        own(RedmagicPerformance.BALANCE)
        diablo = "$pkg,"
        RedmagicPerformance.holdNow(app)
        assertEquals(0, writes)
    }

    @Test fun somethingThatKeepsChangingTheModeIsNotFoughtForever() {
        own(RedmagicPerformance.BALANCE)
        repeat(6) {
            list = "$pkg+300"
            RedmagicPerformance.holdNow(app)
        }
        assertEquals(3, writes)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        RedmagicPerformance.holdNow(app)
        assertEquals("200", mode())
    }

    @Test fun afterAGameTheEntryGoesToTheOwnModeNotToWhatTheGameFound() {
        assertEquals("300", RedmagicPerformance.backTo(app, "300"))
        own(RedmagicPerformance.ECO)
        assertEquals("100", RedmagicPerformance.backTo(app, "300"))
    }

    @Test fun anAppAddedToGameSpaceGetsBalanceOnce() {
        assertTrue(RedmagicPerformance.addNow(app, "io.new.recomp"))
        assertEquals("com.a.game+300,$pkg+300,io.new.recomp+200,", list)
        assertTrue(RedmagicPerformance.addNow(app, "io.new.recomp"))
        assertEquals(1, writes)
        assertNull(RedmagicPerformance.withNewEntry(list, "com.a.game", RedmagicPerformance.RISE))
        assertEquals("com.a.game+300,b.c+200", RedmagicPerformance.withNewEntry("com.a.game+300", "b.c", RedmagicPerformance.BALANCE))
    }
}
