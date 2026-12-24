package com.droiddeck.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LabSmartCastCardTest {
    @Test fun countsTasksAndThePrompt() {
        assertEquals(1 to false, LabSmartCastCard.parse("1\n0\n"))
        assertEquals(2 to true, LabSmartCastCard.parse(" 2 \n1"))
    }

    @Test fun unreadableOutputIsNoAnswer() {
        assertNull(LabSmartCastCard.parse(""))
        assertNull(LabSmartCastCard.parse("error: closed"))
    }

    @Test fun theCheckNamesOnlySmartCast() {
        val command = LabSmartCastCard.checkCommand()
        assertEquals(true, command.contains("cn\\.nubia\\.touping"))
        assertEquals(true, command.contains("PrivateModeActivity"))
    }
}
