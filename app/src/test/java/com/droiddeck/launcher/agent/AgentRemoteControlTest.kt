package com.droiddeck.launcher.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentRemoteControlTest {
    @Test
    fun remoteControlsTerminalOutputBecomesPlainLines() {
        val raw = "\u001B[2K\u001B[1G·✔︎· Connected\r    Capacity: 1/32\r\u001B]8;;https://claude.ai/code\u0007link\u001B]8;;\u0007"
        assertEquals(listOf("Connected", "Capacity: 1/32", "link"), AgentRemoteControl.clean(raw))
    }

    @Test
    fun disconnectedIsNotReadAsConnected() {
        assertEquals(AgentRemoteControl.State.STARTING, AgentRemoteControl.read("Disconnected, retrying")?.first)
        assertEquals(AgentRemoteControl.State.CONNECTED, AgentRemoteControl.read("Connected")?.first)
        assertNull(AgentRemoteControl.read("Capacity: 1/32 · New sessions will be created in the current directory"))
    }

    @Test
    fun signInTrustAndTheOptInAreNotRetried() {
        assertTrue(AgentRemoteControl.fatal("Error: Workspace not trusted. Please run `claude` in /root/DroidDeck first"))
        assertTrue(AgentRemoteControl.fatal("Error: You must be logged in to use Remote Control."))
        assertTrue(AgentRemoteControl.fatal("Remote Control did not start: \"Enable Remote Control?\" got no answer."))
        assertFalse(AgentRemoteControl.fatal("Reconnecting…"))
        assertEquals(AgentRemoteControl.State.FAILED, AgentRemoteControl.read("Error: You must be logged in to use Remote Control.")?.first)
    }
}
