package io.tizenremote;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.List;

/**
 * Line icons drawn from small SVG paths on a 24x24 grid (as in the mockups), stroked in the text colour. The parser
 * knows M L H V C Q A Z (absolute and relative), enough for these icons.
 */
final class Icons {
    private Icons() {}

    static final String BACK = "M9 14L4 9l5-5 M4 9h10a6 6 0 0 1 0 12h-2";
    static final String HOME = "M3 11l9-7 9 7 M5 10v10h14V10";
    static final String KEYBOARD = "M5 6h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2z M7 10h.01 M11 10h.01 M15 10h.01 M7 14h10";
    static final String POWER = "M12 3v8 M6.3 7.3A8 8 0 1 0 17.7 7.3";
    static final String GEAR = "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z";
    static final String REMOTE = "M10 2h4a3 3 0 0 1 3 3v14a3 3 0 0 1-3 3h-4a3 3 0 0 1-3-3V5a3 3 0 0 1 3-3z M12 7a2 2 0 1 0 0 4a2 2 0 1 0 0-4z";
    static final String PLAY = "M7 4l13 8-13 8z";
    static final String PAUSE = "M7 5h3v14H7z M14 5h3v14h-3z";
    static final String APPS = "M5 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z M15 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z M5 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z M15 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z";
    static final String MONITOR = "M5 4h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z M8 20h8 M12 16v4";
    static final String GAMEPAD = "M6 8h12a4 4 0 0 1 4 4v1a4 4 0 0 1-7 2.6H9A4 4 0 0 1 2 13v-1a4 4 0 0 1 4-4z M7 11v3 M5.5 12.5h3 M16 12h.01 M18 13.5h.01";
    static final String APP = "M8 5l11 7-11 7z";
    static final String VOL_DOWN = "M11 5L6 9H3v6h3l5 4z";
    static final String VOL_UP = "M11 5L6 9H3v6h3l5 4z M15.5 8.5a5 5 0 0 1 0 7 M18.5 5.5a9 9 0 0 1 0 13";
    static final String MUTE = "M11 5L6 9H3v6h3l5 4z M22 9l-6 6 M16 9l6 6";
    static final String REWIND = "M11 17l-5-5 5-5 M18 17l-5-5 5-5";
    static final String FORWARD = "M13 17l5-5-5-5 M6 17l5-5-5-5";
    static final String CONTROLS = "M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z M7 15h10";
    static final String SKIP = "M5 4l10 8-10 8z M19 5v14";
    static final String UP = "M6 15l6-6 6 6";
    static final String DOWN = "M6 9l6 6 6-6";
    static final String LEFT = "M15 6l-6 6 6 6";
    static final String RIGHT = "M9 6l6 6-6 6";
    static final String CLOSE = "M6 6l12 12 M18 6L6 18";
    static final String SEARCH = "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14z M20 20l-4-4";
    static final String MIC = "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3z M5 11a7 7 0 0 0 14 0 M12 18v3";
    static final String PASTE = "M9 3h6v4H9z M7 5H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-1";
    static final String TOUCHPAD = "M6 5h12a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V8a3 3 0 0 1 3-3z";
    static final String DPAD = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z";
    static final String POINTER = "M5 3l14 8-6 2-3 6z";
    static final String MOUSE = "M12 3a6 6 0 0 1 6 6v6a6 6 0 0 1-12 0V9a6 6 0 0 1 6-6z M12 7v4";
    static final String PHONE = "M8 3h8a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M11 18h2 M21 8a6 6 0 0 1 0 8";
    static final String MOON = "M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z";
    static final String CHEVRON = "M9 6l6 6-6 6";
    // 0.23
    static final String SUBTITLES = "M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z M7 15h4 M13 15h4 M7 11h10";
    static final String AUDIO = "M4 10v4 M8 7v10 M12 4v16 M16 8v8 M20 11v2";
    static final String STOP = "M7 7h10v10H7z";
    static final String DOTS = "M8 6.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z M16 6.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z M8 14.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z M16 14.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z";
    static final String CLOCK = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z M12 7v5l3 2";
    static final String SOURCE = "M4 6h16v10H4z M9 20h6 M12 16v4 M15 9l3 2-3 2";
    static final String GUIDE = "M4 5h16v14H4z M4 9h16 M9 9v10";
    static final String INFO = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z M12 11v5 M12 8h.01";
    static final String MENU = "M4 7h16 M4 12h16 M4 17h16";
    static final String LIST = "M8 7h12 M8 12h12 M8 17h12 M4 7h.01 M4 12h.01 M4 17h.01";
    static final String EXIT = "M10 4H5v16h5 M14 8l4 4-4 4 M18 12H9";
    static final String PLUS = "M12 5v14 M5 12h14";
    static final String MINUS = "M5 12h14";
    static final String CHECK = "M6 12l4 4 8-8";
    // 0.23-beta.7
    static final String INVERT = "M8 4v16 M4 8l4-4 4 4 M16 20V4 M12 16l4 4 4-4";
    static final String HAND = "M8 13V5.5a1.5 1.5 0 0 1 3 0V12 M11 11V4.5a1.5 1.5 0 0 1 3 0V12 M14 11.5V6a1.5 1.5 0 0 1 3 0v8a6 6 0 0 1-6 6h-1a5 5 0 0 1-4-2l-2.6-3.9a1.5 1.5 0 0 1 2.5-1.6L8 15";
    // 0.23-beta.9
    static final String PRECH = "M9 14L4 9l5-5 M4 9h11a5 5 0 0 1 0 10h-3";
    static final String TELETEXT = "M4 5h16v14H4z M7 9h10 M7 12h10 M7 15h6";
    static final String PEN ="M4 20h4L19 9l-4-4L4 16z M14 6l4 4";

    /** An icon in the given colour, stroked (filled for solid shapes such as play and pause). */
    static Drawable of(String svg, int color, boolean fill) {
        return new IconDrawable(parse(svg), color, fill);
    }

    static final class IconDrawable extends Drawable {
        private final Path path;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path scaled = new Path();
        private final android.graphics.Matrix m = new android.graphics.Matrix();

        IconDrawable(Path path, int color, boolean fill) {
            this.path = path;
            paint.setColor(color);
            paint.setStyle(fill ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void setColor(int c) { paint.setColor(c); invalidateSelf(); }

        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height(), s = Math.min(w, h) / 24f;
            m.reset();
            m.setScale(s, s);
            m.postTranslate(getBounds().left + (w - 24 * s) / 2f, getBounds().top + (h - 24 * s) / 2f);
            path.transform(m, scaled);
            paint.setStrokeWidth(2f * s);
            c.drawPath(scaled, paint);
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    // MARK: - SVG path parsing

    static Path parse(String d) {
        Path p = new Path();
        List<String> t = tokens(d);
        int i = 0;
        char cmd = 'M';
        float x = 0, y = 0, sx = 0, sy = 0;
        while (i < t.size()) {
            String tok = t.get(i);
            if (Character.isLetter(tok.charAt(0))) { cmd = tok.charAt(0); i++; if (cmd == 'Z' || cmd == 'z') { p.close(); x = sx; y = sy; continue; } }
            boolean rel = Character.isLowerCase(cmd);
            switch (Character.toUpperCase(cmd)) {
                case 'M': {
                    float nx = f(t, i++), ny = f(t, i++);
                    if (rel) { nx += x; ny += y; }
                    p.moveTo(nx, ny); x = sx = nx; y = sy = ny;
                    cmd = rel ? 'l' : 'L';
                    break;
                }
                case 'L': {
                    float nx = f(t, i++), ny = f(t, i++);
                    if (rel) { nx += x; ny += y; }
                    p.lineTo(nx, ny); x = nx; y = ny;
                    break;
                }
                case 'H': { float nx = f(t, i++); if (rel) nx += x; p.lineTo(nx, y); x = nx; break; }
                case 'V': { float ny = f(t, i++); if (rel) ny += y; p.lineTo(x, ny); y = ny; break; }
                case 'C': {
                    float x1 = f(t, i++), y1 = f(t, i++), x2 = f(t, i++), y2 = f(t, i++), nx = f(t, i++), ny = f(t, i++);
                    if (rel) { x1 += x; y1 += y; x2 += x; y2 += y; nx += x; ny += y; }
                    p.cubicTo(x1, y1, x2, y2, nx, ny); x = nx; y = ny;
                    break;
                }
                case 'Q': {
                    float x1 = f(t, i++), y1 = f(t, i++), nx = f(t, i++), ny = f(t, i++);
                    if (rel) { x1 += x; y1 += y; nx += x; ny += y; }
                    p.quadTo(x1, y1, nx, ny); x = nx; y = ny;
                    break;
                }
                case 'A': {
                    float rx = f(t, i++), ry = f(t, i++), rot = f(t, i++);
                    boolean large = f(t, i++) != 0, sweep = f(t, i++) != 0;
                    float nx = f(t, i++), ny = f(t, i++);
                    if (rel) { nx += x; ny += y; }
                    arc(p, x, y, nx, ny, rx, ry, rot, large, sweep);
                    x = nx; y = ny;
                    break;
                }
                default: i++;
            }
        }
        return p;
    }

    private static float f(List<String> t, int i) { return i < t.size() ? Float.parseFloat(t.get(i)) : 0; }

    private static List<String> tokens(String d) {
        List<String> out = new ArrayList<>();
        StringBuilder num = new StringBuilder();
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            if (Character.isLetter(c) && c != 'e') {
                flush(num, out);
                out.add(String.valueOf(c));
            } else if (c == '-' && num.length() > 0 && num.charAt(num.length() - 1) != 'e') {
                flush(num, out);
                num.append(c);
            } else if (c == '.' && num.indexOf(".") >= 0) {
                flush(num, out);
                num.append(c);
            } else if (c == ',' || c == ' ') {
                flush(num, out);
            } else {
                num.append(c);
            }
        }
        flush(num, out);
        return out;
    }

    private static void flush(StringBuilder num, List<String> out) {
        if (num.length() > 0) {
            String s = num.toString();
            if (s.startsWith(".")) s = "0" + s;
            if (s.startsWith("-.")) s = "-0" + s.substring(1);
            out.add(s);
            num.setLength(0);
        }
    }

    /** SVG's endpoint arc as Android's centre arc (the conversion from the SVG specification, appendix F.6). */
    private static void arc(Path p, float x1, float y1, float x2, float y2, float rx, float ry, float rotDeg,
                            boolean large, boolean sweep) {
        if (rx == 0 || ry == 0) { p.lineTo(x2, y2); return; }
        double phi = Math.toRadians(rotDeg), cos = Math.cos(phi), sin = Math.sin(phi);
        double dx = (x1 - x2) / 2.0, dy = (y1 - y2) / 2.0;
        double x1p = cos * dx + sin * dy, y1p = -sin * dx + cos * dy;
        double rxs = Math.abs(rx), rys = Math.abs(ry);
        double lambda = (x1p * x1p) / (rxs * rxs) + (y1p * y1p) / (rys * rys);
        if (lambda > 1) { double s = Math.sqrt(lambda); rxs *= s; rys *= s; }
        double num = rxs * rxs * rys * rys - rxs * rxs * y1p * y1p - rys * rys * x1p * x1p;
        double den = rxs * rxs * y1p * y1p + rys * rys * x1p * x1p;
        double coef = (large == sweep ? -1 : 1) * Math.sqrt(Math.max(0, num / den));
        double cxp = coef * (rxs * y1p / rys), cyp = coef * (-rys * x1p / rxs);
        double cx = cos * cxp - sin * cyp + (x1 + x2) / 2.0, cy = sin * cxp + cos * cyp + (y1 + y2) / 2.0;
        double start = Math.atan2((y1p - cyp) / rys, (x1p - cxp) / rxs);
        double end = Math.atan2((-y1p - cyp) / rys, (-x1p - cxp) / rxs);
        double sweepAngle = end - start;
        if (sweep && sweepAngle < 0) sweepAngle += 2 * Math.PI;
        if (!sweep && sweepAngle > 0) sweepAngle -= 2 * Math.PI;
        RectF oval = new RectF((float) (cx - rxs), (float) (cy - rys), (float) (cx + rxs), (float) (cy + rys));
        p.arcTo(oval, (float) Math.toDegrees(start), (float) Math.toDegrees(sweepAngle), false);
    }
}
