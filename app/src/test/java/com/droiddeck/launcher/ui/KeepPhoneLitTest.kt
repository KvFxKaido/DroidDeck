package com.droiddeck.launcher.ui

import android.app.Activity
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class KeepPhoneLitTest {
    @get:Rule val compose = createRobolectricComposeRule()
    private val dim = PhoneDim(Robolectric.buildActivity(Activity::class.java).setup().get())

    @After fun clear() = dim.stop()

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    @Test fun aChatOpenedOverADarkPhoneLightsItUntilTheChatCloses() {
        val open = mutableStateOf(false)
        compose.setContent { if (open.value) KeepPhoneLit() }
        dim.start()
        pass(30)
        assertTrue(dim.dimmed)
        open.value = true
        compose.waitForIdle()
        assertFalse(dim.dimmed)
        pass(95)
        assertFalse(dim.dimmed)
        open.value = false
        compose.waitForIdle()
        pass(31)
        assertTrue(dim.dimmed)
    }
}
