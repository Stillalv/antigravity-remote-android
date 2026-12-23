# Antigravity Remote (Android)

Dedicated Android workspace tool for **Antigravity Remote** (`https://antigravity.google.com/...`) powered by **Mozilla GeckoView 152** (the official Firefox for Android engine).

## Why GeckoView?
- Google Sign-In (`accounts.google.com`) restricts sign-ins inside standard Android System WebView.
- GeckoView runs the full official Firefox for Android engine: Google Account sign-in runs unmodified in pure Firefox Mobile mode with full cookie persistence, while Antigravity Remote sessions switch cleanly to Desktop mode with dedicated zoom controls and zero auto-refresh.

## Features
- **One-Tap Google Sign-In & Paste Link**: Sign in cleanly in Firefox engine, then tap **Paste & Open** (automatically cleans messy clipboard links like `()https://antigravity.google.com/...`).
- **Desktop Zoom Controls (`−` / `%` / `+` / `Fit`)**:
  - Compact top control bar + draggable floating mini zoom pill in fullscreen mode.
  - **Auto-Fit Desktop Mode** & **Fixed Canvas Mode** (`1024px`, `1280px`, `1440px`, `1600px`, `Mobile`) powered by an official built-in GeckoView WebExtension (excluded from Google sign-in pages).
- **No Unwanted Auto-Refresh**:
  - Pull-to-refresh disabled (`OVER_SCROLL_NEVER` + `overscroll-behavior: none`).
  - No reloads on screen rotation, keyboard, or switching apps (`KeepAliveService` foreground notification & `Keep Screen On` toggles included).
  - Double-back minimizes instead of destroying the active session.

## Building via GitHub Actions
Signed `arm64-v8a` and `armeabi-v7a` APKs are built and released automatically via `.github/workflows/release-apk.yml`.
