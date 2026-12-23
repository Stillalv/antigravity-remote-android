package com.stillalv.antigravityremote

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.UiThread
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension

object GeckoEngineHolder {

    const val VIEWPORT_EXTENSION_ID = "ag-viewport@stillalv.antigravityremote"
    const val VIEWPORT_EXTENSION_URI = "resource://android/assets/ag_viewport/"
    const val VIEWPORT_NATIVE_APP = "agViewport"

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var runtime: GeckoRuntime? = null

    @Volatile
    private var viewportExtension: WebExtension? = null

    fun getRuntime(context: Context): GeckoRuntime {
        runtime?.let { return it }
        synchronized(this) {
            runtime?.let { return it }
            val contentBlocking = ContentBlocking.Settings.Builder()
                .antiTracking(ContentBlocking.AntiTracking.NONE)
                .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_ALL)
                .build()

            val settings = GeckoRuntimeSettings.Builder()
                .contentBlocking(contentBlocking)
                .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
                .automaticFontSizeAdjustment(false)
                .fontInflation(false)
                .forceUserScalableEnabled(false)
                .doubleTapZoomingEnabled(false)
                .inputAutoZoomEnabled(false)
                .debugLogging(false)
                .consoleOutput(false)
                .translationsOfferPopup(false)
                .webManifest(false)
                .crashPullNeverShowAgain(true)
                .javaScriptEnabled(true)
                .webFontsEnabled(true)
                .build()

            return GeckoRuntime.create(context.applicationContext, settings).also {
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
