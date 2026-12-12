package org.sajith.markdown.plugin.extension

import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.awt.RelativePoint
import javax.swing.JComponent

/**
 * What a [MarkitEditorExtension] may use of one Markit editor. All methods run on the EDT.
 *
 * The page's text is the file's markdown source, kept in sync with [document] in both directions
 * (each debounced), so offsets mean the same on both sides once pending edits are flushed.
 */
interface MarkitEditorHandle {
    val project: Project
    val file: VirtualFile
    val document: Document

    /** The editor's root component (parent of the browser). */
    val component: JComponent

    /** Writes any pending page edits to [document] now, so page and Document offsets agree. */
    fun flushPendingEdits()

    /**
     * Sends a message to the page, delivered to the handlers registered for [type] in the web code.
     * [json] is the payload as JSON text. Any pending Document → page text sync is sent first, so
     * offsets in the payload refer to the text the page shows. Messages sent before the page is
     * ready are queued.
     */
    fun postToPage(type: String, json: String)

    /** Calls [handler] (EDT) with the JSON payload of every page message of [type], until [disposable] is disposed. */
    fun onPageMessage(type: String, disposable: Disposable, handler: (json: String) -> Unit)

    /** Adds [provider]'s data (e.g. a data key for actions) to the editor's data context, until [disposable] is disposed. */
    fun addDataProvider(provider: UiDataProvider, disposable: Disposable)

    /** Converts a page position (CSS pixels relative to the page viewport) to a point on screen. */
    fun pagePointToScreen(x: Int, y: Int): RelativePoint
}
