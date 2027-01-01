// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

import android.view.InputDevice;
import android.view.MotionEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * A captured trackpad's fingers made into a mouse: moving, clicking, scrolling
 * and tapping.
 *
 * <p>Android does this itself ({@code POINTER_CAPTURE_MODE_RELATIVE}), but with
 * no way for an app to change how. It takes a finger that lands within 8 mm of
 * the left or right edge for a palm and ignores it, does not move for one along
 * the bottom, and has a right button which is 20 mm wide where it is turned on
 * at all. On the trackpad of a tablet's keyboard, 12 by 7 cm, that is much of
 * it. So this asks for the fingers as they are
 * ({@code POINTER_CAPTURE_MODE_ABSOLUTE}) and has the whole pad to work with.
 *
 * <p>What comes out goes through a {@link PhysicalMouse}, so the speed, the
 * scroll settings and the toolbar apply as they do to a mouse. Everything here is
 * in millimetres, with y down the pad.
 */
public final class Touchpad {

    // What the system moves and scrolls by for a captured trackpad, so that
    // turning this on or off changes neither.
    static final float PX_PER_MM = 50;
    static final float NOTCHES_PER_MM = 0.15f;

    /** The right button: this far across and down the pad, to its corner. */
    static final float RIGHT_FROM_X = 0.5f, RIGHT_FROM_Y = 0.7f;
    /** Two fingers no further apart than this press as one, for a right click. */
    private static final float TOGETHER_X = 45, TOGETHER_Y = 20;

    // A finger is never quite still. It has to get this far ahead of the cursor
    // to pull it, and this far from where it was for the movement to be meant:
    // after landing, after another one lifts, and while the pad is pushed.
    private static final float SLACK = 0.1f;
    private static final float LAND = 0.5f, LIFT = 1.5f, CLICK = 1.2f, TYPING = 4;

    /** How far one of two fingers goes before it is decided what they are doing. */
    private static final float DECIDE = 0.8f;
    /** A thumb rests in this much of the pad, at the bottom. */
    private static final float THUMB_FROM_Y = 0.75f;

    private static final long TAP_MS = 200;
    private static final float TAP_TRAVEL = 1.5f;
    /** A finger that lands this soon after a key is probably not one. */
    private static final long TYPING_MS = 300;

    // MotionEvent button bits, as literals so this class stays testable.
    private static final int PRIMARY = 1, SECONDARY = 2, TERTIARY = 4;

    private static final class Finger {
        final int id;
        float x, y;             // where it is
        float fromX, fromY;     // as far as the cursor has followed it
        float downX, downY, travel;
        float setX, setY;       // where it was when the fingers last changed
        float hold;             // not followed until it has gone this far
        float dx, dy;           // what it has to give, as of the last event

        Finger(int id, float x, float y) {
            this.id = id;
            this.x = fromX = downX = setX = x;
            this.y = fromY = downY = setY = y;
        }

        void hold(float mm) {
            fromX = x;
            fromY = y;
            hold = mm;
        }

        /** Work out {@link #dx} and {@link #dy}, and count them as followed. */
        void follow() {
            dx = 0;
            dy = 0;
            final float ax = x - fromX, ay = y - fromY;
            final float d = (float) Math.hypot(ax, ay);
            if (hold > 0) {
                if (d > hold) {
                    // From here, rather than all at once.
                    hold(0);
                }
                return;
            }
            if (d > SLACK) {
                dx = ax * (d - SLACK) / d;
                dy = ay * (d - SLACK) / d;
                fromX += dx;
                fromY += dy;
            }
        }

        float sinceSet() {
            return (float) Math.hypot(x - setX, y - setY);
        }
    }

    private enum Two { UNDECIDED, SCROLL, SCROLL_X, SCROLL_Y, POINT }

    private final Config cfg;
    private final PhysicalMouse mouse;
    private final List<Finger> fingers = new ArrayList<>();
    private float width = 100, height = 60;

    private Two two = Two.UNDECIDED;
    private int pressed;        // what the push of the pad was taken for
    private long downAt;        // when the first finger landed
    private int most;           // the most fingers since
    private boolean tap;        // whether it can still be one
    private long keyAt = Long.MIN_VALUE / 2;

    public Touchpad(Config cfg, PhysicalMouse mouse) {
        this.cfg = cfg;
        this.mouse = mouse;
    }

    /** How big the pad is, in millimetres. */
    public void setSize(float width, float height) {
        this.width = width;
        this.height = height;
    }

    /** A key was pressed: a hand on the pad now is likely to be in the way. */
    public void typed(long timeMs) {
        keyAt = timeMs;
    }

    // ---- the model ---------------------------------------------------------

    /**
     * Every finger on the pad, and the buttons of the pad itself.
     *
     * @param ids tells the fingers apart; the first {@code n} are on the pad
     * @param buttons {@code MotionEvent}'s button state. Most pads have one button
     *                under all of it, and say it is the primary one
     */
    public void update(long timeMs, int n, int[] ids, float[] xs, float[] ys, int buttons) {
        boolean lifted = false;
        for (int i = fingers.size() - 1; i >= 0; i--) {
            boolean there = false;
            for (int j = 0; j < n; j++) {
                there |= ids[j] == fingers.get(i).id;
            }
            if (!there) {
                fingers.remove(i);
                lifted = true;
            }
        }
        boolean landed = false;
        for (int j = 0; j < n; j++) {
            Finger f = find(ids[j]);
            if (f == null) {
                if (fingers.isEmpty() && !lifted) {
                    downAt = timeMs;
                    most = 0;
                    tap = true;
                }
                f = new Finger(ids[j], xs[j], ys[j]);
                fingers.add(f);
                landed = true;
                if (timeMs - keyAt < TYPING_MS) {
                    f.hold(TYPING);
                    tap = false;
                }
            }
            f.x = xs[j];
            f.y = ys[j];
            f.travel = Math.max(f.travel, (float) Math.hypot(f.x - f.downX, f.y - f.downY));
            tap &= f.travel <= TAP_TRAVEL;
        }
        most = Math.max(most, fingers.size());
        if (landed || lifted) {
            two = Two.UNDECIDED;
            for (Finger f : fingers) {
                f.setX = f.x;
                f.setY = f.y;
                f.hold(Math.max(f.hold, lifted ? LIFT : LAND));
            }
        }

        if ((buttons != 0) != (pressed != 0)) {
            // Pushing the pad moves the finger that does it, and so does letting go.
            for (Finger f : fingers) {
                f.hold(Math.max(f.hold, CLICK));
            }
            pressed = buttons == 0 ? 0 : buttonFor(buttons);
            tap = false;
            mouse.buttonState(pressed);
        }
        move();

        if (fingers.isEmpty() && lifted) {
            if (tap && cfg.touchpadTap && timeMs - downAt <= TAP_MS && most <= 3) {
                mouse.buttonState(most == 1 ? PRIMARY : most == 2 ? SECONDARY : TERTIARY);
                mouse.buttonState(0);
            }
            tap = false;
        }
    }

    /** The fingers are gone without having been lifted, and the button with them. */
    public void cancel() {
        fingers.clear();
        tap = false;
        two = Two.UNDECIDED;
        if (pressed != 0) {
            pressed = 0;
            mouse.buttonState(0);
        }
    }

    private Finger find(int id) {
        for (Finger f : fingers) {
            if (f.id == id) {
                return f;
            }
        }
        return null;
    }

    /**
     * Which button a push of the pad is. A pad with more than one says so itself.
     * Two fingers side by side are the right one and three the middle one;
     * otherwise it is where the finger that pushed is, which is the lowest: one
     * that was moving the cursor is above the thumb that clicks.
     */
    private int buttonFor(int buttons) {
        if ((buttons & SECONDARY) != 0) {
            return SECONDARY;
        }
        if ((buttons & TERTIARY) != 0 || fingers.size() >= 3) {
            return TERTIARY;
        }
        if (fingers.isEmpty()) {
            return PRIMARY;
        }
        Finger by = fingers.get(0);
        if (fingers.size() == 2) {
            final Finger other = fingers.get(1);
            if (Math.abs(by.x - other.x) <= TOGETHER_X && Math.abs(by.y - other.y) <= TOGETHER_Y) {
                return SECONDARY;
            }
            by = other.y > by.y ? other : by;
        }
        return by.x >= width * RIGHT_FROM_X && by.y >= height * RIGHT_FROM_Y
                ? SECONDARY : PRIMARY;
    }

    private void move() {
        if (fingers.size() == 2 && pressed == 0 && two == Two.UNDECIDED && !decide()) {
            return;
        }
        Finger most = null;
        for (Finger f : fingers) {
            f.follow();
            if (most == null || Math.hypot(f.dx, f.dy) > Math.hypot(most.dx, most.dy)) {
                most = f;
            }
        }
        if (most == null) {
            return;
        }
        if (fingers.size() == 1 || pressed != 0 || fingers.size() == 2 && two == Two.POINT) {
            mouse.motion(most.dx * PX_PER_MM, most.dy * PX_PER_MM);
        } else if (fingers.size() == 2) {
            // What is scrolled goes with the fingers, and the wheel turns the
            // other way from it: up, for a page that is pulled down.
            final float dx = (fingers.get(0).dx + fingers.get(1).dx) / 2;
            final float dy = (fingers.get(0).dy + fingers.get(1).dy) / 2;
            mouse.scroll(two == Two.SCROLL_Y ? 0 : -dx * NOTCHES_PER_MM,
                    two == Two.SCROLL_X ? 0 : dy * NOTCHES_PER_MM);
        }
    }

    /** What two fingers are doing, once they have gone far enough to tell. */
    private boolean decide() {
        Finger far = fingers.get(0), near = fingers.get(1);
        if (near.sinceSet() > far.sinceSet()) {
            far = fingers.get(1);
            near = fingers.get(0);
        }
        if (far.sinceSet() < DECIDE) {
            return false;
        }
        if (near.sinceSet() < far.sinceSet() / 4 && near.y >= height * THUMB_FROM_Y) {
            two = Two.POINT; // and a thumb resting
        } else {
            final float dx = Math.abs(far.x - far.setX), dy = Math.abs(far.y - far.setY);
            two = dy > dx * 2 ? Two.SCROLL_Y : dx > dy * 2 ? Two.SCROLL_X : Two.SCROLL;
        }
        far.hold(0);
        near.hold(0);
        return true;
    }

    // ---- the Android adapter -----------------------------------------------

    private int device = -1;
    private float minX, minY, perMmX = 1, perMmY = 1;

    private int[] ids = new int[10];
    private float[] xs = new float[10], ys = new float[10];

    /** Whether an event is a captured trackpad's fingers, and so for here. */
    public static boolean isTouchpad(MotionEvent ev) {
        return ev.isFromSource(InputDevice.SOURCE_TOUCHPAD);
    }

    public boolean onCapturedPointerEvent(MotionEvent ev) {
        final int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            cancel();
            return true;
        }
        if (ev.getDeviceId() != device) {
            cancel();
            measure(ev.getDevice());
            device = ev.getDeviceId();
        }
        for (int h = 0; h < ev.getHistorySize(); h++) {
            final int n = ev.getPointerCount();
            room(n);
            for (int i = 0; i < n; i++) {
                put(i, ev.getPointerId(i), ev.getHistoricalX(i, h), ev.getHistoricalY(i, h));
            }
            // The buttons have not changed since the last event until this one.
            update(ev.getHistoricalEventTime(h), n, ids, xs, ys, ev.getButtonState());
        }
        final int gone = action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_POINTER_UP ? ev.getActionIndex() : -1;
        room(ev.getPointerCount());
        int n = 0;
        for (int i = 0; i < ev.getPointerCount(); i++) {
            if (i != gone) {
                put(n++, ev.getPointerId(i), ev.getX(i), ev.getY(i));
            }
        }
        update(ev.getEventTime(), n, ids, xs, ys, ev.getButtonState());
        return true;
    }

    private void room(int n) {
        if (n > ids.length) {
            ids = new int[n];
            xs = new float[n];
            ys = new float[n];
        }
    }

    private void put(int i, int id, float x, float y) {
        ids[i] = id;
        xs[i] = (x - minX) / perMmX;
        ys[i] = (y - minY) / perMmY;
    }

    /** The pad's size, from its own axes, or a typical one where it does not say. */
    private void measure(InputDevice pad) {
        final InputDevice.MotionRange x = pad == null ? null
                : pad.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_TOUCHPAD);
        final InputDevice.MotionRange y = pad == null ? null
                : pad.getMotionRange(MotionEvent.AXIS_Y, InputDevice.SOURCE_TOUCHPAD);
        if (x == null || y == null || x.getRange() <= 0 || y.getRange() <= 0) {
            minX = minY = 0;
            perMmX = perMmY = 20;
            setSize(100, 60);
            return;
        }
        minX = x.getMin();
        minY = y.getMin();
        perMmX = x.getResolution() > 0 ? x.getResolution() : x.getRange() / 100;
        perMmY = y.getResolution() > 0 ? y.getResolution() : perMmX;
        setSize(x.getRange() / perMmX, y.getRange() / perMmY);
    }
}
