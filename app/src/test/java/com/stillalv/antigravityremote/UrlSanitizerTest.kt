package com.stillalv.antigravityremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlSanitizerTest {

    @Test
    fun extractsUrlPrefixedWithParentheses() {
        val raw = "()https://antigravity.google.com/u/8/r/11111111-2222-3333-4444-555555555555-v2?p=%3Fproject%3Doutside-of-project"
        assertEquals(
            "https://antigravity.google.com/u/8/r/11111111-2222-3333-4444-555555555555-v2?p=%3Fproject%3Doutside-of-project",
            UrlSanitizer.extractUrl(raw)
        )
    }

    @Test
    fun stripsTrailingMarkdownAndPunctuation() {
        val raw = "Open remote: (https://antigravity.google.com/u/0/r/abc12345?p=%3Fproject%3Ddemo)."
        assertEquals(
            "https://antigravity.google.com/u/0/r/abc12345?p=%3Fproject%3Ddemo",
            UrlSanitizer.extractUrl(raw)
        )
    }

    @Test
    fun prependsHttpsForBareHostPath() {
        val raw = "antigravity.google.com/u/8/r/test-session"
        assertEquals(
            "https://antigravity.google.com/u/8/r/test-session",
            UrlSanitizer.extractUrl(raw)
        )
    }

    @Test
    fun rejectsInvalidStrings() {
        assertNull(UrlSanitizer.extractUrl(""))
        assertNull(UrlSanitizer.extractUrl("just some random text"))
        assertNull(UrlSanitizer.extractUrl("javascript:alert(1)"))
    }

    @Test
    fun extractsFriendlyProjectAndSessionLabel() {
        val url = "https://antigravity.google.com/u/8/r/11111111-2222-3333-4444-555555555555-v2?p=%3Fproject%3Doutside-of-project"
        assertEquals("outside-of-project (11111111)", UrlSanitizer.extractFriendlyLabel(url))
    }

    @Test
    fun identifiesAuthAndSameAppHosts() {
        assertTrue(UrlSanitizer.isAuthHost("https://accounts.google.com/v3/signin/identifier"))
        assertFalse(UrlSanitizer.isAuthHost("https://antigravity.google.com/u/8/r/123"))
        assertTrue(UrlSanitizer.isSameAppOrGoogleHost("https://accounts.google.com/ServiceLogin", "antigravity.google.com"))
        assertFalse(UrlSanitizer.isSameAppOrGoogleHost("https://github.com/Stillalv", "antigravity.google.com"))
    }
}
