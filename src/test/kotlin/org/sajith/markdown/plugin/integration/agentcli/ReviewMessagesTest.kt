package org.sajith.markdown.plugin.integration.agentcli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.sajith.markdown.plugin.integration.agentcli.ReviewMessages.Open
import org.sajith.markdown.plugin.integration.agentcli.ReviewMessages.PageComment
import org.sajith.markdown.plugin.integration.agentcli.ReviewMessages.Point
import org.sajith.markdown.plugin.integration.agentcli.ReviewMessages.Selection

class ReviewMessagesTest {
    @Test
    fun `comments are sent with the field names the page reads`() {
        val json = ReviewMessages.commentsJson(listOf(PageComment("c1", "Say \"why\"", 3, 9, false), PageComment("c2", "Gone", 0, 0, true)))
        assertEquals(
            """[{"id":"c1","text":"Say \"why\"","from":3,"to":9,"orphaned":false},{"id":"c2","text":"Gone","from":0,"to":0,"orphaned":true}]""",
            json,
        )
        assertEquals("[]", ReviewMessages.commentsJson(emptyList()))
    }

    @Test
    fun `a selection is read, with fractional pixels rounded`() {
        assertEquals(Selection(4, 12, 101, 40), ReviewMessages.parseSelection("""{"from":4,"to":12,"x":100.6,"y":40.2}"""))
        assertEquals(Selection(7, 7, 0, 0), ReviewMessages.parseSelection("""{"from":7,"to":7}"""))
    }

    @Test
    fun `selections with missing, negative or reversed offsets are rejected`() {
        assertNull(ReviewMessages.parseSelection("""{"to":12}"""))
        assertNull(ReviewMessages.parseSelection("""{"from":-1,"to":3}"""))
        assertNull(ReviewMessages.parseSelection("""{"from":9,"to":3}"""))
        assertNull(ReviewMessages.parseSelection("""{"from":"4","to":12}"""))
    }

    @Test
    fun `an open request needs a comment id`() {
        assertEquals(Open("c1", 10, 20), ReviewMessages.parseOpen("""{"id":"c1","x":10,"y":20}"""))
        assertNull(ReviewMessages.parseOpen("""{"x":10,"y":20}"""))
        assertNull(ReviewMessages.parseOpen("""{"id":"","x":10,"y":20}"""))
        assertNull(ReviewMessages.parseOpen("""{"id":5}"""))
    }

    @Test
    fun `a point needs both coordinates`() {
        assertEquals(Point(5, 6), ReviewMessages.parsePoint("""{"x":5,"y":6}"""))
        assertNull(ReviewMessages.parsePoint("""{"x":5}"""))
    }

    @Test
    fun `malformed JSON and non-objects are rejected`() {
        assertNull(ReviewMessages.parseSelection("not json"))
        assertNull(ReviewMessages.parseOpen("[]"))
        assertNull(ReviewMessages.parsePoint("42"))
    }
}
