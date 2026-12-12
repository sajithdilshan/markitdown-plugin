package org.sajith.markdown.plugin.integration.agentcli

import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.extensions.PluginId
import com.intellij.util.text.VersionComparatorUtil

/**
 * Checks that the installed Agent CLI has the review comments API (1.4.0 or newer).
 *
 * `<depends>` can't require a minimum version, so this runs before any Agent CLI class is touched:
 * with an older Agent CLI those classes don't exist. Uses platform APIs only.
 */
object AgentCliVersion {
    const val PLUGIN_ID = "org.sajith.agentcli.plugin"
    const val MINIMUM = "1.4.0"

    /** The installed Agent CLI version, or null if it isn't installed. */
    fun installed(): String? = PluginManagerCore.getPlugin(PluginId.getId(PLUGIN_ID))?.version

    /** True if [version] is [MINIMUM] or newer. */
    fun isSupported(version: String?): Boolean = version != null && VersionComparatorUtil.compare(version, MINIMUM) >= 0
}
