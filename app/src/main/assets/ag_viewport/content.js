(function () {
  if (window.top !== window) return;

  let desiredViewport = null;
  let applyingViewport = false;
  let headObserver = null;
  let metaObserver = null;
  let observedMeta = null;
  let lastLayoutWidth = 0;
  let applySeq = 0;
  let relaxTimer = null;
  let nativePort = null;

  function ensureAntiOverscrollStyle(head) {
    if (!head || document.getElementById('__ag_remote_style__')) return;
    const style = document.createElement('style');
    style.id = '__ag_remote_style__';
    style.textContent =
      'html, body { overscroll-behavior: none !important; overscroll-behavior-y: none !important; -webkit-text-size-adjust: 100% !important; }' +
      ' a, button, input, textarea, select, [role="button"], [tabindex] { touch-action: manipulation; }';
    head.appendChild(style);
  }

  function clearAnyLegacyCssZoom() {
    const root = document.documentElement;
    if (root && root.style && root.style.zoom) {
      root.style.zoom = '';
    }
    if (document.body && document.body.style && document.body.style.zoom) {
      document.body.style.zoom = '';
    }
  }

  function attachObservers(head, meta) {
    if (typeof MutationObserver === 'undefined') return;

    if (!headObserver && head) {
      headObserver = new MutationObserver(function (mutations) {
        if (applyingViewport || !desiredViewport) return;
        for (let i = 0; i < mutations.length; i++) {
          const added = mutations[i].addedNodes;
          for (let j = 0; j < added.length; j++) {
            const node = added[j];
            if (node.nodeType === 1 && node.tagName === 'META' && node.getAttribute('name') === 'viewport') {
              writeViewportMeta(desiredViewport);
              return;
            }
          }
        }
      });
      // Shallow observe only direct children of <head> (zero overhead on style/text updates)
      headObserver.observe(head, { childList: true, subtree: false });
    }

    if (meta && observedMeta !== meta) {
      if (metaObserver) {
        metaObserver.disconnect();
      }
      observedMeta = meta;
      metaObserver = new MutationObserver(function () {
        if (!applyingViewport && desiredViewport && meta.getAttribute('content') !== desiredViewport) {
          writeViewportMeta(desiredViewport);
        }
      });
      metaObserver.observe(meta, { attributes: true, attributeFilter: ['content'] });
    }
  }

  function writeViewportMeta(contentStr) {
    if (!contentStr || applyingViewport) return;
    const head = document.head || document.getElementsByTagName('head')[0];
    if (!head) return;

    applyingViewport = true;
    try {
      ensureAntiOverscrollStyle(head);
      clearAnyLegacyCssZoom();

      const metas = document.querySelectorAll('meta[name="viewport"]');
      let meta = metas.length > 0 ? metas[0] : null;
      for (let i = 1; i < metas.length; i++) {
        if (metas[i].parentNode) metas[i].parentNode.removeChild(metas[i]);
      }
      if (!meta) {
        meta = document.createElement('meta');
        meta.setAttribute('name', 'viewport');
        head.appendChild(meta);
      }
      if (meta.getAttribute('content') !== contentStr) {
        meta.setAttribute('content', contentStr);
      }
      attachObservers(head, meta);
    } finally {
      applyingViewport = false;
    }
  }

  function applyConfig(cfg) {
    if (!cfg) return;
    const seq = ++applySeq;

    if (relaxTimer) {
      clearTimeout(relaxTimer);
      relaxTimer = null;
    }

    clearAnyLegacyCssZoom();

    const layoutW = Math.max(280, Math.round(Number(cfg.layoutWidthPx) || 1280));
    const targetScale = Math.max(0.15, Math.min(4.0, Number(cfg.targetCssScale) || 0.5));
    const minScale = Math.max(0.15, Math.min(targetScale, Number(cfg.minScale) || 0.15));
    const maxScale = Math.max(targetScale, Number(cfg.maxScale) || 4.0);
    const desktopWidthPx = Number(cfg.desktopWidthPx) || 0;

    const widthPart = desktopWidthPx <= 0 ? 'width=device-width' : 'width=' + layoutW;
    const scaleFixed = targetScale.toFixed(4);

    // Phase 1: Momentarily clamp min/max scale to targetScale so Gecko's native
    // hardware APZ engine snaps cleanly to the exact zoom factor with 100% accurate
    // touch hit-testing and zero CSS zoom distortion.
    const snappedViewport =
      widthPart +
      ', initial-scale=' +
      scaleFixed +
      ', minimum-scale=' +
      scaleFixed +
      ', maximum-scale=' +
      scaleFixed +
      ', user-scalable=no';

    // Phase 2: Relax min/max scale so user can pinch-to-zoom freely afterward.
    const relaxedViewport =
      widthPart +
      ', initial-scale=' +
      scaleFixed +
      ', minimum-scale=' +
      minScale.toFixed(4) +
      ', maximum-scale=' +
      maxScale.toFixed(2) +
      ', user-scalable=yes';

    desiredViewport = snappedViewport;
    writeViewportMeta(snappedViewport);

    if (layoutW !== lastLayoutWidth) {
      lastLayoutWidth = layoutW;
      try {
        window.dispatchEvent(new Event('resize'));
      } catch (e) {}
    }

    relaxTimer = setTimeout(function () {
      relaxTimer = null;
      if (seq !== applySeq) return;
      desiredViewport = relaxedViewport;
      writeViewportMeta(relaxedViewport);
    }, 180);
  }

  let pinchReportTimer = null;
  let lastReportedVw = 0;
  if (window.visualViewport) {
    window.visualViewport.addEventListener('resize', function () {
      if (relaxTimer) return; // Ignore during programmatic APZ snap
      if (pinchReportTimer) clearTimeout(pinchReportTimer);
      pinchReportTimer = setTimeout(function () {
        if (!nativePort || !window.visualViewport) return;
        const vw = window.visualViewport.width;
        if (vw > 50 && Math.abs(vw - lastReportedVw) > 16) {
          lastReportedVw = vw;
          try {
            nativePort.postMessage({ type: 'viewportMetric', visibleWidth: vw });
          } catch (e) {}
        }
      }, 220);
    });
  }

  document.addEventListener('DOMContentLoaded', function () {
    clearAnyLegacyCssZoom();
    if (desiredViewport) {
      writeViewportMeta(desiredViewport);
    } else {
      ensureAntiOverscrollStyle(document.head);
    }
  });

  try {
    nativePort = browser.runtime.connectNative('agViewport');
    nativePort.onMessage.addListener(function (msg) {
      if (msg && msg.type === 'apply') {
        applyConfig(msg);
      }
    });
    nativePort.postMessage({ type: 'ready', url: location.href });
  } catch (e) {
    // Ignore if native messaging port is unavailable
  }
})();
