// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import net.pgaskin.remotedesktop.control.harness.Harness;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A trackpad of 120 by 71 mm, which is a tablet keyboard's, touched in millimetres. */
public class TouchpadTest {

    private static final float W = 120, H = 71;
    private static final int PUSH = 1;

    private final Harness h = new Harness().reset();
    private final Map<Integer, float[]> on = new TreeMap<>();
    private int buttons;
    private long now = 10_000;

    {
        h.touchpad.setSize(W, H);
    }

    private void send() {
        final int[] ids = new int[on.size()];
        final float[] xs = new float[on.size()], ys = new float[on.size()];
        int n = 0;
        for (Map.Entry<Integer, float[]> e : on.entrySet()) {
            ids[n] = e.getKey();
            xs[n] = e.getValue()[0];
            ys[n++] = e.getValue()[1];
        }
        h.touchpad.update(now, n, ids, xs, ys, buttons);
        now += 8;
    }

    private void put(int id, float x, float y) {
        on.put(id, new float[] {x, y});
        send();
    }

    private void lift(int id) {
        on.remove(id);
        send();
    }

    private void button(int state) {
        buttons = state;
        send();
    }

    /** Move every finger on the pad together, in steps of a fifth of a millimetre. */
    private void slide(float dx, float dy) {
        final int steps = Math.max(1, (int) (Math.hypot(dx, dy) * 5));
        for (int i = 0; i < steps; i++) {
            on.values().forEach(p -> {
                p[0] += dx / steps;
                p[1] += dy / steps;
            });
            send();
        }
    }

    private List<String> clicks() {
        final List<String> l = new ArrayList<>();
        for (String e : h.mouse) {
            if (e.startsWith("phys down") || e.startsWith("phys up")) {
                l.add(e.substring(5));
            }
        }
        return l;
    }

    private float[] moved(String what) {
        final float[] sum = new float[2];
        for (String e : h.mouse) {
            if (e.startsWith("phys " + what + " ")) {
                final String[] xy = e.substring(6 + what.length()).split(",");
                sum[0] += Float.parseFloat(xy[0]);
                sum[1] += Float.parseFloat(xy[1]);
            }
        }
        return sum;
    }

    private void push(float x, float y) {
        on.clear();
        put(0, x, y);
        now += 300; // not a tap
        send();
        button(PUSH);
        button(0);
        lift(0);
    }

    // ---- the edges ---------------------------------------------------------------

    /** The reason for all of this: the pad works from edge to edge. */
    @Test
    public void aFingerMovesTheCursorWhereverItLands() {
        for (float[] p : new float[][] {
                {1, 30}, {W - 1, 30}, {60, 1}, {60, H - 1}, {1, 1}, {W - 1, H - 1}, {60, 30}}) {
            h.reset();
            put(0, p[0], p[1]);
            slide(p[0] < 60 ? 10 : -10, 0);
            final float x = moved("move")[0];
            assertEquals("from " + p[0] + "," + p[1], 10 * Touchpad.PX_PER_MM, Math.abs(x), 50);
            lift(0);
        }
        assertEquals("and none of it was a click", List.of(), clicks());
    }

    // ---- pushing -----------------------------------------------------------------

    @Test
    public void theLowerRightIsTheRightButton() {
        for (float[] p : new float[][] {{W - 1, H - 1}, {61, H - 1}, {W - 1, 50}, {90, 60}}) {
            h.reset();
            push(p[0], p[1]);
            assertEquals(p[0] + "," + p[1], List.of("down RIGHT", "up RIGHT"), clicks());
        }
        for (float[] p : new float[][] {{1, H - 1}, {59, H - 1}, {W - 1, 49}, {60, 30}, {1, 1}}) {
            h.reset();
            push(p[0], p[1]);
            assertEquals(p[0] + "," + p[1], List.of("down LEFT", "up LEFT"), clicks());
        }
    }

    @Test
    public void twoFingersSideBySideAreTheRightButton() {
        put(0, 30, 20);
        put(1, 50, 24);
        button(PUSH);
        button(0);
        assertEquals(List.of("down RIGHT", "up RIGHT"), clicks());
    }

    @Test
    public void threeAreTheMiddleOne() {
        put(0, 30, 20);
        put(1, 50, 24);
        put(2, 70, 24);
        button(PUSH);
        button(0);
        assertEquals(List.of("down MIDDLE", "up MIDDLE"), clicks());
    }

    /** A finger on the pad and a thumb that clicks: it is the thumb that counts. */
    @Test
    public void aThumbClicksWhereItIs() {
        put(0, 90, 20);
        slide(-5, 0);
        put(1, 30, 65);
        button(PUSH);
        button(0);
        assertEquals(List.of("down LEFT", "up LEFT"), clicks());
    }

    /** A pad with two real buttons knows which was pressed. */
    @Test
    public void aButtonOfItsOwnIsBelieved() {
        put(0, 10, 10);
        button(2);
        button(0);
        assertEquals(List.of("down RIGHT", "up RIGHT"), clicks());
    }

    @Test
    public void pushingDoesNotMoveTheCursor() {
        put(0, 30, 30);
        now += 300;
        button(PUSH);
        slide(0.6f, 0.9f);
        button(0);
        slide(-0.4f, -0.8f);
        lift(0);
        assertEquals(0, moved("move")[0], 0);
        assertEquals(0, moved("move")[1], 0);
        assertEquals(List.of("down LEFT", "up LEFT"), clicks());
    }

    @Test
    public void pushingAndMovingIsADrag() {
        put(0, 30, 30);
        button(PUSH);
        slide(20, 0);
        assertEquals(List.of("down LEFT"), clicks());
        assertEquals(20 * Touchpad.PX_PER_MM, moved("move")[0], 100);
        // Another finger carries on where the first has run out of pad.
        put(1, 20, 30);
        on.get(1)[0] += 0;
        h.reset();
        for (int i = 0; i < 50; i++) {
            on.get(1)[0] += 0.2f;
            send();
        }
        assertEquals(10 * Touchpad.PX_PER_MM, moved("move")[0], 50);
        button(0);
        assertEquals(List.of("up LEFT"), clicks());
    }

    // ---- tapping -------------------------------------------------------------------

    @Test
    public void tapsAreClicks() {
        for (int n = 1; n <= 3; n++) {
            h.reset();
            for (int i = 0; i < n; i++) {
                put(i, 30 + 20 * i, 30);
            }
            now += 50;
            for (int i = 0; i < n; i++) {
                lift(i);
            }
            final String b = List.of("LEFT", "RIGHT", "MIDDLE").get(n - 1);
            assertEquals(List.of("down " + b, "up " + b), clicks());
        }
        h.reset();
        h.cfg.touchpadTap = false;
        put(0, 30, 30);
        lift(0);
        assertEquals("unless it is off", List.of(), clicks());
    }

    @Test
    public void aTouchThatIsLongOrMovesIsNotATap() {
        put(0, 30, 30);
        now += 300;
        lift(0);
        put(0, 30, 30);
        slide(3, 0);
        lift(0);
        assertEquals(List.of(), clicks());
    }

    /** One hand on the keys: a brush of the pad neither clicks nor moves. */
    @Test
    public void aBrushWhileTypingIsNothing() {
        h.touchpad.typed(now - 100);
        put(0, 60, 5);
        slide(2, 1);
        lift(0);
        assertEquals(List.of(), h.mouse);
        put(0, 60, 30);
        slide(20, 0);
        assertTrue("but a finger that goes somewhere is one", moved("move")[0] > 500);
    }

    // ---- scrolling -----------------------------------------------------------------

    /** The page goes with the fingers, and a wheel's up is a page that comes down. */
    @Test
    public void twoFingersScroll() {
        put(0, 40, 20);
        put(1, 60, 20);
        slide(1, 20);
        assertEquals(20 * Touchpad.NOTCHES_PER_MM, moved("wheel")[1], 0.3f);
        assertEquals("in a straight line", 0, moved("wheel")[0], 0);
        h.reset();
        lift(1);
        slide(0, 1);
        lift(0);
        assertEquals("and the last finger off does not move the cursor",
                List.of(), h.mouse);

        put(0, 40, 20);
        put(1, 60, 20);
        slide(20, 1);
        assertEquals(-20 * Touchpad.NOTCHES_PER_MM, moved("wheel")[0], 0.3f);
    }

    @Test
    public void aRestingThumbIsNotAScroll() {
        put(1, 50, 68);
        now += 500;
        send();
        put(0, 60, 20);
        for (int i = 0; i < 50; i++) {
            on.get(0)[0] += 0.2f;
            send();
        }
        assertEquals(0, moved("wheel")[1], 0);
        assertTrue(moved("move")[0] > 400);
    }

    // ---- being left ------------------------------------------------------------------

    @Test
    public void nothingIsLeftHeld() {
        put(0, 30, 30);
        button(PUSH);
        h.touchpad.cancel();
        assertEquals(List.of("down LEFT", "up LEFT"), clicks());
        h.touchpad.cancel();
        assertEquals(List.of("down LEFT", "up LEFT"), clicks());
    }

    /** A sensor is never still, and a cursor should be. */
    @Test
    public void aStillFingerIsStill() {
        put(0, 30, 30);
        slide(10, 0);
        h.reset();
        for (int i = 0; i < 100; i++) {
            on.get(0)[0] += i % 2 == 0 ? 0.05f : -0.05f;
            send();
        }
        assertTrue(h.mouse.toString(), Math.abs(moved("move")[0]) < 5);
    }
}
