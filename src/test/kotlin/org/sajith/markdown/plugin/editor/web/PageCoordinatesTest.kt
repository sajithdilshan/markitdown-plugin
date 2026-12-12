package org.sajith.markdown.plugin.editor.web

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PageCoordinatesTest {
    @Test
    fun `at the default zoom CSS pixels equal component pixels`() {
        assertEquals(250, PageCoordinates.toComponent(250, zoomLevel = 0.0))
    }

    @Test
    fun `each zoom level scales by 1_2`() {
        assertEquals(120, PageCoordinates.toComponent(100, zoomLevel = 1.0))
        assertEquals(83, PageCoordinates.toComponent(100, zoomLevel = -1.0))
    }
}
