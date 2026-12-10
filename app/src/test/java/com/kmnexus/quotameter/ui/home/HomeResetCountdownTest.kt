package com.kmnexus.quotameter.ui.home

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeResetCountdownTest {
    private val now = Instant.parse("2026-12-10T10:00:00Z")

    @Test
    fun `null resetAt renders unavailable placeholder`() {
        assertEquals("--:--:--", formatResetCountdown(resetAt = null, now = now))
        assertEquals("N/A", formatResetCountdown(resetAt = null, now = now, unavailableText = "N/A"))
    }

    @Test
    fun `past or current resetAt clamps to zero`() {
        assertEquals("00:00:00", formatResetCountdown(resetAt = now, now = now))
        assertEquals("00:00:00", formatResetCountdown(resetAt = now.minusSeconds(42), now = now))
    }

    @Test
    fun `sub-day remaining renders HH MM SS`() {
        val resetAt = now.plusSeconds(4 * 3600L + 5 * 60L + 9L)
        assertEquals("04:05:09", formatResetCountdown(resetAt = resetAt, now = now))
    }

    @Test
    fun `just under 24 hours stays HH MM SS`() {
        val resetAt = now.plusSeconds(23 * 3600L + 59 * 60L + 59L)
        assertEquals("23:59:59", formatResetCountdown(resetAt = resetAt, now = now))
    }

    @Test
    fun `24 hours or more renders xD HH MM SS`() {
        assertEquals(
            "1D 00:00:00",
            formatResetCountdown(resetAt = now.plusSeconds(86_400L), now = now),
        )
        assertEquals(
            "3D 04:05:09",
            formatResetCountdown(
                resetAt = now.plusSeconds(3 * 86_400L + 4 * 3600L + 5 * 60L + 9L),
                now = now,
            ),
        )
    }

    @Test
    fun `partial positive second rounds up to avoid premature zero`() {
        assertEquals(
            "00:00:01",
            formatResetCountdown(resetAt = now.plusMillis(1), now = now),
        )
        assertEquals(
            "00:00:02",
            formatResetCountdown(resetAt = now.plusMillis(1_001), now = now),
        )
    }

    @Test
    fun `tick delay aligns to next whole second boundary`() {
        assertEquals(1_000L, nextCountdownTickDelayMillis(Instant.ofEpochMilli(10_000L)))
        assertEquals(700L, nextCountdownTickDelayMillis(Instant.ofEpochMilli(10_300L)))
        assertEquals(1L, nextCountdownTickDelayMillis(Instant.ofEpochMilli(10_999L)))
    }
}
