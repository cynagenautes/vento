// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import net.pgaskin.remotedesktop.control.harness.Harness;

import org.junit.Test;

import java.util.List;

/**
 * Fingers on the screen. The harness shows the middle of its desktop at 1:1, so
 * a point of the view is a point of the desktop 80 to the right and 180 down.
 */
public class TouchPanelTest {

    private static final int OX = 80, OY = 180;

    private static Harness touching() {
        final Harness h = new Harness().reset();
        h.takesTouches = true;
        return h;
    }

    // ---- a far end with a touch panel -------------------------------------------

    @Test
    public void everyFingerGoesOutAsItIs() {
        final Harness h = touching();
        h.down(0, 100, 200).down(1, 300, 400);
        h.move(1, 310, 400);
        h.up(0).up(1);
        assertEquals(List.of(
                "0 DOWN " + (100 + OX) + "," + (200 + OY),
                "1 DOWN " + (300 + OX) + "," + (400 + OY),
                // Only the one that moved, though both are in the event.
                "1 MOVE " + (310 + OX) + "," + (400 + OY),
                "0 UP " + (100 + OX) + "," + (200 + OY),
                "1 UP " + (310 + OX) + "," + (400 + OY)), h.fingers);
        assertEquals("and none of it is a pointer's", List.of(), h.pointer);
        assertEquals(List.of(), h.mouse);
    }

    /** The point under the finger, wherever the desktop is and however big. */
    @Test
    public void aPointIsTheDesktopsWhateverTheZoom() {
        final Harness h = touching();
        h.viewport.centreOn(1000, 700, 2.0f);
        h.down(0, Harness.VIEW_W / 2f, Harness.VIEW_H / 2f);
        assertEquals(List.of("0 DOWN 1000,700"), h.fingers);
    }

    /** A far end that changes its mind in the middle does not get half a gesture. */
    @Test
    public void aGestureStaysWhatItStartedAs() {
        final Harness h = touching();
        h.down(0, 100, 200);
        h.takesTouches = false;
        h.down(1, 300, 400);
        h.up(1).up(0);
        assertEquals(4, h.fingers.size());
        assertEquals(List.of(), h.pointer);
        h.down(0, 100, 200);
        assertEquals("the next one is a pointer's", 4, h.fingers.size());
        assertEquals(List.of("down LEFT"), h.mouse);
    }

    @Test
    public void aFingerThatSlidesOffTheDesktopStaysAtItsEdge() {
        final Harness h = touching();
        h.viewport.setDesktopSize(1000, 600);
        h.viewport.centreOn(500, 300, 1.0f);   // 700 and 240 of blank around it
        h.down(0, 800, 500).move(0, 10, 500);
        assertEquals(List.of("0 DOWN 100,260", "0 MOVE 0,260"), h.fingers);
    }

    /** The system decides it was a palm, or the session is left. */
    @Test
    public void aCancelIsNotALift() {
        final Harness h = touching();
        h.down(0, 100, 200).down(1, 300, 400);
        h.reset();
        h.panel.cancel(1);
        assertEquals(List.of("1 CANCEL 380,580"), h.fingers);
        h.cancel();
        assertEquals(List.of("1 CANCEL 380,580", "0 CANCEL 180,380"), h.fingers);
        h.reset().cancel();
        assertEquals("and nothing is left to cancel", List.of(), h.fingers);
    }

    // ---- a far end without one ----------------------------------------------------

    @Test
    public void aTapIsAClickWhereTheFingerIs() {
        final Harness h = new Harness().reset();
        final float ox = h.viewport.originX(), oy = h.viewport.originY();
        h.down(0, 100, 200).up(0);
        // The pointer is there before it is pressed.
        assertEquals(List.of("180,380 -", "180,380 LEFT", "180,380 -"), h.pointer);
        assertEquals("the desktop stays under the finger", ox, h.viewport.originX(), 0.01f);
        assertEquals(oy, h.viewport.originY(), 0.01f);
        assertEquals(List.of(), h.fingers);
    }

    @Test
    public void aStrokeIsADrag() {
        final Harness h = new Harness().reset();
        h.down(0, 100, 200).move(0, 150, 220).up(0, 160, 230);
        assertEquals(List.of("180,380 -", "180,380 LEFT", "230,400 LEFT",
                "240,410 LEFT", "240,410 -"), h.pointer);
    }

    /** A hand resting on the screen is not a second pointer. */
    @Test
    public void anotherFingerIsIgnored() {
        final Harness h = new Harness().reset();
        h.down(0, 100, 200).down(1, 300, 400).move(1, 500, 500).up(1);
        assertEquals(List.of("down LEFT"), h.mouse);
        h.up(0);
        assertEquals(List.of("down LEFT", "up LEFT"), h.mouse);
        assertEquals(0, h.cursor.buttons());
    }

    /** Its button is its own: one the mouse holds stays down. */
    @Test
    public void aTapDuringAMouseHeldDragDoesNotReleaseIt() {
        final Harness h = new Harness();
        h.physicalMouse.buttonState(1);
        h.down(0, 100, 200).up(0);
        assertTrue(Button.LEFT.in(h.cursor.buttons()));
        h.physicalMouse.buttonState(0);
        assertEquals(0, h.cursor.buttons());
    }

    @Test
    public void aCancelLetsGoOfTheButton() {
        final Harness h = new Harness();
        h.down(0, 100, 200).cancel();
        assertEquals(0, h.cursor.buttons());
    }

    /** It cannot be told where to put a cursor of its own. */
    @Test
    public void nothingIsSentToAFarEndThatOwnsTheCursor() {
        final Harness h = new Harness();
        h.cursor.setRelative(true);
        h.reset().down(0, 100, 200).move(0, 150, 200).up(0);
        assertEquals(List.of(), h.pointer);
    }

    // ---- either ---------------------------------------------------------------------

    @Test
    public void besideTheDesktopThereIsNothingToTouch() {
        for (boolean touches : new boolean[]{false, true}) {
            final Harness h = new Harness();
            h.takesTouches = touches;
            h.viewport.setDesktopSize(1000, 600);
            h.viewport.centreOn(500, 300, 1.0f);
            h.reset().down(0, 100, 500).move(0, 800, 500).up(0);
            assertEquals(List.of(), h.fingers);
            assertEquals(List.of(), h.pointer);
        }
    }
}
