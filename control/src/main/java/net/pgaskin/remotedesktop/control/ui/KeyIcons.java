// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.ui;

import android.graphics.Path;

import java.util.HashMap;
import java.util.Map;

/**
 * The toolbar's glyphs, as vectors.
 *
 * <p>Paths are built in a <b>unit box</b> ({@code (0,0)} to {@code (1,1)}, y
 * down) so a caller scales to whatever size the button allows. They are stroked,
 * and carry their line width as a fraction of that box, so the weight scales
 * with them.
 */
final class KeyIcons {

    record Icon(Path path, float stroke) {
    }

    static final String DISCONNECT = "disconnect";
    static final String INFO = "info";
    static final String ZOOM_OUT = "zoom_out";
    static final String ZOOM_IN = "zoom_in";
    static final String GRIP = "grip";

    private static final Map<String, Icon> CACHE = new HashMap<>();

    private KeyIcons() {
    }

    /** The glyph, or null for a name there is none for. */
    static Icon of(String id) {
        return CACHE.computeIfAbsent(id, KeyIcons::build);
    }

    private static Icon build(String id) {
        return switch (id) {
            case DISCONNECT -> new Icon(disconnect(), 0.09f);
            case INFO -> new Icon(info(), 0.09f);
            case ZOOM_OUT -> new Icon(zoom(false), 0.09f);
            case ZOOM_IN -> new Icon(zoom(true), 0.09f);
            case GRIP -> new Icon(grip(), 0.09f);
            default -> null;
        };
    }

    /** An arrow leaving a bracket. */
    private static Path disconnect() {
        final Path p = new Path();
        p.moveTo(0.46f, 0.08f);
        p.lineTo(0.08f, 0.08f);
        p.lineTo(0.08f, 0.92f);
        p.lineTo(0.46f, 0.92f);
        p.moveTo(0.36f, 0.50f);
        p.lineTo(0.94f, 0.50f);
        p.moveTo(0.70f, 0.28f);
        p.lineTo(0.94f, 0.50f);
        p.lineTo(0.70f, 0.72f);
        return p;
    }

    /** The letter i in a ring, drawn rather than set: a glyph would not match. */
    private static Path info() {
        final Path p = new Path();
        p.addCircle(0.50f, 0.50f, 0.44f, Path.Direction.CW);
        // A round cap makes a zero-length segment a dot, so the tittle is the
        // same weight as the stem by construction.
        p.moveTo(0.50f, 0.27f);
        p.lineTo(0.50f, 0.28f);
        p.moveTo(0.50f, 0.42f);
        p.lineTo(0.50f, 0.73f);
        return p;
    }

    /** A magnifying glass with a plus or a minus in it. */
    private static Path zoom(boolean in) {
        final Path p = new Path();
        p.addCircle(0.42f, 0.42f, 0.34f, Path.Direction.CW);
        p.moveTo(0.67f, 0.67f);
        p.lineTo(0.94f, 0.94f);
        p.moveTo(0.27f, 0.42f);
        p.lineTo(0.57f, 0.42f);
        if (in) {
            p.moveTo(0.42f, 0.27f);
            p.lineTo(0.42f, 0.57f);
        }
        return p;
    }

    /** Two lines: something to hold. */
    private static Path grip() {
        final Path p = new Path();
        p.moveTo(0.26f, 0.40f);
        p.lineTo(0.74f, 0.40f);
        p.moveTo(0.26f, 0.60f);
        p.lineTo(0.74f, 0.60f);
        return p;
    }
}
