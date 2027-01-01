// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

/**
 * Everything that can be done to a pointer. Deltas are in <em>screen</em> pixels;
 * it is up to the consumer to convert to remote-desktop coordinates.
 */
public interface MouseSink {
    /** Relative pointer motion, in screen px. */
    void mouseMove(float dx, float dy);

    /**
     * Press the buttons in {@code mask} (see {@link Button}).
     *
     * <p>A <em>mask</em>, not a {@link Button}, because a mouse reports its whole
     * button state at once and a chorded press arrives as one event.
     */
    void mouseDown(int mask);

    /** Release the buttons in {@code mask}. */
    void mouseUp(int mask);

    /**
     * The wheel turned this many notches, in fractions of one: positive is up
     * and to the right. Only with {@link Config#fineScroll}; without it a notch
     * is a press of a wheel {@link Button}.
     */
    void mouseWheel(float horizontal, float vertical);
}
