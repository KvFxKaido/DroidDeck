package com.droiddeck.launcher

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Surface
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "port")
class LauncherRotationTest {
    private val controller = Robolectric.buildActivity(Activity::class.java)
    private val activity = controller.get()
    private val main = shadowOf(Looper.getMainLooper())
    private var touching = false
    private lateinit var rotation: LauncherRotation
    private val follow = ActivityInfo.SCREEN_ORIENTATION_USER

    private fun advance(ms: Long) = main.idleFor(Duration.ofMillis(ms))

    private fun autoRotate(enabled: Boolean) {
        Settings.System.putInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (enabled) 1 else 0)
        main.idle()
    }

    @Before fun start() {
        controller.setup()
        activity.requestedOrientation = follow
        autoRotate(true)
        rotation = LauncherRotation(activity, Handler(Looper.getMainLooper())) { touching }
        rotation.update(true, follow)
    }

    @After fun stop() {
        rotation.update(false, follow)
        controller.pause().stop().destroy()
    }

    @Test fun missedTurnGetsOneTemporaryRequestOnEitherSide() {
        for ((angle, expected) in listOf(
            270 to ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            90 to ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
        )) {
            rotation.onOrientationChanged(angle)
            advance(500)
            assertEquals(follow, activity.requestedOrientation)
            rotation.onOrientationChanged(angle + 5)
            advance(300)
            assertEquals(expected, activity.requestedOrientation)
            advance(800)
            assertEquals(follow, activity.requestedOrientation)
            rotation.onOrientationChanged(angle - 3)
            advance(800)
            assertEquals(follow, activity.requestedOrientation)
        }
    }

    @Test fun normalTurnIsLeftAloneAndMissedReturnToPortraitIsHandled() {
        rotation.onOrientationChanged(270)
        shadowOf(activity.window.decorView.display).setRotation(Surface.ROTATION_90)
        advance(800)
        assertEquals(follow, activity.requestedOrientation)
        rotation.onOrientationChanged(355)
        advance(800)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)
    }

    @Test fun flatDiagonalAndUpsideDownCancelAPendingTurn() {
        for (angle in listOf(-1, 45, 180)) {
            rotation.onOrientationChanged(90)
            advance(500)
            rotation.onOrientationChanged(angle)
            advance(400)
            assertEquals(follow, activity.requestedOrientation)
        }
    }

    @Test fun pauseOrFixedLauncherSettingStopsCorrections() {
        rotation.onOrientationChanged(270)
        rotation.update(false, follow)
        advance(800)
        assertEquals(follow, activity.requestedOrientation)
        rotation.update(true, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        rotation.onOrientationChanged(90)
        advance(800)
        assertEquals(follow, activity.requestedOrientation)
    }

    @Test fun rotationLockCancelsPendingAndActiveRequests() {
        rotation.onOrientationChanged(270)
        autoRotate(false)
        advance(800)
        assertEquals(follow, activity.requestedOrientation)
        autoRotate(true)
        rotation.onOrientationChanged(270)
        advance(800)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, activity.requestedOrientation)
        autoRotate(false)
        assertEquals(follow, activity.requestedOrientation)
    }

    @Test fun waitForTouchReleaseBeforeRotating() {
        touching = true
        rotation.onOrientationChanged(270)
        advance(800)
        assertEquals(follow, activity.requestedOrientation)
        touching = false
        advance(400)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, activity.requestedOrientation)
    }
}
