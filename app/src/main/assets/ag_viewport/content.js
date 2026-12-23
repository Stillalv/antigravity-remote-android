(function () {
  if (window.top !== window) return;

  let desiredViewport = null;
  let applyingViewport = false;
  let viewportObserver = null;
  let lastConfig = null;
  let applySeq = 0;

  function ensureAntiOverscrollStyle(head) {
    if (!head || document.getElementById('__ag_remote_style__')) return;
    const style = document.createElement('style');
    style.id = '__ag_remote_style__';
    style.textContent =
      'html, body { overscroll-behavior: none !important; overscroll-behavior-y: none !important; -webkit-text-size-adjust: 100% !important; }';
    head.appendChild(style);
  }

  function applyViewportMetaNow() {
    if (!desiredViewport || applyingViewport) return;
    const head = document.head || document.getElementsByTagName('head')[0];
    if (!head) return;

    applyingViewport = true;
    try {
      ensureAntiOverscrollStyle(head);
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
      if (meta.getAttribute('content') !== desiredViewport) {
        meta.setAttribute('content', desiredViewport);
      }

      if (!viewportObserver && typeof MutationObserver !== 'undefined') {
        viewportObserver = new MutationObserver(function () {
          applyViewportMetaNow();
        });
        viewportObserver.observe(head, {
          childList: true,
          subtree: true,
          attributes: true,
          attributeFilter: ['content']
        });
      }
    } finally {
      applyingViewport = false;
    }
  }

  function applyConfig(cfg) {
    if (!cfg) return;
    lastConfig = cfg;
    const seq = ++applySeq;

    const layoutW = Number(cfg.layoutWidthPx) || 1280;
    const targetScale = Number(cfg.targetCssScale) || 0.5;
    const minScale = Number(cfg.minScale) || 0.15;
    const maxScale = Number(cfg.maxScale) || 4.0;
    const zoomPercent = Number(cfg.zoomPercent) || 50;
    const fitPercent = Number(cfg.fitPercent) || 50;
    const desktopWidthPx = Number(cfg.desktopWidthPx) || 0;
    const mode = cfg.mode || 'FIT_DESKTOP';

    desiredViewport =
      'width=' +
      layoutW +
      ', initial-scale=' +
      targetScale.toFixed(4) +
      ', minimum-scale=' +
      minScale.toFixed(4) +
      ', maximum-scale=' +
      maxScale.toFixed(2) +
      ', user-scalable=yes';

    applyViewportMetaNow();

    const root = document.documentElement;
    if (root) {
      if (desktopWidthPx <= 0) {
        root.style.zoom = zoomPercent !== 100 ? (zoomPercent / 100).toFixed(4) : '';
      } else if (mode === 'FIXED_DESKTOP') {
        const ratio = fitPercent > 0 ? zoomPercent / fitPercent : 1.0;
        root.style.zoom = Math.abs(ratio - 1.0) > 0.02 ? Math.max(0.25, Math.min(4.0, ratio)).toFixed(4) : '';
      } else {
        root.style.zoom = '';
        if (zoomPercent > 100) {
          root.style.zoom = (zoomPercent / 100).toFixed(4);
        } else {
          requestAnimationFrame(function () {
            requestAnimationFrame(function () {
              if (seq !== applySeq || !document.documentElement) return;
              const vv = window.visualViewport;
              const visibleW = vv && vv.width > 0 ? vv.width : 0;
              if (visibleW > 100 && layoutW > 100) {
                const diff = Math.abs(visibleW - layoutW) / layoutW;
                if (diff > 0.06) {
                  const comp = Math.max(0.25, Math.min(4.0, visibleW / layoutW));
                  document.documentElement.style.zoom = comp.toFixed(4);
                }
              }
            });
          });
        }
      }
    }

    try {
      window.dispatchEvent(new Event('resize'));
    } catch (e) {}
  }

  document.addEventListener('DOMContentLoaded', function () {
    if (lastConfig) {
      applyConfig(lastConfig);
    } else {
      ensureAntiOverscrollStyle(document.head);
    }
  });

  try {
    const port = browser.runtime.connectNative('agViewport');
    port.onMessage.addListener(function (msg) {
      if (msg && msg.type === 'apply') {
        applyConfig(msg);
      }
    });
    port.postMessage({ type: 'ready', url: location.href });
  } catch (e) {
    // Ignore if native messaging port is unavailable
  }
})();
