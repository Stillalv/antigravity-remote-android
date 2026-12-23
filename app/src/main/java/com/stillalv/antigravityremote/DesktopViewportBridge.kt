package com.stillalv.antigravityremote

import java.util.Locale

object DesktopViewportBridge {

    /**
     * Generates idempotent JavaScript that enforces the chosen desktop viewport width and
     * zoom range, disables pull-to-refresh overscroll glow/bounce, guards against SPAs
     * resetting <meta name="viewport">, and notifies resize listeners immediately.
     */
    fun buildApplyViewportJs(spec: ViewportSpec): String {
        val content = String.format(
            Locale.US,
            "width=%d, initial-scale=%.4f, minimum-scale=%.4f, maximum-scale=%.2f, user-scalable=yes",
            spec.layoutWidthPx,
            spec.targetCssScale,
            spec.minScale,
            spec.maxScale
        )
        return """
            (function() {
              try {
                var head = document.head || document.getElementsByTagName('head')[0];
                if (!head) return;

                if (!document.getElementById('__ag_remote_style__')) {
                  var style = document.createElement('style');
                  style.id = '__ag_remote_style__';
                  style.textContent = 'html, body { overscroll-behavior: none !important; overscroll-behavior-y: none !important; -webkit-text-size-adjust: 100% !important; }';
                  head.appendChild(style);
                }

                window.__agDesiredViewport = '$content';

                function applyMeta() {
                  if (window.__agApplyingViewport) return;
                  window.__agApplyingViewport = true;
                  try {
                    var metas = document.querySelectorAll('meta[name="viewport"]');
                    var meta = metas.length > 0 ? metas[0] : null;
                    for (var i = 1; i < metas.length; i++) {
                      metas[i].parentNode && metas[i].parentNode.removeChild(metas[i]);
                    }
                    if (!meta) {
                      meta = document.createElement('meta');
                      meta.setAttribute('name', 'viewport');
                      head.appendChild(meta);
                    }
                    if (meta.getAttribute('content') !== window.__agDesiredViewport) {
                      meta.setAttribute('content', window.__agDesiredViewport);
                    }
                  } finally {
                    window.__agApplyingViewport = false;
                  }
                }

                applyMeta();

                if (!window.__agViewportObserver && typeof MutationObserver !== 'undefined') {
                  window.__agViewportObserver = new MutationObserver(function() {
                    applyMeta();
                  });
                  window.__agViewportObserver.observe(head, {
                    childList: true,
                    subtree: true,
                    attributes: true,
                    attributeFilter: ['content']
                  });
                }

                window.dispatchEvent(new Event('resize'));
              } catch (e) {}
            })();
        """.trimIndent()
    }

    /**
     * Injects only the anti-overscroll style (used on auth pages where we leave
     * default mobile viewport sizing intact unless the user manually zooms).
     */
    fun buildAntiOverscrollOnlyJs(): String {
        return """
            (function() {
              try {
                var head = document.head || document.getElementsByTagName('head')[0];
                if (!head || document.getElementById('__ag_remote_style__')) return;
                var style = document.createElement('style');
                style.id = '__ag_remote_style__';
                style.textContent = 'html, body { overscroll-behavior: none !important; overscroll-behavior-y: none !important; }';
                head.appendChild(style);
              } catch (e) {}
            })();
        """.trimIndent()
    }

    /**
     * Returns the visible viewport width in CSS pixels so Kotlin can compute exact
     * currentCssScale = viewWidthDp / visibleCssWidth before calling webView.zoomBy().
     */
    fun buildMeasureVisibleWidthJs(): String {
        return """
            (function() {
              try {
                if (window.visualViewport && window.visualViewport.width > 0) {
                  return window.visualViewport.width;
                }
                return document.documentElement.clientWidth || window.innerWidth || 0;
              } catch (e) {
                return 0;
              }
            })();
        """.trimIndent()
    }
}
