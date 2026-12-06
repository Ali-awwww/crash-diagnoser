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

    // ---- v1.0.11: QA-N1 — suffixed secret names leak ----

    @Test
    fun `QA-N1 session_id assignment is redacted`() {
        // The assignment step required the name immediately
        // followed by `:`/`=`; `session_id=` never matched
        // (`session` is followed by `_`, `sessionid` needs the
        // contiguous spelling). The explicit `session[_-]?id`
        // form closes it — and must keep working AFTER the
        // QA-N2 boundary lands.
        val out = SecretRedactor.redact("session_id=abc123; ok=1")
        assertTrue(out.contains("session_id=<redacted-token>"))
        assertFalse(out.contains("abc123"))
        assertTrue(out.contains("ok=1"))
    }

    @Test
    fun `QA-N1 session-id assignment is redacted`() {
        val out = SecretRedactor.redact("session-id=abc123")
        assertTrue(out.contains("session-id=<redacted-token>"))
        assertFalse(out.contains("abc123"))
    }

    @Test
    fun `QA-N1 authorization assignment is redacted`() {
        // `authorization=` never matched: `auth` is followed
        // by `o`. The explicit `authorization` form closes it.
        val out = SecretRedactor.redact("authorization=abc123; ok=1")
        assertTrue(out.contains("authorization=<redacted-token>"))
        assertFalse(out.contains("abc123"))
        assertTrue(out.contains("ok=1"))
    }

    @Test
    fun `QA-N1 secret_key assignment is redacted after the boundary fix`() {
        // `secret_key=` redacted pre-fix only via substring
        // `key` — the QA-N2 boundary must not take that away.
        // The explicit `secret[_-]?key` form pins it, and the
        // `_`-preceded `key` path pins it independently.
        val out = SecretRedactor.redact("secret_key=abc123; ok=1")
        assertTrue(out.contains("secret_key=<redacted-token>"))
        assertFalse(out.contains("abc123"))
        assertTrue(out.contains("ok=1"))
    }

    // ---- v1.0.11: QA-N2 — substring name match over-redacts ----

    @Test
    fun `QA-N2 monkey assignment is untouched`() {
        // `monkey=` redacted pre-fix via substring `key`
        // (preceded by `n`, followed by `=`). The
        // `(?<![A-Za-z0-9])` boundary blocks exactly the
        // glued-letter cases.
        assertEquals("monkey=abc", SecretRedactor.redact("monkey=abc"))
    }

    @Test
    fun `QA-N2 donkey assignment is untouched`() {
        assertEquals("donkey=abc", SecretRedactor.redact("donkey=abc"))
    }

    @Test
    fun `QA-N2 compound secret name with underscore prefix still redacts`() {
        // `\b` would break this (`_` is a word character, so
        // `\bauth` never matches in `my_auth_token=`); the
        // lookbehind allows a name preceded by `_` or `-`.
        val out = SecretRedactor.redact("my_auth_token=AT-999")
        assertTrue(out.contains("my_auth_token=<redacted-token>"))
        assertFalse(out.contains("AT-999"))
    }

    // ---- v1.0.11: N2 — userinfo credentials in URLs ----

    @Test
    fun `N2 url userinfo credentials are redacted`() {
        // Pre-fix the EMAIL step mangled this: it matched
        // `password@host.com` as an email, leaving
        // `https://user:<redacted-email>` — username leaked,
        // URL corrupted. The userinfo step runs FIRST.
        val out = SecretRedactor.redact(
            "GET https://user:password@host.com/path"
        )
        assertTrue(out.contains("https://<redacted-userinfo>@host.com/path"))
        assertFalse(out.contains("user:password"))
        assertFalse(out.contains("password@host.com"))
    }

    @Test
    fun `N2 userinfo and query token compose`() {
        val out = SecretRedactor.redact(
            "https://user:password@host.com/data?token=abc123&ok=1"
        )
        assertTrue(out.contains("https://<redacted-userinfo>@host.com/data?token=<redacted-token>&ok=1"))
        assertFalse(out.contains("abc123"))
        assertFalse(out.contains("password"))
    }

    @Test
    fun `N2 fragment secret param is redacted`() {
        // The URL step required `[?&]` before the name, so
        // `#token=` passed through. The delimiter is now `[?&#]`.
        val out = SecretRedactor.redact("https://host.example/page#token=abc123")
        assertTrue(out.contains("#token=<redacted-token>"))
        assertFalse(out.contains("abc123"))
    }

    @Test
    fun `N2 plain email still redacts as email`() {
        // The userinfo step does not fire without `://`, so a
        // bare address still takes the email path.
        val out = SecretRedactor.redact("contact ali@example.com please")
        assertTrue(out.contains("<redacted-email>"))
        assertFalse(out.contains("ali@example.com"))
    }

    // ---- v1.0.11: R16 — trailing period consumed ----

    @Test
    fun `R16 trailing period after a redacted value is kept`() {
        // The value class included `.`, so `token=abc.`
        // redacted to `token=<redacted-token>` — the sentence
        // period was eaten. The value may not END in `.`.
        assertEquals(
            "token=<redacted-token>.",
            SecretRedactor.redact("token=abc.")
        )
    }

    @Test
    fun `R16 dots inside a value are fully redacted`() {
        // `.` is NOT excluded outright: a JWT-style value must
        // redact in full, not truncate at the first dot.
        assertEquals(
            "token=<redacted-token>",
            SecretRedactor.redact("token=abc.def")
        )
        assertEquals(
            "token=<redacted-token>",
            SecretRedactor.redact(
                "token=eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.signature"
            )
        )
    }

    @Test
    fun `R16 single character value keeps its trailing period`() {
        assertEquals(
            "token=<redacted-token>.",
            SecretRedactor.redact("token=Z.")
        )
    }

    // ---- v1.0.12: QA-N4 — `authorization=` / `auth=` Bearer leak ----

    @Test
    fun `QA-N4 authorization equals Bearer assignment is redacted`() {
        // `authorization=Bearer abc123` leaked: AUTH_HEADER
        // required a literal `:`, and the assignment step's
        // header guard vetoed `Bearer ` + space. The header
        // step now accepts `:` or `=` after the name.
        assertEquals(
            "authorization=Bearer <redacted-token>",
            SecretRedactor.redact("authorization=Bearer abc123")
        )
    }

    @Test
    fun `QA-N4 authorization equals Basic assignment is redacted`() {
        assertEquals(
            "Authorization=Basic <redacted-token>",
            SecretRedactor.redact("Authorization=Basic xyz789")
        )
    }

    @Test
    fun `QA-N4 auth equals Bearer assignment is redacted`() {
        // Option (a): the header step also claims the short
        // name `auth` — `auth=Bearer abc123` leaked the same
        // way as `authorization=Bearer abc123`.
        assertEquals(
            "auth=Bearer <redacted-token>",
            SecretRedactor.redact("auth=Bearer abc123")
        )
    }

    @Test
    fun `QA-N4 BearerToken value is redacted whole by the assignment step`() {
        // Guard pin: the header step requires the scheme word
        // PLUS whitespace (`Bearer\s+`), so it must NOT claim
        // `BearerToken123` — the assignment step redacts the
        // whole value including the scheme word. The `=` form
        // must not weaken that `\s+`.
        assertEquals(
            "Authorization: <redacted-token>",
            SecretRedactor.redact("Authorization: BearerToken123")
        )
    }

    // ---- v1.0.12: QA-N5 — unpinned behaviours, tests only ----

    @Test
    fun `QA-N5 secretKey camelCase assignment is redacted`() {
        // `secret[_-]?key` matches with an empty separator, so
        // the camelCase spelling redacted all along — pinned
        // here so a future alternation change cannot silently
        // re-open it.
        assertEquals(
            "secretKey=<redacted-token>; ok=1",
            SecretRedactor.redact("secretKey=abc123; ok=1")
        )
    }

    @Test
    fun `QA-N5 hyphenated x-api-key assignment is redacted`() {
        // The lookbehind passes at `api` (preceded by `-`),
        // and `[_-]?` takes the `-` inside `api-key` — pins
        // the hyphenated name and the hyphen prefix at once.
        assertEquals(
            "x-api-key=<redacted-token>; ok=1",
            SecretRedactor.redact("x-api-key=abc; ok=1")
        )
    }

    @Test
    fun `QA-N5 value starting with Bearer still redacts`() {
        // The header guard vetoes only the scheme word
        // FOLLOWED BY WHITESPACE — `BearerToken123` (no space)
        // redacts in full. Contrast the scheme word + space
        // shape, which the new step 4 claims instead (see
        // the Bearer tests below).
        assertEquals(
            "token=<redacted-token>",
            SecretRedactor.redact("token=BearerToken123")
        )
    }

    @Test
    fun `QA-N5 value starting with Basic still redacts`() {
        assertEquals(
            "token=<redacted-token>",
            SecretRedactor.redact("token=BasicToken123")
        )
    }

    // ---- v1.0.12: QA-N6 — JSON-quoted secret names ----

    @Test
    fun `QA-N6 json quoted token is redacted`() {
        // The closing quote of the JSON name sat between the
        // name and the colon, so the assignment step never
        // matched. One optional quote class inside group 1
        // closes it — the quote survives in the replacement.
        assertEquals(
            "{\"token\": \"<redacted-token>\"}",
            SecretRedactor.redact("{\"token\": \"abc123\"}")
        )
    }

    @Test
    fun `QA-N6 json quoted session_id is redacted`() {
        // Pins the suffixed name + quote interplay together.
        assertEquals(
            "{\"session_id\": \"<redacted-token>\"}",
            SecretRedactor.redact("{\"session_id\": \"SID-999\"}")
        )
    }

    @Test
    fun `QA-N6 json quoted password redacts but other keys survive`() {
        assertEquals(
            "{\"password\": \"<redacted-token>\", \"ok\": 1}",
            SecretRedactor.redact("{\"password\": \"hunter2\", \"ok\": 1}")
        )
    }

    @Test
    fun `QA-N6 json non-secret keys are untouched`() {
        // The optional quote must not eat arbitrary JSON — a
        // quoted non-secret name has no match at all.
        assertEquals(
            "{\"name\": \"ali\", \"ok\": 1}",
            SecretRedactor.redact("{\"name\": \"ali\", \"ok\": 1}")
        )
    }

    // ---- v1.0.13: Bearer scheme assignments (step 4) ----

    @Test
    fun `Bearer token assignment is redacted`() {
        // A bare scheme word + space as the value of a
        // non-Authorization secret name leaked: the header
        // guard vetoes it in the assignment step and the
        // header step only claims Authorization/auth names.
        // The new step 4 claims it; the scheme word survives.
        assertEquals(
            "token=Bearer <redacted-token>",
            SecretRedactor.redact("token=Bearer abc123")
        )
    }

    @Test
    fun `Basic token assignment is redacted`() {
        assertEquals(
            "token=Basic <redacted-token>",
            SecretRedactor.redact("token=Basic xyz789")
        )
    }

    @Test
    fun `Bearer json quoted authorization is redacted`() {
        // The quote blocks the header step and the guard
        // vetoes the assignment step; step 4 carries the
        // same quote handling as the assignment step.
        assertEquals(
            "{\"authorization\": \"Bearer <redacted-token>\"}",
            SecretRedactor.redact("{\"authorization\": \"Bearer abc123\"}")
        )
    }

    @Test
    fun `Bearer auth_token assignment is redacted`() {
        // Same defect: the header step cannot claim it
        // (an underscore follows auth), the guard vetoes it.
        assertEquals(
            "auth_token=Bearer <redacted-token>",
            SecretRedactor.redact("auth_token=Bearer abc123")
        )
    }

    @Test
    fun `Bearer json quoted token is redacted`() {
        assertEquals(
            "{\"token\": \"Bearer <redacted-token>\"}",
            SecretRedactor.redact("{\"token\": \"Bearer abc123\"}")
        )
    }

    @Test
    fun `Bearer with no value redacts as a plain assignment`() {
        // No word follows the scheme, so step 4 does not fire
        // (it needs whitespace + a token); the assignment step
        // redacts the bare scheme word as the value.
        assertEquals(
            "token=<redacted-token>",
            SecretRedactor.redact("token=Bearer")
        )
    }

    @Test
    fun `Basic phrase under a secret key redacts only the first word`() {
        // Accepted over-redaction, pinned: the step fires
        // whenever a secret-named value starts with the
        // English word Basic/Bearer followed by another word,
        // and only that one word is hidden — the rest of the
        // phrase survives. Here the hidden word is training;
        // starts now survives. (RESEARCH §2.6 table prints
        // training as surviving, which contradicts its own
        // §2.7 worked example and the first-word rule — the
        // regex and §2.7 agree, so the expectation follows
        // them; see BUILD-1.0.13 §1.)
        assertEquals(
            "key=Basic <redacted-token> starts now",
            SecretRedactor.redact("key=Basic training starts now")
        )
    }

    @Test
    fun `Bearer object value passes through untouched`() {
        // Step 4 refuses a value starting with a brace, so
        // the object passes through instead of being mangled
        // the way the assignment step mangled it before the
        // guard landed.
        assertEquals(
            "token=Bearer {\"value\": \"abc123\"}",
            SecretRedactor.redact("token=Bearer {\"value\": \"abc123\"}")
        )
    }

    @Test
    fun `Bearer monkey assignment is untouched`() {
        // Step 4 inherits the QA-N2 lookbehind: key preceded
        // by a letter is blocked, so a glued name stays.
        assertEquals(
            "monkey=Bearer abc123",
            SecretRedactor.redact("monkey=Bearer abc123")
        )
    }

    // ---- v1.0.13: QA-N7b — object values pass through untouched ----

    @Test
    fun `QA-N7b object valued token passes through untouched`() {
        // QA-N7 is PARKED: a nested object under a secret name
        // is structured data, not a bare credential, and the
        // proper fix is a JSON-aware pass in a future round.
        // The guard pins the PARK as a clean leak: the object
        // passes through untouched instead of being mangled.
        val input = "{\"token\": {\"value\": \"abc123\"}}"
        assertEquals(input, SecretRedactor.redact(input))
    }

    @Test
    fun `QA-N7b unquoted object valued token passes through untouched`() {
        val input = "token={\"value\": \"abc123\"}"
        assertEquals(input, SecretRedactor.redact(input))
    }

    @Test
    fun `QA-N7b brace inside a value still redacts`() {
        // Guard pin: the lookahead fires ONLY at value start,
        // so a brace in the middle of a value still redacts.
        assertEquals(
            "password=<redacted-token>}",
            SecretRedactor.redact("password=p{ss}")
        )
    }

    // ---- v1.0.14: QA-N7c — array values pass through untouched ----

    @Test
    fun `QA-N7c array valued token passes through untouched`() {
        // QA-N7c (v1.0.14): the guard refuses a value starting
        // with a bracket, so an array under a secret name passes
        // through untouched instead of being mangled.
        val input = "{\"token\": [\"abc123\", \"def456\"]}"
        assertEquals(input, SecretRedactor.redact(input))
    }

    @Test
    fun `QA-N7c unquoted array valued token passes through untouched`() {
        val input = "token=[\"abc123\"]"
        assertEquals(input, SecretRedactor.redact(input))
    }

    @Test
    fun `QA-N7c numeric array passes through untouched`() {
        val input = "{\"token\": [1, 2, 3]}"
        assertEquals(input, SecretRedactor.redact(input))
    }

    @Test
    fun `QA-N7c Bearer array value passes through untouched`() {
        // Scheme step (step 4) guard pin: a Bearer value that
        // starts with a bracket is an array, not a scalar.
        val input = "token=Bearer [\"abc123\"]"
        assertEquals(input, SecretRedactor.redact(input))
    }
}
