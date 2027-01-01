// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

import net.pgaskin.remotedesktop.control.CursorController;

/**
 * A mouse that can press the {@link Toolbar}.
 *
 * <p>A captured pointer has no position on the screen but the one this client
 * draws for it, so no view can be told it was clicked. This sits between the
 * mouse and the cursor it moves: a left press with the drawn cursor over the
 * toolbar is the toolbar's, from then until the button is let go, and everything
 * else goes on to the desktop. What the toolbar covers is reached by moving the
 * toolbar.
 *
 * <p>Not where the far end owns the cursor, since then nobody here knows where
 * it is.
 */
public final class ToolbarMouse implements MouseSink {

    /** Not an id a finger can have. */
    private static final int ID = -1;

    private final Toolbar toolbar;
    private final CursorController cursor;
    private final MouseSink desktop;
    private boolean pressed;

    public ToolbarMouse(Toolbar toolbar, CursorController cursor, MouseSink desktop) {
        this.toolbar = toolbar;
        this.cursor = cursor;
        this.desktop = desktop;
    }

    @Override
    public void mouseMove(float dx, float dy) {
        desktop.mouseMove(dx, dy);
        if (pressed) {
            toolbar.claimMoved(ID, cursor.screenX(), cursor.screenY());
        }
    }

    @Override
    public void mouseDown(int mask) {
        int rest = mask;
        if (Button.LEFT.in(mask) && !cursor.isRelative()
                && toolbar.claimTouch(ID, cursor.screenX(), cursor.screenY())) {
            pressed = true;
            rest &= ~Button.LEFT.mask();
        }
        if (rest != 0) {
            desktop.mouseDown(rest);
        }
    }

    @Override
    public void mouseUp(int mask) {
        int rest = mask;
        if (pressed && Button.LEFT.in(mask)) {
            pressed = false;
            rest &= ~Button.LEFT.mask();
            toolbar.claimEnded(ID, cursor.screenX(), cursor.screenY());
        }
        if (rest != 0) {
            desktop.mouseUp(rest);
        }
    }

    @Override
    public void mouseWheel(float horizontal, float vertical) {
        desktop.mouseWheel(horizontal, vertical);
    }

    /**
     * Let go of the toolbar without pressing what is under the cursor. Before
     * {@link PhysicalMouse#cancel}, which releases the button as an ordinary one.
     */
    public void cancel() {
        if (pressed) {
            pressed = false;
            toolbar.claimCancelled();
        }
    }
}
