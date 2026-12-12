package org.sajith.markdown.plugin.integration.agentcli

import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.awt.RelativePoint
import org.sajith.agentcli.plugin.api.AgentReviewApi
import org.sajith.agentcli.plugin.api.AgentReviewDataKeys
import org.sajith.agentcli.plugin.api.AgentReviewPopup
import org.sajith.agentcli.plugin.api.ReviewTarget
import org.sajith.agentcli.plugin.api.TrackedReviewComments
import org.sajith.markdown.plugin.extension.MarkitEditorHandle
import javax.swing.event.PopupMenuEvent
import javax.swing.event.PopupMenuListener

/**
 * Agent CLI review comments in one Markit editor (docs/review_comments_markit_plan.md §5.3 in the
 * Agent CLI repository). Only connects things; Agent CLI owns all review data and logic:
 *
 * - Sends the document's comments to the page (`review:comments`) whenever Agent CLI reports a change.
 * - Provides a [ReviewTarget], so the Add Agent Comment action and its shortcut work in the page.
 * - Opens the edit popup when a drawn comment is clicked (`review:open`).
 * - Shows an IDE context menu with the review actions on right-click (`review:contextmenu`).
 * - Keeps an open popup next to its text while the page scrolls (`review:follow` / `review:anchor`),
 *   saving and closing it once the text scrolls out of view, and holds the page's reveal state while
 *   a popup has focus (`review:hold`) so the layout doesn't shift under it.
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

    /** The open popup being kept below its text while the page scrolls. */
    private var followed: AgentReviewPopup? = null

    private val tracked: TrackedReviewComments = api.track(editor.document, disposable, ::pushComments)

    private val target =
        object : ReviewTarget {
            override val file: VirtualFile get() = editor.file

            override fun selection(): TextRange? {
                editor.flushPendingEdits()
                val selection = lastSelection ?: return null.also { LOG.info("[Markit] Add Agent Comment: the page hasn't reported a selection yet") }
                return selectedRange(selection.from, selection.to)
            }

            override fun popupLocation(startOffset: Int, endOffset: Int): RelativePoint? {
                val selection = lastSelection ?: return null
                LOG.info("[Markit] Opening review popup for [$startOffset, $endOffset) at page point (${selection.x}, ${selection.y})")
                // Called right before the action opens its popup. If it doesn't open (e.g. the
                // selection is too large), popupOpened never comes and the hold is released again.
                holdReveal()
                ApplicationManager.getApplication().invokeLater { if (followed == null) releaseReveal() }
                val location = editor.pagePointToScreen(selection.x, selection.y)
                val component = editor.component
                val origin = if (component.isShowing) component.locationOnScreen else null
                LOG.info("[Markit] Review popup at screen ${location.screenPoint}; editor component at $origin, ${component.width}x${component.height}")
                return location
            }

            override fun popupOpened(popup: AgentReviewPopup, startOffset: Int, endOffset: Int) {
                val selection = lastSelection ?: return
                follow(popup, endOffset)
            }
        }

    init {
        editor.onPageMessage("review:selection", disposable) { json -> lastSelection = ReviewMessages.parseSelection(json) }
        editor.onPageMessage("review:open", disposable) { json ->
            val open = ReviewMessages.parseOpen(json) ?: return@onPageMessage
            holdReveal()
            val popup = api.showEditCommentPopup(open.id, editor.pagePointToScreen(open.x, open.y))
            val end = tracked.comments.firstOrNull { it.id == open.id }?.endOffset
            if (popup != null && end != null) return@onPageMessage follow(popup, end, open.id)
            // The page revealed the comment's text for the popup; show it rendered again.
            editor.postToPage("review:follow", ReviewMessages.followJson(null))
            releaseReveal()
        }
        editor.onPageMessage("review:anchor", disposable) { json ->
            ReviewMessages.parseAnchor(json)?.let(::onAnchor)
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

    private fun holdReveal() = editor.postToPage("review:hold", ReviewMessages.holdJson(true))

    private fun releaseReveal() = editor.postToPage("review:hold", ReviewMessages.holdJson(false))

    /** Asks the page to report where the text ending at [anchorOffset] is while [popup] is open. */
    private fun follow(popup: AgentReviewPopup, anchorOffset: Int, commentId: String? = null) {
        followed = popup
        editor.postToPage("review:follow", ReviewMessages.followJson(anchorOffset, commentId))
        popup.whenClosed {
            if (followed !== popup) return@whenClosed
            followed = null
            editor.postToPage("review:follow", ReviewMessages.followJson(null))
            releaseReveal()
        }
    }

    /**
     * Keeps the followed popup just below its text, where it was opened (the page reports the same
     * point it used for opening); saves and closes it once the text is out of view.
     */
    private fun onAnchor(anchor: ReviewMessages.Anchor) {
        val popup = followed ?: return
        if (!anchor.visible) return popup.saveAndClose()
        popup.moveTo(editor.pagePointToScreen(anchor.x, anchor.y))
    }

    /** [from, to) if it fits the Document; an empty selection means the caret's whole line. */
    private fun selectedRange(from: Int, to: Int): TextRange? {
        val document = editor.document
        if (to > document.textLength) return null
        if (from < to) return TextRange(from, to)
        val line = document.getLineNumber(from)
        return TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line))
    }

    /**
     * IntelliJ context menu with Agent CLI's review actions, shown like the code editor's (a real
     * popup menu whose actions run after it closes, with this editor's data context, so
     * REVIEW_TARGET is there). The reveal state is held while the menu has focus, so a revealed
     * table doesn't snap back to its rendered form under the menu.
     */
    private fun showContextMenu(location: RelativePoint) {
        val actions = ActionManager.getInstance()
        val group = DefaultActionGroup()
        CONTEXT_MENU_ACTION_IDS.mapNotNull(actions::getAction).forEach(group::add)
        if (group.childrenCount == 0) return
        holdReveal()
        val menu = actions.createActionPopupMenu(CONTEXT_MENU_PLACE, group)
        menu.setTargetComponent(editor.component)
        menu.component.addPopupMenuListener(
            object : PopupMenuListener {
                override fun popupMenuWillBecomeVisible(e: PopupMenuEvent) {}

                // A chosen action holds again itself (popupLocation); otherwise the page releases on focus.
                override fun popupMenuWillBecomeInvisible(e: PopupMenuEvent) {}

                override fun popupMenuCanceled(e: PopupMenuEvent) = releaseReveal()
            },
        )
        menu.component.show(location.component, location.point.x, location.point.y)
    }

    companion object {
        private val LOG = Logger.getInstance(AgentCliReviewIntegration::class.java)
        private const val CONTEXT_MENU_PLACE = "MarkitReviewContextMenu"
        private val CONTEXT_MENU_ACTION_IDS = listOf("AgentCli.AddReviewComment", "AgentCli.SubmitReview")

        /** Starts the integration for [editor] if Agent CLI can comment on its file. */
        fun attach(editor: MarkitEditorHandle, disposable: Disposable) {
            val api = AgentReviewApi.getInstance(editor.project)
            if (!api.isCommentable(editor.file)) return
            AgentCliReviewIntegration(editor, api, disposable)
        }
    }
}
