package com.droiddeck.launcher.ui

import android.os.Looper
import android.provider.Settings
import com.droiddeck.launcher.agent.AgentHost
import com.droiddeck.launcher.core.WirelessAdbFix
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class RedSwitchTest {
    private val app = RuntimeEnvironment.getApplication()
    private val commands = mutableListOf<String>()
    private var action = "null"

    @Before fun phone() {
        ShadowSettings.setCanDrawOverlays(true)
        AgentPet.set(app, false)
        slide(false)
        RedSwitch.shell = { _, command ->
            commands += command
            if (" get " in command) "$action\n" else ""
        }
    }

    @After fun clear() {
        if (RedSwitch.on) switchTo(false)
        AgentPet.set(app, false)
        AgentHost.prefs(app).edit().clear().commit()
        RedSwitch.shell = WirelessAdbFix::shell
    }

    private fun slide(up: Boolean) {
        Settings.Global.putString(app.contentResolver, RedSwitch.POSITION, if (up) "1" else "0")
        RedSwitch.follow(app)
    }

    private fun switchTo(on: Boolean) {
        RedSwitch.set(app, on)
        val end = System.currentTimeMillis() + 5_000
        while (RedSwitch.on != on && System.currentTimeMillis() < end) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(on, RedSwitch.on)
    }

    @Test fun thePetFollowsTheSwitchOnlyWhileItIsTaken() {
        slide(true)
        assertFalse(AgentPet.enabled)
        slide(false)
        switchTo(true)
        slide(true)
        assertTrue(AgentPet.enabled)
        slide(false)
        assertFalse(AgentPet.enabled)
        switchTo(false)
        slide(true)
        assertFalse(AgentPet.enabled)
    }

    @Test fun aPetClosedByHandStaysClosedUntilTheSwitchMoves() {
        switchTo(true)
        slide(true)
        AgentPet.set(app, false)
        RedSwitch.follow(app)
        assertFalse(AgentPet.enabled)
        slide(false)
        slide(true)
        assertTrue(AgentPet.enabled)
    }

    @Test fun theSwitchGoesBackWithTheActionItHad() {
        RedSwitch.claim(app, true)
        RedSwitch.claim(app, false)
        assertEquals("settings delete system ${RedSwitch.ACTION}", commands.last())
        action = "4"
        RedSwitch.claim(app, true)
        action = "0"
        RedSwitch.claim(app, true)
        assertEquals("settings put system ${RedSwitch.ACTION} 0", commands.last())
        RedSwitch.claim(app, false)
        assertEquals("settings put system ${RedSwitch.ACTION} 4", commands.last())
    }

    @Test fun aRefusedChangeLeavesTheSwitchWithRedMagic() {
        RedSwitch.shell = { _, _ -> error("not paired") }
        RedSwitch.set(app, true)
        Thread.sleep(300)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(RedSwitch.on)
    }
}
