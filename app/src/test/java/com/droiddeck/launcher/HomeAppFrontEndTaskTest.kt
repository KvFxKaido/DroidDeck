package com.droiddeck.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAppFrontEndTaskTest {
    private val frontEnd = "com.droiddeck.launcher.FrontEndActivity"

    @Test
    fun theLauncherIconTaskIsTheFrontEndsOwn() {
        assertTrue(isFrontEndTask("com.droiddeck.launcher.MainActivity", frontEnd))
        assertTrue(isFrontEndTask(frontEnd, frontEnd))
    }

    @Test
    fun aTaskWithSomethingElseOnTopIsNot() {
        assertFalse(isFrontEndTask("com.droiddeck.launcher.MainActivity", "com.droiddeck.launcher.SessionActivity"))
        assertFalse(isFrontEndTask(frontEnd, null))
        assertFalse(isFrontEndTask("com.droiddeck.launcher.SessionActivity", frontEnd))
    }
}
