package com.stillalv.antigravityremote

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.http.SslError
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.ChipGroup
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.stillalv.antigravityremote.databinding.ActivityMainBinding
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sessionStore: SessionStore

    private var webView: WebView? = null
    private var popupDialog: Dialog? = null

    private var currentUrl: String? = null
    private var currentSessionHost: String? = null
    private var currentLabel: String = ""

    private var currentDesktopWidthPx: Int = ZoomCalculator.DEFAULT_DESKTOP_WIDTH_PX
    private var currentZoomMode: ZoomMode = ZoomMode.FIT_DESKTOP
    private var currentZoomPercent: Int = 50
    private var autoFitLocked: Boolean = true
    private var zoomGeneration: Long = 0L
    private var isProgrammaticZoom: Boolean = false
    private var lastBackPressMs: Long = 0L

    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback
        filePathCallback = null
        if (callback == null) return@registerForActivityResult

        val uris: Array<Uri>? = if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            when {
                data?.clipData != null -> {
                    val clip = data.clipData!!
                    Array(clip.itemCount) { idx -> clip.getItemAt(idx).uri }
                }
                data?.data != null -> arrayOf(data.data!!)
                else -> null
            }
        } else {
            null
        }
        callback.onReceiveValue(uris)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Foreground service works even if notification is muted; start if toggled on.
        if (sessionStore.foregroundServiceEnabled) {
            KeepAliveService.start(this, currentLabel)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sessionStore = SessionStore(this)
        currentDesktopWidthPx = sessionStore.defaultDesktopWidthPx
        currentZoomMode = sessionStore.defaultZoomMode

        setupWindowInsets()
        setupToolbarControls()
        setupWelcomeOverlay()
        setupFloatingPill()
        setupBackNavigation()

        applyOrientationSetting()
        applyKeepScreenOnFlag()
        applyToolbarCollapsedState(sessionStore.toolbarCollapsed)

        createAndAttachWebView()

        if (sessionStore.foregroundServiceEnabled) {
            KeepAliveService.start(this, currentLabel)
        }

        val incomingUrl = extractUrlFromIntent(intent)
        val initialUrl = incomingUrl ?: sessionStore.lastUrl
        if (!initialUrl.isNullOrBlank()) {
            binding.root.post {
                openSessionUrl(initialUrl, persist = true)
            }
        } else {
            showWelcomeOverlay()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val incomingUrl = extractUrlFromIntent(intent)
        if (!incomingUrl.isNullOrBlank()) {
            openSessionUrl(incomingUrl, persist = true)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Never reload WebView on orientation, keyboard, or resize changes.
        // Instead, re-sync desktop fit after the container settles into its new width.
        binding.webViewContainer.postDelayed({
            if (currentUrl != null && !UrlSanitizer.isAuthHost(webView?.url)) {
                if (autoFitLocked && currentDesktopWidthPx > 0) {
                    currentZoomPercent = ZoomCalculator.computeFitPercent(
                        getWebViewWidthDp(),
                        currentDesktopWidthPx
                    )
                }
                applyViewportAndZoom()
            }
            clampFloatingPillPosition()
        }, 120L)
    }

    override fun onResume() {
        super.onResume()
        webView?.onResume()
        webView?.resumeTimers()
        refreshWelcomeSessionsList()
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        if (!sessionStore.keepAliveInBackground) {
            webView?.onPause()
            webView?.pauseTimers()
        }
        super.onPause()
    }

    override fun onDestroy() {
        popupDialog?.dismiss()
        popupDialog = null
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        webView?.let { wv ->
            binding.webViewContainer.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        webView = null
        super.onDestroy()
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun setupToolbarControls() {
        binding.btnSessionLink.setOnClickListener { showLinksAndSessionsSheet() }
        binding.btnZoomOut.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            stepZoomOut()
        }
        binding.btnZoomIn.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            stepZoomIn()
        }
        binding.btnZoomPercent.setOnClickListener { showZoomControlsSheet() }
        binding.btnFitDesktop.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            snapToDesktopFit(showFeedback = true)
        }
        binding.btnToggleFullscreen.setOnClickListener {
            val nextCollapsed = !sessionStore.toolbarCollapsed
            sessionStore.toolbarCollapsed = nextCollapsed
            applyToolbarCollapsedState(nextCollapsed)
        }
        binding.btnMenu.setOnClickListener { anchor -> showOverflowMenu(anchor) }
    }

    private fun setupWelcomeOverlay() {
        syncWelcomeDesktopChips()

        binding.welcomeDesktopChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val width = when (checkedIds.firstOrNull()) {
                R.id.chipWelcome1024 -> 1024
                R.id.chipWelcome1440 -> 1440
                R.id.chipWelcome1600 -> 1600
                else -> 1280
            }
            currentDesktopWidthPx = width
            sessionStore.defaultDesktopWidthPx = width
        }

        binding.etWelcomeUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                openRawInputUrl(binding.etWelcomeUrl.text?.toString())
                true
            } else {
                false
            }
        }

        binding.btnWelcomePasteOpen.setOnClickListener {
            pasteFromClipboardAndOpen()
        }

        binding.btnWelcomeOpen.setOnClickListener {
            openRawInputUrl(binding.etWelcomeUrl.text?.toString())
        }

        refreshWelcomeSessionsList()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupFloatingPill() {
        binding.btnFloatZoomOut.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            stepZoomOut()
        }
        binding.btnFloatZoomIn.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            stepZoomIn()
        }
        binding.btnFloatZoomPercent.setOnClickListener { showZoomControlsSheet() }
        binding.btnFloatFit.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            snapToDesktopFit(showFeedback = true)
        }
        binding.btnFloatExpandBar.setOnClickListener {
            sessionStore.toolbarCollapsed = false
            applyToolbarCollapsedState(false)
        }

        var downRawX = 0f
        var downRawY = 0f
        var startTransX = 0f
        var startTransY = 0f

        binding.floatingDragHandle.setOnTouchListener { _, event ->
            val pill = binding.floatingZoomPill
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startTransX = pill.translationX
                    startTransY = pill.translationY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    pill.translationX = startTransX + (event.rawX - downRawX)
                    pill.translationY = startTransY + (event.rawY - downRawY)
                    clampFloatingPillPosition()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    clampFloatingPillPosition()
                    true
                }
                else -> false
            }
        }
    }

    private fun clampFloatingPillPosition() {
        val container = binding.contentFrame
        val pill = binding.floatingZoomPill
        if (container.width <= 0 || pill.width <= 0) return

        val minX = -pill.left.toFloat() + dpToPx(6f)
        val maxX = (container.width - pill.right).toFloat() - dpToPx(6f)
        val minY = -pill.top.toFloat() + dpToPx(6f)
        val maxY = (container.height - pill.bottom).toFloat() - dpToPx(6f)

        if (minX <= maxX) {
            pill.translationX = pill.translationX.coerceIn(minX, maxX)
        }
        if (minY <= maxY) {
            pill.translationY = pill.translationY.coerceIn(minY, maxY)
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (popupDialog?.isShowing == true) {
                    popupDialog?.dismiss()
                    return
                }
                if (binding.welcomeOverlay.isVisible) {
                    if (currentUrl != null) {
                        binding.welcomeOverlay.isVisible = false
                        updateToolbarStatus()
                    } else {
                        moveTaskToBack(true)
                    }
                    return
                }
                val wv = webView
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (now - lastBackPressMs < 2000L) {
                    // Minimize instead of finish() so WebView session stays alive without reloading
                    moveTaskToBack(true)
                } else {
                    lastBackPressMs = now
                    Toast.makeText(
                        this@MainActivity,
                        R.string.toast_back_to_minimize,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createAndAttachWebView() {
        webView?.let { old ->
            binding.webViewContainer.removeView(old)
            old.destroy()
        }

        val wv = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            overScrollMode = View.OVER_SCROLL_NEVER
            isHorizontalScrollBarEnabled = true
            isVerticalScrollBarEnabled = true
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_root))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        }

        configureWebSettings(wv.settings, sessionStore.desktopUserAgentEnabled)

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUrl = request?.url?.toString() ?: return false
                if (!targetUrl.startsWith("http://") && !targetUrl.startsWith("https://")) {
                    return runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
                        true
                    }.getOrDefault(true)
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                binding.progressBar.isVisible = true
                binding.progressBar.progress = 12
                if (!url.isNullOrBlank()) {
                    updateToolbarStatus()
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                binding.progressBar.isVisible = false
                CookieManager.getInstance().flush()
                if (view == null || url.isNullOrBlank()) return

                if (UrlSanitizer.isAuthHost(url)) {
                    // Keep Google sign-in comfortable and readable unless user manually zooms
                    view.evaluateJavascript(DesktopViewportBridge.buildAntiOverscrollOnlyJs(), null)
                } else {
                    if (autoFitLocked && currentDesktopWidthPx > 0) {
                        currentZoomPercent = ZoomCalculator.computeFitPercent(
                            getWebViewWidthDp(),
                            currentDesktopWidthPx
                        )
                    }
                    applyViewportAndZoom()
                }
                updateToolbarStatus()
            }

            override fun onScaleChanged(view: WebView?, oldScale: Float, newScale: Float) {
                if (isProgrammaticZoom) return
                val density = resources.displayMetrics.density.coerceAtLeast(1f)
                val cssPercent = ((newScale / density) * 100f).roundToInt()
                if (cssPercent in ZoomCalculator.MIN_ZOOM_PERCENT..ZoomCalculator.MAX_ZOOM_PERCENT) {
                    if (abs(cssPercent - currentZoomPercent) >= 2) {
                        currentZoomPercent = cssPercent
                        autoFitLocked = false
                        updateZoomReadout()
                    }
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                handler?.cancel()
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                val restoreUrl = currentUrl ?: view?.url
                createAndAttachWebView()
                if (!restoreUrl.isNullOrBlank()) {
                    webView?.loadUrl(restoreUrl)
                }
                Toast.makeText(
                    this@MainActivity,
                    R.string.toast_renderer_recovered,
                    Toast.LENGTH_SHORT
                ).show()
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.progressBar.isVisible = newProgress in 1..99
                binding.progressBar.progress = newProgress
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                val cleanTitle = title?.trim().orEmpty()
                val activeUrl = currentUrl
                if (cleanTitle.isNotBlank() &&
                    !activeUrl.isNullOrBlank() &&
                    !UrlSanitizer.isAuthHost(view?.url) &&
                    !cleanTitle.startsWith("http")
                ) {
                    // Keep friendly project label if title is generic "Antigravity"
                    if (!cleanTitle.equals("Antigravity", ignoreCase = true)) {
                        currentLabel = cleanTitle
                        sessionStore.updateSessionLabel(activeUrl, cleanTitle)
                        updateToolbarStatus()
                    }
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                return try {
                    val chooserIntent = fileChooserParams?.createIntent()
                        ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                    fileChooserLauncher.launch(chooserIntent)
                    true
                } catch (_: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                request ?: return
                val allowed = request.resources.filter { res ->
                    res == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                }.toTypedArray()
                if (allowed.isNotEmpty()) {
                    request.grant(allowed)
                } else {
                    request.deny()
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                showPopupWebViewDialog(transport, resultMsg)
                return true
            }
        }

        wv.setDownloadListener(DownloadListener { url, _, _, _, _ ->
            if (!url.isNullOrBlank()) {
                openInCustomTab(url)
            }
        })

        binding.webViewContainer.addView(wv)
        webView = wv
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebSettings(settings: WebSettings, useDesktopUa: Boolean) {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.textZoom = 100
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(true)
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = false
        settings.allowContentAccess = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.userAgentString = buildUserAgent(useDesktopUa)
    }

    private fun buildUserAgent(desktopMode: Boolean): String {
        val defaultUa = WebSettings.getDefaultUserAgent(this)
        val chromeVersion = Regex("Chrome/([0-9.]+)")
            .find(defaultUa)
            ?.groupValues
            ?.getOrNull(1)
            ?: "131.0.0.0"

        return if (desktopMode) {
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVersion Safari/537.36"
        } else {
            defaultUa.replace("; wv)", ")")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showPopupWebViewDialog(transport: WebView.WebViewTransport, resultMsg: Message) {
        popupDialog?.dismiss()

        val dialog = Dialog(this, android.R.style.Theme_Material_NoActionBar)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_root))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_toolbar))
            setPadding(dpToPx(14f).toInt(), dpToPx(10f).toInt(), dpToPx(8f).toInt(), dpToPx(10f).toInt())
        }
        val titleTv = TextView(this).apply {
            text = getString(R.string.popup_dialog_title)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.btn_close)
            isAllCaps = false
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(titleTv)
        header.addView(closeBtn)

        val childWebView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        configureWebSettings(childWebView.settings, sessionStore.desktopUserAgentEnabled)
        CookieManager.getInstance().setAcceptThirdPartyCookies(childWebView, true)

        childWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (!UrlSanitizer.isSameAppOrGoogleHost(url, currentSessionHost)) {
                    openInCustomTab(url)
                    dialog.dismiss()
                    return true
                }
                return false
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                handler?.cancel()
            }
        }
        childWebView.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView?) {
                dialog.dismiss()
            }
        }

        root.addView(header)
        root.addView(childWebView)
        dialog.setContentView(root)
        dialog.setOnDismissListener {
            childWebView.stopLoading()
            childWebView.destroy()
            if (popupDialog === dialog) {
                popupDialog = null
            }
        }
        dialog.show()
        popupDialog = dialog

        transport.webView = childWebView
        resultMsg.sendToTarget()
    }

    private fun openRawInputUrl(raw: String?) {
        val clean = UrlSanitizer.extractUrl(raw)
        if (clean == null) {
            Toast.makeText(this, R.string.toast_invalid_url, Toast.LENGTH_LONG).show()
            return
        }
        openSessionUrl(clean, persist = true)
    }

    private fun pasteFromClipboardAndOpen(): Boolean {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(this)
            ?.toString()

        if (text.isNullOrBlank()) {
            Toast.makeText(this, R.string.toast_clipboard_empty, Toast.LENGTH_SHORT).show()
            return false
        }

        val clean = UrlSanitizer.extractUrl(text)
        if (clean == null) {
            binding.etWelcomeUrl.setText(text)
            Toast.makeText(this, R.string.toast_invalid_url, Toast.LENGTH_LONG).show()
            return false
        }

        binding.etWelcomeUrl.setText(clean)
        openSessionUrl(clean, persist = true)
        return true
    }

    private fun openSessionUrl(url: String, persist: Boolean) {
        val existing = sessionStore.findSession(url)
        currentUrl = url
        currentSessionHost = UrlSanitizer.hostOf(url)
        currentLabel = existing?.label ?: UrlSanitizer.extractFriendlyLabel(url)
        currentDesktopWidthPx = existing?.desktopWidthPx ?: sessionStore.defaultDesktopWidthPx
        currentZoomMode = existing?.zoomMode ?: sessionStore.defaultZoomMode

        val viewWidthDp = getWebViewWidthDp()
        if (existing != null && existing.zoomPercent > 0) {
            currentZoomPercent = ZoomCalculator.clampZoomPercent(existing.zoomPercent)
            autoFitLocked = false
        } else {
            currentZoomPercent = if (currentDesktopWidthPx > 0) {
                ZoomCalculator.computeFitPercent(viewWidthDp, currentDesktopWidthPx)
            } else {
                100
            }
            autoFitLocked = true
        }

        if (persist) {
            sessionStore.lastUrl = url
            sessionStore.upsertSession(
                SessionEntry(
                    url = url,
                    label = currentLabel,
                    desktopWidthPx = currentDesktopWidthPx,
                    zoomPercent = if (autoFitLocked) 0 else currentZoomPercent,
                    zoomMode = currentZoomMode,
                    pinned = existing?.pinned ?: false
                )
            )
        }

        binding.welcomeOverlay.isVisible = false
        updateToolbarStatus()
        updateZoomReadout()

        if (webView == null) {
            createAndAttachWebView()
        }
        webView?.setInitialScale(0)
        webView?.loadUrl(url)

        if (sessionStore.foregroundServiceEnabled) {
            KeepAliveService.start(this, currentLabel)
        }
    }

    private fun stepZoomIn() {
        autoFitLocked = false
        currentZoomPercent = ZoomCalculator.stepZoomIn(currentZoomPercent)
        persistCurrentZoom()
        applyViewportAndZoom()
    }

    private fun stepZoomOut() {
        autoFitLocked = false
        currentZoomPercent = ZoomCalculator.stepZoomOut(currentZoomPercent)
        persistCurrentZoom()
        applyViewportAndZoom()
    }

    private fun snapToDesktopFit(showFeedback: Boolean) {
        if (currentDesktopWidthPx <= 0) {
            currentDesktopWidthPx = ZoomCalculator.DEFAULT_DESKTOP_WIDTH_PX
        }
        autoFitLocked = true
        currentZoomPercent = ZoomCalculator.computeFitPercent(
            getWebViewWidthDp(),
            currentDesktopWidthPx
        )
        persistCurrentZoom()
        applyViewportAndZoom()
        if (showFeedback) {
            Toast.makeText(
                this,
                getString(R.string.toast_zoom_fit, currentDesktopWidthPx, currentZoomPercent),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun setManualZoomPercent(percent: Int) {
        autoFitLocked = false
        currentZoomPercent = ZoomCalculator.clampZoomPercent(percent)
        persistCurrentZoom()
        applyViewportAndZoom()
    }

    private fun persistCurrentZoom() {
        val activeUrl = currentUrl ?: return
        sessionStore.updateSessionZoom(
            url = activeUrl,
            zoomPercent = if (autoFitLocked) 0 else currentZoomPercent,
            zoomMode = currentZoomMode,
            desktopWidthPx = currentDesktopWidthPx
        )
    }

    private fun applyViewportAndZoom() {
        val wv = webView ?: return
        val viewWidthDp = getWebViewWidthDp()
        val spec = ZoomCalculator.computeViewportSpec(
            mode = currentZoomMode,
            zoomPercent = currentZoomPercent,
            desktopWidthPx = currentDesktopWidthPx,
            viewWidthDp = viewWidthDp
        )
        currentZoomPercent = spec.effectiveZoomPercent
        updateZoomReadout()

        val gen = ++zoomGeneration
        wv.evaluateJavascript(DesktopViewportBridge.buildApplyViewportJs(spec)) {
            syncVisualScale(wv, spec, viewWidthDp, gen, delayMs = 70L)
            syncVisualScale(wv, spec, viewWidthDp, gen, delayMs = 240L)
        }
    }

    private fun syncVisualScale(
        wv: WebView,
        spec: ViewportSpec,
        viewWidthDp: Float,
        generation: Long,
        delayMs: Long
    ) {
        wv.postDelayed({
            if (generation != zoomGeneration || webView !== wv) return@postDelayed
            wv.evaluateJavascript(DesktopViewportBridge.buildMeasureVisibleWidthJs()) { raw ->
                if (generation != zoomGeneration || webView !== wv) return@evaluateJavascript
                val visibleCssWidth = raw?.trim()?.trim('"')?.toFloatOrNull() ?: return@evaluateJavascript
                if (visibleCssWidth <= 50f) return@evaluateJavascript

                val actualCssScale = viewWidthDp / visibleCssWidth
                val factor = ZoomCalculator.computeZoomFactor(actualCssScale, spec.targetCssScale)
                if (factor != null) {
                    isProgrammaticZoom = true
                    try {
                        wv.zoomBy(factor)
                    } finally {
                        wv.postDelayed({ isProgrammaticZoom = false }, 120L)
                    }
                }
            }
        }, delayMs)
    }

    private fun showZoomControlsSheet() {
        val sheet = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_zoom_controls, null)
        sheet.setContentView(view)

        val tvReadout = view.findViewById<TextView>(R.id.tvZoomSheetReadout)
        val btnOut = view.findViewById<ImageButton>(R.id.btnSheetZoomOut)
        val btnIn = view.findViewById<ImageButton>(R.id.btnSheetZoomIn)
        val slider = view.findViewById<Slider>(R.id.sliderZoom)
        val btnFit = view.findViewById<MaterialButton>(R.id.btnSheetFitDesktop)
        val btnReset = view.findViewById<MaterialButton>(R.id.btnSheetReset100)
        val widthChips = view.findViewById<ChipGroup>(R.id.sheetWidthChipGroup)
        val modeGroup = view.findViewById<MaterialButtonToggleGroup>(R.id.toggleZoomMode)
        val tvModeDesc = view.findViewById<TextView>(R.id.tvZoomModeDesc)
        val orientGroup = view.findViewById<MaterialButtonToggleGroup>(R.id.toggleOrientation)

        var suppressSlider = false

        fun refreshSheetUi() {
            val viewWidthDp = getWebViewWidthDp()
            val spec = ZoomCalculator.computeViewportSpec(
                currentZoomMode,
                currentZoomPercent,
                currentDesktopWidthPx,
                viewWidthDp
            )
            tvReadout.text = if (currentDesktopWidthPx > 0) {
                getString(R.string.zoom_summary_fmt, currentZoomPercent, spec.layoutWidthPx)
            } else {
                getString(R.string.zoom_summary_mobile_fmt, currentZoomPercent)
            }
            suppressSlider = true
            slider.value = currentZoomPercent
                .coerceIn(ZoomCalculator.MIN_ZOOM_PERCENT, ZoomCalculator.MAX_ZOOM_PERCENT)
                .toFloat()
            suppressSlider = false

            tvModeDesc.text = if (currentZoomMode == ZoomMode.FIT_DESKTOP) {
                getString(R.string.desc_mode_fit_desktop)
            } else {
                getString(R.string.desc_mode_fixed_canvas)
            }
        }

        val initialWidthChip = when (currentDesktopWidthPx) {
            1024 -> R.id.chipWidth1024
            1280 -> R.id.chipWidth1280
            1440 -> R.id.chipWidth1440
            1600 -> R.id.chipWidth1600
            else -> R.id.chipWidthMobile
        }
        widthChips.check(initialWidthChip)

        modeGroup.check(
            if (currentZoomMode == ZoomMode.FIT_DESKTOP) R.id.btnModeFitDesktop
            else R.id.btnModeFixedCanvas
        )

        orientGroup.check(
            when (sessionStore.orientationMode) {
                OrientationMode.PORTRAIT -> R.id.btnOrientPortrait
                OrientationMode.LANDSCAPE -> R.id.btnOrientLandscape
                OrientationMode.AUTO -> R.id.btnOrientAuto
            }
        )

        refreshSheetUi()

        btnOut.setOnClickListener {
            stepZoomOut()
            refreshSheetUi()
        }
        btnIn.setOnClickListener {
            stepZoomIn()
            refreshSheetUi()
        }
        slider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !suppressSlider) {
                setManualZoomPercent(value.roundToInt())
                refreshSheetUi()
            }
        }
        btnFit.setOnClickListener {
            snapToDesktopFit(showFeedback = false)
            refreshSheetUi()
        }
        btnReset.setOnClickListener {
            setManualZoomPercent(100)
            refreshSheetUi()
        }

        widthChips.setOnCheckedStateChangeListener { _, checkedIds ->
            val selectedWidth = when (checkedIds.firstOrNull()) {
                R.id.chipWidth1024 -> 1024
                R.id.chipWidth1280 -> 1280
                R.id.chipWidth1440 -> 1440
                R.id.chipWidth1600 -> 1600
                R.id.chipWidthMobile -> 0
                else -> currentDesktopWidthPx
            }
            currentDesktopWidthPx = selectedWidth
            sessionStore.defaultDesktopWidthPx = selectedWidth
            if (selectedWidth > 0) {
                snapToDesktopFit(showFeedback = false)
            } else {
                setManualZoomPercent(100)
            }
            refreshSheetUi()
        }

        modeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val nextMode = if (checkedId == R.id.btnModeFitDesktop) {
                ZoomMode.FIT_DESKTOP
            } else {
                ZoomMode.FIXED_DESKTOP
            }
            currentZoomMode = nextMode
            sessionStore.defaultZoomMode = nextMode
            persistCurrentZoom()
            applyViewportAndZoom()
            refreshSheetUi()
        }

        orientGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            sessionStore.orientationMode = when (checkedId) {
                R.id.btnOrientPortrait -> OrientationMode.PORTRAIT
                R.id.btnOrientLandscape -> OrientationMode.LANDSCAPE
                else -> OrientationMode.AUTO
            }
            applyOrientationSetting()
        }

        sheet.show()
    }

    private fun showLinksAndSessionsSheet() {
        val sheet = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_link_sessions, null)
        sheet.setContentView(view)

        val etUrl = view.findViewById<TextInputEditText>(R.id.etSheetUrl)
        val btnPasteOpen = view.findViewById<MaterialButton>(R.id.btnSheetPasteOpen)
        val btnOpen = view.findViewById<MaterialButton>(R.id.btnSheetOpenUrl)
        val btnCopyCurrent = view.findViewById<MaterialButton>(R.id.btnSheetCopyCurrent)
        val container = view.findViewById<LinearLayout>(R.id.sheetSessionsContainer)
        val tvEmpty = view.findViewById<TextView>(R.id.tvSheetEmptySessions)

        val active = webView?.url ?: currentUrl
        if (!active.isNullOrBlank()) {
            etUrl.setText(active)
        }
        btnCopyCurrent.isVisible = !active.isNullOrBlank()

        fun populateList() {
            populateSessionsInto(
                container = container,
                emptyView = tvEmpty,
                onSelect = { entry ->
                    sheet.dismiss()
                    openSessionUrl(entry.url, persist = true)
                },
                onChanged = {
                    populateList()
                    refreshWelcomeSessionsList()
                }
            )
        }

        populateList()

        etUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                val clean = UrlSanitizer.extractUrl(etUrl.text?.toString())
                if (clean != null) {
                    sheet.dismiss()
                    openSessionUrl(clean, persist = true)
                } else {
                    Toast.makeText(this, R.string.toast_invalid_url, Toast.LENGTH_LONG).show()
                }
                true
            } else {
                false
            }
        }

        btnPasteOpen.setOnClickListener {
            if (pasteFromClipboardAndOpen()) {
                sheet.dismiss()
            }
        }

        btnOpen.setOnClickListener {
            val clean = UrlSanitizer.extractUrl(etUrl.text?.toString())
            if (clean != null) {
                sheet.dismiss()
                openSessionUrl(clean, persist = true)
            } else {
                Toast.makeText(this, R.string.toast_invalid_url, Toast.LENGTH_LONG).show()
            }
        }

        btnCopyCurrent.setOnClickListener {
            copyCurrentUrlToClipboard()
        }

        sheet.show()
    }

    private fun showOverflowMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        val menu = popup.menu

        menu.add(0, MENU_RELOAD, 1, R.string.menu_reload)
        menu.add(0, MENU_PASTE_NEW, 2, R.string.menu_paste_new)
        menu.add(0, MENU_DESKTOP_UA, 3, R.string.menu_desktop_ua).apply {
            isCheckable = true
            isChecked = sessionStore.desktopUserAgentEnabled
        }
        menu.add(0, MENU_KEEP_ALIVE_BG, 4, R.string.menu_keep_alive_bg).apply {
            isCheckable = true
            isChecked = sessionStore.keepAliveInBackground
        }
        menu.add(0, MENU_KEEP_ALIVE_FG, 5, R.string.menu_keep_alive_fg).apply {
            isCheckable = true
            isChecked = sessionStore.foregroundServiceEnabled
        }
        menu.add(0, MENU_KEEP_SCREEN_ON, 6, R.string.menu_keep_screen_on).apply {
            isCheckable = true
            isChecked = sessionStore.keepScreenOn
        }
        menu.add(0, MENU_COPY_URL, 7, R.string.menu_copy_url)
        menu.add(0, MENU_OPEN_BROWSER, 8, R.string.menu_open_browser)
        menu.add(0, MENU_HOME, 9, R.string.menu_home)

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_RELOAD -> {
                    val active = webView?.url ?: currentUrl
                    if (!active.isNullOrBlank()) {
                        Toast.makeText(this, R.string.toast_reloading, Toast.LENGTH_SHORT).show()
                        webView?.reload()
                    }
                    true
                }
                MENU_PASTE_NEW -> {
                    showLinksAndSessionsSheet()
                    true
                }
                MENU_DESKTOP_UA -> {
                    val next = !sessionStore.desktopUserAgentEnabled
                    sessionStore.desktopUserAgentEnabled = next
                    webView?.settings?.userAgentString = buildUserAgent(next)
                    Toast.makeText(this, R.string.toast_ua_switched, Toast.LENGTH_SHORT).show()
                    true
                }
                MENU_KEEP_ALIVE_BG -> {
                    sessionStore.keepAliveInBackground = !sessionStore.keepAliveInBackground
                    true
                }
                MENU_KEEP_ALIVE_FG -> {
                    toggleForegroundKeepAlive()
                    true
                }
                MENU_KEEP_SCREEN_ON -> {
                    sessionStore.keepScreenOn = !sessionStore.keepScreenOn
                    applyKeepScreenOnFlag()
                    true
                }
                MENU_COPY_URL -> {
                    copyCurrentUrlToClipboard()
                    true
                }
                MENU_OPEN_BROWSER -> {
                    val active = webView?.url ?: currentUrl
                    if (!active.isNullOrBlank()) {
                        openInCustomTab(active)
                    }
                    true
                }
                MENU_HOME -> {
                    showWelcomeOverlay()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun toggleForegroundKeepAlive() {
        val next = !sessionStore.foregroundServiceEnabled
        sessionStore.foregroundServiceEnabled = next
        if (next) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                KeepAliveService.start(this, currentLabel)
            }
            Toast.makeText(this, R.string.toast_keep_alive_started, Toast.LENGTH_SHORT).show()
        } else {
            KeepAliveService.stop(this)
            Toast.makeText(this, R.string.toast_keep_alive_stopped, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showWelcomeOverlay() {
        binding.welcomeOverlay.isVisible = true
        syncWelcomeDesktopChips()
        refreshWelcomeSessionsList()
        if (sessionStore.toolbarCollapsed) {
            applyToolbarCollapsedState(false)
        }
    }

    private fun syncWelcomeDesktopChips() {
        val chipId = when (currentDesktopWidthPx) {
            1024 -> R.id.chipWelcome1024
            1440 -> R.id.chipWelcome1440
            1600 -> R.id.chipWelcome1600
            else -> R.id.chipWelcome1280
        }
        binding.welcomeDesktopChipGroup.check(chipId)
    }

    private fun refreshWelcomeSessionsList() {
        populateSessionsInto(
            container = binding.welcomeSessionsContainer,
            emptyView = binding.tvWelcomeEmptySessions,
            onSelect = { entry -> openSessionUrl(entry.url, persist = true) },
            onChanged = { refreshWelcomeSessionsList() }
        )
    }

    private fun populateSessionsInto(
        container: LinearLayout,
        emptyView: TextView,
        onSelect: (SessionEntry) -> Unit,
        onChanged: () -> Unit
    ) {
        container.removeAllViews()
        val sessions = sessionStore.getSessions()
        emptyView.isVisible = sessions.isEmpty()

        val inflater = LayoutInflater.from(this)
        val pinnedTint = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_primary))
        val unpinnedTint = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.text_muted))

        for (entry in sessions) {
            val row = inflater.inflate(R.layout.item_session_row, container, false)
            val tvTitle = row.findViewById<TextView>(R.id.tvRowTitle)
            val tvUrl = row.findViewById<TextView>(R.id.tvRowUrl)
            val btnPin = row.findViewById<ImageButton>(R.id.btnRowPin)
            val btnDelete = row.findViewById<ImageButton>(R.id.btnRowDelete)

            tvTitle.text = entry.label
            tvUrl.text = entry.url
            btnPin.imageTintList = if (entry.pinned) pinnedTint else unpinnedTint

            row.setOnClickListener { onSelect(entry) }
            btnPin.setOnClickListener {
                sessionStore.togglePin(entry.url)
                onChanged()
            }
            btnDelete.setOnClickListener {
                sessionStore.deleteSession(entry.url)
                onChanged()
            }
            container.addView(row)
        }
    }

    private fun applyToolbarCollapsedState(collapsed: Boolean) {
        val shouldHideBar = collapsed && !binding.welcomeOverlay.isVisible
        binding.topToolbar.isVisible = !shouldHideBar
        binding.floatingZoomPill.isVisible = shouldHideBar
        if (shouldHideBar) {
            binding.floatingZoomPill.post { clampFloatingPillPosition() }
        }
    }

    private fun applyKeepScreenOnFlag() {
        if (sessionStore.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun applyOrientationSetting() {
        requestedOrientation = when (sessionStore.orientationMode) {
            OrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            OrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            OrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun updateToolbarStatus() {
        val active = currentUrl
        if (active.isNullOrBlank()) {
            binding.tvSessionLabel.text = getString(R.string.label_no_session)
            binding.statusDot.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.status_idle)
            )
        } else {
            binding.tvSessionLabel.text = currentLabel.ifBlank { UrlSanitizer.extractFriendlyLabel(active) }
            binding.statusDot.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.status_live)
            )
        }
    }

    private fun updateZoomReadout() {
        val text = "${currentZoomPercent}%"
        binding.btnZoomPercent.text = text
        binding.btnFloatZoomPercent.text = text
    }

    private fun copyCurrentUrlToClipboard() {
        val active = webView?.url ?: currentUrl
        if (active.isNullOrBlank()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Antigravity Remote URL", active))
        Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show()
    }

    private fun openInCustomTab(url: String) {
        try {
            val customTabs = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            customTabs.launchUrl(this, Uri.parse(url))
        } catch (_: Exception) {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        }
    }

    private fun extractUrlFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> UrlSanitizer.extractUrl(intent.dataString)
            Intent.ACTION_SEND -> UrlSanitizer.extractUrl(intent.getStringExtra(Intent.EXTRA_TEXT))
            else -> null
        }
    }

    private fun getWebViewWidthDp(): Float {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val px = binding.webViewContainer.width.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels
        return px / density
    }

    private fun dpToPx(dp: Float): Float = dp * resources.displayMetrics.density

    companion object {
        private const val MENU_RELOAD = 1
        private const val MENU_PASTE_NEW = 2
        private const val MENU_DESKTOP_UA = 3
        private const val MENU_KEEP_ALIVE_BG = 4
        private const val MENU_KEEP_ALIVE_FG = 5
        private const val MENU_KEEP_SCREEN_ON = 6
        private const val MENU_COPY_URL = 7
        private const val MENU_OPEN_BROWSER = 8
        private const val MENU_HOME = 9
    }
}
