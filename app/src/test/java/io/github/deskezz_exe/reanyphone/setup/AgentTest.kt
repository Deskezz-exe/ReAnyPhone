package io.github.deskezz_exe.reanyphone.setup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTest {
    @Test
    fun `removing an agent takes its program, link and data but not the workspace`() {
        val script = Agent.ClaudeCode.removeScript()

        assertTrue(script.contains("rm -rf /opt/claude /opt/claude.new /opt/claude.prev /opt/claude.swap"))
        assertTrue(script.contains("rm -f /usr/local/bin/claude"))
        assertTrue(script.contains("cd /root && rm -rf .claude .claude.json .claude.json.backup*"))
        assertFalse(script.contains("workspace"))
    }

    @Test
    fun `every agent names where it keeps its data, inside the home folder`() {
        Agent.entries.forEach { agent ->
            assertTrue(agent.dataPaths.isNotEmpty())
            agent.dataPaths.forEach { path ->
                assertFalse("$agent: $path", path.startsWith("/") || path.contains("..") || path == "." || path.isBlank())
            }
        }
    }
}
