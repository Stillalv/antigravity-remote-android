(function () {
  if (window.top !== window) return;

  function injectLightweightStyles() {
    const head = document.head || document.getElementsByTagName('head')[0];
    if (!head || document.getElementById('__ag_remote_style__')) return;
    const style = document.createElement('style');
    style.id = '__ag_remote_style__';
    style.textContent =
      'html, body { overscroll-behavior: none !important; overscroll-behavior-y: none !important; }' +
      ' a, button, input, textarea, select, [role="button"], [tabindex] { touch-action: manipulation; }';
    head.appendChild(style);
  }

  injectLightweightStyles();
  document.addEventListener('DOMContentLoaded', injectLightweightStyles, { once: true });
})();
