// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

/**
 * Every number and switch the input stack runs on, in one mutable object that
 * all of it holds by reference, so that changing a field takes effect at the
 * next event without rebuilding anything.
 *
 * <p>Distances are in pixels, converted from dp once at construction.
 */
public final class Config {

    public final float density;

    // ---- a physical mouse or trackpad --------------------------------------

    /**
     * Capture the pointer while the session has the focus, which makes its
     * motion relative: it does not stop at the edge of the screen, and a
     * trackpad's two-finger scroll arrives as a wheel (Android 17).
     */
    public boolean mouseCapture = true;
    /**
     * Work out a captured trackpad's gestures here ({@link Touchpad}), rather than
     * have the system do it, which ignores the edges of the pad.
     */
    public boolean touchpad = true;
    /** A tap on the trackpad is a click. Only with {@link #touchpad}. */
    public boolean touchpadTap = true;
    /** Of what the device reports, or of {@link Touchpad#PX_PER_MM}. */
    public float mouseSpeed = 1.0f;
    /** Notches of the wheel per click sent. */
    public float mouseWheelStep = 1.0f;
    /**
     * Send the wheel as it turned, in fractions of a notch, rather than whole
     * clicks. For a far end that takes them: the host turns it off for any other.
     */
    public boolean fineScroll = true;
    /** Invert both scroll axes, on top of what the system does. */
    public boolean naturalScrolling = false;

    // ---- a physical keyboard ---------------------------------------------------

    /**
     * Take the keys the system would otherwise act on itself: Meta, alone and in
     * every chord, and the likes of Alt+Tab. They are the desktop's while it has
     * the focus. The host asks the system for it
     * ({@code WindowManager.LayoutParams#setKeyboardCaptureEnabled}).
     */
    public boolean keyboardCapture = true;
    /**
     * Take every key before this device's input method does, so that the one at
     * the far end is the only one: an input method keeps the shortcuts that
     * switch it, Ctrl+Space among them, and a Japanese keyboard's conversion
     * keys, and nobody further on ever sees them. Off is for composing here.
     */
    public boolean keysBeforeIme = true;
    /**
     * Send which key was pressed on a US keyboard rather than the character this
     * device makes of it, and the lock keys too. For a far end whose keyboard is
     * positions rather than characters, which has been told it is a US one: the
     * host turns it off for any other.
     */
    public boolean keyPositions = true;

    // ---- the pointer events that go out --------------------------------------

    /**
     * At most one event every {@link #pointerIntervalMs} rather than one per
     * sample: a gaming mouse reports a thousand times a second.
     */
    public boolean coalescePointerEvents = true;
    /**
     * Not the display's frame, which is much longer where the display has been
     * slowed down to save power.
     */
    public int pointerIntervalMs = 8;
    /**
     * Skip an event identical to the last one sent. Only the wire message: an
     * absolute position repeated says nothing, where a relative one would.
     */
    public boolean dedupePointerEvents = true;

    // ---- the view of the desktop ---------------------------------------------

    /**
     * Keep the desktop's edges clear of the shape of the window
     * ({@link net.pgaskin.remotedesktop.control.Viewport#setPanMargins}): a pan
     * may carry each edge in by whatever the caller measures that edge to cost,
     * leaving blank beside it. A rounded corner, a camera cutout and a system
     * bar all sit over the picture, and the last row of pixels against one of
     * them cannot be looked at squarely.
     */
    public boolean panMarginInsets = false;
    /**
     * A margin on every edge, whatever is or is not over it there. Independent
     * of {@link #panMarginInsets}: either alone is a margin, and both is the sum.
     */
    public float panMarginPx;

    // ---- the toolbar -----------------------------------------------------------

    /**
     * A square button, and the grip under the column of them. Four buttons and a
     * grip come to exactly 200 dp, which is what the platform will let an app
     * take back from the system's own edge gesture
     * ({@code setSystemGestureExclusionRects}), per edge.
     */
    public float toolbarButtonPx;
    public float toolbarGripPx;
    /** Movement that turns a button press into a drag. */
    public float toolbarDragSlopPx;

    public Config(float density) {
        this.density = density;
        this.toolbarButtonPx = dp(44);
        this.toolbarGripPx = dp(24);
        this.toolbarDragSlopPx = dp(8);
    }

    public float dp(float v) {
        return v * density;
    }

    /** Take every setting from {@code o}, so that whoever holds this one sees them. */
    public void copyFrom(Config o) {
        mouseCapture = o.mouseCapture;
        touchpad = o.touchpad;
        touchpadTap = o.touchpadTap;
        mouseSpeed = o.mouseSpeed;
        mouseWheelStep = o.mouseWheelStep;
        naturalScrolling = o.naturalScrolling;
        keyboardCapture = o.keyboardCapture;
        keysBeforeIme = o.keysBeforeIme;
        keyPositions = o.keyPositions;
        fineScroll = o.fineScroll;
        coalescePointerEvents = o.coalescePointerEvents;
        pointerIntervalMs = o.pointerIntervalMs;
        dedupePointerEvents = o.dedupePointerEvents;
        panMarginInsets = o.panMarginInsets;
        panMarginPx = o.panMarginPx;
        toolbarButtonPx = o.toolbarButtonPx;
        toolbarGripPx = o.toolbarGripPx;
        toolbarDragSlopPx = o.toolbarDragSlopPx;
    }
}
