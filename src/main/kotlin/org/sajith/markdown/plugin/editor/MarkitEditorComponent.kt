package org.sajith.markdown.plugin.editor

import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.DataSink
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.util.Disposer
import java.awt.BorderLayout
import javax.swing.JPanel

/**
 * Root component of a Markit editor. Besides holding the browser, it is where the editor's data
 * context is built: actions invoked while the page has focus look up data through the component
 * hierarchy and reach [uiDataSnapshot], which forwards to the providers that extensions added
 * (e.g. Agent CLI's review target). EDT only.
 */
class MarkitEditorComponent : JPanel(BorderLayout()), UiDataProvider {
    private val providers = mutableListOf<UiDataProvider>()

    /** Adds [provider] until [disposable] is disposed. */
    fun addDataProvider(provider: UiDataProvider, disposable: Disposable) {
        providers += provider
        Disposer.register(disposable) { providers -= provider }
    }

    override fun uiDataSnapshot(sink: DataSink) {
        providers.toList().forEach { it.uiDataSnapshot(sink) }
    }
}
