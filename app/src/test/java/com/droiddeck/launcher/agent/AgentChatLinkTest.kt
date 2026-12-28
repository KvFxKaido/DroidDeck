package com.droiddeck.launcher.agent

import android.os.Looper
import com.droiddeck.launcher.agent.AgentHost.Entry
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AgentChatLinkTest {
    private class Cli : Process() {
        @Volatile var alive = true
        val lines = LinkedBlockingQueue<JSONObject>()
        private val pending = StringBuilder()
        private val stdin = object : OutputStream() {
            override fun write(b: Int) {
                if (b.toChar() == '\n') { lines += JSONObject(pending.toString()); pending.clear() } else pending.append(b.toChar())
            }
        }
        override fun getOutputStream() = stdin
        override fun getInputStream(): InputStream = "".byteInputStream()
        override fun getErrorStream(): InputStream = "".byteInputStream()
        override fun waitFor() = 0
        override fun exitValue(): Int = if (alive) throw IllegalThreadStateException() else 137
        override fun isAlive() = alive
        override fun destroy() { alive = false }
        fun request(): JSONObject? = lines.poll(5, TimeUnit.SECONDS)?.optJSONObject("request")
    }

    private val app = RuntimeEnvironment.getApplication()
    private val main = shadowOf(Looper.getMainLooper())
    private val cli = Cli()
    private lateinit var turn: AgentHost.Turn

    @Before fun start() {
        java.io.File(app.filesDir, "agent/chats").mkdirs()
        turn = AgentHost.Turn(cli, 0, ClaudeCode.protocol(), cli.outputStream)
        AgentHost.adopt(app, "link-test", turn)
    }

    @After fun end() {
        AgentChatLink.set(app, false)
        AgentHost.forget(app)
        answerServiceStarts()
    }

    /** Android answers every service start; an unanswered one would keep the service from stopping in later tests. */
    private fun answerServiceStarts() {
        val service = Robolectric.buildService(AgentHostService::class.java).create().get()
        while (true) service.onStartCommand(shadowOf(app).nextStartedService ?: return, 0, 1)
    }

    private fun says(line: String) {
        AgentChatLink.read(turn, line)
        main.idle()
    }

    private val linked = """{"type":"control_response","response":{"subtype":"success","request_id":"dd-link","response":{"session_url":"https://claude.ai/code/session_1","bridge_session_id":"cse_1"}}}"""

    private fun replay(text: String, extra: String = ""","origin":{"kind":"human"}""") =
        """{"type":"user","message":{"role":"user","content":[{"type":"text","text":"$text"}]},"session_id":"s","isReplay":true$extra}"""

    @Test fun turningItOnLinksTheRunningProcess() {
        AgentChatLink.set(app, true)
        val request = cli.request()!!
        assertEquals("remote_control", request.getString("subtype"))
        assertTrue(request.getBoolean("enabled"))
        assertFalse(request.has("reattach_session_id"))
        assertEquals(AgentChatLink.State.CONNECTING, AgentChatLink.state)
        says(linked)
        assertEquals(AgentChatLink.State.CONNECTED, AgentChatLink.state)
    }

    @Test fun theChatKeepsItsLinkOnANewProcess() {
        AgentChatLink.set(app, true)
        cli.request()
        says(linked)
        val next = Cli()
        turn = AgentHost.Turn(next, 0, ClaudeCode.protocol(), next.outputStream)
        AgentHost.adopt(app, "link-test", turn)
        AgentChatLink.processChanged()
        assertEquals("cse_1", next.request()!!.getString("reattach_session_id"))
    }

    @Test fun aRefusedLinkIsForgottenAndTriedAgain() {
        AgentChatLink.set(app, true)
        cli.request()
        says(linked)
        AgentChatLink.set(app, false)
        assertFalse(cli.request()!!.getBoolean("enabled"))
        AgentChatLink.set(app, true)
        assertEquals("cse_1", cli.request()!!.getString("reattach_session_id"))
        says("""{"type":"control_response","response":{"subtype":"error","request_id":"dd-link","error":"no such session"}}""")
        assertEquals(AgentChatLink.State.RETRYING, AgentChatLink.state)
        assertEquals("no such session", AgentChatLink.detail)
        main.idleFor(31, TimeUnit.SECONDS)
        assertFalse(cli.request()!!.has("reattach_session_id"))
    }

    @Test fun aProcessThatNeverAnswersIsReported() {
        AgentChatLink.set(app, true)
        main.idleFor(31, TimeUnit.SECONDS)
        assertEquals(AgentChatLink.State.RETRYING, AgentChatLink.state)
    }

    @Test fun theProcessStaysOpenOnlyWhileLinked() {
        AgentChatLink.set(app, true)
        says(linked)
        AgentHost.handle(app, turn, AgentChatLink.asked(replay("from the couch"))!!)
        AgentHost.handle(app, turn, ClaudeCode.parse("""{"type":"result","subtype":"success","session_id":"s"}""")!!)
        main.idleFor(21, TimeUnit.MINUTES)
        assertTrue(cli.alive)
        AgentChatLink.set(app, false)
        main.idleFor(21, TimeUnit.MINUTES)
        assertFalse(cli.alive)
    }

    @Test fun aMessageFromTheClaudeAppIsATurnInTheChat() {
        AgentHost.handle(app, turn, AgentChatLink.asked(replay("from the couch"))!!)
        assertEquals(AgentHost.State.WORKING, AgentHost.state)
        assertEquals("from the couch", (AgentHost.entries.last() as Entry.Asked).text)
        AgentHost.handle(app, turn, ClaudeCode.parse("""{"type":"result","subtype":"success","session_id":"s"}""")!!)
        assertEquals(AgentHost.State.IDLE, AgentHost.state)
    }

    @Test fun theEchoOfAMessageSentHereIsNotShownTwice() {
        assertNull(AgentChatLink.asked(replay("typed here", "")))
        assertNull(AgentChatLink.asked(replay("a task ended", ""","origin":{"kind":"task-notification"}""")))
    }

    @Test fun anApprovalGivenInTheClaudeAppIsNoLongerAskedHere() {
        AgentHost.handle(app, turn, AgentChatLink.asked(replay("write a file"))!!)
        AgentHost.handle(app, turn, ClaudeCode.parse(
            """{"type":"control_request","request_id":"r1","request":{"subtype":"can_use_tool","tool_name":"Write","input":{"file_path":"/tmp/hi.txt"}}}""")!!)
        assertEquals(1, AgentHost.approvals.size)
        AgentHost.handle(app, turn, ClaudeCode.parse("""{"type":"control_cancel_request","request_id":"r1"}""")!!)
        assertTrue(AgentHost.approvals.isEmpty())
        assertEquals(AgentHost.State.WORKING, AgentHost.state)
    }

    @Test fun otherOutputSaysNothingAboutTheLink() {
        assertNull(AgentChatLink.parse("""{"type":"assistant","message":{"content":[{"type":"text","text":"\"bridge_state\""}]}}"""))
        assertNull(AgentChatLink.parse("""{"type":"control_response","response":{"subtype":"success","request_id":"dd-link-off"}}"""))
    }
}
