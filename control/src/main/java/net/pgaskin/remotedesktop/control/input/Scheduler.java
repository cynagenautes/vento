// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

/**
 * The timing services the input stack needs, abstracted so the whole stack can
 * run off a virtual clock in a JVM unit test.
 *
 * <p>{@link AndroidScheduler} is the real one.
 *
 * <p>Everything is called on one thread and callbacks must run on that same
 * thread, since the state machines are not synchronised.
 */
public interface Scheduler {

    /** Run {@code r} after {@code delayMs}. The same instance may be re-posted. */
    void postDelayed(Runnable r, long delayMs);

    /** Cancel every pending post of {@code r}. */
    void removeCallbacks(Runnable r);
}
