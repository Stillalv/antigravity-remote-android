package com.stillalv.antigravityremote

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.UiThread
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import kotlin.math.roundToInt

object GeckoEngineHolder {

    const val VIEWPORT_EXTENSION_ID = "ag-viewport@stillalv.antigravityremote"
    const val VIEWPORT_EXTENSION_URI = "resource://android/assets/ag_viewport/"

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var runtime: GeckoRuntime? = null

    @Volatile
    private var viewportExtension: WebExtension? = null

    @Volatile
    var appliedDpiZoomPercent: Int = 100
        private set

    fun getRuntime(context: Context): GeckoRuntime {
        runtime?.let { return it }
        synchronized(this) {
            runtime?.let { return it }
            val appCtx = context.applicationContext
            val store = SessionStore(appCtx)
            val zoomPercent = store.dpiZoomPercent
            appliedDpiZoomPercent = zoomPercent

            val contentBlocking = ContentBlocking.Settings.Builder()
                .antiTracking(ContentBlocking.AntiTracking.NONE)
                .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_ALL)
                .build()

            val builder = GeckoRuntimeSettings.Builder()
                .contentBlocking(contentBlocking)
                .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
                .automaticFontSizeAdjustment(false)
                .fontInflation(false)
                .forceUserScalableEnabled(true)
                .doubleTapZoomingEnabled(false)
                .inputAutoZoomEnabled(false)
                .debugLogging(false)
                .consoleOutput(false)
                .translationsOfferPopup(false)
                .webManifest(false)
                .crashPullNeverShowAgain(true)
                .javaScriptEnabled(true)
                .webFontsEnabled(true)

            // True Native DPI Scaling: changes Gecko's CSS-to-physical pixel ratio while
            // keeping APZ zoom & visualViewport.scale at exactly 1.0 (100% pixel-accurate touch
            // and native 100% typing/render latency across the entire viewport).
            if (zoomPercent != 100) {
                val dm = appCtx.resources.displayMetrics
                val factor = zoomPercent / 100f
                val overrideDensity = (dm.density * factor).coerceIn(0.60f, dm.density * 2.0f)
                val overrideDpi = (dm.densityDpi * factor).roundToInt().coerceIn(96, 640)
                builder.displayDensityOverride(overrideDensity)
                builder.displayDpiOverride(overrideDpi)
            }

            return GeckoRuntime.create(appCtx, builder.build()).also {
                runtime = it
            }
        }
    }

    @UiThread
    fun ensureViewportExtension(
        context: Context,
        onReady: (WebExtension) -> Unit
    ) {
        viewportExtension?.let {
            onReady(it)
            return
        }
        val rt = getRuntime(context)
        val controller = rt.webExtensionController
        controller
            .ensureBuiltIn(VIEWPORT_EXTENSION_URI, VIEWPORT_EXTENSION_ID)
            .accept(
                { ext ->
                    if (ext != null) {
                        viewportExtension = ext
                        mainHandler.post { onReady(ext) }
                    }
                },
                { _ ->
                    mainHandler.post {
                        controller
                            .installBuiltIn(VIEWPORT_EXTENSION_URI)
                            .accept({ ext ->
                                if (ext != null) {
                                    viewportExtension = ext
                                    mainHandler.post { onReady(ext) }
                                }
                            }, { _ -> })
                    }
                }
            )
    }
}
