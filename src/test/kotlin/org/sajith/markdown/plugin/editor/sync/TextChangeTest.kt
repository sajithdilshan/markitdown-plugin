package org.sajith.markdown.plugin.editor.sync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TextChangeTest {
    /** Applies [change] to [old], as Document.replaceString does. */
    private fun apply(old: String, change: TextChange): String =
        old.substring(0, change.start) + change.inserted + old.substring(change.oldEnd)

    private fun assertRoundTrip(old: String, new: String) {
        val change = TextChange.between(old, new)
        if (old == new) assertNull(change) else assertEquals(new, apply(old, change!!))
    }

    @Test
    fun `equal texts need no change`() {
        assertNull(TextChange.between("same", "same"))
        assertNull(TextChange.between("", ""))
    }

    @Test
    fun `an insert replaces nothing`() {
        assertEquals(TextChange(2, 2, "red "), TextChange.between("a ball", "a red ball"))
    }

    @Test
    fun `a delete inserts nothing`() {
        assertEquals(TextChange(2, 6, ""), TextChange.between("a red ball", "a ball"))
    }

    @Test
    fun `a replacement covers only the changed part`() {
        assertEquals(TextChange(2, 5, "blue"), TextChange.between("a red ball", "a blue ball"))
    }

    @Test
    fun `repeated characters at the edit point still give a correct change`() {
        assertEquals(TextChange(3, 3, "a"), TextChange.between("aaa", "aaaa"))
        assertRoundTrip("abab", "ab")
        assertRoundTrip("xxyxx", "xxyyxx")
    }

    @Test
    fun `changes at the start, the end and of the whole text`() {
        assertEquals(TextChange(0, 0, "# "), TextChange.between("Title", "# Title"))
        assertEquals(TextChange(5, 5, "\n"), TextChange.between("Title", "Title\n"))
        assertEquals(TextChange(0, 3, "xyz"), TextChange.between("abc", "xyz"))
        assertEquals(TextChange(0, 0, "new"), TextChange.between("", "new"))
        assertEquals(TextChange(0, 3, ""), TextChange.between("old", ""))
    }
}
