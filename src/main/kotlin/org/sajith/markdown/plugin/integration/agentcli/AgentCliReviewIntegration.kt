package org.sajith.markdown.plugin.integration.agentcli

import com.intellij.ide.DataManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.awt.RelativePoint
import org.sajith.agentcli.plugin.api.AgentReviewApi
import org.sajith.agentcli.plugin.api.AgentReviewDataKeys
import org.sajith.agentcli.plugin.api.ReviewTarget
import org.sajith.agentcli.plugin.api.TrackedReviewComments
import org.sajith.markdown.plugin.extension.MarkitEditorHandle

/**
 * Agent CLI review comments in one Markit editor (docs/review_comments_markit_plan.md §5.3 in the
 * Agent CLI repository). Only connects things; Agent CLI owns all review data and logic:
 *
 * - Sends the document's comments to the page (`review:comments`) whenever Agent CLI reports a change.
 * - Provides a [ReviewTarget], so the Add Agent Comment action and its shortcut work in the page.
 * - Opens the edit popup when a drawn comment is clicked (`review:open`).
 * - Shows an IDE context menu with the review actions on right-click (`review:contextmenu`).
 *
 * The only class in Markit that uses Agent CLI types; loaded after [AgentCliVersion] passed. EDT only.
 */
internal class AgentCliReviewIntegration private constructor(
    private val editor: MarkitEditorHandle,
    private val api: AgentReviewApi,
    disposable: Disposable,
) {
    /** The page's last reported selection, in page (= Document, once flushed) offsets. */
    private var lastSelection: ReviewMessages.Selection? = null

    private val tracked: TrackedReviewComments = api.track(editor.document, disposable, ::pushComments)

    private val target =
        object : ReviewTarget {
            override val file: VirtualFile get() = editor.file

            override fun selection(): TextRange? {
                editor.flushPendingEdits()
                val selection = lastSelection ?: return null
                return selectedRange(selection.from, selection.to)
            }

            override fun popupLocation(startOffset: Int, endOffset: Int): RelativePoint? =
                lastSelection?.let { editor.pagePointToScreen(it.x, it.y) }
        }

    init {
        editor.onPageMessage("review:selection", disposable) { json -> lastSelection = ReviewMessages.parseSelection(json) }
        editor.onPageMessage("review:open", disposable) { json ->
            val open = ReviewMessages.parseOpen(json) ?: return@onPageMessage
            api.showEditCommentPopup(open.id, editor.pagePointToScreen(open.x, open.y))
        }
        editor.onPageMessage("review:contextmenu", disposable) { json ->
            ReviewMessages.parsePoint(json)?.let { showContextMenu(editor.pagePointToScreen(it.x, it.y)) }
        }
        editor.addDataProvider(UiDataProvider { sink -> sink[AgentReviewDataKeys.REVIEW_TARGET] = target }, disposable)
        editor.postToPage("review:enabled", "{}")
        pushComments()
    }

    private fun pushComments() {
        val comments = tracked.comments.map { ReviewMessages.PageComment(it.id, it.text, it.startOffset, it.endOffset, it.orphaned) }
        editor.postToPage("review:comments", ReviewMessages.commentsJson(comments))
    }

    /** [from, to) if it fits the Document; an empty selection means the caret's whole line. */
    private fun selectedRange(from: Int, to: Int): TextRange? {
        val document = editor.document
        if (to > document.textLength) return null
        if (from < to) return TextRange(from, to)
        val line = document.getLineNumber(from)
        return TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line))
    }

    /** IDE popup with Agent CLI's review actions, using the editor's data context (so REVIEW_TARGET is there). */
    private fun showContextMenu(location: RelativePoint) {
        val actions = ActionManager.getInstance()
        val group = DefaultActionGroup()
        CONTEXT_MENU_ACTION_IDS.mapNotNull(actions::getAction).forEach(group::add)
        if (group.childrenCount == 0) return
        JBPopupFactory
            .getInstance()
            .createActionGroupPopup(
                null,
                group,
                DataManager.getInstance().getDataContext(editor.component),
                JBPopupFactory.ActionSelectionAid.SPEEDSEARCH,
                false,
            ).show(location)
    }

    companion object {
        private val CONTEXT_MENU_ACTION_IDS = listOf("AgentCli.AddReviewComment", "AgentCli.SubmitReview")

        /** Starts the integration for [editor] if Agent CLI can comment on its file. */
        fun attach(editor: MarkitEditorHandle, disposable: Disposable) {
            val api = AgentReviewApi.getInstance(editor.project)
            if (!api.isCommentable(editor.file)) return
            AgentCliReviewIntegration(editor, api, disposable)
        }
    }
}
