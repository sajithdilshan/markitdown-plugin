package org.sajith.markdown.plugin.integration.agentcli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.sajith.markdown.plugin.integration.agentcli.ReviewMessages.Anchor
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

    @Test
    fun `an anchor report needs to say whether the text is visible`() {
        assertEquals(Anchor(120, 341, true), ReviewMessages.parseAnchor("""{"x":120,"y":340.6,"visible":true}"""))
        assertEquals(Anchor(0, 0, false), ReviewMessages.parseAnchor("""{"x":0,"y":0,"visible":false}"""))
        assertNull(ReviewMessages.parseAnchor("""{"x":1,"y":2}"""))
        assertNull(ReviewMessages.parseAnchor("""{"x":1,"y":2,"visible":"yes"}"""))
    }

    @Test
    fun `follow and hold payloads`() {
        assertEquals("""{"offset":42}""", ReviewMessages.followJson(42))
        assertEquals("""{"offset":null}""", ReviewMessages.followJson(null))
        assertEquals("""{"offset":42,"id":"c1"}""", ReviewMessages.followJson(42, "c1"))
        assertEquals("""{"offset":null}""", ReviewMessages.followJson(null, "c1"))
        assertEquals("""{"hold":true}""", ReviewMessages.holdJson(true))
        assertEquals("""{"hold":false}""", ReviewMessages.holdJson(false))
    }
}
