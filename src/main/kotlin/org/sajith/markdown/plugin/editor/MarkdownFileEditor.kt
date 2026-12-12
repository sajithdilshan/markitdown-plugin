package org.sajith.markdown.plugin.editor

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.NavigatableFileEditor
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileEditor.FileEditorLocation
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.pom.Navigatable
import com.intellij.ui.JBColor
import com.intellij.util.Alarm
import org.sajith.markdown.plugin.editor.listeners.MarkdownDocumentChangeListener
import org.sajith.markdown.plugin.editor.sync.TextChange
import org.sajith.markdown.plugin.editor.listeners.MarkdownThemeChangeListener
import org.sajith.markdown.plugin.editor.theme.MarkdownThemeCssBuilder
import org.sajith.markdown.plugin.extension.MarkitEditorExtension
import java.beans.PropertyChangeListener
import javax.swing.JComponent
import javax.swing.JLabel
import java.awt.BorderLayout

/**
 * IntelliJ FileEditor implementation that keeps a document and browser editor in sync.
 *
 * Other plugins add features through [MarkitEditorExtension]s, which are attached to every editor
 * with a [MarkitEditorHandleImpl]. Implements [NavigatableFileEditor] so IDE navigation (e.g. Go to
 * Comment, Go to Line) lands in the rendered view when it is the selected tab.
 */
class MarkdownFileEditor(
    private val project: Project,
    private val file: VirtualFile,
) : UserDataHolderBase(), NavigatableFileEditor {

    private val document: Document = FileDocumentManager.getInstance().getDocument(file)
        ?: throw IllegalStateException("Cannot get document for ${file.path}")

    private val wrapper = MarkitEditorComponent()
    private var panel: MarkdownPanel? = null

    @Volatile
    private var isUpdatingFromJs = false

    @Volatile
    private var isUpdatingFromDocument = false

    private val syncAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)
    private val documentListener = MarkdownDocumentChangeListener(
        isUpdatingFromJs = { isUpdatingFromJs },
        alarm = syncAlarm,
        delayMs = SYNC_DELAY_MS,
        onDocumentSynced = ::syncDocumentToPanel,
    )

    private val themeChangeListener = MarkdownThemeChangeListener(::updatePanelTheme)

    private val themeBusConnection = ApplicationManager.getApplication().messageBus.connect(this)
    private val writeAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)

    /** Latest page text not yet written to the Document; set on the CEF thread, written on the EDT. */
    @Volatile
    private var pendingPageMarkdown: String? = null

    init {
        LOG.warn("[Markit] Creating MarkdownFileEditor for ${file.path} (${document.textLength} chars)")
        createAndAttachPanel()
        registerListeners()
        panel?.let(::attachExtensions)
    }

    private fun attachExtensions(panel: MarkdownPanel) {
        val handle = MarkitEditorHandleImpl(
            project = project,
            file = file,
            document = document,
            component = wrapper,
            panel = panel,
            flushPageToDocument = ::flushPendingEdits,
            flushDocumentToPage = ::flushDocumentToPanel,
        )
        // A failing extension is logged and skipped; the editor keeps working.
        MarkitEditorExtension.EP_NAME.forEachExtensionSafe { it.attach(handle, this) }
    }

    private fun createAndAttachPanel() {
        try {
            val createdPanel = MarkdownPanel(
                parentDisposable = this,
                initialMarkdown = document.text,
                initialThemeCss = buildThemeCss(),
                baseDirectory = file.parent?.takeIf { it.isInLocalFileSystem }?.toNioPath(),
                onContentChanged = ::onEditorContentChanged,
                onFocus = {},
                onBlur = ::saveDocumentLater,
            )
            panel = createdPanel
            wrapper.add(createdPanel.component, BorderLayout.CENTER)
            LOG.warn("[Markit] Panel created successfully")
        } catch (e: Exception) {
            LOG.error("[Markit] Failed to create panel", e)
            wrapper.add(JLabel("Failed to initialize Markit editor: ${e.message}"), BorderLayout.CENTER)
        }
    }

    private fun registerListeners() {
        // Removed automatically when this editor is disposed.
        document.addDocumentListener(documentListener, this)
        themeBusConnection.subscribe(EditorColorsManager.TOPIC, themeChangeListener)
    }

    private fun saveDocumentLater() {
        ApplicationManager.getApplication().invokeLater {
            FileDocumentManager.getInstance().saveDocument(document)
        }
    }

    private fun updatePanelTheme() {
        ApplicationManager.getApplication().invokeLater {
            panel?.updateTheme(buildThemeCss())
        }
    }

    private fun buildThemeCss(): String {
        return MarkdownThemeCssBuilder.build(isDark = isDarkTheme())
    }

    private fun isDarkTheme(): Boolean = !JBColor.isBright()

    private fun syncDocumentToPanel() {
        // Prevent JS->document updates from re-triggering a document->panel sync loop.
        isUpdatingFromDocument = true
        try {
            panel?.setContent(document.text)
        } finally {
            isUpdatingFromDocument = false
        }
    }

    /** Sends the Document to the page now if a sync is pending, so the page shows the Document's text. */
    private fun flushDocumentToPanel() {
        if (syncAlarm.isEmpty) return
        syncAlarm.cancelAllRequests()
        syncDocumentToPanel()
    }

    private fun onEditorContentChanged(markdown: String) {
        if (isUpdatingFromDocument) return
        pendingPageMarkdown = markdown
        writeAlarm.cancelAllRequests()
        writeAlarm.addRequest(::writePageMarkdown, SYNC_DELAY_MS)
    }

    /** Writes pending page edits to the Document now instead of after the debounce. EDT only. */
    private fun flushPendingEdits() {
        if (pendingPageMarkdown == null) return
        writeAlarm.cancelAllRequests()
        writePageMarkdown()
    }

    /**
     * Applies the latest page text to the Document as one minimal replacement ([TextChange]), not
     * `setText`, so the code editor's caret, folding and range markers on unchanged text survive.
     */
    private fun writePageMarkdown() {
        val markdown = pendingPageMarkdown ?: return
        pendingPageMarkdown = null
        val change = TextChange.between(document.immutableCharSequence, markdown) ?: return
        // Prevent document listener updates from bouncing back into another JS update.
        isUpdatingFromJs = true
        try {
            WriteCommandAction.runWriteCommandAction(project) {
                document.replaceString(change.start, change.oldEnd, change.inserted)
            }
        } finally {
            isUpdatingFromJs = false
        }
    }

    override fun canNavigateTo(navigatable: Navigatable): Boolean =
        panel != null && navigatable is OpenFileDescriptor && navigatable.file == file

    /** Moves the page's caret to the descriptor's offset (or line and column) and scrolls it into view. */
    override fun navigateTo(navigatable: Navigatable) {
        val descriptor = navigatable as? OpenFileDescriptor ?: return
        val target = panel ?: return
        flushPendingEdits()
        val offset = NavigationOffset.of(document.immutableCharSequence, descriptor.offset, descriptor.line, descriptor.column) ?: return
        flushDocumentToPanel()
        target.revealOffset(offset)
    }

    /** Root Swing component shown by IntelliJ for this file editor. */
    override fun getComponent(): JComponent = wrapper

    /** Preferred component to receive focus when editor is activated. */
    override fun getPreferredFocusedComponent(): JComponent? = panel?.component

    /** Human-readable editor name displayed by IntelliJ. */
    override fun getName(): String = EDITOR_NAME

    /** Restores editor state; unused because this editor has no persisted view state. */
    override fun setState(state: FileEditorState) {}

    /** Returns true if the backing document has unsaved changes. */
    override fun isModified(): Boolean = FileDocumentManager.getInstance().isDocumentUnsaved(document)

    /** Returns true while the underlying virtual file remains valid. */
    override fun isValid(): Boolean = file.isValid

    override fun addPropertyChangeListener(listener: PropertyChangeListener) {}

    override fun removePropertyChangeListener(listener: PropertyChangeListener) {}

    /** Location tracking is not implemented for this editor. */
    override fun getCurrentLocation(): FileEditorLocation? = null

    /** Returns the file currently opened by this editor instance. */
    override fun getFile(): VirtualFile = file

    /** Cancels pending alarms and disconnects the theme listener owned by the editor. */
    override fun dispose() {
        syncAlarm.cancelAllRequests()
        writeAlarm.cancelAllRequests()
        themeBusConnection.disconnect()
    }

    companion object {
        private val LOG = Logger.getInstance(MarkdownFileEditor::class.java)
        private const val EDITOR_NAME = "Markit"
        private const val SYNC_DELAY_MS = 300
    }
}
