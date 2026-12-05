package com.example.data

/**
 * Secret redaction for export/share (item 381, v1.0.10 — HIGH) —
 * pure Kotlin over strings, no Android, so it is unit-testable on
 * the plain JVM. [CrashExport] applies it to the crashes text
 * BEFORE the ZIP is built (and the share path only ever sees the
 * redacted bytes); the stored rawLog is never modified — the user
 * can still read the full log on their own device, only the copy
 * that leaves the device is cleaned.
 *
 * Pattern set (applied in this order — the most specific first, so
 * a card number inside a URL is labelled a card, not a phone):
 * 1. Email addresses → `<redacted-email>`.
 * 2. Secret values in URLs: query/form params named token, key,
 *    password, passwd, secret, auth, api_key, apikey, access_token,
 *    auth_token, session, sessionid — the NAME is kept (so the
 *    developer still sees which param it was), only the value is
 *    replaced → `<redacted-token>`.
 * 3. `Authorization: Bearer|Basic <value>` header values →
 *    `<redacted-token>`.
 * 4. Secret assignments (`token=...`, `session=...`, `auth=...`,
 *    `key=...`, `api_key: "..."`, `password = '...'`) — the name
 *    list matches step 2 (R4b fix round: the old list covered only
 *    5 names, so bare `session`/`auth`/`key` assignments leaked) —
 *    value replaced, name kept → `<redacted-token>`.
 * 5. Card-like numbers: 15–19 consecutive digits, or 4 groups of 4
 *    digits separated by `-`/space → `<redacted-card>`. The plain
 *    form starts at 15 digits on purpose: a 13-digit run in a log
 *    is usually an epoch-millis timestamp, not a card.
 * 6. Phone numbers: a leading `+` with 8+ digits/spaces/dashes, or
 *    a dashed 3-3-4 shape → `<redacted-phone>`.
 *
 * Deliberately NOT redacted (pinned by tests): package names,
 * stack frames (`at com.foo.Bar.onCreate(Bar.java:10)`), plain URLs
 * without secret params, PIDs, short numbers, dates. A label is a
 * plain ASCII token in angle brackets, so a redacted export still
 * greps cleanly and never looks like a real secret.
 *
 * Honest limit: this is pattern redaction, not a guarantee — an
 * unusual secret shape (a bare 32-hex token with no name anywhere)
 * passes through. The toggle in Settings exists for exactly that
 * trade-off: redaction ON is the default, and turning it off shares
 * the raw log.
 */
object SecretRedactor {

    private val EMAIL = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val URL_SECRET_PARAM = Regex(
        "([?&](?:token|key|password|passwd|secret|auth|api[_\\-]?key|access[_\\-]?token|auth[_\\-]?token|session|sessionid)[^=]*=)[^&\\s\"']*",
        RegexOption.IGNORE_CASE
    )
    private val AUTH_HEADER = Regex(
        "(Authorization:\\s*(?:Bearer|Basic)\\s+)\\S+",
        RegexOption.IGNORE_CASE
    )
    // The value stops at a quote, whitespace, comma, brace, `&`
    // (query separator), `<`/`>` (a `<redacted-...>` label from an
    // earlier step) or `;` — so an already-redacted URL param
    // (`?token=<redacted-token>&user=ali`) is never re-matched and
    // the rest of the query string is never eaten.
    // R4b fix round (v1.0.10): the assignment alternation now
    // matches the URL-param name list (step 2 above) — the old
    // list covered only 5 names, so bare `session=`, `auth=` and
    // `key=` assignments outside a URL leaked completely. The
    // longer names come FIRST: "auth_token" must match whole
    // (not as bare "token" leaving an "auth_" prefix), "sessionid"
    // before "session", "api_key" before "key".
    private val SECRET_ASSIGNMENT = Regex(
        "((?:access[_\\-]?token|auth[_\\-]?token|sessionid|session|api[_\\-]?key|token|key|password|passwd|secret|auth)\\s*[:=]\\s*[\"']?)[^\"'\\s,}&<>;]+",
        RegexOption.IGNORE_CASE
    )
    private val CARD_GROUPED = Regex("\\b\\d{4}[- ]\\d{4}[- ]\\d{4}[- ]\\d{4}\\b")
    private val CARD_PLAIN = Regex("\\b\\d{15,19}\\b")
    private val PHONE_PLUS = Regex("\\+\\d[\\d\\s\\-()]{7,}\\d")
    private val PHONE_DASHED = Regex("\\b\\d{3}[-. ]\\d{3}[-. ]\\d{4}\\b")

    /** Redact every secret pattern in [text]; returns the input
     * unchanged when it contains none. */
    fun redact(text: String): String {
        var out = text
        out = EMAIL.replace(out, "<redacted-email>")
        out = URL_SECRET_PARAM.replace(out, "$1<redacted-token>")
        out = AUTH_HEADER.replace(out, "$1<redacted-token>")
        out = SECRET_ASSIGNMENT.replace(out, "$1<redacted-token>")
        out = CARD_GROUPED.replace(out, "<redacted-card>")
        out = CARD_PLAIN.replace(out, "<redacted-card>")
        out = PHONE_PLUS.replace(out, "<redacted-phone>")
        out = PHONE_DASHED.replace(out, "<redacted-phone>")
        return out
    }

    /** B1 fix round (v1.0.10): the ONE toggle-gated entry point
     * every exit must use — ZIP export, per-crash copy, per-crash
     * share, Markdown share, filtered copy, filtered save. The
     * filtered copy/save exits shipped without any redact call at
     * all (B1), because each exit had hand-written its own
     * `if (toggle) redact(...) else ...` — a sixth exit can no
     * longer repeat that by copying the wrong pattern; it calls
     * this. [enabled] is the Settings toggle
     * (`PreferencesManager.isExportRedactionEnabled`, default ON);
     * when it is OFF the text leaves the device raw, exactly as
     * the user chose. */
    fun redactIfEnabled(text: String, enabled: Boolean): String =
        if (enabled) redact(text) else text
}
