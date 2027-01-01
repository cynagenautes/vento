// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import net.pgaskin.remotedesktop.control.harness.Harness;

import org.junit.Test;

import java.util.List;

/**
 * The physical mouse: the button mask, the wheel, and the two things about it
 * that only exist because it is <em>not</em> a finger.
 */
public class PhysicalMouseTest {

    // MotionEvent button bits.
    private static final int PRIMARY = 1, SECONDARY = 2, TERTIARY = 4;
    private static final int BACK = 8, FORWARD = 16;

    private static Harness mouse() {
        final Harness h = new Harness().reset();
        h.cfg.fineScroll = false;
        return h;
    }

    // ---- buttons -----------------------------------------------------------

    @Test
    public void theThreeButtonsAreLeftRightMiddle() {
        // Android's secondary is RFB's *third* bit, the one place the two
        // orderings differ.
        assertEquals(Button.LEFT.mask(), PhysicalMouse.toRfbMask(PRIMARY));
        assertEquals(Button.RIGHT.mask(), PhysicalMouse.toRfbMask(SECONDARY));
        assertEquals(Button.MIDDLE.mask(), PhysicalMouse.toRfbMask(TERTIARY));
        assertEquals(Button.BACK.mask(), PhysicalMouse.toRfbMask(BACK));
        assertEquals(Button.FORWARD.mask(), PhysicalMouse.toRfbMask(FORWARD));
    }

    @Test
    public void theWholeStateArrivesAtOnceAndOnlyTheChangeIsSent() {
        final Harness h = mouse();
        h.physicalMouse.buttonState(PRIMARY);
        h.physicalMouse.buttonState(PRIMARY);           // no change: nothing
        h.physicalMouse.buttonState(PRIMARY | SECONDARY);
        h.physicalMouse.buttonState(0);
        assertEquals(List.of("phys down LEFT", "phys down RIGHT", "phys up LEFT+RIGHT"),
                h.mouse);
    }

    /**
     * A chord that swaps one button for another releases first. The far end sees
     * a mask, so pressing before releasing would show both held for one event.
     * On a desktop that is a middle-click emulation or a drag that never
     * started.
     */
    @Test
    public void aSwapReleasesBeforeItPresses() {
        final Harness h = mouse();
        h.physicalMouse.buttonState(PRIMARY);
        h.reset();
        h.physicalMouse.buttonState(SECONDARY);
        assertEquals(List.of("phys up LEFT", "phys down RIGHT"), h.mouse);
    }

    @Test
    public void cancelLetsGoOfWhatIsHeldThere() {
        final Harness h = mouse();
        h.physicalMouse.buttonState(PRIMARY | TERTIARY);
        h.reset();
        h.physicalMouse.cancel();
        assertEquals(List.of("phys up LEFT+MIDDLE"), h.mouse);
        assertEquals(0, h.cursor.buttons());
        // And a second cancel is not a second release.
        h.reset();
        h.physicalMouse.cancel();
        assertEquals(List.of(), h.mouse);
    }

    // ---- motion ------------------------------------------------------------

    @Test
    public void motionGoesThroughUnacceleratedAndDrivesTheSameViewport() {
        final Harness h = mouse();
        final float x0 = h.cursor.x();
        h.physicalMouse.motion(40, 0);
        // 1:1 at scale 1: the system has already applied its own curve.
        assertEquals(x0 + 40, h.cursor.x(), 0.001f);
        assertEquals(List.of("phys move 40.00,0.00"), h.mouse);
    }

    @Test
    public void speedIsTheOnlyDial() {
        final Harness h = mouse();
        h.cfg.mouseSpeed = 2.0f;
        final float x0 = h.cursor.x();
        h.physicalMouse.motion(10, 0);
        assertEquals(x0 + 20, h.cursor.x(), 0.001f);
    }

    @Test
    public void aStationaryMouseSendsNothing() {
        final Harness h = mouse();
        h.physicalMouse.motion(0, 0);
        assertEquals(List.of(), h.mouse);
    }

    /** A release that never arrived must not swallow the next click. */
    @Test
    public void aPressAfterALostReleaseIsStillAPress() {
        final Harness h = mouse();
        h.physicalMouse.pointerDown(1);
        h.physicalMouse.buttonState(1);   // the button press that follows a down
        assertEquals(List.of("phys down LEFT"), h.mouse);
        h.reset();

        h.physicalMouse.pointerDown(1);
        h.physicalMouse.buttonState(1);
        h.physicalMouse.buttonState(0);
        assertEquals(List.of("phys up LEFT", "phys down LEFT", "phys up LEFT"), h.mouse);
        h.reset();

        h.physicalMouse.pointerDown(1);
        h.physicalMouse.pointerDown(2);
        assertEquals("nor become a chord",
                List.of("phys down LEFT", "phys up LEFT", "phys down RIGHT"), h.mouse);
    }

    // ---- the wheel ---------------------------------------------------------

    @Test
    public void oneNotchIsOneClickAndTheAxisIsInverted() {
        final Harness h = mouse();
        // Android's VSCROLL is positive *up*; the wheel buttons count down.
        h.physicalMouse.scroll(0, -1);
        assertEquals(List.of("phys down WHEEL_DOWN", "phys up WHEEL_DOWN"),
                h.mouse);
        h.reset();
        h.physicalMouse.scroll(0, 1);
        assertEquals(List.of("phys down WHEEL_UP", "phys up WHEEL_UP"),
                h.mouse);
    }

    /**
     * A high-resolution wheel sends fractions of a notch. Rounding each event
     * would give either a click per event or none at all; accumulating gives the
     * same number of clicks per turn as a detented wheel.
     */
    @Test
    public void fractionsOfANotchAccumulateIntoWholeClicks() {
        final Harness h = mouse();
        for (int i = 0; i < 3; i++) {
            h.physicalMouse.scroll(0, -0.25f);
        }
        assertEquals(List.of(), h.mouse);
        h.physicalMouse.scroll(0, -0.25f);
        assertEquals(List.of("phys down WHEEL_DOWN", "phys up WHEEL_DOWN"),
                h.mouse);
    }

    /** Where the far end takes them, the fractions go as they came. */
    @Test
    public void aFineWheelIsSentAsItTurns() {
        final Harness h = mouse();
        h.cfg.fineScroll = true;
        h.physicalMouse.scroll(0, -0.25f);
        assertEquals("down is negative, as Windows counts",
                List.of("phys wheel 0.00,-0.25"), h.mouse);
        assertTrue(h.pointer.toString(), h.pointer.contains("wheel 0,-30"));

        h.frame().reset();
        h.cfg.naturalScrolling = true;
        h.cfg.mouseWheelStep = 2.0f;
        h.physicalMouse.scroll(1, -1);
        assertTrue(h.pointer.toString(), h.pointer.contains("wheel -60,60"));
    }

    /** Less than the far end can be told is owed rather than lost. */
    @Test
    public void nothingOfAFineWheelIsLost() {
        final Harness h = mouse();
        h.cfg.fineScroll = true;
        for (int i = 0; i < 1000; i++) {
            h.physicalMouse.scroll(0, 1 / 256f);
            h.clock.advance(1);
        }
        h.clock.advance(100);
        int total = 0;
        int events = 0;
        for (String e : h.pointer) {
            if (e.startsWith("wheel 0,")) {
                total += Integer.parseInt(e.substring("wheel 0,".length()));
                events++;
            }
        }
        assertEquals(1000 * 120 / 256f, total, 1.0f);
        assertTrue("paced: " + events, events <= 126);
    }

    @Test
    public void aFastFlickOfTheWheelIsSeveralClicks() {
        final Harness h = mouse();
        h.physicalMouse.scroll(0, -3);
        assertEquals(6, h.mouse.size());   // three down/up pairs
    }

    @Test
    public void gearingIsNotchesPerClick() {
        final Harness h = mouse();
        h.cfg.mouseWheelStep = 2.0f;
        h.physicalMouse.scroll(0, -1);
        assertEquals(List.of(), h.mouse);
        h.physicalMouse.scroll(0, -1);
        assertEquals(List.of("phys down WHEEL_DOWN", "phys up WHEEL_DOWN"),
                h.mouse);
    }

    @Test
    public void theHorizontalAxisIsNotInverted() {
        final Harness h = mouse();
        h.physicalMouse.scroll(1, 0);
        assertEquals(List.of("phys down WHEEL_RIGHT", "phys up WHEEL_RIGHT"),
                h.mouse);
    }

    @Test
    public void naturalScrollingFlipsBoth() {
        final Harness h = mouse();
        h.cfg.naturalScrolling = true;
        h.physicalMouse.scroll(0, -1);
        assertEquals(List.of("phys down WHEEL_UP", "phys up WHEEL_UP"),
                h.mouse);
    }

    @Test
    public void cancelForgetsAPartialNotch() {
        final Harness h = mouse();
        h.physicalMouse.scroll(0, -0.5f);
        h.physicalMouse.cancel();
        h.reset();
        h.physicalMouse.scroll(0, -0.5f);
        assertEquals("half a notch either side of a cancel is not a click",
                List.of(), h.mouse);
    }
}
