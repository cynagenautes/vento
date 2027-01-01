// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.pgaskin.remotedesktop.control.harness.Harness;

import org.junit.Test;

import java.util.List;

/**
 * The toolbar: four buttons and a grip on the left edge of the harness's
 * 2400×1080 view at density 2.625, so a button is 115.5 px (44 dp) square, the
 * grip is 63 px (24 dp), and the whole column is 525 px: the 200 dp the
 * platform will give back per edge.
 */
public class ToolbarTest {

    private static Harness bar() {
        return new Harness().withToolbar().reset();
    }

    /** The middle of the {@code i}th button. */
    private static float[] button(Harness h, int i) {
        final Toolbar.Bounds b = h.toolbar.items().get(i);
        return new float[]{b.centreX(), b.centreY()};
    }

    // ---- the buttons -------------------------------------------------------

    @Test
    public void theColumnIsFourButtonsAndAGripOnTheLeftEdge() {
        final Harness h = bar();
        assertEquals(4, h.toolbar.items().size());
        assertEquals(0f, h.toolbar.left(), 0.01f);
        assertEquals(h.cfg.dp(44), h.toolbar.right(), 0.01f);
        assertEquals(h.cfg.dp(200), h.toolbar.bottom() - h.toolbar.top(), 0.01f);
        for (int i = 0; i < 4; i++) {
            final Toolbar.Bounds b = h.toolbar.items().get(i);
            assertEquals(h.cfg.dp(44), b.height(), 0.01f);
            assertEquals(h.cfg.dp(44), b.width(), 0.01f);
        }
        final Toolbar.Bounds grip = h.toolbar.grip();
        assertNotNull(grip);
        assertEquals("the grip is under the buttons, away from disconnect",
                h.toolbar.items().get(3).bottom(), grip.top(), 0.01f);
    }

    /**
     * A button fires on release: a press that
     * turns out to be a drag has to be able to change its mind.
     */
    @Test
    public void aButtonFiresOnRelease() {
        final Harness h = bar();
        final float[] p = button(h, 0);
        h.down(0, p[0], p[1]);
        assertEquals(List.of(), h.toolbarTaps);
        h.up(0);
        assertEquals(List.of("toolbar disconnect"), h.toolbarTaps);
    }

    /** ... and only if the lift is still on the button it started on. */
    @Test
    public void aLiftSomewhereElseAbandonsThePress() {
        final Harness h = bar();
        final float[] a = button(h, 0);
        final float[] b = button(h, 1);
        h.down(0, a[0], a[1]);
        h.up(0, b[0], b[1]);
        assertEquals(List.of(), h.toolbarTaps);
    }

    /** A press on the column never reaches the desktop behind it. */
    @Test
    public void aTouchOnTheColumnIsClaimed() {
        final Harness h = bar();
        final float[] p = button(h, 2);
        h.down(0, p[0], p[1]).up(0);
        assertEquals(List.of(), h.mouse);
        assertEquals(List.of("toolbar zoomOut"), h.toolbarTaps);
    }

    /** Beside it is the desktop, and a tap there is a click as it always was. */
    @Test
    public void aTouchBesideTheColumnIsNot() {
        final Harness h = bar();
        final float[] p = button(h, 0);
        h.down(0, h.toolbar.right() + 10, p[1]).up(0);
        assertEquals(List.of(), h.toolbarTaps);
        assertFalse(h.mouse.isEmpty());
    }

    /** A second finger on it is claimed so it cannot reach the desktop, then ignored. */
    @Test
    public void aSecondFingerIsClaimedAndIgnored() {
        final Harness h = bar();
        final float[] a = button(h, 0);
        final float[] b = button(h, 1);
        h.down(0, a[0], a[1]);
        h.down(1, b[0], b[1]);
        h.up(1);
        h.up(0);
        assertEquals(List.of("toolbar disconnect"), h.toolbarTaps);
        assertEquals(List.of(), h.mouse);
    }

    @Test
    public void aCancelLetsGoOfEverything() {
        final Harness h = bar();
        final float[] p = button(h, 0);
        h.down(0, p[0], p[1]);
        h.cancel();
        assertFalse(h.toolbar.touched());
        assertNull(h.toolbar.pressedItem());
        assertEquals(List.of(), h.toolbarTaps);
    }

    // ---- the drag ----------------------------------------------------------

    /**
     * The grip is a hint rather than a requirement: a pointer that lands on a
     * button and travels drags the column too, and gives up on the button.
     */
    @Test
    public void aDragPastTheSlopAbandonsThePressAndMovesTheColumn() {
        final Harness h = bar();
        final float[] p = button(h, 0);
        final float was = h.toolbar.top();
        h.down(0, p[0], p[1]);
        h.move(0, p[0], p[1] + h.cfg.toolbarDragSlopPx + 5);
        assertTrue(h.toolbar.dragging());
        assertNull(h.toolbar.pressedItem());
        h.move(0, p[0], p[1] + 200);
        h.up(0, p[0], p[1] + 200);
        assertEquals(was + 200, h.toolbar.top(), 1.0f);
        assertEquals("the move is reported, the button is not",
                1, h.toolbarTaps.size());
        assertTrue(h.toolbarTaps.get(0).startsWith("toolbar moved"));
    }

    /** Inside the slop it is still a press. */
    @Test
    public void aTwitchIsStillAPress() {
        final Harness h = bar();
        final float[] p = button(h, 1);
        h.down(0, p[0], p[1]);
        h.move(0, p[0], p[1] + h.cfg.toolbarDragSlopPx - 1);
        h.up(0, p[0], p[1] + h.cfg.toolbarDragSlopPx - 1);
        assertEquals(List.of("toolbar information"), h.toolbarTaps);
    }

    /** A pointer on the grip is dragging from the first pixel. */
    @Test
    public void aTouchOnTheGripDragsAtOnce() {
        final Harness h = bar();
        final Toolbar.Bounds g = h.toolbar.grip();
        h.down(0, g.centreX(), g.centreY());
        assertTrue(h.toolbar.dragging());
        h.up(0);
        assertEquals(1, h.toolbarTaps.size());
    }

    @Test
    public void theColumnClampsAtBothEndsOfItsBand() {
        final Harness h = bar();
        final Toolbar.Bounds g = h.toolbar.grip();
        h.down(0, g.centreX(), g.centreY());
        h.move(0, g.centreX(), -5000);
        assertEquals(0f, h.toolbar.top(), 0.01f);
        assertEquals(0f, h.toolbar.position(), 0.001f);
        h.move(0, g.centreX(), 5000);
        assertEquals(h.viewH, h.toolbar.bottom(), 0.01f);
        assertEquals(1f, h.toolbar.position(), 0.001f);
        h.up(0);
    }

    /**
     * The band it may be dragged in ends where something else covers the window,
     * such as an input method's.
     */
    @Test
    public void theKeyboardTakesTheBottomOfTheBand() {
        final Harness h = bar();
        final float keyboard = h.cfg.dp(200);
        h.toolbar.setInsets(0, 0, 0, keyboard);
        h.toolbar.setPosition(1f);
        assertEquals(h.viewH - keyboard, h.toolbar.bottom(), 0.01f);
    }

    /** The position is a fraction of that band, so a rotation keeps it sensible. */
    @Test
    public void thePositionRoundTripsThroughItsFraction() {
        final Harness h = bar();
        h.toolbar.setPosition(0.25f);
        final float top = h.toolbar.top();
        h.toolbar.setViewSize(h.viewH, h.viewW);   // a rotation
        h.toolbar.setViewSize(h.viewW, h.viewH);
        assertEquals(0.25f, h.toolbar.position(), 0.001f);
        assertEquals(top, h.toolbar.top(), 0.01f);
    }

    /** A band with no room in it puts the column at the top rather than nowhere. */
    @Test
    public void aBandWithNoRoomClampsToTheTop() {
        final Harness h = bar();
        h.toolbar.setInsets(0, 0, 0, h.viewH);
        h.toolbar.setPosition(1f);
        assertEquals(0f, h.toolbar.top(), 0.01f);
    }

    // ---- the other edge ----------------------------------------------------

    /** Dragged past the middle it is on the right edge, and says so when let go of. */
    @Test
    public void aDragPastTheMiddleMovesItToTheOtherEdge() {
        final Harness h = bar();
        final Toolbar.Bounds g = h.toolbar.grip();
        final float y = g.centreY(), top = h.toolbar.top();
        h.down(0, g.centreX(), y);
        h.move(0, h.viewW / 2f - 10, y);
        assertEquals(0f, h.toolbar.left(), 0.01f);
        h.move(0, h.viewW / 2f + 10, y);
        assertTrue(h.toolbar.onRight());
        assertEquals(h.viewW, h.toolbar.right(), 0.01f);
        assertEquals(h.cfg.dp(44), h.toolbar.right() - h.toolbar.left(), 0.01f);
        assertEquals("only sideways", top, h.toolbar.top(), 0.01f);
        h.up(0, h.viewW / 2f + 10, y);
        assertEquals(1, h.toolbarTaps.size());
        assertTrue(h.toolbarTaps.get(0).endsWith(" right"));
    }

    /** ... and back again, from a button and with no vertical movement. */
    @Test
    public void aSidewaysDragFromAButtonBringsItBack() {
        final Harness h = bar();
        h.toolbar.setOnRight(true);
        final float[] p = button(h, 0);
        h.down(0, p[0], p[1]);
        h.move(0, 100, p[1]);
        assertTrue(h.toolbar.dragging());
        h.up(0, 100, p[1]);
        assertFalse(h.toolbar.onRight());
        assertEquals(0f, h.toolbar.left(), 0.01f);
        assertEquals("the move is reported, the button is not", 1, h.toolbarTaps.size());
        assertFalse(h.toolbarTaps.get(0).endsWith(" right"));
    }

    /** The buttons work there, and the left edge is the desktop's again. */
    @Test
    public void theButtonsAreWhereTheColumnIs() {
        final Harness h = bar();
        final float[] left = button(h, 0);
        h.toolbar.setOnRight(true);
        final float[] right = button(h, 0);
        h.down(0, left[0], left[1]).up(0);
        assertEquals(List.of(), h.toolbarTaps);
        h.down(0, right[0], right[1]).up(0);
        assertEquals(List.of("toolbar disconnect"), h.toolbarTaps);
    }

    /** What covers the right edge moves the column off it, and only there. */
    @Test
    public void theRightInsetAppliesOnTheRight() {
        final Harness h = bar();
        h.toolbar.setInsets(0, 0, 150, 0);
        assertEquals(0f, h.toolbar.left(), 0.01f);
        h.toolbar.setOnRight(true);
        assertEquals(h.viewW - 150, h.toolbar.right(), 0.01f);
        assertEquals(h.toolbar.left(), h.toolbar.items().get(0).left(), 0.01f);
    }

    // ---- the item list is the caller's -------------------------------------

    /**
     * Nothing assumes four.
     */
    @Test
    public void aListOfOneWorks() {
        final Harness h = new Harness()
                .withToolbar(List.of(new Toolbar.Item("disconnect", "disconnect"))).reset();
        assertEquals(1, h.toolbar.items().size());
        assertEquals(h.cfg.dp(44) + h.cfg.dp(24),
                h.toolbar.bottom() - h.toolbar.top(), 0.01f);
        final float[] p = button(h, 0);
        h.down(0, p[0], p[1]).up(0);
        assertEquals(List.of("toolbar disconnect"), h.toolbarTaps);
    }

    /** Hidden, it claims nothing: the touch belongs to the desktop again. */
    @Test
    public void aHiddenColumnClaimsNothing() {
        final Harness h = bar();
        final float[] p = button(h, 0);
        h.toolbar.setVisible(false);
        h.down(0, p[0], p[1]).up(0);
        assertEquals(List.of(), h.toolbarTaps);
        assertFalse(h.mouse.isEmpty());
    }

    // ---- the mouse --------------------------------------------------------------

    /** Move the drawn cursor to a point of the view, and forget how it got there. */
    private static void point(Harness h, float x, float y) {
        h.cursor.pointAt(h.viewport.toDesktopX(x), h.viewport.toDesktopY(y));
        h.frame().reset();
    }

    @Test
    public void aClickWithTheCursorOnAButtonPressesIt() {
        final Harness h = bar();
        final float[] p = button(h, 1);
        point(h, p[0], p[1]);
        h.physicalMouse.buttonState(1);
        assertEquals(h.toolbar.items().get(1).item(), h.toolbar.pressedItem());
        h.physicalMouse.buttonState(0);
        assertEquals(List.of("toolbar information"), h.toolbarTaps);
        assertEquals("the desktop was not clicked", List.of(), h.mouse);
    }

    @Test
    public void theButtonUnderTheCursorIsKnown() {
        final Harness h = bar();
        final float[] p = button(h, 2);
        assertEquals(h.toolbar.items().get(2).item(), h.toolbar.at(p[0], p[1]));
        assertNull("not the grip", h.toolbar.at(p[0], h.toolbar.grip().centreY()));
        assertNull("nor beside it", h.toolbar.at(h.toolbar.right() + 1, p[1]));
        h.toolbar.setVisible(false);
        assertNull(h.toolbar.at(p[0], p[1]));
    }

    /** Only the left button is the toolbar's, and only on the toolbar. */
    @Test
    public void everyOtherClickIsTheDesktops() {
        final Harness h = bar();
        final float[] p = button(h, 1);
        point(h, p[0], p[1]);
        h.physicalMouse.buttonState(2);
        h.physicalMouse.buttonState(0);
        point(h, h.toolbar.right() + 10, p[1]);
        h.physicalMouse.buttonState(1);
        h.physicalMouse.buttonState(0);
        assertEquals(List.of("phys down LEFT", "phys up LEFT"), h.mouse);
        assertEquals(List.of(), h.toolbarTaps);
    }

    /** A desktop that all fits stays put, so the cursor can carry the column. */
    @Test
    public void theMouseDragsItToo() {
        final Harness h = bar();
        h.viewport.setDesktopSize(Harness.VIEW_W, Harness.VIEW_H);
        h.viewport.centreOn(0, 0);
        final Toolbar.Bounds g = h.toolbar.grip();
        final float top = h.toolbar.top();
        point(h, g.centreX(), g.centreY());
        h.physicalMouse.buttonState(1);
        h.physicalMouse.motion(0, 100);
        assertEquals(top + 100, h.toolbar.top(), 1.0f);
        h.physicalMouse.motion(Harness.VIEW_W - 200, 0);
        h.physicalMouse.buttonState(0);
        assertTrue(h.toolbar.onRight());
        assertEquals(1, h.toolbarTaps.size());
    }

    /** The window losing the focus is not a click on what is under the cursor. */
    @Test
    public void aCancelledClickPressesNothing() {
        final Harness h = bar();
        final float[] p = button(h, 0);
        point(h, p[0], p[1]);
        h.physicalMouse.buttonState(1);
        h.toolbarMouse.cancel();
        h.physicalMouse.cancel();
        assertEquals(List.of(), h.toolbarTaps);
        assertFalse(h.toolbar.touched());
        assertEquals(0, h.cursor.buttons());
    }
}
