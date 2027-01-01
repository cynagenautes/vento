// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: MIT

package net.pgaskin.remotedesktop.control.ui;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import net.pgaskin.remotedesktop.control.input.Config;
import net.pgaskin.remotedesktop.control.input.Toolbar;

/**
 * Draws the toolbar and the cursor from the geometry the models compute.
 *
 * <p>Those decide where everything is and what state it is in, and know nothing
 * about a {@code Canvas}, which is what lets them run under the JVM tests.
 */
public final class Chrome {

    private static final float RIPPLE_NANOS = 260e6f; // a press's ripple, start to finish

    private final Config cfg;

    private final Paint panel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF box = new RectF();
    private final Path path = new Path();
    private final Matrix matrix = new Matrix();

    // The ripple: what was pressed, from where, and when. The toolbar takes its
    // own presses, so no view ever sees one and has to be told.
    private Toolbar.Item lastPressed;
    private Toolbar.Item rippleOwner;
    private long rippleStartNanos;
    private float rippleX, rippleY;

    public Chrome(Config cfg) {
        this.cfg = cfg;
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(1f);
        outline.setColor(0x33ffffff);
        iconPaint.setStyle(Paint.Style.STROKE);
        // Round ends and corners: these are line drawings at 22 dp, where a
        // mitred corner on a 2 px stroke is a spike.
        iconPaint.setStrokeCap(Paint.Cap.ROUND);
        iconPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    // ---- the toolbar --------------------------------------------------------

    /**
     * Call from the toolbar's own change notification: a new press starts a
     * ripple, and the press is the only moment it is known to be one.
     */
    public void toolbarChanged(Toolbar toolbar) {
        final Toolbar.Item pressed = toolbar.pressedItem();
        if (pressed == lastPressed) {
            return;
        }
        lastPressed = pressed;
        // From the middle of the button: a 44 dp one looks the same either way.
        for (Toolbar.Bounds b : toolbar.items()) {
            if (pressed != null && b.item() == pressed) {
                rippleOwner = pressed;
                rippleStartNanos = System.nanoTime();
                rippleX = b.centreX();
                rippleY = b.centreY();
                return;
            }
        }
    }

    /**
     * The column of buttons on a side edge, and the grip under it.
     *
     * @param hovered the button the cursor is on, or null
     * @return whether another frame is wanted (a ripple is mid-flight)
     */
    public boolean drawToolbar(Canvas c, Toolbar toolbar, Toolbar.Item hovered) {
        if (!toolbar.visible() || toolbar.items().isEmpty()) {
            return false;
        }
        // The panel, and an outline on three sides of it: at this opacity its
        // own edge is lost against a dark picture. The fourth side is against
        // the side of the screen, where its corners are square too: an arc there
        // has a sliver of desktop in it.
        final float l = toolbar.left(), top = toolbar.top();
        final float r = toolbar.right(), bottom = toolbar.bottom();
        final float radius = cfg.dp(8);
        path.rewind();
        if (toolbar.onRight()) {
            path.moveTo(r, top);
            path.lineTo(l + radius, top);
            box.set(l, top, l + 2 * radius, top + 2 * radius);
            path.arcTo(box, 270, -90);
            path.lineTo(l, bottom - radius);
            box.set(l, bottom - 2 * radius, l + 2 * radius, bottom);
            path.arcTo(box, 180, -90);
            path.lineTo(r, bottom);
        } else {
            path.moveTo(l, top);
            path.lineTo(r - radius, top);
            box.set(r - 2 * radius, top, r, top + 2 * radius);
            path.arcTo(box, 270, 90);
            path.lineTo(r, bottom - radius);
            box.set(r - 2 * radius, bottom - 2 * radius, r, bottom);
            path.arcTo(box, 0, 90);
            path.lineTo(l, bottom);
        }
        panel.setColor(0x8c0b0f14);
        c.drawPath(path, panel);
        c.drawPath(path, outline);

        boolean animating = false;
        for (Toolbar.Bounds b : toolbar.items()) {
            final boolean pressed = toolbar.pressedItem() == b.item();
            if (pressed || hovered == b.item()) {
                panel.setColor(pressed ? 0x33ffffff : 0x1affffff);
                c.drawRect(b.left(), b.top(), b.right(), b.bottom(), panel);
            }
            animating |= drawRipple(c, b);
            drawIcon(c, b.item().icon(), b, 0xb3ffffff);
        }
        final Toolbar.Bounds grip = toolbar.grip();
        if (grip != null) {
            // Dimmer than the buttons: it is a handle rather than one of the
            // things the toolbar is for.
            drawIcon(c, KeyIcons.GRIP, grip, toolbar.dragging() ? 0xb3ffffff : 0x40ffffff);
        }
        return animating;
    }

    /**
     * A material-style ripple on the button that was pressed. Hand-drawn because
     * a button is not a view, so there is no {@code Drawable} to hang a
     * {@code RippleDrawable} on.
     */
    private boolean drawRipple(Canvas c, Toolbar.Bounds b) {
        if (rippleStartNanos == 0 || rippleOwner != b.item()) {
            return false;
        }
        final float t = (System.nanoTime() - rippleStartNanos) / RIPPLE_NANOS;
        if (t >= 1f) {
            rippleStartNanos = 0;
            return false;
        }
        // Fast out, slow in on the radius; linear fade, so a quick tap still
        // leaves a visible mark and a long hold does not glow for ever.
        final float grow = 1f - (1f - t) * (1f - t);
        final float max = Math.max(b.width(), b.height());
        final int save = c.save();
        c.clipRect(b.left(), b.top(), b.right(), b.bottom());
        panel.setColor((int) (0x2e * (1f - t)) << 24 | 0xffffff);
        c.drawCircle(rippleX, rippleY, max * (0.35f + 0.65f * grow), panel);
        c.restoreToCount(save);
        return true;
    }

    /** A {@link KeyIcons} glyph, scaled from its unit box, in the middle of a target. */
    private void drawIcon(Canvas c, String name, Toolbar.Bounds b, int colour) {
        final KeyIcons.Icon icon = KeyIcons.of(name);
        if (icon == null) {
            return;
        }
        final float size = cfg.dp(22);
        final int save = c.save();
        c.translate(b.centreX() - size / 2, b.centreY() - size / 2);
        c.scale(size, size);
        iconPaint.setStrokeWidth(icon.stroke());
        iconPaint.setColor(colour);
        c.drawPath(icon.path(), iconPaint);
        c.restoreToCount(save);
    }

    // ---- the cursor --------------------------------------------------------

    /**
     * {@code CursorView.b}: cap the bitmap at 32 logical px and apply the
     * hotspot, which arrives here as a positive offset into the bitmap. The
     * original translates by {@code pos + hot*scale} with a <em>negated</em>
     * hotspot, because its native parser rewrites the cursor's rect to
     * {@code Rect(-hot, size - hot)}; subtracting the positive one gives the
     * same result.
     */
    public void drawCursor(Canvas c, android.graphics.Bitmap shape, float hotX, float hotY,
                           float screenX, float screenY, Paint bitmapPaint) {
        if (shape == null || shape.isRecycled()) {
            return;
        }
        float k = Math.max(cfg.density, 1.0f);
        final int longest = Math.max(shape.getWidth(), shape.getHeight());
        if (longest > 32) {
            k *= 32.0f / longest;
        }
        matrix.reset();
        matrix.preScale(k, k);
        matrix.postTranslate(screenX - hotX * k, screenY - hotY * k);
        c.drawBitmap(shape, matrix, bitmapPaint);
    }
}
