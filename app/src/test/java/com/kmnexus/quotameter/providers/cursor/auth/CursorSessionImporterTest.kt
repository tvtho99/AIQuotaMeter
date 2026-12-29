package com.kmnexus.quotameter.providers.cursor.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CursorSessionImporterTest {
    @Test
    fun `normalizeCursorSessionCookie encodes unencoded separator and strips quotes`() {
        assertEquals(
            "user_01abc%3A%3AeyJhbGciOiJIUzI1NiJ9.payload.sig",
            normalizeCursorSessionCookie(" \"user_01abc::eyJhbGciOiJIUzI1NiJ9.payload.sig\" "),
        )
        assertEquals(
            "user_01abc%3A%3AeyJhbGciOiJIUzI1NiJ9.payload.sig",
            normalizeCursorSessionCookie("user_01abc%3A%3AeyJhbGciOiJIUzI1NiJ9.payload.sig"),
        )
    }

    @Test
    fun `normalizeCursorSessionCookie extracts value from cookie header`() {
        assertEquals(
            "user_01abc%3A%3Aheader.jwt.sig",
            normalizeCursorSessionCookie("Cookie: WorkosCursorSessionToken=user_01abc::header.jwt.sig; Path=/"),
        )
        assertEquals(
            "user_01abc%3A%3Araw.jwt.sig",
            normalizeCursorSessionCookie("WorkosCursorSessionToken=user_01abc%3A%3Araw.jwt.sig"),
        )
    }

    @Test
    fun `normalizeCursorSessionCookie rejects blank whitespace and oversized values`() {
        assertNull(normalizeCursorSessionCookie(""))
        assertNull(normalizeCursorSessionCookie("   "))
        assertNull(normalizeCursorSessionCookie("user_01abc::bad value"))
        assertNull(normalizeCursorSessionCookie("user_01abc::bad\nvalue"))
        assertNull(normalizeCursorSessionCookie("a".repeat(20_000)))
    }
}
