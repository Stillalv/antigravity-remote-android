package com.stillalv.antigravityremote

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ZoomMode {
    /**
     * Scales the virtual desktop width proportionally to zoom% so the UI always
     * fits 100% edge-to-edge on screen (similar to Desktop Chrome Ctrl- / Ctrl+).
     */
    FIT_DESKTOP,

    /**
     * Locks the virtual desktop width (e.g. 1280px / 1440px) and uses zoom +/-
     * to magnify or zoom out over the desktop canvas with free panning.
     */
    FIXED_DESKTOP
}

data class ViewportSpec(
    val layoutWidthPx: Int,
    val targetCssScale: Float,
    val minScale: Float,
    val maxScale: Float,
    val effectiveZoomPercent: Int
)

object ZoomCalculator {

    const val MIN_ZOOM_PERCENT = 20
    const val MAX_ZOOM_PERCENT = 200
    const val DEFAULT_DESKTOP_WIDTH_PX = 1280

    val ZOOM_STEPS: List<Int> = listOf(
        20, 25, 30, 35, 40, 45, 50, 55, 60, 65, 70, 75, 80, 85, 90, 95,
        100, 110, 125, 140, 150, 175, 200
    )

    val DESKTOP_WIDTH_PRESETS: List<Int> = listOf(1024, 1280, 1440, 1600)

    fun clampZoomPercent(percent: Int): Int = percent.coerceIn(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT)

    fun stepZoomIn(currentPercent: Int): Int {
        val next = ZOOM_STEPS.firstOrNull { it > currentPercent }
        return next ?: MAX_ZOOM_PERCENT
    }

    fun stepZoomOut(currentPercent: Int): Int {
        val prev = ZOOM_STEPS.lastOrNull { it < currentPercent }
        return prev ?: MIN_ZOOM_PERCENT
    }

    /**
     * Calculates the zoom percentage required so that [desktopWidthPx] fits cleanly
     * across [viewWidthDp] without horizontal overflow.
     */
    fun computeFitPercent(viewWidthDp: Float, desktopWidthPx: Int): Int {
        if (viewWidthDp <= 0f || desktopWidthPx <= 0) return 100
        val rawPercent = ((viewWidthDp / desktopWidthPx.toFloat()) * 100f).roundToInt()
        return clampZoomPercent(rawPercent)
    }

    /**
     * Computes the target viewport meta width and CSS scale for the current mode and screen size.
     */
    fun computeViewportSpec(
        mode: ZoomMode,
        zoomPercent: Int,
        desktopWidthPx: Int,
        viewWidthDp: Float
    ): ViewportSpec {
        val safeViewWidthDp = max(280f, viewWidthDp)
        val clampedZoom = clampZoomPercent(zoomPercent)
        val desiredScale = clampedZoom / 100f

        if (desktopWidthPx <= 0) {
            // Mobile / Auto mode
            val mobileWidth = safeViewWidthDp.roundToInt()
            return ViewportSpec(
                layoutWidthPx = mobileWidth,
                targetCssScale = desiredScale,
                minScale = 0.2f,
                maxScale = 4.0f,
                effectiveZoomPercent = clampedZoom
            )
        }

        return when (mode) {
            ZoomMode.FIT_DESKTOP -> {
                // Virtual desktop width adapts so content fills 100% width at the requested zoom%.
                // At 100%+, keep layout width at least mobile width and magnify visually.
                val computedWidth = if (desiredScale <= 1.0f) {
                    (safeViewWidthDp / desiredScale).roundToInt().coerceIn(360, 2560)
                } else {
                    safeViewWidthDp.roundToInt().coerceIn(320, 2560)
                }
                val fitScaleForWidth = (safeViewWidthDp / computedWidth.toFloat())
                val targetScale = if (desiredScale <= 1.0f) fitScaleForWidth else desiredScale
                val minScale = min(0.15f, fitScaleForWidth * 0.85f)
                ViewportSpec(
                    layoutWidthPx = computedWidth,
                    targetCssScale = targetScale,
                    minScale = minScale,
                    maxScale = 4.0f,
                    effectiveZoomPercent = (targetScale * 100f).roundToInt().coerceIn(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT)
                )
            }

            ZoomMode.FIXED_DESKTOP -> {
                val fixedWidth = desktopWidthPx.coerceIn(640, 2560)
                val fitScale = safeViewWidthDp / fixedWidth.toFloat()
                val clampedScale = max(fitScale, desiredScale).coerceIn(0.15f, 4.0f)
                val minScale = min(0.15f, fitScale * 0.9f)
                ViewportSpec(
                    layoutWidthPx = fixedWidth,
                    targetCssScale = clampedScale,
                    minScale = minScale,
                    maxScale = 4.0f,
                    effectiveZoomPercent = (clampedScale * 100f).roundToInt().coerceIn(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT)
                )
            }
        }
    }

    /**
     * Calculates the zoomBy multiplier needed to move from [currentCssScale] to [targetCssScale],
     * or null if the difference is negligible.
     */
    fun computeZoomFactor(currentCssScale: Float, targetCssScale: Float): Float? {
        if (currentCssScale <= 0.05f || targetCssScale <= 0.05f) return null
        val factor = targetCssScale / currentCssScale
        if (abs(factor - 1.0f) < 0.015f) return null
        return factor.coerceIn(0.1f, 10.0f)
    }
}
