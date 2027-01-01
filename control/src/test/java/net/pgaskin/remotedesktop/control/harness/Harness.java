// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.harness;

import net.pgaskin.remotedesktop.control.CursorController;
import net.pgaskin.remotedesktop.control.Viewport;
import net.pgaskin.remotedesktop.control.input.Button;
import net.pgaskin.remotedesktop.control.input.Config;
import net.pgaskin.remotedesktop.control.input.KeySink;
import net.pgaskin.remotedesktop.control.input.Keysym;
import net.pgaskin.remotedesktop.control.input.MouseSink;
import net.pgaskin.remotedesktop.control.input.PhysicalKeyboard;
import net.pgaskin.remotedesktop.control.input.PhysicalMouse;
import net.pgaskin.remotedesktop.control.input.Toolbar;
import net.pgaskin.remotedesktop.control.input.ToolbarMouse;
import net.pgaskin.remotedesktop.control.input.TouchPanel;
import net.pgaskin.remotedesktop.control.input.Touchpad;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The input stack wired as a session wires it, on a virtual clock, with what
 * comes out of each end written down as readable strings.
 *
 * <p>A 2400×1080 view of a 2560×1440 desktop, at 1:1 and centred, at density
 * 2.625. The toolbar is there and hidden until {@link #withToolbar}.
 */
public final class Harness implements CursorController.PointerSink, TouchPanel.Sink, KeySink {

    public static final float DENSITY = 2.625f;
    public static final int VIEW_W = 2400, VIEW_H = 1080;
    public static final int DESKTOP_W = 2560, DESKTOP_H = 1440;

    public final FakeScheduler clock = new FakeScheduler();
    public final Config cfg = new Config(DENSITY);
    public final Viewport viewport = new Viewport(DENSITY);
    public final CursorController cursor = new CursorController(cfg, viewport, this, clock);
    public final Toolbar toolbar = new Toolbar(cfg);
    public final TouchPanel panel;
    public final ToolbarMouse toolbarMouse;
    public final PhysicalMouse physicalMouse;
    public final Touchpad touchpad;
    public final PhysicalKeyboard physicalKeys = new PhysicalKeyboard(cfg, this);
    public final int viewW = VIEW_W, viewH = VIEW_H;

    /** Whether the far end has a touch panel. */
    public boolean takesTouches;

    public final List<String> pointer = new ArrayList<>();     // x,y mask: what goes out
    public final List<String> fingers = new ArrayList<>();     // id PHASE x,y: the same, as touches
    public final List<String> mouse = new ArrayList<>();       // what the panel and the mouse did
    public final List<String> toolbarTaps = new ArrayList<>(); // toolbar <name>, and moved <f>
    public final List<String> keys = new ArrayList<>();        // key down <keysym name>
    public final Map<Integer, Integer> held = new LinkedHashMap<>(); // key id → its keysym

    public Harness() {
        viewport.setDesktopSize(DESKTOP_W, DESKTOP_H);
        viewport.setViewSize(VIEW_W, VIEW_H);
        viewport.centreOn(DESKTOP_W / 2f, DESKTOP_H / 2f, 1.0f);
        cursor.setPosition(DESKTOP_W / 2f, DESKTOP_H / 2f);
        toolbar.setViewSize(VIEW_W, VIEW_H);
        toolbar.setItems(Toolbar.standard());
        toolbar.setListener(new Toolbar.Listener() {
            @Override
            public void toolbarChanged() {
            }

            @Override
            public void toolbarAction(String name) {
                toolbarTaps.add("toolbar " + name);
            }

            @Override
            public void toolbarMoved(float fraction, boolean right) {
                toolbarTaps.add(fmt("toolbar moved %.3f", fraction) + (right ? " right" : ""));
            }
        });
        panel = new TouchPanel(toolbar, viewport, cursor,
                logged("", cursor.newButtonSource()), this);
        toolbarMouse = new ToolbarMouse(toolbar, cursor,
                logged("phys ", cursor.newButtonSource()));
        physicalMouse = new PhysicalMouse(cfg, toolbarMouse);
        touchpad = new Touchpad(cfg, physicalMouse);
    }

    public Harness withToolbar() {
        toolbar.setVisible(true);
        return this;
    }

    public Harness withToolbar(List<Toolbar.Item> items) {
        toolbar.setItems(items);
        return withToolbar();
    }

    /** Forget everything recorded so far. */
    public Harness reset() {
        pointer.clear();
        fingers.clear();
        mouse.clear();
        toolbarTaps.clear();
        keys.clear();
        return this;
    }

    private MouseSink logged(String who, MouseSink next) {
        return new MouseSink() {
            @Override
            public void mouseMove(float dx, float dy) {
                mouse.add(who + fmt("move %.2f,%.2f", dx, dy));
                next.mouseMove(dx, dy);
            }

            @Override
            public void mouseDown(int mask) {
                mouse.add(who + "down " + Button.maskName(mask));
                next.mouseDown(mask);
            }

            @Override
            public void mouseUp(int mask) {
                mouse.add(who + "up " + Button.maskName(mask));
                next.mouseUp(mask);
            }

            @Override
            public void mouseWheel(float horizontal, float vertical) {
                mouse.add(who + fmt("wheel %.2f,%.2f", horizontal, vertical));
                next.mouseWheel(horizontal, vertical);
            }
        };
    }

    // ---- the far end ------------------------------------------------------------

    @Override
    public void pointerEvent(float x, float y, int buttons) {
        pointer.add(fmt("%.0f,%.0f %s", x, y, Button.maskName(buttons)));
    }

    @Override
    public void pointerEventRelative(int dx, int dy, int buttons) {
        pointer.add(fmt("rel %d,%d %s", dx, dy, Button.maskName(buttons)));
    }

    @Override
    public void wheelEvent(int horizontal, int vertical) {
        pointer.add(fmt("wheel %d,%d", horizontal, vertical));
    }

    @Override
    public boolean takesTouches() {
        return takesTouches;
    }

    @Override
    public void touch(int finger, TouchPanel.Phase phase, float x, float y) {
        fingers.add(fmt("%d %s %.0f,%.0f", finger, phase, x, y));
    }

    /**
     * The far end's own bookkeeping: a release names a key and lets go of the
     * keysym that key went down with. Modelling it here rather than logging the
     * raw id keeps the assertions readable <em>and</em> makes a mispaired id show
     * up, as {@code key up ?}.
     */
    @Override
    public void keyDown(int keysym, int keyId) {
        held.put(keyId, keysym);
        keys.add("key down " + Keysym.name(keysym));
    }

    @Override
    public void keyUp(int keyId) {
        final Integer keysym = held.remove(keyId);
        keys.add("key up " + (keysym == null ? "?" : Keysym.name(keysym)));
    }

    // ---- driving ------------------------------------------------------------------

    private final Map<Integer, float[]> down = new LinkedHashMap<>();

    public Harness down(int id, float x, float y) {
        down.put(id, new float[]{x, y});
        panel.down(id, x, y);
        return frame();
    }

    public Harness move(int id, float x, float y) {
        down.put(id, new float[]{x, y});
        // Every finger that is down is in the event, as in a MotionEvent.
        down.forEach((i, p) -> panel.move(i, p[0], p[1]));
        return frame();
    }

    public Harness up(int id) {
        final float[] p = down.remove(id);
        panel.up(id, p[0], p[1]);
        return frame();
    }

    /** Lift somewhere other than where the finger last was, in one event. */
    public Harness up(int id, float x, float y) {
        down.put(id, new float[]{x, y});
        return up(id);
    }

    public Harness cancel() {
        down.clear();
        panel.cancelAll();
        return frame();
    }

    /** Let what is waiting for the next frame go out. */
    public Harness frame() {
        clock.advance(clock.frameMs);
        return this;
    }

    private static String fmt(String f, Object... args) {
        return String.format(Locale.ROOT, f, args);
    }
}
