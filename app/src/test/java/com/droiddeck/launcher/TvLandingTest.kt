package com.droiddeck.launcher

import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class TvLandingTest {
    private val onPhone = """
        |Display #4 (activities from top to bottom):
        |  * Task{2e71647 #8316 type=standard A=10454:com.droiddeck.launcher U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
        |    * Hist  #0: ActivityRecord{25894344 u0 com.droiddeck.launcher/.FrontEndActivity t8316}
        |Display #0 (activities from top to bottom):
        |  * Task{b79fb5d #8326 type=standard A=10554:app.video U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
        |    * Hist  #0: ActivityRecord{220253191 u0 app.video/.BrowseActivity t8326}
        |  * Task{8a97f62 #8335 type=standard A=10454:com.droiddeck.launcher.dualscreen U=0 visible=false visibleRequested=false mode=fullscreen translucent=true sz=1}
        |    * Hist  #0: ActivityRecord{213458519 u0 com.droiddeck.launcher/.ui.DualScreenActivity t8335}
    """.trimMargin()

    @Test fun anAppInFrontOnThePhoneIsFound() {
        assertEquals("8326", run(onPhone))
    }

    @Test fun anAppOnTheTvStaysThere() {
        assertEquals("", run(onPhone.replace("Display #4", "Display #x").replace("Display #0", "Display #4").replace("Display #x", "Display #0")))
    }

    @Test fun aTaskBehindAnotherOnThePhoneIsLeftAlone() {
        assertEquals("", run(onPhone.replace("app.video U=0 visible=true", "app.video U=0 visible=false")))
    }

    @Test fun aFloatingVideoOnThePhoneIsLeftAlone() {
        assertEquals("", run(onPhone.replace("visibleRequested=true mode=fullscreen", "visibleRequested=true mode=pinned")))
    }

    @Test fun anotherAppWhoseNameStartsTheSameIsLeftAlone() {
        assertEquals("", run(onPhone.replace("app.video/", "app.video.kids/")))
    }

    @Test fun anAppSplitIntoPanesIsFound() {
        assertEquals("8326", run(onPhone.replace("    * Hist  #0: ActivityRecord{220253191", "    * TaskFragment{1a2b3c mode=multi-window}\n      * Hist  #0: ActivityRecord{220253191")))
    }

    @Test fun aSplitScreenOnThePhoneIsLeftAlone() {
        val child = "    * Task{1a2b3c #8327 type=standard A=10554:app.video U=0 visible=true visibleRequested=true mode=multi-window translucent=false sz=1}"
        assertEquals("", run(onPhone.replace("    * Hist  #0: ActivityRecord{220253191", "$child\n      * Hist  #0: ActivityRecord{220253191")))
    }

    private fun run(dump: String): String {
        val script = "dumpsys() { cat <<'DUMP'\n$dump\nDUMP\n}\n" + TvLanding.findCommand("app.video", checks = 1)
        val process = ProcessBuilder("sh", "-c", script).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor(10, TimeUnit.SECONDS)
        return output.trim()
    }
}
