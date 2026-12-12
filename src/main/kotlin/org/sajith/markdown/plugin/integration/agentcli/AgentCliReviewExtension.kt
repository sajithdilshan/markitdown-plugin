package org.sajith.markdown.plugin.integration.agentcli

import com.intellij.openapi.Disposable
import com.intellij.openapi.diagnostic.Logger
import org.sajith.markdown.plugin.extension.MarkitEditorExtension
import org.sajith.markdown.plugin.extension.MarkitEditorHandle
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Entry point of the Agent CLI integration, registered in markit-agentcli.xml (loaded only when
 * Agent CLI is installed). Uses platform APIs only: it checks the Agent CLI version first and hands
 * over to [AgentCliReviewIntegration], the only class that uses Agent CLI's API, if it's new enough.
 */
class AgentCliReviewExtension : MarkitEditorExtension {
    private val loggedUnsupported = AtomicBoolean(false)

    override fun attach(editor: MarkitEditorHandle, disposable: Disposable) {
        val version = AgentCliVersion.installed()
        if (!AgentCliVersion.isSupported(version)) {
            if (loggedUnsupported.compareAndSet(false, true)) {
                LOG.info("[Markit] Agent CLI $version is older than ${AgentCliVersion.MINIMUM}; review comments are off")
            }
            return
        }
        AgentCliReviewIntegration.attach(editor, disposable)
    }

    private companion object {
        val LOG = Logger.getInstance(AgentCliReviewExtension::class.java)
    }
}
