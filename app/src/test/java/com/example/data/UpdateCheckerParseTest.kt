package com.example.data

import com.example.data.UpdateChecker.UpdateCheckResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for [UpdateChecker.parseUpdateResult] — the pure decision logic
 * of the update check (showcase JSON body + installed version -> result).
 *
 * Runs under Robolectric (not plain JUnit) because the parser uses
 * `org.json.JSONObject`, whose `android.jar` implementation is a stub on the
 * plain JVM and only becomes real under Robolectric. No network is involved:
 * every case feeds a literal JSON body.
 *
 * What this proves: a network failure, a bad response, or an incomplete JSON
 * body maps to [UpdateCheckResult.Failed] — never to UpToDate — so a manual
 * check can no longer report «أنت على أحدث إصدار» when the check itself
 * failed. The live HTTP call in [UpdateChecker.checkForUpdate] is still
 * only proven by CI / a real run; it has no injectable seam.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpdateCheckerParseTest {

    private val current = "1.0.6"

    private fun body(vararg apps: String): String =
        """{"apps":[${apps.joinToString(",")}]}"""

    private fun app(repo: String, tag: String): String =
        """{"repo":"$repo","tag":"$tag"}"""

    @Test
    fun `newer tag is UpdateAvailable with clean version`() {
        val result = UpdateChecker.parseUpdateResult(
            body(app("crash-diagnoser", "v1.0.7")), current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.0.7", (result as UpdateCheckResult.UpdateAvailable).info.version)
    }

    @Test
    fun `tag without v prefix is accepted`() {
        val result = UpdateChecker.parseUpdateResult(
            body(app("crash-diagnoser", "1.0.7")), current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.0.7", (result as UpdateCheckResult.UpdateAvailable).info.version)
    }

    @Test
    fun `uppercase V prefix is accepted`() {
        val result = UpdateChecker.parseUpdateResult(
            body(app("crash-diagnoser", "V1.0.7")), current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.0.7", (result as UpdateCheckResult.UpdateAvailable).info.version)
    }

    @Test
    fun `repo match is case-insensitive`() {
        val result = UpdateChecker.parseUpdateResult(
            body(app("Crash-Diagnoser", "v1.0.7")), current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
    }

    @Test
    fun `same version is UpToDate`() {
        assertEquals(
            UpdateCheckResult.UpToDate,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "v1.0.6")), current)
        )
    }

    @Test
    fun `older version is UpToDate`() {
        assertEquals(
            UpdateCheckResult.UpToDate,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "v1.0.5")), current)
        )
    }

    @Test
    fun `other apps in the array are skipped`() {
        val result = UpdateChecker.parseUpdateResult(
            body(app("phone-agent", "v9.9.9"), app("crash-diagnoser", "v1.0.7")),
            current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.0.7", (result as UpdateCheckResult.UpdateAvailable).info.version)
    }

    @Test
    fun `our repo absent is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("phone-agent", "v9.9.9")), current)
        )
    }

    @Test
    fun `empty apps array is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(), current)
        )
    }

    @Test
    fun `missing apps array is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult("""{"other":[]}""", current)
        )
    }

    @Test
    fun `empty tag is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "")), current)
        )
    }

    @Test
    fun `bare v tag is Failed`() {
        // "v" strips to "" — without the shape guard this compared as
        // [0] vs [1, 0, 6] and wrongly reported UpToDate (B1).
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "v")), current)
        )
    }

    @Test
    fun `double v prefix tag is Failed`() {
        // "vv1.0.7" strips one prefix only, leaving "v1.0.7", whose
        // first segment coerces to 0 — wrongly UpToDate before the guard.
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "vv1.0.7")), current)
        )
    }

    @Test
    fun `mixed-case double prefix tag is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "Vv1.0.7")), current)
        )
    }

    @Test
    fun `tag with leading space is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", " v1.0.7")), current)
        )
    }

    @Test
    fun `prerelease suffix tag is Failed`() {
        // "v1.0.7-beta" strips to "1.0.7-beta", whose last segment
        // coerces to 0 — wrongly UpToDate before the guard.
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "v1.0.7-beta")), current)
        )
    }

    @Test
    fun `malformed JSON is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult("{not json", current)
        )
    }

    @Test
    fun `empty body is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult("", current)
        )
    }
}
