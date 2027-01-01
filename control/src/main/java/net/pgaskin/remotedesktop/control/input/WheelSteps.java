// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

/**
 * Travel in, wheel clicks out, with the remainder carried.
 *
 * <p>Accumulating rather than rounding makes a high-resolution wheel or a
 * trackpad produce the same number of clicks per turn as a detented wheel.
 */
final class WheelSteps {

    private final MouseSink sink;
    private float accX, accY;

    WheelSteps(MouseSink sink) {
        this.sink = sink;
    }

    /** Positive {@code dy} scrolls down, as the wheel buttons count. */
    void add(float dx, float dy, float stepPx) {
        accY += dy;
        accX += dx;
        final int vsteps = (int) (accY / stepPx);
        final int hsteps = (int) (accX / stepPx);
        for (int i = 0; i < vsteps; i++) {
            click(Button.WHEEL_DOWN);
        }
        for (int i = 0; i > vsteps; i--) {
            click(Button.WHEEL_UP);
        }
        for (int i = 0; i < hsteps; i++) {
            click(Button.WHEEL_RIGHT);
        }
        for (int i = 0; i > hsteps; i--) {
            click(Button.WHEEL_LEFT);
        }
        accY %= stepPx;
        accX %= stepPx;
    }

    /** A new gesture starts owing nothing. */
    void reset() {
        accX = 0;
        accY = 0;
    }

    private void click(Button button) {
        sink.mouseDown(button.mask());
        sink.mouseUp(button.mask());
    }
}
