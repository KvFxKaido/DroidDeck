package com.droiddeck.launcher.session

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class SessionRunningWatchTest {
    private val seen = mutableListOf<Boolean>()
    private val listener: () -> Unit = { seen += SessionState.running }

    @Before fun idle() { SessionState.running = false }

    @After fun clear() {
        SessionState.unwatchRunning(listener)
        SessionState.running = false
    }

    @Test fun aWatcherHearsTheSessionStartAndEndOnceEach() {
        SessionState.watchRunning(listener)
        SessionState.running = true
        SessionState.running = true
        SessionState.running = false
        assertEquals(listOf(true, false), seen)
    }

    @Test fun aRemovedWatcherHearsNothing() {
        SessionState.watchRunning(listener)
        SessionState.unwatchRunning(listener)
        SessionState.running = true
        assertEquals(emptyList<Boolean>(), seen)
    }
}
