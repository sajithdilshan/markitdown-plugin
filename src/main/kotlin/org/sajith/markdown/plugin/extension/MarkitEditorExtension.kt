package org.sajith.markdown.plugin.extension

import com.intellij.openapi.Disposable
import com.intellij.openapi.extensions.ExtensionPointName

/**
 * Adds behaviour to Markit editors, e.g. Agent CLI review comments
 * (docs/review_comments_markit_plan.md §5.2 in the Agent CLI repository).
 *
 * Registered under `org.sajith.markdown.plugin.editorExtension`. One instance serves all editors:
 * [attach] is called once for every Markit editor that opens, and everything it sets up must be
 * tied to the given disposable, which is disposed when that editor closes. This keeps the editor
 * code independent of the features built on it.
 */
interface MarkitEditorExtension {
    /** Called on the EDT right after a Markit editor was created (the page may still be loading). */
    fun attach(editor: MarkitEditorHandle, disposable: Disposable)

    companion object {
        val EP_NAME: ExtensionPointName<MarkitEditorExtension> =
            ExtensionPointName.create("org.sajith.markdown.plugin.editorExtension")
    }
}
