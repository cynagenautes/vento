// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

import android.view.MotionEvent;

import net.pgaskin.remotedesktop.control.CursorController;
import net.pgaskin.remotedesktop.control.Viewport;

/**
 * Fingers on the screen, as fingers on the desktop: what is touched is what is
 * under the finger, and nothing here tries to recognise a gesture.
 *
 * <p>Where the far end has a touch panel of its own ({@link Sink#takesTouches})
 * every finger goes to it as it is, and what is a tap, a scroll, a pinch or a
 * long press is its business. Where it has none, the first finger is the left
 * button at the point it is on, so a tap is a click and a stroke is a drag, and
 * any other is ignored.
 *
 * <p>Which of the two is decided when the first finger goes down and kept until
 * the last is up, so a far end that changes its mind in between does not get
 * half a gesture of each kind. A finger on the {@link Toolbar} is the toolbar's.
 */
public final class TouchPanel {

    public enum Phase {
        DOWN, MOVE, UP,
        /** It did not mean it: a palm, or a session that is being left. */
        CANCEL
    }

    public interface Sink {
        /** Whether the far end has a touch panel to put a finger on right now. */
        boolean takesTouches();

        /** One finger, at a point of the desktop. */
        void touch(int finger, Phase phase, float x, float y);
    }

    /** What a finger that is down is doing. */
    private enum Use {
        NOTHING, TOOLBAR, TOUCH, POINTER
    }

    private static final int FINGERS = 32; // as many ids as MotionEvent has

    private final Toolbar toolbar;
    private final Viewport viewport;
    private final CursorController cursor;
    private final MouseSink buttons;
    private final Sink sink;

    private final Use[] use = new Use[FINGERS];
    private final float[] lastX = new float[FINGERS];
    private final float[] lastY = new float[FINGERS];
    private boolean touching; // as touches rather than as a pointer

    /** @param buttons a button source of its own, so nothing else's is let go */
    public TouchPanel(Toolbar toolbar, Viewport viewport, CursorController cursor,
                      MouseSink buttons, Sink sink) {
        this.toolbar = toolbar;
        this.viewport = viewport;
        this.cursor = cursor;
        this.buttons = buttons;
        this.sink = sink;
    }

    // ---- the model -----------------------------------------------------------

    /** A finger went down at a point of the view. */
    public void down(int id, float x, float y) {
        if (id < 0 || id >= FINGERS || use[id] != null) {
            return;
        }
        if (toolbar.claimTouch(id, x, y)) {
            use[id] = Use.TOOLBAR;
            return;
        }
        final float dx = viewport.toDesktopX(x), dy = viewport.toDesktopY(y);
        if (!inside(dx, dy)) {
            // Beside the desktop there is nothing to touch, and a finger that
            // slides onto it from there did not aim at what it meets.
            use[id] = Use.NOTHING;
            return;
        }
        final boolean first = !any(Use.TOUCH) && !any(Use.POINTER);
        if (first) {
            touching = sink.takesTouches();
        }
        if (touching) {
            use[id] = Use.TOUCH;
            lastX[id] = dx;
            lastY[id] = dy;
            sink.touch(id, Phase.DOWN, dx, dy);
        } else if (first && !cursor.isRelative()) {
            use[id] = Use.POINTER;
            cursor.pointAt(dx, dy);
            buttons.mouseDown(Button.LEFT.mask());
        } else {
            // Not the first, or a far end that owns the cursor, which cannot be
            // told where to put it.
            use[id] = Use.NOTHING;
        }
    }

    public void move(int id, float x, float y) {
        if (id < 0 || id >= FINGERS || use[id] == null) {
            return;
        }
        final float dx = clampX(viewport.toDesktopX(x)), dy = clampY(viewport.toDesktopY(y));
        switch (use[id]) {
            case TOOLBAR -> toolbar.claimMoved(id, x, y);
            case TOUCH -> {
                // An event has every finger in it, whichever of them moved.
                if (dx != lastX[id] || dy != lastY[id]) {
                    lastX[id] = dx;
                    lastY[id] = dy;
                    sink.touch(id, Phase.MOVE, dx, dy);
                }
            }
            case POINTER -> cursor.pointAt(dx, dy);
            case NOTHING -> {
            }
        }
    }

    public void up(int id, float x, float y) {
        // The toolbar is told where the finger left it rather than moved there:
        // off the button it pressed is how a press is abandoned, not a drag.
        if (id >= 0 && id < FINGERS && use[id] != Use.TOOLBAR) {
            move(id, x, y);
        }
        end(id, x, y, Phase.UP);
    }

    /** A finger that turned out not to be one. */
    public void cancel(int id) {
        end(id, 0, 0, Phase.CANCEL);
    }

    /** Every finger, as when the session leaves the screen with some still down. */
    public void cancelAll() {
        for (int id = 0; id < FINGERS; id++) {
            cancel(id);
        }
    }

    private void end(int id, float x, float y, Phase how) {
        if (id < 0 || id >= FINGERS || use[id] == null) {
            return;
        }
        final Use was = use[id];
        use[id] = null;
        switch (was) {
            case TOOLBAR -> {
                if (how == Phase.UP) {
                    toolbar.claimEnded(id, x, y);
                } else {
                    toolbar.claimCancelled();
                }
            }
            case TOUCH -> sink.touch(id, how, lastX[id], lastY[id]);
            // A button that was pressed cannot be taken back, only let go of.
            case POINTER -> buttons.mouseUp(Button.LEFT.mask());
            case NOTHING -> {
            }
        }
    }

    private boolean any(Use wanted) {
        for (Use u : use) {
            if (u == wanted) {
                return true;
            }
        }
        return false;
    }

    private boolean inside(float dx, float dy) {
        return dx >= 0 && dy >= 0
                && dx < viewport.desktopWidth() && dy < viewport.desktopHeight();
    }

    private float clampX(float dx) {
        return Viewport.clamp(dx, 0, viewport.desktopWidth() - 1);
    }

    private float clampY(float dy) {
        return Viewport.clamp(dy, 0, viewport.desktopHeight() - 1);
    }

    // ---- the Android adapter ---------------------------------------------------

    /** A touch event that is not a mouse's ({@link PhysicalMouse#isMouse}). */
    public boolean onTouchEvent(MotionEvent ev) {
        final int i = ev.getActionIndex();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                    down(ev.getPointerId(i), ev.getX(i), ev.getY(i));
            case MotionEvent.ACTION_MOVE -> {
                for (int p = 0; p < ev.getPointerCount(); p++) {
                    move(ev.getPointerId(p), ev.getX(p), ev.getY(p));
                }
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if ((ev.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                    cancel(ev.getPointerId(i)); // the system decided it was a palm
                } else {
                    up(ev.getPointerId(i), ev.getX(i), ev.getY(i));
                }
            }
            case MotionEvent.ACTION_CANCEL -> cancelAll();
            default -> {
                return false;
            }
        }
        return true;
    }
}
