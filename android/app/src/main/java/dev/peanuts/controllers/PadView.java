package dev.peanuts.controllers;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.HashMap;
import java.util.Map;

/**
 * A controller drawn in code, live: the sticks move with the player's sticks, pressed buttons light up, ZL and ZR fill with the trigger's travel, and one part
 * can pulse (the set-up's "press the button that lights up"). The face buttons carry the controller's own labels (PadSetup layout). Colours come from the
 * caller (the page's theme), so it fits every theme. Fed with the controller's own KeyEvents and MotionEvents (key, motion); parts by Android's positions,
 * or by the set-up's record of where each key sits (parts).
 */
public final class PadView extends View {
    public static final String[] PARTS = {"north", "east", "south", "west", "l", "r", "zl", "zr", "ls", "rs", "dup", "ddown", "dleft", "dright", "plus", "minus", "home"};

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path body = new Path();
    private final Map<String, Boolean> down = new HashMap<>();
    private final Map<Integer, String> parts = new HashMap<>();
    private float lx, ly, rx, ry, zl, zr;
    private int layout = PadSetup.XBOX;
    private String pulse;
    private float glow;
    private ValueAnimator anim;
    private int bodyTop = 0xFF4A4B50, bodyBottom = 0xFF2A2B2F, ink = 0xFFE8EAED, lit = 0xFFFFD54F, onLit = 0xFF2A1D0C, dim = 0xFF2E2F33;

    public PadView(Context c) {
        super(c);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        line.setStyle(Paint.Style.STROKE);
        defaults();
    }

    /** The body's gradient, the labels' ink, the light and the ink on it, the unlit buttons */
    public PadView colours(int top, int bottom, int ink, int lit, int onLit, int dim) {
        bodyTop = top; bodyBottom = bottom; this.ink = ink; this.lit = lit; this.onLit = onLit; this.dim = dim;
        invalidate();
        return this;
    }

    public PadView layout(int l) { layout = l; invalidate(); return this; }

    /** Where each key sits, as the set-up found it (keycode to part); null: Android's positions */
    public PadView parts(Map<Integer, String> found) { defaults(); if (found != null) parts.putAll(found); invalidate(); return this; }

    /** One part pulses (null: none) */
    public void pulse(String part) {
        pulse = part;
        if (part == null) { if (anim != null) anim.cancel(); glow = 0; invalidate(); return; }
        if (anim == null) {
            anim = ValueAnimator.ofFloat(0.35f, 1f);
            anim.setDuration(800);
            anim.setRepeatMode(ValueAnimator.REVERSE);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.addUpdateListener(a -> { glow = (float) a.getAnimatedValue(); invalidate(); });
        }
        if (!anim.isRunning()) anim.start();
    }

    /** Lets everything go (a new controller, the page left) */
    public void clear() { down.clear(); lx = ly = rx = ry = zl = zr = 0; invalidate(); }

    /** The part a key presses on this drawing, null for none */
    public String partOf(int keyCode) { return parts.get(keyCode); }

    /** A key of the shown controller; true when it is one of its parts */
    public boolean key(KeyEvent e) {
        String p = parts.get(e.getKeyCode());
        if (p == null) return false;
        down.put(p, e.getAction() == KeyEvent.ACTION_DOWN);
        invalidate();
        return true;
    }

    /** A stick, trigger or hat event of the shown controller */
    public void motion(MotionEvent e) {
        lx = e.getAxisValue(MotionEvent.AXIS_X); ly = e.getAxisValue(MotionEvent.AXIS_Y);
        boolean z = e.getDevice() != null && e.getDevice().getMotionRange(MotionEvent.AXIS_Z) != null;
        rx = e.getAxisValue(z ? MotionEvent.AXIS_Z : MotionEvent.AXIS_RX); ry = e.getAxisValue(z ? MotionEvent.AXIS_RZ : MotionEvent.AXIS_RY);
        zl = Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE));
        zr = Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS));
        float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        down.put("dleft", hx < -0.5f); down.put("dright", hx > 0.5f); down.put("dup", hy < -0.5f); down.put("ddown", hy > 0.5f);
        invalidate();
    }

    private void defaults() {
        parts.clear();
        int[] k = {KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
                KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR, KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_MODE};
        for (int i = 0; i < k.length; i++) parts.put(k[i], PARTS[i]);
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        setMeasuredDimension(width, MeasureSpec.getMode(h) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(h) : Math.round(width * 360f / 520f));
    }

    @Override protected void onDetachedFromWindow() { if (anim != null) anim.cancel(); super.onDetachedFromWindow(); }

    // The drawing is laid out on a 520 x 360 grid, scaled to fit
    @Override protected void onDraw(Canvas c) {
        float s = Math.min(getWidth() / 520f, getHeight() / 360f);
        c.save();
        c.translate((getWidth() - 520 * s) / 2, (getHeight() - 360 * s) / 2);
        c.scale(s, s);
        String[] lab = labels();

        shoulder(c, "zl", new RectF(78, 34, 198, 82), lab[6], zl);
        shoulder(c, "zr", new RectF(322, 34, 442, 82), lab[7], zr);
        shoulder(c, "l", new RectF(90, 64, 220, 104), lab[4], 0);
        shoulder(c, "r", new RectF(300, 64, 430, 104), lab[5], 0);

        body.reset();
        body.moveTo(160, 96); body.lineTo(360, 96);
        body.cubicTo(425, 96, 462, 124, 478, 182); body.cubicTo(494, 240, 500, 296, 468, 322); body.cubicTo(440, 344, 402, 330, 384, 300);
        body.lineTo(362, 266); body.lineTo(158, 266); body.lineTo(136, 300);
        body.cubicTo(118, 330, 80, 344, 52, 322); body.cubicTo(20, 296, 26, 240, 42, 182); body.cubicTo(58, 124, 95, 96, 160, 96); body.close();
        fill.setShader(null); fill.setColor(0x73000000);
        c.save(); c.translate(0, 12); c.drawPath(body, fill); c.restore();   // the depth under the body
        fill.setShader(new LinearGradient(0, 96, 0, 340, bodyTop, bodyBottom, Shader.TileMode.CLAMP));
        c.drawPath(body, fill);
        fill.setShader(null);
        line.setColor(0x1AFFFFFF); line.setStrokeWidth(3);
        c.drawLine(170, 104, 350, 104, line);

        stick(c, "ls", 170, 165, lx, ly, 36, 27);
        stick(c, "rs", 312, 232, rx, ry, 34, 25);
        dpad(c, 212, 232);
        face(c, "north", 360, 133, lab[0]); face(c, "east", 392, 165, lab[1]); face(c, "south", 360, 197, lab[2]); face(c, "west", 328, 165, lab[3]);
        pill(c, "minus", 226, 131); pill(c, "plus", 294, 131);
        round(c, "home", 260, 168, 10, null);
        c.restore();
    }

    private String[] labels() {
        switch (layout) {
            case PadSetup.NINTENDO: return new String[] {"X", "A", "B", "Y", "L", "R", "ZL", "ZR"};
            case PadSetup.PLAYSTATION: return new String[] {"△", "○", "✕", "□", "L1", "R1", "L2", "R2"};
            case PadSetup.UNKNOWN: return new String[] {"", "", "", "", "L", "R", "ZL", "ZR"};
            default: return new String[] {"Y", "B", "A", "X", "LB", "RB", "LT", "RT"};
        }
    }

    private boolean on(String p) { Boolean b = down.get(p); return b != null && b; }

    private void ring(Canvas c, String p, float x, float y, float r) {
        if (!p.equals(pulse)) return;
        fill.setColor(lit); fill.setAlpha(Math.round(90 * glow));
        c.drawCircle(x, y, r + 10, fill);
        fill.setAlpha(255);
    }

    private void shoulder(Canvas c, String p, RectF r, String label, float travel) {
        boolean l = on(p) || p.equals(pulse) && glow > 0.6f;
        fill.setColor(dim); c.drawRoundRect(r, 18, 18, fill);
        if (travel > 0.02f) {   // the trigger's travel, filling from the bottom
            c.save(); c.clipRect(r.left, r.bottom - r.height() * Math.min(1, travel), r.right, r.bottom);
            fill.setColor(lit); c.drawRoundRect(r, 18, 18, fill); c.restore();
        }
        if (l) { fill.setColor(lit); if (p.equals(pulse) && !on(p)) fill.setAlpha(Math.round(255 * glow)); c.drawRoundRect(r, 18, 18, fill); fill.setAlpha(255); }
        text.setColor(l || travel > 0.5f ? onLit : ink); text.setTextSize(13);
        c.drawText(label, r.centerX(), p.startsWith("z") ? r.top + 20 : r.top + 22, text);
    }

    private void stick(Canvas c, String p, float x, float y, float ax, float ay, float base, float cap) {
        ring(c, p, x, y, base);
        fill.setColor(0xFF18191B); c.drawCircle(x, y, base, fill);
        float travel = base - cap;
        float cx = x + clamp(ax) * travel, cy = y + clamp(ay) * travel;
        boolean l = on(p) || Math.hypot(ax, ay) > 0.5f;
        fill.setColor(l ? lit : 0xFF3A3B3F); c.drawCircle(cx, cy, cap, fill);
        line.setColor(0x33FFFFFF); line.setStrokeWidth(1.5f); c.drawCircle(cx, cy, cap * 0.62f, line);
    }

    private void dpad(Canvas c, float x, float y) {
        fill.setColor(dim);
        c.drawRect(x - 11, y - 11, x + 11, y + 11, fill);
        arm(c, "dup", x - 11, y - 34, x + 11, y - 9);
        arm(c, "ddown", x - 11, y + 9, x + 11, y + 34);
        arm(c, "dleft", x - 34, y - 11, x - 9, y + 11);
        arm(c, "dright", x + 9, y - 11, x + 34, y + 11);
    }

    private void arm(Canvas c, String p, float l, float t, float r, float b) {
        boolean on = on(p) || p.equals(pulse) && glow > 0.6f;
        fill.setColor(on ? lit : dim);
        c.drawRoundRect(new RectF(l, t, r, b), 4, 4, fill);
    }

    private void face(Canvas c, String p, float x, float y, String label) { round(c, p, x, y, 15, label); }

    private void round(Canvas c, String p, float x, float y, float r, String label) {
        ring(c, p, x, y, r);
        boolean l = on(p);
        fill.setColor(l ? lit : p.equals(pulse) ? blend(dim, lit, glow) : dim);
        c.drawCircle(x, y, r, fill);
        line.setColor(0x40FFFFFF); line.setStrokeWidth(1); c.drawCircle(x, y, r, line);
        if (label != null && !label.isEmpty()) {
            text.setColor(l || p.equals(pulse) && glow > 0.6f ? onLit : ink); text.setTextSize(14);
            c.drawText(label, x, y + 5, text);
        }
    }

    private void pill(Canvas c, String p, float x, float y) {
        boolean l = on(p) || p.equals(pulse) && glow > 0.6f;
        fill.setColor(l ? lit : dim);
        c.drawRoundRect(new RectF(x - 11, y - 5, x + 11, y + 5), 5, 5, fill);
    }

    private static float clamp(float v) { return Math.max(-1, Math.min(1, v)); }

    private static int blend(int a, int b, float t) {
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t), Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }
}
