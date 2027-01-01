// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

import android.view.MotionEvent;

/**
 * A real mouse or trackpad: relative motion, a button mask, and a wheel.
 *
 * <p>A trackpad is the same thing here because Android makes it one. From
 * Android 17 a captured trackpad has its gestures recognised by the system, and
 * a finger's motion arrives as a mouse's and a two-finger scroll as a wheel's
 * ({@code View.POINTER_CAPTURE_MODE_RELATIVE}). Where the clicks
 * are and the scroll direction are the system's settings, and it moves 50 pixels
 * for a millimetre whatever its speed is set to. Or the trackpad's fingers are
 * captured as they are, and {@link Touchpad} drives this instead.
 * {@link Config#mouseSpeed} is the one dial.
 *
 * <p>{@code View.requestPointerCapture()} delivers <em>relative</em> deltas and
 * stops the local pointer leaving the window, which is what a remote desktop
 * wants and what the original never asks for: without it the remote pointer can
 * only go where the local one can and movement stops dead at the screen edge,
 * which is what the original's 32 ms edge auto-scroll exists to paper over. The
 * uncaptured path is kept anyway, since capture only holds while the window has
 * focus and a mouse should keep working while a sheet is open; it derives deltas
 * from successive positions, so it drives the same model rather than a second
 * one, minus the thing capture exists for.
 */
public final class PhysicalMouse {

    /** Told when the state a HUD would draw has changed. */
    public interface Listener {
        void mouseActivity();
    }

    // MotionEvent button bits, as literals so this class stays testable.
    private static final int BUTTON_PRIMARY = 1;
    private static final int BUTTON_SECONDARY = 2;
    private static final int BUTTON_TERTIARY = 4;
    private static final int BUTTON_BACK = 8;
    private static final int BUTTON_FORWARD = 16;

    private static final float SWIPE_NOTCH_DP = 64;

    private final Config cfg;
    private final MouseSink sink;
    private Listener listener;

    private int held;                    // its own button source, so nothing else's is lost
    private final WheelSteps wheel;  // the notches not yet worth a click live in here
    private float lastX, lastY;          // the last uncaptured position, to derive deltas from
    private boolean havePosition;
    private boolean seen;                // so the HUD can say "none"

    public PhysicalMouse(Config cfg, MouseSink sink) {
        this.cfg = cfg;
        this.sink = sink;
        this.wheel = new WheelSteps(sink);
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public int heldMask() {
        return held;
    }

    public boolean seen() {
        return seen;
    }

    // ---- the model ---------------------------------------------------------

    /** Relative motion in screen pixels, exactly as the device reported it. */
    public void motion(float dx, float dy) {
        if (dx == 0 && dy == 0) {
            return;
        }
        seen = true;
        sink.mouseMove(dx * cfg.mouseSpeed, dy * cfg.mouseSpeed);
    }

    /**
     * The whole button state at once, which is how a mouse reports it: a
     * chorded press arrives as one event, which is why {@link MouseSink} takes a
     * mask rather than a button.
     */
    public void buttonState(int androidButtons) {
        final int now = toRfbMask(androidButtons);
        if (now == held) {
            return;
        }
        seen = true;
        final int pressed = now & ~held;
        final int released = held & ~now;
        held = now;
        // Released first: a chord that swaps one button for another should not
        // be seen by the far end as both held at once.
        if (released != 0) {
            sink.mouseUp(released);
        }
        if (pressed != 0) {
            sink.mouseDown(pressed);
        }
        changed();
    }

    /**
     * The pointer went down, which it does for the first of the left, right and
     * middle buttons and only with none of them held. So one still held here was
     * let go of without our hearing of it, and keeping it would make this press
     * no change at all: a click that does nothing.
     */
    public void pointerDown(int androidButtons) {
        final int stale = held & toRfbMask(BUTTON_PRIMARY | BUTTON_SECONDARY | BUTTON_TERTIARY);
        if (stale != 0) {
            held &= ~stale;
            sink.mouseUp(stale);
        }
        buttonState(androidButtons);
    }

    /**
     * Wheel motion in notches: 1.0 is one detent, and a high-resolution wheel or
     * a laptop touchpad sends fractions of one. Accumulated rather than rounded,
     * so a precision wheel produces the same number of clicks per turn as a
     * detented one instead of a click per event or none at all. A far end that
     * takes the fractions is sent them as they are ({@link Config#fineScroll}).
     */
    public void scroll(float hscroll, float vscroll) {
        if (hscroll == 0 && vscroll == 0) {
            return;
        }
        seen = true;
        final float sign = cfg.naturalScrolling ? -1.0f : 1.0f;
        if (cfg.fineScroll) {
            final float notches = sign / cfg.mouseWheelStep;
            sink.mouseWheel(hscroll * notches, vscroll * notches);
            return;
        }
        // Android's vertical axis is positive *up*; the wheel buttons count
        // down.
        wheel.add(hscroll * sign, -vscroll * sign, cfg.mouseWheelStep);
    }

    /**
     * The mouse is gone: the window lost focus, or the session left the screen.
     * Everything it holds is held <em>there</em>, so it is let go of, on the
     * same argument as {@link TouchPanel#cancelAll}.
     */
    public void cancel() {
        havePosition = false;
        wheel.reset();
        if (held != 0) {
            sink.mouseUp(held);
            held = 0;
            changed();
        }
    }

    /**
     * Android's button bits as RFB's. Back and forward are buttons 8 and 9,
     * which is how X11 numbers them; the original has no concept of either.
     */
    static int toRfbMask(int androidButtons) {
        int m = 0;
        if ((androidButtons & BUTTON_PRIMARY) != 0) m |= Button.LEFT.mask();
        if ((androidButtons & BUTTON_SECONDARY) != 0) m |= Button.RIGHT.mask();
        if ((androidButtons & BUTTON_TERTIARY) != 0) m |= Button.MIDDLE.mask();
        if ((androidButtons & BUTTON_BACK) != 0) m |= Button.BACK.mask();
        if ((androidButtons & BUTTON_FORWARD) != 0) m |= Button.FORWARD.mask();
        return m;
    }

    private void changed() {
        if (listener != null) {
            listener.mouseActivity();
        }
    }

    // ---- the Android adapters ----------------------------------------------

    /**
     * A captured pointer: {@code getX()}/{@code getY()} are already deltas, and
     * every button and wheel event arrives here rather than through the other two.
     */
    public boolean onCapturedPointerEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                // Batched samples first: a 1000 Hz mouse delivers several per
                // frame, and each is a delta that would otherwise be lost.
                for (int h = 0; h < ev.getHistorySize(); h++) {
                    motion(ev.getHistoricalX(h), ev.getHistoricalY(h));
                }
                motion(ev.getX(), ev.getY());
                // It says what is held too, for a press or a release we missed.
                buttonState(ev.getButtonState());
            }
            case MotionEvent.ACTION_DOWN -> pointerDown(ev.getButtonState());
            case MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE,
                 MotionEvent.ACTION_UP -> buttonState(ev.getButtonState());
            case MotionEvent.ACTION_CANCEL -> cancel();
            case MotionEvent.ACTION_SCROLL -> scroll(
                    ev.getAxisValue(MotionEvent.AXIS_HSCROLL),
                    ev.getAxisValue(MotionEvent.AXIS_VSCROLL));
            default -> {
                return false;
            }
        }
        return true;
    }

    /**
     * A two-finger scroll on a trackpad that is not captured, which Android
     * delivers as a fake finger with the distance beside it, in pixels. As many
     * pixels as {@code ViewConfiguration} has a notch of the wheel scroll.
     */
    private void swipe(float dx, float dy) {
        final float notch = cfg.dp(SWIPE_NOTCH_DP);
        scroll(dx / notch, -dy / notch);
    }

    /** An uncaptured mouse hovering over the view, plus its wheel. */
    public boolean onGenericMotionEvent(MotionEvent ev) {
        if (!isMouse(ev)) {
            return false;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_MOVE -> {
                for (int h = 0; h < ev.getHistorySize(); h++) {
                    moveTo(ev.getHistoricalX(h), ev.getHistoricalY(h));
                }
                moveTo(ev.getX(), ev.getY());
                buttonState(ev.getButtonState());
            }
            case MotionEvent.ACTION_HOVER_ENTER -> {
                lastX = ev.getX();
                lastY = ev.getY();
                havePosition = true;
                seen = true;
            }
            case MotionEvent.ACTION_HOVER_EXIT -> havePosition = false;
            case MotionEvent.ACTION_SCROLL -> scroll(
                    ev.getAxisValue(MotionEvent.AXIS_HSCROLL),
                    ev.getAxisValue(MotionEvent.AXIS_VSCROLL));
            default -> {
                return false;
            }
        }
        return true;
    }

    /**
     * An uncaptured mouse with a button down, which Android delivers as
     * <em>touch</em>. Taking it here is what keeps a mouse out of the
     * {@link TouchPanel}.
     */
    public boolean onTouchEvent(MotionEvent ev) {
        if (!isMouse(ev)) {
            return false;
        }
        switch (ev.getClassification()) {
            case MotionEvent.CLASSIFICATION_TWO_FINGER_SWIPE -> {
                for (int h = 0; h < ev.getHistorySize(); h++) {
                    swipe(ev.getHistoricalAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE, h),
                            ev.getHistoricalAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE, h));
                }
                swipe(ev.getAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE),
                        ev.getAxisValue(MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE));
                return true;
            }
            case MotionEvent.CLASSIFICATION_PINCH -> {
                return true; // two fake fingers, and neither is a pointer
            }
            default -> {
            }
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                lastX = ev.getX();
                lastY = ev.getY();
                havePosition = true;
                pointerDown(ev.getButtonState());
            }
            case MotionEvent.ACTION_MOVE -> {
                for (int h = 0; h < ev.getHistorySize(); h++) {
                    moveTo(ev.getHistoricalX(h), ev.getHistoricalY(h));
                }
                moveTo(ev.getX(), ev.getY());
                buttonState(ev.getButtonState());
            }
            case MotionEvent.ACTION_UP -> {
                moveTo(ev.getX(), ev.getY());
                // A mouse's own up reports no buttons, which is the release.
                buttonState(ev.getButtonState());
                havePosition = false;
            }
            case MotionEvent.ACTION_CANCEL -> cancel();
            default -> {
                return false;
            }
        }
        return true;
    }

    /** True for a mouse or a trackball-like device, false for a finger or a stylus. */
    public static boolean isMouse(MotionEvent ev) {
        // SOURCE_MOUSE, and SOURCE_MOUSE_RELATIVE for a captured or trackpad
        // device that reports relative motion of its own accord.
        final int source = ev.getSource();
        if ((source & 0x2002) == 0x2002 || (source & 0x8002) == 0x8002) {
            // A stylus reports SOURCE_MOUSE on some devices; it is a third input
            // model (absolute, and with a hover of its own) and not this one.
            return ev.getPointerCount() == 0
                    || ev.getToolType(0) != MotionEvent.TOOL_TYPE_STYLUS;
        }
        return false;
    }

    private void moveTo(float x, float y) {
        if (havePosition) {
            motion(x - lastX, y - lastY);
        }
        lastX = x;
        lastY = y;
        havePosition = true;
    }
}
