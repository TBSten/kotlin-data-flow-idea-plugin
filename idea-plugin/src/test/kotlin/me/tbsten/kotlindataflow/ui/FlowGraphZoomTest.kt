package me.tbsten.kotlindataflow.ui

import junit.framework.TestCase

internal class FlowGraphZoomTest : TestCase() {

    fun `test zoom in walks up the levels and stops at the maximum`() {
        assertEquals(1.1f, FlowGraphZoom.zoomIn(1f))
        var zoom = FlowGraphZoom.MIN
        repeat(100) { zoom = FlowGraphZoom.zoomIn(zoom) }
        assertEquals(FlowGraphZoom.MAX, zoom)
    }

    fun `test zoom out walks down the levels and stops at the minimum`() {
        assertEquals(0.9f, FlowGraphZoom.zoomOut(1f))
        var zoom = FlowGraphZoom.MAX
        repeat(100) { zoom = FlowGraphZoom.zoomOut(zoom) }
        assertEquals(FlowGraphZoom.MIN, zoom)
    }

    fun `test a zoom between two levels moves to the next level in the pressed direction`() {
        // Fit can leave the zoom at any value, e.g. 43%.
        assertEquals(0.5f, FlowGraphZoom.zoomIn(0.43f))
        assertEquals(0.33f, FlowGraphZoom.zoomOut(0.43f))
    }

    fun `test zoom in then out returns to the start from a level`() {
        for (level in FlowGraphZoom.levels.drop(1).dropLast(1)) {
            assertEquals(level, FlowGraphZoom.zoomOut(FlowGraphZoom.zoomIn(level)))
        }
    }

    fun `test fit shrinks a large graph to the viewport and never enlarges a small one`() {
        // A 2000x400 graph in a 1000x500 viewport is limited by the width.
        assertEquals(0.5f, FlowGraphZoom.fit(contentWidth = 2000f, contentHeight = 400f, viewportWidth = 1000f, viewportHeight = 500f))
        // A 400x2000 graph is limited by the height.
        assertEquals(0.25f, FlowGraphZoom.fit(contentWidth = 400f, contentHeight = 2000f, viewportWidth = 1000f, viewportHeight = 500f))
        // A graph that already fits stays at 100%.
        assertEquals(1f, FlowGraphZoom.fit(contentWidth = 300f, contentHeight = 200f, viewportWidth = 1000f, viewportHeight = 500f))
    }

    fun `test fit is clamped to the minimum and tolerates a zero sized viewport`() {
        assertEquals(FlowGraphZoom.MIN, FlowGraphZoom.fit(contentWidth = 100000f, contentHeight = 100f, viewportWidth = 100f, viewportHeight = 100f))
        assertEquals(1f, FlowGraphZoom.fit(contentWidth = 300f, contentHeight = 200f, viewportWidth = 0f, viewportHeight = 0f))
    }

    fun `test wheel up zooms in, wheel down zooms out, and both stay in range`() {
        assertTrue(FlowGraphZoom.byWheel(1f, scrollDelta = -1f) > 1f)
        assertTrue(FlowGraphZoom.byWheel(1f, scrollDelta = 1f) < 1f)
        assertEquals(FlowGraphZoom.MAX, FlowGraphZoom.byWheel(FlowGraphZoom.MAX, scrollDelta = -50f))
        assertEquals(FlowGraphZoom.MIN, FlowGraphZoom.byWheel(FlowGraphZoom.MIN, scrollDelta = 50f))
    }

    fun `test the percent label is rounded`() {
        assertEquals("100%", FlowGraphZoom.percent(1f))
        assertEquals("67%", FlowGraphZoom.percent(0.67f))
        assertEquals("33%", FlowGraphZoom.percent(0.33f))
    }

    fun `test clamp keeps a zoom in range`() {
        assertEquals(FlowGraphZoom.MIN, FlowGraphZoom.clamp(0f))
        assertEquals(FlowGraphZoom.MAX, FlowGraphZoom.clamp(99f))
        assertEquals(1.3f, FlowGraphZoom.clamp(1.3f))
    }
}
