package org.sajith.markdown.plugin.editor.web

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Converts page positions (CSS pixels, e.g. from CodeMirror's `coordsAtPos`) to pixels of the
 * browser's Swing component. At the default zoom they are the same, since both are logical pixels
 * (HiDPI scaling happens below both). Chromium scales CSS pixels by 1.2 per zoom level.
 */
object PageCoordinates {
    private const val ZOOM_STEP = 1.2

    fun toComponent(cssPixels: Int, zoomLevel: Double): Int = (cssPixels * ZOOM_STEP.pow(zoomLevel)).roundToInt()
}
