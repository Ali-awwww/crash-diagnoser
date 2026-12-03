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
}
