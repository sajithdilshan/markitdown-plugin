package org.sajith.markdown.plugin.editor.web

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PageMessageTest {
    @Test
    fun `type and payload are read, the payload kept as JSON`() {
        val message = PageMessage.parse("""{"type":"review:open","payload":{"id":"c1","x":10,"y":20}}""")
        assertEquals(PageMessage("review:open", """{"id":"c1","x":10,"y":20}"""), message)
    }

    @Test
    fun `array and primitive payloads are kept too`() {
        assertEquals("[1,2]", PageMessage.parse("""{"type":"t","payload":[1,2]}""")?.payload)
        assertEquals("\"text\"", PageMessage.parse("""{"type":"t","payload":"text"}""")?.payload)
    }

    @Test
    fun `a missing or null payload becomes an empty object`() {
        assertEquals("{}", PageMessage.parse("""{"type":"t"}""")?.payload)
        assertEquals("{}", PageMessage.parse("""{"type":"t","payload":null}""")?.payload)
    }

    @Test
    fun `messages without a usable type are rejected`() {
        assertNull(PageMessage.parse("""{"payload":{}}"""))
        assertNull(PageMessage.parse("""{"type":"","payload":{}}"""))
        assertNull(PageMessage.parse("""{"type":42}"""))
        assertNull(PageMessage.parse("""{"type":{"a":1}}"""))
    }

    @Test
    fun `malformed JSON and non-objects are rejected`() {
        assertNull(PageMessage.parse("not json {"))
        assertNull(PageMessage.parse("[1,2,3]"))
        assertNull(PageMessage.parse(""))
    }
}
