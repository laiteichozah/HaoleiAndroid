package org.marareih.haolei.quicklookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupPlacerTest {
    // A 1080x2340 phone with a 100px status bar and a 130px navigation bar.
    private val phone = ScreenArea(1080, 2340, insetTop = 100, insetBottom = 130)
    private val margin = 24

    private fun placer(position: PopupPosition) = PopupPlacer(position, margin)

    private fun inside(p: PopupPlacer, area: ScreenArea, w: Int, h: Int) {
        assertTrue("x=${p.x} left", p.x >= area.insetLeft)
        assertTrue("y=${p.y} top", p.y >= area.insetTop)
        assertTrue("right edge ${p.x + w}", p.x + w <= area.width - area.insetRight)
        assertTrue("bottom edge ${p.y + h}", p.y + h <= area.height - area.insetBottom)
    }

    @Test fun `bottom position sits above the navigation bar and is centred`() {
        val p = placer(PopupPosition.BOTTOM)
        p.update(phone, 960, 500)
        assertEquals(60, p.x)
        assertEquals(2340 - 130 - 24 - 500, p.y)
        inside(p, phone, 960, 500)
    }

    @Test fun `top position sits below the status bar`() {
        val p = placer(PopupPosition.TOP)
        p.update(phone, 960, 500)
        assertEquals(100 + 24, p.y)
    }

    @Test fun `middle position is vertically centred in the usable area`() {
        val p = placer(PopupPosition.MIDDLE)
        p.update(phone, 960, 500)
        assertEquals(100 + (2110 - 500) / 2, p.y)
    }

    @Test fun `a bottom popup grows upwards when it expands`() {
        val p = placer(PopupPosition.BOTTOM)
        p.update(phone, 960, 500)
        val bottomBefore = p.y + 500
        p.update(phone, 960, 900)
        assertEquals(bottomBefore, p.y + 900)
    }

    @Test fun `dragging moves it and keeps it on screen`() {
        val p = placer(PopupPosition.BOTTOM)
        p.update(phone, 960, 500)
        p.dragBy(-5_000f, -5_000f, phone, 960, 500)
        assertEquals(phone.insetLeft + margin, p.x)
        assertEquals(phone.insetTop + margin, p.y)
        p.dragBy(9_000f, 9_000f, phone, 960, 500)
        inside(p, phone, 960, 500)
        assertEquals(phone.width - phone.insetRight - margin - 960, p.x)
    }

    @Test fun `a dragged popup stays where it was put when it grows`() {
        val p = placer(PopupPosition.BOTTOM)
        p.update(phone, 960, 500)
        p.dragBy(0f, -800f, phone, 960, 500)
        val y = p.y
        p.update(phone, 960, 700) // taller, but there is room: no jump back to the bottom
        assertEquals(y, p.y)
    }

    @Test fun `a dragged popup is pulled back inside after it grows past the edge`() {
        val p = placer(PopupPosition.TOP)
        p.update(phone, 960, 400)
        p.dragBy(0f, 1_300f, phone, 960, 400)
        p.update(phone, 960, 1_200)
        inside(p, phone, 960, 1_200)
    }

    @Test fun `rotating re-centres an undragged popup in the new area`() {
        val p = placer(PopupPosition.BOTTOM)
        p.update(phone, 960, 500)
        val landscape = ScreenArea(2340, 1080, insetTop = 60, insetLeft = 0, insetRight = 130, insetBottom = 0)
        val width = PopupPlacer.widthFor(landscape, margin, maxWidthPx = 1_100)
        assertEquals(1_100, width)
        p.update(landscape, width, 500)
        inside(p, landscape, width, 500)
    }

    @Test fun `rotating pulls a dragged popup back into the new area`() {
        val p = placer(PopupPosition.BOTTOM)
        p.update(phone, 960, 500)
        p.dragBy(0f, 0f, phone, 960, 500)
        val landscape = ScreenArea(2340, 1080, insetTop = 60, insetRight = 130)
        p.update(landscape, 960, 500)
        inside(p, landscape, 960, 500)
    }

    @Test fun `the popup is narrower than the screen on a phone and capped on a tablet`() {
        assertEquals(1080 - 2 * margin, PopupPlacer.widthFor(phone, margin, maxWidthPx = 5_000))
        val tablet = ScreenArea(2560, 1600)
        assertEquals(1_100, PopupPlacer.widthFor(tablet, margin, maxWidthPx = 1_100))
    }

    @Test fun `a popup larger than the area is pinned to the corner instead of crashing`() {
        val tiny = ScreenArea(300, 400, insetTop = 20, insetBottom = 20)
        val p = placer(PopupPosition.BOTTOM)
        p.update(tiny, 500, 900)
        assertEquals(tiny.insetLeft, p.x)
        assertEquals(tiny.insetTop, p.y)
    }

    @Test fun `display cutouts on the sides are respected`() {
        val notch = ScreenArea(2340, 1080, insetLeft = 130, insetRight = 130)
        val p = placer(PopupPosition.MIDDLE)
        val width = PopupPlacer.widthFor(notch, margin, 2_000)
        p.update(notch, width, 400)
        inside(p, notch, width, 400)
    }
}
