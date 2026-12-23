package com.stillalv.antigravityremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomCalculatorTest {

    @Test
    fun computesDesktopFitPercentForPortraitAndLandscape() {
        // 412dp portrait phone fitting 1280px desktop -> ~32%
        assertEquals(32, ZoomCalculator.computeFitPercent(412f, 1280))
        // 880dp landscape phone fitting 1280px desktop -> ~69%
        assertEquals(69, ZoomCalculator.computeFitPercent(880f, 1280))
    }

    @Test
    fun zoomStepsMoveMonotonicallyWithinBounds() {
        assertEquals(35, ZoomCalculator.stepZoomIn(32))
        assertEquals(40, ZoomCalculator.stepZoomIn(35))
        assertEquals(30, ZoomCalculator.stepZoomOut(32))
        assertEquals(ZoomCalculator.MIN_ZOOM_PERCENT, ZoomCalculator.stepZoomOut(20))
        assertEquals(ZoomCalculator.MAX_ZOOM_PERCENT, ZoomCalculator.stepZoomIn(200))
    }

    @Test
    fun fitDesktopModeAdaptsVirtualWidthToZoomPercent() {
        val spec = ZoomCalculator.computeViewportSpec(
            mode = ZoomMode.FIT_DESKTOP,
            zoomPercent = 50,
            desktopWidthPx = 1280,
            viewWidthDp = 400f
        )
        assertEquals(800, spec.layoutWidthPx)
        assertEquals(0.5f, spec.targetCssScale, 0.01f)
    }

    @Test
    fun fixedDesktopModeLocksWidthAndAllowsMagnification() {
        val spec = ZoomCalculator.computeViewportSpec(
            mode = ZoomMode.FIXED_DESKTOP,
            zoomPercent = 80,
            desktopWidthPx = 1280,
            viewWidthDp = 400f
        )
        assertEquals(1280, spec.layoutWidthPx)
        assertEquals(0.8f, spec.targetCssScale, 0.01f)
    }

    @Test
    fun zoomFactorIgnoresTinyDriftAndComputesExactRatio() {
        assertNull(ZoomCalculator.computeZoomFactor(0.50f, 0.505f))
        val factor = ZoomCalculator.computeZoomFactor(0.50f, 0.75f)
        assertNotNull(factor)
        assertTrue(factor!! in 1.49f..1.51f)
    }
}
