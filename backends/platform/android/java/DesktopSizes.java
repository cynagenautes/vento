// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: GPL-3.0-or-later

package net.pgaskin.remotedesktop.backend;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Insets;
import android.graphics.Rect;
import android.view.RoundedCorner;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;

import java.util.Locale;
import java.util.Map;

/**
 * The size each machine's desktop turned out to be, so that connecting again
 * can ask for the same thing, and the other size a session can ask for: this
 * phone's own.
 *
 * <p>RDP has no way to ask for "whatever it already is": the size is in the
 * client's connection data and something has to go there. So the nearest true
 * answer is the size the last session ended up at, which is what this
 * remembers. It is the size the <em>server</em> reported rather than the one
 * that was asked for, since those differ (a server is free to round the
 * width, and does).
 *
 * <p>One file for both RDP backends: the two clients ask the same machine for
 * the same desktop, and a size remembered through one of them is true of the
 * other. Keyed on the address as written, for {@link KnownHosts}' reason: the
 * desktop belongs to the machine and not to whichever saved record reached it.
 */
public final class DesktopSizes {

    private static final String FILE = "rdp_desktop_sizes";

    private DesktopSizes() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static String key(String address) {
        return address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
    }

    /** {@code {width, height}}, or null if this address has never connected. */
    public static int[] remembered(Context ctx, String address) {
        final String value = prefs(ctx).getString(key(address), null);
        return value == null ? null : parse(value);
    }

    public static void remember(Context ctx, String address, int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        prefs(ctx).edit().putString(key(address), width + "x" + height).apply();
    }

    /** {@code 1920x1200} as its two numbers, or null. */
    public static int[] parse(String value) {
        if (value == null) {
            return null;
        }
        final int at = value.indexOf('x');
        if (at <= 0) {
            return null;
        }
        try {
            final int w = Integer.parseInt(value.substring(0, at));
            final int h = Integer.parseInt(value.substring(at + 1));
            return w > 0 && h > 0 ? new int[]{w, h} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The option both RDP backends call the size they ask for. */
    private static final String OPTION = "DesktopSize";
    /** ... and its value for this phone's size less its rounded corners. */
    private static final String CLEAR_OF_CORNERS = "device-clear";

    /** Whether a connection's options ask for a desktop clear of the rounded corners. */
    public static boolean clearOfCorners(Map<String, String> options) {
        return CLEAR_OF_CORNERS.equals(options.get(OPTION));
    }

    /**
     * The window a session gets on this phone ({@link #of}), or null where there
     * is no window manager to ask.
     *
     * <p>There is no activity here to ask (the session outlives every screen),
     * so this is the display's own window, which differs from the session's only
     * in a split screen. Whether a server will take the size is for the caller
     * to check: the field is 16 bits, and a server handed something absurd
     * refuses it.
     */
    public static int[] device(Context ctx, boolean clearOfCorners) {
        final WindowManager wm = ctx.getSystemService(WindowManager.class);
        return wm == null ? null : of(wm.getCurrentWindowMetrics(), clearOfCorners);
    }

    /**
     * The part of a window a desktop is drawn in, in pixels: the window less the
     * status and navigation bars and the display cutout, in its current
     * orientation, so that a scale of 1 looks like one pixel each.
     *
     * @param clearOfCorners also less the rounded corners, at the two ends of
     *                       the longer side alone: a picture that starts a
     *                       radius in from them is clear of all four arcs, and
     *                       that is the side with the most to spare
     */
    public static int[] of(WindowMetrics metrics, boolean clearOfCorners) {
        final WindowInsets insets = metrics.getWindowInsets();
        final Rect bounds = metrics.getBounds();
        final int[] edges = bars(insets);
        if (clearOfCorners) {
            final int[] corners = corners(insets);
            for (int i = bounds.width() >= bounds.height() ? 0 : 1; i < 4; i += 2) {
                edges[i] = Math.max(edges[i], corners[i]);
            }
        }
        return new int[]{bounds.width() - edges[0] - edges[2],
                bounds.height() - edges[1] - edges[3]};
    }

    /**
     * The system bars and the display cutout, as left, top, right, bottom.
     *
     * <p>Ignoring visibility: a bar hidden at this instant is one the session
     * will show again, and a desktop that changed size or moved for it would be
     * worse than one that is a few pixels short.
     */
    public static int[] bars(WindowInsets insets) {
        final Insets bars = insets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        return new int[]{bars.left, bars.top, bars.right, bars.bottom};
    }

    /**
     * The rounded corners, as the larger radius of the two at the left, top,
     * right and bottom, since a picture that far in from the edge clears the
     * arc at both ends. Zero for a corner this window does not have (a square
     * display, or a split screen half that does not reach it).
     */
    public static int[] corners(WindowInsets insets) {
        final int tl = radius(insets, RoundedCorner.POSITION_TOP_LEFT);
        final int tr = radius(insets, RoundedCorner.POSITION_TOP_RIGHT);
        final int br = radius(insets, RoundedCorner.POSITION_BOTTOM_RIGHT);
        final int bl = radius(insets, RoundedCorner.POSITION_BOTTOM_LEFT);
        return new int[]{Math.max(tl, bl), Math.max(tl, tr),
                Math.max(tr, br), Math.max(bl, br)};
    }

    private static int radius(WindowInsets insets, int position) {
        final RoundedCorner corner = insets.getRoundedCorner(position);
        return corner == null ? 0 : corner.getRadius();
    }
}
