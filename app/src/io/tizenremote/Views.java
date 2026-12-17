package io.tizenremote;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

/** The custom pieces: the touchpad (and pointer), the round arrows, the hold ring, the skip strip and the volume bar. */
final class Views {
    private Views() {}

    interface Remote {
        void key(String key);
        void press(String key);
        void release(String key);
        void mouse(int dx, int dy);
        void click();
        void playPause();
        void tick();   // a short vibration
    }

    // MARK: - Touchpad and pointer

    @SuppressLint("ViewConstructor")
    static final class Touchpad extends View {
        private final Ui ui;
        private Remote r;
        private final Handler h = new Handler(Looper.getMainLooper());
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG), hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean pointer;
        String hint = "";
        int speed = 2;

        private float lastX, lastY, accX, accY, downX, downY, fingerX = -1, fingerY = -1, twoY;
        private long downAt, lastTapAt, lastMoveAt;
        private boolean moved, twoFingers, holdingOk;
        private String lastDir;
        private int pending = 0;   // pointer: movement not sent yet
        private int pdx, pdy;

        Touchpad(Context c, Ui ui, Remote r) {
            super(c);
            this.ui = ui;
            this.r = r;
            fill.setColor(ui.dark ? 0x22FFFFFF : 0x22000000);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(ui.dp(2));
            ring.setColor(ui.dark ? 0x33FFFFFF : 0x33000000);
            hintPaint.setColor(ui.text3);
            hintPaint.setTextSize(ui.dp(12));
            hintPaint.setTextAlign(Paint.Align.CENTER);
            setContentDescription("Touchpad: swipe to move, tap for OK");
        }

        private int step() { return ui.dp(speed == 1 ? 60 : speed == 3 ? 32 : 44); }

        private final Runnable longPress = () -> {
            if (!moved && !twoFingers && !pointer) { holdingOk = true; r.press("KEY_ENTER"); r.tick(); }
        };
        private final Runnable singleTap = () -> r.key("KEY_ENTER");
        private final Runnable repeat = new Runnable() {
            @Override public void run() {
                if (lastDir == null) return;
                if (SystemClock.uptimeMillis() - lastMoveAt >= 330) { r.key(lastDir); r.tick(); }
                h.postDelayed(this, 130);
            }
        };
        private final Runnable flushPointer = () -> { if (pdx != 0 || pdy != 0) { r.mouse(pdx, pdy); pdx = pdy = 0; } pending = 0; };

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = lastX = e.getX(); downY = lastY = e.getY();
                    accX = accY = 0; moved = false; twoFingers = false; holdingOk = false; lastDir = null;
                    downAt = SystemClock.uptimeMillis(); lastMoveAt = downAt;
                    fingerX = e.getX(); fingerY = e.getY();
                    h.postDelayed(longPress, 450);
                    getParent().requestDisallowInterceptTouchEvent(true);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    twoFingers = true;
                    h.removeCallbacks(longPress);
                    twoY = avgY(e);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float x = e.getX(), y = e.getY();
                    fingerX = x; fingerY = y;
                    if (twoFingers && e.getPointerCount() >= 2) {
                        float ay = avgY(e), dy = ay - twoY;
                        if (Math.abs(dy) >= step() * 0.8f) {
                            r.key(dy < 0 ? "KEY_VOLUP" : "KEY_VOLDOWN"); r.tick();
                            twoY = ay;
                        }
                        invalidate();
                        return true;
                    }
                    float dx = x - lastX, dy = y - lastY;
                    lastX = x; lastY = y;
                    if (!moved && Math.hypot(x - downX, y - downY) > ui.dp(8)) { moved = true; h.removeCallbacks(longPress); }
                    if (pointer) {
                        pdx += Math.round(dx * 1.6f); pdy += Math.round(dy * 1.6f);
                        if (pending == 0) { pending = 1; h.postDelayed(flushPointer, 25); }
                    } else if (moved) {
                        if (Math.abs(dx) + Math.abs(dy) > ui.dp(1.5f)) lastMoveAt = SystemClock.uptimeMillis();
                        accX += dx; accY += dy;
                        int s = step();
                        while (Math.abs(accX) >= s || Math.abs(accY) >= s) {
                            String k;
                            if (Math.abs(accX) >= Math.abs(accY)) { k = accX > 0 ? "KEY_RIGHT" : "KEY_LEFT"; accX -= Math.signum(accX) * s; accY = 0; }
                            else { k = accY > 0 ? "KEY_DOWN" : "KEY_UP"; accY -= Math.signum(accY) * s; accX = 0; }
                            r.key(k); r.tick();
                            if (lastDir == null) h.postDelayed(repeat, 330);
                            lastDir = k;
                        }
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    h.removeCallbacks(longPress);
                    h.removeCallbacks(repeat);
                    long now = SystemClock.uptimeMillis();
                    if (holdingOk) {
                        r.release("KEY_ENTER");
                    } else if (e.getActionMasked() == MotionEvent.ACTION_UP && !moved && !twoFingers && now - downAt < 300) {
                        if (pointer) { r.key("KEY_ENTER"); r.tick(); }   // the TV refuses pointer clicks in its apps; the item under the cursor has focus, so OK opens it
                        else if (now - lastTapAt < 260) {
                            h.removeCallbacks(singleTap);
                            r.playPause(); r.tick();
                            lastTapAt = 0;
                        } else {
                            lastTapAt = now;
                            h.postDelayed(singleTap, 230);
                            r.tick();
                        }
                    }
                    if (pointer) flushPointer.run();
                    lastDir = null;
                    fingerX = fingerY = -1;
                    invalidate();
                    return true;
                }
            }
            return true;
        }

        private static float avgY(MotionEvent e) {
            float s = 0;
            for (int i = 0; i < e.getPointerCount(); i++) s += e.getY(i);
            return s / e.getPointerCount();
        }

        @Override protected void onDraw(Canvas c) {
            if (fingerX >= 0) {
                c.drawCircle(fingerX, fingerY, ui.dp(22), fill);
                c.drawCircle(fingerX, fingerY, ui.dp(32), ring);
            }
            drawHint(c, hint, 0, getWidth(), getHeight() - ui.dp(16), hintPaint, ui);
        }
    }

    /**
     * 0.23-beta.8: a hint of at most 2 lines, centred between left and right with 16dp each side, the last line's
     * baseline at bottom; a line that still doesn't fit ends in "…".
     */
    static void drawHint(Canvas c, String hint, float left, float right, float bottom, Paint p, Ui ui) {
        if (hint == null || hint.isEmpty()) return;
        String[] lines = hint.split("\n");
        int n = Math.min(2, lines.length);
        float room = right - left - ui.dp(32);
        if (room <= ui.dp(20)) return;
        android.text.TextPaint tp = new android.text.TextPaint(p);
        float y = bottom - (n - 1) * ui.dp(17);
        for (int i = 0; i < n; i++) {
            CharSequence l = android.text.TextUtils.ellipsize(lines[i], tp, room, android.text.TextUtils.TruncateAt.END);
            c.drawText(l, 0, l.length(), (left + right) / 2f, y, p);
            y += ui.dp(17);
        }
    }

    // MARK: - Mouse (the phone as a Bluetooth mouse)

    interface Mouse {
        void move(int dx, int dy);
        void click();
        void hold(boolean down);   // a still half second: hold OK (an app's menu) or the button, by the settings
        void rightClick();
        void pointing(boolean on);   // Point mode: the phone's movement moves the cursor while the thumb is down
        void scroll(int vertical, int sideways);
        void tick();
        void strongTick();
        /** 0.23-beta.5: the finger left the pad (lifted, or the touch was cancelled). */
        default void lifted() {}
    }

    /**
     * One thumb: slide to move (faster slides go further), tap to click, keep still half a second to hold (OK held,
     * as on the TV's remote, or the button to drag), lift to let go. Two fingers: slide to scroll any way, tap for a
     * right click. A strip along the thumb-side edge scrolls up and down (a flick keeps going), the bottom one
     * sideways.
     */
    @SuppressLint("ViewConstructor")
    static final class MousePad extends View {
        private final Ui ui;
        private Mouse m;
        private final Handler h = new Handler(Looper.getMainLooper());
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
                line = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG), hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean leftHanded;
        boolean point;   // Point mode: the thumb on the pad lets the phone's movement move the cursor
        int speed = 2;
        String hint = "";
        private boolean phoneMoved;

        /**
         * Point mode: the phone moved, so the hold's 0.7 s starts again from now. Pointing at an item and then
         * keeping the phone still holds OK on it (1.6 gave up on the hold once the phone had moved at all).
         */
        void phoneMoved() {
            if (holding || twoFingers || kind != MOVE || fingerX < 0) return;
            phoneMoved = true;
            h.removeCallbacks(startHold);
        }

        /**
         * 1.14, Point mode: a hold is its own touch. Point at the item (thumb down, move the phone), lift the thumb,
         * then put it down again and keep the phone still: OK is held. Pausing while pointing no longer holds (1.11
         * did, which caught a title whenever the cursor stopped on one). A hand's tremor doesn't count as moving.
         */
        boolean phoneMovedThisTouch() { return phoneMoved; }

        boolean isHolding() { return holding; }

        private static final int MOVE = 0, VERTICAL = 1, SIDEWAYS = 2;
        private int kind;
        private float lastX, lastY, downX, downY, fingerX = -1, fingerY = -1, restX, restY, accScroll;
        private long downAt, lastAt;
        private boolean moved, holding;
        private float velocity;   // scroll strip: steps per second, for the flick

        MousePad(Context c, Ui ui, Mouse m) {
            super(c);
            this.ui = ui;
            this.m = m;
            fill.setColor(ui.dark ? 0x22FFFFFF : 0x22000000);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(ui.dp(2));
            line.setColor(ui.dark ? 0x40FFFFFF : 0x33000000);   // 0.23-beta.10: easier to see
            line.setStrokeWidth(ui.dp(1.5f));
            line.setStrokeCap(Paint.Cap.ROUND);
            label.setColor(ui.text3);
            label.setTextSize(ui.dp(11));
            label.setTextAlign(Paint.Align.CENTER);
            hintPaint.setColor(ui.text3);
            hintPaint.setTextSize(ui.dp(12));
            hintPaint.setTextAlign(Paint.Align.CENTER);
            setContentDescription("Mouse: slide to move, tap to click, hold still to hold OK; two fingers scroll, two-finger tap right-clicks");
        }

        /** 0.23-beta.8: the mini touchpad: slim scroll strips that fit inside it, below its style icons. */
        boolean compact;
        private float strip() { return compact ? ui.dp(30) : ui.dp(46); }
        private float bottomStrip() { return compact ? ui.dp(26) : ui.dp(40); }
        private float stripTop() { return compact ? ui.dp(44) : ui.dp(56); }
        private float stripLeft() { return leftHanded ? 0 : getWidth() - strip(); }
        private boolean inVertical(float x, float y) { return x >= stripLeft() && x <= stripLeft() + strip() && y < getHeight() - bottomStrip(); }
        private boolean inSideways(float x, float y) { return y >= getHeight() - bottomStrip(); }
        private float scrollStep() { return ui.dp(22); }

        /**
         * 0.23-beta.5: a still finger holds only in Mouse mode, after 0.9 s (was 0.5 s, and 0.6 s in Point mode, where
         * the thumb rests on the pad by design and held OK by itself). "Nothing" in Settings turns it off.
         */
        boolean holdNothing;
        private static final long HOLD_MS = 900;
        private boolean holdAllowed() { return !point && !holdNothing; }

        private final Runnable startHold = () -> {
            if (holdAllowed() && kind == MOVE && !moved && !this.twoFingers) { holding = true; m.hold(true); m.strongTick(); invalidate(); }
        };

        private final Runnable fling = new Runnable() {
            @Override public void run() {
                if (Math.abs(velocity) < 2.5f) { velocity = 0; return; }
                accScroll += velocity / 60f;
                int steps = (int) accScroll;
                if (steps != 0) { accScroll -= steps; m.scroll(steps, 0); m.tick(); }
                velocity *= 0.93f;
                h.postDelayed(this, 16);
            }
        };

        /** Mouse counts for a finger movement: slow movements stay precise, quick ones cover the screen. */
        private float gain(float pxPerMs) {
            float base = speed == 1 ? 0.55f : speed == 3 ? 1.0f : 0.75f;
            float dpPerMs = pxPerMs / ui.dp(1);
            return base * (1f + Math.min(dpPerMs * 1.6f, 3.2f));
        }

        private float carryX, carryY;
        private boolean twoFingers, twoMoved;
        private float twoX, twoY, twoStartX, twoStartY, twoAccV, twoAccH;
        private long twoAt;

        private static float avg(MotionEvent e, boolean x) {
            float s = 0;
            int n = Math.min(2, e.getPointerCount());
            for (int i = 0; i < n; i++) s += x ? e.getX(i) : e.getY(i);
            return s / n;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    h.removeCallbacks(fling);
                    velocity = 0;
                    float x = e.getX(), y = e.getY();
                    downX = lastX = restX = x; downY = lastY = restY = y;
                    fingerX = x; fingerY = y;
                    downAt = lastAt = SystemClock.uptimeMillis();
                    moved = false; holding = false; accScroll = 0; carryX = carryY = 0; twoFingers = false; phoneMoved = false;
                    kind = inVertical(x, y) ? VERTICAL : inSideways(x, y) ? SIDEWAYS : MOVE;
                    if (kind == MOVE && holdAllowed()) h.postDelayed(startHold, HOLD_MS);
                    if (kind == MOVE && point) m.pointing(true);
                    getParent().requestDisallowInterceptTouchEvent(true);
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (holding || kind != MOVE || twoFingers) return true;
                    h.removeCallbacks(startHold);
                    if (point) m.pointing(false);
                    twoFingers = true; twoMoved = false;
                    twoX = twoStartX = avg(e, true); twoY = twoStartY = avg(e, false);
                    twoAccV = twoAccH = 0;
                    twoAt = SystemClock.uptimeMillis();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (twoFingers) {
                        if (e.getPointerCount() < 2) return true;   // one lifted first: nothing until both are up
                        float ax = avg(e, true), ay = avg(e, false);
                        float dx = ax - twoX, dy = ay - twoY;
                        twoX = ax; twoY = ay;
                        fingerX = ax; fingerY = ay;
                        if (!twoMoved && Math.hypot(ax - twoStartX, ay - twoStartY) > ui.dp(8)) twoMoved = true;
                        if (twoMoved) {
                            // Fingers' direction is the scroll's, as on the strips.
                            // 0.23-beta.6: sideways (sent as arrow keys) only when clearly sideways, twice the up-down.
                            if (Math.abs(dx) >= 2 * Math.abs(dy)) twoAccH += dx / scrollStep();
                            else if (Math.abs(dy) >= Math.abs(dx)) twoAccV += -dy / scrollStep();
                            int v = (int) twoAccV, sw = (int) twoAccH;
                            if (v != 0 || sw != 0) { twoAccV -= v; twoAccH -= sw; m.scroll(v, sw); m.tick(); }
                        }
                        invalidate();
                        return true;
                    }
                    float x = e.getX(), y = e.getY();
                    long now = SystemClock.uptimeMillis();
                    float dx = x - lastX, dy = y - lastY;
                    long dt = Math.max(1, now - lastAt);
                    lastX = x; lastY = y; lastAt = now;
                    fingerX = x; fingerY = y;
                    if (!moved && Math.hypot(x - downX, y - downY) > ui.dp(7)) moved = true;
                    if (kind == MOVE) {
                        // Before a hold starts, a slight drift resets the half second, so only a still finger holds.
                        if (!holding && Math.hypot(x - restX, y - restY) > ui.dp(4)) {
                            restX = x; restY = y;
                            h.removeCallbacks(startHold);
                            if (!moved && holdAllowed()) h.postDelayed(startHold, HOLD_MS);
                        }
                        if (moved) {
                            float g = gain((float) Math.hypot(dx, dy) / dt);
                            carryX += dx / ui.dp(1) * g; carryY += dy / ui.dp(1) * g;
                            int mx = (int) carryX, my = (int) carryY;
                            if (mx != 0 || my != 0) { carryX -= mx; carryY -= my; m.move(mx, my); }
                        }
                    } else {
                        // The thumb's direction is the scroll's: down scrolls down, right scrolls right.
                        float d = kind == VERTICAL ? -dy : dx;
                        accScroll += d / scrollStep();
                        int steps = (int) accScroll;
                        if (steps != 0) {
                            accScroll -= steps;
                            if (kind == VERTICAL) m.scroll(steps, 0); else m.scroll(0, steps);
                            m.tick();
                        }
                        float inst = (d / scrollStep()) * 1000f / dt;
                        velocity = velocity * 0.6f + inst * 0.4f;
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    h.removeCallbacks(startHold);
                    if (point) m.pointing(false);
                    long now = SystemClock.uptimeMillis();
                    boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                    if (twoFingers) {
                        if (up && !twoMoved && now - twoAt < 350) { m.rightClick(); m.tick(); }
                        twoFingers = false;
                    } else if (holding) { m.hold(false); holding = false; }
                    else if (up && kind == MOVE && !moved && now - downAt < 300) { m.click(); m.tick(); }
                    if (up && kind == VERTICAL && moved && now - lastAt < 60 && Math.abs(velocity) > 6) h.post(fling);
                    m.lifted();
                    fingerX = fingerY = -1;
                    invalidate();
                    return true;
                }
            }
            return true;
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            h.removeCallbacksAndMessages(null);
            if (holding) { m.hold(false); holding = false; }
            if (point) m.pointing(false);
            m.lifted();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), ht = getHeight(), s = strip(), b = bottomStrip();
            // The scroll strips, each marked with a faint line and small arrows (slimmer on the mini pad, all inside it).
            float lx = leftHanded ? s : w - s, top = stripTop();
            c.drawLine(lx, top, lx, ht - b - ui.dp(compact ? 4 : 10), line);
            c.drawLine(ui.dp(compact ? 10 : 18), ht - b, w - ui.dp(compact ? 10 : 18), ht - b, line);
            float cx = leftHanded ? s / 2 : w - s / 2, mid = (top + ht - b) / 2;
            if (compact) {
                c.drawText("▲", cx, mid - ui.dp(2), label);
                c.drawText("▼", cx, mid + ui.dp(12), label);
                c.drawText("◀  ▶", w / 2, ht - b / 2 + ui.dp(4), label);
            } else {
                c.drawText("▲", cx, mid - ui.dp(14), label);
                c.drawText("▼", cx, mid + ui.dp(22), label);
                c.drawText("◀  scroll  ▶", w / 2, ht - b / 2 + ui.dp(4), label);
            }
            if (fingerX >= 0) {
                ring.setColor(holding ? ui.accent : (ui.dark ? 0x33FFFFFF : 0x33000000));
                c.drawCircle(fingerX, fingerY, ui.dp(22), fill);
                c.drawCircle(fingerX, fingerY, ui.dp(holding ? 36 : 32), ring);
            }
            // The hint between the strips, above the bottom one.
            drawHint(c, hint, leftHanded ? s : 0, leftHanded ? w : w - s, ht - b - ui.dp(compact ? 8 : 18), hintPaint, ui);
        }
    }

    // MARK: - Round arrows

    @SuppressLint("ViewConstructor")
    static final class DPad extends View {
        private final Ui ui;
        private final Remote r;
        private final Handler h = new Handler(Looper.getMainLooper());
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG), ok = new Paint(Paint.ANTI_ALIAS_FLAG), okText = new Paint(Paint.ANTI_ALIAS_FLAG), lit = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.drawable.Drawable[] arrows;
        private String down;
        private boolean held;

        DPad(Context c, Ui ui, Remote r) {
            super(c);
            this.ui = ui;
            this.r = r;
            disc.setColor(ui.surface);
            ok.setColor(ui.dark ? 0xFFF5F5F7 : 0xFF1C1C1E);
            okText.setColor(ui.dark ? 0xFF111111 : 0xFFFFFFFF);
            okText.setTextAlign(Paint.Align.CENTER);
            okText.setTextSize(ui.dp(20));
            okText.setFakeBoldText(true);
            lit.setColor(ui.dark ? 0x22FFFFFF : 0x14000000);
            arrows = new android.graphics.drawable.Drawable[]{
                Icons.of(Icons.UP, ui.text2, false), Icons.of(Icons.DOWN, ui.text2, false),
                Icons.of(Icons.LEFT, ui.text2, false), Icons.of(Icons.RIGHT, ui.text2, false)};
            setContentDescription("Arrows and OK");
        }

        private final Runnable repeat = new Runnable() {
            @Override public void run() {
                if (down == null) return;
                if (down.equals("KEY_ENTER")) { held = true; r.press("KEY_ENTER"); r.tick(); return; }
                r.key(down); r.tick();
                h.postDelayed(this, 120);
            }
        };

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, rad = Math.min(cx, cy);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    float dx = e.getX() - cx, dy = e.getY() - cy;
                    double dist = Math.hypot(dx, dy);
                    if (dist > rad) return false;
                    if (dist < rad * 0.36f) down = "KEY_ENTER";
                    else if (Math.abs(dx) > Math.abs(dy)) down = dx > 0 ? "KEY_RIGHT" : "KEY_LEFT";
                    else down = dy > 0 ? "KEY_DOWN" : "KEY_UP";
                    held = false;
                    if (!down.equals("KEY_ENTER")) { r.key(down); r.tick(); }
                    h.postDelayed(repeat, down.equals("KEY_ENTER") ? 450 : 400);
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    h.removeCallbacks(repeat);
                    if ("KEY_ENTER".equals(down)) {
                        if (held) r.release("KEY_ENTER");
                        else if (e.getActionMasked() == MotionEvent.ACTION_UP) { r.key("KEY_ENTER"); r.tick(); }
                    }
                    down = null;
                    invalidate();
                    return true;
            }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, rad = Math.min(cx, cy) - ui.dp(2);
            c.drawCircle(cx, cy, rad, disc);
            if (down != null && !down.equals("KEY_ENTER")) {
                RectF o = new RectF(cx - rad, cy - rad, cx + rad, cy + rad);
                float start = down.equals("KEY_RIGHT") ? -45 : down.equals("KEY_DOWN") ? 45 : down.equals("KEY_LEFT") ? 135 : 225;
                c.drawArc(o, start, 90, true, lit);
            }
            c.drawCircle(cx, cy, rad * 0.36f, ok);
            c.drawText("OK", cx, cy + ui.dp(7), okText);
            int s = ui.dp(28), off = (int) (rad * 0.72f);
            int[][] pos = {{0, -off}, {0, off}, {-off, 0}, {off, 0}};
            for (int i = 0; i < 4; i++) {
                int x = (int) cx + pos[i][0] - s / 2, y = (int) cy + pos[i][1] - s / 2;
                arrows[i].setBounds(x, y, x + s, y + s);
                arrows[i].draw(c);
            }
        }
    }

    // MARK: - Hold ring (Home: Samsung's home; power: off, then the sleep timer)

    interface Hold {
        /** A tap (released before the first stage). */
        void tap();
        /** Each stage reached while still held (1, 2, ...). */
        void stage(int n);
        /** Released after reaching this stage (at least 1). */
        void released(int stage);
    }

    @SuppressLint("ViewConstructor")
    static final class HoldFrame extends FrameLayout {
        private final Ui ui;
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Handler h = new Handler(Looper.getMainLooper());
        int[] stagesMs;
        Hold hold;
        private long downAt;
        private int stage;
        private boolean active;
        private final float radius;

        HoldFrame(Context c, Ui ui, float cornerDp, int[] stagesMs, Hold hold) {
            super(c);
            this.ui = ui;
            this.stagesMs = stagesMs;
            this.hold = hold;
            radius = ui.dp(cornerDp);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(ui.dp(3));
            ringPaint.setStrokeCap(Paint.Cap.ROUND);
            ringPaint.setColor(ui.dark ? 0xFFFFFFFF : 0xFF1C1C1E);
            setWillNotDraw(false);
            setClickable(true);
        }

        private final Runnable tickRun = new Runnable() {
            @Override public void run() {
                if (!active) return;
                long held = SystemClock.uptimeMillis() - downAt;
                while (stage < stagesMs.length && held >= stagesMs[stage]) { stage++; hold.stage(stage); }
                invalidate();
                if (stage < stagesMs.length) h.postDelayed(this, 16);
            }
        };

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    active = true; stage = 0; downAt = SystemClock.uptimeMillis();
                    setPressed(true);
                    h.post(tickRun);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!active) return true;
                    active = false;
                    setPressed(false);
                    h.removeCallbacks(tickRun);
                    if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                        if (stage == 0) hold.tap(); else hold.released(stage);
                    }
                    invalidate();
                    return true;
            }
            return true;
        }

        /** 1.0: a turning arc round the button while something it started is under way (turning the TV on). */
        private boolean busy;
        private Paint busyPaint;

        void busy(boolean on) { if (busy != on) { busy = on; invalidate(); } }

        @Override protected void dispatchDraw(Canvas c) {
            super.dispatchDraw(c);
            if (busy && !active) {
                float inset = ui.dp(2);
                float a = (SystemClock.uptimeMillis() % 1100) / 1100f * 360f;
                if (busyPaint == null) { busyPaint = new Paint(ringPaint); busyPaint.setColor(ui.accent); }
                c.drawArc(new RectF(inset, inset, getWidth() - inset, getHeight() - inset), a, 100, false, busyPaint);
                postInvalidateOnAnimation();
            }
            if (!active || stagesMs.length == 0) return;
            long held = SystemClock.uptimeMillis() - downAt;
            if (held < 150) return;
            float total = stagesMs[stagesMs.length - 1];
            float f = Math.min(1f, held / total);
            float inset = ui.dp(3);
            RectF o = new RectF(inset, inset, getWidth() - inset, getHeight() - inset);
            float r = Math.max(0, radius - inset);
            android.graphics.Path p = new android.graphics.Path();
            p.addRoundRect(o, r, r, android.graphics.Path.Direction.CW);
            android.graphics.PathMeasure pm = new android.graphics.PathMeasure(p, false);
            android.graphics.Path seg = new android.graphics.Path();
            pm.getSegment(0, pm.getLength() * f, seg, true);
            c.drawPath(seg, ringPaint);
        }
    }

    // MARK: - Skip strip (Playing): hold and drag, the further the faster

    @SuppressLint("ViewConstructor")
    static final class Scrub extends View {
        private final Ui ui;
        private final Remote r;
        private final Handler h = new Handler(Looper.getMainLooper());
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), fillP = new Paint(Paint.ANTI_ALIAS_FLAG),
                mark = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float downX, x = -1, offset;
        private boolean dragging;
        private android.animation.ValueAnimator spring;

        /** 0.23: a slider with a centre mark: the dot follows the finger and springs back to the middle on release. */
        Scrub(Context c, Ui ui, Remote r) {
            super(c);
            this.ui = ui;
            this.r = r;
            track.setColor(ui.surface2);
            fillP.setColor(Ui.alpha(ui.accent, 0x99));
            mark.setColor(ui.text3);
            mark.setStrokeWidth(ui.dp(2));
            mark.setStrokeCap(Paint.Cap.ROUND);
            dot.setColor(ui.accent);
            glow.setColor(Ui.alpha(ui.accent, 0x40));
            setContentDescription("Drag the dot to skip further");
        }

        private final Runnable repeat = new Runnable() {
            @Override public void run() {
                if (!dragging) return;
                float d = x - downX;
                if (Math.abs(d) > ui.dp(16)) {
                    r.key(d > 0 ? "KEY_RIGHT" : "KEY_LEFT");
                    r.tick();
                }
                long every = (long) Math.max(70, 520 - Math.abs(d) / ui.d * 3.2f);
                h.postDelayed(this, every);
            }
        };

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (spring != null) spring.cancel();
                    downX = x = e.getX(); dragging = true; offset = 0;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    h.postDelayed(repeat, 150);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    x = e.getX();
                    offset = Math.max(-half(), Math.min(half(), x - downX));
                    invalidate();
                    return true;
                default:
                    dragging = false;
                    h.removeCallbacks(repeat);
                    x = -1;
                    spring = android.animation.ValueAnimator.ofFloat(offset, 0);
                    spring.setDuration(260);
                    spring.setInterpolator(new android.view.animation.OvershootInterpolator(1.6f));
                    spring.addUpdateListener(a -> { offset = (float) a.getAnimatedValue(); invalidate(); });
                    spring.start();
                    return true;
            }
        }

        /** How far the dot can travel from the middle. */
        private float half() { return Math.max(0, getWidth() / 2f - ui.dp(16)); }

        @Override protected void onDraw(Canvas c) {
            float cy = getHeight() / 2f, cx = getWidth() / 2f, th = ui.dp(6), pad = ui.dp(6);
            c.drawRoundRect(new RectF(pad, cy - th / 2, getWidth() - pad, cy + th / 2), th / 2, th / 2, track);
            float px = cx + offset;
            if (Math.abs(offset) > 1) c.drawRoundRect(new RectF(Math.min(cx, px), cy - th / 2, Math.max(cx, px), cy + th / 2), th / 2, th / 2, fillP);
            c.drawLine(cx, cy - ui.dp(9), cx, cy + ui.dp(9), mark);
            if (dragging) c.drawCircle(px, cy, ui.dp(18), glow);
            c.drawCircle(px, cy, ui.dp(11), dot);
        }
    }

    // MARK: - Volume bar

    interface Volume { void set(int level); }   // while sliding too, so the number and the TV follow the finger

    @SuppressLint("ViewConstructor")
    static final class VolumeBar extends View {
        private final Ui ui;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
                thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Volume v;
        int level = -1;
        /** 0.23-beta.18: false while the TV is off: no track, no touch. */
        boolean enabled = true;
        /** 1.0.1: the level may be out of date: the fill and thumb dim. */
        boolean stale;

        VolumeBar(Context c, Ui ui, Volume v) {
            super(c);
            this.ui = ui;
            this.v = v;
            track.setColor(ui.surface2);
            fill.setColor(ui.text);
            thumb.setColor(ui.text);
            setContentDescription("Volume");
        }

        /**
         * 0.23-beta.18: a tap or a drag sets the volume where the finger is, even while the TV's level isn't known yet
         * (beta.12 to 17 ignored the bar then, and an unread level left it dead and empty).
         */
        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!enabled || getWidth() <= 0) return false;
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            if (a == MotionEvent.ACTION_CANCEL) return true;
            int l = Math.max(0, Math.min(100, Math.round(e.getX() / getWidth() * 100)));
            if (l != level) { level = l; invalidate(); v.set(level); }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            if (!enabled) return;
            float h = ui.dp(8), cy = getHeight() / 2f;
            RectF t = new RectF(0, cy - h / 2, getWidth(), cy + h / 2);
            c.drawRoundRect(t, h / 2, h / 2, track);
            if (level < 0) return;
            int alpha = stale ? 100 : 255;
            fill.setAlpha(alpha);
            thumb.setAlpha(alpha);
            float x = getWidth() * level / 100f;
            RectF f = new RectF(0, cy - h / 2, Math.max(h, x), cy + h / 2);
            c.drawRoundRect(f, h / 2, h / 2, fill);
            c.drawCircle(Math.max(ui.dp(7), Math.min(getWidth() - ui.dp(7), x)), cy, ui.dp(7), thumb);
        }
    }

    static void tick(View v, boolean on) {
        if (on) v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
    }

    static void strongTick(View v, boolean on) {
        if (on) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
    }
}
