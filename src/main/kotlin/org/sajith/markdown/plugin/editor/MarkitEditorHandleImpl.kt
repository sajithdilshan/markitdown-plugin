package org.sajith.markdown.plugin.editor

import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.awt.RelativePoint
import org.sajith.markdown.plugin.extension.MarkitEditorHandle

/**
 * The [MarkitEditorHandle] given to extensions: a thin facade over [MarkdownFileEditor] and its
 * [MarkdownPanel], so extensions see a small stable surface instead of the editor's internals.
 */
internal class MarkitEditorHandleImpl(
    override val project: Project,
    override val file: VirtualFile,
    override val document: Document,
    override val component: MarkitEditorComponent,
    private val panel: MarkdownPanel,
    private val flushPageToDocument: () -> Unit,
    private val flushDocumentToPage: () -> Unit,
) : MarkitEditorHandle {
    override fun flushPendingEdits() = flushPageToDocument()

    override fun postToPage(type: String, json: String) {
        flushDocumentToPage()
        panel.postToPage(type, json)
    }

    override fun onPageMessage(type: String, disposable: Disposable, handler: (json: String) -> Unit) =
        panel.onPageMessage(type, disposable, handler)

    override fun addDataProvider(provider: UiDataProvider, disposable: Disposable) =
        component.addDataProvider(provider, disposable)

    override fun pagePointToScreen(x: Int, y: Int): RelativePoint = panel.pagePointToScreen(x, y)
}
