package org.sajith.markdown.plugin.editor.sync

/**
 * The smallest single replacement that turns one text into another: replace [start, oldEnd) of
 * the old text with [inserted].
 *
 * Markit's page sends its full text after every edit. Writing that with `Document.setText` would
 * replace the whole document each time, which resets the code editor's caret and folding and
 * invalidates every range marker on the document (e.g. Agent CLI's review comments). Applying only
 * the changed part keeps all of that intact. Same algorithm as `minimalChange` in web/src/index.js.
 */
data class TextChange(
    val start: Int,
    val oldEnd: Int,
    val inserted: String,
) {
    companion object {
        /** The change from [old] to [new], or null if they are equal. Common prefix first, then suffix. */
        fun between(old: CharSequence, new: CharSequence): TextChange? {
            if (old.length == new.length && old.contentEquals(new)) return null
            val maxPrefix = minOf(old.length, new.length)
            var start = 0
            while (start < maxPrefix && old[start] == new[start]) start++
            var oldEnd = old.length
            var newEnd = new.length
            while (oldEnd > start && newEnd > start && old[oldEnd - 1] == new[newEnd - 1]) {
                oldEnd--
                newEnd--
            }
            return TextChange(start, oldEnd, new.subSequence(start, newEnd).toString())
        }
    }
}
