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

    private val current = "1.0.13"

    private fun body(vararg apps: String): String =
        """{"apps":[${apps.joinToString(",")}]}"""

    private fun app(repo: String, tag: String): String =
        """{"repo":"$repo","tag":"$tag"}"""

    @Test
    fun `newer tag is UpdateAvailable with clean version`() {
        val result = UpdateChecker.parseUpdateResult(
            body(app("crash-diagnoser", "v1.0.14")), current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.0.14", (result as UpdateCheckResult.UpdateAvailable).info.version)
    }

    @Test
    fun `tag without v prefix is accepted`() {
        val result = UpdateChecker.parseUpdateResult(
            body(app("crash-diagnoser", "1.0.14")), current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.0.14", (result as UpdateCheckResult.UpdateAvailable).info.version)
    }

    @Test
    fun `uppercase V prefix is accepted`() {
        val result = UpdateChecker.parseUpdateResult(
            body(app("crash-diagnoser", "V1.0.14")), current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.0.14", (result as UpdateCheckResult.UpdateAvailable).info.version)
    }

    @Test
    fun `repo match is case-insensitive`() {
        val result = UpdateChecker.parseUpdateResult(
            body(app("Crash-Diagnoser", "v1.0.14")), current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
    }

    @Test
    fun `same version is UpToDate`() {
        assertEquals(
            UpdateCheckResult.UpToDate,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "v1.0.13")), current)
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
            body(app("phone-agent", "v9.9.9"), app("crash-diagnoser", "v1.0.14")),
            current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("1.0.14", (result as UpdateCheckResult.UpdateAvailable).info.version)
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
        // "vv1.0.9" strips one prefix only, leaving "v1.0.9", whose
        // first segment coerces to 0 — wrongly UpToDate before the guard.
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "vv1.0.9")), current)
        )
    }

    @Test
    fun `mixed-case double prefix tag is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "Vv1.0.9")), current)
        )
    }

    @Test
    fun `tag with leading space is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", " v1.0.9")), current)
        )
    }

    @Test
    fun `prerelease suffix tag is Failed`() {
        // "v1.0.9-beta" strips to "1.0.9-beta", whose last segment
        // coerces to 0 — wrongly UpToDate before the guard.
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "v1.0.9-beta")), current)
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

    // ---- v1.0.7: B4 — a segment >= 2^31 must fail safe, never read UpToDate ----

    @Test
    fun `segment at 2 to the 31 is Failed`() {
        // "2147483648" fits no Int: before the v1.0.7 guard it coerced
        // to 0 and wrongly reported UpToDate.
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "v2147483648")), current)
        )
    }

    @Test
    fun `huge segment is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "v99999999999999999999")), current)
        )
    }

    @Test
    fun `huge patch segment is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "1.0.2147483648")), current)
        )
    }

    @Test
    fun `segment at Int MAX_VALUE is UpdateAvailable`() {
        // Boundary: 2147483647 fits in an Int, so the guard must let it
        // through and the comparison must read it as newer (it is a
        // single-segment version far above 1.0.8).
        val result = UpdateChecker.parseUpdateResult(
            body(app("crash-diagnoser", "v2147483647")), current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        assertEquals("2147483647", (result as UpdateCheckResult.UpdateAvailable).info.version)
    }

    // ---- v1.0.7: N9 — boundary cases with no dedicated test before ----

    @Test
    fun `bare uppercase V tag is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "V")), current)
        )
    }

    @Test
    fun `tag with trailing space is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "v1.0.9 ")), current)
        )
    }

    // ---- v1.0.7: N10 — fail-safe rejection of non-plain tags ----

    @Test
    fun `build metadata tag is Failed`() {
        // "1.0.6+build" is a plausible future tag shape, but the guard
        // accepts plain dotted numbers only — a format change must
        // report Failed (honest), never silently UpToDate.
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "1.0.6+build")), current)
        )
    }

    // ---- v1.0.9: 340 — the real body and apkUrl are read ----

    private fun appFull(repo: String, tag: String, body: String, apkUrl: String): String =
        """{"repo":"$repo","tag":"$tag","body":"$body","apkUrl":"$apkUrl"}"""

    @Test
    fun `newer tag carries the real body and apk url`() {
        val result = UpdateChecker.parseUpdateResult(
            body(appFull("crash-diagnoser", "v1.0.14", "ما الجديد الحقيقي", "https://example.com/app.apk")),
            current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val info = (result as UpdateCheckResult.UpdateAvailable).info
        assertEquals("1.0.14", info.version)
        assertEquals("ما الجديد الحقيقي", info.whatsNew)
        assertEquals("https://example.com/app.apk", info.downloadUrl)
    }

    @Test
    fun `missing body and apk url fall back to the fixed texts`() {
        val result = UpdateChecker.parseUpdateResult(
            body(app("crash-diagnoser", "v1.0.14")), current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val info = (result as UpdateCheckResult.UpdateAvailable).info
        assertEquals("تحديث جديد متوفر في المعرض", info.whatsNew)
        assertEquals("https://apps-showcase.pages.dev", info.downloadUrl)
    }

    @Test
    fun `blank body falls back but a real apk url is kept`() {
        val result = UpdateChecker.parseUpdateResult(
            body(appFull("crash-diagnoser", "v1.0.14", "", "https://example.com/app.apk")),
            current
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val info = (result as UpdateCheckResult.UpdateAvailable).info
        assertEquals("تحديث جديد متوفر في المعرض", info.whatsNew)
        assertEquals("https://example.com/app.apk", info.downloadUrl)
    }

    @Test
    fun `release candidate tag is Failed`() {
        assertEquals(
            UpdateCheckResult.Failed,
            UpdateChecker.parseUpdateResult(body(app("crash-diagnoser", "v1.0.6rc1")), current)
        )
    }
}
