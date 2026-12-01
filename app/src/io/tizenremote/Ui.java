package io.tizenremote;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colours (one dark and one light set, one accent) and small view helpers. */
final class Ui {
    final Context c;
    final boolean dark, black;
    final float d;

    final int bg, surface, surface2, line, text, text2, text3, accent, accentText, accentSoft, danger;
    /** The pad's own colour and the trays' (a step off the background). */
    final int pad, tray;

    /** The accent choices (0.23): blue, violet, teal, green, amber, red, pink; 0 is the phone's wallpaper colour. */
    static final int[] ACCENTS = {0xFF3B6EF0, 0xFF8B5CF6, 0xFF14B8A6, 0xFF22C55E, 0xFFF59E0B, 0xFFEF4444, 0xFFEC4899};
    static final String[] ACCENT_NAMES = {"Blue", "Violet", "Teal", "Green", "Amber", "Red", "Pink"};

    /** 0.23: theme light, dark or black; following the phone, light when it's light; black while Remote mode is on. */
    Ui(Context c, Prefs p) {
        this(c, p.theme(), p.followPhone(), p.blackInRemoteMode() && p.remoteMode(), p.accent());
    }

    Ui(Context c, String theme, boolean followPhone, boolean forceBlack, int accentChoice) {
        this.c = c;
        d = c.getResources().getDisplayMetrics().density;
        boolean night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        String t = theme;
        if (followPhone) t = night ? ("light".equals(theme) ? "dark" : theme) : "light";
        if (forceBlack) t = "black";
        dark = !"light".equals(t);
        black = "black".equals(t);
        if (black) {
            bg = 0xFF000000; surface = 0xFF141417; surface2 = 0xFF1F1F23; line = 0xFF222227;
            text = 0xFFF5F5F7; text2 = 0xFFAEAEB2; text3 = 0xFF6E6E73;
            pad = 0xFF0B0B0D; tray = 0xFF0B0B0D;
        } else if (dark) {
            bg = 0xFF0D0D10; surface = 0xFF1C1C20; surface2 = 0xFF26262C; line = 0xFF2C2C33;
            text = 0xFFF5F5F7; text2 = 0xFFAEAEB2; text3 = 0xFF6E6E73;
            pad = 0xFF18181C; tray = 0xFF16161B;
        } else {
            bg = 0xFFF2F2F7; surface = 0xFFFFFFFF; surface2 = 0xFFE5E5EA; line = 0xFFD8D8DE;
            text = 0xFF1C1C1E; text2 = 0xFF5A5A60; text3 = 0xFF9A9AA0;
            pad = 0xFFFFFFFF; tray = 0xFFEEEEF3;
        }
        accent = accentChoice != 0 ? accentChoice : wallpaperAccent(c);
        accentText = Color.WHITE; danger = 0xFFFF453A;
        accentSoft = mix(accent, bg, dark ? 0.22f : 0.14f);
    }

    /** The phone's own accent from its wallpaper (Android 12 and newer); blue before that. */
    static int wallpaperAccent(Context c) {
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            try { return c.getResources().getColor(android.R.color.system_accent1_500, null); } catch (RuntimeException ignored) {}
        }
        return ACCENTS[0];
    }

    /** a over b, a's share f (0 to 1), opaque. */
    static int mix(int a, int b, float f) {
        int r = Math.round(Color.red(a) * f + Color.red(b) * (1 - f));
        int g = Math.round(Color.green(a) * f + Color.green(b) * (1 - f));
        int bl = Math.round(Color.blue(a) * f + Color.blue(b) * (1 - f));
        return Color.rgb(r, g, bl);
    }

    static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    int dp(float v) { return Math.round(v * d); }

    GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    GradientDrawable outlined(int color, float radiusDp, int stroke) {
        GradientDrawable g = round(color, radiusDp);
        g.setStroke(dp(1.5f), stroke);
        return g;
    }

    /** A rounded background that shows a ripple when pressed. */
    android.graphics.drawable.Drawable pressable(int color, float radiusDp) {
        int ripple = dark ? 0x33FFFFFF : 0x22000000;
        return new RippleDrawable(ColorStateList.valueOf(ripple), round(color, radiusDp), round(Color.WHITE, radiusDp));
    }

    TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif" + (bold ? "-medium" : ""), Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        return t;
    }

    ImageView icon(String svg, int color, boolean fill, int sizeDp) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(Icons.of(svg, color, fill));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    /** A button: icon above a small label, on a rounded surface. */
    LinearLayout button(String svg, String label, int bgColor, int fg) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pressable(bgColor, 20));
        b.addView(icon(svg, fg, false, 24));
        if (label != null) {
            TextView t = text(label, 12, fg == accentText ? accentText : text2, false);
            t.setPadding(0, dp(4), 0, 0);
            t.setGravity(Gravity.CENTER);
            b.addView(t, new LinearLayout.LayoutParams(-2, -2));
        }
        b.setClickable(true);
        b.setFocusable(true);
        b.setContentDescription(label);
        return b;
    }

    static LinearLayout.LayoutParams weight(float w, int heightPx) {
        return new LinearLayout.LayoutParams(0, heightPx, w);
    }

    LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, float l, float t, float r, float b) {
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    LinearLayout row() {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    LinearLayout column() {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.VERTICAL);
        return r;
    }

    static void gap(LinearLayout parent, View v, int gapPx) {
        if (parent.getChildCount() > 0) {
            View spacer = new View(parent.getContext());
            parent.addView(spacer, parent.getOrientation() == LinearLayout.HORIZONTAL
                    ? new LinearLayout.LayoutParams(gapPx, 1) : new LinearLayout.LayoutParams(1, gapPx));
        }
        parent.addView(v);
    }
}
