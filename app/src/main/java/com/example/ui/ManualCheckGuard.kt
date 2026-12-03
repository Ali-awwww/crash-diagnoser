package com.example.ui

import java.util.concurrent.atomic.AtomicBoolean

/**
 * The atomic guard for a manual update check (item 355, v1.0.9) —
 * pure JVM, no Android, so the race itself is unit-testable.
 *
 * The v1.0.8 guard was `if (_isCheckingUpdate.value) return` in
 * [MainViewModel.checkManualUpdate], with the flag set later inside
 * the launched coroutine: two taps landing in the same composition
 * frame both read `false` before either coroutine ran, so both
 * started a network check. The flag still drives the UI (button
 * disabled + progress row), but the DECISION is this atomic
 * compare-and-set, taken synchronously on the tap itself — exactly
 * one tap can win, and the loser returns before any coroutine is
 * launched. [MainViewModel] releases the guard in the `finally` of
 * its check, so a failure can never leave the button dead.
 */
class ManualCheckGuard {
    private val inFlight = AtomicBoolean(false)

    /** True for exactly one caller until [release] — the winner runs
     * the check, every other concurrent tap returns false at once. */
    fun tryAcquire(): Boolean = inFlight.compareAndSet(false, true)

    fun release() {
        inFlight.set(false)
    }

    /** For tests only: whether a check is currently guarded. */
    fun isHeld(): Boolean = inFlight.get()
}
