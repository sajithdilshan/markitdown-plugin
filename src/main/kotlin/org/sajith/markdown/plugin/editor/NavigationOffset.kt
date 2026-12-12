package org.sajith.markdown.plugin.editor

/**
 * Turns the target of an IDE navigation request (an `OpenFileDescriptor`) into a text offset.
 *
 * A descriptor carries either an offset or a 0-based line and column (e.g. Agent CLI's Go to
 * Comment uses line and column). Values outside the text are clamped, because the file may have
 * changed since the target was recorded. Pure, so it can be tested without a Document.
 */
object NavigationOffset {
    /** Offset for [offset] if it's set (>= 0), else for [line]/[column] (column clamped to the line); null if neither is set. */
    fun of(text: CharSequence, offset: Int, line: Int, column: Int): Int? {
        if (offset >= 0) return minOf(offset, text.length)
        if (line < 0) return null
        var lineStart = 0
        repeat(line) {
            val next = text.indexOf('\n', lineStart)
            if (next < 0) return lineStart // fewer lines than requested: start of the last line
            lineStart = next + 1
        }
        val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
        return lineStart + column.coerceIn(0, lineEnd - lineStart)
    }
}
