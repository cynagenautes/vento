// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

/**
 * Where the keyboard's output goes: a keysym, an edge, and the identity of the
 * key the edge belongs to, which is what every remote-desktop protocol needs
 * even when it spells it differently.
 *
 * <p>Deliberately <em>not</em> a "type this character" call. A modifier is held
 * down at the far end for as long as it is held here, so presses and releases
 * have to be separable.
 *
 * <p>Keysyms are X11 keysyms ({@link Keysym}). A backend that speaks something
 * else translates; a backend that has no key for a given keysym drops it.
 *
 * <h2>The key id</h2>
 *
 * <p>{@link #keyUp} names a <em>key</em>, not a keysym, because that is what
 * the far end is keeping: RFB's own client-side keyboard state is a
 * {@code map<keycode, keysym>} of what is held, and a release looks the keycode
 * up and lets go of whatever keysym was recorded when it went down: the keycode
 * is the identity, the keysym only the payload. RealVNC's viewer passes the
 * keysym as the keycode too, which is safe only while no two keys with the same
 * keysym are held at once.
 *
 * <p>The id is opaque (any int, as long as the same key always uses the same
 * one), but every producer feeding one sink shares the space, so they have to
 * agree. Each in this project takes a base below and adds its own per-key number
 * to it; another would pick another base.
 */
public interface KeySink {

    /**
     * Android key events (a hardware keyboard's and the system IME's), plus the
     * key code.
     */
    int ID_SYSTEM_KEYBOARD = 0x0002_0000;

    /**
     * Text committed by the system IME. One id for all of it: a committed
     * character's press and release are adjacent with nothing in between, so
     * there is never more than one of them held.
     */
    int ID_TEXT = 0x0003_0000;

    void keyDown(int keysym, int keyId);

    void keyUp(int keyId);
}
