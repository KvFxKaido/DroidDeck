package com.droiddeck.launcher

import com.droiddeck.launcher.TvFrontEnd.Covered
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvFrontEndTest {
    private var asked = 0

    private fun covered(
        leaving: Boolean = false, panelOnPhone: Boolean = true, panelFocused: Boolean = true,
        sessionCovers: Boolean = false, budget: Boolean = true,
    ) = TvFrontEnd.covered(leaving, panelOnPhone, panelFocused, sessionCovers) { asked++; budget }

    @Test fun aHomePressOnTheTvBringsTheFrontEndBack() {
        assertEquals(Covered.RECLAIM, covered())
    }

    @Test fun anAppOpenedOnTheTvLeavesThePhoneItsPanel() {
        assertEquals(Covered.KEEP_PANEL, covered(panelFocused = false))
        assertEquals(0, asked)
    }

    @Test fun aSessionJustStartedClosesThePanelWhoeverHasTheFocus() {
        assertEquals(Covered.CLOSE_PANEL, covered(sessionCovers = true))
        assertEquals(Covered.CLOSE_PANEL, covered(sessionCovers = true, panelFocused = false))
        assertEquals(0, asked)
    }

    @Test fun aFrontEndThatIsLeavingOrNotOnTheTvClosesThePanel() {
        assertEquals(Covered.CLOSE_PANEL, covered(leaving = true))
        assertEquals(Covered.CLOSE_PANEL, covered(panelOnPhone = false))
        assertEquals(Covered.CLOSE_PANEL, covered(panelOnPhone = false, panelFocused = false))
        assertEquals(0, asked)
    }

    @Test fun aSecondaryHomeThatKeepsComingBackIsLeftAlone() {
        assertEquals(Covered.CLOSE_PANEL, covered(budget = false))
        assertEquals(1, asked)
    }

    @Test fun theBudgetIsThreeReclaimsAWindow() {
        val budget = TvFrontEnd.ReclaimBudget()
        val start = 1_000_000L
        assertTrue(budget.take(start))
        assertTrue(budget.take(start + 1_000))
        assertTrue(budget.take(start + 2_000))
        assertFalse(budget.take(start + 3_000))
        assertFalse(budget.take(start + TvFrontEnd.ReclaimBudget.WINDOW_MS))
        assertTrue(budget.take(start + TvFrontEnd.ReclaimBudget.WINDOW_MS + 1))
    }

    @Test fun aSessionCoversTheFrontEndForFifteenSecondsAfterItsStart() {
        assertFalse(TvFrontEnd.sessionCovers(0, 5_000))
        assertTrue(TvFrontEnd.sessionCovers(10_000, 10_000))
        assertTrue(TvFrontEnd.sessionCovers(10_000, 10_000 + TvFrontEnd.SESSION_COVERS_MS - 1))
        assertFalse(TvFrontEnd.sessionCovers(10_000, 10_000 + TvFrontEnd.SESSION_COVERS_MS))
    }
}
