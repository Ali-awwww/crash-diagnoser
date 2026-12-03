package com.example.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-logic unit tests for [UpdateChecker.isNewerVersion].
 *
 * Plain JUnit — no Robolectric, no network, no Android. The full network
 * check ([UpdateChecker.checkForUpdate]) cannot be unit-tested without a
 * server: it builds its own OkHttpClient and reads BuildConfig, so there is
 * no seam to inject a fake response (no MockWebServer dependency in this
 * module). The decision logic it delegates to — version comparison here and
 * JSON parsing in [UpdateCheckerParseTest] — is tested instead.
 */
class UpdateCheckerTest {

    @Test
    fun `newer patch version is newer`() {
        assertTrue(UpdateChecker.isNewerVersion("1.0.5", "1.0.6"))
    }

    @Test
    fun `same version is not newer`() {
        assertFalse(UpdateChecker.isNewerVersion("1.0.6", "1.0.6"))
    }

    @Test
    fun `older remote version is not newer`() {
        assertFalse(UpdateChecker.isNewerVersion("1.0.6", "1.0.5"))
    }

    @Test
    fun `newer minor version is newer`() {
        assertTrue(UpdateChecker.isNewerVersion("1.0.5", "1.1.0"))
    }

    @Test
    fun `comparison is numeric not lexicographic`() {
        assertTrue(UpdateChecker.isNewerVersion("1.9.9", "1.10.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.10.0", "1.9.9"))
    }

    @Test
    fun `shorter version pads with zero`() {
        assertTrue(UpdateChecker.isNewerVersion("1.0", "1.0.1"))
        assertFalse(UpdateChecker.isNewerVersion("1.0.1", "1.0"))
    }

    @Test
    fun `newer major version is newer`() {
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "10.0.0"))
    }

    @Test
    fun `segment at Int MAX_VALUE compares correctly`() {
        // B4 (v1.0.7): 2147483647 fits in an Int and must compare as
        // the huge number it is, not coerce to 0.
        assertTrue(UpdateChecker.isNewerVersion("1.0.6", "1.0.2147483647"))
        assertFalse(UpdateChecker.isNewerVersion("1.0.2147483647", "1.0.6"))
    }

    @Test
    fun `segment above Int MAX_VALUE does not coerce to zero`() {
        // B4 (v1.0.7): with Int comparison "1.0.2147483648" coerced to
        // 0 and read as older; with Long it compares correctly.
        assertTrue(UpdateChecker.isNewerVersion("1.0.6", "1.0.2147483648"))
    }

    @Test
    fun `segment beyond Long still coerces to zero`() {
        // Documented limit, not a bug fix: a 20-digit segment fits
        // neither Int nor Long, so it still reads as 0 here. The
        // network path can never reach this — parseUpdateResult
        // rejects any segment that does not fit in an Int as Failed.
        assertFalse(UpdateChecker.isNewerVersion("1.0.6", "1.0.99999999999999999999"))
    }

    // ---- v1.0.9: 340 — "don't remind me today" is a date comparison ----

    @Test
    fun `dismissed today suppresses only today`() {
        assertTrue(UpdateChecker.isDismissedToday("2026-12-03", "2026-12-03"))
        assertFalse(UpdateChecker.isDismissedToday("2026-12-02", "2026-12-03"))
        assertFalse(UpdateChecker.isDismissedToday("2026-12-04", "2026-12-03"))
        assertFalse(UpdateChecker.isDismissedToday("", "2026-12-03"))
    }

}
