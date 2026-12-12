package org.sajith.markdown.plugin.editor

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.util.Disposer
import com.intellij.ui.awt.RelativePoint
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefBrowserBase
import com.intellij.ui.jcef.JBCefJSQuery
import org.sajith.markdown.plugin.editor.handlers.MarkdownConsoleDisplayHandler
import org.sajith.markdown.plugin.editor.handlers.MarkdownEditorLoadHandler
import org.sajith.markdown.plugin.editor.panel.MarkdownPanelDependencies
import org.sajith.markdown.plugin.editor.web.MarkdownImageResolver
import org.sajith.markdown.plugin.editor.web.PageCoordinates
import org.sajith.markdown.plugin.editor.web.PageMessage
import java.awt.Cursor
import java.awt.Point
import java.nio.file.Path
import javax.swing.JComponent
import javax.swing.SwingUtilities

/**
 * JCEF panel hosting the CodeMirror-based markdown editor.
 */
class MarkdownPanel(
    parentDisposable: Disposable,
    private val initialMarkdown: String,
    private val initialThemeCss: String = "",
    baseDirectory: Path? = null,
    private val onContentChanged: (String) -> Unit,
    private val onFocus: () -> Unit,
    private val onBlur: () -> Unit,
) : Disposable {
    private val browser: JBCefBrowser = JBCefBrowser()
    private val dependencies = MarkdownPanelDependencies.create(
        initialThemeCss = initialThemeCss,
        resourceAnchor = MarkdownPanel::class.java,
    )
    private val browserBase = browser as JBCefBrowserBase

    private val editorReadyQuery = createQuery()
    private val contentChangedQuery = createQuery()
    private val focusQuery = createQuery()
    private val blurQuery = createQuery()
    private val imageQuery = createQuery()
    private val scriptQuery = createQuery()
    private val cursorQuery = createQuery()
    private val hostMessageQuery = createQuery()
    private val imageResolver = MarkdownImageResolver(baseDirectory)

    @Volatile
    private var isEditorReady = false

    @Volatile
    private var isDisposed = false
    private var pendingMarkdown: String? = null

    /** Scripts (page messages, navigation) waiting for the editor to be ready; guarded by itself. */
    private val pendingScripts = mutableListOf<String>()
    private var scriptsReady = false

    /** The page's viewport size in CSS pixels, reported by the page (`markit:viewport`). */
    private data class Viewport(val width: Int, val height: Int)

    @Volatile
    private var pageViewport: Viewport? = null

    private var loggedViewport: Viewport? = null

    /** Handlers for page → IDE messages by type; EDT only. */
    private val pageMessageHandlers = HashMap<String, MutableList<(String) -> Unit>>()

    /** Swing component exposed to the file editor wrapper. */
    val component: JComponent get() = browser.component

    init {
        registerQueryHandlers()
        onPageMessage("markit:viewport", this) { json ->
            val size = runCatching { com.google.gson.JsonParser.parseString(json).asJsonObject }.getOrNull()
            val width = size?.get("width")?.asInt ?: 0
            val height = size?.get("height")?.asInt ?: 0
            pageViewport = if (width > 0 && height > 0) Viewport(width, height) else null
        }

        registerBrowserHandlers()

        val html = dependencies.buildHtmlPage()
        LOG.warn("[Markit] Loading editor page via loadHTML (${html.length} chars)")
        browser.loadHTML(html)

        Disposer.register(parentDisposable, this)
    }

    private fun createQuery(): JBCefJSQuery = JBCefJSQuery.create(browserBase)

    private fun registerQueryHandlers() {
        editorReadyQuery.addHandler {
            onEditorReady()
            JBCefJSQuery.Response(EMPTY_QUERY_RESPONSE)
        }

        contentChangedQuery.addHandler { markdown ->
            onContentChanged(markdown)
            JBCefJSQuery.Response(EMPTY_QUERY_RESPONSE)
        }

        focusQuery.addHandler {
            onFocus()
            JBCefJSQuery.Response(EMPTY_QUERY_RESPONSE)
        }

        blurQuery.addHandler {
            onBlur()
            JBCefJSQuery.Response(EMPTY_QUERY_RESPONSE)
        }

        imageQuery.addHandler { src ->
            imageResolver.resolve(src)?.let { JBCefJSQuery.Response(it) }
                ?: JBCefJSQuery.Response(null, NOT_FOUND_CODE, "Image not found: $src")
        }

        scriptQuery.addHandler { name ->
            dependencies.readOnDemandScript(name)?.let { JBCefJSQuery.Response(it) }
                ?: JBCefJSQuery.Response(null, NOT_FOUND_CODE, "Unknown script: $name")
        }

        // The off-screen browser doesn't forward Chromium's cursor changes, so the page reports them.
        cursorQuery.addHandler { cursor ->
            val type = when (cursor) {
                "text" -> Cursor.TEXT_CURSOR
                "pointer" -> Cursor.HAND_CURSOR
                else -> Cursor.DEFAULT_CURSOR
            }
            SwingUtilities.invokeLater { browser.cefBrowser.uiComponent?.cursor = Cursor.getPredefinedCursor(type) }
            JBCefJSQuery.Response(EMPTY_QUERY_RESPONSE)
        }

        hostMessageQuery.addHandler { raw ->
            val message = PageMessage.parse(raw)
            if (message == null) {
                LOG.warn("[Markit] Ignoring malformed page message")
            } else {
                ApplicationManager.getApplication().invokeLater(
                    { pageMessageHandlers[message.type]?.toList()?.forEach { it(message.payload) } },
                    { isDisposed },
                )
            }
            JBCefJSQuery.Response(EMPTY_QUERY_RESPONSE)
        }
    }

    private fun onEditorReady() {
        isEditorReady = true
        LOG.warn("[Markit] Editor is ready")
        // Apply delayed content once the JS editor instance exists.
        pendingMarkdown?.let { pending ->
            pendingMarkdown = null
            setEditorMarkdown(pending)
        }
        val queued = synchronized(pendingScripts) {
            scriptsReady = true
            pendingScripts.toList().also { pendingScripts.clear() }
        }
        queued.forEach(::executeJs)
    }

    /** Runs [js] in the page now if the editor is ready, else as soon as it is (in order). */
    private fun runWhenReady(js: String) {
        val runNow = synchronized(pendingScripts) {
            if (!scriptsReady) pendingScripts += js
            scriptsReady
        }
        if (runNow) executeJs(js)
    }

    /** Sends a message to the page's `onHostMessage(type, json)`. */
    fun postToPage(type: String, json: String) {
        runWhenReady("window.markitEditor.onHostMessage(${escapeForJs(type)}, ${escapeForJs(json)})")
    }

    /** Calls [handler] (EDT) with the payload of every page message of [type] until [disposable] is disposed. EDT only. */
    fun onPageMessage(type: String, disposable: Disposable, handler: (String) -> Unit) {
        pageMessageHandlers.getOrPut(type) { mutableListOf() } += handler
        Disposer.register(disposable) { pageMessageHandlers[type]?.remove(handler) }
    }

    /** Places the caret at [offset] and scrolls it into view. */
    fun revealOffset(offset: Int) {
        runWhenReady("window.markitEditor.revealOffset($offset)")
    }

    /** Converts a page position in CSS pixels to a point on the browser component, honouring the browser zoom. */
    fun pagePointToScreen(x: Int, y: Int): RelativePoint {
        val component = browser.component
        val viewport = pageViewport
        val zoom = browser.zoomLevel
        val px = viewport?.let { PageCoordinates.toComponent(x, component.width, it.width) } ?: PageCoordinates.toComponent(x, zoom)
        val py = viewport?.let { PageCoordinates.toComponent(y, component.height, it.height) } ?: PageCoordinates.toComponent(y, zoom)
        // Logged once per page size, to diagnose popup positions without flooding the log while scrolling.
        if (viewport != loggedViewport) {
            loggedViewport = viewport
            LOG.info("[Markit] Page → component scale: component ${component.width}x${component.height}, page viewport $viewport, zoom $zoom")
        }
        return RelativePoint(component, Point(px, py))
    }

    private fun registerBrowserHandlers() {
        // Capture JS console messages
        browser.jbCefClient.addDisplayHandler(
            MarkdownConsoleDisplayHandler(LOG),
            browser.cefBrowser,
        )

        // When the page loads, inject bridge and create the editor
        browser.jbCefClient.addLoadHandler(
            MarkdownEditorLoadHandler(LOG) {
                val bridgeScript = buildBridgeScript(initialMarkdown)
                executeJs(bridgeScript)
            },
            browser.cefBrowser,
        )
    }

    /** Updates editor markdown content, buffering if the JS editor is not ready yet. */
    fun setContent(markdown: String) {
        if (isEditorReady) {
            setEditorMarkdown(markdown)
        } else {
            pendingMarkdown = markdown
        }
    }

    /** Updates the dynamic theme CSS (colour variables) in the embedded page. */
    fun updateTheme(css: String) {
        val escaped = dependencies.escapeForSingleQuotedJsString(css)
        executeJs("document.getElementById('dynamic-style').textContent = '$escaped'")
        executeJs("window.markitEditor && window.markitEditor.refreshTheme()")
    }

    private fun buildBridgeScript(initialMarkdown: String): String {
        val escapedMarkdown = escapeForJs(initialMarkdown)
        return dependencies.buildBridgeScript(
            escapedInitialMarkdown = escapedMarkdown,
            contentChangedQueryInjection = contentChangedQuery.inject("md"),
            focusQueryInjection = focusQuery.inject("'focus'"),
            blurQueryInjection = blurQuery.inject("'blur'"),
            editorReadyQueryInjection = editorReadyQuery.inject("'ready'"),
            imageQueryInjection = imageQuery.inject(
                "src",
                "resolve",
                "function(code, message) { reject(new Error(message)); }",
            ),
            scriptQueryInjection = scriptQuery.inject(
                "name",
                "resolve",
                "function(code, message) { reject(new Error(message)); }",
            ),
            cursorQueryInjection = cursorQuery.inject("cursor"),
            hostMessageQueryInjection = hostMessageQuery.inject("message"),
        )
    }

    private fun setEditorMarkdown(markdown: String) {
        // Preserve viewport/cursor when syncing from the IntelliJ document side.
        executeJs("window.markitEditor.applyHostMarkdown(${escapeForJs(markdown)})")
    }

    private fun executeJs(code: String) {
        browser.cefBrowser.executeJavaScript(code, browser.cefBrowser.url ?: "about:blank", 0)
    }

    override fun dispose() {
        isDisposed = true
        pageMessageHandlers.clear()
        listOf(editorReadyQuery, contentChangedQuery, focusQuery, blurQuery, imageQuery, scriptQuery, cursorQuery, hostMessageQuery).forEach(Disposer::dispose)
        Disposer.dispose(browser)
    }

    companion object {
        private const val EMPTY_QUERY_RESPONSE = ""
        private const val NOT_FOUND_CODE = 404
        private val LOG = Logger.getInstance(MarkdownPanel::class.java)

        /** Escapes arbitrary text as a quoted JavaScript string literal. */
        fun escapeForJs(value: String): String {
            val escaped = value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("'", "\\'")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t")
                .replace("\u0000", "\\0")
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029")
                .replace("</", "<\\/")
            return "\"$escaped\""
        }
    }
}
