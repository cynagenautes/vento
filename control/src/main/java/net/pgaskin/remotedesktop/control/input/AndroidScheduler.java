// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

import android.os.Handler;
import android.os.Looper;

/** The real {@link Scheduler}: the main thread's {@link Handler}. */
public final class AndroidScheduler implements Scheduler {

    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    public void postDelayed(Runnable r, long delayMs) {
        handler.postDelayed(r, delayMs);
    }

    @Override
    public void removeCallbacks(Runnable r) {
        handler.removeCallbacks(r);
    }
}
