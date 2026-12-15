package com.droiddeck.launcher

import android.os.Handler
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class TvFollowTest {
    private val followed = mutableListOf<Int>()
    private val settled = TvOutput.SettledDisplay(Handler(Looper.getMainLooper()), 800L) { followed += it }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun aFlappingLinkIsFollowedOnceUnderItsLastId() {
        settled.added(8)
        pass(500)
        settled.added(9)
        pass(500)
        settled.added(10)
        pass(799)
        assertEquals(emptyList<Int>(), followed)
        pass(1)
        assertEquals(listOf(10), followed)
    }

    @Test fun aLaterReconnectIsFollowedAgain() {
        settled.added(8)
        pass(800)
        settled.added(9)
        pass(800)
        assertEquals(listOf(8, 9), followed)
    }
}
