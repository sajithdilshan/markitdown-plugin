package org.sajith.markdown.plugin.integration.agentcli

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * The JSON payloads of the `review:*` page messages (docs/review_comments_markit_plan.md §5.4.1
 * in the Agent CLI repository). Pure and free of Agent CLI types, so it can be unit tested.
 * Offsets are 0-based, end exclusive; positions are page CSS pixels.
 */
object ReviewMessages {
    /** One comment as the page draws it (`review:comments`). */
    data class PageComment(val id: String, val text: String, val from: Int, val to: Int, val orphaned: Boolean)

    /** The page's selection and where its end is drawn (`review:selection`). */
    data class Selection(val from: Int, val to: Int, val x: Int, val y: Int)

    /** A click on a drawn comment (`review:open`). */
    data class Open(val id: String, val x: Int, val y: Int)

    /** A page position, e.g. of a right-click (`review:contextmenu`). */
    data class Point(val x: Int, val y: Int)

    /** Where the text an open popup belongs to is drawn now (`review:anchor`); [visible] is false once it scrolled out of view. */
    data class Anchor(val x: Int, val y: Int, val visible: Boolean)

    private val gson = Gson()

    fun commentsJson(comments: List<PageComment>): String = gson.toJson(comments)

    fun parseSelection(json: String): Selection? = parse(json) { o ->
        Selection(o.int("from") ?: return@parse null, o.int("to") ?: return@parse null, o.int("x") ?: 0, o.int("y") ?: 0)
            .takeIf { it.from in 0..it.to }
    }

    fun parseOpen(json: String): Open? = parse(json) { o ->
        val id = o.string("id")?.takeIf { it.isNotEmpty() } ?: return@parse null
        Open(id, o.int("x") ?: 0, o.int("y") ?: 0)
    }

    fun parseAnchor(json: String): Anchor? = parse(json) { o ->
        val visible = o.get("visible")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: return@parse null
        Anchor(o.int("x") ?: 0, o.int("y") ?: 0, visible)
    }

    /**
     * `review:follow` payload: follow the text ending at [offset], or stop following when null.
     * [commentId] is set for edit popups, so the page can follow a comment inside a rendered table by its cell.
     */
    fun followJson(offset: Int?, commentId: String? = null): String =
        when {
            offset == null -> """{"offset":null}"""
            commentId == null -> """{"offset":$offset}"""
            else -> gson.toJson(mapOf("offset" to offset, "id" to commentId))
        }

    /** `review:hold` payload. */
    fun holdJson(hold: Boolean): String = """{"hold":$hold}"""

    fun parsePoint(json: String): Point? = parse(json) { o -> Point(o.int("x") ?: return@parse null, o.int("y") ?: return@parse null) }

    private fun <T> parse(json: String, read: (JsonObject) -> T?): T? {
        val obj = runCatching { JsonParser.parseString(json) }.getOrNull() as? JsonObject ?: return null
        return runCatching { read(obj) }.getOrNull()
    }

    /** Integer field, rounding fractional pixels; null if missing or not a number. */
    private fun JsonObject.int(name: String): Int? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble?.let { Math.round(it).toInt() }

    private fun JsonObject.string(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
}
