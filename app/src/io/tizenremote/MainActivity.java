package io.tizenremote;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Tizen Remote: three screens (Remote, Playing, Apps) under a header with Remote mode, the settings and power.
 * Home opens Free My TV on the TV directly, so Samsung's home never shows in between.
 */
public class MainActivity extends Activity implements Tv.Listener, Views.Remote {

    private static final int SPEECH = 7, PERMISSIONS = 8, BLUETOOTH = 9;

    private Tv tv;
    private Prefs prefs;
    private Ui ui;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> icons = new LruCache<>(64);

    private FrameLayout root, pages;
    private LinearLayout remotePage, playingPage, appsPage;
    private TextView tvName, tvSub, banner;
    private LinearLayout bannerBox;
    private LinearLayout[] tabViews = new LinearLayout[3];
    private String tab = "remote";
    private ImageView modeIcon;
    private FrameLayout modeButton;
    private Views.Touchpad touchpad;
    private Views.DPad dpad;
    private Views.MousePad mousePad;
    private LinearLayout mouseCover, mouseCoverButtons;
    private TextView mouseCoverTitle, mouseCoverText;
    private View volumeRowView;
    private Hid hid;
    private String autoApp = "", manualFor = null;
    private boolean hidTyping;
    private String typed = "";
    private FrameLayout padHolder;
    private LinearLayout padModes;
    private Views.VolumeBar volumeBar;
    private TextView volumeNumber, volumeLabel;
    private LinearLayout quickRow, tileGrid, recentRow;
    private ImageView playIcon;
    /** 1.18: whether the app is on screen, and when it last was (the lock-screen controls let go 3 minutes after). */
    static volatile boolean shown;
    static volatile long lastShown;
    private String nowOnTv = "";
    private View keyboardPanel, allAppsPanel, settingsPanel, setupPanel;
    private EditText keyboardField;
    private boolean typingFromTv, settingText;
    private int pickingTile = -1;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        tv = Tv.get(this);
        prefs = new Prefs(this);
        hid = new Hid(this);
        hid.setListener(s -> onHidState());
        hid.setTv(tv.slot(), tv.tvName());
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        // 0.23: decided once. An install with no saved TV is fresh (first-run setup and tour, no owner-specific
        // defaults); one that already had a TV keeps its tiles and settings and skips all of it.
        prefs.cleanRecentOnce();   // 0.23-beta.7
        if (prefs.install().isEmpty()) {
            boolean fresh = tv.host().isEmpty() && tv.slots().size() <= 1;
            prefs.install(fresh ? "fresh" : "existing");
            if (!fresh) prefs.onboarded(true);
        }
        build();
    }

    /** Builds (or rebuilds, after a theme change) the whole screen. */
    private void build() {
        moreSheet = null;   // 0.23: the sheet belongs to the old pad
        sheetFiller = null;
        searching = false;
        keyboardSeen = false;
        miniPads.clear();
        sheetMini = null;
        ui = new Ui(this, prefs);
        setTheme(ui.dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        Window w = getWindow();
        w.setStatusBarColor(ui.bg);
        w.setNavigationBarColor(ui.bg);
        int flags = 0;
        if (!ui.dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        w.getDecorView().setSystemUiVisibility(flags);

        root = new FrameLayout(this);
        root.setBackgroundColor(ui.bg);
        root.setFitsSystemWindows(true);

        LinearLayout main = ui.column();
        main.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(12));
        root.addView(main, new FrameLayout.LayoutParams(-1, -1));
        topLine = new ProgressLine();   // 1.0: power-on progress across the very top
        topLine.setVisibility(View.GONE);
        root.addView(topLine, new FrameLayout.LayoutParams(-1, ui.dp(3), Gravity.TOP));

        main.addView(header());
        // 1.12: PC, PS5 and Nuvio above the tabs, so the tabs sit between them and the pad: a tap meant for the
        // pad's mode buttons can't open an app by mistake.
        // 1.14: the apps in a tray of their own, set apart from the remote below (tabs and pad) by colour and space.
        LinearLayout tray = ui.column();
        tray.setBackground(ui.outlined(ui.tray, 22, ui.line));
        // 0.23-beta.6: compact: the tray 52 (tiles 40), the tabs 40.
        tray.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        quickRow = ui.row();
        tray.addView(quickRow, new LinearLayout.LayoutParams(-1, ui.dp(40)));
        main.addView(tray, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 10, 0, 0));
        tray.setVisibility(prefs.getBool("showTiles", true) ? View.VISIBLE : View.GONE);   // 0.23-beta.19
        tabsBar = tabs();
        main.addView(tabsBar, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(40)), 0, 12, 0, 0));

        bannerBox = ui.row();
        bannerBox.setBackground(ui.round(ui.surface, 14));
        bannerBox.setPadding(ui.dp(14), ui.dp(10), ui.dp(10), ui.dp(10));
        banner = ui.text("", 13, ui.text2, false);
        bannerBox.addView(banner, new LinearLayout.LayoutParams(0, -2, 1));
        TextView retry = ui.text("Retry", 13, ui.accent, true);
        retry.setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6));
        retry.setOnClickListener(v -> retry());
        bannerBox.addView(retry);
        bannerBox.setVisibility(View.GONE);
        main.addView(bannerBox, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 10, 0, 0));

        pages = new FrameLayout(this);
        main.addView(pages, ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 0, 0, 0));
        remotePage = remotePage();
        playingPage = playingPage();
        appsPage = appsPage();
        pages.addView(remotePage, new FrameLayout.LayoutParams(-1, -1));
        pages.addView(playingPage, new FrameLayout.LayoutParams(-1, -1));
        pages.addView(appsPage, new FrameLayout.LayoutParams(-1, -1));
        swipeBetween(playingPage);
        swipeBetween(appsPage);

        // 0.23: one bottom bar for all three tabs: the volume, then Keyboard | Home | Back.
        volumeRowView = volumeRow();
        main.addView(volumeRowView, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(46)), 0, 10, 0, 0));
        bottomBarView = bottomBar();
        main.addView(bottomBarView, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(48)), 0, 8, 0, 0));
        watchKeyboard();

        setContentView(root);
        showTab(prefs.tab());
        refreshTiles();
        updateRemoteMode();
    }

    // MARK: - Header

    private View header() {
        LinearLayout r = ui.row();
        LinearLayout names = ui.column();
        tvName = ui.text(tv.tvName(), 20, ui.text, true);
        tvSub = ui.text("", 12, ui.text3, false);
        tvSub.setPadding(0, ui.dp(4), 0, 0);
        names.addView(tvName);
        names.addView(tvSub);
        subLine = new ProgressLine();   // 1.0: the same progress, under the steps' text
        subLine.setVisibility(View.GONE);
        names.addView(subLine, ui.margins(new LinearLayout.LayoutParams(ui.dp(170), ui.dp(3)), 0, 6, 0, 0));
        names.setClickable(true);
        names.setContentDescription("TVs: switch or add one");
        names.setOnClickListener(v -> {
            if (tv.waking) { tv.cancelWake(); cancelOpenPlan("stopped"); wakeProgress(null, -1); toast("Stopped"); return; }   // 0.23-beta.16
            if (wakeFailed) { wakeFailed = false; wakeUp(); return; }   // 1.0: "Couldn't wake the TV · Try again"
            showTvs();
        });
        r.addView(names, new LinearLayout.LayoutParams(0, -2, 1));

        modeButton = circle(Icons.REMOTE);
        modeIcon = (ImageView) modeButton.getChildAt(0);
        modeButton.setContentDescription("Remote mode");
        modeButton.setOnClickListener(v -> {
            prefs.remoteMode(!prefs.remoteMode());
            tick();
            if (prefs.blackInRemoteMode()) { moreSheet = null; h.post(this::build); toast(prefs.remoteMode() ? "Remote mode on" : "Remote mode off"); return; }
            updateRemoteMode();
            toast(prefs.remoteMode() ? "Remote mode on" : "Remote mode off");
        });
        r.addView(modeButton, sq(44));

        FrameLayout gear = circle(Icons.GEAR);
        gear.setContentDescription("Settings");
        gear.setOnClickListener(v -> showSettings());
        r.addView(gear, ui.margins(sq(44), 8, 0, 0, 0));

        Views.HoldFrame power = new Views.HoldFrame(this, ui, 22, new int[]{1500, 3000}, new Views.Hold() {
            public void tap() {
                // 0.23-beta.12: the remote can still think it's connected after the TV went off (it stays connected
                // in the background since beta.6), so a tap asks the TV itself before saying "hold".
                if (!tv.connected()) { wakeUp(); return; }
                tv.powerState(st -> {
                    if ("on".equalsIgnoreCase(st)) toast("Hold to turn the TV off");
                    else { tv.log("Power: the TV says " + (st == null ? "nothing (off)" : st) + ": waking it"); tv.disconnect(); wakeUp(); }
                });
            }
            public void stage(int n) {
                tick();
                if (n == 2) showSleepTimer();
            }
            public void released(int stage) {
                if (stage == 1) { tv.key("KEY_POWER"); toast("Turning the TV off"); Controls.hide(MainActivity.this); }
            }
        });
        power.setBackground(ui.pressable(ui.surface, 22));
        ImageView pi = ui.icon(Icons.POWER, ui.text, false, 20);
        power.addView(pi, new FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER));
        power.setContentDescription("Power: hold to turn off, keep holding for the sleep timer");
        r.addView(power, ui.margins(sq(44), 8, 0, 0, 0));
        powerButton = power;
        return r;
    }

    private FrameLayout circle(String svg) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(ui.pressable(ui.surface, 22));
        ImageView i = ui.icon(svg, ui.text, false, 20);
        f.addView(i, new FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER));
        f.setClickable(true);
        return f;
    }

    private LinearLayout.LayoutParams sq(int dp) { return new LinearLayout.LayoutParams(ui.dp(dp), ui.dp(dp)); }

    private View tabsBar;

    /**
     * 1.16: on Remote, the tabs and the pad are one block (the tabs' bar runs into the pad, no gap, one colour), set
     * apart from the apps tray above. On Playing and Apps the bar stands alone.
     */
    private void styleTabsBar(boolean joined) {
        if (tabsBar == null) return;
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(joined ? padColour() : ui.surface);
        float r = ui.dp(22), b = joined ? 0 : r;
        g.setCornerRadii(new float[]{r, r, r, r, b, b, b, b});
        // 1.19: one border round the tabs and the pad together, with a thin line between them (the bar's own bottom
        // edge; the pad has no top edge), so the two read as parts of one block.
        int st = ui.dp(1.5f);
        g.setStroke(st, ui.line);
        tabsBar.setBackground(g);
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) pages.getLayoutParams();
        lp.topMargin = joined ? 0 : ui.dp(12);
        pages.setLayoutParams(lp);
    }

    private int padColour() { return ui.pad; }

    private View tabs() {
        LinearLayout r = ui.row();
        r.setBackground(ui.round(ui.surface, 16));
        r.setPadding(ui.dp(4), ui.dp(3), ui.dp(4), ui.dp(3));
        String[][] t = {{"remote", "Remote", Icons.REMOTE}, {"playing", "Playing", Icons.PLAY}, {"apps", "Apps", Icons.APPS}};
        for (int i = 0; i < 3; i++) {
            LinearLayout cell = ui.row();
            cell.setGravity(Gravity.CENTER);
            ImageView ic = new ImageView(this);
            cell.addView(ic, new LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)));
            TextView v = ui.text(t[i][1], 13, ui.text2, true);
            v.setPadding(ui.dp(7), 0, 0, 0);
            cell.addView(v);
            final String id = t[i][0];
            cell.setOnClickListener(x -> { showTab(id); tick(); });
            cell.setTag(t[i]);
            tabViews[i] = cell;
            r.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
        }
        return r;
    }

    private void showTab(String id) {
        tab = id;
        prefs.tab(id);
        remotePage.setVisibility("remote".equals(id) ? View.VISIBLE : View.GONE);
        playingPage.setVisibility("playing".equals(id) ? View.VISIBLE : View.GONE);
        appsPage.setVisibility("apps".equals(id) ? View.VISIBLE : View.GONE);
        // 0.23-beta.12: each part on its own; one that fails is logged, and the tab still changes.
        try { if ("apps".equals(id) && appsDirty && tileGrid != null) refreshApps(prefs.tiles()); }
        catch (RuntimeException e) { tv.log("Apps couldn't be drawn: " + e); }
        try { if (!"apps".equals(id) && searching && appsSearch != null) { appsSearch.clearFocus(); setSearching(false); } }
        catch (RuntimeException e) { tv.log("search: " + e); }
        // 0.23-beta.8: on Playing, an input guess is checked against Nuvio's link.
        try { if ("playing".equals(id) && nowOnTv.startsWith("input:") && tv != null && tv.connected()) inputOrNuvio(nowOnTv); }
        catch (RuntimeException e) { tv.log("Playing check: " + e); }
        try { updateNowWatch(); } catch (RuntimeException e) { tv.log("Nuvio link: " + e); }   // 0.23-beta.11
        if (tv != null && tv.connected() && volumeBar != null) h.post(readVolume);   // 0.23-beta.18; 1.0.1: every tab change
        for (LinearLayout cell : tabViews) {
            String[] t = (String[]) cell.getTag();
            boolean on = t[0].equals(id);
            int fg = on ? (ui.dark ? 0xFF111111 : Color.WHITE) : ui.text2;
            ((ImageView) cell.getChildAt(0)).setImageDrawable(Icons.of(t[2], fg, t[2].equals(Icons.PLAY)));
            ((TextView) cell.getChildAt(1)).setTextColor(fg);
            cell.setBackground(on ? ui.round(ui.dark ? 0xFFF5F5F7 : 0xFF1C1C1E, 16) : null);
        }
        styleTabsBar("remote".equals(id));
    }

    /** Swipe left or right on Playing and Apps to move between the screens. */
    private void swipeBetween(View page) {
        GestureDetector g = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null || Math.abs(vx) < Math.abs(vy) * 1.5f || Math.abs(b.getX() - a.getX()) < ui.dp(80)) return false;
                String[] order = {"remote", "playing", "apps"};
                int i = java.util.Arrays.asList(order).indexOf(tab) + (vx < 0 ? 1 : -1);
                if (i >= 0 && i < 3) { showTab(order[i]); return true; }
                return false;
            }
        });
        page.setOnTouchListener((v, e) -> { g.onTouchEvent(e); return true; });
        page.setClickable(true);
    }

    // MARK: - Remote screen

    private LinearLayout remotePage() {
        LinearLayout p = ui.column();
        remoteColumn = p;

        padHolder = new FrameLayout(this);
        android.graphics.drawable.GradientDrawable padBg = new android.graphics.drawable.GradientDrawable();
        padBg.setColor(padColour());
        float pr = ui.dp(28);
        padBg.setCornerRadii(new float[]{0, 0, 0, 0, pr, pr, pr, pr});   // joined to the tabs above it (1.16)
        int pst = ui.dp(1.5f);
        padBg.setStroke(pst, ui.line);
        padHolder.setBackground(new android.graphics.drawable.InsetDrawable(padBg, 0, -pst, 0, 0));   // no top line
        touchpad = new Views.Touchpad(this, ui, this);
        touchpad.speed = prefs.touchSpeed();
        dpad = new Views.DPad(this, ui, this);
        padHolder.addView(touchpad, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams dp = new FrameLayout.LayoutParams(ui.dp(260), ui.dp(260), Gravity.CENTER);
        padHolder.addView(dpad, dp);
        mousePad = new Views.MousePad(this, ui, mouse);
        mousePad.leftHanded = prefs.leftHanded();
        mousePad.speed = prefs.mouseSpeed();
        mousePad.holdNothing = prefs.holdNothing();
        padHolder.addView(mousePad, new FrameLayout.LayoutParams(-1, -1));
        padHolder.addView(mouseCover(), new FrameLayout.LayoutParams(-1, -1));
        padModes = styleSwitch(30);
        padHolder.addView(padModes, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
        FrameLayout.LayoutParams ml = (FrameLayout.LayoutParams) padModes.getLayoutParams();
        ml.gravity = Gravity.TOP | (prefs.leftHanded() ? Gravity.START : Gravity.END);
        ml.setMargins(ui.dp(10), ui.dp(10), ui.dp(10), 0);
        // 0.23-beta.7: at the other top corner, two small icon toggles: Invert scrolling (Mouse and Point modes) and
        // Left-handed (the scroll strip and the style icons move to the left; the whole screen follows).
        padToggles = ui.row();
        padToggles.setBackground(ui.round(ui.dark ? 0xFF2A2A30 : 0xFFE9E9EE, 12));
        padToggles.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        invertToggle = padToggle(Icons.INVERT, "Invert scrolling", () -> {
            prefs.set("invertScroll", !prefs.invertScroll());
            updateInvertButton();
            toast(prefs.invertScroll() ? "Scrolling inverted" : "Scrolling follows your fingers");
        });
        handToggle = padToggle(Icons.HAND, "Left-handed", () -> {
            prefs.set("leftHanded", !prefs.leftHanded());
            toast(prefs.leftHanded() ? "Left-handed" : "Right-handed");
            h.post(this::build);
        });
        padToggles.addView(invertToggle, new LinearLayout.LayoutParams(ui.dp(36), ui.dp(30)));
        padToggles.addView(handToggle, new LinearLayout.LayoutParams(ui.dp(36), ui.dp(30)));
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(-2, -2,
                Gravity.TOP | (prefs.leftHanded() ? Gravity.END : Gravity.START));
        il.setMargins(ui.dp(10), ui.dp(10), ui.dp(10), 0);
        padHolder.addView(padToggles, il);
        updateInvertButton();
        p.addView(padHolder, new LinearLayout.LayoutParams(-1, 0, 1));
        // 0.23-beta.2: the pill sits under the pad, centred, in the gap above the volume bar: nothing on the pad.
        moreButton = morePill();
        LinearLayout pillRow = ui.row();
        pillRow.setGravity(Gravity.CENTER);
        pillRow.addView(moreButton, new LinearLayout.LayoutParams(-2, ui.dp(36)));
        p.addView(pillRow, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(36)), 0, 10, 0, 0));
        morePillRow = pillRow;
        // 0.23-beta.6: while More buttons is open, a mini touchpad stays between the Close pill and the volume bar.
        if (prefs.miniPad()) {
            sheetMini = new MiniPad();
            sheetMini.setVisibility(View.GONE);
            p.addView(sheetMini, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(100)), 0, 10, 0, 0));
        }
        applyPadMode();
        return p;
    }

    /** 0.23: Keyboard | Home | Back under every tab: Back under a right thumb; the left-handed setting flips the row. */
    private View bottomBar() {
        LinearLayout bottom = ui.row();
        LinearLayout back = barButton(Icons.BACK, "Back");
        holdBack(back);
        LinearLayout kb = barButton(Icons.KEYBOARD, "Keyboard");
        kb.setOnClickListener(v -> showKeyboard("", false));
        boolean left = prefs.leftHanded();
        bottom.addView(left ? back : kb, Ui.weight(1, -1));
        bottom.addView(homeButton(), ui.margins(Ui.weight(1.3f, -1), 10, 0, 10, 0));
        bottom.addView(left ? kb : back, Ui.weight(1, -1));
        return bottom;
    }

    /** 0.23-beta.6: a bottom-bar button, 48 tall: the icon beside its word. */
    /**
     * 1.0: Back as on Samsung's remote: a tap is one Back; held for 0.8 s, Back is held on the TV too (pressed, then let
     * go 1.2 s later), which closes the app completely. A short buzz says it took.
     */
    private void holdBack(View b) {
        boolean[] held = {false};
        Runnable hold = () -> {
            if (!tv.connected()) { notSent(); return; }
            held[0] = true;
            Views.strongTick(root, prefs.vibration());
            tv.press("KEY_RETURN");
            h.postDelayed(() -> tv.release("KEY_RETURN"), 1200);
            toastOnce("Closing the app");
        };
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    held[0] = false;
                    v.setPressed(true);
                    h.postDelayed(hold, 800);
                    return true;
                case MotionEvent.ACTION_UP:
                    v.setPressed(false);
                    h.removeCallbacks(hold);
                    if (!held[0]) { tick(); send("KEY_RETURN"); }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    h.removeCallbacks(hold);
                    return true;
            }
            return true;
        });
        b.setContentDescription("Back. Hold to close the app");
        b.setLongClickable(false);
    }

    private LinearLayout barButton(String svg, String label) {
        LinearLayout b = ui.row();
        b.setGravity(Gravity.CENTER);
        b.setBackground(ui.pressable(ui.surface, 16));
        b.addView(ui.icon(svg, ui.text, false, 20));
        TextView t = ui.text(label, 13, ui.text2, true);
        t.setPadding(ui.dp(7), 0, 0, 0);
        b.addView(t);
        b.setClickable(true);
        b.setContentDescription(label);
        return b;
    }

    // MARK: - 0.23: More buttons (a pill on the pad, and the sheet it opens over the pad)

    private View moreButton, moreSheet, morePillRow;

    /** A dark glassy capsule with a soft accent glow: a small accent circle with four dots, then "More buttons". */
    private ImageView moreIcon;
    private TextView moreLabel;

    /**
     * 0.23-beta.2: a compact capsule (36dp) under the pad: a small accent circle with four dots, then "More buttons".
     * While the sheet is open it's the close control: a down chevron and "Close". Tap, or swipe up to open and down
     * to close. No shadow, so nothing is drawn over the pad.
     */
    private View morePill() {
        LinearLayout pill = ui.row();
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(ui.surface);
        g.setCornerRadius(ui.dp(18));
        g.setStroke(ui.dp(1), Ui.alpha(ui.accent, 0x66));
        pill.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ui.dark ? 0x33FFFFFF : 0x22000000), g, null));
        pill.setPadding(ui.dp(5), 0, ui.dp(14), 0);
        FrameLayout dot = new FrameLayout(this);
        dot.setBackground(ui.round(ui.accent, 13));
        moreIcon = new ImageView(this);
        dot.addView(moreIcon, new FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER));
        pill.addView(dot, sq(26));
        moreLabel = ui.text("", 13, ui.text, true);
        moreLabel.setPadding(ui.dp(8), 0, 0, 0);
        pill.addView(moreLabel);
        pill.setClickable(true);
        float[] downY = {0};
        boolean[] done = {false};
        pill.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: downY[0] = e.getRawY(); done[0] = false; v.setPressed(true); return true;
                case MotionEvent.ACTION_MOVE: {
                    float d = e.getRawY() - downY[0];
                    if (!done[0] && moreSheet == null && d < -ui.dp(20)) { done[0] = true; v.setPressed(false); showMoreSheet(); }
                    else if (!done[0] && moreSheet != null && d > ui.dp(20)) { done[0] = true; v.setPressed(false); closeMoreSheet(); }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    v.setPressed(false);
                    if (!done[0]) { if (moreSheet == null) showMoreSheet(); else { tick(); closeMoreSheet(); } }
                    return true;
                default: v.setPressed(false); return true;
            }
        });
        updateMorePill(pill, false);
        return pill;
    }

    private void updateMorePill(View pill, boolean open) {
        if (moreIcon == null) return;
        moreIcon.setImageDrawable(Icons.of(open ? Icons.DOWN : Icons.DOTS, Color.WHITE, !open));
        moreLabel.setText(open ? "Close" : "More buttons");
        pill.setContentDescription(open ? "Close More buttons" : "More buttons: Source, Guide, numbers, colours");
    }

    // MARK: - 0.23-beta.9: More buttons, redesigned (version 2)

    private LinearLayout remoteColumn, sheetBody;
    private View sheetFiller;
    private int sheetKeyH = 26;

    /** The sheet's colours: the dark ones from the design; lighter equivalents in the light theme. */
    private int sheetKeyColour() { return ui.dark ? 0xFF2A2C34 : 0xFFEDEDF1; }

    /**
     * One raised card in place of the pad: a segmented control (Numbers | Media | TV, the last one kept) over a body
     * whose height is always the Numbers tab's, so the Close pill under it and the touchpad under that never move.
     * Close (or Back) puts the pad back.
     */
    private void showMoreSheet() {
        if (moreSheet != null || remoteColumn == null) return;
        tick();
        sheetKeyH = 26;
        LinearLayout card = ui.column();
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                ui.dark ? new int[]{0xFF22242C, 0xFF1C1D23} : new int[]{0xFFFFFFFF, 0xFFF4F4F7});
        bg.setCornerRadius(ui.dp(20));
        bg.setStroke(ui.dp(1), ui.dark ? 0xFF2E3038 : ui.line);
        card.setBackground(bg);
        card.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
        card.setClickable(true);

        // Numbers | Media | TV
        LinearLayout seg = ui.row();
        seg.setBackground(ui.round(ui.dark ? 0xFF1A1B20 : 0xFFE4E4EA, 12));
        seg.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        String[] tabs = {"Numbers", "Media", "TV"};
        TextView[] cells = new TextView[3];
        for (int i = 0; i < 3; i++) {
            TextView t = ui.text(tabs[i], 13, ui.text2, true);
            t.setGravity(Gravity.CENTER);
            final int at = i;
            t.setOnClickListener(v -> { tick(); prefs.moreTab(at); fillSheetTab(at, cells); });
            cells[i] = t;
            seg.addView(t, new LinearLayout.LayoutParams(0, -1, 1));
        }
        card.addView(seg, new LinearLayout.LayoutParams(-1, ui.dp(36)));
        sheetBody = ui.column();
        sheetBody.setGravity(Gravity.CENTER);
        card.addView(sheetBody, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(numbersHeight())), 0, 8, 0, 0));
        fillSheetTab(prefs.moreTab(), cells);

        moreSheet = card;
        remoteColumn.addView(card, 0, new LinearLayout.LayoutParams(-1, -2));
        padHolder.setVisibility(View.GONE);
        updateMorePill(moreButton, true);
        // The touchpad under the Close pill takes all the room left (at least 140).
        View under = sheetMini;
        if (under == null) { sheetFiller = new View(this); under = sheetFiller; }
        // 0.23-beta.20: the touchpad goes between the sheet and the Close pill, so Close stays where More buttons was:
        // at the bottom, above the volume.
        if (under.getParent() instanceof ViewGroup) ((ViewGroup) under.getParent()).removeView(under);
        int at = morePillRow != null && morePillRow.getParent() == remoteColumn ? remoteColumn.indexOfChild(morePillRow) : remoteColumn.getChildCount();
        LinearLayout.LayoutParams ul = ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 10, 0, 0);
        remoteColumn.addView(under, at, ul);
        under.setMinimumHeight(ui.dp(140));
        under.setVisibility(View.VISIBLE);
        if (sheetMini != null) sheetMini.apply();
        card.setAlpha(0f);
        card.animate().alpha(1f).setDuration(160).start();
        // A small screen: the number keys shrink (not under 24) before the touchpad goes under 140.
        card.post(() -> {
            if (sheetMini == null || moreSheet != card) return;
            int short_ = ui.dp(140) - sheetMini.getHeight();
            if (short_ <= 0) return;
            int deficitDp = (short_ + ui.dp(1) - 1) / Math.max(1, ui.dp(1));
            int keyH = Math.max(24, sheetKeyH - (deficitDp + 3) / 4);
            if (keyH == sheetKeyH) return;
            sheetKeyH = keyH;
            sheetBody.getLayoutParams().height = ui.dp(numbersHeight());
            sheetBody.requestLayout();
            fillSheetTab(prefs.moreTab(), cells);
        });
    }

    /** The Numbers tab's height: 4 rows of number keys and 3 gaps of 6. */
    private int numbersHeight() { return 4 * sheetKeyH + 3 * 6; }

    private void fillSheetTab(int tab, TextView[] cells) {
        for (int i = 0; i < cells.length; i++) {
            boolean on = i == tab;
            cells[i].setBackground(on ? ui.round(ui.dark ? 0xFF33364A : ui.accentSoft, 10) : null);
            cells[i].setTextColor(on ? (ui.dark ? Color.WHITE : ui.text) : ui.text2);
        }
        sheetBody.removeAllViews();
        if (tab == 1) mediaTab(sheetBody); else if (tab == 2) tvTab(sheetBody); else numbersTab(sheetBody);
    }

    /** CH rocker | 1-9, Pre-CH, 0, Teletext | List, Mute, Exit. */
    private void numbersTab(LinearLayout body) {
        LinearLayout row = ui.row();
        row.setGravity(Gravity.TOP);
        LinearLayout ch = ui.column();
        ch.setBackground(ui.round(sheetKeyColour(), 12));
        ch.addView(sheetIcon(Icons.UP, "KEY_CHUP", "Channel up"), new LinearLayout.LayoutParams(-1, 0, 1));
        TextView chl = ui.text("CH", 11, ui.text2, true);
        chl.setGravity(Gravity.CENTER);
        ch.addView(chl, new LinearLayout.LayoutParams(-1, -2));
        ch.addView(sheetIcon(Icons.DOWN, "KEY_CHDOWN", "Channel down"), new LinearLayout.LayoutParams(-1, 0, 1));
        row.addView(ch, new LinearLayout.LayoutParams(ui.dp(40), ui.dp(numbersHeight())));
        LinearLayout nums = ui.column();
        String[][] n = {{"1", "KEY_1"}, {"2", "KEY_2"}, {"3", "KEY_3"}, {"4", "KEY_4"}, {"5", "KEY_5"}, {"6", "KEY_6"},
                {"7", "KEY_7"}, {"8", "KEY_8"}, {"9", "KEY_9"}, {"Pre-CH", "KEY_PRECH"}, {"0", "KEY_0"}, {"Teletext", "KEY_TTX_MIX"}};
        String[] icons = {null, null, null, null, null, null, null, null, null, Icons.PRECH, null, Icons.TELETEXT};
        for (int r = 0; r < 4; r++) {
            LinearLayout rr = ui.row();
            for (int c = 0; c < 3; c++) {
                int i = r * 3 + c;
                View k = icons[i] != null ? flatKey(null, icons[i], n[i][0], n[i][1]) : flatKey(n[i][0], null, n[i][0], n[i][1]);
                rr.addView(k, ui.margins(new LinearLayout.LayoutParams(0, -1, 1), c == 0 ? 0 : 6, 0, 0, 0));
            }
            nums.addView(rr, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(sheetKeyH)), 0, r == 0 ? 0 : 6, 0, 0));
        }
        row.addView(nums, ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 8, 0, 8, 0));
        LinearLayout side = ui.column();
        String[][] sd = {{"List", Icons.LIST, "KEY_CH_LIST"}, {"Mute", Icons.MUTE, "KEY_MUTE"}, {"Exit", Icons.EXIT, "KEY_EXIT"}};
        for (int i = 0; i < 3; i++) side.addView(flatKey(null, sd[i][1], sd[i][0], sd[i][2]), ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, i == 0 ? 0 : 6, 0, 0));
        row.addView(side, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(numbersHeight())));
        body.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    /** The colour keys (dark keys with a coloured bar), then Subtitles, Rewind, Stop, Play, Pause, Fast-forward. */
    private void mediaTab(LinearLayout body) {
        LinearLayout colours = ui.row();
        int[] col = {0xFFE5484D, 0xFF30A46C, 0xFFF5C451, 0xFF2F9BDB};
        String[] ck = {"KEY_RED", "KEY_GREEN", "KEY_YELLOW", "KEY_CYAN"}, cn = {"Red", "Green", "Yellow", "Blue"};
        for (int i = 0; i < 4; i++) {
            FrameLayout k = new FrameLayout(this);
            k.setBackground(ui.pressable(sheetKeyColour(), 10));
            View bar = new View(this);
            bar.setBackground(ui.round(col[i], 2));
            k.addView(bar, new FrameLayout.LayoutParams(ui.dp(26), ui.dp(4), Gravity.CENTER));
            k.setClickable(true);
            k.setContentDescription(cn[i]);
            String key = ck[i];
            k.setOnClickListener(v -> { send(key); tick(); });
            colours.addView(k, ui.margins(new LinearLayout.LayoutParams(0, -1, 1), i == 0 ? 0 : 6, 0, 0, 0));
        }
        body.addView(colours, new LinearLayout.LayoutParams(-1, ui.dp(42)));
        LinearLayout play = ui.row();
        String[][] pb = {{"Subtitles", Icons.SUBTITLES, "SUBTITLES"}, {"Rewind", Icons.REWIND, "KEY_REWIND"}, {"Stop", Icons.STOP, "KEY_STOP"},
                {"Play", Icons.PLAY, "KEY_PLAY"}, {"Pause", Icons.PAUSE, "KEY_PAUSE"}, {"Fast-forward", Icons.FORWARD, "KEY_FF"}};
        for (int i = 0; i < pb.length; i++) {
            LinearLayout k = ui.row();
            k.setGravity(Gravity.CENTER);
            k.setBackground(ui.pressable(sheetKeyColour(), 10));
            boolean solid = pb[i][1].equals(Icons.PLAY) || pb[i][1].equals(Icons.PAUSE) || pb[i][1].equals(Icons.STOP);
            k.addView(ui.icon(pb[i][1], ui.text, solid, 16));
            if (i == 0) {
                TextView l = ui.text("Subs", 11, ui.text2, true);
                l.setPadding(ui.dp(4), 0, 0, 0);
                k.addView(l);
            }
            k.setClickable(true);
            k.setContentDescription(pb[i][0]);
            String key = pb[i][2];
            k.setOnClickListener(v -> { if ("SUBTITLES".equals(key)) trackButton(true); else { send(key); tick(); } });
            play.addView(k, ui.margins(new LinearLayout.LayoutParams(0, -1, i == 0 ? 1.5f : 1), i == 0 ? 0 : 6, 0, 0, 0));
        }
        body.addView(play, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(42)), 0, 10, 0, 0));
    }

    /** Source, Guide, Info and Menu in a 2×2 grid filling the height. */
    private void tvTab(LinearLayout body) {
        String[][] t = {{"Source", Icons.SOURCE, "KEY_SOURCE"}, {"Guide", Icons.GUIDE, "KEY_GUIDE"}, {"Info", Icons.INFO, "KEY_INFO"}, {"Menu", Icons.MENU, "KEY_MENU"}};
        for (int r = 0; r < 2; r++) {
            LinearLayout rr = ui.row();
            for (int c = 0; c < 2; c++) {
                String[] k = t[r * 2 + c];
                LinearLayout b = ui.row();
                b.setGravity(Gravity.CENTER);
                b.setBackground(ui.pressable(sheetKeyColour(), 12));
                b.addView(ui.icon(k[1], ui.text, false, 20));
                TextView l = ui.text(k[0], 14, ui.text, true);
                l.setPadding(ui.dp(8), 0, 0, 0);
                b.addView(l);
                b.setClickable(true);
                b.setContentDescription(k[0]);
                String key = k[2];
                b.setOnClickListener(v -> { send(key); tick(); });
                rr.addView(b, ui.margins(new LinearLayout.LayoutParams(0, -1, 1), c == 0 ? 0 : 8, 0, 0, 0));
            }
            body.addView(rr, ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, r == 0 ? 0 : 8, 0, 0));
        }
    }

    private void closeMoreSheet() {
        View s = moreSheet;
        if (s == null) return;
        moreSheet = null;
        if (s.getParent() != null) ((ViewGroup) s.getParent()).removeView(s);
        if (padHolder != null) padHolder.setVisibility(View.VISIBLE);
        if (sheetFiller != null && sheetFiller.getParent() != null) ((ViewGroup) sheetFiller.getParent()).removeView(sheetFiller);
        sheetFiller = null;
        if (moreButton != null) updateMorePill(moreButton, false);
        if (sheetMini != null) sheetMini.setVisibility(View.GONE);
    }

    /** One key style for the whole sheet: a word, or an icon. Mute keeps its own toggle. */
    private View flatKey(String label, String svg, String desc, String key) {
        FrameLayout b = new FrameLayout(this);
        b.setBackground(ui.pressable(sheetKeyColour(), 10));
        if (svg != null) b.addView(ui.icon(svg, ui.text, false, 17), new FrameLayout.LayoutParams(ui.dp(17), ui.dp(17), Gravity.CENTER));
        else {
            TextView t = ui.text(label, 15, ui.text, true);
            t.setGravity(Gravity.CENTER);
            b.addView(t, new FrameLayout.LayoutParams(-1, -1));
        }
        b.setClickable(true);
        b.setContentDescription(desc);
        b.setOnClickListener(v -> { if ("KEY_MUTE".equals(key)) toggleMute(); else { send(key); tick(); } });
        return b;
    }

    private View sheetIcon(String svg, String key, String label) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(ui.pressable(sheetKeyColour(), 12));
        f.addView(ui.icon(svg, ui.text, false, 18), new FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER));
        f.setClickable(true);
        f.setContentDescription(label);
        f.setOnClickListener(v -> { send(key); tick(); });
        return f;
    }

    // MARK: - 0.23: a press that can't reach the TV: a short buzz and "Not sent"

    private long notSentAt;

    /** Sends a key, or says it wasn't sent. */
    private void send(String key) {
        if (tv.connected()) { tv.key(key); return; }
        withTv(key, () -> tv.key(key));
    }

    /**
     * 1.0.1: a press that finds the remote not connected no longer refuses straight away (an old "standby" or a dropped
     * channel said "not connected" while the TV was plainly on). The TV's server is asked once (1 s): on, it reconnects
     * and the press goes ahead (keys wait for the channel, up to 3 s); only no answer or "standby" refuses, and the log
     * says what the remote's idea of the TV came from.
     */
    private void withTv(String what, Runnable action) {
        if (tv.connected()) { action.run(); return; }
        tv.ensureOn(what, why -> {
            if (why != null) { refuse(why); return; }
            tv.whenConnected(3000, action);
        });
    }

    /** As withTv, for what doesn't go over the remote channel (inputs, apps, the volume): runs as soon as the TV says on. */
    private void withTvNow(String what, Runnable action) {
        if (tv.connected()) { action.run(); return; }
        tv.ensureOn(what, why -> { if (why != null) refuse(why); else action.run(); });
    }

    private void refuse(String why) {
        Views.strongTick(root, prefs.vibration());
        long now = SystemClockNow();
        if (now - notSentAt > 2000) { notSentAt = now; toast("Not sent: " + why); }
        updateVolumeLabel();
    }

    /** Still used where a press can't wait: says so, and checks the TV (reconnecting if it's on) for the next press. */
    private void notSent() {
        Views.strongTick(root, prefs.vibration());
        long now = SystemClockNow();
        if (now - notSentAt > 2000) { notSentAt = now; toast("Not sent: not connected to the TV"); }
        tv.ensureOn("press", why -> {});
    }

    private View homeButton() {
        Views.HoldFrame home = new Views.HoldFrame(this, ui, 20, new int[]{prefs.homeHoldMs()}, new Views.Hold() {
            public void tap() { goHome(); }
            public void stage(int n) { tick(); tv.key("KEY_HOME"); toast("Samsung's home"); }
            public void released(int stage) {}
        });
        home.setBackground(ui.pressable(ui.accent, 16));
        LinearLayout inner = ui.row();
        inner.setGravity(Gravity.CENTER);
        inner.addView(ui.icon(Icons.HOME, Color.WHITE, false, 20));
        TextView t = ui.text("Home", 13, Color.WHITE, true);
        t.setPadding(ui.dp(7), 0, 0, 0);
        inner.addView(t, new LinearLayout.LayoutParams(-2, -2));
        home.addView(inner, new FrameLayout.LayoutParams(-1, -1));
        home.setContentDescription("Home: Free My TV. Hold for Samsung's home");
        return home;
    }


    /** The four pad styles as a small segmented switch (the pad's, and each mini touchpad's); a pick applies everywhere. */
    private LinearLayout styleSwitch(int heightDp) {
        LinearLayout sw = ui.row();
        sw.setBackground(ui.round(ui.dark ? 0xFF2A2A30 : 0xFFE9E9EE, 12));
        sw.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        String[][] modes = {{"touchpad", Icons.TOUCHPAD, "Touchpad"}, {"arrows", Icons.DPAD, "Arrows"}, {"mouse", Icons.MOUSE, "Mouse"}, {"point", Icons.PHONE, "Point: move the phone"}};
        for (String[] m : modes) {
            FrameLayout b = new FrameLayout(this);
            ImageView i = ui.icon(m[1], ui.text2, false, 16);
            b.addView(i, new FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER));
            b.setTag(m[0]);
            b.setContentDescription(m[2]);
            b.setOnClickListener(v -> {
                if ("point".equals(m[0]) && (sensors == null || sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE) == null)) {
                    toast("This phone has no gyroscope, so it can't point");
                    return;
                }
                prefs.padMode(m[0]);
                manualFor = autoApp;   // a pick by hand holds until the TV changes app
                applyPadMode();
                tick();
                if (Prefs.pointer(m[0]) && !btPermitted()) askBluetooth();
            });
            sw.addView(b, new LinearLayout.LayoutParams(ui.dp(36), ui.dp(heightDp)));
        }
        return sw;
    }

    /**
     * 0.23-beta.7: the mini pad's switch: Touchpad and Pointer (the Bluetooth mouse). Pointer again turns the gyro
     * on or off (Point or Mouse, the same setting as the big pad's), with a small green dot while it's on.
     */
    private LinearLayout miniSwitch() {
        LinearLayout sw = ui.row();
        sw.setBackground(ui.round(ui.dark ? 0xFF2A2A30 : 0xFFE9E9EE, 12));
        sw.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        String[][] modes = {{"touchpad", Icons.TOUCHPAD, "Touchpad"}, {"arrows", Icons.DPAD, "Arrows"}, {"pointer", Icons.MOUSE, "Pointer: the Bluetooth mouse; tap again for the gyro"}};
        for (String[] m : modes) {
            FrameLayout b = new FrameLayout(this);
            b.addView(ui.icon(m[1], ui.text2, false, 16), new FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER));
            if ("pointer".equals(m[0])) {
                View dot = new View(this);
                dot.setBackground(ui.round(0xFF22C55E, 4));
                FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(ui.dp(7), ui.dp(7), Gravity.TOP | Gravity.END);
                dl.setMargins(0, ui.dp(5), ui.dp(5), 0);
                b.addView(dot, dl);
            }
            b.setTag(m[0]);
            b.setContentDescription(m[2]);
            b.setOnClickListener(v -> {
                String now = prefs.padMode();
                if ("touchpad".equals(m[0]) || "arrows".equals(m[0])) {
                    prefs.padMode(m[0]);
                } else if (Prefs.pointer(now)) {   // Pointer again: the gyro on or off
                    boolean gyroOn = !"point".equals(now);
                    if (gyroOn && (sensors == null || sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE) == null)) {
                        toast("This phone has no gyroscope, so it can't point");
                        return;
                    }
                    prefs.padMode(gyroOn ? "point" : "mouse");
                    padNote(v, gyroOn ? "Gyro on" : "Gyro off");
                } else {
                    prefs.padMode(prefs.pointerKind());
                    if (!btPermitted()) askBluetooth();
                }
                manualFor = autoApp;
                applyPadMode();
                tick();
            });
            sw.addView(b, new LinearLayout.LayoutParams(ui.dp(40), ui.dp(34)));
        }
        return sw;
    }

    /** 0.23-beta.10: a short note in a small pill near the top of the pad that holds the view; a toast elsewhere. */
    private void padNote(View inPad, String text) {
        for (android.view.ViewParent p = inPad.getParent(); p != null; p = p.getParent()) {
            if (p instanceof MiniPad) { ((MiniPad) p).note(text); return; }
        }
        toast(text);
    }

    private void paintMiniSwitch(LinearLayout sw, String mode) {
        for (int i = 0; i < sw.getChildCount(); i++) {
            FrameLayout b = (FrameLayout) sw.getChildAt(i);
            boolean on = "pointer".equals(b.getTag()) ? Prefs.pointer(mode) : mode.equals(b.getTag());
            b.setBackground(on ? ui.round(ui.dark ? 0xFF45454D : 0xFFFFFFFF, 9) : null);
            ((Icons.IconDrawable) ((ImageView) b.getChildAt(0)).getDrawable()).setColor(on ? ui.text : ui.text3);
            if (b.getChildCount() > 1) {   // Pointer: the mouse, or the phone while the gyro is on (and the green dot)
                boolean gyro = "point".equals(mode);
                ((ImageView) b.getChildAt(0)).setImageDrawable(Icons.of(gyro ? Icons.PHONE : Icons.MOUSE, on ? ui.text : ui.text3, false));
                b.getChildAt(1).setVisibility(gyro ? View.VISIBLE : View.GONE);
            }
        }
    }

    private static void paintStyleSwitch(LinearLayout sw, String mode, Ui ui) {
        for (int i = 0; i < sw.getChildCount(); i++) {
            View b = sw.getChildAt(i);
            boolean on = mode.equals(b.getTag());
            b.setBackground(on ? ui.round(ui.dark ? 0xFF45454D : 0xFFFFFFFF, 9) : null);
            ((Icons.IconDrawable) ((ImageView) ((FrameLayout) b).getChildAt(0)).getDrawable()).setColor(on ? ui.text : ui.text3);
        }
    }

    // MARK: - 0.23-beta.6: the mini touchpad (Playing, Apps, under the open More buttons)

    private final List<MiniPad> miniPads = new ArrayList<>();
    private MiniPad sheetMini;

    /**
     * One finger: the same touch engine as the Remote pad, in the current style (Touchpad and Arrows: swipes as
     * arrows, tap OK; Mouse and Point: the Bluetooth mouse, until it's connected the touchpad). Its corner switch
     * changes the style everywhere.
     */
    private final class MiniPad extends FrameLayout {
        final Views.Touchpad tp;
        final Views.DPad dp;
        final Views.MousePad mp;
        final LinearLayout modes;

        MiniPad() {
            super(MainActivity.this);
            setBackground(ui.outlined(ui.pad, 20, ui.line));
            setMinimumHeight(ui.dp(90));
            tp = new Views.Touchpad(MainActivity.this, ui, MainActivity.this);
            tp.speed = prefs.touchSpeed();
            tp.hint = "";
            mp = new Views.MousePad(MainActivity.this, ui, mouse);
            mp.speed = prefs.mouseSpeed();
            mp.leftHanded = prefs.leftHanded();
            mp.holdNothing = prefs.holdNothing();
            mp.compact = true;
            mp.hint = "";
            dp = new Views.DPad(MainActivity.this, ui, MainActivity.this);   // 0.23-beta.11: Arrows here too
            addView(tp, new FrameLayout.LayoutParams(-1, -1));
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-1, -1);
            dl.setMargins(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
            addView(dp, dl);
            addView(mp, new FrameLayout.LayoutParams(-1, -1));
            modes = miniSwitch();
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            lp.setMargins(0, ui.dp(6), ui.dp(6), 0);
            addView(modes, lp);
            miniPads.add(this);
            apply();
        }

        private TextView noteView;
        private final Runnable hideNote = () -> { if (noteView != null) noteView.animate().alpha(0f).setDuration(200).start(); };

        void note(String text) {
            if (noteView == null) {
                noteView = ui.text("", 12, Color.WHITE, true);
                noteView.setGravity(Gravity.CENTER);
                noteView.setPadding(ui.dp(12), ui.dp(5), ui.dp(12), ui.dp(5));
                noteView.setBackground(ui.round(0xE0202026, 12));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                lp.topMargin = ui.dp(10);
                addView(noteView, lp);
            }
            noteView.setText(text);
            noteView.animate().cancel();
            noteView.setAlpha(1f);
            h.removeCallbacks(hideNote);
            h.postDelayed(hideNote, 1200);
        }

        void apply() {
            String m = padNow();
            // 0.23-beta.10: Mouse and Pointer always use the mouse pad here, with both scroll strips (beta.6 to 9 fell
            // back to the touchpad, which has none, whenever the Bluetooth mouse wasn't connected at that moment).
            boolean mouseNow = Prefs.pointer(m), arrows = "arrows".equals(m);
            tp.setVisibility(mouseNow || arrows ? View.GONE : View.VISIBLE);
            dp.setVisibility(arrows ? View.VISIBLE : View.GONE);
            mp.setVisibility(mouseNow ? View.VISIBLE : View.GONE);
            mp.point = "point".equals(m);
            // 2. Left-handed: the side strip and the style icons on the left, as on the big pad.
            mp.leftHanded = prefs.leftHanded();
            FrameLayout.LayoutParams ml = (FrameLayout.LayoutParams) modes.getLayoutParams();
            if (ml != null) {
                ml.gravity = Gravity.TOP | (mp.leftHanded ? Gravity.START : Gravity.END);
                ml.setMargins(ui.dp(6), ui.dp(6), ui.dp(6), 0);
                modes.setLayoutParams(ml);
            }
            mp.holdNothing = prefs.holdNothing();
            tp.hint = HINT_TOUCHPAD;
            mp.hint = !hid.connected() ? "Bluetooth mouse not connected\nPair it from the Remote tab" : mp.point ? HINT_POINT : HINT_MOUSE;
            tp.invalidate();
            mp.invalidate();
            paintMiniSwitch(modes, m);
        }
    }

    static final String HINT_TOUCHPAD = "Slide to move · Tap for OK";
    static final String HINT_MOUSE = "Slide to move · Tap to click\nTwo fingers to scroll";
    static final String HINT_POINT = "Hold your thumb down and aim\nLift, then tap to click";

    private LinearLayout padToggles;
    private FrameLayout invertToggle, handToggle;

    private FrameLayout padToggle(String svg, String label, Runnable run) {
        FrameLayout b = new FrameLayout(this);
        b.addView(ui.icon(svg, ui.text2, false, 16), new FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER));
        b.setContentDescription(label);
        b.setClickable(true);
        b.setOnClickListener(v -> { tick(); run.run(); });
        return b;
    }

    /** The toggles' "on" look: the accent behind a white icon. */
    private void updateInvertButton() {
        if (invertToggle == null) return;
        paintToggle(invertToggle, prefs.invertScroll());
        paintToggle(handToggle, prefs.leftHanded());
    }

    private void paintToggle(FrameLayout b, boolean on) {
        b.setBackground(on ? ui.round(ui.accent, 9) : null);
        ((Icons.IconDrawable) ((ImageView) b.getChildAt(0)).getDrawable()).setColor(on ? Color.WHITE : ui.text3);
    }

    private void applyPadMode() {
        String m = padNow();
        if (noPointer && Prefs.pointer(prefs.padMode())) noteOnPads("YouTube doesn't support the pointer – using arrows");
        boolean isMouse = Prefs.pointer(m);
        if (invertToggle != null) invertToggle.setVisibility(isMouse ? View.VISIBLE : View.GONE);
        touchpad.setVisibility("touchpad".equals(m) ? View.VISIBLE : View.GONE);
        dpad.setVisibility("arrows".equals(m) ? View.VISIBLE : View.GONE);
        mousePad.setVisibility(isMouse ? View.VISIBLE : View.GONE);
        mousePad.point = "point".equals(m);
        updateShakeWatch();
        touchpad.pointer = false;
        // 0.23-beta.8: short hints, at most two lines, fitted inside the pad.
        touchpad.hint = HINT_TOUCHPAD;
        mousePad.hint = mousePad.point ? HINT_POINT : HINT_MOUSE;
        touchpad.invalidate();
        mousePad.invalidate();
        if (volumeRowView != null) {
            // The pad reaches further down in Mouse mode.
            ViewGroup.LayoutParams lp = volumeRowView.getLayoutParams();
            if (lp != null) { lp.height = ui.dp(46); volumeRowView.setLayoutParams(lp); }
        }
        updateMouseCover();
        updateWarmGyro();   // 0.23-beta.9
        paintStyleSwitch(padModes, m, ui);
        for (MiniPad mini : miniPads) mini.apply();
    }

    private View volumeRow() {
        LinearLayout r = ui.row();
        r.setBackground(ui.round(ui.surface, 20));
        r.setPadding(ui.dp(6), 0, ui.dp(6), 0);
        // 0.23-beta.2: mute is its own round button, set apart from − by a gap and a thin line. Its icon shows the
        // state: the speaker with waves while there's sound, with a cross (red) while muted.
        muteButton = new FrameLayout(this);
        muteIcon = new ImageView(this);
        muteButton.addView(muteIcon, new FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER));
        muteButton.setClickable(true);
        muteButton.setOnClickListener(v -> toggleMute());
        r.addView(muteButton, ui.margins(sq(40), 0, 0, 0, 0));
        updateMuteIcon();
        View divider = new View(this);
        divider.setBackgroundColor(ui.line);
        r.addView(divider, ui.margins(new LinearLayout.LayoutParams(ui.dp(1), ui.dp(24)), 8, 0, 4, 0));
        FrameLayout down = circleFlat(Icons.MINUS);
        down.setContentDescription("Volume down");
        down.setOnClickListener(v -> { tick(); withTvNow("volume down", () -> stepVolume(-1)); });
        r.addView(down, sq(40));
        FrameLayout mid = new FrameLayout(this);
        volumeBar = new Views.VolumeBar(this, ui, level -> {
            if (tv.state() == Tv.State.OFF) { notSent(); return; }
            if (tv.soundbar) return;   // 1.0.1: the bar is off with a soundbar (keys only)
            tv.setVolume(level);
            tv.knownVolume = level;
            volumeChangedAt = SystemClockNow();
            volumeLabel.setVisibility(View.GONE);
            volumeNumber.setText(String.valueOf(level));
            rereadVolumeSoon();   // the TV may unmute itself on a change: asked again
        });
        mid.addView(volumeBar, new FrameLayout.LayoutParams(-1, -1));
        volumeLabel = ui.text("VOLUME", 12, ui.text3, true);
        mid.addView(volumeLabel, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        r.addView(mid, new LinearLayout.LayoutParams(0, -1, 1));
        volumeNumber = ui.text("", 14, ui.text, true);
        volumeNumber.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        r.addView(volumeNumber, new LinearLayout.LayoutParams(ui.dp(34), -1));
        FrameLayout up = circleFlat(Icons.PLUS);
        up.setContentDescription("Volume up");
        up.setOnClickListener(v -> { tick(); withTvNow("volume up", () -> stepVolume(1)); });
        r.addView(up, sq(40));
        return r;
    }

    private FrameLayout circleFlat(String svg) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(ui.pressable(ui.surface, 24));
        f.addView(ui.icon(svg, ui.text, false, 22), new FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER));
        f.setClickable(true);
        return f;
    }

    /**
     * The −/+ buttons and the phone's volume buttons: a few steps a press (Settings). 1.0.1: an exact level only while
     * the TV's level is fresh (read, set or heard within 3 s, or kept current by the TV's volume events) and the sound
     * isn't on a soundbar; otherwise the TV's own volume keys, so an old number can't make the sound jump.
     */
    private void stepVolume(int dir) {
        int step = prefs.volumeStep();
        if (tv.volumeFresh(3000)) {
            int to = Math.max(0, Math.min(100, tv.knownVolume + dir * step));
            tv.setVolume(to);
            tv.knownVolume = to;
            showVolume(to);
            volumeChangedAt = SystemClockNow();
        } else {
            for (int i = 0; i < step; i++) tv.key(dir > 0 ? "KEY_VOLUP" : "KEY_VOLDOWN");
        }
        rereadVolumeSoon();
    }

    /** 1.0.1: the last change made here (the bar, −/+): reads and events within 0.3 s of it don't pull the bar back. */
    private long volumeChangedAt;
    private long volumeReadAt;

    /** 1.0.1: the level is read again 0.3 s after any change (bar, −/+, the phone's buttons, two-finger swipes). */
    private void rereadVolumeSoon() {
        h.removeCallbacks(readVolume);
        h.postDelayed(readVolume, 300);
    }

    private void showVolume(int v) {
        if (volumeBar == null) return;
        volumeBar.level = v;
        volumeBar.invalidate();
        volumeNumber.setText(v < 0 ? "" : String.valueOf(v));
        volumeLabel.setVisibility(v < 0 ? View.VISIBLE : View.GONE);
        updateVolumeDim();
    }

    /**
     * 0.23-beta.18, 1.0.1: the TV's volume (UPnP GetVolume, port 9197). Read on every tab change and return to the app,
     * 0.3 s after a change, and every 5 s while the app is on screen as a back-up to the TV's volume events.
     */
    private final Runnable readVolume = () -> {
        if (volumeBar == null || tv.state() == Tv.State.OFF) return;
        volumeReadAt = SystemClockNow();
        tv.volume(v -> {
            if (v < 0 && tv.knownVolume < 0) { volumeLabel.setVisibility(View.VISIBLE); updateVolumeLabel(); }
        });
        // 0.23-beta.2: and whether the sound is off (UPnP GetMute); when the TV doesn't say, the phone's own count stays.
        tv.mute(m -> { if (m != null) updateMuteIcon(); });
    };

    /** 1.0.1: every second while the app is on screen: the number dims when stale; every 5 s the level is read. */
    private final Runnable volumeTick = new Runnable() {
        @Override public void run() {
            if (!isResumed) return;
            updateVolumeDim();
            if (SystemClockNow() - volumeReadAt >= 5000 && tv.state() != Tv.State.OFF) readVolume.run();
            h.postDelayed(this, 1000);
        }
    };

    /**
     * 1.0.1: the number and the bar's fill dim when the level can't be trusted: no volume events and nothing read for
     * over 6 s (one 5 s read missed). The buttons follow the stricter 3 s rule (keys when older).
     */
    private void updateVolumeDim() {
        if (volumeBar == null) return;
        boolean stale = volumeBar.level >= 0 && !tv.volumeFresh(6000);
        if (volumeBar.stale != stale) { volumeBar.stale = stale; volumeBar.invalidate(); }
        volumeNumber.setAlpha(stale ? 0.4f : 1f);
    }

    @Override public void onVolume(int level, Boolean mute) {
        if (mute != null) updateMuteIcon();
        if (volumeBar == null) return;
        updateVolumeLabel();
        if (tv.soundbar) return;
        if (level >= 0 && SystemClockNow() - volumeChangedAt > 300) showVolume(level);
        else updateVolumeDim();
    }

    private FrameLayout muteButton;
    private ImageView muteIcon;

    /** Mute, or unmute: the TV's Mute key, and the icon flips at once (the TV's answer corrects it a moment later). */
    private void toggleMute() {
        if (!tv.connected()) { notSent(); return; }
        tv.key("KEY_MUTE");
        tick();
        Tv.muted = !Tv.muted;
        updateMuteIcon();
        rereadVolumeSoon();
    }

    private void updateMuteIcon() {
        if (muteButton == null) return;
        boolean m = Tv.muted;
        muteIcon.setImageDrawable(Icons.of(m ? Icons.MUTE : Icons.VOL_UP, m ? ui.danger : ui.text, false));
        // 0.23-beta.6: a 32 circle inside the 40 touch area.
        muteButton.setBackground(new android.graphics.drawable.InsetDrawable(ui.pressable(m ? Ui.mix(ui.danger, ui.surface, 0.18f) : ui.surface2, 16), ui.dp(4)));
        muteButton.setContentDescription(m ? "Muted: tap to unmute" : "Mute");
    }

    // MARK: - Playing screen

    /**
     * 0.23-beta.11, Playing (layout 2): a card with what's playing (Nuvio says: poster, title, episode, a seek bar
     * with Sync with TV; other apps: their icon and name, and the skip slider in the bar's place), one row of Subtitles,
     * skip back, the big Pause, skip forward and Audio (Subtitles and Audio only with Nuvio in front), and the touchpad
     * in all the room left.
     */
    private LinearLayout playingPage() {
        LinearLayout p = ui.column();
        p.setGravity(Gravity.CENTER_HORIZONTAL);
        ytPrompt = new FrameLayout(this);   // 0.23-beta.18: the YouTube link's explainer, then its code card
        ytPrompt.setVisibility(View.GONE);
        p.addView(ytPrompt, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 0, 0, 12));

        // 0.23-beta.20: one card for Nuvio, YouTube and every other app. Top: the picture, and beside it with all the
        // room the title and its line (two lines each). Then the bar across the card's whole inner width with the times
        // under its two ends (or, Sync off, the skip slider), and a footer under a thin line: the source on the left,
        // Sync with TV on the right. Holding the card shows the whole title.
        LinearLayout card = ui.column();
        card.setBackground(ui.outlined(ui.pad, 20, ui.line));
        card.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(4));
        LinearLayout top = ui.row();
        top.setGravity(Gravity.TOP);
        nowPoster = new ImageView(this);
        nowPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        nowPoster.setBackground(ui.round(ui.surface2, 8));
        roundClip(nowPoster, 8);
        top.addView(nowPoster, new LinearLayout.LayoutParams(ui.dp(88), ui.dp(50)));
        LinearLayout info = ui.column();
        info.setPadding(ui.dp(12), 0, 0, 0);
        nowTitle = ui.text("", 15, ui.text, true);
        nowTitle.setMaxLines(2);
        nowTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nowTitle.setLineSpacing(0, 1.05f);
        info.addView(nowTitle);
        nowSub = ui.text("", 12, ui.text2, false);
        nowSub.setMaxLines(2);
        nowSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(nowSub, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 3, 0, 0));
        top.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(top, new LinearLayout.LayoutParams(-1, -2));

        // Sync on: the bar at full width, the times under its ends. Sync off: the skip slider.
        nowBarBox = new FrameLayout(this);
        LinearLayout seekCol = ui.column();
        nowBar = new SeekBarView();
        seekCol.addView(nowBar, new LinearLayout.LayoutParams(-1, ui.dp(40)));
        LinearLayout times = ui.row();
        nowElapsed = ui.text("0:00", 11, ui.text2, true);
        nowElapsed.setFontFeatureSettings("tnum");
        times.addView(nowElapsed, new LinearLayout.LayoutParams(0, -2, 1));
        nowLeft = ui.text("", 11, ui.text2, true);
        nowLeft.setFontFeatureSettings("tnum");
        nowLeft.setGravity(Gravity.END);
        times.addView(nowLeft, new LinearLayout.LayoutParams(0, -2, 1));
        seekCol.addView(times, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, -4, 0, 0));
        nowSeekRow = seekCol;
        nowBarBox.addView(seekCol, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout skipRow = ui.row();
        skipRow.addView(skipButton(Icons.REWIND, "Skip back", "KEY_LEFT"), sq(36));
        Views.Scrub scrub = new Views.Scrub(this, ui, this);
        skipRow.addView(scrub, ui.margins(new LinearLayout.LayoutParams(0, ui.dp(36), 1), 6, 0, 6, 0));
        skipRow.addView(skipButton(Icons.FORWARD, "Skip forward", "KEY_RIGHT"), sq(36));
        nowSkipRow = skipRow;
        nowBarBox.addView(skipRow, new FrameLayout.LayoutParams(-1, -2));
        card.addView(nowBarBox, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 8, 0, 0));

        // The footer: the source, and Sync with TV.
        View line = new View(this);
        line.setBackgroundColor(ui.line);
        card.addView(line, ui.margins(new LinearLayout.LayoutParams(-1, Math.max(1, ui.dp(0.75f))), 0, 6, 0, 0));
        LinearLayout foot = ui.row();
        nowChip = ui.text("YouTube link", 10, ui.accent, true);   // 0.23-beta.18
        nowChip.setPadding(ui.dp(6), ui.dp(1), ui.dp(6), ui.dp(1));
        nowChip.setBackground(ui.round(ui.accentSoft, 8));
        nowChip.setVisibility(View.GONE);
        nowChip.setContentDescription("Linked with YouTube");
        foot.addView(nowChip, new LinearLayout.LayoutParams(-2, -2));
        nowSource = ui.text("", 12, ui.text3, true);
        nowSource.setSingleLine(true);
        nowSource.setEllipsize(android.text.TextUtils.TruncateAt.END);
        foot.addView(nowSource, new LinearLayout.LayoutParams(0, -2, 1));
        nowSync = new Switch(this);
        accentSwitch(nowSync);
        nowSync.setText("Sync with TV");
        nowSync.setTextSize(12);
        nowSync.setTextColor(ui.text2);
        nowSync.setSwitchPadding(ui.dp(8));
        foot.addView(nowSync, new LinearLayout.LayoutParams(-2, ui.dp(40)));
        card.addView(foot, new LinearLayout.LayoutParams(-1, ui.dp(40)));
        card.setOnLongClickListener(v -> {
            tick();
            String t = nowTitle.getText().toString(), sub = nowSub.getText().toString();
            new AlertDialog.Builder(this).setTitle(t.isEmpty() ? "On the TV" : t).setMessage(sub.isEmpty() ? null : sub)
                    .setPositiveButton("OK", null).show();
            return true;
        });
        skipBox = card;
        p.addView(card, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 0, 0, 0));

        // Subtitles · skip back · Pause · skip forward · Audio
        LinearLayout big = ui.row();
        big.setGravity(Gravity.CENTER);
        subsButton = roundAction(Icons.SUBTITLES, "Subtitles", () -> trackButton(true));
        big.addView(subsButton, ui.margins(sq(48), 0, 0, 10, 0));
        big.addView(skipButton(Icons.REWIND, "Skip back", "KEY_LEFT"), sq(48));
        FrameLayout play = new FrameLayout(this);
        play.setBackground(ui.pressable(ui.dark ? 0xFFF5F5F7 : 0xFF1C1C1E, 42));
        playIcon = ui.icon(Icons.PAUSE, ui.dark ? 0xFF111111 : Color.WHITE, true, 32);
        play.addView(playIcon, new FrameLayout.LayoutParams(ui.dp(32), ui.dp(32), Gravity.CENTER));
        play.setClickable(true);
        play.setContentDescription("Pause or play");
        play.setOnClickListener(v -> playPause());
        big.addView(play, ui.margins(sq(84), 16, 0, 16, 0));
        big.addView(skipButton(Icons.FORWARD, "Skip forward", "KEY_RIGHT"), sq(48));
        audioButton = roundAction(Icons.AUDIO, "Audio", () -> trackButton(false));
        big.addView(audioButton, ui.margins(sq(48), 10, 0, 0, 0));
        p.addView(big, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 14, 0, 0));
        updatePlayingButtons();
        updateNowCard();
        // The touchpad takes all the room left.
        if (prefs.miniPad()) p.addView(new MiniPad(), ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 14, 0, 0));
        return p;
    }

    // MARK: - 0.23-beta.11: what's playing (Nuvio's "now" over the link)

    private ImageView nowPoster;
    private TextView nowTitle, nowSub, nowElapsed, nowLeft, nowSource;
    private FrameLayout nowBarBox;
    private View nowSeekRow, nowSkipRow;
    private SeekBarView nowBar;
    private Switch nowSync;
    private org.json.JSONObject nowData;
    private long nowAt;
    private String nowPosterUrl = "";

    /** A "now" from Nuvio: kept with the time it came, and the card follows. */
    private void onNuvioNow(org.json.JSONObject d) {
        if (d.optBoolean("closed")) { nowData = null; updateNowCard(); if ("apps".equals(tab)) refreshTiles(); return; }
        String key = d.optString("title") + "|" + d.optString("subtitle") + "|" + d.optBoolean("playing");
        boolean fresh = nuvioPlayingNow() == null;
        nowData = d;
        nowAt = SystemClockNow();
        // 0.23-beta.14: the Apps card follows (a new title or state at once, the time left every 20 s).
        if ("apps".equals(tab) && (fresh || !key.equals(continueKey) || SystemClockNow() - continueDrawnAt > 20_000)) {
            continueKey = key;
            continueDrawnAt = SystemClockNow();
            refreshTiles();
        }
        if (!NUVIO.equals(nowOnTv)) { nowOnTv = NUVIO; refreshTiles(); }
        if (playIcon != null) playIcon.setImageDrawable(Icons.of(d.optBoolean("playing") ? Icons.PAUSE : Icons.PLAY, ui.dark ? 0xFF111111 : Color.WHITE, true));
        updateNowCard();
    }

    /** Listening only while Playing shows and the app is in front. */
    private void updateNowWatch() {
        boolean on = isResumed && ("playing".equals(tab) || "apps".equals(tab)) && tv != null && !tv.host().isEmpty();
        tv.nuvioWatch(on, this::onNuvioNow);
        h.removeCallbacks(nowTick);
        if (on && "playing".equals(tab)) h.postDelayed(nowTick, 250);
    }

    private final Runnable nowTick = new Runnable() {
        @Override public void run() {
            if (!isResumed || !"playing".equals(tab)) return;
            updateNowBar();
            h.postDelayed(this, 250);
        }
    };

    /** The card: Nuvio's title, episode and poster with the seek bar; else the app in front and the skip slider. */
    private void updateNowCard() {
        if (nowTitle == null) return;
        updateYtPrompt();
        org.json.JSONObject d = nowData;
        boolean nuvio = d != null, yt = ytMode(), followed = nuvio || yt;
        String syncKey = syncKey();
        boolean sync = prefs.getBool(syncKey, true);
        nowSeekRow.setVisibility(followed && sync ? View.VISIBLE : View.GONE);
        nowSkipRow.setVisibility(followed && sync ? View.GONE : View.VISIBLE);
        nowSync.setVisibility(followed ? View.VISIBLE : View.GONE);
        nowSync.setOnCheckedChangeListener(null);
        nowSync.setChecked(sync);
        nowSync.setOnCheckedChangeListener((v, on) -> { prefs.set(syncKey, on); tick(); updateNowCard(); });
        nowChip.setVisibility(View.GONE);
        footStatus(yt, nuvio);
        posterShape(yt);
        if (yt) {
            // 0.23-beta.18: YouTube over the link: its thumbnail, title and channel, the bar in step with the TV.
            Lounge.Now y = ytNow;
            nowTitle.setText(y.title.isEmpty() ? "YouTube" : y.title);
            nowSub.setText(y.channel.isEmpty() ? "YouTube" : y.channel);
            nowSub.setVisibility(View.VISIBLE);
            String url = "https://i.ytimg.com/vi/" + android.net.Uri.encode(y.videoId) + "/mqdefault.jpg";
            if (!url.equals(nowPosterUrl)) {
                nowPosterUrl = url;
                nowPoster.setImageDrawable(null);
                loadPoster(url, bmp -> { if (url.equals(nowPosterUrl)) nowPoster.setImageDrawable(new BitmapDrawable(getResources(), bmp)); });
            }
            if (playIcon != null) playIcon.setImageDrawable(Icons.of(y.playing() ? Icons.PAUSE : Icons.PLAY, ui.dark ? 0xFF111111 : Color.WHITE, true));
            updateNowBar();
            return;
        }
        if (nuvio) {
            String t = d.isNull("title") ? "" : d.optString("title", "");
            String sub = d.isNull("subtitle") ? "" : d.optString("subtitle", "");
            nowTitle.setText(t.isEmpty() ? "Nuvio" : t);
            nowSub.setText(sub);   // 0.23-beta.20: "Nuvio" is in the footer now
            nowSub.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
            String url = d.isNull("poster") ? "" : d.optString("poster", "");
            if (!url.equals(nowPosterUrl)) {
                nowPosterUrl = url;
                nowPoster.setImageDrawable(null);
                if (url.startsWith("https://")) loadPoster(url, bmp -> { if (url.equals(nowPosterUrl)) nowPoster.setImageDrawable(new BitmapDrawable(getResources(), bmp)); });
            }
            updateNowBar();
            return;
        }
        // Another app (or nothing known): its icon and name.
        nowPosterUrl = "";
        String id = nowOnTv;
        String name = id.isEmpty() ? "" : nowOnTvName();
        nowTitle.setText(name.isEmpty() ? "Nothing known on the TV" : name);
        nowSub.setVisibility(View.VISIBLE);
        if (isYouTube(id) && Lounge.get(this).linked()) { nowSub.setText("Play something on the TV to see it here"); }
        else nowSub.setText(NUVIO.equals(id) ? "Nothing playing in Nuvio right now" : id.startsWith("input:") ? "An input: no player to follow" : "This app doesn't share what's playing");
        nowPoster.setImageDrawable(Icons.of(id.startsWith("input:") ? Icons.MONITOR : Icons.APP, ui.text3, false));
        nowPoster.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        if (!id.isEmpty() && !id.startsWith("input:")) loadIcon(id, bmp -> { nowPoster.setScaleType(ImageView.ScaleType.FIT_CENTER); nowPoster.setImageDrawable(new BitmapDrawable(getResources(), bmp)); });
    }

    /** Elapsed, −remaining and the bar: from the last "now", moved on smoothly while it plays (with Sync on). */
    private void updateNowBar() {
        org.json.JSONObject d = nowData;
        Lounge.Now y = ytMode() ? ytNow : null;
        if ((d == null && y == null) || nowBar == null || nowBar.dragging) return;
        if (!prefs.getBool(syncKey(), true)) return;
        long dur = y != null ? (long) (y.duration * 1000) : d.optLong("durationMs");
        long pos = y != null ? (long) (y.position() * 1000) : d.optLong("positionMs") + (d.optBoolean("playing") ? SystemClockNow() - nowAt : 0);
        if (dur > 0) pos = Math.min(pos, dur);
        nowPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        nowBar.set(pos, dur);
        nowElapsed.setText(clock(pos));
        nowLeft.setText(dur > 0 ? "−" + clock(dur - pos) : "");
    }

    // MARK: - 0.23-beta.18: the YouTube link (YouTube's own "Link with TV code"; see Lounge)

    private FrameLayout ytPrompt;
    private TextView nowChip;
    private Lounge.Now ytNow;
    private boolean ytEntering, ytNotNow;
    private String ytPromptShown = "";
    private final Lounge.Listener ytListener = this::onYouTube;

    /** Official YouTube, its Tizen id and process, and TizenBrew's apps (TizenTube loads YouTube's own TV app). */
    static final String[] YOUTUBE_IDS = {
        "111299001912", "9Ur5IzDKqV.TizenYouTube", "com.samsung.tv.cobalt-yt",
        "xvvl3S1TT1.TizenTubeStandalone", "xvvl3S1TT1.TizenBrewStandalone", "xvvl3S1TT1.TizenBrew"
    };

    static boolean isYouTube(String id) {
        if (id == null || id.isEmpty()) return false;
        for (String y : YOUTUBE_IDS) if (y.equals(id)) return true;
        String i = id.toLowerCase(Locale.ROOT);
        return i.startsWith("xvvl3s1tt1.") || i.contains("tizentube") || i.contains("tizenbrew") || i.contains("youtube");
    }

    /** YouTube's card shows while it has a video (playing, paused or loading), whichever app is in front; Nuvio first. */
    private boolean ytMode() {
        Lounge.Now y = ytNow;
        return nowData == null && y != null && y.state != 0;   // 0.23-beta.19: any state but "ended"
    }

    /**
     * 1.0: the footer's left side: the YouTube link's state where YouTube is concerned ("● YouTube link" while it plays,
     * "● Linked", "● Connecting…", "● Not linked · Link"), "Nuvio" for Nuvio, nothing for other apps (their name is
     * already the title).
     */
    private void footStatus(boolean yt, boolean nuvio) {
        if (nowSource == null) return;
        nowSource.setOnClickListener(null);
        nowSource.setClickable(false);
        Lounge l = Lounge.get(this);
        String text;
        int dot;
        if (yt) { text = "YouTube link"; dot = 0xFF3CCF6E; }
        else if (nuvio) { text = "Nuvio"; dot = 0; }
        else if (isYouTube(nowOnTv)) {
            int st = l.linkState();
            if (st == 2) { text = "Linked"; dot = 0xFF3CCF6E; }
            else if (st == 1) { text = "Connecting…"; dot = 0xFFE8B33A; }
            else {
                text = "Not linked · Link"; dot = 0xFF8A8C93;
                nowSource.setClickable(true);
                nowSource.setOnClickListener(v -> { tick(); ytEntering = true; updateYtPrompt(); });
            }
        } else { text = ""; dot = 0; }
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        if (dot != 0) {
            b.append("● ");
            b.setSpan(new android.text.style.ForegroundColorSpan(dot), 0, 1, 0);
        }
        int from = b.length();
        b.append(text);
        int link = text.indexOf("· Link");
        if (link >= 0) b.setSpan(new android.text.style.ForegroundColorSpan(ui.accent), from + link + 2, from + text.length(), 0);
        nowSource.setText(b);
    }

    private String syncKey() { return ytMode() ? "sync:youtube" : "sync:" + NUVIO; }

    private void onYouTube(Lounge.Now n) {
        ytNow = n;
        updateNowCard();
    }

    /** A wide thumbnail for YouTube, a tall poster for Nuvio. */
    private void posterShape(boolean wide) {
        if (nowPoster == null) return;
        ViewGroup.LayoutParams lp = nowPoster.getLayoutParams();
        int w = ui.dp(88), hh = ui.dp(50);   // 0.23-beta.20: one size for every app (Nuvio sends a wide picture too)
        if (lp != null && (lp.width != w || lp.height != hh)) { lp.width = w; lp.height = hh; nowPoster.setLayoutParams(lp); }
    }

    /**
     * The explainer the first time YouTube is on the TV and the link isn't made (Link with TV code, Not now, Don't ask
     * again), and the code card. Both sit above the card on Playing; the mini touchpad stays below.
     */
    private void updateYtPrompt() {
        if (ytPrompt == null) return;
        Lounge yt = Lounge.get(this);
        // 0.23-beta.19: 3 = linked, YouTube on the TV and nothing heard yet: the link's own status, so it's never silent.
        int want = yt.linked() ? 0 : ytEntering ? 2
                : isYouTube(nowOnTv) && !ytNotNow && !prefs.getBool("ytNever", false) ? 1 : 0;
        String key = want + (want == 3 ? "|" + yt.status() : "");
        if (key.equals(ytPromptShown)) return;
        ytPromptShown = key;
        ytPrompt.removeAllViews();
        ytPrompt.setVisibility(want == 0 ? View.GONE : View.VISIBLE);
        // 0.23-beta.19: while the code is typed, the card is all Playing shows, so the keyboard can't cover it.
        if (ytPrompt.getParent() instanceof ViewGroup) {
            ViewGroup page = (ViewGroup) ytPrompt.getParent();
            for (int i = 0; i < page.getChildCount(); i++) {
                View c = page.getChildAt(i);
                if (c != ytPrompt) c.setVisibility(want == 2 ? View.GONE : View.VISIBLE);
            }
            if (want != 2) updatePlayingButtons();
        }
        if (want == 0) return;
        LinearLayout card = ui.column();
        card.setBackground(ui.outlined(ui.pad, 20, ui.line));
        card.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        LinearLayout buttons = ui.row();
        if (want == 3) {
            card.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
            String name = yt.screenName();
            card.addView(ui.text("Linked with YouTube" + (name.isEmpty() ? "" : " (" + name + ")"), 14, ui.text, true));
            String st = yt.status();
            TextView t = ui.text(st.isEmpty() ? "Connecting to YouTube…" : st, 12, ui.text2, false);
            card.addView(t, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 4, 0, 0));
            ytPrompt.addView(card, new FrameLayout.LayoutParams(-1, -2));
            return;
        }
        if (want == 1) {
            card.addView(ui.text("See what's playing in YouTube", 16, ui.text, true));
            TextView t = ui.text("Link the remote with YouTube on the TV: the video's title and picture here, a bar you can "
                    + "drag to jump, and Pause that stays in step. No account or sign-in, no extra permissions.", 13, ui.text2, false);
            t.setLineSpacing(0, 1.15f);
            card.addView(t, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 6, 0, 12));
            buttons.addView(chip("Link with TV code", true, v -> { tick(); ytEntering = true; updateYtPrompt(); }));
            buttons.addView(chip("Not now", false, v -> { tick(); ytNotNow = true; updateYtPrompt(); }));
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(buttons);
            card.addView(hs);
            TextView never = ui.text("Don't ask again", 12, ui.text3, true);
            never.setPadding(0, ui.dp(10), 0, 0);
            never.setOnClickListener(v -> { tick(); prefs.set("ytNever", true); updateYtPrompt(); toast("YouTube link is in Settings whenever you want it"); });
            card.addView(never);
        } else {
            card.addView(ui.text("Link with TV code", 16, ui.text, true));
            TextView t = ui.text("1. On the TV, in YouTube, open Settings, then Link with TV code.\n2. Type the 12-digit code it shows.", 13, ui.text2, false);
            t.setLineSpacing(0, 1.2f);
            card.addView(t, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 6, 0, 10));
            EditText code = new EditText(this);
            code.setHint("123 456 789 012");
            code.setInputType(android.text.InputType.TYPE_CLASS_PHONE);   // digits, spaces and dashes all fine
            code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(20)});
            code.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            code.setSingleLine(true);
            code.setTextColor(ui.text);
            code.setHintTextColor(ui.text3);
            code.setTextSize(18);
            code.setLetterSpacing(0.15f);
            code.setBackground(ui.round(ui.surface, 12));
            code.setPadding(ui.dp(12), 0, ui.dp(12), 0);
            card.addView(code, new LinearLayout.LayoutParams(-1, ui.dp(46)));
            TextView err = ui.text("", 12, ui.danger, false);
            err.setVisibility(View.GONE);
            card.addView(err, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 6, 0, 0));
            TextView link = chip("Link", true, null);
            link.setOnClickListener(v -> {
                tick();
                String digits = code.getText().toString().replaceAll("[^0-9]", "");
                if (digits.length() != 12) { err.setText("The code has 12 digits."); err.setVisibility(View.VISIBLE); return; }
                link.setEnabled(false);
                link.setText("Linking…");
                yt.pair(digits, (ok, msg) -> {
                    link.setEnabled(true);
                    link.setText("Link");
                    if (!ok) { err.setText(msg); err.setVisibility(View.VISIBLE); return; }
                    hideKeyboard(code);
                    ytEntering = false;
                    toast(msg.isEmpty() ? "Linked with YouTube" : "Linked with " + msg);
                    Lounge.get(this).start(ytListener);
                    updateYtPrompt();
                });
            });
            code.setOnEditorActionListener((v, action, ev) -> {
                if (action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE || ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER) { link.performClick(); return true; }
                return false;
            });
            code.post(() -> {
                code.requestFocus();
                android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (im != null) im.showSoftInput(code, 0);
            });
            buttons.addView(link);
            buttons.addView(chip("Cancel", false, v -> { tick(); hideKeyboard(code); ytEntering = false; ytNotNow = true; updateYtPrompt(); }));
            card.addView(buttons, ui.margins(new LinearLayout.LayoutParams(-2, -2), 0, 12, 0, 0));
        }
        ytPrompt.addView(card, new FrameLayout.LayoutParams(-1, -2));
    }

    private void hideKeyboard(View v) {
        try {
            android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
        } catch (RuntimeException ignored) {}
    }

    private static String clock(long ms) {
        long sec = Math.max(0, ms / 1000), h = sec / 3600, m = sec / 60 % 60, s = sec % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) : String.format(Locale.ROOT, "%d:%02d", m, s);
    }

    /** The seek bar: drag to a time (a bubble shows it), let go to jump Nuvio there. */
    private final class SeekBarView extends View {
        long pos, dur;
        boolean dragging;
        private float dragX, downX, grab;
        private final android.graphics.Paint track = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                knob = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                bubble = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                bubbleText = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        SeekBarView() {
            super(MainActivity.this);
            track.setColor(ui.surface2);
            fill.setColor(ui.accent);
            knob.setColor(ui.dark ? Color.WHITE : ui.accent);
            bubble.setColor(ui.dark ? 0xF0303038 : 0xF01C1C1E);
            bubbleText.setColor(Color.WHITE);
            bubbleText.setTextSize(ui.dp(11));
            bubbleText.setTextAlign(android.graphics.Paint.Align.CENTER);
            setContentDescription("Position: drag to jump");
        }

        void set(long p, long d) { pos = p; dur = d; invalidate(); }

        private float pad() { return ui.dp(8); }

        private long at(float x) {
            float f = Math.max(0f, Math.min(1f, (x - pad()) / Math.max(1f, getWidth() - 2 * pad())));
            return (long) (f * dur);
        }

        @SuppressWarnings("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (dur <= 0) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    // 0.23-beta.13: only a touch on (or near) the thumb can move it.
                    float thumb = pad() + (getWidth() - 2 * pad()) * Math.max(0f, Math.min(1f, pos / (float) dur));
                    if (Math.abs(e.getX() - thumb) > ui.dp(28)) return false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    downX = e.getX(); grab = thumb; dragging = false;
                    return true;
                }
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && Math.abs(e.getX() - downX) < ui.dp(8)) return true;
                    dragging = true;
                    dragX = grab + (e.getX() - downX);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP: {
                    if (!dragging) return true;   // a tap: no jump
                    long to = at(dragX);
                    dragging = false;
                    if (ytMode()) Lounge.get(MainActivity.this).seek(to / 1000.0);   // 0.23-beta.18
                    else try { tv.nuvioTell(new org.json.JSONObject().put("t", "seek").put("positionMs", to)); } catch (Exception ignored) {}
                    tick();
                    // Shown there at once; Nuvio's next "now" confirms it.
                    if (nowData != null) try { nowData.put("positionMs", to); nowAt = SystemClockNow(); } catch (Exception ignored) {}
                    set(to, dur);
                    updateNowBar();
                    return true;
                }
                default:
                    dragging = false; invalidate(); return true;
            }
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float cy = getHeight() / 2f + ui.dp(4), th = ui.dp(4), l = pad(), r = getWidth() - pad();
            c.drawRoundRect(new android.graphics.RectF(l, cy - th / 2, r, cy + th / 2), th / 2, th / 2, track);
            float f = dur > 0 ? Math.max(0f, Math.min(1f, (dragging ? at(dragX) : pos) / (float) dur)) : 0f;
            float x = l + (r - l) * f;
            c.drawRoundRect(new android.graphics.RectF(l, cy - th / 2, x, cy + th / 2), th / 2, th / 2, fill);
            c.drawCircle(x, cy, ui.dp(dragging ? 8 : 6), knob);
            if (dragging) {
                String t = clock(at(dragX));
                float bw = bubbleText.measureText(t) + ui.dp(12), bx = Math.max(bw / 2, Math.min(getWidth() - bw / 2, x));
                c.drawRoundRect(new android.graphics.RectF(bx - bw / 2, 0, bx + bw / 2, ui.dp(16)), ui.dp(8), ui.dp(8), bubble);
                c.drawText(t, bx, ui.dp(12), bubbleText);
            }
        }
    }

    private LinearLayout showButton;
    private ImageView showIcon;
    private TextView showLabel, subsLabel, audioLabel;
    private View subsButton, audioButton;
    private boolean controlsShown;
    private final Runnable controlsHidden = () -> setControlsShown(false);

    private void setControlsShown(boolean on) {
        controlsShown = on;
        h.removeCallbacks(controlsHidden);
        if (on) h.postDelayed(controlsHidden, 5000);
        if (showLabel == null) return;
        showLabel.setText(on ? "Hide" : "Show");
        showIcon.setImageDrawable(Icons.of(on ? Icons.DOWN : Icons.CONTROLS, ui.text, false));
        showButton.setContentDescription(on ? "Hide: the player's controls go away by themselves" : "Show the player's controls");
    }

    /**
     * 0.23-beta.2: Subtitles and Audio. KEY_CAPTION opens the TV's own caption settings on Tizen, so it's never sent.
     * In Nuvio (our patched build) Red and Green open its subtitle and audio menus. Other apps take no key for those
     * menus, so there both open the player's controls (the Show key) to pick the track there.
     */
    private void trackButton(boolean subtitles) {
        tick();
        if (!tv.connected()) { notSent(); return; }
        if (nowOnTv.startsWith("input:")) {   // 0.23-beta.8: ask Nuvio before believing the input
            try {
                tv.nuvioAsk(new org.json.JSONObject().put("t", "ping"), "pong", 1500, (why, r) -> {
                    if (r != null) { nowOnTv = NUVIO; refreshTiles(); tv.key(subtitles ? "KEY_RED" : "KEY_GREEN"); }
                    else toast("On " + nowOnTvName() + " there are no subtitles or audio tracks to pick");
                });
            } catch (Exception ignored) {}
            return;
        }
        // 0.23-beta.3: our Nuvio build (NuvioTV-Tizen-1.5.2-titles-tracks) opens its own subtitle menu on Red and its
        // audio menu on Green (a second press closes it).
        if (NUVIO.equals(nowOnTv)) { tv.key(subtitles ? "KEY_RED" : "KEY_GREEN"); return; }
        tv.key("KEY_UP");
        setControlsShown(true);
        long now = SystemClockNow();
        if (now - trackHintAt > 60_000) { trackHintAt = now; toast("Pick it in the player's controls on the TV"); }
    }

    private long trackHintAt;
    private static final String NUVIO = "NuvioTV001.NuvioTV";

    /** On an HDMI input there's no player to ask: Subtitles and Audio grey out (the pause button stays). */
    private void updatePlayingButtons() {
        if (subsButton == null) return;
        // 0.23-beta.8: greyed only on an input the TV confirmed (and Nuvio's link didn't answer), and never switched
        // off: a tap asks again, so a stale guess can't block them.
        // 0.23-beta.11: shown only with Nuvio in front (the only app that takes them).
        int vis = NUVIO.equals(nowOnTv) ? View.VISIBLE : View.GONE;
        subsButton.setVisibility(vis);
        audioButton.setVisibility(vis);
        updateNowCard();
    }

    /**
     * 0.23-beta.8: the TV's input (IP Control) stays on the last HDMI while an app runs, so an "HDMI" answer is checked
     * against Nuvio's link first: if Nuvio answers, it's Nuvio.
     */
    private void inputOrNuvio(String inputId) {
        try {
            tv.nuvioAsk(new org.json.JSONObject().put("t", "ping"), "pong", 1500, (why, r) -> {
                if (r != null) { nowOnTv = NUVIO; tv.log("On the TV: Nuvio (its link answered; the TV's input says " + inputId + ")"); }
                else nowOnTv = inputId;
                refreshTiles();
            });
        } catch (Exception e) { nowOnTv = inputId; refreshTiles(); }
    }

    /** A round button that runs something (Subtitles, Audio). */
    private View roundAction(String svg, String label, Runnable run) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(ui.pressable(ui.surface, 24));
        f.addView(ui.icon(svg, ui.text, false, 20), new FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER));
        f.setClickable(true);
        f.setContentDescription(label);
        f.setOnClickListener(v -> run.run());
        return f;
    }

    private View skipBox;

    /** 0.23: round, no numbers: a tap skips once, holding repeats. */
    private View skipButton(String svg, String label, String key) {
        FrameLayout b = new FrameLayout(this);
        b.setBackground(ui.pressable(ui.surface2, 20));
        b.addView(ui.icon(svg, ui.text, false, 20), new FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER));
        b.setClickable(true);
        b.setContentDescription(label);
        Runnable[] rep = new Runnable[1];
        rep[0] = () -> { if (!tv.connected()) return; tv.key(key); tick(); h.postDelayed(rep[0], 160); };
        b.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                if (!tv.connected()) { notSent(); return true; }
                tv.key(key); tick(); h.postDelayed(rep[0], 450);
            }
            else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) { v.setPressed(false); h.removeCallbacks(rep[0]); }
            return true;
        });
        return b;
    }

    // MARK: - Apps screen

    /**
     * 0.23, one scrolling page: Continue on (the app before Home), Recent (small pills on one line), the pinned apps
     * (identical cards, hold to change) and every app on the TV, A to Z, with a search field.
     */
    private LinearLayout appsPage() {
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        LinearLayout p = ui.column();
        p.setPadding(0, 0, 0, ui.dp(16));
        continueBox = new FrameLayout(this);
        p.addView(continueBox, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout recent = ui.row();
        recent.addView(ui.icon(Icons.CLOCK, ui.text3, false, 16));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        recentRow = ui.row();
        hs.addView(recentRow);
        recent.addView(hs, ui.margins(new LinearLayout.LayoutParams(0, ui.dp(44), 1), 10, 0, 0, 0));
        recent.setContentDescription("Recently opened");
        recentLine = recent;
        p.addView(recent, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(44)), 4, 14, 0, 0));

        View pinnedLabel = sectionLabel("PINNED");
        p.addView(pinnedLabel, ui.margins(new LinearLayout.LayoutParams(-2, -2), 6, 20, 0, 10));
        tileGrid = ui.column();
        p.addView(tileGrid);
        TextView hint = ui.text("Hold a tile to change it", 12, ui.text3, false);
        hint.setGravity(Gravity.CENTER);
        p.addView(hint, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 10, 0, 0));
        searchHides = new View[]{continueBox, recentLine, pinnedLabel, tileGrid, hint};

        p.addView(sectionLabel("ALL APPS"), ui.margins(new LinearLayout.LayoutParams(-2, -2), 6, 22, 0, 10));
        appsSearch = new EditText(this);
        appsSearch.setHint("Search apps");
        appsSearch.setSingleLine(true);
        appsSearch.setTextColor(ui.text);
        appsSearch.setHintTextColor(ui.text3);
        appsSearch.setTextSize(15);
        appsSearch.setBackground(ui.round(ui.surface, 14));
        appsSearch.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        appsSearch.setCompoundDrawablePadding(ui.dp(10));
        android.graphics.drawable.Drawable mag = Icons.of(Icons.SEARCH, ui.text3, false);
        mag.setBounds(0, 0, ui.dp(18), ui.dp(18));
        appsSearch.setCompoundDrawables(mag, null, null, null);
        // 0.23-beta.7: while searching, only the search box and its results (and the header); back when the keyboard goes.
        appsSearch.setOnFocusChangeListener((v, has) -> setSearching(has));
        appsSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence cs, int a, int b, int c) {}
            public void onTextChanged(CharSequence cs, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { fillAppList(appsList, e.toString(), -1); }
        });
        p.addView(appsSearch, new LinearLayout.LayoutParams(-1, ui.dp(46)));
        appsList = ui.column();
        p.addView(appsList, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 4, 0, 0));
        s.addView(p);
        appsScroll = s;
        LinearLayout wrap = ui.column();
        if (prefs.miniPad()) {
            wrap.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
            appsMini = new MiniPad();
            wrap.addView(appsMini, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(170)), 0, 10, 0, 0));   // 0.23-beta.12
        } else {
            wrap.addView(s, new LinearLayout.LayoutParams(-1, -1));
        }
        return wrap;
    }

    private View[] searchHides = new View[0];
    private View appsMini, bottomBarView;
    private boolean searching;

    /** 0.23-beta.7: the Apps search on its own: the rest of the page, the mini pad, the volume and bottom bars hide. */
    private void setSearching(boolean on) {
        if (on == searching) return;
        searching = on;
        int vis = on ? View.GONE : View.VISIBLE;
        for (View v : searchHides) if (v != null) v.setVisibility(vis);
        if (appsMini != null) appsMini.setVisibility(vis);
        if (volumeRowView != null) volumeRowView.setVisibility(vis);
        if (bottomBarView != null) bottomBarView.setVisibility(vis);
        if (!on && recentLine != null && recentRow.getChildCount() == 0) recentLine.setVisibility(View.GONE);
        if (on && appsScroll != null) appsScroll.post(() -> appsScroll.smoothScrollTo(0, Math.max(0, appsSearch.getTop() - ui.dp(8))));
    }

    /** The keyboard closing (Back, or its own button) ends the search view; the window shrinks above the keyboard. */
    private void watchKeyboard() {
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            if (!searching || appsSearch == null) return;
            boolean imeUp;
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsets in = root.getRootWindowInsets();
                imeUp = in != null && in.isVisible(android.view.WindowInsets.Type.ime());
            } else {
                android.graphics.Rect r = new android.graphics.Rect();
                root.getWindowVisibleDisplayFrame(r);
                imeUp = root.getRootView().getHeight() - r.bottom > ui.dp(120);
            }
            if (imeUp) keyboardSeen = true;
            else if (keyboardSeen) { keyboardSeen = false; appsSearch.clearFocus(); setSearching(false); }
        });
    }

    private boolean keyboardSeen;

    private FrameLayout continueBox;
    private View recentLine;
    private EditText appsSearch;
    private LinearLayout appsList;
    private ScrollView appsScroll;

    private TextView sectionLabel(String s) {
        TextView t = ui.text(s, 12, ui.text3, true);
        t.setLetterSpacing(0.08f);
        return t;
    }

    private static String idOf(String entry) { int i = entry.indexOf('|'); return i < 0 ? entry : entry.substring(0, i); }
    private static String nameOf(String entry) { int i = entry.indexOf('|'); return i < 0 ? entry : entry.substring(i + 1); }

    // MARK: - 0.23-beta.19: apps that refuse the Bluetooth pointer

    /**
     * YouTube's TV app (and TizenTube, which loads it) shows "cursor not available" for a mouse: while one is on the
     * TV, Mouse and Point work as the touchpad (swipes are arrows, a tap is OK) and send no mouse movement. The style
     * picked stays saved and comes back when the app is left.
     */
    private boolean noPointer;

    private static boolean refusesPointer(String id) { return isYouTube(id); }

    /** The pad style in use now: the one picked, or the touchpad in place of a pointer where it's refused. */
    private String padNow() {
        String m = prefs.padMode();
        return noPointer && Prefs.pointer(m) ? "touchpad" : m;
    }

    private void updateNoPointer() {
        boolean np = refusesPointer(nowOnTv);
        if (np == noPointer) return;
        noPointer = np;
        if (np) { setPointing(false); hid.hold(false); }
        if (touchpad == null) return;
        applyPadMode();
    }

    private void noteOnPads(String text) {
        for (MiniPad mini : miniPads) if (mini.isShown()) mini.note(text);
        toastOnce(text);
    }

    private void refreshTiles() {
        updateNoPointer();
        List<String> tiles = prefs.tiles();
        quickRow.removeAllViews();
        for (int i = 0; i < 3; i++) {
            View q = tileView(tiles.get(i), i, true);
            quickRow.addView(q, ui.margins(new LinearLayout.LayoutParams(0, -1, 1), i == 0 ? 0 : 8, 0, 0, 0));
        }
        updateSub();
        updatePlayingButtons();
        // 0.23-beta.2: the Apps tab is built only while it shows (or when it's next opened), never behind the pad.
        if (!"apps".equals(tab)) { appsDirty = true; return; }
        refreshApps(tiles);
    }

    private boolean appsDirty = true;

    private void refreshApps(List<String> tiles) {
        appsDirty = false;
        // Pinned: slots 3 to 8, leaving out what the top bar has, and one "Pin an app" where a slot is free.
        tileGrid.removeAllViews();
        List<String> top = new ArrayList<>();
        for (int i = 0; i < 3; i++) top.add(idOf(tiles.get(i)));
        List<View> cards = new ArrayList<>();
        int free = -1;
        for (int i = 3; i < Prefs.TILES; i++) {
            String e = tiles.get(i);
            if (idOf(e).isEmpty()) { if (free < 0) free = i; continue; }
            if (top.contains(idOf(e))) continue;
            cards.add(tileView(e, i, false));
        }
        if (free >= 0) cards.add(pinCard(free));
        for (int row = 0; row * 2 < cards.size(); row++) {
            LinearLayout r = ui.row();
            for (int col = 0; col < 2; col++) {
                int i = row * 2 + col;
                View v = i < cards.size() ? cards.get(i) : new View(this);
                r.addView(v, ui.margins(new LinearLayout.LayoutParams(0, ui.dp(66), 1), col == 0 ? 0 : 10, 0, 0, 0));
            }
            tileGrid.addView(r, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(66)), 0, row == 0 ? 0 : 10, 0, 0));
        }

        // Continue on: the app before Home (else the newest one opened).
        String last = prefs.lastApp();
        if (last.isEmpty()) for (String e : prefs.recent()) if (!idOf(e).startsWith("input:")) { last = e; break; }
        drawContinue(last);

        // Recent: 0.23-beta.19: the last 3 apps, newest first, as named pills again (beta.18's icons alone left out the
        // Continue app and showed too little).
        recentRow.removeAllViews();
        int n = 0;
        // 0.23-beta.20: the app the Continue card shows isn't repeated here; the next ones fill the three places.
        String onCard = continueBox == null || continueBox.getVisibility() != View.VISIBLE ? ""
                : nuvioPlayingNow() != null ? NUVIO : idOf(last);
        for (String e : prefs.recent()) {
            if (idOf(e).startsWith("input:") || idOf(e).equals(onCard) || n >= 3) continue;
            recentRow.addView(recentPill(e));
            n++;
        }
        if (!searching) recentLine.setVisibility(n == 0 ? View.GONE : View.VISIBLE);
        if (appsList != null && (appsList.getChildCount() == 0 || appsListDirty)) {
            appsListDirty = false;
            fillAppList(appsList, appsSearch.getText().toString(), -1);
        }
    }

    private boolean appsListDirty;

    /** The Continue card: uniform and dark, its soft glow tinted with the app icon's own colour. */
    private View continueCard(String entry) {
        FrameLayout card = new FrameLayout(this);
        int base = ui.dark ? (ui.black ? 0xFF0E0E11 : 0xFF17171C) : ui.surface;
        card.setBackground(ui.outlined(base, 22, ui.line));
        card.setClipToOutline(true);
        View glow = new View(this);
        card.addView(glow, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout row = ui.row();
        row.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        card.addView(row, new FrameLayout.LayoutParams(-1, -1));
        if (entry.isEmpty()) {
            LinearLayout names = ui.column();
            names.addView(ui.text("CONTINUE ON", 11, ui.text3, true));
            TextView t = ui.text("Apps you open show up here", 15, ui.text2, false);
            t.setPadding(0, ui.dp(6), 0, 0);
            names.addView(t);
            row.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
            return card;
        }
        String id = idOf(entry), name = label(entry);   // 0.23-beta.14: the same names the tiles use
        FrameLayout ib = new FrameLayout(this);
        ImageView img = new ImageView(this);
        TextView letter = letterView(name, 22, 14);   // 0.23-beta.18
        ib.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        row.addView(ib, sq(56));
        loadIcon(id, bmp -> {
            ib.removeView(letter);
            if (img.getParent() == null) ib.addView(img);
            img.setImageDrawable(new BitmapDrawable(getResources(), bmp));
            img.setLayoutParams(new FrameLayout.LayoutParams(ui.dp(56), ui.dp(56), Gravity.CENTER));
            roundClip(img, 14);
            Integer cached = tints.get(id);
            int tint = cached != null ? cached : averageColour(bmp);
            tints.put(id, tint);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
            g.setGradientRadius(ui.dp(220));
            g.setGradientCenter(0.1f, 0.5f);
            g.setColors(new int[]{Ui.alpha(tint, ui.dark ? 0x55 : 0x33), Ui.alpha(tint, 0)});
            glow.setBackground(g);
        });
        LinearLayout names = ui.column();
        names.setPadding(ui.dp(14), 0, ui.dp(8), 0);
        TextView k = ui.text("CONTINUE ON", 11, ui.text3, true);
        k.setLetterSpacing(0.08f);
        names.addView(k);
        TextView nm = ui.text(name, 18, ui.text, true);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nm.setPadding(0, ui.dp(4), 0, ui.dp(4));
        names.addView(nm);
        String ago = ago(prefs.lastAppAt());
        names.addView(ui.text("Where you left off" + (ago.isEmpty() ? "" : " · " + ago), 12, ui.text2, false));
        row.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout play = new FrameLayout(this);
        play.setBackground(ui.round(ui.accent, 22));
        play.addView(ui.icon(Icons.PLAY, Color.WHITE, true, 18), new FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER));
        row.addView(play, sq(44));
        card.setForeground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ui.dark ? 0x33FFFFFF : 0x22000000), null, ui.round(Color.WHITE, 22)));
        card.setClickable(true);
        card.setContentDescription("Continue on " + name);
        card.setOnClickListener(v -> { tick(); open(entry); });
        return card;
    }

    // MARK: - 0.23-beta.14: the Continue card, drawn again whenever its information arrives

    private String continueKey = "";
    private long continueDrawnAt;

    /**
     * Nuvio playing now (its live "now"): PLAYING NOW · NUVIO, a tap opens Playing. Else, with Nuvio the app before
     * Home, its Continue Watching. Else the app before Home, always with its name and icon. Nothing known: no card.
     * A card that fails to draw is left out (and logged) rather than left half-drawn.
     */
    private void drawContinue(String last) {
        if (continueBox == null) return;
        try {
            org.json.JSONObject now = nuvioPlayingNow();
            org.json.JSONObject cw = now == null && NUVIO.equals(idOf(last)) ? cachedNuvioCw() : null;
            View card;
            int hDp = 104;
            if (now != null) {
                long dur = now.optLong("durationMs"), pos = Math.min(dur > 0 ? dur : Long.MAX_VALUE, now.optLong("positionMs") + (now.optBoolean("playing") ? SystemClockNow() - nowAt : 0));
                org.json.JSONObject it = new org.json.JSONObject()
                        .put("title", now.isNull("title") ? "" : now.optString("title", ""))
                        .put("poster", now.isNull("poster") ? "" : now.optString("poster", ""))
                        .put("positionMs", pos).put("durationMs", dur);
                String sub = now.isNull("subtitle") ? "" : now.optString("subtitle", "");
                String left = dur > 0 && pos < dur ? Math.max(1, (dur - pos) / 60_000) + " min left" : "";
                String line = sub.isEmpty() ? left : left.isEmpty() ? sub : sub + " · " + left;
                card = nuvioCard(it, "PLAYING NOW · NUVIO", line, () -> showTab("playing"));
            } else if (cw != null) {
                card = nuvioCard(cw, null, null, null);
            } else if (!idOf(last).isEmpty()) {
                card = continueCard(last);
                hDp = 96;
            } else {
                card = null;
            }
            continueBox.removeAllViews();
            if (card != null) continueBox.addView(card, new FrameLayout.LayoutParams(-1, ui.dp(hDp)));
            continueBox.setVisibility(card != null ? View.VISIBLE : View.GONE);
        } catch (Exception e) {
            tv.log("Continue card couldn't be drawn: " + e);
            continueBox.removeAllViews();
            continueBox.setVisibility(View.GONE);
            appsDirty = true;   // drawn again when Apps next shows
        }
        if (NUVIO.equals(idOf(last))) askNuvioCw();
    }

    /** Nuvio's live "now", while it's fresh (it comes about once a second while its player is open). */
    private org.json.JSONObject nuvioPlayingNow() {
        org.json.JSONObject d = nowData;
        return d != null && SystemClockNow() - nowAt < 15_000 ? d : null;
    }

    // MARK: - 0.23-beta.6: Nuvio's Continue Watching, through the link

    private long cwAskedAt;

    private org.json.JSONObject cachedNuvioCw() {
        try { String j = prefs.nuvioCw(); return j.isEmpty() ? null : new org.json.JSONObject(j); } catch (Exception e) { return null; }
    }

    /** Asks our Nuvio build for its list (at most every 30 s, only while it can answer); the card follows. */
    private void askNuvioCw() {
        long now = SystemClockNow();
        if (!tv.connected() || now - cwAskedAt < 30_000) return;
        cwAskedAt = now;
        try {
            tv.nuvioAsk(new org.json.JSONObject().put("t", "cw"), "cw", 8000, (why, r) -> {
                org.json.JSONArray items = r == null ? null : r.optJSONArray("items");
                if (items == null) return;   // Nuvio isn't open, or an older build: the card stays as it was
                org.json.JSONObject first = items.optJSONObject(0);
                prefs.nuvioCw(first == null ? "" : first.toString());
                if ("apps".equals(tab)) refreshTiles();   // 0.23-beta.14: always, the first draw may have been too early
            });
        } catch (Exception ignored) {}
    }

    /** The card: CONTINUE WATCHING · NUVIO, the title, "S2 · E4 · 23 min left", a thin progress bar and the poster. */
    private View nuvioCard(org.json.JSONObject it, String header, String line, Runnable tap) {
        FrameLayout card = new FrameLayout(this);
        int base = ui.dark ? (ui.black ? 0xFF0E0E11 : 0xFF17171C) : ui.surface;
        card.setBackground(ui.outlined(base, 22, ui.line));
        card.setClipToOutline(true);
        LinearLayout row = ui.row();
        row.setPadding(ui.dp(10), ui.dp(10), ui.dp(12), ui.dp(10));
        card.addView(row, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout poster = new FrameLayout(this);
        poster.setBackground(ui.round(Ui.mix(ui.accent, base, 0.35f), 10));
        ImageView pi = new ImageView(this);
        pi.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.addView(pi, new FrameLayout.LayoutParams(-1, -1));
        roundClip(poster, 10);
        row.addView(poster, new LinearLayout.LayoutParams(ui.dp(56), -1));
        String url = it.optString("poster", "");
        if (url.startsWith("https://")) loadPoster(url, bmp -> pi.setImageDrawable(new BitmapDrawable(getResources(), bmp)));
        LinearLayout names = ui.column();
        names.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        TextView k = ui.text(header != null ? header : "CONTINUE WATCHING · NUVIO", 10, header != null ? ui.accent : ui.text3, true);
        k.setLetterSpacing(0.08f);
        names.addView(k);
        String title = it.isNull("title") ? "" : it.optString("title", "");
        TextView nm = ui.text(title.isEmpty() ? "Nuvio" : title, 17, ui.text, true);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nm.setPadding(0, ui.dp(4), 0, ui.dp(3));
        names.addView(nm);
        long pos = it.optLong("positionMs"), dur = it.optLong("durationMs");
        List<String> bits = new ArrayList<>();
        if (!it.isNull("season") && it.has("season")) bits.add("S" + it.optInt("season"));
        if (!it.isNull("episode") && it.has("episode")) bits.add("E" + it.optInt("episode"));
        if (dur > 0 && pos < dur) bits.add(Math.max(1, (dur - pos) / 60_000) + " min left");
        TextView sub = ui.text(line != null ? line : String.join(" · ", bits), 12, ui.text2, false);
        sub.setSingleLine(true);
        names.addView(sub);
        if (dur > 0) {
            FrameLayout bar = new FrameLayout(this);
            bar.setBackground(ui.round(ui.surface2, 2));
            View fill = new View(this);
            fill.setBackground(ui.round(ui.accent, 2));
            bar.addView(fill, new FrameLayout.LayoutParams(0, -1));
            float f = Math.max(0f, Math.min(1f, pos / (float) dur));
            bar.post(() -> { ViewGroup.LayoutParams lp = fill.getLayoutParams(); lp.width = Math.round(bar.getWidth() * f); fill.setLayoutParams(lp); });
            names.addView(bar, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(3)), 0, 7, 0, 0));
        }
        row.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout play = new FrameLayout(this);
        play.setBackground(ui.round(ui.accent, 22));
        play.addView(ui.icon(Icons.PLAY, Color.WHITE, true, 18), new FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER));
        row.addView(play, sq(44));
        card.setForeground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ui.dark ? 0x33FFFFFF : 0x22000000), null, ui.round(Color.WHITE, 22)));
        card.setClickable(true);
        card.setContentDescription("Continue watching " + title + " in Nuvio");
        card.setOnClickListener(v -> { tick(); if (tap != null) tap.run(); else playInNuvio(it); });
        return card;
    }

    /** Plays it: straight away when Nuvio is on the TV, else opens Nuvio and waits for its link (10 s at most). */
    private void playInNuvio(org.json.JSONObject it) {
        if (!tv.connected()) { notSent(); return; }
        org.json.JSONObject req;
        try {
            req = new org.json.JSONObject().put("t", "play").put("id", it.optString("id"));
            if (!it.isNull("season") && it.has("season")) req.put("season", it.optInt("season"));
            if (!it.isNull("episode") && it.has("episode")) req.put("episode", it.optInt("episode"));
        } catch (Exception e) { return; }
        Runnable send = () -> tv.nuvioAsk(req, "play", 8000, (why, r) -> {
            if (r != null && r.optBoolean("ok")) toast("Playing in Nuvio");
            else if (r != null) toast("Nuvio couldn't find it in its Continue Watching");
            else toast("Nuvio didn't answer: " + why);
        });
        if (NUVIO.equals(nowOnTv)) { send.run(); return; }
        toast("Opening Nuvio…");
        Actions.open(this, NUVIO + "|Nuvio", this::toast);
        nowOnTv = NUVIO;
        long until = SystemClockNow() + 12_000;
        waitForNuvio(until, send);
    }

    private void waitForNuvio(long until, Runnable then) {
        if (SystemClockNow() > until) { toast("Nuvio didn't come up in time: tap the card again"); return; }
        try {
            tv.nuvioAsk(new org.json.JSONObject().put("t", "ping"), "pong", 1500, (why, r) -> {
                if (r != null) then.run();
                else h.postDelayed(() -> waitForNuvio(until, then), 800);
            });
        } catch (Exception ignored) {}
    }

    /** A poster from the web (https only, 2 MB at most), kept for this run. */
    private void loadPoster(String url, Tv.Callback<Bitmap> cb) {
        Bitmap cached = icons.get(url);
        if (cached != null) { cb.done(cached); return; }
        new Thread(() -> {
            Bitmap b = null;
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                c.setConnectTimeout(4000);
                c.setReadTimeout(6000);
                c.setInstanceFollowRedirects(true);
                if (c.getResponseCode() == 200 && c.getContentLength() < 2_000_000) {
                    try (java.io.InputStream in = c.getInputStream()) {
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[16384];
                        for (int n; (n = in.read(buf)) > 0 && out.size() < 2_000_000; ) out.write(buf, 0, n);
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inSampleSize = 2;
                        b = BitmapFactory.decodeByteArray(out.toByteArray(), 0, out.size(), o);
                    }
                }
                c.disconnect();
            } catch (Exception ignored) {}
            Bitmap got = b;
            if (got != null) h.post(() -> { icons.put(url, got); cb.done(got); });
        }, "poster").start();
    }

    /**
     * A recently opened app: its icon (its first letter where the TV gives none) and its name. 0.23-beta.19: back to
     * named pills; holding one still shows the whole name.
     */
    private View recentPill(String entry) {
        String id = idOf(entry), name = label(entry);
        LinearLayout pill = ui.row();
        pill.setBackground(ui.pressable(ui.surface2, 17));
        pill.setPadding(ui.dp(5), 0, ui.dp(12), 0);
        FrameLayout ib = new FrameLayout(this);
        TextView letter = letterView(name, 11, 6);
        ib.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        loadIcon(id, bmp -> {
            ib.removeView(letter);
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setImageDrawable(new BitmapDrawable(getResources(), bmp));
            ib.addView(img, new FrameLayout.LayoutParams(-1, -1));
            roundClip(img, 6);
        });
        pill.addView(ib, sq(24));
        TextView t = ui.text(name, 13, ui.text, true);
        t.setPadding(ui.dp(7), 0, 0, 0);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setMaxWidth(ui.dp(120));
        pill.addView(t);
        pill.setClickable(true);
        pill.setContentDescription(name);
        pill.setOnClickListener(v -> { tick(); open(entry); });
        pill.setOnLongClickListener(v -> { tick(); toast(name); return true; });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, ui.dp(34));
        lp.setMargins(0, 0, ui.dp(8), 0);
        lp.gravity = Gravity.CENTER_VERTICAL;
        pill.setLayoutParams(lp);
        return pill;
    }

    private static final int[] LETTER_COLOURS = {0xFF4F63D9, 0xFF23885A, 0xFFC2701F, 0xFFA23D6E, 0xFF23799E, 0xFF7550BF};

    /** 0.23-beta.18: an app's first letter on a colour of its own, where the TV gives no icon (never a blank one). */
    private TextView letterView(String name, int sp, float radiusDp) {
        String n = Prefs.clean(name);
        String first = n.isEmpty() ? "?" : new String(Character.toChars(n.codePointAt(0))).toUpperCase(Locale.ROOT);
        TextView t = ui.text(first, sp, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(ui.round(LETTER_COLOURS[Math.abs(n.hashCode() % LETTER_COLOURS.length)], radiusDp));
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return t;
    }

    /** 0.23-beta.18: what an entry is called on screen: its own name, the TV's, a known one, else its id; never blank. */
    private String label(String entry) {
        String id = Prefs.clean(idOf(entry)), name = Prefs.clean(nameOf(entry));
        if (name.isEmpty() || name.equals(id)) name = appName(id);
        if (name.isEmpty()) name = id.isEmpty() ? "App" : id;
        return name;
    }

    /** An empty pinned slot: tap to pick an app for it. */
    private View pinCard(int index) {
        LinearLayout t = ui.row();
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(ui.dp(16));
        g.setStroke(ui.dp(1.5f), ui.line, ui.dp(5), ui.dp(4));
        t.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ui.dark ? 0x33FFFFFF : 0x22000000), g, ui.round(Color.WHITE, 16)));
        t.setGravity(Gravity.CENTER);
        t.addView(ui.icon(Icons.PLUS, ui.text2, false, 18));
        TextView n = ui.text("Pin an app", 14, ui.text2, true);
        n.setPadding(ui.dp(8), 0, 0, 0);
        t.addView(n);
        t.setClickable(true);
        t.setOnClickListener(v -> { tick(); showAllApps(index); });
        return t;
    }

    private void roundClip(View v, float r) {
        v.setClipToOutline(true);
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View x, android.graphics.Outline o) { o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), ui.dp(r)); }
        });
    }

    private final java.util.HashMap<String, Integer> tints = new java.util.HashMap<>();

    /** The icon's average colour, brightened a little so the glow shows on a dark card. */
    private static int averageColour(Bitmap b) {
        try {
            Bitmap one = Bitmap.createScaledBitmap(b, 1, 1, true);
            int c = one.getPixel(0, 0);
            float[] hsv = new float[3];
            Color.colorToHSV(c, hsv);
            hsv[2] = Math.max(hsv[2], 0.75f);
            return Color.HSVToColor(hsv);
        } catch (RuntimeException e) {
            return 0xFF3B6EF0;
        }
    }

    /** "just now", "12 min ago", "3 h ago", "2 days ago"; "" when not known. */
    private static String ago(long at) {
        if (at <= 0) return "";
        long m = (System.currentTimeMillis() - at) / 60_000;
        if (m < 1) return "just now";
        if (m < 60) return m + " min ago";
        if (m < 60 * 24) return (m / 60) + " h ago";
        long d = m / (60 * 24);
        return d == 1 ? "yesterday" : d + " days ago";
    }

    /** A tile's name, or for an input still called "HDMI n", the TV's own name for it. */
    private String displayName(String entry) {
        String id = idOf(entry), name = nameOf(entry);
        if (id.startsWith("input:") && name.replace(" ", "").equalsIgnoreCase("HDMI" + id.substring(6))) {
            try { String n = tv.inputName(Integer.parseInt(id.substring(6))); if (!n.isEmpty()) return n; } catch (NumberFormatException ignored) {}
        }
        return id.startsWith("input:") && !Prefs.clean(name).isEmpty() ? name : label(entry);
    }

    private TextView chip(String label, boolean strong, View.OnClickListener l) {
        TextView c = ui.text(label, 13, strong ? ui.accentText : ui.text, true);
        c.setGravity(Gravity.CENTER);
        c.setPadding(ui.dp(16), 0, ui.dp(16), 0);
        c.setBackground(ui.pressable(strong ? ui.accent : ui.surface, 14));
        c.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, ui.dp(38));
        lp.setMargins(0, 0, ui.dp(8), 0);
        c.setLayoutParams(lp);
        return c;
    }

    /** A tile: the app's own icon on the left (a screen or a game controller for the inputs), its name on the right. */
    private View tileView(String entry, int index, boolean quick) {
        String id = idOf(entry), name = nameOf(entry);
        // 0.23-beta.12: an app saved without a name (the TV's list had none): the TV's name for it, a known one, or its id.
        name = cleanName(name);
        if (!id.isEmpty() && !id.startsWith("input:") && (name.isEmpty() || name.equals(id))) {
            name = appName(id);
        }
        if (name.isEmpty()) name = id.isEmpty() ? "App" : id;
        // An input still called "HDMI n": the TV's own name for it, where it has one (a console's, over HDMI-CEC).
        if (id.startsWith("input:") && name.replace(" ", "").equalsIgnoreCase("HDMI" + id.substring(6))) {
            try { String n = tv.inputName(Integer.parseInt(id.substring(6))); if (!n.isEmpty()) name = n; } catch (NumberFormatException ignored) {}
        }
        if (quick && !id.isEmpty()) {   // 0.23-beta.7: a name of your own for this top tile
            String own = prefs.tileName(index, id);
            if (!own.isEmpty()) name = own;
        }
        boolean current = !nowOnTv.isEmpty() && nowOnTv.equals(id);
        LinearLayout t = ui.row();
        t.setBackground(current ? rippleOutlined(ui.accentSoft, ui.accent) : rippleOutlined(ui.surface, ui.line));
        t.setPadding(ui.dp(quick ? 8 : 12), 0, ui.dp(8), 0);
        FrameLayout ib = new FrameLayout(this);
        boolean console = id.equals("input:4") || name.toLowerCase(Locale.ROOT).matches(".*(ps[345]|playstation|xbox|nintendo|switch).*");
        int boxColor = console ? 0xFF0A4FBF : id.startsWith("input:") ? 0xFF48484F : 0x00000000;
        int box = quick ? 32 : 44;
        ImageView img = new ImageView(this);
        if (!quick) {
            // 0.23: pinned cards are all alike: the icon (or the input's sign) in the theme's own rounded square.
            ib.setBackground(ui.round(ui.surface2, 13));
            if (id.startsWith("input:")) {
                img.setImageDrawable(Icons.of(console ? Icons.GAMEPAD : Icons.MONITOR, ui.text, false));
                ib.addView(img, new FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER));
            } else {
                TextView letter = letterView(name, 18, 13);   // 0.23-beta.18: never a blank play icon
                ib.addView(letter, new FrameLayout.LayoutParams(-1, -1));
                loadIcon(id, bmp -> {
                    ib.removeView(letter);
                    if (img.getParent() == null) ib.addView(img, new FrameLayout.LayoutParams(ui.dp(32), ui.dp(32), Gravity.CENTER));
                    img.setImageDrawable(new BitmapDrawable(getResources(), bmp));
                    img.setLayoutParams(new FrameLayout.LayoutParams(ui.dp(32), ui.dp(32), Gravity.CENTER));
                    roundClip(img, 9);
                });
            }
        } else if (id.isEmpty()) {
            ib.setBackground(ui.round(ui.surface2, 10));
            img.setImageDrawable(Icons.of(Icons.PLUS, ui.text2, false));
            ib.addView(img, new FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER));
            name = "Add";
        } else if (id.startsWith("input:")) {
            ib.setBackground(ui.round(boxColor, quick ? 10 : 12));
            img.setImageDrawable(Icons.of(console ? Icons.GAMEPAD : Icons.MONITOR, Color.WHITE, false));
            ib.addView(img, new FrameLayout.LayoutParams(ui.dp(quick ? 18 : 24), ui.dp(quick ? 18 : 24), Gravity.CENTER));
        } else {
            TextView letter = letterView(name, 14, 10);   // 0.23-beta.18
            ib.addView(letter, new FrameLayout.LayoutParams(-1, -1));
            loadIcon(id, bmp -> {
                ib.removeView(letter);
                if (img.getParent() == null) ib.addView(img);
                ib.setBackground(null);
                img.setImageDrawable(new BitmapDrawable(getResources(), bmp));
                img.setLayoutParams(new FrameLayout.LayoutParams(ui.dp(box), ui.dp(box), Gravity.CENTER));
                img.setClipToOutline(true);
                img.setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), ui.dp(quick ? 10 : 12)); }
                });
            });
        }
        t.addView(ib, new LinearLayout.LayoutParams(ui.dp(box), ui.dp(box)));
        LinearLayout names = ui.column();
        names.setPadding(ui.dp(quick ? 8 : 12), 0, 0, 0);
        TextView n = ui.text(name, quick ? 14 : 15, ui.text, true);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        names.addView(n);
        if (!quick) {
            String detail = current ? "On the TV now" : id.startsWith("input:") ? "HDMI " + id.substring(6) : "";
            if (!detail.isEmpty()) {
                TextView d = ui.text(detail, 12, ui.text3, false);
                d.setPadding(0, ui.dp(3), 0, 0);
                names.addView(d);
            }
        }
        t.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        t.setClickable(true);
        t.setContentDescription(name);
        t.setOnClickListener(v -> { tick(); if (id.isEmpty()) showAllApps(index); else open(entry); });
        t.setOnLongClickListener(v -> {
            tick();
            if (quick && !id.isEmpty()) tileMenu(index, id);
            else if (!quick && index >= 3) pinMenu(index, id);   // 0.23-beta.12: Change or Unpin
            else showAllApps(index);
            return true;
        });
        return t;
    }


    /** A name without invisible characters (zero-width, control) or edge spaces. */
    private static String cleanName(String n) {
        return Prefs.clean(n);   // 0.23-beta.18: also spaces of every kind (a no-break space drew a blank name)
    }

    /** An app's name: the TV's list, the remote's list of known apps, else its id. */
    private String appName(String id) {
        if (Tv.FREE_MY_TV.equals(id)) return "Free My TV";   // 0.23-beta.18: sideloaded, so often missing from the TV's list
        for (Tv.App a : tv.apps()) if (a.id.equals(id) && !cleanName(a.name).isEmpty()) return cleanName(a.name);
        for (String[] k : Tv.KNOWN_APPS) if (k[0].equals(id) || k.length > 2 && k[2].equals(id)) return k[1];
        return id;
    }

    /** 0.23-beta.12: holding a pinned tile: change it, or unpin it (an app that's gone from the TV, say). */
    private void pinMenu(int index, String id) {
        boolean gone = !tv.apps().isEmpty() && !id.startsWith("input:") && appName(id).equals(id);
        new AlertDialog.Builder(this).setTitle(gone ? "Not on the TV any more?" : null)
                .setItems(new String[]{"Change app", "Unpin"}, (d, which) -> {
                    if (which == 0) showAllApps(index);
                    else { prefs.tile(index, ""); refreshTiles(); toast("Unpinned"); }
                }).show();
    }

    /** 0.23-beta.7: holding a top tile: change it, rename it, or go back to the TV's own name. */
    private void tileMenu(int index, String id) {
        boolean own = !prefs.tileName(index, id).isEmpty();
        String[] items = own ? new String[]{"Change input or app", "Rename", "Use the TV's name"} : new String[]{"Change input or app", "Rename"};
        new AlertDialog.Builder(this).setItems(items, (d, which) -> {
            if (which == 0) showAllApps(index);
            else if (which == 1) renameTile(index, id);
            else { prefs.tileName(index, id, ""); refreshTiles(); Controls.refresh(this); }
        }).show();
    }

    private void renameTile(int index, String id) {
        EditText f = new EditText(this);
        String own = prefs.tileName(index, id);
        String entry = prefs.tiles().get(index);
        f.setText(own.isEmpty() ? displayName(entry) : own);
        f.setSelectAllOnFocus(true);
        f.setSingleLine(true);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0);
        box.addView(f);
        new AlertDialog.Builder(this).setTitle("Rename").setView(box)
                .setPositiveButton("Save", (d, w) -> { prefs.tileName(index, id, f.getText().toString()); refreshTiles(); Controls.refresh(this); })
                .setNegativeButton("Cancel", null).show();
        f.requestFocus();
    }

    private Drawable rippleOutlined(int fill, int stroke) {
        int ripple = ui.dark ? 0x33FFFFFF : 0x22000000;
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ripple), ui.outlined(fill, 16, stroke), ui.round(Color.WHITE, 16));
    }

    /** The TV's own icon for an app, once the TV has listed its apps; kept for this run. */
    private void loadIcon(String id, Tv.Callback<Bitmap> cb) {
        Bitmap cached = icons.get(id);
        if (cached != null) { cb.done(cached); return; }
        String path = null;
        for (Tv.App a : tv.apps()) if (a.id.equals(id)) { path = a.iconPath; break; }
        if (path == null || path.isEmpty()) { bundledIcon(id, cb); return; }
        tv.icon(path, bytes -> {
            Bitmap b = bytes == null ? null : BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (b == null) { bundledIcon(id, cb); return; }
            icons.put(id, b);
            cb.done(b);
        });
    }

    /**
     * 1.11: the app's logo kept in the remote, for when the TV doesn't hand over its own icon (its home-screen
     * channel often doesn't answer on the test TV (a Q80C)). From Free My TV's icons (Simple Icons, CC0, and Nuvio's own).
     */
    private void bundledIcon(String id, Tv.Callback<Bitmap> cb) {
        int res = 0;
        String i = id.toLowerCase(java.util.Locale.ROOT);
        if (i.contains("nuvio")) res = R.drawable.logo_nuvio;
        else if (i.contains("netflix") || i.equals("3201907018807")) res = R.drawable.logo_netflix;
        else if (i.contains("primevideo") || i.equals("3201910019365")) res = R.drawable.logo_prime;
        else if (i.contains("youtube") || i.contains("tizentube") || i.equals("111299001912")) res = R.drawable.logo_youtube;
        else if (i.contains("aria-video") || i.equals("3201807016597")) res = R.drawable.logo_appletv;
        else if (i.contains("spotify") || i.equals("3201606009684")) res = R.drawable.logo_spotify;
        else if (i.contains("plex")) res = R.drawable.logo_plex;
        else if (i.contains("crunchyroll") || i.equals("3202302030097")) res = R.drawable.logo_crunchyroll;
        else if (i.contains("hbomax") || i.contains(".max")) res = R.drawable.logo_max;
        if (res == 0) return;
        Bitmap b = BitmapFactory.decodeResource(getResources(), res);
        if (b == null) return;
        icons.put(id, b);
        cb.done(b);
    }

    /** Opens a tile or a recent entry: an input (HDMI) or an app (1.18: the same as the widget's and lock screen's). */
    private void open(String entry) {
        String id = idOf(entry);
        if (id.isEmpty()) return;
        // 1.0.1: inputs and apps go through IP Control, the local channel and the TV's server, none of which needs the
        // remote channel: a dropped or stale connection no longer refuses them (it said "not connected" with the TV on).
        withTvNow("open " + id, () -> {
            nowOnTv = id;
            if (id.startsWith("input:")) {
                Actions.openInput(this, id, this::toast);
                prefs.opened(entry);
            } else {
                Actions.open(this, entry, this::toast);
            }
            refreshTiles();
        });
    }

    private void goHome() {
        tick();
        withTvNow("Home", this::goHomeNow);   // 1.0.1: Free My TV opens over the TV's server; the key fallback is queued
    }

    private void goHomeNow() {
        if (!nowOnTv.isEmpty() && !nowOnTv.startsWith("input:")) {
            for (String e : prefs.recent()) if (idOf(e).equals(nowOnTv)) { prefs.lastApp(e); break; }
        }
        if (!tv.hasFmt()) {   // a TV without Free My TV: its own home
            tv.key("KEY_HOME");
            nowOnTv = "";
            h.postDelayed(this::refreshTiles, 300);
            return;
        }
        // 1.21: if Free My TV doesn't open, Samsung's home instead of a dead button.
        tv.launch(Tv.FREE_MY_TV, ok -> { if (!ok) { tv.key("KEY_HOME"); toast("Free My TV didn't open: Samsung's home instead"); } });
        nowOnTv = Tv.FREE_MY_TV;
        h.postDelayed(this::refreshTiles, 300);
    }

    // MARK: - All apps (also the tile picker)

    private void showAllApps(int forTile) {
        pickingTile = forTile;
        closePanel(allAppsPanel);
        LinearLayout p = ui.column();
        p.setBackgroundColor(ui.bg);
        p.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), 0);
        LinearLayout head = ui.row();
        FrameLayout back = circle(Icons.LEFT);
        back.setOnClickListener(v -> closePanel(allAppsPanel));
        head.addView(back, sq(44));
        TextView title = ui.text(forTile < 0 ? "All apps on the TV" : forTile < 3 ? "Top bar button " + (forTile + 1) : "Pin an app", 20, ui.text, true);
        title.setPadding(ui.dp(14), 0, 0, 0);
        head.addView(title);
        p.addView(head);
        EditText search = new EditText(this);
        search.setHint("Search apps");
        search.setSingleLine(true);
        search.setTextColor(ui.text);
        search.setHintTextColor(ui.text3);
        search.setBackground(ui.round(ui.surface, 14));
        search.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        p.addView(search, ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(46)), 0, 14, 0, 8));
        ScrollView sv = new ScrollView(this);
        LinearLayout list = ui.column();
        sv.addView(list);
        p.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        Runnable fill = () -> fillAppList(list, search.getText().toString(), forTile);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { fill.run(); }
        });
        fill.run();
        if (tv.connected()) tv.requestApps();
        allAppsPanel = p;
        root.addView(p, new FrameLayout.LayoutParams(-1, -1));
    }

    /** The TV's apps A to Z (and its inputs when picking a tile); forTile: the tile being picked, or -1 to open. */
    private void fillAppList(LinearLayout list, String q, int forTile) {
        if (list == null) return;
        list.removeAllViews();
        List<String[]> entries = new ArrayList<>();
        if (forTile >= 0) for (int i = 1; i <= 4; i++) entries.add(new String[]{"input:" + i, displayName("input:" + i + "|HDMI " + i)});
        for (Tv.App a : tv.apps()) if (!a.id.equals(Tv.FREE_MY_TV)) entries.add(new String[]{a.id, a.name});
        Collections.sort(entries, (a, b) -> a[1].compareToIgnoreCase(b[1]));
        String ql = q.trim().toLowerCase(Locale.ROOT);
        char letter = 0;
        for (String[] e : entries) {
            if (!ql.isEmpty() && !e[1].toLowerCase(Locale.ROOT).contains(ql)) continue;
            char first = e[1].isEmpty() ? '#' : Character.toUpperCase(e[1].charAt(0));
            if (first != letter && ql.isEmpty()) {
                letter = first;
                TextView l = ui.text(String.valueOf(first), 12, ui.text3, true);
                l.setPadding(ui.dp(6), ui.dp(14), 0, ui.dp(4));
                list.addView(l);
            }
            LinearLayout row = ui.row();
            row.setPadding(ui.dp(6), ui.dp(8), ui.dp(6), ui.dp(8));
            row.setBackground(ui.pressable(ui.bg, 12));
            FrameLayout ib = new FrameLayout(this);
            ib.setBackground(ui.round(ui.surface2, 11));
            ImageView img = new ImageView(this);
            boolean input = e[0].startsWith("input:");
            img.setImageDrawable(Icons.of(input ? Icons.MONITOR : Icons.APP, ui.text2, false));
            ib.addView(img, new FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER));
            if (!input) loadIcon(e[0], bmp -> {
                img.setImageDrawable(new BitmapDrawable(getResources(), bmp));
                img.setLayoutParams(new FrameLayout.LayoutParams(ui.dp(40), ui.dp(40), Gravity.CENTER));
            });
            row.addView(ib, sq(40));
            TextView n = ui.text(e[1], 16, ui.text, false);
            n.setPadding(ui.dp(14), 0, 0, 0);
            row.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
            row.setClickable(true);
            row.setOnClickListener(v -> {
                String entry = e[0] + "|" + e[1];
                if (forTile >= 0) {
                    prefs.tile(forTile, entry);
                    refreshTiles();
                    toast(forTile < 3 ? e[1] + " is now in the top bar" : e[1] + " is pinned");
                    closePanel(allAppsPanel);
                } else {
                    open(entry);
                    if (list != appsList) closePanel(allAppsPanel);
                }
            });
            list.addView(row);
        }
        if (list.getChildCount() == 0) {
            TextView none = ui.text(tv.connected() ? "Asking the TV for its apps…" : "Connect to the TV to see its apps.", 14, ui.text3, false);
            none.setPadding(ui.dp(6), ui.dp(20), 0, 0);
            list.addView(none);
        }
    }

    private void closePanel(View p) {
        if (p != null && p.getParent() != null) root.removeView(p);
        if (p == keyboardPanel) {
            keyboardPanel = null;
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
        }
        if (p == allAppsPanel) allAppsPanel = null;
        if (p == settingsPanel) settingsPanel = null;
        if (p == setupPanel) setupPanel = null;
        if (p == onboardPanel) onboardPanel = null;
    }

    // MARK: - Keyboard

    private void showKeyboard(String current, boolean fromTv) {
        typingFromTv = fromTv;
        if (keyboardPanel != null) {
            if (fromTv) hidTyping = false;   // the TV asked for text itself: its own text request, as before
            typed = current;
            settingText = true;
            keyboardField.setText(current);
            keyboardField.setSelection(keyboardField.getText().length());
            settingText = false;
            return;
        }
        LinearLayout p = ui.column();
        p.setBackgroundColor(ui.bg);
        p.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(10));
        p.setClickable(true);
        // 1.15: compact, so the mouse pad below gets most of the room above the phone's keyboard.
        LinearLayout head = ui.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(ui.text(fromTv ? "Typing on the TV" : "Keyboard", 18, ui.text, true), new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout close = circle(Icons.CLOSE);
        close.setOnClickListener(v -> closePanel(keyboardPanel));
        head.addView(close, sq(40));
        p.addView(head);

        LinearLayout box = ui.column();
        // 1.11: the TV's own keyboard open means its text route, which types the exact letters. Bluetooth typing goes
        // by the TV's keyboard layout (Arabic letters on the test TV for English keys).
        hidTyping = !fromTv && !tvImeOpen && hid.connected() && hid.keyboard();
        typed = current;
        keyboardField = new EditText(this);
        // The explanation is the field's placeholder now (1.14 had a paragraph above it).
        keyboardField.setHint(fromTv ? "Type here" : "Click the TV's search box, then type");
        keyboardField.setHintTextColor(ui.text3);
        keyboardField.setSingleLine(true);
        keyboardField.setTextColor(ui.text);
        keyboardField.setTextSize(16);
        keyboardField.setBackground(ui.round(ui.surface2, 14));
        keyboardField.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        keyboardField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        keyboardField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        keyboardField.setText(current);
        keyboardField.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                if (settingText) return;
                if (hidTyping && hid.connected() && !tvImeOpen) {
                    String now = s.toString();
                    if (Hid.typeable(now)) { typeDiff(now); return; }
                }
                h.removeCallbacks(sendText);
                h.postDelayed(sendText, 180);
            }
        });
        keyboardField.setOnEditorActionListener((v, action, ev) -> {
            if (hidTyping && hid.connected() && !tvImeOpen && Hid.typeable(keyboardField.getText().toString())) {
                hid.key(Hid.ENTER, false);
                closePanel(keyboardPanel);
                return true;
            }
            h.removeCallbacks(sendText);
            sendText.run();
            tv.textDone();
            closePanel(keyboardPanel);
            return true;
        });
        box.addView(keyboardField, new LinearLayout.LayoutParams(-1, ui.dp(50)));
        LinearLayout chips = ui.row();
        String clip = clipboardText();
        if (!clip.isEmpty() && clip.length() <= 80) {
            String shown = clip.length() > 24 ? clip.substring(0, 24) + "…" : clip;
            chips.addView(chip("Paste “" + shown + "”?", true, v -> setField(clip)));
        } else {
            chips.addView(chip("Paste", false, v -> setField(clipboardText())));
        }
        chips.addView(chip("Speak", false, v -> speak()));
        chips.addView(chip("Clear", false, v -> setField("")));
        box.addView(chips, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 6, 0, 0));
        p.addView(box, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 8, 0, 0));

        // 1.13: the mouse stays at hand while typing, in the space between the text and the phone's keyboard.
        if (hid.state() != Hid.State.UNSUPPORTED) {
            FrameLayout padBox = new FrameLayout(this);
            padBox.setBackground(ui.outlined(ui.dark ? 0xFF18181C : 0xFFFFFFFF, 22, ui.line));
            Views.MousePad kp = new Views.MousePad(this, ui, mouse);
            kp.speed = prefs.mouseSpeed();
            kp.holdNothing = prefs.holdNothing();
            kp.leftHanded = prefs.leftHanded();
            kp.hint = "Mouse: slide to move, tap to click";
            padBox.addView(kp, new FrameLayout.LayoutParams(-1, -1));
            p.addView(padBox, ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 8, 0, 0));
        }

        keyboardPanel = p;
        root.addView(p, new FrameLayout.LayoutParams(-1, -1));
        keyboardField.requestFocus();
        keyboardField.setSelection(keyboardField.getText().length());
        h.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.showSoftInput(keyboardField, InputMethodManager.SHOW_IMPLICIT);
        }, 150);
    }

    private final Runnable sendText = () -> { if (keyboardField != null) tv.text(keyboardField.getText().toString()); };

    /** Bluetooth typing: deletes what changed at the end and types the rest, so the TV's box follows the field. */
    private void typeDiff(String now) {
        int same = 0;
        while (same < typed.length() && same < now.length() && typed.charAt(same) == now.charAt(same)) same++;
        for (int i = same; i < typed.length(); i++) hid.key(Hid.BACKSPACE, false);
        hid.type(now.substring(same));
        typed = now;
    }

    private void setField(String s) {
        if (keyboardField == null) return;
        keyboardField.setText(s);
        keyboardField.setSelection(s.length());
    }

    private String clipboardText() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData d = cm.getPrimaryClip();
            if (d == null || d.getItemCount() == 0) return "";
            CharSequence t = d.getItemAt(0).coerceToText(this);
            return t == null ? "" : t.toString().trim();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private void speak() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Say what to search for");
        try { startActivityForResult(i, SPEECH); } catch (RuntimeException e) { toast("Voice typing isn't available on this phone"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == SPEECH && res == RESULT_OK && data != null) {
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) setField(r.get(0));
        }
    }

    // MARK: - Settings (the gear)

    /**
     * 1.12: Settings as grouped cards. Each row: a short name, one grey line under it where it helps, and on the
     * right a switch, the current value (tap for a short list) or an arrow.
     */
    private void showSettings() {
        closePanel(settingsPanel);
        LinearLayout panel = ui.column();
        panel.setBackgroundColor(ui.bg);
        panel.setClickable(true);
        LinearLayout head = ui.row();
        head.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(4));
        FrameLayout back = circle(Icons.LEFT);
        back.setOnClickListener(v -> closePanel(settingsPanel));
        head.addView(back, sq(44));
        TextView title = ui.text("Settings", 22, ui.text, true);
        title.setPadding(ui.dp(14), 0, 0, 0);
        head.addView(title);
        panel.addView(head);

        ScrollView sv = new ScrollView(this);
        settingsScroll = sv;
        LinearLayout p = ui.column();
        p.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(28));
        sv.addView(p);
        panel.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        lookCard(p);

        LinearLayout c = card(p, "TV");
        action(c, tv.tvName(), "Switch, add or remove a TV", null, () -> { closePanel(settingsPanel); showTvs(); });
        action(c, "Instant inputs", "Inputs switch straight through the TV's IP Remote", tv.hasIpControl() ? "Paired" : "Pair", this::pairIpControl);
        action(c, "Bluetooth mouse", "Pairing the phone with the TV, once", null, () -> { closePanel(settingsPanel); showPairingHelp(); });
        boolean ytLinked = Lounge.get(this).linked();   // 0.23-beta.18
        action(c, "YouTube link", ytLinked ? "Linked to " + (Lounge.get(this).screenName().isEmpty() ? "YouTube on the TV" : Lounge.get(this).screenName())
                : "Not linked: see what YouTube plays, and seek it", ytLinked ? "Unlink" : "Link", () -> {
            if (Lounge.get(this).linked()) {
                new AlertDialog.Builder(this).setTitle("Unlink YouTube?")
                        .setMessage("Playing goes back to the skip slider for YouTube. You can link again any time.")
                        .setPositiveButton("Unlink", (dl, w) -> { Lounge.get(this).unlink(); ytNow = null; closePanel(settingsPanel); updateNowCard(); toast("YouTube unlinked"); })
                        .setNegativeButton("Cancel", null).show();
            } else {
                closePanel(settingsPanel);
                ytEntering = true;
                showTab("playing");
                updateYtPrompt();
            }
        });
        action(c, "TV settings", "Opens them on the TV", null, () -> { tv.key("KEY_MENU"); closePanel(settingsPanel); });
        String am = prefs.afterOn();   // 1.0
        pick(c, "After turning on", "What opens once the remote turns the TV on (never over an app you opened)",
                new String[]{"Free My TV", "Last app used", "Samsung home"}, new int[]{0, 1, 2},
                "last".equals(am) ? 1 : "home".equals(am) ? 2 : 0, v -> prefs.afterOn(v == 1 ? "last" : v == 2 ? "home" : "fmt"));
        resetRow(c, "TV", "afterOn");

        c = card(p, "Remote mode");
        hint(c, "The toggle at the top switches these on together.");
        toggle(c, "Back gesture", "The phone's back gesture presses Back on the TV", prefs.backGesture(), on -> prefs.set("backGesture", on));
        toggle(c, "Volume buttons", "The phone's buttons change the TV's volume", prefs.volumeKeys(), on -> prefs.set("volumeKeys", on));
        pick(c, "Stay connected", "In the background, after leaving the app",
                new String[]{"15 min", "30 min", "1 hour", "2 hours"}, new int[]{15, 30, 60, 120}, prefs.keepConnectedMin(),
                v -> prefs.keepConnectedMin(v));
        pick(c, "Keep the screen on", "After the last touch",
                new String[]{"Off", "5 min", "10 min", "30 min"}, new int[]{0, 5, 10, 30},
                prefs.screenOn() ? prefs.screenMinutes() : 0, v -> {
                    prefs.set("screenOn", v > 0);
                    if (v > 0) prefs.screenMinutes(v);
                    updateRemoteMode();
                });
        resetRow(c, "Remote mode", "backGesture", "volumeKeys", "keepConnectedMin", "screenOn", "screenMinutes");

        c = card(p, "Buttons and volume");
        pick(c, "Volume step", "Each press of − + or the phone's buttons",
                new String[]{"1", "2", "5", "10"}, new int[]{1, 2, 5, 10}, prefs.volumeStep(), v -> prefs.volumeStep(v));
        pick(c, "Hold Home", "For Samsung's own home",
                new String[]{"2 s", "3 s", "5 s"}, new int[]{2000, 3000, 5000}, prefs.homeHoldMs(), v -> { prefs.homeHoldMs(v); rebuildSoon(); });
        toggle(c, "Vibration", null, prefs.vibration(), on -> prefs.set("vibration", on));
        toggle(c, "Left-handed", "Back and the scroll strip on the left", prefs.leftHanded(), on -> { prefs.set("leftHanded", on); rebuildSoon(); });
        toggle(c, "Pause on calls", "Pauses the TV when the phone rings", prefs.pauseOnCall(), on -> {
            prefs.set("pauseOnCall", on);
            if (on) askCallPermissions();
        });
        resetRow(c, "Buttons and volume", "volumeStep", "homeHoldMs", "vibration", "leftHanded", "pauseOnCall");

        c = card(p, "Touchpad, mouse and pointing");
        String[] speeds = {"Slow", "Normal", "Fast"};
        int[] speedValues = {1, 2, 3};
        pick(c, "Touchpad speed", null, speeds, speedValues, prefs.touchSpeed(), v -> { prefs.touchSpeed(v); touchpad.speed = v; });
        pick(c, "Mouse speed", null, speeds, speedValues, prefs.mouseSpeed(), v -> { prefs.mouseSpeed(v); mousePad.speed = v; });
        // 0.23-beta.6: Point mode turns a fixed angle into the screen's width (30°, or what calibration found).
        action(c, "Calibrate pointing", "Point at the TV's left edge, then its right", Math.round(prefs.pointSpanDeg()) + "°", this::calibratePointing);
        action(c, "Reset calibration", "Back to the standard 30° across the TV", null, () -> {   // 0.23-beta.19
            prefs.reset("pointSpanDeg");
            tv.log("Point mode: calibration reset to 30°");
            toast("Calibration reset: 30° across the TV");
            showSettings();
        });
        pick(c, "Point sensitivity", "After calibration", new String[]{"60%", "80%", "100%", "125%", "150%"},
                new int[]{60, 80, 100, 125, 150}, prefs.pointSensitivity(), v -> prefs.pointSensitivity(v));
        pick(c, "Steadiness", "Point mode: how much hand shake is ignored", new String[]{"Low", "Medium", "High"},
                new int[]{1, 2, 3}, prefs.steadiness(), v -> prefs.steadiness(v));
        toggle(c, "Recentre on touch", "Point mode: the pointer starts in the middle", prefs.recentreOnTouch(), on -> prefs.set("recentreOnTouch", on));
        toggle(c, "Mini touchpad", "Above the volume on Playing and Apps", prefs.miniPad(), on -> { prefs.set("miniPad", on); rebuildLook(); });
        pick(c, "Holding still", "On the mouse pad, 1 s (Mouse mode only)",
                new String[]{"Holds OK", "Drags", "Nothing"}, new int[]{1, 0, 2},
                prefs.holdNothing() ? 2 : prefs.mouseHoldOk() ? 1 : 0, v -> {
                    prefs.set("holdNothing", v == 2);
                    if (v != 2) prefs.set("mouseHoldOk", v == 1);
                    mousePad.holdNothing = v == 2;
                });
        toggle(c, "Invert scrolling", null, prefs.invertScroll(), on -> { prefs.set("invertScroll", on); updateInvertButton(); });
        toggle(c, "Edge scroll", "Cursor kept at the screen's edge scrolls", prefs.edgeScroll(), on -> prefs.set("edgeScroll", on));
        toggle(c, "Switch by itself", "Mouse for Free My TV, Nuvio, the browser", prefs.autoMouse(), on -> { prefs.set("autoMouse", on); autoApp = ""; });
        toggle(c, "Bluetooth keyboard", "Off: typing goes through the TV's own keyboard, in any language",
                hid.keyboard(), on -> hid.keyboard(on, btPermitted()));
        resetRow(c, "Touchpad, mouse and pointing", "touchSpeed", "mouseSpeed", "pointSpanDeg", "pointSensitivity", "steadiness", "recentreOnTouch", "miniPad", "holdNothing", "mouseHoldOk", "invertScroll", "edgeScroll", "autoMouse");

        c = card(p, "On the phone");
        toggle(c, "Lock-screen controls", "Volume, play and Home while the TV is on; sources when pulled down",
                prefs.lockControls(), on -> {
                    prefs.set("lockControls", on);
                    if (!on) Controls.hide(this);
                    else if (!Controls.allowed(this) && Build.VERSION.SDK_INT >= 33)
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFY);
                });
        action(c, "Quick Settings tile", "Opens the remote from the pull-down panel", "Add", this::addTile);


        c = card(p, "Help");
        action(c, "Replay tour", "The short tour of the remote", null, () -> { closePanel(settingsPanel); startTour(); });
        action(c, "Connection log", "What happened with the TV: errors and the main events", null, () -> {
            TextView t = ui.text(tv.logText().isEmpty() ? "Nothing yet." : tv.logText(), 11, ui.text2, false);
            t.setTypeface(Typeface.MONOSPACE);
            t.setTextIsSelectable(true);
            t.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
            ScrollView sc = new ScrollView(this);
            sc.addView(t);
            new AlertDialog.Builder(this).setTitle("Connection log").setView(sc).setPositiveButton("Close", null).show();
        });
        TextView ver = ui.text("Tizen Remote " + version(), 12, ui.text3, false);
        ver.setGravity(Gravity.CENTER);
        ver.setPadding(0, ui.dp(20), 0, ui.dp(8));
        int[] taps = {0};
        ver.setOnClickListener(v -> {   // 0.23-beta.19: ten taps, as Android's developer options, for a factory reset
            taps[0]++;
            if (taps[0] >= 10) { taps[0] = 0; confirmFactoryReset(); }
            else if (taps[0] >= 5) toast((10 - taps[0]) + (10 - taps[0] == 1 ? " tap" : " taps") + " away from a factory reset");
        });
        p.addView(ver, new LinearLayout.LayoutParams(-1, -2));

        settingsPanel = panel;
        root.addView(panel, new FrameLayout.LayoutParams(-1, -1));
    }

    /** A titled group: the small grey title, then a rounded card the rows go in. */
    private LinearLayout card(LinearLayout p, String title) {
        TextView t = ui.text(title, 13, ui.text3, true);
        t.setPadding(ui.dp(6), ui.dp(22), 0, ui.dp(8));
        p.addView(t);
        LinearLayout c = ui.column();
        c.setBackground(ui.round(ui.surface, 18));
        c.setPadding(ui.dp(16), ui.dp(4), ui.dp(12), ui.dp(4));
        p.addView(c, new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    private void hint(LinearLayout c, String s) {
        TextView t = ui.text(s, 12, ui.text3, false);
        t.setPadding(0, ui.dp(10), 0, ui.dp(2));
        c.addView(t);
    }

    /** One row: name and grey line on the left, whatever goes on the right; a thin line above all but the first. */
    private LinearLayout settingRow(LinearLayout c, String name, String sub) {
        if (c.getChildCount() > 0 && !(c.getChildCount() == 1 && c.getChildAt(0) instanceof TextView)) {
            View line = new View(this);
            line.setBackgroundColor(ui.line);
            c.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, ui.dp(0.6f))));
        }
        LinearLayout r = ui.row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(ui.dp(56));
        r.setPadding(0, ui.dp(8), 0, ui.dp(8));
        LinearLayout names = ui.column();
        names.addView(ui.text(name, 15, ui.text, false));
        if (sub != null) {
            TextView st = ui.text(sub, 12, ui.text3, false);
            st.setPadding(0, ui.dp(2), 0, 0);
            names.addView(st);
        }
        r.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(r);
        return r;
    }

    interface Bool { void set(boolean on); }
    interface Int { void set(int v); }

    private void toggle(LinearLayout c, String name, String sub, boolean on, Bool b) {
        LinearLayout r = settingRow(c, name, sub);
        Switch s = new Switch(this);
        accentSwitch(s);
        s.setChecked(on);
        s.setOnCheckedChangeListener((v, ch) -> b.set(ch));
        r.addView(s);
        r.setOnClickListener(v -> s.toggle());
    }

    /** A choice: shows the current value; a tap opens the short list. */
    private void pick(LinearLayout c, String name, String sub, String[] names, int[] values, int current, Int set) {
        LinearLayout r = settingRow(c, name, sub);
        int at = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == current) at = i;
        TextView val = ui.text(names[at], 14, ui.accent, true);
        val.setPadding(ui.dp(10), 0, ui.dp(4), 0);
        r.addView(val);
        r.addView(ui.icon(Icons.CHEVRON, ui.text3, false, 14));
        int[] chosen = {at};
        r.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(name)
                .setSingleChoiceItems(names, chosen[0], (d, which) -> {
                    chosen[0] = which;
                    val.setText(names[which]);
                    set.set(values[which]);
                    tick();
                    d.dismiss();
                }).show());
    }

    /** Opens something: an optional value on the right, then the arrow. */
    private void action(LinearLayout c, String name, String sub, String value, Runnable run) {
        LinearLayout r = settingRow(c, name, sub);
        if (value != null) {
            TextView val = ui.text(value, 14, ui.accent, true);
            val.setPadding(ui.dp(10), 0, ui.dp(4), 0);
            r.addView(val);
        }
        r.addView(ui.icon(Icons.CHEVRON, ui.text3, false, 14));
        r.setOnClickListener(v -> run.run());
    }

    private void rebuildSoon() { h.postDelayed(() -> { closePanel(settingsPanel); build(); }, 150); }

    /** 0.23: rebuilds in the new look and opens Settings again where it was. */
    private void rebuildLook() {
        h.postDelayed(() -> {
            int y = settingsScroll != null ? settingsScroll.getScrollY() : 0;
            closePanel(settingsPanel);
            moreSheet = null;
            build();
            showSettings();
            if (settingsScroll != null) settingsScroll.post(() -> settingsScroll.scrollTo(0, y));
        }, 120);
    }

    private ScrollView settingsScroll;

    /** Switches in the accent colour. */
    private void accentSwitch(Switch s) {
        int[][] st = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new android.content.res.ColorStateList(st, new int[]{Color.WHITE, ui.dark ? 0xFF8E8E93 : 0xFFFFFFFF}));
        s.setTrackTintList(new android.content.res.ColorStateList(st, new int[]{ui.accent, ui.dark ? 0xFF48484F : 0xFFC7C7CC}));
        s.setTrackTintMode(android.graphics.PorterDuff.Mode.SRC_IN);   // 0.23-beta.13: the track's full colour, not faded
    }

    /**
     * 0.23, Look: Light, Dark or Black; black while Remote mode is on; following the phone; the accent colour (or the
     * wallpaper's, Android 12+), with a small live preview.
     */
    private void lookCard(LinearLayout p) {
        LinearLayout c = card(p, "Look");
        String th = prefs.theme();
        pick(c, "Theme", prefs.followPhone() ? "When the phone is dark (light when it's light)" : null,
                new String[]{"Light", "Dark", "Black"}, new int[]{0, 1, 2},
                "light".equals(th) ? 0 : "black".equals(th) ? 2 : 1,
                v -> { prefs.theme(v == 0 ? "light" : v == 2 ? "black" : "dark"); rebuildLook(); });
        toggle(c, "Black while Remote mode is on", "Pure black, for the phone held in the dark", prefs.blackInRemoteMode(),
                on -> { prefs.set("blackInRemote", on); rebuildLook(); });
        toggle(c, "Follow the phone", "Light or dark with the phone's own setting", prefs.followPhone(),
                on -> { prefs.set("followPhone", on); rebuildLook(); });
        toggle(c, "Show shortcut tiles", "The row of three at the top (inputs and apps)", prefs.getBool("showTiles", true),
                on -> { prefs.set("showTiles", on); rebuildLook(); });   // 0.23-beta.19
        resetRow(c, "Look", "theme", "accent", "blackInRemote", "followPhone", "showTiles");

        settingRow(c, "Accent colour", "Home, switches and highlights");
        LinearLayout dots = ui.row();
        dots.setPadding(0, ui.dp(2), 0, ui.dp(12));
        int chosen = prefs.accent();
        for (int i = 0; i < Ui.ACCENTS.length; i++) dots.addView(accentDot(Ui.ACCENTS[i], Ui.ACCENT_NAMES[i], chosen == Ui.ACCENTS[i]),
                ui.margins(sq(30), i == 0 ? 0 : 8, 0, 0, 0));
        if (Build.VERSION.SDK_INT >= 31) {
            TextView wp = ui.text("Match my wallpaper", 12, chosen == 0 ? Color.WHITE : ui.text2, true);
            wp.setGravity(Gravity.CENTER);
            wp.setPadding(ui.dp(12), 0, ui.dp(12), 0);
            wp.setBackground(ui.pressable(chosen == 0 ? Ui.wallpaperAccent(this) : ui.surface2, 15));
            wp.setOnClickListener(v -> { prefs.accent(0); tick(); rebuildLook(); });
            dots.addView(wp, ui.margins(new LinearLayout.LayoutParams(-2, ui.dp(30)), 10, 0, 0, 0));
        }
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(dots);
        c.addView(hs);

        // The preview: Home, a highlighted tile and a switch, as they look now.
        LinearLayout prev = ui.row();
        prev.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        prev.setBackground(ui.round(ui.bg, 14));
        LinearLayout home = ui.row();
        home.setGravity(Gravity.CENTER);
        home.setBackground(ui.round(ui.accent, 14));
        home.addView(ui.icon(Icons.HOME, Color.WHITE, false, 16));
        TextView ht = ui.text("Home", 12, Color.WHITE, true);
        ht.setPadding(ui.dp(6), 0, 0, 0);
        home.addView(ht);
        prev.addView(home, new LinearLayout.LayoutParams(0, ui.dp(40), 1));
        TextView tile = ui.text("On the TV", 12, ui.text, true);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(ui.outlined(ui.accentSoft, 12, ui.accent));
        prev.addView(tile, ui.margins(new LinearLayout.LayoutParams(0, ui.dp(40), 1), 8, 0, 8, 0));
        Switch sw = new Switch(this);
        accentSwitch(sw);
        sw.setChecked(true);
        sw.setClickable(false);
        prev.addView(sw);
        c.addView(prev, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 0, 0, 12));
    }

    private View accentDot(int colour, String name, boolean on) {
        FrameLayout f = new FrameLayout(this);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(colour);
        if (on) g.setStroke(ui.dp(3), ui.text);
        f.setBackground(g);
        if (on) f.addView(ui.icon(Icons.CHECK, Color.WHITE, false, 14), new FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER));
        f.setClickable(true);
        f.setContentDescription(name + (on ? ", chosen" : ""));
        f.setOnClickListener(v -> { prefs.accent(colour); tick(); rebuildLook(); });
        return f;
    }

    /** 0.23-beta.19: a "Reset" row at the end of a Settings card: those settings back to how they came. */
    private void resetRow(LinearLayout c, String section, String... keys) {
        TextView r = ui.text("Reset " + section.toLowerCase(Locale.ROOT) + " to default", 13, ui.accent, true);
        r.setPadding(0, ui.dp(10), 0, ui.dp(6));
        r.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Reset " + section + "?")
                .setMessage("These settings go back to how they came. Nothing else changes.")
                .setPositiveButton("Reset", (d, w) -> {
                    prefs.reset(keys);
                    tick();
                    toast(section + ": back to default");
                    rebuildLook();
                    showSettings();
                }).setNegativeButton("Cancel", null).show());
        c.addView(r);
    }

    private void confirmFactoryReset() {
        new AlertDialog.Builder(this).setTitle("Reset the app to factory defaults?")
                .setMessage("Every setting, pinned app, recent app, the pointing calibration, the YouTube link and the saved "
                        + "TVs go. The app starts again at its first screen, and the TV will ask you to allow the phone again.")
                .setPositiveButton("Reset", (d, w) -> factoryReset())
                .setNegativeButton("Cancel", null).show();
    }

    /** Everything this app keeps, cleared; then it starts again from the first-run screen. */
    private void factoryReset() {
        try { prefs.remoteMode(false); LinkService.stop(this); } catch (RuntimeException ignored) {}
        try { Controls.hide(this); } catch (RuntimeException ignored) {}
        try { Lounge.get(this).unlink(); } catch (RuntimeException ignored) {}
        try { hid.stop(); } catch (RuntimeException ignored) {}
        try { tv.disconnect(); } catch (RuntimeException ignored) {}
        try { cancelSleep(); } catch (RuntimeException ignored) {}
        java.io.File dir = new java.io.File(getApplicationInfo().dataDir, "shared_prefs");
        String[] files = dir.list();
        if (files != null) for (String f : files) {
            if (!f.endsWith(".xml")) continue;
            getSharedPreferences(f.substring(0, f.length() - 4), MODE_PRIVATE).edit().clear().commit();
        }
        deleteTree(getCacheDir());
        deleteTree(getFilesDir());
        Intent i = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(this, 9, i, android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_CANCEL_CURRENT);
            android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
            if (am != null) am.set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 400, pi);
        }
        finishAffinity();
        // The singletons (the TV connection, the YouTube link) hold the old state in memory: a fresh process.
        h.postDelayed(() -> { android.os.Process.killProcess(android.os.Process.myPid()); }, 200);
    }

    private static void deleteTree(java.io.File f) {
        if (f == null || !f.exists()) return;
        java.io.File[] in = f.listFiles();
        if (in != null) for (java.io.File c : in) { if (c.isDirectory()) deleteTree(c); c.delete(); }
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }


    private void askCallPermissions() {
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.READ_PHONE_STATE);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), PERMISSIONS);
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        if (req == BLUETOOTH) {
            if (btPermitted()) hid.start(true);
            else toast("Without “Nearby devices”, the phone can't be the TV's mouse");
            updateMouseCover();
            return;
        }
        if (req != PERMISSIONS) return;
        for (int i = 0; i < perms.length; i++) {
            if (perms[i].equals(Manifest.permission.READ_PHONE_STATE) && results[i] != PackageManager.PERMISSION_GRANTED) {
                prefs.set("pauseOnCall", false);
                toast("Without phone access, the TV can't pause for calls");
            }
        }
    }

    // MARK: - Remote mode

    private void updateRemoteMode() {
        boolean on = prefs.remoteMode();
        if (modeButton != null) {
            modeButton.setBackground(ui.pressable(on ? ui.accent : ui.surface, 22));
            ((Icons.IconDrawable) modeIcon.getDrawable()).setColor(on ? Color.WHITE : ui.text);
        }
        keepScreen(on && prefs.screenOn());
        // 0.23-beta.6: Remote mode keeps the remote connected in the background (started while the app is on screen).
        // 0.23-beta.19: started or stopped once the taps settle, from the setting as it is then.
        h.removeCallbacks(applyLink);
        h.postDelayed(applyLink, 400);
    }

    private final Runnable applyLink = () -> {
        boolean on = prefs.remoteMode();
        if (on && !tv.host().isEmpty() && this.isResumed) LinkService.start(this);
        else if (!on) LinkService.stop(this);
    };

    private final Runnable screenTimeout = () -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

    private void keepScreen(boolean on) {
        h.removeCallbacks(screenTimeout);
        if (on && tv.state() != Tv.State.OFF) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            h.postDelayed(screenTimeout, prefs.screenMinutes() * 60_000L);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && prefs.remoteMode() && prefs.screenOn()) keepScreen(true);
        return super.dispatchTouchEvent(e);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if ((k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN) && prefs.remoteMode() && prefs.volumeKeys() && tv.state() != Tv.State.OFF && !tv.host().isEmpty()) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) stepVolume(k == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public void onBackPressed() {
        if (tourView != null) { endTour(); return; }
        if (keyboardPanel != null) { closePanel(keyboardPanel); return; }
        if (moreSheet != null && settingsPanel == null && allAppsPanel == null) { closeMoreSheet(); return; }
        if (allAppsPanel != null) { closePanel(allAppsPanel); return; }
        if (settingsPanel != null) { closePanel(settingsPanel); return; }
        if (onboardPanel != null) { onboardSkip.run(); return; }
        if (setupPanel != null && tv.paired()) { closePanel(setupPanel); return; }
        if (setupPanel != null && addingFrom != null) {   // adding a TV, given up: back to the one before
            String back = addingFrom, added = tv.slot();
            addingFrom = null;
            closePanel(setupPanel);
            tv.removeSlot(added);
            switchTo(back);
            return;
        }
        if (prefs.remoteMode() && prefs.backGesture() && tv.connected()) { tv.key("KEY_RETURN"); tick(); return; }
        super.onBackPressed();
    }

    // MARK: - Power, wake and the sleep timer

    /**
     * 1.0: turning the TV on, with each step in the header ("Waking the TV…", "Turning on…", "Opening Free My TV…") and a
     * line across the top. As soon as the TV has been sent Power, what Settings > After turning on picks (Free My TV by
     * default) is asked for every 0.5 s until it's in front; see OpenPlan for when it's left alone.
     */
    private void wakeUp() {
        // IP Control's power-on alongside the network wake (0.23-beta.18: Bluetooth wake removed; it never woke the TV).
        tv.ipControlPowerOn(ok -> {});
        cancelOpenPlan(null);
        planTried = false;
        wakeFailed = false;
        if (tv.macs().isEmpty()) {
            tv.log("Wake: no MAC address saved for this TV yet (the network wake needs one)");
            toast("Turn the TV on once with its remote, so the phone learns its address for waking it.");
            wakeProgress("Waiting for the TV…", 0.2f);
            tv.waitForOn(15_000, ok -> {
                if (!ok) { wakeDone(false); return; }
                startOpenPlan();
                if (openPlan != null) openPlan.on();
                else wakeDone(true);
                tv.connect();
            });
            return;
        }
        wakeProgress("Waking the TV…", 0.2f);
        h.removeCallbacks(wakeHint);
        h.postDelayed(wakeHint, 30_000);   // 0.23-beta.12: a hint if nothing has answered (30 s, of the 60 s window)
        tv.wake(step -> {
            if (step == 1) { wakeProgress("Turning on…", 0.45f); startOpenPlan(); }
        }, ok -> {
            h.removeCallbacks(wakeHint);
            if (!ok) { cancelOpenPlan(null); wakeDone(false); return; }
            if (openPlan == null) startOpenPlan();   // on without a Power key (a wake packet did it)
            if (openPlan != null) openPlan.on();
            else wakeDone(true);
            tv.connect();
        });
    }

    // MARK: - 1.0: power-on progress in the header

    private String wakeText;
    private boolean wakeFailed;
    private ProgressLine topLine, subLine;

    /** text null: the steps are over (the header goes back to "On the TV: …"). */
    private void wakeProgress(String text, float f) {
        if (wakeText == null && text != null) { if (topLine != null) topLine.reset(); if (subLine != null) subLine.reset(); }   // a new run
        wakeText = text;
        for (ProgressLine l : new ProgressLine[]{topLine, subLine}) {
            if (l == null) continue;
            l.setVisibility(text == null || wakeFailed ? View.GONE : View.VISIBLE);
            if (text != null) l.to(f);
        }
        if (powerButton instanceof Views.HoldFrame) ((Views.HoldFrame) powerButton).busy(text != null && !wakeFailed);
        updateSub();
    }

    private void wakeDone(boolean ok) {
        if (ok) {
            wakeFailed = false;
            wakeProgress(null, -1);
            toast("TV is on");
        } else {
            wakeFailed = true;
            wakeProgress("Couldn't wake the TV · Try again", -1);
            toast("The TV didn't wake up. Check “Power On with Mobile” is on in the TV's settings.");
        }
    }

    /** A thin line that fills to a fraction, smoothly, with a slow shimmer while it waits. */
    private final class ProgressLine extends View {
        private float f, shown;
        private final android.graphics.Paint track = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        ProgressLine() {
            super(MainActivity.this);
            track.setColor(ui.surface2);
            fill.setColor(ui.accent);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void to(float target) { f = Math.max(0f, Math.min(1f, target)); invalidate(); }

        void reset() { f = 0; shown = 0; }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float r = getHeight() / 2f;
            c.drawRoundRect(new android.graphics.RectF(0, 0, getWidth(), getHeight()), r, r, track);
            // Moves towards the target, and creeps on a little while a step takes time, so it never looks stuck.
            float goal = Math.min(0.97f, f + 0.08f);
            shown += (shown < f ? (f - shown) * 0.12f : (goal - shown) * 0.004f);
            c.drawRoundRect(new android.graphics.RectF(0, 0, getWidth() * shown, getHeight()), r, r, fill);
            if (getVisibility() == VISIBLE) postInvalidateOnAnimation();
        }
    }

    // MARK: - 1.0: opening Free My TV (or the last app) after turning on, never over an app you opened

    /**
     * Started once per Power tap, when the TV has been sent Power (or says "on"). Every 0.5 s: done if the app is in
     * front (Autorun Last App may have opened it already: nothing is sent then); else asked for, again 2 s after an
     * accepted ask. Given up, and nothing opened, when: anything is pressed in this remote; one of the apps the remote
     * knows (the home bar's, the players, YouTube, recent and pinned apps) is in front; the TV's input changed since it
     * came on; 20 s have passed since "on" (35 s since the start). Never carried over to a later connection.
     */
    private final class OpenPlan {
        final String id, name;
        final long startedAt = SystemClockNow();
        long onAt, askedAt, checkedOthersAt;
        String inputAtOn;
        boolean over, checking;

        OpenPlan(String id, String name) { this.id = id; this.name = name; }

        void on() {
            if (over || onAt > 0) return;
            onAt = SystemClockNow();
            wakeProgress("Opening " + name + "…", 0.75f);
            tv.tvStates(st -> inputAtOn = st == null ? null : st.optString("inputSource", null));
        }

        final Runnable step = new Runnable() {
            @Override public void run() {
                if (over) return;
                long now = SystemClockNow();
                if (onAt > 0 && now - onAt > 20_000 || now - startedAt > 35_000) { end("gave up: " + name + " wasn't in front within 20 s", false); return; }
                h.postDelayed(this, 500);
                if (checking) return;
                checking = true;
                tv.visible(id, v -> {
                    checking = false;
                    if (over) return;
                    if (Boolean.TRUE.equals(v)) { end(name + " is in front" + (askedAt == 0 ? " (the TV opened it itself)" : ""), true); return; }
                    if (onAt > 0 && SystemClockNow() - checkedOthersAt > 1500) checkOthers();
                    if (SystemClockNow() - askedAt >= 2000) {
                        askedAt = SystemClockNow();
                        tv.launchQuick(id, ok -> {});
                    }
                });
            }
        };

        /** Another app in front, or another input: you chose something else, so it's left alone. */
        void checkOthers() {
            checkedOthersAt = SystemClockNow();
            List<String> others = new ArrayList<>();
            for (Tv.App a : tv.apps()) if (!a.id.equals(id) && !others.contains(a.id)) others.add(a.id);
            for (String[] pl : Prefs.PLAYERS) for (String x : pl) if (!x.equals(id) && !others.contains(x)) others.add(x);
            for (String y : YOUTUBE_IDS) if (!y.equals(id) && !others.contains(y)) others.add(y);
            for (String e : prefs.recent()) if (!idOf(e).equals(id) && !others.contains(idOf(e))) others.add(idOf(e));
            for (String t : prefs.tiles()) { String x = idOf(t); if (!x.isEmpty() && !x.startsWith("input:") && !x.equals(id) && !others.contains(x)) others.add(x); }
            tv.anyVisible(others, other -> {
                if (over || other == null || other.isEmpty()) return;
                nowOnTv = other;
                end("left alone: " + label(other + "|") + " is in front", true);
            });
            if (inputAtOn != null && tv.hasIpControl()) tv.tvStates(st -> {
                String in = st == null ? null : st.optString("inputSource", null);
                if (over || in == null || in.equals(inputAtOn)) return;
                end("left alone: the TV's input changed to " + in, true);
            });
        }

        void end(String why, boolean ok) {
            if (over) return;
            over = true;
            h.removeCallbacks(step);
            tv.log("After turning on: " + why);
            if (openPlan == this) openPlan = null;
            if (onAt > 0 || ok) wakeDone(true);
            else if (!tv.waking) wakeProgress(null, -1);
            checkNowOnTv(false);
        }
    }

    private OpenPlan openPlan;

    /** What Settings > After turning on asks for: "fmt" (when the TV has it), "last" or "home". */
    private boolean planTried;   // once per Power tap: a plan that was cancelled doesn't come back

    private void startOpenPlan() {
        if (openPlan != null || planTried) return;
        planTried = true;
        String mode = prefs.afterOn();
        String id = null, name = null;
        if ("fmt".equals(mode) && tv.hasFmt()) { id = Tv.FREE_MY_TV; name = "Free My TV"; }
        else if ("last".equals(mode)) {
            String last = prefs.lastApp();
            if (!idOf(last).isEmpty() && !idOf(last).startsWith("input:")) { id = idOf(last); name = label(last); }
        }
        if (id == null) return;
        openPlan = new OpenPlan(id, name);
        tv.log("After turning on: asking for " + name);
        h.post(openPlan.step);
    }

    /** Anything pressed in the remote (or Stop) ends the plan: what you chose wins. */
    private void cancelOpenPlan(String why) {
        OpenPlan pl = openPlan;
        if (pl == null) return;
        openPlan = null;
        pl.end(why != null ? why : "left alone: something was pressed in the remote", pl.onAt > 0);
    }

    private final Runnable wakeHint = () -> {
        if (tv.connected()) return;
        Toast.makeText(this, "If it doesn't turn on, enable Power On with Mobile in the TV's settings (General > External Device Manager or Network > Expert Settings).", Toast.LENGTH_LONG).show();
    };


    private void showSleepTimer() {
        long at = prefs.sleepAt();
        boolean set = at > System.currentTimeMillis();
        String[] items = set ? new String[]{"30 minutes", "60 minutes", "90 minutes", "Cancel the timer"} : new String[]{"30 minutes", "60 minutes", "90 minutes"};
        new AlertDialog.Builder(this)
                .setTitle(set ? "Sleep timer (" + minutesLeft(at) + " min left)" : "Turn the TV off in…")
                .setItems(items, (d, which) -> {
                    if (which == 3) { cancelSleep(); return; }
                    setSleep(new int[]{30, 60, 90}[which]);
                })
                .show();
    }

    private static long minutesLeft(long at) { return Math.max(1, (at - System.currentTimeMillis() + 59_999) / 60_000); }

    private PendingIntent sleepIntent() {
        Intent i = new Intent(this, SleepReceiver.class);
        return PendingIntent.getBroadcast(this, 1, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void setSleep(int minutes) {
        long at = System.currentTimeMillis() + minutes * 60_000L;
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, sleepIntent());
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, sleepIntent());
        prefs.sleepAt(at);
        updateSub();
        toast("The TV turns off in " + minutes + " minutes");
    }

    private void cancelSleep() {
        ((AlarmManager) getSystemService(ALARM_SERVICE)).cancel(sleepIntent());
        prefs.sleepAt(0);
        updateSub();
        toast("Sleep timer cancelled");
    }

    private final Runnable subTick = this::tickSub;

    private void tickSub() { updateSub(); h.postDelayed(subTick, 30_000); }

    private void updateSub() {
        if (wakeText != null) {   // 1.0: the power-on steps, in the accent colour
            tvSub.setText(wakeText);
            tvSub.setTextColor(wakeFailed ? ui.text2 : ui.accent);
            tvSub.setVisibility(View.VISIBLE);
            return;
        }
        tvSub.setTextColor(ui.text3);
        long at = prefs.sleepAt();
        String s = "";
        switch (tv.state()) {
            case CONNECTING: s = "Connecting…"; break;
            case WAITING_FOR_ALLOW: s = "Accept “Allow” on the TV"; break;
            case OFF: s = "TV off · tap power to turn it on"; break;
            default:
                // 0.23: what's on the TV, where the remote knows.
                if (tv.connected() && !nowOnTv.isEmpty()) s = "On the TV: " + nowOnTvName();
                break;
        }
        if (at > System.currentTimeMillis()) s = (s.isEmpty() ? "" : s + " · ") + "Sleep in " + minutesLeft(at) + " min";
        tvSub.setText(s);
        tvSub.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // MARK: - Setup (first run, or Change TV)

    private void showSetup() {
        closePanel(setupPanel);
        LinearLayout p = ui.column();
        p.setBackgroundColor(ui.bg);
        p.setPadding(ui.dp(22), ui.dp(30), ui.dp(22), ui.dp(22));
        p.setClickable(true);
        if (prefs.fresh() && !prefs.onboarded()) p.addView(stepLabel(1));
        p.addView(ui.text("Find your TV", 26, ui.text, true));
        TextView status = ui.text("Looking for Samsung TVs on this Wi-Fi…", 14, ui.text2, false);
        status.setPadding(0, ui.dp(10), 0, ui.dp(14));
        p.addView(status);
        LinearLayout found = ui.column();
        p.addView(found);
        TextView or = ui.text("Or type the TV's address", 13, ui.text3, true);
        or.setPadding(0, ui.dp(22), 0, ui.dp(8));
        p.addView(or);
        LinearLayout manual = ui.row();
        EditText ip = new EditText(this);
        ip.setHint("TV's IP address");
        ip.setText(tv.host().isEmpty() ? "" : tv.host());
        ip.setSingleLine(true);
        ip.setInputType(InputType.TYPE_CLASS_PHONE);
        ip.setTextColor(ui.text);
        ip.setHintTextColor(ui.text3);
        ip.setBackground(ui.round(ui.surface, 14));
        ip.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        manual.addView(ip, new LinearLayout.LayoutParams(0, ui.dp(50), 1));
        TextView go = chip("Connect", true, v -> {
            String a = ip.getText().toString().trim();
            if (a.isEmpty()) { status.setText("Type the TV's address first."); return; }
            pair(a, status);
        });
        manual.addView(go, ui.margins(new LinearLayout.LayoutParams(-2, ui.dp(50)), 10, 0, 0, 0));
        p.addView(manual);
        TextView note = ui.text("The phone needs to be on the same Wi-Fi as the TV, and the TV on.", 12, ui.text3, false);
        note.setPadding(0, ui.dp(14), 0, 0);
        p.addView(note);
        setupPanel = p;
        root.addView(p, new FrameLayout.LayoutParams(-1, -1));

        String phone = Net.phoneIp(this);
        new Thread(() -> {
            List<Tv.Found> list = Tv.discover(phone);
            h.post(() -> {
                if (setupPanel != p) return;
                status.setText(list.isEmpty() ? "No TV found by itself. Type its address below." : "Found on this Wi-Fi:");
                for (Tv.Found f : list) {
                    TextView b = chip(f.name + "  ·  " + f.host, false, v -> pair(f.host, status));
                    b.setLayoutParams(ui.margins(new LinearLayout.LayoutParams(-1, ui.dp(52)), 0, 0, 0, 8));
                    b.setGravity(Gravity.CENTER_VERTICAL);
                    found.addView(b);
                }
            });
        }).start();
    }

    private TextView setupStatus;

    // MARK: - 0.23: first run (a fresh install): Allow, the top three, pinned apps, then the tour

    private View powerButton;
    private LinearLayout onboardPanel;
    private Runnable onboardFill, onboardSkip;

    /** Step 2: the TV asks "Allow?": a drawing of it, the Power On with Mobile tip, and "Waiting for the TV…". */
    private void showAllowStep() {
        if (setupPanel == null || setupPanel.getTag() != null) return;
        LinearLayout p = (LinearLayout) setupPanel;
        p.setTag("allow");
        p.removeAllViews();
        p.addView(stepLabel(2));
        p.addView(ui.text("Choose Allow on your TV", 26, ui.text, true));
        TextView sub = ui.text("Use the TV's own remote. The TV asks only this once.", 14, ui.text2, false);
        sub.setPadding(0, ui.dp(10), 0, ui.dp(18));
        p.addView(sub);
        p.addView(new TvDrawing(this), new LinearLayout.LayoutParams(-1, ui.dp(190)));
        LinearLayout wait = ui.row();
        wait.setGravity(Gravity.CENTER);
        android.widget.ProgressBar pb = new android.widget.ProgressBar(this);
        pb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(ui.accent));
        wait.addView(pb, sq(20));
        TextView w = ui.text("Waiting for the TV…", 14, ui.text2, true);
        w.setPadding(ui.dp(10), 0, 0, 0);
        wait.addView(w);
        setupStatus = w;
        p.addView(wait, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 18, 0, 0));
        LinearLayout tip = ui.row();
        tip.setBackground(ui.round(ui.surface, 16));
        tip.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        tip.setGravity(Gravity.TOP);
        tip.addView(ui.icon(Icons.POWER, ui.accent, false, 18));
        TextView tt = ui.text("Tip: to turn the TV on from the phone, switch on “Power On with Mobile” in the TV's settings "
                + "(General, then Power and Energy Saving on 2023 TVs).", 13, ui.text2, false);
        tt.setPadding(ui.dp(12), 0, 0, 0);
        tt.setLineSpacing(0, 1.15f);
        tip.addView(tt, new LinearLayout.LayoutParams(0, -2, 1));
        p.addView(tip, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 22, 0, 0));
        TextView again = ui.text("Use another TV or address", 14, ui.accent, true);
        again.setPadding(0, ui.dp(18), 0, ui.dp(8));
        again.setOnClickListener(v -> { tv.disconnect(); showSetup(); });
        p.addView(again);
    }

    private TextView stepLabel(int n) {
        TextView t = ui.text("STEP " + n + " OF 4", 12, ui.accent, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, 0, 0, ui.dp(8));
        return t;
    }

    /** A TV with its "Allow?" box and the Allow button picked, drawn in the theme's colours. */
    private final class TvDrawing extends View {
        private final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        TvDrawing(Context c) { super(c); }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), hh = getHeight();
            float tw = Math.min(w * 0.82f, ui.dp(300)), th = tw * 0.56f;
            if (th > hh - ui.dp(22)) { th = hh - ui.dp(22); tw = th / 0.56f; }
            float l = (w - tw) / 2, t = 0;
            fill.setColor(ui.dark ? 0xFF2A2A30 : 0xFF2C2C30);
            c.drawRoundRect(new android.graphics.RectF(l, t, l + tw, t + th), ui.dp(10), ui.dp(10), fill);
            fill.setColor(ui.dark ? 0xFF0B0B0E : 0xFF15151A);
            float b = ui.dp(6);
            c.drawRoundRect(new android.graphics.RectF(l + b, t + b, l + tw - b, t + th - b), ui.dp(6), ui.dp(6), fill);
            fill.setColor(ui.dark ? 0xFF2A2A30 : 0xFF2C2C30);
            c.drawRect(w / 2 - ui.dp(3), t + th, w / 2 + ui.dp(3), t + th + ui.dp(12), fill);
            c.drawRoundRect(new android.graphics.RectF(w / 2 - ui.dp(36), t + th + ui.dp(12), w / 2 + ui.dp(36), t + th + ui.dp(17)), ui.dp(3), ui.dp(3), fill);
            // The dialog
            float dw = tw * 0.62f, dh = th * 0.52f, dl = (w - dw) / 2, dt = t + (th - dh) / 2;
            fill.setColor(0xFFF2F2F5);
            c.drawRoundRect(new android.graphics.RectF(dl, dt, dl + dw, dt + dh), ui.dp(6), ui.dp(6), fill);
            fill.setColor(0xFF1C1C1E);
            fill.setTextSize(ui.dp(10));
            fill.setTextAlign(android.graphics.Paint.Align.CENTER);
            fill.setFakeBoldText(true);
            c.drawText("Allow this device?", w / 2, dt + dh * 0.34f, fill);
            float bw = dw * 0.36f, bh = dh * 0.28f, by = dt + dh * 0.56f;
            fill.setColor(ui.accent);
            c.drawRoundRect(new android.graphics.RectF(w / 2 - bw - ui.dp(4), by, w / 2 - ui.dp(4), by + bh), ui.dp(4), ui.dp(4), fill);
            fill.setColor(0xFFDCDCE0);
            c.drawRoundRect(new android.graphics.RectF(w / 2 + ui.dp(4), by, w / 2 + bw + ui.dp(4), by + bh), ui.dp(4), ui.dp(4), fill);
            fill.setFakeBoldText(true);
            fill.setColor(Color.WHITE);
            float ty = by + bh / 2 + ui.dp(3.5f);
            c.drawText("Allow", w / 2 - bw / 2 - ui.dp(4), ty, fill);
            fill.setColor(0xFF5A5A60);
            c.drawText("Deny", w / 2 + bw / 2 + ui.dp(4), ty, fill);
        }
    }

    /** Step 3: up to three, numbered in the order picked, from the TV's inputs and apps: the top bar. */
    private void showTopThree() {
        tv.requestApps();
        pickPanel(3, "Your top three", "Pick up to 3 for the bar at the top, in order. Inputs show the names the TV gives them.",
                true, 3, picked -> {
                    List<String> all = prefs.tiles();
                    for (int i = 0; i < picked.size(); i++) all.set(i, picked.get(i));
                    prefs.tiles(all);
                    refreshTiles();
                    showPinApps();
                });
    }

    /** Step 4: up to six pinned apps for the Apps tab. */
    private void showPinApps() {
        pickPanel(4, "Pin your apps", "Up to 6, for the Apps tab. Hold any tile later to change it.", false, 6, picked -> {
            List<String> all = prefs.tiles();
            for (int i = 0; i < 6; i++) all.set(3 + i, i < picked.size() ? picked.get(i) : (picked.isEmpty() ? all.get(3 + i) : ""));
            prefs.tiles(all);
            finishOnboarding();
        });
    }

    private void finishOnboarding() {
        prefs.onboarded(true);
        closePanel(onboardPanel);
        refreshTiles();
        h.postDelayed(this::startTour, 300);
    }

    interface Picked { void done(List<String> entries); }

    /** A list to pick from (numbered in order), with Continue and Skip; the TV's apps fill in as they arrive. */
    private void pickPanel(int step, String title, String sub, boolean inputs, int max, Picked done) {
        closePanel(onboardPanel);
        LinearLayout p = ui.column();
        p.setBackgroundColor(ui.bg);
        p.setPadding(ui.dp(22), ui.dp(30), ui.dp(22), ui.dp(18));
        p.setClickable(true);
        p.addView(stepLabel(step));
        p.addView(ui.text(title, 26, ui.text, true));
        TextView st = ui.text(sub, 14, ui.text2, false);
        st.setPadding(0, ui.dp(10), 0, ui.dp(14));
        st.setLineSpacing(0, 1.15f);
        p.addView(st);
        ScrollView sv = new ScrollView(this);
        LinearLayout list = ui.column();
        sv.addView(list);
        p.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        List<String> picked = new ArrayList<>();
        TextView go = chip("Continue", true, v -> done.done(new ArrayList<>(picked)));
        LinearLayout buttons = ui.row();
        TextView skip = ui.text("Skip", 15, ui.text2, true);
        skip.setPadding(ui.dp(8), 0, ui.dp(8), 0);
        skip.setGravity(Gravity.CENTER_VERTICAL);
        onboardSkip = () -> done.done(new ArrayList<>());
        skip.setOnClickListener(v -> onboardSkip.run());
        buttons.addView(skip, new LinearLayout.LayoutParams(-2, ui.dp(50)));
        buttons.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        go.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(150), ui.dp(50)));
        buttons.addView(go);
        p.addView(buttons, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 12, 0, 0));

        onboardFill = () -> {
            list.removeAllViews();
            List<String> entries = new ArrayList<>();
            if (inputs) for (int i = 1; i <= 4; i++) entries.add(displayName("input:" + i + "|HDMI " + i).equals("HDMI " + i)
                    ? "input:" + i + "|HDMI " + i : "input:" + i + "|" + displayName("input:" + i + "|HDMI " + i));
            List<String[]> apps = new ArrayList<>();
            for (Tv.App a : tv.apps()) if (!a.id.equals(Tv.FREE_MY_TV)) apps.add(new String[]{a.id, a.name});
            Collections.sort(apps, (a, b) -> a[1].compareToIgnoreCase(b[1]));
            for (String[] a : apps) entries.add(a[0] + "|" + a[1]);
            if (!inputs) {   // the top three aren't offered again
                List<String> top = prefs.tiles().subList(0, 3);
                List<String> topIds = new ArrayList<>();
                for (String t : top) topIds.add(idOf(t));
                List<String> keep = new ArrayList<>();
                for (String e : entries) if (!topIds.contains(idOf(e))) keep.add(e);
                entries = keep;
            }
            for (String e : entries) list.addView(pickRow(e, picked, max, go));
            if (apps.isEmpty()) {
                TextView none = ui.text("Asking the TV for its apps…", 13, ui.text3, false);
                none.setPadding(ui.dp(6), ui.dp(14), 0, 0);
                list.addView(none);
            }
        };
        onboardFill.run();
        updateContinue(go, picked, max);
        onboardPanel = p;
        root.addView(p, new FrameLayout.LayoutParams(-1, -1));
    }

    private View pickRow(String entry, List<String> picked, int max, TextView go) {
        String id = idOf(entry);
        LinearLayout row = ui.row();
        row.setPadding(ui.dp(8), ui.dp(8), ui.dp(10), ui.dp(8));
        FrameLayout ib = new FrameLayout(this);
        ib.setBackground(ui.round(ui.surface2, 11));
        ImageView img = new ImageView(this);
        boolean input = id.startsWith("input:");
        img.setImageDrawable(Icons.of(input ? Icons.MONITOR : Icons.APP, ui.text2, false));
        ib.addView(img, new FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER));
        if (!input) loadIcon(id, bmp -> {
            img.setImageDrawable(new BitmapDrawable(getResources(), bmp));
            img.setLayoutParams(new FrameLayout.LayoutParams(ui.dp(40), ui.dp(40), Gravity.CENTER));
            roundClip(img, 11);
        });
        row.addView(ib, sq(40));
        LinearLayout names = ui.column();
        names.setPadding(ui.dp(14), 0, 0, 0);
        names.addView(ui.text(nameOf(entry), 16, ui.text, false));
        if (input && !nameOf(entry).equals("HDMI " + id.substring(6))) {
            TextView d = ui.text("HDMI " + id.substring(6), 12, ui.text3, false);
            d.setPadding(0, ui.dp(2), 0, 0);
            names.addView(d);
        }
        row.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        TextView num = ui.text("", 13, Color.WHITE, true);
        num.setGravity(Gravity.CENTER);
        row.addView(num, sq(28));
        Runnable paint = () -> {
            int at = indexOfId(picked, id);
            num.setText(at >= 0 ? String.valueOf(at + 1) : "");
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            if (at >= 0) g.setColor(ui.accent); else g.setStroke(ui.dp(1.5f), ui.text3);
            num.setBackground(g);
            row.setBackground(at >= 0 ? ui.outlined(ui.accentSoft, 14, ui.accent) : ui.pressable(ui.bg, 14));
        };
        paint.run();
        row.setTag(paint);
        row.setClickable(true);
        row.setOnClickListener(v -> {
            int at = indexOfId(picked, id);
            if (at >= 0) picked.remove(at);
            else if (picked.size() < max) picked.add(entry);
            else { toast("Up to " + max + ": tap one to take it out first"); return; }
            tick();
            ViewGroup list = (ViewGroup) row.getParent();
            for (int i = 0; i < list.getChildCount(); i++) {
                Object r = list.getChildAt(i).getTag();
                if (r instanceof Runnable) ((Runnable) r).run();
            }
            updateContinue(go, picked, max);
        });
        return row;
    }

    private static int indexOfId(List<String> l, String id) {
        for (int i = 0; i < l.size(); i++) if (idOf(l.get(i)).equals(id)) return i;
        return -1;
    }

    private void updateContinue(TextView go, List<String> picked, int max) {
        go.setText(picked.isEmpty() ? "Continue" : "Continue (" + picked.size() + " of " + max + ")");
    }

    // MARK: - 0.23: the tour (six spotlights over the real screens; Skip any time, Replay tour in Settings)

    private TourView tourView;
    private int tourStep;

    private static final String[][] TOUR = {
        {"remote", "Touchpad and its styles", "Pick a style with the icons at the top: Touchpad, Arrows, Mouse and Point. The other corner has Invert and Left-handed. The small pads on Playing and Apps have Touchpad, Arrows and Pointer; tap Pointer again for the gyro."},
        {"remote", "More buttons", "Tap here, or swipe up: Numbers (channels and digits), Media (colour keys and playback) and TV (Source, Guide, Info, Menu). Close is in the same place."},
        {"playing", "What's playing", "With Nuvio, or YouTube once linked (Settings > YouTube link), the card shows the title and a bar: drag it to jump (Sync with TV keeps it in step). Other apps get the skip slider: tap « » or drag the dot to skip further."},
        {"apps", "Apps", "Continue where you left off, your recent apps (hold one for its name), your pinned apps and every app on the TV. Hold a pinned tile to change it."},
        {"", "Remote mode", "The phone's volume buttons and back gesture work the TV, and the screen stays on while you use it."},
        {"", "Power and the sleep timer", "Tap to turn the TV on: the steps show under the TV's name, and Free My TV opens unless you open something first. Hold to turn it off; keep holding for the sleep timer. Hold Back to close an app."}
    };

    private void startTour() {
        endTour();
        closeMoreSheet();
        tourView = new TourView(this);
        root.addView(tourView, new FrameLayout.LayoutParams(-1, -1));
        tourStep = 0;
        showTourStep();
    }

    private void endTour() {
        if (tourView == null) return;
        root.removeView(tourView);
        tourView = null;
        showTab("remote");
    }

    private View tourTarget(int step) {
        switch (step) {
            case 0: return padHolder;
            case 1: return moreButton;
            case 2: return skipBox;
            case 3: return appsPage;
            case 4: return modeButton;
            default: return powerButton;
        }
    }

    private void showTourStep() {
        if (tourView == null) return;
        if (tourStep >= TOUR.length) { endTour(); return; }
        String[] st = TOUR[tourStep];
        if (!st[0].isEmpty()) showTab(st[0]);
        tourView.setVisibility(View.INVISIBLE);
        h.postDelayed(() -> {
            if (tourView == null) return;
            View t = tourTarget(tourStep);
            int[] a = new int[2], r = new int[2];
            root.getLocationInWindow(r);
            android.graphics.RectF hole;
            if (t != null && t.isShown()) {
                t.getLocationInWindow(a);
                float pad = ui.dp(6);
                hole = new android.graphics.RectF(a[0] - r[0] - pad, a[1] - r[1] - pad, a[0] - r[0] + t.getWidth() + pad, a[1] - r[1] + t.getHeight() + pad);
            } else {
                hole = new android.graphics.RectF();
            }
            tourView.show(hole, st[1], st[2], tourStep + 1, TOUR.length);
            tourView.setVisibility(View.VISIBLE);
        }, 220);
    }

    /** The dimmed screen with a clear rounded window over what's explained, and a card with Skip and Next. */
    private final class TourView extends FrameLayout {
        private final android.graphics.Paint dim = new android.graphics.Paint(), clear = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                ring = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private android.graphics.RectF hole = new android.graphics.RectF();
        private final LinearLayout card;
        private final TextView title, text, count;
        private final TextView next;

        TourView(Context c) {
            super(c);
            setWillNotDraw(false);
            setLayerType(LAYER_TYPE_HARDWARE, null);
            setClickable(true);
            dim.setColor(0xC0000000);
            clear.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
            ring.setStyle(android.graphics.Paint.Style.STROKE);
            ring.setStrokeWidth(ui.dp(2));
            ring.setColor(ui.accent);
            card = ui.column();
            card.setBackground(ui.round(ui.dark ? ui.surface : Color.WHITE, 20));
            card.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(12));
            card.setElevation(ui.dp(10));
            count = ui.text("", 12, ui.accent, true);
            card.addView(count);
            title = ui.text("", 18, ui.text, true);
            title.setPadding(0, ui.dp(6), 0, ui.dp(6));
            card.addView(title);
            text = ui.text("", 14, ui.text2, false);
            text.setLineSpacing(0, 1.2f);
            // 0.23-beta.9: the words scroll (at most 35% of the screen); the count, title and buttons always show.
            ScrollView body = new ScrollView(c) {
                @Override protected void onMeasure(int w, int hh) {
                    int max = Math.round(getResources().getDisplayMetrics().heightPixels * 0.35f);
                    int mode = MeasureSpec.getMode(hh), size = MeasureSpec.getSize(hh);
                    super.onMeasure(w, MeasureSpec.makeMeasureSpec(mode == MeasureSpec.UNSPECIFIED ? max : Math.min(max, size), MeasureSpec.AT_MOST));
                }
            };
            body.addView(text);
            card.addView(body, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout b = ui.row();
            TextView skip = ui.text("Skip", 14, ui.text2, true);
            skip.setPadding(0, ui.dp(10), ui.dp(16), ui.dp(4));
            skip.setOnClickListener(v -> endTour());
            b.addView(skip);
            b.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
            next = chip("Next", true, v -> { tick(); tourStep++; showTourStep(); });
            next.setLayoutParams(new LinearLayout.LayoutParams(-2, ui.dp(40)));
            b.addView(next);
            card.addView(b, ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 12, 0, 0));
            addView(card, new FrameLayout.LayoutParams(-1, -2));
        }

        void show(android.graphics.RectF hole, String t, String s, int n, int of) {
            this.hole = hole;
            count.setText(n + " OF " + of);
            title.setText(t);
            text.setText(s);
            next.setText(n == of ? "Done" : "Next");
            // 0.23-beta.9: under the window or above it where the whole card fits; else over the window, 16dp in from
            // the top or the bottom, whichever has more room. Never off the screen.
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) card.getLayoutParams();
            int m = ui.dp(16), gap = ui.dp(12), H = getHeight();
            lp.leftMargin = m; lp.rightMargin = m;
            card.measure(MeasureSpec.makeMeasureSpec(Math.max(0, getWidth() - 2 * m), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int ch = Math.min(card.getMeasuredHeight(), H - 2 * m);
            float below = H - hole.bottom - gap - m, above = hole.top - gap - m;
            lp.topMargin = 0; lp.bottomMargin = 0;
            if (hole.isEmpty()) lp.gravity = Gravity.CENTER_VERTICAL;
            else if (below >= ch && below >= above) { lp.gravity = Gravity.TOP; lp.topMargin = (int) (hole.bottom + gap); }
            else if (above >= ch) { lp.gravity = Gravity.BOTTOM; lp.bottomMargin = (int) (H - hole.top + gap); }
            else if (below >= ch) { lp.gravity = Gravity.TOP; lp.topMargin = (int) (hole.bottom + gap); }
            else if (H - hole.bottom >= hole.top) { lp.gravity = Gravity.BOTTOM; lp.bottomMargin = m; }
            else { lp.gravity = Gravity.TOP; lp.topMargin = m; }
            lp.topMargin = Math.max(0, Math.min(lp.topMargin, H - ch - m));
            lp.bottomMargin = Math.max(0, Math.min(lp.bottomMargin, H - ch - m));
            card.setLayoutParams(lp);
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            c.drawRect(0, 0, getWidth(), getHeight(), dim);
            if (!hole.isEmpty()) {
                c.drawRoundRect(hole, ui.dp(22), ui.dp(22), clear);
                c.drawRoundRect(hole, ui.dp(22), ui.dp(22), ring);
            }
        }
    }

    private void pair(String host, TextView status) {
        for (String other : tv.slots()) {
            if (other.equals(tv.slot()) || !host.equals(tv.hostOf(other))) continue;
            // Saved already: back to it instead of a second copy.
            String added = tv.slot();
            boolean empty = tv.host().isEmpty();
            closePanel(setupPanel);
            addingFrom = null;
            if (empty) tv.removeSlot(added);
            switchTo(other);
            toast(tv.nameOf(other) + " is saved already");
            return;
        }
        setupStatus = status;
        tv.disconnect();
        tv.setHost(host);
        status.setText("Connecting to " + host + "…");
        tv.connect();
    }

    // MARK: - The TV's events

    /** 0.23-beta.12: with the TV off the bar says so, rather than an empty "VOLUME". */
    private void updateVolumeLabel() {
        if (volumeLabel == null) return;
        boolean off = tv.state() == Tv.State.OFF;
        boolean bar = !off && tv.soundbar;   // 1.0.1: the sound is on a soundbar: "Soundbar", keys only
        volumeLabel.setText(off ? "TV off" : bar ? "Soundbar" : "VOLUME");
        if (volumeBar != null && volumeBar.enabled == (off || bar)) { volumeBar.enabled = !(off || bar); volumeBar.invalidate(); }
        if ((off || bar) && volumeBar != null) {
            volumeBar.level = -1;
            volumeBar.invalidate();
            volumeLabel.setVisibility(View.VISIBLE);
            if (volumeNumber != null) volumeNumber.setText("");
        }
    }

    @Override public void onState(Tv.State s, String detail) {
        updateVolumeLabel();
        updateSub();
        if (setupPanel != null && setupStatus != null) {
            if (s == Tv.State.WAITING_FOR_ALLOW) { setupStatus.setText("On the TV, choose “Allow” with its remote."); showAllowStep(); }
            else if (s == Tv.State.FAILED || s == Tv.State.OFF) setupStatus.setText(detail);
            else if (s == Tv.State.CONNECTED) {
                closePanel(setupPanel);
                addingFrom = null;
                hid.setTv(tv.slot(), tv.tvName());
                hid.reconnect();
                tvName.setText(tv.tvName());
                // 0.23: a fresh install goes on to its top three, its pinned apps and the tour.
                if (prefs.fresh() && !prefs.onboarded()) showTopThree();
                else
                new AlertDialog.Builder(this)
                        .setTitle("Connected to " + tv.tvName())
                        .setMessage("To turn the TV on from the phone, switch on “Power On with Mobile” in the TV's settings (General, then Power and Energy Saving on 2023 TVs).")
                        .setPositiveButton("OK", null)
                        .show();
            }
        }
        switch (s) {
            case CONNECTED:
                retries = 0;
                bannerBox.setVisibility(View.GONE);
                tvName.setText(tv.tvName());
                if (wakeFailed) { wakeFailed = false; wakeProgress(null, -1); }   // 1.0: on after all (its own remote, say)
                // 1.0: Free My TV after turning on is OpenPlan's (the old 2.5 s launch here also fired on later reconnects).
                // 0.23: a first run left half way (the app closed during it) picks up at the top three.
                if (prefs.fresh() && !prefs.onboarded() && onboardPanel == null && setupPanel == null) showTopThree();
                checkNowOnTv(true);
                h.post(readVolume);
                if (isResumed) tv.startVolumeEvents();   // 1.0.1
                break;
            case FAILED:
                // A dropped connection comes back by itself, at once and then a little later, before saying so.
                if (isResumed && retries < 4 && !tv.host().isEmpty() && !detail.contains("Allow")) {
                    long wait = retries == 0 ? 150 : retries * 1200L;
                    retries++;
                    h.postDelayed(() -> { if (isResumed && !tv.connected()) tv.connect(); }, wait);
                    break;
                }
                showBanner(detail);
                break;
            case OFF:
                bannerBox.setVisibility(View.GONE);
                if (prefs.remoteMode()) { prefs.remoteMode(false); if (prefs.blackInRemoteMode()) h.post(this::build); else updateRemoteMode(); }
                LinkService.stop(this);
                break;
            default:
                break;
        }
    }

    private void showBanner(String text) {
        banner.setText(text);
        bannerBox.setVisibility(View.VISIBLE);
    }

    private void retry() { bannerBox.setVisibility(View.GONE); tv.connect(); }

    /** The TV's own keyboard is open (ms.remote.imeStart, until imeEnd): text then goes through it, never Bluetooth. */
    private boolean tvImeOpen;

    @Override public void onImeStart(String text) {
        tvImeOpen = true;
        if (!isResumed) return;
        showKeyboard(text, true);
    }

    @Override public void onImeEnd() {
        tvImeOpen = false;
        if (keyboardPanel != null && typingFromTv) closePanel(keyboardPanel);
    }

    @Override public void onApps(List<Tv.App> apps) {
        appsListDirty = true;   // the A to Z list: rebuilt now if Apps shows, else when it next does
        refreshTiles();
        if (onboardPanel != null && onboardFill != null) onboardFill.run();
        if (allAppsPanel != null) {
            ScrollView sv = (ScrollView) ((LinearLayout) allAppsPanel).getChildAt(2);
            EditText search = (EditText) ((LinearLayout) allAppsPanel).getChildAt(1);
            fillAppList((LinearLayout) sv.getChildAt(0), search.getText().toString(), pickingTile);
        }
    }

    /** Which app is on the TV now (the TV says, for the apps it knows); opens on Playing for a film or video app. */
    private void checkNowOnTv(boolean pickTab) {
        List<String[]> ids = new ArrayList<>();
        for (String[] p : Prefs.PLAYERS) ids.add(p);
        for (String t : prefs.tiles()) if (!idOf(t).startsWith("input:") && !idOf(t).isEmpty()) ids.add(new String[]{idOf(t)});
        int[] left = {ids.size()};
        String[] found = {""};
        for (String[] alt : ids) {
            askVisible(alt, 0, id -> {
                if (id != null && found[0].isEmpty()) found[0] = id;
                if (--left[0] == 0) {
                    String now = found[0];
                    if (!now.isEmpty()) {
                        nowOnTv = tileIdFor(now);
                        // 0.23-beta.18: stored with a name that shows (a blank one made a blank Recent icon)
                        String name = label(nowOnTv + "|" + (nameFor(nowOnTv) == null ? "" : nameFor(nowOnTv)));
                        prefs.lastApp(nowOnTv + "|" + name);
                        prefs.opened(nowOnTv + "|" + name);
                    } else {
                        // 1.18: no app in front: the input the TV is on, where IP Control is paired (getTVStates).
                        tv.tvStates(st -> {
                            String src = st == null ? "" : st.optString("inputSource");
                            if (src.toUpperCase(Locale.ROOT).matches("HDMI\\d")) { inputOrNuvio("input:" + src.substring(4)); return; }
                            else if (st != null && nowOnTv.startsWith("input:")) nowOnTv = "";
                            refreshTiles();
                        });
                    }
                    refreshTiles();
                    // 1.8: the screen stays on the tab last used (it used to jump to Playing for a film app).
                }
            });
        }
    }

    /** Asks for each id of one app in turn (its Smart Hub number first); done(the id that's visible) or done(null). */
    private void askVisible(String[] alts, int i, Tv.Callback<String> done) { askVisible(alts, i, done, false); }

    private void askVisible(String[] alts, int i, Tv.Callback<String> done, boolean inBackground) {
        if (i >= alts.length) { done.done(null); return; }
        tv.visible(alts[i], v -> {
            if (v == null) askVisible(alts, i + 1, done, inBackground);
            else done.done(v ? alts[alts.length - 1] : null);
        }, inBackground);
    }

    private String tileIdFor(String id) { return id; }

    /** The name of what's on the TV now: an app's, or an input's (the TV's own name for it where it has one). */
    private String nowOnTvName() {
        String id = nowOnTv;
        if (Tv.FREE_MY_TV.equals(id)) return "Free My TV";
        if (id.startsWith("input:")) {
            for (String t : prefs.tiles()) if (idOf(t).equals(id)) return displayName(t);
            return displayName(id + "|HDMI " + id.substring(6));
        }
        String n = nameFor(id);
        return label(id + "|" + (n == null ? "" : n));
    }

    private String nameFor(String id) {
        for (String t : prefs.tiles()) if (idOf(t).equals(id)) return nameOf(t);
        for (Tv.App a : tv.apps()) if (a.id.equals(id)) return a.name;
        for (String e : prefs.recent()) if (idOf(e).equals(id)) return nameOf(e);
        return null;
    }

    // MARK: - Mouse (Bluetooth)

    /** Bluetooth turned on or off from the phone's quick settings while the app is open. */
    private final BroadcastReceiver bluetoothState = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
            if (s == BluetoothAdapter.STATE_ON) hid.bluetoothChanged(true, btPermitted());
            else if (s == BluetoothAdapter.STATE_OFF) hid.bluetoothChanged(false, btPermitted());
        }
    };

    private final Views.Mouse mouse = new Views.Mouse() {
        public void move(int dx, int dy) { moveCursor(dx, dy); }
        public void click() { endEdgeScroll(); hid.click(); }
        public void hold(boolean down) {
            endEdgeScroll();
            // As on the TV's remote: OK held opens an app's menu for the item (Nuvio's title options). The item under
            // the cursor has the focus in apps that follow a mouse.
            if (prefs.mouseHoldOk()) { if (down) tv.press("KEY_ENTER"); else tv.release("KEY_ENTER"); }
            else hid.hold(down);
        }
        public void rightClick() { endEdgeScroll(); hid.rightClick(); }
        public void pointing(boolean on) { setPointing(on); }
        public void scroll(int v, int s) {
            lastUse = SystemClockNow();
            if (prefs.invertScroll()) { v = -v; s = -s; }
            if (v != 0) hid.scroll(v, 0);
            // The TV ignores sideways scrolling: left and right go as the arrow keys, one per two steps.
            if (s != 0) {
                sideCarry += s / 2f;
                int k = (int) sideCarry;
                sideCarry -= k;
                for (int i = 0; i < Math.abs(k); i++) tv.key(k > 0 ? "KEY_RIGHT" : "KEY_LEFT");
            }
        }
        public void tick() { MainActivity.this.tick(); }
        public void strongTick() { Views.strongTick(root, prefs.vibration()); }
        // 0.23-beta.5: edge scroll stops when the finger lifts (it used to go on for up to 60 steps after).
        public void lifted() { endEdgeScroll(); }
    };

    private boolean btPermitted() {
        if (Build.VERSION.SDK_INT < 31) return true;
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED;
    }

    private void askBluetooth() {
        if (Build.VERSION.SDK_INT < 31) return;
        requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE}, BLUETOOTH);
    }

    private void onHidState() {
        if (hid.connected()) tv.contact("Bluetooth mouse");   // 1.0.1: any answer from the TV counts as on
        updateMouseCover();
        for (MiniPad mini : miniPads) mini.apply();
        // A mouse app was already on the TV while the mouse wasn't connected yet.
        if (hid.connected() && prefs.autoMouse() && isMouseApp(autoApp) && !autoApp.equals(manualFor) && !Prefs.pointer(prefs.padMode())) {
            prefs.padMode(prefs.pointerKind());
            applyPadMode();
        }
    }

    /** Covers the mouse pad until the phone is connected to the TV as a mouse, saying what's missing. */
    private View mouseCover() {
        mouseCover = ui.column();
        mouseCover.setGravity(Gravity.CENTER);
        mouseCover.setPadding(ui.dp(22), ui.dp(48), ui.dp(22), ui.dp(22));
        mouseCover.setBackground(ui.round(ui.dark ? 0xF018181C : 0xF0FFFFFF, 28));
        mouseCover.setClickable(true);
        mouseCover.addView(ui.icon(Icons.MOUSE, ui.text2, false, 30));
        mouseCoverTitle = ui.text("", 17, ui.text, true);
        mouseCoverTitle.setGravity(Gravity.CENTER);
        mouseCoverTitle.setPadding(0, ui.dp(10), 0, ui.dp(6));
        mouseCover.addView(mouseCoverTitle);
        mouseCoverText = ui.text("", 13, ui.text2, false);
        mouseCoverText.setGravity(Gravity.CENTER);
        mouseCoverText.setLineSpacing(0, 1.2f);
        mouseCover.addView(mouseCoverText);
        mouseCoverButtons = ui.row();
        mouseCoverButtons.setGravity(Gravity.CENTER);
        mouseCover.addView(mouseCoverButtons, ui.margins(new LinearLayout.LayoutParams(-2, -2), 0, 16, 0, 0));
        return mouseCover;
    }

    private void updateMouseCover() {
        if (mouseCover == null) return;
        boolean show = Prefs.pointer(padNow()) && !hid.connected();
        mouseCover.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        mouseCoverButtons.removeAllViews();
        String title, text;
        Hid.State s = hid.state();
        if (Build.VERSION.SDK_INT >= 31 && !btPermitted()) s = Hid.State.NO_PERMISSION;
        switch (s) {
            case UNSUPPORTED:
                title = "This phone can't be a Bluetooth mouse";
                text = "Its Bluetooth doesn't offer the mouse and keyboard profile. Touchpad and Arrows still work.";
                break;
            case BUSY:
                title = "Another app is using the phone as a Bluetooth device";
                text = "Close it (a keyboard, mouse or game-controller app), then come back here.";
                mouseCoverButtons.addView(chip("Try again", true, v -> hid.bluetoothChanged(true, btPermitted())));
                break;
            case NO_PERMISSION:
                title = "Use the phone as the TV's mouse";
                text = "The phone connects to the TV over Bluetooth as a mouse and keyboard. It needs “Nearby devices”.";
                mouseCoverButtons.addView(chip("Allow", true, v -> askBluetooth()));
                break;
            case BLUETOOTH_OFF:
                title = "Bluetooth is off";
                text = "Turn on the phone's Bluetooth to use it as the TV's mouse.";
                mouseCoverButtons.addView(chip("Turn on", true, v -> {
                    try { startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); }
                    catch (RuntimeException e) { toast("Turn Bluetooth on in the phone's quick settings"); }
                }));
                break;
            case STARTING:
                title = "Starting the mouse…";
                text = "";
                break;
            default:
                title = "Not connected to the TV yet";
                text = "The first time, pair them once: tap “Pair”, then on the TV pick “" + hid.phoneName()
                        + "”. After that it connects by itself when you open the app.";
                mouseCoverButtons.addView(chip("Pair", true, v -> showPairingHelp()));
                mouseCoverButtons.addView(chip("Try again", false, v -> { hid.reconnect(); toast("Connecting…"); }));
                break;
        }
        mouseCoverTitle.setText(title);
        mouseCoverText.setText(text);
        mouseCoverText.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showPairingHelp() {
        if (!btPermitted()) { askBluetooth(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Pair the phone with the TV")
                .setMessage("1. Tap “Make visible” below and allow it (the phone shows up for 2 minutes).\n\n"
                        + "2. On the TV, with its remote: Settings, All Settings, Connection, External Device Manager, "
                        + "Input Device Manager, Bluetooth Device List.\n\n"
                        + "3. Pick “" + hid.phoneName() + "” there, and accept the pairing on the phone if it asks.\n\n"
                        + "If the TV doesn't list the phone: pair from the phone instead (phone's Bluetooth settings, "
                        + "tap the TV), then come back here and tap “Try again”.\n\n"
                        + "Once paired, the mouse connects by itself whenever this app is open.")
                .setPositiveButton("Make visible", (d, w) -> {
                    try {
                        startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120));
                    } catch (RuntimeException e) { toast("Open the phone's Bluetooth settings to make it visible"); }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private static long SystemClockNow() { return android.os.SystemClock.uptimeMillis(); }

    private static boolean isMouseApp(String id) {
        for (String[] a : Prefs.MOUSE_APPS) for (String x : a) if (x.equals(id)) return true;
        return false;
    }

    /** Every few seconds while the Remote screen shows: Mouse for apps that follow a mouse, else the touchpad. */
    private final Runnable autoPoll = new Runnable() {
        @Override public void run() {
            if (!isResumed) return;
            pollApp();
            if (++polls % 2 == 0) pollInput();
            h.postDelayed(this, 4500);
        }
    };

    private long pollingSince;
    private int polls;
    private String lastSource = "";

    /**
     * 1.19: while the app is open, the TV's input every 9 seconds (IP Control's getTVStates, one light call): when it
     * changes, the remote looks again at what's on the TV, so "On the TV now" follows the TV's own remote too.
     */
    private void pollInput() {
        if (!tv.connected()) return;
        // 0.23-beta.17: the TV's own server first: in standby the socket can stay open, so the remote stops counting
        // it as on (a Power tap then wakes it), and IP Control isn't asked while it sleeps.
        tv.powerState(ps -> {
            if (ps == null || "standby".equalsIgnoreCase(ps) || !tv.hasIpControl()) return;
            pollStates();
        });
    }

    private void pollStates() {
        tv.tvStates(st -> {
            if (st == null || !isResumed) return;
            String src = st.optString("inputSource");
            if (src.equals(lastSource)) return;
            boolean first = lastSource.isEmpty();
            lastSource = src;
            if (first) return;
            tv.log("TV input now: " + src);
            // 1.21: a switch to an HDMI input is taken as it is. Asking the apps first (1.19) could find one still
            // reporting itself "visible" behind the input, and that one was marked instead.
            if (src.toUpperCase(Locale.ROOT).matches("HDMI\\d")) {
                inputOrNuvio("input:" + src.substring(4));
            } else {
                checkNowOnTv(false);
            }
        });
    }
    private long lastUse;   // the last touch on the pad, a key or a mouse move (SystemClockNow)

    private void pollApp() {
        if (SystemClockNow() - pollingSince < 10_000 || !prefs.autoMouse() || !tv.connected() || !"remote".equals(tab) || hid.state() == Hid.State.UNSUPPORTED) return;
        List<String[]> ids = new ArrayList<>();
        for (String[] a : Prefs.MOUSE_APPS) ids.add(a);
        for (String[] a : Prefs.PLAYERS) ids.add(a);
        int[] left = {ids.size()};
        String[] found = {""};
        pollingSince = SystemClockNow();
        for (String[] alt : ids) {
            askVisible(alt, 0, id -> {
                if (id != null && found[0].isEmpty()) found[0] = id;
                if (--left[0] > 0) return;
                pollingSince = 0;
                String now = found[0];
                if (!now.isEmpty()) prefs.opened(now + "|" + label(now + "|"));   // 0.23-beta.19: Recent hears it too
                if (now.isEmpty() || now.equals(autoApp) || !isResumed) return;
                if (SystemClockNow() - lastUse < 8000) return;   // never while the pad is in use: asked again later
                autoApp = now;
                manualFor = null;
                String want = isMouseApp(now) ? (hid.connected() ? prefs.pointerKind() : null) : prefs.padModeNoMouse();
                if (want == null || want.equals(prefs.padMode())) return;
                prefs.padMode(want);
                applyPadMode();
                tick();
            }, true);
        }
    }

    // MARK: - Saved TVs

    private String addingFrom;   // while a new TV is set up: the TV to go back to if it's given up

    private void showTvs() {
        List<String> slots = tv.slots();
        List<String> items = new ArrayList<>();
        for (String sl : slots) items.add((sl.equals(tv.slot()) ? "✓  " : "     ") + tv.nameOf(sl));
        items.add("Add a TV…");
        if (slots.size() > 1) items.add("Remove " + tv.tvName() + " from this phone");
        new AlertDialog.Builder(this).setTitle("TVs")
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    if (which < slots.size()) { if (!slots.get(which).equals(tv.slot())) switchTo(slots.get(which)); }
                    else if (which == slots.size()) addTv();
                    else {
                        String gone = tv.slot();
                        new AlertDialog.Builder(this).setMessage("Remove " + tv.tvName() + "? Its tiles and pairing go too.")
                                .setPositiveButton("Remove", (d2, w2) -> {
                                    tv.removeSlot(gone);
                                    switchTo(tv.slot());
                                }).setNegativeButton("Cancel", null).show();
                    }
                }).show();
    }

    private void addTv() {
        addingFrom = tv.slot();
        String added = tv.newSlot();
        switchTo(added);
        showSetup();
    }

    /** Uses another saved TV: its own pairing, tiles, inputs and Bluetooth mouse connection. */
    private void switchTo(String slot) {
        hid.stop();
        tv.useSlot(slot);
        hid.setTv(slot, tv.tvName());
        nowOnTv = "";
        autoApp = "";
        manualFor = null;
        icons.evictAll();
        build();
        if (!tv.host().isEmpty()) tv.connect();
        hid.start(btPermitted());
    }

    // MARK: - Point mode: the phone's gyroscope moves the cursor while the thumb is on the pad

    private SensorManager sensors;
    private volatile boolean pointing;   // read by the sensor thread too

    // 0.23-beta.6: Point mode works like a laser pointer. The phone's gyroscope is read with gravity, so turning left
    // or right means turning around the real vertical however the phone is tilted or rolled in the hand, and tilting
    // its top up or down moves the pointer up or down. A fixed angle crosses the screen (30°, or what Calibrate
    // pointing measured), with only a mild boost for fast flicks; the 1€ filter takes out the hand's tremor without
    // slowing small moves. The sensors run on a thread of their own, as fast as the phone gives them.
    private android.os.HandlerThread sensorThread;
    private Handler sensorHandler;
    private final float[] up = new float[3];
    private volatile boolean haveUp;
    private long lastGyroAt;
    private float pointCarryX, pointCarryY, countsPerRad = 3667f;
    private final OneEuro fYaw = new OneEuro(), fPitch = new OneEuro();
    /** While calibrating: the yaw turned so far, in degrees (nothing moves on the TV). */
    private volatile boolean calibrating;
    private volatile float calYawDeg, calPathDeg;

    private Handler sensorHandler() {
        if (sensorHandler == null) {
            sensorThread = new android.os.HandlerThread("point-sensors");
            sensorThread.start();
            sensorHandler = new Handler(sensorThread.getLooper());
        }
        return sensorHandler;
    }

    private void setPointing(boolean on) {
        if (sensors == null) return;
        if (on && !pointing) {
            if (!startPointSensors()) return;
            // The thumb landed: a fresh carry, and the first 150 ms are skipped (the touch itself nudges the phone).
            synchronized (carryLock) { pointCarryX = pointCarryY = 0; }
            ignoreUntil = android.os.SystemClock.elapsedRealtimeNanos() + 150_000_000L;
            pointMoves.clear();
            pointing = true;
            h.removeCallbacks(sendTick);
            h.postDelayed(sendTick, SEND_MS);
            if (prefs.recentreOnTouch()) recentre();
        } else if (!on && pointing) {
            pointing = false;
            // 0.23-beta.9, on lift: the sender stops first, what wasn't sent yet is dropped, then the undo below.
            h.removeCallbacks(sendTick);
            pointGen++;
            synchronized (carryLock) { pointCarryX = pointCarryY = 0; }
            if (!calibrating && !warmWanted()) stopPointSensors();
            // 0.23-beta.8, click-lock: the last 100 ms before the thumb lifted are taken back, so the pointer is
            // where it was aimed when the lift (and the tap that clicks) began.
            long now = SystemClockNow();
            int bx = 0, by = 0;
            for (long[] m : pointMoves) if (now - m[0] <= 100) { bx += m[1]; by += m[2]; }
            pointMoves.clear();
            if ((bx != 0 || by != 0) && hid.connected()) { hid.move(-bx, -by); curX -= bx; curY -= by; }
        }
    }

    private volatile int pointGen;

    /**
     * 0.23-beta.9: Point mode's moves go out at a steady 125 a second (one report each, split only over ±127), not one
     * per gyro sample (up to 500 a second, which flooded the Bluetooth link). The sensor thread only adds to the carry.
     */
    private static final long SEND_MS = 8;
    private final Object carryLock = new Object();

    private final Runnable sendTick = new Runnable() {
        @Override public void run() {
            if (!pointing) return;
            int mx, my, gen = pointGen;
            synchronized (carryLock) {
                mx = (int) pointCarryX; my = (int) pointCarryY;
                pointCarryX -= mx; pointCarryY -= my;
            }
            if ((mx != 0 || my != 0) && gen == pointGen) { moveCursor(mx, my); rememberPointMove(mx, my); }
            h.postDelayed(this, SEND_MS);
        }
    };

    /**
     * 0.23-beta.9, warm gyro: with Point chosen (the gyro on) and the app in front, the gyroscope and gravity stay on,
     * so both are settled when the thumb lands. While the thumb is up nothing is sent or carried.
     */
    private boolean warmWanted() { return isResumed && "point".equals(padNow()); }

    private void updateWarmGyro() {
        if (sensors == null) return;
        if (warmWanted()) startPointSensors();
        else if (!pointing && !calibrating) stopPointSensors();
    }

    private volatile boolean pointSensorsOn;
    private volatile long ignoreUntil;
    private volatile float stillZone = (float) Math.toRadians(5f);
    /** The pointer's recent moves (uptime, dx, dy), for the click-lock. */
    private final java.util.ArrayDeque<long[]> pointMoves = new java.util.ArrayDeque<>();

    private void rememberPointMove(int dx, int dy) {
        long now = SystemClockNow();
        pointMoves.addLast(new long[]{now, dx, dy});
        while (!pointMoves.isEmpty() && now - pointMoves.peekFirst()[0] > 300) pointMoves.removeFirst();
    }

    /** The settings are read again each time; the sensors are registered once and stay (warm) until stopped. */
    private boolean startPointSensors() {
        Sensor g = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (g == null) return false;
        int st = prefs.steadiness();
        fYaw.steadiness(st); fPitch.steadiness(st);
        stillZone = (float) Math.toRadians(st == 1 ? 2f : st == 2 ? 3.5f : 5f);
        countsPerRad = (float) (SCREEN_W / Math.toRadians(Math.max(8f, prefs.pointSpanDeg()))) * prefs.pointSensitivity() / 100f;
        if (pointSensorsOn) return true;
        Sensor gr = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (gr == null) gr = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        lastGyroAt = 0; haveUp = false;
        synchronized (carryLock) { pointCarryX = pointCarryY = 0; }
        fYaw.reset(); fPitch.reset();
        if (gr != null) sensors.registerListener(gravityListener, gr, SensorManager.SENSOR_DELAY_GAME, sensorHandler());
        sensors.registerListener(gyro, g, SensorManager.SENSOR_DELAY_FASTEST, sensorHandler());
        pointSensorsOn = true;
        return true;
    }

    private void stopPointSensors() {
        sensors.unregisterListener(gyro);
        sensors.unregisterListener(gravityListener);
        pointSensorsOn = false;
    }

    /** Which way is up, in the phone's own axes (smoothed gravity). */
    private final SensorEventListener gravityListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            float n = (float) Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
            if (n < 1f) return;
            float k = haveUp ? (e.sensor.getType() == Sensor.TYPE_GRAVITY ? 0.5f : 0.1f) : 1f;
            for (int i = 0; i < 3; i++) up[i] = up[i] * (1 - k) + e.values[i] / n * k;
            haveUp = true;
        }
        @Override public void onAccuracyChanged(Sensor s, int a) {}
    };

    private final SensorEventListener gyro = new SensorEventListener() {
        private final float[] u = new float[3], pt = new float[3], r = new float[3];

        @Override public void onSensorChanged(SensorEvent e) {
            long at = e.timestamp;
            float dt = lastGyroAt == 0 ? 0 : (at - lastGyroAt) / 1e9f;
            lastGyroAt = at;
            if (dt <= 0 || dt > 0.1f) return;
            float wx = e.values[0], wy = e.values[1], wz = e.values[2], yaw, pitch;
            if (haveUp) {
                float un = (float) Math.sqrt(up[0] * up[0] + up[1] * up[1] + up[2] * up[2]);
                u[0] = up[0] / un; u[1] = up[1] / un; u[2] = up[2] / un;
                // Where the phone points: its top, or its back when it's held upright.
                if (Math.abs(u[1]) > 0.8f) { pt[0] = 0; pt[1] = 0; pt[2] = -1; } else { pt[0] = 0; pt[1] = 1; pt[2] = 0; }
                float d = pt[0] * u[0] + pt[1] * u[1] + pt[2] * u[2];
                pt[0] -= d * u[0]; pt[1] -= d * u[1]; pt[2] -= d * u[2];
                float pn = (float) Math.sqrt(pt[0] * pt[0] + pt[1] * pt[1] + pt[2] * pt[2]);
                if (pn < 1e-3f) return;
                pt[0] /= pn; pt[1] /= pn; pt[2] /= pn;
                // Right = pointing × up.
                r[0] = pt[1] * u[2] - pt[2] * u[1]; r[1] = pt[2] * u[0] - pt[0] * u[2]; r[2] = pt[0] * u[1] - pt[1] * u[0];
                // 0.23-beta.8: rotation only: the phone rolling around its own pointing axis is taken out first, so
                // only turning (around gravity) moves sideways and only tilting moves up and down.
                float ax = 0, ay = 1, az = 0;
                if (Math.abs(u[1]) > 0.8f) { ay = 0; az = -1; }
                float roll = wx * ax + wy * ay + wz * az;
                float qx = wx - roll * ax, qy = wy - roll * ay, qz = wz - roll * az;
                yaw = qx * u[0] + qy * u[1] + qz * u[2];
                pitch = qx * r[0] + qy * r[1] + qz * r[2];
            } else {   // no gravity sensor yet: the phone's own axes, as before
                yaw = wz;
                pitch = wx;
            }
            if (calibrating) {   // raw yaw, no gain; and the whole way turned, to tell a clean sweep from a wobble
                float deg = (float) Math.toDegrees(yaw * dt);
                calYawDeg += deg;
                calPathDeg += Math.abs(deg);
                return;
            }
            yaw = fYaw.filter(yaw, dt);
            pitch = fPitch.filter(pitch, dt);
            // 0.23-beta.9: with the thumb up (warm gyro), the filter and gravity keep up, but nothing is carried.
            if (!pointing) return;
            // 0.23-beta.8: the first 150 ms after the thumb lands are skipped (the touch itself nudges the phone).
            if (at < ignoreUntil) return;
            float rate = (float) Math.hypot(yaw, pitch);
            // A still zone against tremor that fades in (no hard edge): nothing under half of it, all from 1.5 times it.
            float scale = Math.max(0f, Math.min(1f, (rate - stillZone * 0.5f) / stillZone));
            scale = scale * scale * (3 - 2 * scale);
            if (scale <= 0) return;
            // 0.23-beta.9: precise when slow: ×0.55 up to 0.15 rad/s (about 9°/s), rising smoothly to ×1 at 0.7 rad/s
            // (about 40°/s), then the mild flick boost up to ×1.35 from 3.2 rad/s.
            float t = Math.max(0f, Math.min(1f, (rate - 0.15f) / 0.55f));
            float gain = 0.55f + 0.45f * t * t * (3 - 2 * t);
            float boost = 1f + 0.35f * Math.max(0f, Math.min(1f, (rate - 1.2f) / 2f));
            float k = dt * countsPerRad * scale * gain * boost;
            synchronized (carryLock) {   // the sender (125 a second) takes the whole counts from here
                pointCarryX += -yaw * k;
                pointCarryY += -pitch * k;
            }
        }
        @Override public void onAccuracyChanged(Sensor s, int a) {}
    };

    /** The 1€ filter (Casiez et al.): strong smoothing when slow, little lag when fast. */
    static final class OneEuro {
        private static final float D_CUTOFF = 1.0f;
        /** 0.23-beta.8: steadier when slow (a lower cutoff), still quick when fast. */
        private float minCutoff = 0.6f, beta = 0.25f;
        private float x, dx;
        private boolean init;

        void steadiness(int s) { minCutoff = s == 1 ? 1.3f : s == 2 ? 0.9f : 0.6f; beta = s == 1 ? 0.35f : 0.25f; }

        void reset() { init = false; }

        float filter(float v, float dt) {
            if (!init) { init = true; x = v; dx = 0; return v; }
            float d = (v - x) / dt;
            dx += alpha(D_CUTOFF, dt) * (d - dx);
            x += alpha(minCutoff + beta * Math.abs(dx), dt) * (v - x);
            return x;
        }

        private static float alpha(float cutoff, float dt) {
            float tau = 1f / (2f * (float) Math.PI * cutoff);
            return 1f / (1f + tau / dt);
        }
    }

    /** Settings > Calibrate pointing: how many degrees, left edge to right edge, this TV takes from where you sit. */
    private void calibratePointing() {
        if (sensors == null || sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE) == null) { toast("This phone has no gyroscope"); return; }
        calibrating = true;
        calYawDeg = 0;
        startPointSensors();
        float[] left = {0};
        Runnable end = () -> { calibrating = false; if (!pointing && !warmWanted()) stopPointSensors(); };
        new AlertDialog.Builder(this).setTitle("Calibrate pointing (1 of 2)")
                .setMessage("Hold the phone as you point with it. Point its top at the LEFT edge of the TV picture, then tap Next.")
                .setPositiveButton("Next", (d, w) -> {
                    left[0] = calYawDeg;
                    calPathDeg = 0;
                    new AlertDialog.Builder(this).setTitle("Calibrate pointing (2 of 2)")
                            .setMessage("Now point at the RIGHT edge of the picture, then tap Done.")
                            .setPositiveButton("Done", (d2, w2) -> {
                                float span = Math.abs(calYawDeg - left[0]), path = calPathDeg;
                                end.run();
                                // 0.23-beta.19: a sweep that's too short, too wide, or went back and forth (a third more
                                // turning than the distance covered) is refused, and the old value stays.
                                String why = span < 12 ? "too short a sweep" : span > 80 ? "wider than a TV can be"
                                        : path > span * 1.35f + 3 ? "the phone went back and forth" : null;
                                long old = Math.round(prefs.pointSpanDeg());
                                if (why != null) {
                                    tv.log("Point mode: calibration refused (" + Math.round(span) + "°, " + why + "); kept " + old + "°");
                                    new AlertDialog.Builder(this).setTitle("Calibration not used")
                                            .setMessage("That measured " + Math.round(span) + "° (" + why + "). The pointer keeps "
                                                    + old + "°. Try again with one smooth turn from the left edge to the right edge.")
                                            .setPositiveButton("OK", null).show();
                                    return;
                                }
                                new AlertDialog.Builder(this).setTitle("Use " + Math.round(span) + "°?")
                                        .setMessage("The TV measured " + Math.round(span) + "° across (it was " + old + "°). A smaller number "
                                                + "makes the pointer faster.")
                                        .setPositiveButton("Use it", (d3, w3) -> {
                                            prefs.pointSpanDeg(span);
                                            tv.log("Point mode: calibrated, the screen's width is " + Math.round(span) + "°");
                                            toast("Calibrated: " + Math.round(span) + "° across the TV");
                                        })
                                        .setNegativeButton("Keep " + old + "°", null).show();
                            })
                            .setNegativeButton("Cancel", (d2, w2) -> end.run())
                            .setOnCancelListener(x -> end.run())
                            .show();
                })
                .setNegativeButton("Cancel", (d, w) -> end.run())
                .setOnCancelListener(x -> end.run())
                .show();
    }

    /** In Point mode, while the app is open: two quick shakes bring the cursor back to about the middle. */
    private void updateShakeWatch() {
        if (sensors == null) return;
        sensors.unregisterListener(shake);
        Sensor a = sensors.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
        if (a != null && isResumed && "point".equals(padNow())) sensors.registerListener(shake, a, SensorManager.SENSOR_DELAY_UI);
    }

    private long shakeAt, recentredAt;

    private final SensorEventListener shake = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            float f = (float) Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
            if (f < 14f) return;
            long now = android.os.SystemClock.uptimeMillis();
            if (now - recentredAt < 1500) return;
            if (now - shakeAt > 150 && now - shakeAt < 600) { recentredAt = now; recentre(); }
            shakeAt = now;
        }
        @Override public void onAccuracyChanged(Sensor s, int a) {}
    };

    /** To the top left corner, then about half the screen across and down, in small steps. */
    private void recentre() {
        if (!hid.connected()) return;
        Views.strongTick(root, prefs.vibration());
        endEdgeScroll();
        hid.move(-4000, -2400);
        for (int i = 1; i <= 48; i++) h.postDelayed(() -> hid.move(20, 11), 60 + i * 8L);
        curX = 960; curY = 528; edgeDir = 0; pushed = 0; runX = runY = 0;
    }

    // MARK: - Edge scroll: the cursor pushed to an edge of the screen and left there scrolls that way, slowly

    /**
     * The phone sends the TV relative moves, so it keeps its own idea of where the cursor is (the TV stops it at the
     * screen's edges, and so does this): pushed past an edge and kept there for 0.7 s, the page scrolls that way, up
     * and down with the wheel, left and right with the arrow keys (the TV ignores sideways scrolling). Any move,
     * click or hold stops it; it stops by itself after 40 steps. Settings > Mouse turns it off.
     */
    private static final int SCREEN_W = 1920, SCREEN_H = 1080;
    private float curX = SCREEN_W / 2f, curY = SCREEN_H / 2f, pushed, sideCarry;
    private int edgeDir, edgeSteps;   // 1 up, 2 down, 3 left, 4 right

    private float pushX, pushY;   // recent movement, fading: which way the cursor was being pushed
    private long pushAt;
    private float runX, runY;   // movement one way without turning back
    private boolean edgeArmed;

    /**
     * 1.11: tolerant of a steady hand's tremor. The cursor counts as at an edge within 8% of it (the phone's idea
     * of where the cursor is can be a little off), pushed there when the recent movement went that way. Small moves
     * then don't stop the scrolling; moving back out of the edge band does, as do a click or a hold.
     */
    private void moveCursor(int dx, int dy) {
        lastUse = SystemClockNow();
        hid.move(dx, dy);
        curX = Math.max(0, Math.min(SCREEN_W - 1, curX + dx));
        curY = Math.max(0, Math.min(SCREEN_H - 1, curY + dy));
        // 1.14: a long run one way (nearly the whole screen without turning back) means the cursor is at
        // that edge by now, whatever this estimate says: the TV may move its cursor further per count sideways.
        runX = (dx > 0) == (runX > 0) || Math.abs(dx) < 3 ? runX + dx : dx;
        runY = (dy > 0) == (runY > 0) || Math.abs(dy) < 3 ? runY + dy : dy;
        if (runX > SCREEN_W * 0.95f) curX = SCREEN_W - 1;
        else if (runX < -SCREEN_W * 0.95f) curX = 0;
        if (runY > SCREEN_H * 0.95f) curY = SCREEN_H - 1;
        else if (runY < -SCREEN_H * 0.95f) curY = 0;
        // Fades by time, not by message: Point mode sends many small moves a second, Mouse mode fewer larger ones
        // (1.11 faded per message, so slow sideways pushes in Point mode never counted).
        long now = SystemClockNow();
        float k = (float) Math.exp(-(now - pushAt) / 450f);
        pushAt = now;
        pushX = pushX * k + dx;
        pushY = pushY * k + dy;
        int zone = edgeZone();
        if (edgeArmed) {
            if (zone != edgeDir) { edgeArmed = false; edgeDir = 0; stopEdgeScroll(); }
            return;   // still in the band: tremor doesn't stop it
        }
        // 0.23-beta.6: up and down only. Left and right were arrow keys, which open apps' side menus (Nuvio's).
        if (zone == 0 || zone >= 3 || !prefs.edgeScroll()) return;
        boolean pushed = zone == 1 ? pushY < -40 : zone == 2 ? pushY > 40 : zone == 3 ? pushX < -40 : pushX > 40;
        if (!pushed) return;
        edgeDir = zone;
        edgeArmed = true;
        stopEdgeScroll();
        h.postDelayed(edgeStep, 700);
    }

    /** Which edge band the cursor is in (1 top, 2 bottom, 3 left, 4 right; 0 none), the one it was pushed towards first. */
    private int edgeZone() {
        float bx = SCREEN_W * 0.12f, by = SCREEN_H * 0.08f;
        boolean top = curY < by, bottom = curY > SCREEN_H - by, left = curX < bx, right = curX > SCREEN_W - bx;
        if ((top || bottom) && (left || right)) {   // a corner: the way it was going
            if (Math.abs(pushY) >= Math.abs(pushX)) return top ? 1 : 2;
            return left ? 3 : 4;
        }
        return top ? 1 : bottom ? 2 : left ? 3 : right ? 4 : 0;
    }

    private boolean atEdge(int dir) { return edgeZone() == dir; }

    private void stopEdgeScroll() { h.removeCallbacks(edgeStep); edgeSteps = 0; }

    /** A click, a hold or a recentre: scrolling stops until the cursor is pushed to an edge again. */
    private void endEdgeScroll() { stopEdgeScroll(); edgeArmed = false; edgeDir = 0; pushX = pushY = 0; }

    private final Runnable edgeStep = new Runnable() {
        @Override public void run() {
            if (edgeDir == 0 || !edgeArmed || !hid.connected() || ++edgeSteps > 60) return;
            // 1.16: at the left and top edges the cursor sits on Nuvio's side bar and top bar, which take the
            // arrows and the wheel instead of the row or page. First step: the cursor steps back in a little
            // (the phone's own idea of where it is stays at the edge, so the scrolling goes on).
            if (edgeSteps == 1 && edgeDir == 1) {
                hid.move(0, 160);
                h.postDelayed(this, 150);
                return;
            }
            if (edgeDir == 1) hid.scroll(1, 0);
            else if (edgeDir == 2) hid.scroll(-1, 0);
            else return;
            h.postDelayed(this, 300);
        }
    };

    // MARK: - Views.Remote (the touchpad, arrows and skip strip)

    @Override public void key(String k) {
        if (tv.connected()) tv.key(k); else withTv(k, () -> tv.key(k));
        if (k.equals("KEY_VOLUP") || k.equals("KEY_VOLDOWN") || k.equals("KEY_MUTE")) rereadVolumeSoon();   // 1.0.1: two-finger swipes
    }
    @Override public void press(String k) { if (tv.connected()) tv.press(k); }
    @Override public void release(String k) { tv.release(k); }   // 0.23-beta.6: queued if the connection is down
    @Override public void mouse(int dx, int dy) { if (tv.connected()) tv.mouseMove(dx, dy); }
    @Override public void click() { if (tv.connected()) tv.click(); else withTv("click", tv::click); }

    @Override public void playPause() {
        tick();
        if (ytMode()) {   // 0.23-beta.18: YouTube's own play and pause, so the icon and the bar stay right
            if (ytNow.playing()) Lounge.get(this).pause(); else Lounge.get(this).play();
            return;
        }
        if (!tv.connected()) { notSent(); return; }
        Actions.playPause(this);
        if (playIcon != null) playIcon.setImageDrawable(Icons.of(Actions.playing ? Icons.PAUSE : Icons.PLAY, ui.dark ? 0xFF111111 : Color.WHITE, true));
    }

    @Override public void tick() {
        lastUse = SystemClockNow();
        if (openPlan != null) cancelOpenPlan(null);   // 1.0: you chose something: Free My TV isn't opened over it
        if (prefs.vibration()) Views.tick(root, true);
    }

    // MARK: - Lifecycle: connected only while open

    private boolean isResumed;

    @Override protected void onResume() {
        super.onResume();
        isResumed = true;
        shown = true;
        lastShown = System.currentTimeMillis();
        askNotifyOnce();
        h.removeCallbacks(letGo);
        tv.addListener(this);
        if (tv.host().isEmpty()) { showSetup(); return; }
        if (tv.connected()) { tv.checkAlive(); checkNowOnTv(true); h.post(readVolume); tv.startVolumeEvents(); }
        else tv.connect();
        h.removeCallbacks(volumeTick);
        h.postDelayed(volumeTick, 1000);   // 1.0.1
        Lounge.get(this).start(ytListener);   // 0.23-beta.18: only when linked
        updateSub();
        h.post(subTick);
        updateRemoteMode();
        hid.start(btPermitted());
        tv.forgetInputChannel();   // asked again each time the app opens
        updateShakeWatch();
        updateWarmGyro();
        updateNowWatch();
        try { registerReceiver(bluetoothState, new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)); } catch (RuntimeException ignored) {}
        h.removeCallbacks(autoPoll);
        h.postDelayed(autoPoll, 1500);
    }

    @Override protected void onPause() {
        super.onPause();
        tv.releaseHeld();   // 0.23-beta.5: nothing stays held on the TV when the app goes away
        isResumed = false;
        h.removeCallbacks(volumeTick);   // 1.0.1: volume reads and events only while the app is on screen
        tv.stopVolumeEvents();
        setPointing(false);
        updateWarmGyro();   // 0.23-beta.9: the warm gyro rests while the app is away
        updateNowWatch();
        shown = false;
        lastShown = System.currentTimeMillis();
    }

    @Override protected void onStop() {
        super.onStop();
        tv.removeListener(this);
        h.removeCallbacks(subTick);
        h.removeCallbacks(screenTimeout);
        h.removeCallbacks(autoPoll);
        h.removeCallbacks(readVolume);   // 0.23-beta.18
        try { unregisterReceiver(bluetoothState); } catch (RuntimeException ignored) {}
        setPointing(false);
        stopEdgeScroll();
        if (sensors != null) sensors.unregisterListener(shake);
        if (!prefs.remoteMode()) Lounge.get(this).stop();   // 0.23-beta.18
        autoApp = "";
        // 1.18: the remote's buttons in the notifications and on the lock screen while the TV is on.
        if (tv.connected()) Controls.show(this);
        // 1.8: stays connected (the TV and the Bluetooth mouse) for 3 minutes after the app goes away or the screen
        // turns off, so coming back is instant; then lets go, as before.
        h.removeCallbacks(letGo);
        h.postDelayed(letGo, LinkService.running ? prefs.keepConnectedMin() * 60_000L : 180_000);
    }

    private final Runnable letGo = () -> { if (!isResumed) { hid.stop(); tv.disconnect(); Lounge.get(this).stop(); LinkService.stop(this); } };

    private int retries;

    /** 0.23-beta.19: a new toast replaces the one showing, so quick taps never leave a queue of stale ones. */
    private Toast lastToast;
    private String lastToastText = "";
    private long lastToastAt;

    private void toast(String s) {
        if (lastToast != null) lastToast.cancel();
        lastToast = Toast.makeText(this, s, Toast.LENGTH_SHORT);
        lastToast.show();
        lastToastText = s;
        lastToastAt = SystemClockNow();
    }

    /** The same text at most every 30 s (a hint that would come back with every redraw). */
    private void toastOnce(String s) {
        if (s.equals(lastToastText) && SystemClockNow() - lastToastAt < 30_000) return;
        toast(s);
    }

    // MARK: - 1.18: the remote away from the app

    private static final int NOTIFY = 77;

    /** Once: the notification permission the lock-screen controls need (Android 13 and newer). */
    private void askNotifyOnce() {
        if (Build.VERSION.SDK_INT < 33 || !prefs.lockControls() || Controls.allowed(this)) return;
        android.content.SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
        if (sp.getBoolean("askedNotify", false)) return;
        sp.edit().putBoolean("askedNotify", true).apply();
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFY);
    }

    private void addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            android.app.StatusBarManager sb = getSystemService(android.app.StatusBarManager.class);
            if (sb != null) {
                sb.requestAddTileService(new android.content.ComponentName(this, RemoteTile.class), "TV remote",
                        android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_notify), getMainExecutor(),
                        r -> {});
                return;
            }
        }
        toast("Pull down the panel, tap the pencil (Edit), then drag “TV remote” in");
    }

    /**
     * Samsung's IP Control (the TV's "IP Remote" setting): the documented way installers' control systems switch a
     * Samsung TV's input. Paired once: the TV asks "Allow?".
     */
    private void pairIpControl() {
        new AlertDialog.Builder(this).setTitle("Instant inputs (IP Remote)")
                .setMessage("1. On the TV: Settings, All Settings, Connection, Network, Expert Settings, IP Remote: On.\n\n"
                        + "2. Tap Pair here, then choose Allow on the TV with its remote (within 30 seconds).\n\n"
                        + "Inputs then switch straight away. Pairing again from another app or device "
                        + "replaces this pairing.")
                .setPositiveButton("Pair", (d, w) -> {
                    toast("Choose Allow on the TV");
                    tv.pairIpControl(ok -> toast(ok ? "Paired: inputs now switch directly"
                            : "Not paired. Is IP Remote on? Settings > Connection log says more."));
                })
                .setNegativeButton("Cancel", null).show();
    }
}
