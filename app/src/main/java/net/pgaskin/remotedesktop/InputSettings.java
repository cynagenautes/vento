// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: GPL-3.0-or-later

package net.pgaskin.remotedesktop;

import android.content.Context;
import android.content.SharedPreferences;

import net.pgaskin.remotedesktop.control.input.Config;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The input stack's tunables, as preferences.
 *
 * <p>{@link Config} has about ninety fields and nearly all of them are
 * reverse-engineered constants for comparison against RealVNC Viewer, not user
 * settings. Offered here are the ones that are a matter of preference, plus
 * the four scroll bar numbers, which can only be judged against a document
 * that really scrolls.
 *
 * <p>The table is read twice: once to build the screen and once to build a
 * {@link Config}, so every preference shown has an effect. The same idea as
 * {@link net.pgaskin.remotedesktop.backend.BackendOption}, except that the app
 * owns both ends, so a tunable is a pair of lambdas on a field rather than a
 * string key into a map.
 *
 * <p>A preference that has never been touched is <em>absent</em>, and
 * {@link #defaults} answers for it.
 */
public final class InputSettings {

    public static final String FILE = "settings_input";

    /**
     * One field of {@link Config}, in both directions.
     *
     * @param read  its value in a given config, as a preference string; used
     *              for the default shown when nothing is stored
     * @param write parse a stored string back into the config
     */
    public record Tunable(String key, String label, String summary, Kind kind,
                          Function<Config, String> read, BiConsumer<Config, String> write) {
    }

    public enum Kind {
        BOOL,
        /** A number, in whatever unit the label says. Stored as text. */
        NUMBER
    }

    private static Tunable bool(String key, String label, String summary,
                                Function<Config, Boolean> get, BiConsumer<Config, Boolean> set) {
        return new Tunable(key, label, summary, Kind.BOOL,
                c -> Boolean.toString(get.apply(c)),
                (c, v) -> set.accept(c, Boolean.parseBoolean(v)));
    }

    private static Tunable number(String key, String label, String summary,
                                  Function<Config, Float> get, BiConsumer<Config, Float> set) {
        return new Tunable(key, label, summary, Kind.NUMBER,
                c -> trim(get.apply(c)),
                (c, v) -> {
                    try {
                        set.accept(c, Float.parseFloat(v.trim()));
                    } catch (NumberFormatException ignored) {
                        // A field left empty or full of nonsense keeps the default
                        // value; refusing to start over a typo would be worse.
                    }
                });
    }

    /** "3" rather than "3.0", since these are shown in an editable text box. */
    private static String trim(float v) {
        return v == Math.rint(v) ? Integer.toString((int) v) : Float.toString(v);
    }

    private static final List<Tunable> TUNABLES = List.of(
            bool("naturalScrolling", "Natural scrolling",
                    "Invert the scroll direction.",
                    c -> c.naturalScrolling, (c, v) -> c.naturalScrolling = v),
            bool("panMarginInsets", "Pan margin (display)",
                    "Additional panning space so the edges stay away from the rounded corners, camera cutout, and system bars. Not used when the whole desktop is visible.",
                    c -> c.panMarginInsets, (c, v) -> c.panMarginInsets = v),
            number("panMarginPx", "Pan margin (px)",
                    "Additional panning space to add to desktop edges, whether or not anything is over them. Not used when the whole desktop is visible.",
                    c -> c.panMarginPx, (c, v) -> c.panMarginPx = v),
            bool("keyboardCapture", "Capture system shortcuts",
                    "Send keys like Windows and Alt+Tab to the desktop instead of letting Android handle them.",
                    c -> c.keyboardCapture, (c, v) -> c.keyboardCapture = v),
            bool("keysBeforeIme", "Bypass Android input method",
                    "Send every key straight to the desktop, including Ctrl+Space and Japanese conversion keys. Turn off to compose text on this device instead.",
                    c -> c.keysBeforeIme, (c, v) -> c.keysBeforeIme = v),
            bool("keyPositions", "Raw keyboard input for RDP (US keyboard)",
                    "Send which key was pressed, including Caps Lock and Num Lock, and let Windows turn it into text. Turn off if the keyboard does not have a US layout.",
                    c -> c.keyPositions, (c, v) -> c.keyPositions = v),
            bool("mouseCapture", "Capture mouse and trackpad",
                    "Capture the pointer while connected to send relative motion instead of using the local cursor.",
                    c -> c.mouseCapture, (c, v) -> c.mouseCapture = v),
            bool("touchpad", "Use the whole trackpad",
                    "Handle the trackpad in the app, so the edges work and the lower right is a large right button. Turn off to use Android's gestures.",
                    c -> c.touchpad, (c, v) -> c.touchpad = v),
            bool("touchpadTap", "Tap to click",
                    "Tap the trackpad with one, two, or three fingers for a left, right, or middle click. Only when the app handles the trackpad.",
                    c -> c.touchpadTap, (c, v) -> c.touchpadTap = v),
            number("mouseSpeed", "Mouse and trackpad speed",
                    "Multiplier for pointer motion. Lower is slower.",
                    c -> c.mouseSpeed, (c, v) -> c.mouseSpeed = v),
            bool("fineScroll", "Smooth scrolling for RDP",
                    "Send small scroll movements as they happen instead of whole wheel steps. Turn off if a Windows app scrolls too far or not at all.",
                    c -> c.fineScroll, (c, v) -> c.fineScroll = v),
            number("mouseWheelStep", "Scroll step",
                    "Wheel detents per scroll event sent. Increase for high-resolution wheels.",
                    c -> c.mouseWheelStep, (c, v) -> c.mouseWheelStep = v));

    private InputSettings() {
    }

    public static List<Tunable> tunables() {
        return TUNABLES;
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** What the stack runs on before any override. */
    public static Config defaults(float density) {
        return new Config(density);
    }

    /** The defaults with the stored overrides applied, as a session uses them. */
    public static Config config(Context ctx, float density) {
        final Config c = defaults(density);
        final SharedPreferences p = prefs(ctx);
        for (Tunable t : TUNABLES) {
            final String v = p.getString(t.key(), null);
            if (v != null && !v.isEmpty()) {
                t.write().accept(c, v);
            }
        }
        return c;
    }

    /** Removes every override, restoring the defaults. */
    public static void clearOverrides(Context ctx) {
        final SharedPreferences.Editor e = prefs(ctx).edit();
        for (Tunable t : TUNABLES) {
            e.remove(t.key());
        }
        e.apply();
    }
}
