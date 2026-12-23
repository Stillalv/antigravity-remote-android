# Antigravity Remote (Android)

Lightweight Android wrapper tool built specifically for **Antigravity Remote** (`https://antigravity.google.com/...`) sessions on mobile devices.

## Why?
Mobile browsers often reload remote sessions unexpectedly (pull-to-refresh gestures, orientation changes, background tab eviction) and make desktop-scale layouts difficult to zoom and navigate.

## Features
- **One-Tap Paste & Open**: Reads your clipboard and automatically extracts clean `https://antigravity.google.com/...` links even if wrapped in extra text or characters like `()https://...`.
- **Desktop Zoom Controls (`−` / `%` / `+` / `Fit`)**:
  - Dedicated zoom buttons right in the compact top bar and in a draggable floating mini-pill when fullscreen.
  - **Auto-Fit Desktop Mode** (default): `+` / `−` smoothly scales the virtual desktop width to fit edge-to-edge on your phone screen (like Desktop Chrome `Ctrl -` / `Ctrl +`).
  - **Fixed Canvas Mode**: Locks a desktop width (`1024px`, `1280px`, `1440px`, `1600px`) and lets you zoom/pan freely while keeping the full desktop UI layout intact.
  - Automatically guards `<meta name="viewport">` so single-page apps cannot reset your zoom.
- **No Unwanted Auto-Refresh**:
  - Pull-to-refresh disabled (`OVER_SCROLL_NEVER` + `overscroll-behavior: none`).
  - Orientation, keyboard, and window resizes never reload the WebView.
  - Background WebView timer/JS keep-alive + `RENDERER_PRIORITY_IMPORTANT` + optional foreground Keep-Alive notification service.
  - Double-back minimizes instead of destroying the active session.
- **Session Bookmarks & Share Target**:
  - Remembers recent and pinned remote links along with per-session zoom settings.
  - Supports Android Share (`ACTION_SEND`) and opening `antigravity.google.com` links directly.

## Building via GitHub Actions
Builds and signed APK releases run automatically in GitHub Actions (`.github/workflows/ci.yml` and `.github/workflows/release-apk.yml`).
