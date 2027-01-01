// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.harness;

import net.pgaskin.remotedesktop.control.input.Scheduler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * A {@link Scheduler} on a virtual clock: nothing runs until the test advances
 * time, and then everything runs deterministically in due order.
 *
 * <p>This makes the 250 ms click window, the 100 ms bump-scroll repeat and the
 * 10 ms momentum ticks testable without sleeping.
 */
public final class FakeScheduler implements Scheduler {

    private static final class Task {
        final Runnable r;
        final long at;
        final long seq;

        Task(Runnable r, long at, long seq) {
            this.r = r;
            this.at = at;
            this.seq = seq;
        }
    }

    /** A display frame, for a test that goes from one to the next. */
    public final long frameMs = 16;

    private final List<Task> tasks = new ArrayList<>();
    private long now;
    private long seq;

    public long now() {
        return now;
    }

    public int pending() {
        return tasks.size();
    }

    public void advance(long dt) {
        advanceTo(now + dt);
    }

    public void advanceTo(long t) {
        while (true) {
            final Task next = due(t);
            if (next == null) {
                break;
            }
            tasks.remove(next);
            now = next.at;
            next.r.run();
        }
        now = Math.max(now, t);
    }

    private Task due(long limit) {
        final List<Task> ready = new ArrayList<>();
        for (Task t : tasks) {
            if (t.at <= limit) {
                ready.add(t);
            }
        }
        if (ready.isEmpty()) {
            return null;
        }
        Collections.sort(ready, Comparator.comparingLong((Task t) -> t.at)
                .thenComparingLong(t -> t.seq));
        return ready.get(0);
    }

    @Override
    public void postDelayed(Runnable r, long delayMs) {
        tasks.add(new Task(r, now + delayMs, seq++));
    }

    @Override
    public void removeCallbacks(Runnable r) {
        tasks.removeIf(t -> t.r == r);
    }
}
