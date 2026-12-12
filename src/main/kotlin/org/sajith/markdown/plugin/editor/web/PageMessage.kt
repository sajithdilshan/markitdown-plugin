package org.sajith.markdown.plugin.editor.web

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * A message from the page to the IDE on the generic channel: `{"type": "...", "payload": ...}`.
 * [payload] is kept as raw JSON so each receiver parses only its own messages.
 *
 * The channel exists so features (e.g. Agent CLI review comments) can talk to the page without
 * adding a JCEF query each; the existing queries for content, focus, images etc. stay as they are.
 */
data class PageMessage(
    val type: String,
    val payload: String,
) {
    companion object {
        /** Parses [raw]; null if it isn't an object with a non-empty string `type`. A missing payload becomes `{}`. */
        fun parse(raw: String): PageMessage? {
            val json = runCatching { JsonParser.parseString(raw) }.getOrNull() as? JsonObject ?: return null
            val type = json.get("type")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            if (type.isNullOrEmpty()) return null
            val payload = json.get("payload")?.takeUnless { it.isJsonNull }?.toString() ?: "{}"
            return PageMessage(type, payload)
        }
    }
}
