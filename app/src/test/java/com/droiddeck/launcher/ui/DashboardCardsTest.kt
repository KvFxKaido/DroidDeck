package com.droiddeck.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardCardsTest {
    @Test fun aTitleBreaksAtItsFirstDashOrColon() {
        assertEquals("BlazBlue" to "Calamity Trigger", splitTitle("BlazBlue - Calamity Trigger"))
        assertEquals("Alien" to "Isolation", splitTitle("Alien: Isolation"))
        assertEquals("Burnout 3" to "Takedown", splitTitle("Burnout 3 \u2013 Takedown"))
        assertEquals("Ace Combat X" to "Skies of Deception - Demo", splitTitle("Ace Combat\u2122 X: Skies of Deception - Demo"))
    }

    @Test fun aTitleWithoutABreakStaysWhole() {
        for (title in listOf("Aero GPX", "NieR:Automata", "Spider-Man 2", "- Untitled", "Half-Life:")) {
            assertEquals(title to null, splitTitle(title))
        }
    }
}
