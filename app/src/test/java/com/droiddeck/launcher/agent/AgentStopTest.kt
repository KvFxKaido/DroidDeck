package com.droiddeck.launcher.agent

import android.os.Looper
import com.droiddeck.launcher.agent.AgentHost.Entry
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AgentStopTest {
    private class Cli : Process() {
        @Volatile var alive = true
        val lines = java.util.concurrent.LinkedBlockingQueue<JSONObject>()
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
        fun next(): JSONObject? = lines.poll(5, TimeUnit.SECONDS)
    }

    private val app = RuntimeEnvironment.getApplication()
    private val cli = Cli()
    private lateinit var turn: AgentHost.Turn

    @Before fun start() = work(ClaudeCode.protocol())
    @After fun end() = AgentHost.forget(app)

    private fun work(protocol: AgentProtocol) {
        turn = AgentHost.Turn(cli, 0, protocol, cli.outputStream)
        java.io.File(app.filesDir, "agent/chats").mkdirs()
        AgentHost.adopt(app, "stop-test", turn)
        AgentHost.handle(app, turn, AgentEvent(entries = listOf(Entry.Used("t1", "Bash", "sleep 300", "sleep 300", background = true))))
        assertEquals(AgentHost.State.WORKING, AgentHost.state)
    }

    private fun interruptedResult() = AgentHost.handle(app, turn, ClaudeCode.parse(
        """{"type":"result","subtype":"error_during_execution","is_error":true,"session_id":"s"}""")!!)

    private fun subtype(line: JSONObject?) = line?.optJSONObject("request")?.optString("subtype")

    @Test fun stopEndsTheReplyAndKeepsTheProcess() {
        AgentHost.stopReply(app)
        assertEquals("interrupt", subtype(cli.next()))
        interruptedResult()
        assertEquals(AgentHost.State.IDLE, AgentHost.state)
        val ended = AgentHost.entries.last() as Entry.Finished
        assertTrue(ended.stopped)
        assertEquals(null, ended.error)
        assertTrue(cli.alive)
        assertTrue(AgentHost.leftRunning)
    }

    @Test fun anotherStopEndsTheBackgroundWork() {
        AgentHost.stopReply(app)
        interruptedResult()
        AgentHost.stopReply(app)
        assertFalse(cli.alive)
        assertFalse(AgentHost.leftRunning)
    }

    @Test fun aSecondPressWhileTheReplyIsEndingEndsEverything() {
        AgentHost.stopReply(app)
        AgentHost.stopReply(app)
        assertFalse(cli.alive)
        assertEquals(AgentHost.State.IDLE, AgentHost.state)
    }

    @Test fun anIgnoredInterruptIsRepeatedAndThenEndsTheProcess() {
        AgentHost.stopReply(app)
        shadowOf(Looper.getMainLooper()).idleFor(1100, TimeUnit.MILLISECONDS)
        assertEquals("interrupt", subtype(cli.next()))
        assertEquals("interrupt", subtype(cli.next()))
        assertTrue(cli.alive)
        shadowOf(Looper.getMainLooper()).idleFor(4, TimeUnit.SECONDS)
        assertFalse(cli.alive)
        assertEquals(AgentHost.State.IDLE, AgentHost.state)
    }

    @Test fun sendNowReachesTheSameProcessAfterTheInterrupt() {
        AgentHost.send(app, "first", emptyList())
        AgentHost.send(app, "second", emptyList())
        AgentHost.sendNow(app, AgentHost.queue[1])
        assertEquals("interrupt", subtype(cli.next()))
        interruptedResult()
        assertTrue(cli.next().toString().contains("second"))
        assertEquals(listOf("first"), AgentHost.queue.map { it.text })
        assertEquals(AgentHost.State.WORKING, AgentHost.state)
        assertTrue(cli.alive)
    }

    @Test fun anAgentWithoutAnInterruptIsEnded() {
        AgentHost.forget(app)
        cli.alive = true
        work(object : AgentProtocol by ClaudeCode.protocol() { override fun interrupt(id: String): String? = null })
        AgentHost.stopReply(app)
        assertFalse(cli.alive)
        assertEquals(AgentHost.State.IDLE, AgentHost.state)
    }
}
