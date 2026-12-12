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

    @Test
    fun `the measured component to viewport ratio converts page pixels`() {
        assertEquals(300, PageCoordinates.toComponent(300, componentSize = 1000, viewportSize = 1000))
        assertEquals(150, PageCoordinates.toComponent(300, componentSize = 500, viewportSize = 1000))
        assertEquals(375, PageCoordinates.toComponent(300, componentSize = 1250, viewportSize = 1000))
    }

    @Test
    fun `unknown sizes give no result, so the zoom formula is used instead`() {
        assertEquals(null, PageCoordinates.toComponent(300, componentSize = 0, viewportSize = 1000))
        assertEquals(null, PageCoordinates.toComponent(300, componentSize = 1000, viewportSize = 0))
    }
}
