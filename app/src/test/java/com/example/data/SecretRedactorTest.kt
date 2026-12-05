package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for [SecretRedactor] (item 381, v1.0.10) — one
 * test per pattern, plus the non-secret guarantees and the item-435
 * proof that a shared crash text comes out redacted.
 *
 * What this proves: each of the six pattern categories is redacted
 * to its label, the name of a secret param/assignment survives (so
 * the developer still sees WHICH param it was), and ordinary log
 * content — package names, stack frames, plain URLs, PIDs, short
 * numbers, dates, 13-digit epoch-millis timestamps — passes
 * through untouched. What it cannot prove: that an unusual secret
 * shape is caught — a bare unnamed 32-hex token passes through by
 * design (see the KDoc's honest limit).
 */
class SecretRedactorTest {

    @Test
    fun `email is redacted`() {
        val out = SecretRedactor.redact("contact me at ali@example.com please")
        assertTrue(out.contains("<redacted-email>"))
        assertFalse(out.contains("ali@example.com"))
        assertTrue(out.contains("contact me at "))
    }

    @Test
    fun `token query param is redacted but its name survives`() {
        val out = SecretRedactor.redact(
            "GET https://api.example.com/data?token=abc123def&user=ali"
        )
        assertTrue(out.contains("token=<redacted-token>"))
        assertFalse(out.contains("abc123def"))
        assertTrue(out.contains("user=ali"))
        assertTrue(out.contains("https://api.example.com/data"))
    }

    @Test
    fun `password and secret params in urls are redacted`() {
        val out = SecretRedactor.redact(
            "https://x.example/login?password=hunter2&secret=s3cr3t&ok=1"
        )
        assertTrue(out.contains("password=<redacted-token>"))
        assertTrue(out.contains("secret=<redacted-token>"))
        assertFalse(out.contains("hunter2"))
        assertFalse(out.contains("s3cr3t"))
        assertTrue(out.contains("ok=1"))
    }

    @Test
    fun `authorization header value is redacted`() {
        val out = SecretRedactor.redact("Authorization: Bearer abcdef123456")
        assertTrue(out.contains("Authorization: Bearer <redacted-token>"))
        assertFalse(out.contains("abcdef123456"))
    }

    @Test
    fun `secret assignment is redacted but its name survives`() {
        val out = SecretRedactor.redact("api_key = \"sk-live-987654321\"")
        assertTrue(out.contains("api_key = \"<redacted-token>\""))
        assertFalse(out.contains("sk-live-987654321"))
    }

    @Test
    fun `phone number is redacted`() {
        val out = SecretRedactor.redact("call me at +963 999 123 456 now")
        assertTrue(out.contains("<redacted-phone>"))
        assertFalse(out.contains("+963 999 123 456"))
    }

    @Test
    fun `card numbers grouped and plain are redacted`() {
        val grouped = SecretRedactor.redact("card 4111 1111 1111 1111 charged")
        assertTrue(grouped.contains("<redacted-card>"))
        assertFalse(grouped.contains("4111 1111 1111 1111"))
        val plain = SecretRedactor.redact("card 4111111111111111 charged")
        assertTrue(plain.contains("<redacted-card>"))
        assertFalse(plain.contains("4111111111111111"))
    }

    @Test
    fun `non secrets pass through untouched`() {
        val text = "12-03 10:00:00.000  1234  1234 E AndroidRuntime: " +
            "at com.foo.Bar.onCreate(Bar.java:10)\n" +
            "https://example.com/path?ok=1 pid 5678 epoch 1700000000000"
        assertEquals(text, SecretRedactor.redact(text))
    }

    @Test
    fun `thirteen digit epoch millis is not a card`() {
        // A 13-digit run in a log is usually a timestamp — the
        // plain-card pattern deliberately starts at 15 digits.
        assertEquals(
            "at 1700000000000",
            SecretRedactor.redact("at 1700000000000")
        )
    }

    @Test
    fun `435 shared crash text containing a token comes out redacted`() {
        // The exact exit path: CrashDetailScreen builds the share
        // body with crashShareText, then redacts it before the
        // share sheet. The token must not survive the exit.
        val rawLog = "12-03 10:00:00.000  1234  1234 E AndroidRuntime: " +
            "java.lang.RuntimeException: GET https://api.example.com/?token=SECRET_TOKEN_123\n" +
            "at com.example.app.MainActivity.onCreate(MainActivity.java:10)"
        val shared = SecretRedactor.redact(
            CrashMarkdown.crashShareText("My App", "خلل داخل التطبيق", rawLog)
        )
        assertTrue(shared.contains("token=<redacted-token>"))
        assertFalse(shared.contains("SECRET_TOKEN_123"))
        // The rest of the share body survives — app, diagnosis,
        // and the frame line itself.
        assertTrue(shared.contains("My App"))
        assertTrue(shared.contains("خلل داخل التطبيق"))
        assertTrue(shared.contains("MainActivity.java:10"))
    }

    @Test
    fun `B1 redactIfEnabled applies the toggle`() {
        // The one shared toggle-gated entry point every exit must
        // use (B1 fix round): ON redacts, OFF returns the text
        // unchanged, exactly as the user chose in Settings.
        val text = "contact ali@example.com or GET https://x.example/?token=abc123"
        val redacted = SecretRedactor.redactIfEnabled(text, true)
        assertTrue(redacted.contains("<redacted-email>"))
        assertTrue(redacted.contains("token=<redacted-token>"))
        assertFalse(redacted.contains("ali@example.com"))
        assertFalse(redacted.contains("abc123"))
        assertEquals(text, SecretRedactor.redactIfEnabled(text, false))
    }

    @Test
    fun `R4b bare session auth key assignments are redacted`() {
        // QA repro: bare assignments outside a URL leaked
        // completely — the assignment step covered only 5 names
        // while the URL step covers 12. The name survives, the
        // value is replaced; an unrelated param is untouched.
        val out = SecretRedactor.redact("session=abc123; auth=xyz789; key=kkk111; ok=1")
        assertTrue(out.contains("session=<redacted-token>"))
        assertTrue(out.contains("auth=<redacted-token>"))
        assertTrue(out.contains("key=<redacted-token>"))
        assertFalse(out.contains("abc123"))
        assertFalse(out.contains("xyz789"))
        assertFalse(out.contains("kkk111"))
        assertTrue(out.contains("ok=1"))
    }

    @Test
    fun `R4b sessionid and token assignments match in full`() {
        // The longer names must match whole — "sessionid" must
        // not match as "session" + "id=...", and "auth_token" /
        // "access_token" must not match as bare "token" leaving
        // an "auth_" prefix behind.
        val out = SecretRedactor.redact(
            "sessionid=SID-111; auth_token=AT-222; access_token=AC-333"
        )
        assertTrue(out.contains("sessionid=<redacted-token>"))
        assertTrue(out.contains("auth_token=<redacted-token>"))
        assertTrue(out.contains("access_token=<redacted-token>"))
        assertFalse(out.contains("SID-111"))
        assertFalse(out.contains("AT-222"))
        assertFalse(out.contains("AC-333"))
    }
}
