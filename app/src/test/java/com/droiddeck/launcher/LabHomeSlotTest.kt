package com.droiddeck.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LabHomeSlotTest {
    private val stale = Regex(LabHomeSlot.STALE)

    @Test fun onlyTheLaunchersOwnHomeOnThePhoneIsStale() {
        assertTrue(stale.containsMatchIn(
            "    * Task{494e12c #2 type=home I=com.zte.mifavor.launcher/com.android.launcher3.uioverrides.QuickstepLauncher U=0 rootTaskId=1"))
        assertFalse(stale.containsMatchIn("    * Task{25b2f4 #8146 type=home A=10410:com.zte.mifavor.launcher nonResizable U=0 rootTaskId=8145"))
        assertFalse(stale.containsMatchIn("  * Task{7101506 #7860 type=recents I=com.zte.mifavor.launcher/com.android.quickstep.RecentsActivity U=0"))
        assertFalse(stale.containsMatchIn("  * Task{581dfa7 #8160 type=home U=0 visible=false"))
    }

    @Test fun theCommandLeavesTheShellItsSubstitution() {
        assertTrue(LabHomeSlot.command().startsWith("if [ \"\$(dumpsys activity activities | grep -cE 'type=home I=com\\.zte"))
    }
}
