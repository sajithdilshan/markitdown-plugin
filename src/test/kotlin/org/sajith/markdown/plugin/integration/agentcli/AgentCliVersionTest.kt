package org.sajith.markdown.plugin.integration.agentcli

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AgentCliVersionTest {
    @Test
    fun `the minimum version and newer ones are supported`() {
        assertTrue(AgentCliVersion.isSupported("1.4.0"))
        assertTrue(AgentCliVersion.isSupported("1.4.1"))
        assertTrue(AgentCliVersion.isSupported("2.0.0"))
    }

    @Test
    fun `versions are compared numerically, not as text`() {
        assertTrue(AgentCliVersion.isSupported("1.10.0"))
    }

    @Test
    fun `older versions are not supported`() {
        assertFalse(AgentCliVersion.isSupported("1.3.0"))
        assertFalse(AgentCliVersion.isSupported("1.3.9"))
        assertFalse(AgentCliVersion.isSupported("0.9"))
    }

    @Test
    fun `no installed version is not supported`() {
        assertFalse(AgentCliVersion.isSupported(null))
    }
}
