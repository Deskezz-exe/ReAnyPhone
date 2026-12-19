package io.github.deskezz_exe.reanyphone.shell

import io.github.deskezz_exe.reanyphone.setup.Agent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentChatsTest {
    @Test
    fun commentsAndTrailingCommasGo() {
        val text = """
            {
              // the model
              "model": "a//b", /* inline */
              "mcp": { "docs": { "url": "https://x/*y*/" }, },
            }
        """.trimIndent()
        val parsed = Json.parseToJsonElement(AgentChats.stripComments(text)).jsonObject
        assertEquals("\"a//b\"", parsed["model"].toString())
        assertEquals("\"https://x/*y*/\"", (parsed["mcp"] as JsonObject)["docs"]!!.jsonObject["url"].toString())
    }

    @Test
    fun openCodeChatsOfEveryFolderCountOnce() {
        val output = """
            [{"id": "a", "title": "Hello", "updated": 5, "directory": "/root/workspace"}]
            --reanyphone-end--
            Some note the command printed
            [
              {"id": "b", "title": "Cut the video\nmore", "updated": 9, "directory": "/root/workspace/монтаж"},
              {"id": "a", "title": "Hello", "updated": 5, "directory": "/root/workspace"}
            ]
            --reanyphone-end--
            --reanyphone-end--
        """.trimIndent()
        val chats = AgentChats.openCodeLists(output)
        assertEquals(listOf("a", "b"), chats.map { it.id })
        assertEquals("/root/workspace/монтаж", chats[1].cwd)
        assertEquals("Cut the video", chats[1].title)
        assertTrue(chats.all { it.agent == Agent.OpenCode })
    }

    @Test
    fun theShellShowsTerminalsOfAgentsThatHaveThem() {
        assertTrue(Agent.OpenCode.inTerminal(shell = true))
        assertFalse(Agent.OpenCode.inTerminal(shell = false))
        assertTrue(Agent.ClaudeCode.inTerminal(shell = false))
        assertFalse(Agent.DeepSeek.inTerminal(shell = true))
        assertFalse(Agent.DeepSeek in Agent.shown)
    }

    @Test
    fun everyShownAgentHasCommands() {
        Agent.shown.filter { it.hasTerminal }.forEach { agent ->
            val commands = ShellCommands.of(agent)
            assertTrue(agent.title, commands.model?.startsWith("/") == true)
            assertTrue(agent.title, commands.newChat?.startsWith("/") == true)
        }
    }
}
