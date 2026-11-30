package io.tizenremote;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The remote's own settings (the gear), and what it remembers between uses. */
final class Prefs {
    private final SharedPreferences p;
    private final Context context;

    Prefs(Context c) { context = c.getApplicationContext(); p = c.getSharedPreferences("settings", Context.MODE_PRIVATE); }

    /** The TV in use (Tv's saved TVs): "tv" is the first one added. */
    String slot() { return context.getSharedPreferences("tvs", Context.MODE_PRIVATE).getString("current", "tv"); }
    boolean firstTv() { return "tv".equals(slot()); }

    /** What belongs to one TV (its tiles, recent apps, the way to its inputs); the first TV keeps the old file. */
    private SharedPreferences t() { return firstTv() ? p : context.getSharedPreferences("settings-" + slot(), Context.MODE_PRIVATE); }

    // Remote mode, and which features it switches on
    boolean remoteMode() { return p.getBoolean("remoteMode", false); }
    void remoteMode(boolean on) { p.edit().putBoolean("remoteMode", on).apply(); }
    boolean backGesture() { return p.getBoolean("backGesture", true); }
    boolean volumeKeys() { return p.getBoolean("volumeKeys", true); }
    boolean screenOn() { return p.getBoolean("screenOn", true); }
    void set(String key, boolean v) { p.edit().putBoolean(key, v).apply(); }

    /** Minutes the screen stays on after the last touch while Remote mode keeps it on. */
    int screenMinutes() { return p.getInt("screenMinutes", 10); }
    void screenMinutes(int m) { p.edit().putInt("screenMinutes", m).apply(); }

    boolean pauseOnCall() { return p.getBoolean("pauseOnCall", false); }
    boolean vibration() { return p.getBoolean("vibration", true); }

    /** Holding Home this long opens Samsung's own home. */
    int homeHoldMs() { return p.getInt("homeHoldMs", 2000); }
    void homeHoldMs(int ms) { p.edit().putInt("homeHoldMs", ms).apply(); }

    /** 1 slow, 2 normal, 3 fast: how far a swipe goes per arrow press. */
    int touchSpeed() { return p.getInt("touchSpeed", 2); }
    void touchSpeed(int s) { p.edit().putInt("touchSpeed", s).apply(); }

    /** auto, light or dark. */
    String theme() { return p.getString("theme", "auto"); }
    void theme(String t) { p.edit().putString("theme", t).apply(); }

    /** touchpad, arrows or mouse (1.1's pointer became the mouse). */
    String padMode() {
        String m = p.getString("padMode", "touchpad");
        return "pointer".equals(m) ? "mouse" : m;
    }
    void padMode(String m) {
        SharedPreferences.Editor e = p.edit().putString("padMode", m);
        if (!"mouse".equals(m) && !"point".equals(m)) e.putString("padModeNoMouse", m);
        else e.putString("pointerKind", m);
        e.apply();
    }
    /** The last choice that wasn't the mouse: what streaming apps switch back to. */
    String padModeNoMouse() { return p.getString("padModeNoMouse", "touchpad"); }
    /** Mouse or Point, whichever was picked last: what apps that follow a cursor switch to. */
    String pointerKind() { return p.getString("pointerKind", "mouse"); }
    static boolean pointer(String mode) { return "mouse".equals(mode) || "point".equals(mode); }

    /** 1 slow, 2 normal, 3 fast: Point mode's cursor speed. */
    int pointSpeed() { return p.getInt("pointSpeed", 2); }
    void pointSpeed(int s) { p.edit().putInt("pointSpeed", s).apply(); }

    /** Mouse for Free My TV, Nuvio and the browser, the touchpad (or arrows) for streaming apps. */
    boolean autoMouse() { return p.getBoolean("autoMouse", true); }
    boolean leftHanded() { return p.getBoolean("leftHanded", false); }
    /** The cursor pushed to an edge of the screen and left there scrolls that way. */
    boolean edgeScroll() { return p.getBoolean("edgeScroll", true); }
    /** Scrolling the other way round (Mouse and Point modes). */
    boolean invertScroll() { return p.getBoolean("invertScroll", false); }

    /** How far one press of the phone's volume buttons moves the TV's volume. */
    int volumeStep() { return p.getInt("volumeStep", 5); }
    void volumeStep(int s) { p.edit().putInt("volumeStep", s).apply(); }

    /** What a still half second on the mouse pad does: hold OK, as the TV's remote does (true), or hold the button to drag. */
    boolean mouseHoldOk() { return p.getBoolean("mouseHoldOk", true); }

    /** 1 slow, 2 normal, 3 fast. */
    int mouseSpeed() { return p.getInt("mouseSpeed", 2); }
    void mouseSpeed(int s) { p.edit().putInt("mouseSpeed", s).apply(); }

    /** Apps that follow a mouse: the remote switches to Mouse for them. */
    static final String[][] MOUSE_APPS = {
        {"FreeMyTVio.FreeMyTV"}, {"NuvioTV001.NuvioTV"}, {"NuvioTV002.Nuvio"}, {"org.tizen.browser"}
    };

    // The six tiles (Apps) and the first three on Remote: "input:3" for HDMI 3, else a Tizen app id.
    static final String[] DEFAULT_TILES = {
        "input:3|PC", "input:4|PS5", "NuvioTV001.NuvioTV|Nuvio",
        "xvvl3S1TT1.TizenTubeStandalone|YouTube", "org.tizen.netflix-app|Netflix", "org.tizen.primevideo|Prime Video"
    };

    /** Another TV, until its tiles are changed: its first three inputs, then YouTube, Netflix and Prime Video. */
    static final String[] OTHER_TV_TILES = {
        "input:1|HDMI 1", "input:2|HDMI 2", "input:3|HDMI 3",
        "9Ur5IzDKqV.TizenYouTube|YouTube", "org.tizen.netflix-app|Netflix", "org.tizen.primevideo|Prime Video"
    };

    List<String> tiles() {
        String s = t().getString("tiles", "");
        String[] d = firstTv() ? DEFAULT_TILES : OTHER_TV_TILES;
        if (s.isEmpty()) return new ArrayList<>(Arrays.asList(d));
        List<String> l = new ArrayList<>(Arrays.asList(s.split("\n")));
        while (l.size() < 6) l.add(d[l.size()]);
        return l;
    }

    void tile(int i, String value) {
        List<String> l = tiles();
        l.set(i, value);
        t().edit().putString("tiles", String.join("\n", l)).apply();
    }

    // Recent apps opened from the remote (newest first) and the app before Home
    List<String> recent() {
        String s = t().getString("recent", "");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split("\n")));
    }

    void opened(String entry) {
        List<String> l = recent();
        l.remove(entry);
        l.add(0, entry);
        while (l.size() > 8) l.remove(l.size() - 1);
        t().edit().putString("recent", String.join("\n", l)).apply();
    }

    /** The app on the TV before Home was pressed, "id|name". */
    String lastApp() { return t().getString("lastApp", ""); }
    void lastApp(String entry) { t().edit().putString("lastApp", entry).apply(); }

    /** 1.18: controls on the lock screen and in the notifications while the TV is on. */
    boolean lockControls() { return p.getBoolean("lockControls", true); }

    long sleepAt() { return p.getLong("sleepAt", 0); }
    void sleepAt(long at) { p.edit().putLong("sleepAt", at).apply(); }

    long leftAt() { return p.getLong("leftAt", 0); }
    void leftAt(long at) { p.edit().putLong("leftAt", at).apply(); }

    String tab() { return p.getString("tab", "remote"); }
    void tab(String t) { p.edit().putString("tab", t).apply(); }

    boolean hintsSeen() { return p.getInt("hints", 0) >= 5; }
    void hintShown() { p.edit().putInt("hints", p.getInt("hints", 0) + 1).apply(); }

    /** Tizen ids of the apps that count as "playing" (a film or video app): the remote opens on Playing for them. */
    static final String[][] PLAYERS = {
        {"NuvioTV001.NuvioTV"}, {"xvvl3S1TT1.TizenTubeStandalone"}, {"3201907018807", "org.tizen.netflix-app"},
        {"3201910019365", "org.tizen.primevideo"}, {"111299001912", "9Ur5IzDKqV.TizenYouTube"}, {"DiON6xZMEA.disneyplus"},
        {"Ggl33q588H.MBC"}, {"J5PGJgxrjt.WatchIT"}, {"NuvioTV002.Nuvio"}, {"klciSQIYEM.plex"}, {"IkWsFHtOY9.Stremio"}
    };
}
