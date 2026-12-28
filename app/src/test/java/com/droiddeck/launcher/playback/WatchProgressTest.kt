package com.droiddeck.launcher.playback

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WatchProgressTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val length = 1_400_000L

    @Test
    fun anEpisodeOpenedForAMomentKeepsItsSpot() {
        WatchProgress.save(context, "one", length, length)
        WatchProgress.save(context, "one", 1_539, length)
        assertTrue(WatchProgress.of(context, "one")!!.finished)
        WatchProgress.save(context, "two", 1_539, length)
        assertNull(WatchProgress.of(context, "two"))
        WatchProgress.save(context, "two", 670_103, length)
        assertEquals(670_103L, WatchProgress.of(context, "two")!!.resumeMs)
    }

    @Test
    fun aMomentStoredByAnEarlierBuildIsPassedOver() {
        context.getSharedPreferences("watch_progress", Context.MODE_PRIVATE).edit().putString("one", "1539,1420533,1798427235251").commit()
        assertNull(WatchProgress.of(context, "one"))
    }
}
