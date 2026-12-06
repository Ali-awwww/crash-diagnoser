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
 * 0. URL userinfo (`://user:password@host`) → `<redacted-userinfo>`
 *    — runs FIRST, before email: the email step used to match
 *    `password@host.com` inside a userinfo URL and mangle it into
 *    `https://user:<redacted-email>`, leaking the username and
 *    corrupting the URL (N2, v1.0.11). A bare `://user@host` (no
 *    password, no `:`) is not touched here — the email step still
 *    handles it as an email, as before.
 * 1. Email addresses → `<redacted-email>`.
 * 2. Secret values in URLs: query/form params named token, key,
 *    password, passwd, secret, auth, api_key, apikey, access_token,
 *    auth_token, session, sessionid — the NAME is kept (so the
 *    developer still sees which param it was), only the value is
 *    replaced → `<redacted-token>`. The delimiter is `[?&#]` (N2,
 *    v1.0.11): `#token=` in a fragment is a secret param too.
 * 3. `Authorization` / `auth` header values, `:` or `=` form
 *    (`Authorization: Bearer|Basic <value>`,
 *    `authorization=Bearer <value>`) → `<redacted-token>`.
 *    QA-N4 (v1.0.12): the `=` form leaked — AUTH_HEADER
 *    required a literal `:`, and the assignment step's header
 *    guard vetoes the bare scheme word + space. The short name
 *    `auth` is claimed too. The `\s+` after the scheme stays:
 *    a value merely starting with Bearer/Basic (`BearerToken`)
 *    is NOT claimed here — the assignment step redacts it
 *    whole.
 * 4. Secret assignments whose value is a bare Bearer/Basic scheme
 *    word + token (`token=Bearer ...`, a JSON-quoted authorization
 *    name with a Bearer value) — the assignment step's header guard
 *    vetoes the scheme word + space, and the header step only claims
 *    `Authorization`/`auth` names, so this step claims it; the
 *    scheme word survives in the replacement, only the token is
 *    replaced. A value merely starting with Bearer/Basic
 *    (`BearerToken`) is NOT claimed here — the assignment step
 *    redacts it whole.
 * 5. Secret assignments (`token=...`, `session=...`, `auth=...`,
 *    `key=...`, `api_key: "..."`, `password = '...'`) — the name
 *    list matches step 2 (R4b fix round: the old list covered only
 *    5 names, so bare `session`/`auth`/`key` assignments leaked) —
 *    value replaced, name kept → `<redacted-token>`. QA-N1
 *    (v1.0.11): explicit `session[_-]?id`, `secret[_-]?key` and
 *    `authorization` forms — the first two leaked outright
 *    (`session` followed by `_`, `auth` followed by `o`), and
 *    `secret_key=` redacted only incidentally via substring
 *    `key`. QA-N2 (v1.0.11): a `(?<![A-Za-z0-9])` lookbehind
 *    before the name blocks glued-letter matches (`monkey=`,
 *    `donkey=`) while still allowing a name preceded by `_` or
 *    `-` (`my_auth_token=`, `x-api-key=`) — `\b` would NOT
 *    allow those (`_` is a word character). R16 (v1.0.11): the
 *    value may not END in `.` (a trailing sentence period used
 *    to be eaten) but `.` is NOT excluded outright — a JWT-style
 *    value redacts in full.
 *    QA-N6 (v1.0.12): a name may carry an optional closing
 *    quote (`{"token": "..."}`) — one optional quote class
 *    inside group 1, so the quote survives in the replacement.
 *    The header guard still vetoes a bare scheme word + space;
 *    the scheme-word shapes are claimed by step 4 instead
 *    (v1.0.13). QA-N7b (v1.0.13): a value starting with a brace
 *    is a nested object, not a scalar — the step refuses it, so
 *    the object passes through untouched (QA-N7, parked) rather
 *    than being mangled.
 *    QA-N7c (v1.0.14): the guard also refuses a bracket — an array value passes through untouched the same way.
 * 6. Card-like numbers: 15–19 consecutive digits, or 4 groups of 4
 *    digits separated by `-`/space → `<redacted-card>`. The plain
 *    form starts at 15 digits on purpose: a 13-digit run in a log
 *    is usually an epoch-millis timestamp, not a card.
 * 7. Phone numbers: a leading `+` with 8+ digits/spaces/dashes, or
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

    // N2 (v1.0.11): userinfo credentials in a URL — both the
    // username and the password are hidden (the username is
    // credential material too). The greedy `[^/\s]*` tail eats up
    // to the LAST `@` before the next `/`, so a password
    // containing `@` is still fully eaten; `/` ends userinfo, so
    // the tail cannot reach into the path or query. Runs FIRST
    // in redact(), before EMAIL (see the KDoc step 0).
    private val URL_USERINFO = Regex(
        "://[^/\\s:@]+:[^/\\s]*@",
        RegexOption.IGNORE_CASE
    )
    private val EMAIL = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val URL_SECRET_PARAM = Regex(
        "([?&#](?:token|key|password|passwd|secret|auth|api[_\\-]?key|access[_\\-]?token|auth[_\\-]?token|session|sessionid)[^=]*=)[^&\\s\"']*",
        RegexOption.IGNORE_CASE
    )
    // QA-N4 (v1.0.12): the separator is `:` or `=` and the name
    // may be the short `auth` — `authorization=Bearer <value>`
    // and `auth=Bearer <value>` leaked before (the assignment
    // step's header guard vetoes the bare scheme word). The
    // `\s+` after the scheme stays: a value merely starting
    // with Bearer/Basic (`BearerToken`) must NOT be claimed
    // here — the assignment step redacts it whole.
    private val AUTH_HEADER = Regex(
        "((?:Authorization|auth)\\s*[:=]\\s*(?:Bearer|Basic)\\s+)\\S+",
        RegexOption.IGNORE_CASE
    )
    // v1.0.13 step 4: a secret-named assignment whose value is a
    // bare Bearer/Basic scheme word + token. The assignment
    // step's header guard vetoes the scheme word + space, and
    // AUTH_HEADER only claims Authorization/auth names, so
    // neither step can claim these — this step does. Keep the
    // name alternation in sync with SECRET_ASSIGNMENT (same
    // list, including the duplicated secret/auth — do not tidy).
    // The scheme word + whitespace sit inside group 1, so the
    // scheme survives in the replacement and only the token is
    // replaced; the whitespace is required, so a value merely
    // starting with the scheme word is NOT claimed here. Same
    // quote handling and lookbehind as the assignment step, and
    // the same brace guard: a value starting with a brace is a
    // nested object, not a scalar.
    // QA-N7c (v1.0.14): the guard also refuses a bracket — an array value passes through untouched the same way.
    private val SCHEME_ASSIGNMENT = Regex(
        "(?<![A-Za-z0-9])((?:access[_\\-]?token|auth[_\\-]?token|session[_\\-]?id|session|secret[_\\-]?key|secret|authorization|auth|api[_\\-]?key|token|key|password|passwd|secret|auth)[\"']?\\s*[:=]\\s*[\"']?(?:Bearer|Basic)\\s+)(?![{\\[])[^\"'\\s,}&<>;]*[^\"'\\s,}&<>;.]",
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
    // QA-N1 + QA-N2 + R16 (v1.0.11) — one regex literal, three
    // changes that must land together (see the KDoc step 5):
    // - QA-N1: explicit `session[_-]?id`, `secret[_-]?key` and
    //   `authorization` forms, longest first; bare `session` /
    //   `secret` / `auth` are KEPT — dropping bare `session`
    //   would re-break the R4b repro (`session=`).
    // - QA-N2: `(?<![A-Za-z0-9])` before the name — NOT `\b`
    //   (see the KDoc: `\b` breaks `my_auth_token=` /
    //   `x-api-key=` because `_` is a word character).
    // - R16: the value class is two-part, `[^...]*[^... .]` —
    //   a value cannot END in `.`, but interior dots still
    //   redact in full (JWTs). Do NOT exclude `.` outright.
    // - Header guard: the `(?!(?:Bearer|Basic)\s)` lookahead
    //   after the name keeps `Authorization: Bearer <value>` for
    //   the AUTH_HEADER step (which preserves the scheme word).
    //   Without it, the new `authorization` alternative would
    //   match the header as an assignment and eat `Bearer` —
    //   caught by the old header test on the first GREEN run.
    //   A value merely STARTING with Bearer/Basic (`BearerToken`)
    //   still redacts — only the scheme word + space is exempt.
    // - QA-N6 (v1.0.12): one optional quote class after the
    //   name inside group 1 — a JSON-quoted name
    //   ({"token": ...}) now matches, and the quote survives
    //   in `$1`. The lookbehind, the header guard and the
    //   value class are untouched.
    // - QA-N7b (v1.0.13): one brace guard after the header
    //   guard — a value starting with a brace is a nested
    //   object, so the step refuses it instead of eating the
    //   brace as a one-character value and mangling the
    //   structure. A brace in the middle of a value still
    //   redacts (the guard fires only at value start).
    // - QA-N7c (v1.0.14): the guard also refuses a bracket — an array value passes through untouched the same way.
    private val SECRET_ASSIGNMENT = Regex(
        "(?<![A-Za-z0-9])((?:access[_\\-]?token|auth[_\\-]?token|session[_\\-]?id|session|secret[_\\-]?key|secret|authorization|auth|api[_\\-]?key|token|key|password|passwd|secret|auth)[\"']?\\s*[:=]\\s*[\"']?)(?!(?:Bearer|Basic)\\s)(?![{\\[])[^\"'\\s,}&<>;]*[^\"'\\s,}&<>;.]",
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
        out = URL_USERINFO.replace(out, "://<redacted-userinfo>@")
        out = EMAIL.replace(out, "<redacted-email>")
        out = URL_SECRET_PARAM.replace(out, "$1<redacted-token>")
        out = AUTH_HEADER.replace(out, "$1<redacted-token>")
        out = SCHEME_ASSIGNMENT.replace(out, "$1<redacted-token>")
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
