package org.sajith.markdown.plugin.editor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NavigationOffsetTest {
    private val text = "first\nsecond line\n\nlast"

    @Test
    fun `an explicit offset wins and is clamped to the text`() {
        assertEquals(7, NavigationOffset.of(text, offset = 7, line = 3, column = 0))
        assertEquals(text.length, NavigationOffset.of(text, offset = 999, line = -1, column = -1))
    }

    @Test
    fun `line and column give the offset within that line`() {
        assertEquals(0, NavigationOffset.of(text, offset = -1, line = 0, column = 0))
        assertEquals(13, NavigationOffset.of(text, offset = -1, line = 1, column = 7))
        assertEquals(18, NavigationOffset.of(text, offset = -1, line = 2, column = 0))
        assertEquals(21, NavigationOffset.of(text, offset = -1, line = 3, column = 2))
    }

    @Test
    fun `a column past the line end stops at the line end`() {
        assertEquals(5, NavigationOffset.of(text, offset = -1, line = 0, column = 50))
        assertEquals(18, NavigationOffset.of(text, offset = -1, line = 2, column = 5))
        assertEquals(0, NavigationOffset.of(text, offset = -1, line = 0, column = -3))
    }

    @Test
    fun `a line past the end goes to the start of the last line`() {
        assertEquals(19, NavigationOffset.of(text, offset = -1, line = 10, column = 0))
    }

    @Test
    fun `no offset and no line means no target`() {
        assertNull(NavigationOffset.of(text, offset = -1, line = -1, column = 0))
    }
}
