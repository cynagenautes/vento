// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.input;

import java.util.ArrayList;
import java.util.List;

/**
 * A column of buttons over the desktop, on the left or the right edge, that can
 * be dragged up and down and across to the other one: what a session has to
 * offer that is not the desktop's.
 *
 * <p>This class is the <em>model</em> and draws nothing: the view asks for
 * {@link #items()} and {@link #grip()} and paints them. It is pressed by a
 * finger ({@link TouchPanel}) or by the mouse ({@link ToolbarMouse}), both of
 * which offer it a press before the desktop gets it.
 *
 * <p><b>It does not inset the desktop.</b> The picture runs underneath, and what
 * it covers is reached by dragging it somewhere else.
 */
public final class Toolbar {

    /** The names of the {@link #standard} buttons. */
    public static final String DISCONNECT = "disconnect";
    public static final String INFORMATION = "information";
    public static final String ZOOM_OUT = "zoomOut";
    public static final String ZOOM_IN = "zoomIn";

    /**
     * One button. {@code name} is what the host is told, which decides what it
     * does, and {@code icon} names a glyph the renderer may know.
     */
    public record Item(String name, String icon) {
    }

    public interface Listener {
        void toolbarChanged();

        /** A button was released on the item it started on. */
        void toolbarAction(String name);

        /**
         * The column was dragged and let go of, at this fraction of the band it
         * may occupy, on the right edge or the left. Called on the release
         * rather than on every move, since what a host does with it is write it
         * down.
         */
        default void toolbarMoved(float fraction, boolean right) {
        }
    }

    /** One target, in view pixels; {@code item} is null for the grip. */
    public record Bounds(Item item, float left, float top, float right, float bottom) {
        public boolean contains(float x, float y) {
            return x >= left && x < right && y >= top && y < bottom;
        }

        public float width() {
            return right - left;
        }

        public float height() {
            return bottom - top;
        }

        public float centreX() {
            return (left + right) / 2.0f;
        }

        public float centreY() {
            return (top + bottom) / 2.0f;
        }
    }

    private final Config cfg;
    private Listener listener;

    private List<Item> defs = List.of();
    private final List<Bounds> items = new ArrayList<>();
    private Bounds grip;

    private int viewW, viewH;
    private float insetLeft, insetTop, insetRight, insetBottom;
    private boolean visible;

    /** Where the column sits in the band it may occupy, 0 at the top. */
    private float fraction = 0.35f;
    /** Which edge it is on. */
    private boolean onRight;

    private static final int NONE = Integer.MIN_VALUE;

    private int activeId = NONE;
    private Item activeItem;
    private boolean dragging;
    private float pressX, pressY, pressTop;
    private long spare;         // extra fingers: claimed so they cannot reach the desktop, then ignored

    public Toolbar(Config cfg) {
        this.cfg = cfg;
    }

    /**
     * What every session offers, the one with no undo at the top and away from
     * the grip; what each one does is up to the host.
     */
    public static List<Item> standard() {
        return List.of(
                new Item(DISCONNECT, "disconnect"),
                new Item(INFORMATION, "info"),
                new Item(ZOOM_OUT, "zoom_out"),
                new Item(ZOOM_IN, "zoom_in"));
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    /** Which buttons there are. */
    public void setItems(List<Item> defs) {
        if (this.defs.equals(defs)) {
            return;   // a press under the finger is not to be cancelled for nothing
        }
        this.defs = List.copyOf(defs);
        release();
        layout();
        changed();
    }

    public void setViewSize(int w, int h) {
        if (w == viewW && h == viewH) {
            return;
        }
        viewW = w;
        viewH = h;
        layout();
        changed();
    }

    /**
     * What the column may not sit in, at each edge: the bars and the cutout, and
     * whatever else covers the window there.
     */
    public void setInsets(float left, float top, float right, float bottom) {
        if (left == insetLeft && top == insetTop
                && right == insetRight && bottom == insetBottom) {
            return;
        }
        insetLeft = left;
        insetTop = top;
        insetRight = right;
        insetBottom = bottom;
        layout();
        changed();
    }

    public boolean visible() {
        return visible;
    }

    public void setVisible(boolean v) {
        if (visible == v) {
            return;
        }
        visible = v;
        if (!visible) {
            release();
        }
        changed();
    }

    /** Where the column sits, for a host that remembers it between sessions. */
    public float position() {
        return fraction;
    }

    public void setPosition(float f) {
        fraction = clamp(f, 0, 1);
        layout();
        changed();
    }

    /** Whether the column is on the right edge rather than the left. */
    public boolean onRight() {
        return onRight;
    }

    public void setOnRight(boolean right) {
        if (onRight == right) {
            return;
        }
        onRight = right;
        layout();
        changed();
    }

    // ---- what the view draws ----------------------------------------------

    public List<Bounds> items() {
        return items;
    }

    /** The handle under the buttons, away from the one with no undo. */
    public Bounds grip() {
        return grip;
    }

    /** The item under a finger right now, for drawing it pressed. */
    public Item pressedItem() {
        return dragging ? null : activeItem;
    }

    /** True while a finger is on the column, dragging it or not. */
    public boolean touched() {
        return activeId != NONE;
    }

    public boolean dragging() {
        return dragging;
    }

    public float left() {
        return onRight ? viewW - insetRight - cfg.toolbarButtonPx : insetLeft;
    }

    public float right() {
        return left() + cfg.toolbarButtonPx;
    }

    public float top() {
        return insetTop + fraction * band();
    }

    public float bottom() {
        return top() + height();
    }

    /** The whole column, buttons and grip. Zero while there is nothing in it. */
    public float height() {
        return defs.isEmpty() ? 0 : defs.size() * cfg.toolbarButtonPx + cfg.toolbarGripPx;
    }

    // ---- layout ------------------------------------------------------------

    /** How much room there is to move the column in, which may be none. */
    private float band() {
        return Math.max(0, viewH - insetTop - insetBottom - height());
    }

    private void layout() {
        items.clear();
        grip = null;
        if (viewW <= 0 || viewH <= 0 || defs.isEmpty()) {
            return;
        }
        final float l = left(), r = right();
        float y = top();
        for (Item d : defs) {
            items.add(new Bounds(d, l, y, r, y + cfg.toolbarButtonPx));
            y += cfg.toolbarButtonPx;
        }
        grip = new Bounds(null, l, y, r, y + cfg.toolbarGripPx);
    }

    // ---- a press ---------------------------------------------------------------

    /** Whether a point of the view is on the column, which a hidden one has none of. */
    public boolean contains(float x, float y) {
        return visible && !defs.isEmpty()
                && x >= left() && x < right() && y >= top() && y < bottom();
    }

    /** The button at a point of the view, or null. */
    public Item at(float x, float y) {
        return contains(x, y) ? itemAt(x, y) : null;
    }

    /** Take this press? Asked once, when it starts. */
    public boolean claimTouch(int id, float x, float y) {
        if (!contains(x, y)) {
            return false;
        }
        if (activeId != NONE) {
            // A second finger on the column: claimed so it cannot reach the
            // desktop behind it, and then ignored.
            spare |= bit(id);
            return true;
        }
        activeId = id;
        activeItem = itemAt(x, y);
        // The grip is a hint rather than a requirement (a pointer that lands on
        // a button and travels drags too, see claimMoved), but one that lands
        // on the grip is dragging from the first pixel, since there is nothing
        // else it could be doing.
        dragging = activeItem == null;
        pressX = x;
        pressY = y;
        pressTop = top();
        changed();
        return true;
    }

    public void claimMoved(int id, float x, float y) {
        if (id != activeId) {
            return;
        }
        if (!dragging && Math.hypot(x - pressX, y - pressY) > cfg.toolbarDragSlopPx) {
            dragging = true;
            activeItem = null;  // it is a drag now, and the button does not fire
        }
        if (dragging) {
            // It changes edges when the finger crosses the middle rather than
            // following it across, since there is nowhere in between to leave it.
            onRight = x > viewW / 2.0f;
            final float b = band();
            fraction = b <= 0 ? 0
                    : clamp((pressTop + (y - pressY) - insetTop) / b, 0, 1);
            layout();
            changed();
        }
    }

    public void claimEnded(int id, float x, float y) {
        if (spare != 0 && (spare & bit(id)) != 0) {
            spare &= ~bit(id);
            return;
        }
        if (id != activeId) {
            return;
        }
        final Item item = activeItem;
        final boolean wasDragging = dragging;
        activeId = NONE;
        activeItem = null;
        dragging = false;

        if (wasDragging) {
            if (listener != null) {
                listener.toolbarMoved(fraction, onRight);
            }
        } else if (item != null && item == itemAt(x, y) && listener != null) {
            // Still on the button it started on, as an ordinary click is:
            // lifting somewhere else is how a mis-aimed button is abandoned.
            listener.toolbarAction(item.name());
        }
        changed();
    }

    public void claimCancelled() {
        release();
        changed();
    }

    private void release() {
        activeId = NONE;
        activeItem = null;
        dragging = false;
        spare = 0;
    }

    private Item itemAt(float x, float y) {
        for (Bounds b : items) {
            if (b.contains(x, y)) {
                return b.item();
            }
        }
        return null;
    }

    private static long bit(int id) {
        return id >= 0 && id < 64 ? 1L << id : 0;
    }

    private void changed() {
        if (listener != null) {
            listener.toolbarChanged();
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
