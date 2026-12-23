package com.stillalv.antigravityremote

import android.annotation.SuppressLint
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class OrientationMode {
    AUTO,
    PORTRAIT,
    LANDSCAPE
}

data class SessionEntry(
    val url: String,
    val label: String,
    val desktopWidthPx: Int = ZoomCalculator.DEFAULT_DESKTOP_WIDTH_PX,
    val zoomPercent: Int = 0, // 0 = auto fit to desktop width
    val zoomMode: ZoomMode = ZoomMode.FIT_DESKTOP,
    val pinned: Boolean = false,
    val lastUsedMs: Long = System.currentTimeMillis()
)

class SessionStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var lastUrl: String?
        get() = prefs.getString(KEY_LAST_URL, null)
        set(value) = prefs.edit().putString(KEY_LAST_URL, value).apply()

    @SuppressLint("ApplySharedPref")
    fun saveLastUrlSync(url: String?) {
        prefs.edit().putString(KEY_LAST_URL, url).commit()
    }

    var dpiZoomPercent: Int
        get() = prefs.getInt(KEY_DPI_ZOOM_PERCENT, DEFAULT_DPI_ZOOM_PERCENT)
            .coerceIn(ZoomCalculator.MIN_ZOOM_PERCENT, ZoomCalculator.MAX_ZOOM_PERCENT)
        @SuppressLint("ApplySharedPref")
        set(value) {
            prefs.edit()
                .putInt(KEY_DPI_ZOOM_PERCENT, ZoomCalculator.clampZoomPercent(value))
                .commit()
        }

    var desktopUserAgentEnabled: Boolean
        get() = prefs.getBoolean(KEY_DESKTOP_UA, true)
        set(value) = prefs.edit().putBoolean(KEY_DESKTOP_UA, value).apply()

    var keepAliveInBackground: Boolean
        get() = prefs.getBoolean(KEY_KEEP_ALIVE_BG, true)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_ALIVE_BG, value).apply()

    var foregroundServiceEnabled: Boolean
        get() = prefs.getBoolean(KEY_FG_SERVICE, false)
        set(value) = prefs.edit().putBoolean(KEY_FG_SERVICE, value).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, value).apply()

    var toolbarCollapsed: Boolean
        get() = prefs.getBoolean(KEY_TOOLBAR_COLLAPSED, false)
        set(value) = prefs.edit().putBoolean(KEY_TOOLBAR_COLLAPSED, value).apply()

    var defaultDesktopWidthPx: Int
        get() = prefs.getInt(KEY_DEFAULT_DESKTOP_WIDTH, ZoomCalculator.DEFAULT_DESKTOP_WIDTH_PX)
        set(value) = prefs.edit().putInt(KEY_DEFAULT_DESKTOP_WIDTH, value).apply()

    var defaultZoomMode: ZoomMode
        get() = runCatching {
            ZoomMode.valueOf(prefs.getString(KEY_DEFAULT_ZOOM_MODE, ZoomMode.FIT_DESKTOP.name) ?: ZoomMode.FIT_DESKTOP.name)
        }.getOrDefault(ZoomMode.FIT_DESKTOP)
        set(value) = prefs.edit().putString(KEY_DEFAULT_ZOOM_MODE, value.name).apply()

    var orientationMode: OrientationMode
        get() = runCatching {
            OrientationMode.valueOf(prefs.getString(KEY_ORIENTATION_MODE, OrientationMode.AUTO.name) ?: OrientationMode.AUTO.name)
        }.getOrDefault(OrientationMode.AUTO)
        set(value) = prefs.edit().putString(KEY_ORIENTATION_MODE, value.name).apply()

    fun getSessions(): List<SessionEntry> {
        val raw = prefs.getString(KEY_SESSIONS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "")
                    if (url.isBlank()) continue
                    val mode = runCatching {
                        ZoomMode.valueOf(obj.optString("zoomMode", ZoomMode.FIT_DESKTOP.name))
                    }.getOrDefault(ZoomMode.FIT_DESKTOP)
                    add(
                        SessionEntry(
                            url = url,
                            label = obj.optString("label", UrlSanitizer.extractFriendlyLabel(url)),
                            desktopWidthPx = obj.optInt("desktopWidthPx", ZoomCalculator.DEFAULT_DESKTOP_WIDTH_PX),
                            zoomPercent = obj.optInt("zoomPercent", 0),
                            zoomMode = mode,
                            pinned = obj.optBoolean("pinned", false),
                            lastUsedMs = obj.optLong("lastUsedMs", 0L)
                        )
                    )
                }
            }.sortedWith(compareByDescending<SessionEntry> { it.pinned }.thenByDescending { it.lastUsedMs })
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun findSession(url: String): SessionEntry? {
        return getSessions().firstOrNull { it.url == url }
    }

    fun upsertSession(entry: SessionEntry) {
        val current = getSessions().toMutableList()
        val existingIdx = current.indexOfFirst { it.url == entry.url }
        if (existingIdx >= 0) {
            val existing = current[existingIdx]
            current[existingIdx] = entry.copy(
                pinned = existing.pinned || entry.pinned,
                lastUsedMs = System.currentTimeMillis()
            )
        } else {
            current.add(0, entry.copy(lastUsedMs = System.currentTimeMillis()))
        }
        saveSessions(current.take(MAX_SESSIONS))
    }

    fun updateSessionZoom(url: String, zoomPercent: Int, zoomMode: ZoomMode, desktopWidthPx: Int) {
        val current = getSessions().toMutableList()
        val idx = current.indexOfFirst { it.url == url }
        if (idx >= 0) {
            current[idx] = current[idx].copy(
                zoomPercent = zoomPercent,
                zoomMode = zoomMode,
                desktopWidthPx = desktopWidthPx,
                lastUsedMs = System.currentTimeMillis()
            )
            saveSessions(current)
        }
    }

    fun updateSessionLabel(url: String, label: String) {
        if (label.isBlank()) return
        val current = getSessions().toMutableList()
        val idx = current.indexOfFirst { it.url == url }
        if (idx >= 0) {
            current[idx] = current[idx].copy(label = label.take(64))
            saveSessions(current)
        }
    }

    fun togglePin(url: String) {
        val current = getSessions().toMutableList()
        val idx = current.indexOfFirst { it.url == url }
        if (idx >= 0) {
            current[idx] = current[idx].copy(pinned = !current[idx].pinned)
            saveSessions(current)
        }
    }

    fun deleteSession(url: String) {
        val filtered = getSessions().filterNot { it.url == url }
        saveSessions(filtered)
        if (lastUrl == url) {
            lastUrl = filtered.firstOrNull()?.url
        }
    }

    private fun saveSessions(sessions: List<SessionEntry>) {
        val sorted = sessions
            .sortedWith(compareByDescending<SessionEntry> { it.pinned }.thenByDescending { it.lastUsedMs })
            .take(MAX_SESSIONS)
        val arr = JSONArray()
        for (s in sorted) {
            arr.put(
                JSONObject().apply {
                    put("url", s.url)
                    put("label", s.label)
                    put("desktopWidthPx", s.desktopWidthPx)
                    put("zoomPercent", s.zoomPercent)
                    put("zoomMode", s.zoomMode.name)
                    put("pinned", s.pinned)
                    put("lastUsedMs", s.lastUsedMs)
                }
            )
        }
        prefs.edit().putString(KEY_SESSIONS_JSON, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "antigravity_remote_prefs"
        private const val MAX_SESSIONS = 25
        private const val KEY_LAST_URL = "last_url"
        private const val KEY_DESKTOP_UA = "desktop_ua"
        private const val KEY_KEEP_ALIVE_BG = "keep_alive_bg"
        private const val KEY_FG_SERVICE = "fg_service"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_TOOLBAR_COLLAPSED = "toolbar_collapsed"
        private const val KEY_DEFAULT_DESKTOP_WIDTH = "default_desktop_width"
        private const val KEY_DEFAULT_ZOOM_MODE = "default_zoom_mode"
        private const val KEY_ORIENTATION_MODE = "orientation_mode"
        private const val KEY_SESSIONS_JSON = "sessions_json"
        private const val KEY_DPI_ZOOM_PERCENT = "dpi_zoom_percent"
        private const val DEFAULT_DPI_ZOOM_PERCENT = 50
    }
}
