// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: GPL-3.0-or-later

package net.pgaskin.remotedesktop.session;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import net.pgaskin.remotedesktop.AppSettings;
import net.pgaskin.remotedesktop.InputSettings;
import net.pgaskin.remotedesktop.backend.Backend;
import net.pgaskin.remotedesktop.backend.DesktopSizes;
import net.pgaskin.remotedesktop.backend.Monitor;
import net.pgaskin.remotedesktop.control.CursorController;
import net.pgaskin.remotedesktop.control.Viewport;
import net.pgaskin.remotedesktop.control.input.AndroidScheduler;
import net.pgaskin.remotedesktop.control.input.Config;
import net.pgaskin.remotedesktop.control.input.KeySink;
import net.pgaskin.remotedesktop.control.input.PhysicalKeyboard;
import net.pgaskin.remotedesktop.control.input.PhysicalMouse;
import net.pgaskin.remotedesktop.control.input.Toolbar;
import net.pgaskin.remotedesktop.control.input.ToolbarMouse;
import net.pgaskin.remotedesktop.control.input.TouchPanel;
import net.pgaskin.remotedesktop.control.input.Touchpad;
import net.pgaskin.remotedesktop.control.ui.Chrome;
import net.pgaskin.remotedesktop.control.ui.TextInput;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A session's desktop, and what is done to it:
 *
 * <pre>
 *   mouse, trackpad → PhysicalMouse → CursorController → Backend
 *                                            ↓
 *                                         Viewport
 *                                            ↓
 *   fingers → TouchPanel ───────────────────────────→ Backend
 *   keyboard → PhysicalKeyboard, or TextInput where an IME composes → Backend
 * </pre>
 *
 * <p>The framebuffer is mirrored into a grid of tiles ({@link Mirror}), of
 * which only changed tiles are re-read and only visible ones are read at all,
 * and drawn through the viewport transform. It is a grid rather than one
 * desktop-sized bitmap because of a measurement: hwui re-uploads a whole bitmap
 * whenever any of it changes, which made the cost of every frame depend on the
 * desktop size.
 */
// No (Context, AttributeSet) constructor: the view takes its host and backend,
// which an XML attribute cannot provide.
@SuppressLint("ViewConstructor")
public final class SessionView extends View implements CursorController.Listener,
        CursorController.PointerSink, TouchPanel.Sink, Backend.Listener, KeySink,
        Toolbar.Listener, PhysicalMouse.Listener, PhysicalKeyboard.Listener {

    public interface Host {
        /** The toolbar's disconnect button. */
        void disconnectRequested();

        /** The toolbar's connection info button. */
        void informationRequested();

        /**
         * The connection is established. The activity needs this for itself:
         * credentials entered at a prompt are only known to be correct now,
         * and can be saved.
         */
        void connected();

        /** The connection ended, for any reason. Terminal. */
        void disconnected();

        /**
         * An input method asked to paste, and needs confirmation. Run
         * {@code proceed} if confirmed; {@link PasteTyper} decides when to
         * ask.
         */
        void confirmPaste(int characters, Runnable proceed);

        /** An input method asked to paste, with an empty clipboard. */
        void nothingToPaste();

        /**
         * The backend's state and detail, as reported: how a session's status
         * is shown is decided by the app, not this view.
         *
         * <p>Reported rather than drawn here because the user may need to
         * <em>act</em> on it (read a failure, reconnect, open the log), which
         * needs real buttons with real touch targets that a canvas lacks.
         */
        void status(Backend.State state, String detail);

        /**
         * What the connection is waiting for while it connects, a line under
         * the status, or null for none: {@link Backend.Listener#status}.
         */
        void statusLine(String text);

        /**
         * The session's sound switch changed: offered, withdrawn, toggled, or
         * its sound started or stopped. The switch is on the connection panel,
         * which belongs to the activity and may be open at the time; this view
         * only shows it in the HUD line, which is redrawn every frame anyway.
         */
        void soundChanged();
    }

    /**
     * How often the session is polled for the two things it cannot announce:
     * its monitor layout, and (if this connection follows the window size)
     * whether it accepts a resize.
     */
    private static final long SESSION_POLL_MS = 1000;

    private final AndroidScheduler scheduler = new AndroidScheduler();
    private final Config cfg;
    private final Viewport viewport;
    private final CursorController cursor;
    private final Toolbar toolbar;
    private final TouchPanel panel;
    private final ToolbarMouse toolbarMouse;
    private final Touchpad touchpad;
    private final PhysicalMouse mouse;
    private final PhysicalKeyboard keys;
    private final Chrome chrome;
    private final Backend backend;
    private final SessionClipboard clipboard;
    private final Host host;

    // Helpers for the parts of this screen that are not input routing, backend
    // event forwarding or drawing. The third, the HUD, is below with its
    // visibility flag.
    private final PasteTyper paste;
    private final WindowFollower follower;

    /**
     * How much of each edge of this window (left, top, right, bottom) is covered
     * by the system bars, the display cutout and the rounded corners. The pan
     * margin is measured from this, and the two parts of it are the viewport's
     * ({@link Viewport#setEdges}).
     *
     * <p>Not an inset: the desktop is still drawn there, edge to edge. It is how
     * far in from each edge the picture is unobstructed and clickable, and is
     * used for a desktop that fits inside it, which is put there, and for one
     * that does not when the pan margin setting is on.
     *
     * <p>Starts at -1 ("not measured") rather than 0, so that a window whose
     * edges really are all 0 still differs from it, and the first insets are
     * applied.
     */
    private int[] windowEdges = {-1, -1, -1, -1};
    private int[] windowBars = {0, 0, 0, 0}, windowCorners = {0, 0, 0, 0};
    /** How much of the bottom an input method covers, as its list of candidates does. */
    private int imeHeight;
    /** The toolbar's box, handed back to the system: see {@link #applyGestureExclusion}. */
    private final android.graphics.Rect exclusion = new android.graphics.Rect();
    private final List<android.graphics.Rect> exclusions = new ArrayList<>(1);

    // Volatile because damaged() is called on the protocol thread; the mirror
    // is only replaced on the main thread, which is also where onDraw runs.
    private volatile Mirror mirror;
    private int tileSize; // 0 is Mirror.DEFAULT_TILE

    private Bitmap cursorShape;
    private int cursorHotX, cursorHotY;

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    private boolean placed;
    // Whether the far end has reported its size. Not the same as
    // viewport.desktopWidth() == 0, which is never true: Viewport starts at 1×1
    // so that nothing divides by zero, and placing against that opened every
    // session at maxScale on the desktop's top-left corner.
    private boolean desktopKnown;
    private Backend.State backendState = Backend.State.IDLE;

    /**
     * The far end's monitor layout as of the last poll. Polled rather than
     * announced, as {@link Backend.Facts} explains; kept so the zoom ladder is
     * not rebuilt every second for an unchanged layout.
     */
    private List<Monitor> monitors = List.of();

    // The HUD, off unless enabled in the settings or, for one session, by an
    // intent extra (SessionActivity).
    private final SessionHud hud;
    private boolean hudVisible;

    /**
     * The background before the desktop arrives. Once it has, the letterbox
     * around it is black, but an empty window while connecting is an app screen
     * rather than the edges of the remote picture. Black unless the app sets
     * another color.
     */
    private int emptyColor = 0xff000000;

    /**
     * @param cfg the input stack's settings, which the app builds from its
     *            preferences ({@link InputSettings})
     */
    public SessionView(Context ctx, Backend backend, Host host, Config cfg) {
        super(ctx);
        this.backend = backend;
        this.host = host;
        this.cfg = cfg;
        viewport = new Viewport(cfg.density);
        cursor = new CursorController(cfg, viewport, this, scheduler);
        cursor.setListener(this);
        paste = new PasteTyper(this, scheduler, host::confirmPaste, host::nothingToPaste);
        follower = new WindowFollower(backend);
        toolbar = new Toolbar(cfg);
        toolbar.setItems(Toolbar.standard());
        toolbar.setPosition(AppSettings.toolbarPosition(ctx));
        toolbar.setOnRight(AppSettings.toolbarOnRight(ctx));
        toolbar.setVisible(true);
        // A button source each: a mouse holding LEFT while a finger taps the
        // screen must not have its button released by the tap.
        panel = new TouchPanel(toolbar, viewport, cursor, cursor.newButtonSource(), this);
        toolbarMouse = new ToolbarMouse(toolbar, cursor, cursor.newButtonSource());
        mouse = new PhysicalMouse(cfg, toolbarMouse);
        mouse.setListener(this);
        touchpad = new Touchpad(cfg, mouse);
        keys = new PhysicalKeyboard(cfg, this);
        keys.setListener(this);
        chrome = new Chrome(cfg);
        // Only now: a change notification asks the chrome for a ripple, and the
        // chrome is created just above.
        toolbar.setListener(this);
        clipboard = new SessionClipboard(ctx, backend::clipboardToRemote);
        hud = new SessionHud(cfg, backend, clipboard, cursor, viewport, mouse, keys);
        setFocusable(true);
        setFocusableInTouchMode(true);
        // A captured mouse or trackpad, as it moves rather than once a frame.
        requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_TRACKBALL
                | InputDevice.SOURCE_CLASS_POSITION);
    }

    public Config config() {
        return cfg;
    }

    /**
     * Apply the current input settings. They are edited on another screen, and
     * a session still connected would otherwise keep the ones it opened with
     * until it reconnected.
     *
     * <p>Copied into the live config rather than replacing it, because every
     * part of the input stack holds <em>this</em> object and reads its fields
     * as needed, so copying the values does nearly all of the work. The rest
     * does not follow from reading a field later: pointer capture is a request
     * to the system rather than a value, and the insets are computed from
     * several settings and cached in the viewport. Both are redone
     * unconditionally rather than based on which settings changed, since such a
     * mapping would be easy to forget to update and nothing would fail.
     *
     * <p>Called between presses: the settings screen is another activity, so
     * {@code onStop} has already released every touch, key and button this
     * session was holding.
     */
    public void applySettings(Config now) {
        cfg.copyFrom(now);
        syncPointerCapture();
        applyInsets();
    }

    public void setHudVisible(boolean show) {
        hudVisible = show;
        invalidate();
    }

    /** @see #emptyColor */
    public void setEmptyColor(int argb) {
        emptyColor = argb;
        invalidate();
    }

    /**
     * Override {@link Mirror#DEFAULT_TILE} for this session, so tile sizes can
     * be tested from the command line without rebuilding.
     */
    public void setTileSize(int px) {
        tileSize = px;
    }

    // ---- Backend.Listener --------------------------------------------------

    @Override
    public void state(Backend.State state, String detail) {
        if (state == Backend.State.CONNECTED && backendState != Backend.State.CONNECTED) {
            host.connected();
        }
        final boolean wasClosed = backendState == Backend.State.CLOSED;
        backendState = state;
        host.status(state, detail);
        if (state == Backend.State.CLOSED && !wasClosed) {
            host.disconnected();
        }
        // A connection saved as view-only starts that way rather than being
        // switched to it, and a screen re-attaching to one has to catch up.
        if (state == Backend.State.CONNECTED) {
            optionsChanged();
        }
        invalidate();
    }

    @Override
    public void desktopSize(int width, int height) {
        if (mirror != null && mirror.desktopWidth() == width && mirror.desktopHeight() == height) {
            return;
        }
        if (mirror != null) {
            mirror.release();
        }
        // Every tile starts dirty, so damage sent before the size was known
        // does not need to be replayed.
        mirror = new Mirror(width, height,
                tileSize > 0 ? tileSize : Mirror.DEFAULT_TILE);
        viewport.setDesktopSize(width, height);
        desktopKnown = true;
        place();
        frameEnd();
    }

    @Override
    public void damaged(int x, int y, int width, int height) {
        final Mirror m = mirror;
        if (m != null) {
            m.damaged(x, y, width, height);
        }
    }

    @Override
    public void frameEnd() {
        postInvalidateOnAnimation();
    }

    @Override
    public void cursor(Bitmap shape, int hotX, int hotY) {
        cursorShape = shape;
        cursorHotX = hotX;
        cursorHotY = hotY;
        invalidate();
    }

    /**
     * The far end has taken over the cursor, or given it back. In relative
     * mode the controller stops integrating deltas into a position, and no
     * cursor is drawn here, since its position is unknown and the far end draws
     * it into the picture.
     */
    @Override
    public void pointerMode(boolean relative) {
        cursor.setRelative(relative);
        invalidate();
    }

    @Override
    public void bell() {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    @Override
    public void status(String text) {
        host.statusLine(text);
    }

    @Override
    public void soundSwitch(int soundSwitch, boolean enabled, boolean playing) {
        host.soundChanged();
    }

    @Override
    public void clipboardFromRemote(String text) {
        clipboard.fromRemote(text);
    }

    /**
     * Called inline on the protocol thread, so it answers from the cache the
     * main thread keeps filled (see {@link SessionClipboard}).
     */
    @Override
    public String clipboardForRemote() {
        return clipboard.forRemote();
    }

    // ---- CursorController.PointerSink --------------------------------------

    @Override
    public void pointerEvent(float x, float y, int buttons) {
        backend.pointer(Math.round(x), Math.round(y), buttons);
    }

    @Override
    public void pointerEventRelative(int dx, int dy, int buttons) {
        backend.pointerRelative(dx, dy, buttons);
    }

    @Override
    public void wheelEvent(int horizontal, int vertical) {
        backend.wheel(horizontal, vertical);
    }

    // ---- TouchPanel.Sink ----------------------------------------------------

    @Override
    public boolean takesTouches() {
        return backend.facts().canTouch();
    }

    @Override
    public void touch(int finger, TouchPanel.Phase phase, float x, float y) {
        backend.touch(finger, switch (phase) {
            case DOWN -> Backend.Touch.DOWN;
            case MOVE -> Backend.Touch.MOVE;
            case UP -> Backend.Touch.UP;
            case CANCEL -> Backend.Touch.CANCEL;
        }, Math.round(x), Math.round(y));
    }

    // ---- View -------------------------------------------------------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        clipboard.start();
        scheduler.postDelayed(sessionTick, 0);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        clipboard.stop();
        scheduler.removeCallbacks(sessionTick);
    }

    /**
     * Polls the two things this screen cannot be notified of, on one timer. A
     * monitor layout arrives in a rectangle that may not change the desktop
     * size, so there is no callback for it; and the far end may only accept a
     * resize some time after connecting, so a one-shot request sent too early
     * would never be retried. The connection panel polls the same facts at the
     * same rate.
     */
    private final Runnable sessionTick = new Runnable() {
        @Override
        public void run() {
            // One backend call for both, so they come from the same snapshot.
            final Backend.Facts facts = backend.facts();
            // Compare the layout alone, not the whole snapshot: rebuilding the
            // zoom ladder every second for an unchanged layout would snap the
            // scale during a pinch, and canResize changing does not change the
            // layout.
            if (!facts.monitors().equals(monitors)) {
                monitors = facts.monitors();
                viewport.setFitSizes(fitSizes(monitors));
            }
            follower.tick(activity(), facts.canResize());
            scheduler.postDelayed(this, SESSION_POLL_MS);
        }
    };

    /**
     * One zoom step per distinct monitor <em>size</em>, so two identical
     * monitors give one step rather than two at the same scale. None for a
     * single-monitor desktop.
     */
    private static int[] fitSizes(List<Monitor> monitors) {
        if (monitors.size() < 2) {
            return new int[0];
        }
        final List<Integer> flat = new ArrayList<>();
        for (Monitor m : monitors) {
            boolean seen = false;
            for (int i = 0; i + 1 < flat.size(); i += 2) {
                seen |= flat.get(i) == m.width() && flat.get(i + 1) == m.height();
            }
            if (!seen) {
                flat.add(m.width());
                flat.add(m.height());
            }
        }
        final int[] sizes = new int[flat.size()];
        for (int i = 0; i < sizes.length; i++) {
            sizes[i] = flat.get(i);
        }
        return sizes;
    }

    /**
     * The clipboard is only readable while this window has focus, so a copy
     * made in another app is picked up on return rather than when it happened.
     * The core requests the local clipboard as soon as it gets the focus, so
     * this has to run <em>before</em> {@code Backend.focus(true)}, which is why
     * the activity calls it rather than this view's
     * {@code onWindowFocusChanged}.
     */
    public void refreshClipboard() {
        clipboard.read();
    }

    /**
     * The session has left the screen. Everything held is released first,
     * because it is held at the far end: a finger, a button or a key that is
     * down when the app is switched away never gets its release. The original
     * does none of this, which is why switching away from it mid-drag leaves the
     * button down.
     */
    public void suspendInput() {
        paste.cancel();
        panel.cancelAll();
        releaseInput();
    }

    /** Let go of every mouse button and key that is held at the far end. */
    private void releaseInput() {
        toolbarMouse.cancel(); // before the mouse, whose release would press it
        touchpad.cancel();
        mouse.cancel();
        keys.releaseAll();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        viewport.setViewSize(w, h);
        toolbar.setViewSize(w, h);
        place();
        // On any window size change rather than only orientation changes: a
        // split screen being resized needs the same, and this activity handles
        // its own configuration changes, so it is not recreated.
        // Rescheduling the existing tick rather than starting a second timer,
        // so the request is made in one place.
        if (follower.enabled()) {
            scheduler.removeCallbacks(sessionTick);
            scheduler.postDelayed(sessionTick, WindowFollower.DEBOUNCE_MS);
        }
    }

    /** @see WindowFollower */
    public void setFollowWindow(boolean follow, boolean clearOfCorners) {
        follower.setEnabled(follow, clearOfCorners);
    }

    private Activity activity() {
        return getContext() instanceof Activity a ? a : null;
    }

    /**
     * First fit, or a re-fit after a rotation. The remote desktop does not
     * rotate with the phone, so the cursor keeps its desktop position and only
     * the view onto the desktop changes; but the fit-the-desktop minimum scale
     * depends on the aspect ratio, so the scale is re-snapped either way.
     */
    private void place() {
        if (getWidth() == 0 || !desktopKnown) {
            return;
        }
        if (!placed) {
            placed = true;
            final float w = viewport.desktopWidth(), h = viewport.desktopHeight();
            viewport.setFocus(w / 2, h / 2);
            viewport.centreOn(w / 2, h / 2, viewport.snapScale(1.0f));
            cursor.setPosition(w / 2, h / 2);
        } else {
            viewport.centreOn(cursor.x(), cursor.y(), viewport.snapScale(viewport.getScale()));
        }
        invalidate();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        // An uncaptured mouse with a button down arrives as touch, and must not
        // become a finger: it has a position of its own.
        if (PhysicalMouse.isMouse(ev) && mouse.onTouchEvent(ev)) {
            return true;
        }
        return panel.onTouchEvent(ev);
    }

    // ---- physical mouse -----------------------------------------------------

    /** An uncaptured mouse: hovering, and its wheel. */
    @Override
    public boolean onGenericMotionEvent(MotionEvent ev) {
        return mouse.onGenericMotionEvent(ev) || super.onGenericMotionEvent(ev);
    }

    /** A captured trackpad's fingers, or a mouse, whose coordinates are already deltas. */
    @Override
    public boolean onCapturedPointerEvent(MotionEvent ev) {
        if (Touchpad.isTouchpad(ev)) {
            return touchpad.onCapturedPointerEvent(ev);
        }
        return mouse.onCapturedPointerEvent(ev) || super.onCapturedPointerEvent(ev);
    }

    @Override
    public void onPointerCaptureChange(boolean hasCapture) {
        super.onPointerCaptureChange(hasCapture);
        if (!hasCapture) {
            // The pointer may have returned to the system with a button down,
            // which the far end would keep holding.
            toolbarMouse.cancel();
            touchpad.cancel();
            mouse.cancel();
            if (recapture) {
                recapture = false;
                syncPointerCapture();
            }
        }
        invalidate();
    }

    /**
     * Pointer capture on focus gain, and releasing held input on focus loss.
     *
     * <p>Capture is requested on every focus gain rather than once: it ends
     * whenever the window loses focus (a sheet, a dialog, the notification
     * shade), and nothing signals that it can be requested again. Requesting it
     * without a mouse costs nothing.
     */
    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) {
            requestFocus();
            syncPointerCapture();
        } else {
            releaseInput();
        }
    }

    /** What a trackpad was last captured as, and whether to capture it again. */
    private int captureMode;
    private boolean recapture;

    private void syncPointerCapture() {
        if (cfg.mouseCapture && hasWindowFocus() && isFocused()) {
            final int mode = cfg.touchpad
                    ? POINTER_CAPTURE_MODE_ABSOLUTE : POINTER_CAPTURE_MODE_RELATIVE;
            if (hasPointerCapture() && mode != captureMode) {
                // Asking again while it is captured does nothing.
                recapture = true;
                releasePointerCapture();
                return;
            }
            captureMode = mode;
            requestPointerCapture(mode);
        } else if (hasPointerCapture()) {
            releasePointerCapture();
        }
    }

    @Override
    public void mouseActivity() {
        invalidate();
    }

    // ---- physical keyboard --------------------------------------------------

    /**
     * Every key event the focused session gets. {@link PhysicalKeyboard} refuses
     * the ones this client handles itself (mainly Back, which leaves the
     * session), and those fall through to Android. Here rather than in the
     * activity, which is dispatched first and would also take the keys meant
     * for a sheet open over this screen.
     */
    @Override
    public boolean dispatchKeyEventPreIme(KeyEvent ev) {
        if (ev.getAction() == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(ev.getKeyCode())) {
            touchpad.typed(ev.getEventTime());
        }
        // Before the input method, which would keep the likes of Ctrl+Space. What
        // is refused here goes on to it, and is refused again below.
        return cfg.keysBeforeIme && keys.onKeyEvent(ev) || super.dispatchKeyEventPreIme(ev);
    }

    /** The same after the input method, for the keys it was given and left alone. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (keys.onKeyEvent(ev)) {
            return true;
        }
        return super.dispatchKeyEvent(ev);
    }

    @Override
    public void keyboardActivity() {
        invalidate();
    }

    @Override
    public void onCursorChanged() {
        invalidate();
    }

    // ---- KeySink -----------------------------------------------------------

    /**
     * Passed straight through: {@link KeySink} and {@link Backend} use the same
     * key event model, where a release is tied to its press by the id rather
     * than the keysym ({@code KeySink} §"The key id").
     */
    @Override
    public void keyDown(int keysym, int keyId) {
        backend.keyDown(keysym, keyId);
    }

    @Override
    public void keyUp(int keyId) {
        backend.keyUp(keyId);
    }

    // ---- an input method composing what the keyboard types ------------------

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    /**
     * {@code TYPE_NULL} with no extract UI: there is no text field here, only a
     * remote machine to send keys to, and declaring that makes an IME send key
     * events rather than editing a document.
     *
     * <p>With the private IME preference on, a password field instead.
     * {@code TYPE_NULL} does not stop a keyboard from learning the words,
     * suggesting them, or uploading them to improve itself, and since this
     * field covers the whole remote machine, a password typed into it looks
     * like any other text. Part of it cannot be marked, so all of it is.
     */
    @Override
    public InputConnection onCreateInputConnection(EditorInfo out) {
        final boolean privateIme = AppSettings.privateIme(getContext());
        out.inputType = privateIme
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_NULL;
        out.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_FULLSCREEN
                | EditorInfo.IME_ACTION_NONE
                | (privateIme ? EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING : 0);
        return new TextInput(this, this, this::pasteClipboard);
    }

    /**
     * The window's edges, which change on a rotation or a split screen resize,
     * and an input method's window, which comes and goes without either.
     */
    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        final int[] bars = DesktopSizes.bars(insets);
        final int[] corners = DesktopSizes.corners(insets);
        final int[] edges = new int[4];
        for (int i = 0; i < 4; i++) {
            edges[i] = Math.max(bars[i], corners[i]);
        }
        boolean changed = !Arrays.equals(edges, windowEdges)
                || !Arrays.equals(bars, windowBars) || !Arrays.equals(corners, windowCorners);
        windowEdges = edges;
        windowBars = bars;
        windowCorners = corners;
        final int ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
        changed |= ime != imeHeight;
        imeHeight = ime;
        if (changed) {
            applyInsets();
            invalidate();
        }
        return super.onApplyWindowInsets(insets);
    }

    /**
     * Type the clipboard. For an input method's own clipboard key, which asks
     * the editor to paste rather than committing text
     * ({@link TextInput#performContextMenuAction}).
     */
    private void pasteClipboard() {
        clipboard.read();
        paste.paste(clipboard.current());
    }

    /**
     * Set the area the viewport clamps to, and what it is told of the window's
     * edges. Through the cursor rather than the viewport directly, because the
     * desktop must not jump when something covers part of it (see
     * {@link CursorController#setInsets}).
     */
    private void applyInsets() {
        // Only an input method insets the desktop: nothing else covers it that
        // it cannot be looked at beside. The margins are set before the insets,
        // so that the re-clamp setInsets ends with comes last.
        viewport.setEdges(windowBars, windowCorners);
        viewport.setPanMargins(panMargin(windowEdges[0], 0), panMargin(windowEdges[1], 0),
                panMargin(windowEdges[2], 0), panMargin(windowEdges[3], imeHeight));
        cursor.setInsets(0, 0, 0, imeHeight);
        // The toolbar floats over the picture, flush to its side edge regardless
        // of what covers it: a column indented by a corner radius looks
        // detached. Only the top and bottom are kept clear, since that is where
        // the bars and cutouts are.
        toolbar.setInsets(0, windowEdges[1], 0, Math.max(windowEdges[3], imeHeight));
        invalidate();
    }

    /**
     * How far in from one window edge a pan may bring the desktop's edge: the
     * two settings added together, so either alone gives a margin.
     *
     * <p>The edge's obstructed size, if that setting is on, minus the inset
     * already clearing it, since an input method sits on the navigation bar and
     * the desktop above it is already clear of the bar. Plus
     * the fixed margin, if set, which is for comfort rather than obstruction and
     * so is not reduced by an inset.
     */
    private int panMargin(int edge, int inset) {
        return (cfg.panMarginInsets ? Math.max(edge - inset, 0) : 0) + (int) cfg.panMarginPx;
    }

    // ---- Toolbar.Listener --------------------------------------------------

    @Override
    public void toolbarChanged() {
        chrome.toolbarChanged(toolbar);
        applyGestureExclusion();
        invalidate();
    }

    @Override
    public void toolbarAction(String name) {
        switch (name) {
            case Toolbar.DISCONNECT -> host.disconnectRequested();
            case Toolbar.INFORMATION -> host.informationRequested();
            case Toolbar.ZOOM_IN -> zoom(Viewport::zoomIn);
            case Toolbar.ZOOM_OUT -> zoom(Viewport::zoomOut);
            default -> {
            }
        }
    }

    /**
     * One step of zoom, about the cursor, since that is what is being looked
     * at; or, where it is on the toolbar because it is what pressed the button,
     * about the middle of what is on screen, with the cursor left on the button
     * for the next press.
     */
    private void zoom(java.util.function.Consumer<Viewport> step) {
        final float x = cursor.screenX(), y = cursor.screenY();
        final boolean pressing = toolbar.contains(x, y);
        if (!cursor.isRelative() && !pressing) {
            viewport.setFocus(cursor.x(), cursor.y());
        }
        step.accept(viewport);
        if (!cursor.isRelative() && pressing) {
            cursor.pointAt(viewport.toDesktopX(x), viewport.toDesktopY(y));
        }
        invalidate();
    }

    @Override
    public void toolbarMoved(float fraction, boolean right) {
        AppSettings.setToolbarPosition(getContext(), fraction, right);
    }

    /**
     * Both side edges have the system back gesture, and claiming the pointer does
     * not prevent it: the platform decides before this view gets the events. So
     * the toolbar's box is excluded from system gestures, and updated every time
     * it moves, which is why this runs on the change notification rather than
     * on layout.
     */
    private void applyGestureExclusion() {
        exclusions.clear();
        if (toolbar.visible()) {
            exclusion.set((int) toolbar.left(), (int) toolbar.top(),
                    (int) toolbar.right(), (int) toolbar.bottom());
            exclusions.add(exclusion);
        }
        setSystemGestureExclusionRects(exclusions);
    }

    /**
     * A connection option this screen depends on changed. Currently only
     * view-only, which can be turned on with a finger down; it is taken back.
     */
    public void optionsChanged() {
        if (backend.viewOnly()) {
            panel.cancelAll();
        }
        invalidate();
    }

    // ---- drawing -----------------------------------------------------------

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(mirror != null ? 0xff000000 : emptyColor);

        if (mirror != null) {
            // Read the visible changed tiles on the drawing thread, because a
            // fetch must never queue behind connection work. Off-screen tiles
            // stay dirty until they are visible.
            mirror.update(backend,
                    viewport.toDesktopX(0), viewport.toDesktopY(0),
                    viewport.toDesktopX(getWidth()), viewport.toDesktopY(getHeight()));
            final int save = c.save();
            c.translate(viewport.originX(), viewport.originY());
            c.scale(viewport.getScale(), viewport.getScale());
            mirror.draw(c, bitmapPaint);
            c.restoreToCount(save);
        }

        if (chrome.drawToolbar(c, toolbar, cursor.isRelative() ? null
                : toolbar.at(cursor.screenX(), cursor.screenY()))) {
            postInvalidateOnAnimation();
        }
        // Over the toolbar, which the mouse can press.
        if (mirror != null) {
            drawCursor(c);
        }
        if (hudVisible) {
            hud.draw(c, getWidth(), getHeight(), mirror, backendState,
                    imeHeight, hasPointerCapture());
            // The rates need a next frame to compare against, and a still
            // desktop produces none.
            postInvalidateOnAnimation();
        }
    }

    /**
     * The remote cursor, capped at 32 logical pixels as in the original, with
     * the hotspot already un-negated by the backend.
     */
    private void drawCursor(Canvas c) {
        if (cursor.isRelative()) {
            // The position is unknown, and the far end already draws the cursor
            // into the picture, so drawing one here would add a second, wrong
            // pointer.
            return;
        }
        chrome.drawCursor(c, cursorShape, cursorHotX, cursorHotY,
                cursor.screenX(), cursor.screenY(), bitmapPaint);
    }

    /** Release the mirror's bitmaps. The backend outlives the view. */
    public void release() {
        if (mirror != null) {
            mirror.release();
            mirror = null;
        }
    }
}
