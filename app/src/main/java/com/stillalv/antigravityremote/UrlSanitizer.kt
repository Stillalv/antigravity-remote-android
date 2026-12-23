package com.stillalv.antigravityremote

import java.net.URI
import java.net.URLDecoder

object UrlSanitizer {

    private val urlPattern = Regex("""https?://[^\s"'<>`]+""", RegexOption.IGNORE_CASE)
    private val hostLikePattern = Regex("""^[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}(/.*)?$""")
    private val remoteSessionIdPattern = Regex("""/r/([a-zA-Z0-9_-]+)""")

    /**
     * Extracts and normalizes a valid HTTP/HTTPS URL from arbitrary pasted text,
     * including messy clipboard strings like "()https://antigravity.google.com/u/8/r/..."
     * or markdown links. Returns null if no valid URL can be extracted.
     */
    fun extractUrl(rawInput: String?): String? {
        if (rawInput.isNullOrBlank()) return null
        val trimmed = rawInput.trim()

        val match = urlPattern.find(trimmed)
        val candidate = if (match != null) {
            stripTrailingPunctuation(match.value)
        } else {
            val cleaned = trimmed.trim('(', ')', '[', ']', '{', '}', '"', '\'', '<', '>', ' ', '\n', '\r', '\t')
            if (hostLikePattern.matches(cleaned)) {
                "https://$cleaned"
            } else {
                return null
            }
        }

        return try {
            val uri = URI(candidate)
            val scheme = uri.scheme?.lowercase()
            if ((scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()) {
                candidate
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun stripTrailingPunctuation(raw: String): String {
        var result = raw
        while (result.isNotEmpty()) {
            val last = result.last()
            val shouldStrip = when (last) {
                ',', '.', ';', '!', '?' -> true
                ')' -> result.count { it == ')' } > result.count { it == '(' }
                ']' -> result.count { it == ']' } > result.count { it == '[' }
                '}' -> result.count { it == '}' } > result.count { it == '{' }
                '"', '\'', '>', '`' -> true
                else -> false
            }
            if (shouldStrip) {
                result = result.dropLast(1)
            } else {
                break
            }
        }
        return result
    }

    /**
     * Produces a concise human-readable label for a remote session URL.
     * Example: ".../r/5811c9d8-cf6b...?p=%3Fproject%3Doutside-of-project" -> "outside-of-project (5811c9d8)"
     */
    fun extractFriendlyLabel(url: String): String {
        return try {
            val uri = URI(url)
            val project = extractProjectName(uri.rawQuery)
            val sessionShort = remoteSessionIdPattern.find(uri.path.orEmpty())
                ?.groupValues
                ?.getOrNull(1)
                ?.take(8)

            when {
                !project.isNullOrBlank() && !sessionShort.isNullOrBlank() -> "$project ($sessionShort)"
                !project.isNullOrBlank() -> project
                !sessionShort.isNullOrBlank() -> "Remote $sessionShort"
                !uri.host.isNullOrBlank() -> uri.host
                else -> url.take(36)
            }
        } catch (_: Exception) {
            url.take(36)
        }
    }

    private fun extractProjectName(rawQuery: String?): String? {
        if (rawQuery.isNullOrBlank()) return null
        val pairs = rawQuery.split('&')
        for (pair in pairs) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val key = decodeSafe(pair.substring(0, idx))
            val value = decodeSafe(pair.substring(idx + 1))
            if (key == "project" && value.isNotBlank()) {
                return value.substringAfterLast('/').substringAfterLast('\\')
            }
            if (key == "p" && value.isNotBlank()) {
                val nested = value.trimStart('?')
                val nestedPairs = nested.split('&')
                for (np in nestedPairs) {
                    val nIdx = np.indexOf('=')
                    if (nIdx > 0 && np.substring(0, nIdx) == "project") {
                        val projectVal = decodeSafe(np.substring(nIdx + 1))
                        if (projectVal.isNotBlank()) {
                            return projectVal.substringAfterLast('/').substringAfterLast('\\')
                        }
                    }
                }
            }
        }
        return null
    }

    private fun decodeSafe(value: String): String {
        return try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }
    }

    fun isAuthHost(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return try {
            val host = URI(url).host?.lowercase() ?: return false
            host == "accounts.google.com" ||
                host == "accounts.youtube.com" ||
                host == "myaccount.google.com" ||
                host == "gds.google.com" ||
                host == "consent.google.com" ||
                host.endsWith(".accounts.google.com")
        } catch (_: Exception) {
            false
        }
    }

    fun isSameAppOrGoogleHost(url: String?, currentSessionHost: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return try {
            val host = URI(url).host?.lowercase() ?: return false
            if (!currentSessionHost.isNullOrBlank() && host == currentSessionHost.lowercase()) {
                return true
            }
            host == "google.com" ||
                host.endsWith(".google.com") ||
                host.endsWith(".googleusercontent.com") ||
                host.endsWith(".gstatic.com")
        } catch (_: Exception) {
            false
        }
    }

    fun hostOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return try {
            URI(url).host?.lowercase()
        } catch (_: Exception) {
            null
        }
    }
}
