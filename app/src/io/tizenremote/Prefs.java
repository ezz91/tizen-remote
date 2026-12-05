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
    /** 1.0: what opens after the remote turns the TV on: "fmt" (Free My TV, where installed), "last" or "home". */
    String afterOn() { return p.getString("afterOn", "fmt"); }
    void afterOn(String v) { p.edit().putString("afterOn", v).apply(); }
    /** 0.23-beta.19: these settings back to their defaults. */
    void reset(String... keys) { SharedPreferences.Editor e = p.edit(); for (String k : keys) e.remove(k); e.apply(); }
    boolean getBool(String key, boolean def) { return p.getBoolean(key, def); }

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

    /** light, dark or black ("auto" before 0.23: dark, following the phone). */
    String theme() { String t = p.getString("theme", "dark"); return "auto".equals(t) ? "dark" : t; }
    void theme(String t) { p.edit().putString("theme", t).apply(); }
    /** 0.23: light when the phone is light, the chosen dark or black when it's dark. On by default (as "auto" was). */
    boolean followPhone() { return p.getBoolean("followPhone", "auto".equals(p.getString("theme", "auto"))); }
    /** 0.23: black while Remote mode is on, whatever the theme. */
    boolean blackInRemoteMode() { return p.getBoolean("blackInRemote", false); }
    /** 0.23: the accent colour (Home, switches, highlights), or 0 for the phone's wallpaper colour (Android 12+). */
    int accent() { return p.getInt("accent", 0xFF3B6EF0); }
    void accent(int c) { p.edit().putInt("accent", c).apply(); }

    /**
     * 0.23: "fresh" for an install that started with no saved TV (first run: the setup and the tour, no owner-specific
     * defaults), "existing" for one that had a TV before this version. Decided once, on the first start of 0.23.
     */
    String install() { return p.getString("install", ""); }
    void install(String k) { p.edit().putString("install", k).apply(); }
    boolean fresh() { return "fresh".equals(install()); }
    boolean onboarded() { return p.getBoolean("onboarded", false); }
    void onboarded(boolean on) { p.edit().putBoolean("onboarded", on).apply(); }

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
    /**
     * 0.23-beta.7: Recent starts again once, without the inputs and entries earlier versions put there.
     */
    void cleanRecentOnce() {
        if (p.getBoolean("recentCleaned7", false)) return;
        p.edit().putBoolean("recentCleaned7", true).apply();
        t().edit().remove("recent").apply();
    }

    /** 0.23-beta.7: a top tile's own name, kept per tile and per input or app (so swapping back keeps it); "" = none. */
    String tileName(int i, String id) { return t().getString("tileName" + i + ":" + id, ""); }
    void tileName(int i, String id, String name) {
        if (name == null || name.trim().isEmpty()) t().edit().remove("tileName" + i + ":" + id).apply();
        else t().edit().putString("tileName" + i + ":" + id, name.trim()).apply();
    }

    /** 0.23-beta.6: Point mode: how many degrees of turn cross the TV's width (Settings > Calibrate pointing). */
    float pointSpanDeg() { return p.getFloat("pointSpanDeg", 30f); }
    void pointSpanDeg(float d) { p.edit().putFloat("pointSpanDeg", d).apply(); }
    /** Point sensitivity in percent (100 = the calibrated span). */
    int pointSensitivity() { return p.getInt("pointSensitivity", 100); }
    void pointSensitivity(int v) { p.edit().putInt("pointSensitivity", v).apply(); }
    /** 0.23-beta.9: the More buttons tab last used: 0 Numbers, 1 Media, 2 TV. */
    int moreTab() { return Math.max(0, Math.min(2, p.getInt("moreTab", 0))); }
    void moreTab(int t) { p.edit().putInt("moreTab", t).apply(); }

    /** 0.23-beta.8: Point mode's steadiness against the hand's tremor: 1 low, 2 medium, 3 high (the default). */
    int steadiness() { return p.getInt("steadiness", 3); }
    void steadiness(int v) { p.edit().putInt("steadiness", v).apply(); }
    /** Point mode: the pointer goes to the middle when the thumb touches the pad. */
    boolean recentreOnTouch() { return p.getBoolean("recentreOnTouch", false); }
    /** The one-finger pad above the volume bar on Playing and Apps (and under the open More buttons). */
    boolean miniPad() { return p.getBoolean("miniPad", true); }
    /** Remote mode: how long the remote stays connected after leaving the app, in minutes. */
    int keepConnectedMin() { return p.getInt("keepConnectedMin", 60); }
    void keepConnectedMin(int m) { p.edit().putInt("keepConnectedMin", m).apply(); }
    /** The newest item of Nuvio's Continue Watching, as the link last sent it (JSON), and when. */
    String nuvioCw() { return t().getString("nuvioCw", ""); }
    void nuvioCw(String json) { t().edit().putString("nuvioCw", json).apply(); }

    /** 0.23-beta.5: a still finger does nothing at all ("Nothing" in Settings > Holding still). */
    boolean holdNothing() { return p.getBoolean("holdNothing", false); }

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

    /** Another TV (or a fresh install), until its tiles are changed: its first three inputs, then YouTube, Netflix and Prime Video. */
    static final String[] OTHER_TV_TILES = {
        "input:1|HDMI 1", "input:2|HDMI 2", "input:3|HDMI 3",
        "9Ur5IzDKqV.TizenYouTube|YouTube", "org.tizen.netflix-app|Netflix", "org.tizen.primevideo|Prime Video"
    };

    /** 0.23: 9 slots: the top bar (0 to 2), then up to 6 pinned apps on Apps (3 to 8; "" is an empty slot). */
    static final int TILES = 9;

    List<String> tiles() {
        String s = t().getString("tiles", "");
        String[] d = firstTv() && !fresh() ? DEFAULT_TILES : OTHER_TV_TILES;
        List<String> l = s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split("\n", -1)));
        while (l.size() < TILES) l.add(l.size() < d.length ? d[l.size()] : "");
        while (l.size() > TILES) l.remove(l.size() - 1);
        // 0.23-beta.18: an entry whose id is blank or invisible is an empty slot, and a pinned app already pinned
        // further up is left out (it drew as a blank tile).
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) {
            String e = cleanEntry(l.get(i)), id = idOf(e);
            if (i >= 3 && !id.isEmpty() && seen.contains(id)) e = "";
            if (!id.isEmpty()) seen.add(id);
            l.set(i, e);
        }
        return l;
    }

    /** 0.23-beta.18: a name or id without invisible characters and without spaces of any kind at either end. */
    static String clean(String s) {
        return s == null ? "" : s.replaceAll("[\\p{Cc}\\p{Cf}]", "").replaceAll("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$", "");
    }

    static String idOf(String e) { int i = e.indexOf('|'); return i < 0 ? e : e.substring(0, i); }

    /** "id|name" cleaned; "" when the id is blank. */
    static String cleanEntry(String e) {
        if (e == null) return "";
        int i = e.indexOf('|');
        String id = clean(i < 0 ? e : e.substring(0, i)), name = i < 0 ? "" : clean(e.substring(i + 1));
        return id.isEmpty() ? "" : id + "|" + name;
    }

    void tiles(List<String> all) { t().edit().putString("tiles", String.join("\n", all)).apply(); }

    void tile(int i, String value) {
        List<String> l = tiles();
        l.set(i, value);
        t().edit().putString("tiles", String.join("\n", l)).apply();
    }

    // Recent apps opened from the remote (newest first) and the app before Home
    List<String> recent() {
        String s = t().getString("recent", "");
        List<String> out = new ArrayList<>(), ids = new ArrayList<>();
        if (s.isEmpty()) return out;
        // 0.23-beta.18: each app once (the same app came back under other names), never a blank id, never an input.
        for (String raw : s.split("\n")) {
            String e = cleanEntry(raw), id = idOf(e);
            if (id.isEmpty() || id.startsWith("input:")) continue;
            int at = ids.indexOf(id);
            if (at < 0) { ids.add(id); out.add(e); }
            else if (out.get(at).endsWith("|") && !e.endsWith("|")) out.set(at, e);   // the one with a name
        }
        return out;
    }

    void opened(String entry) {
        entry = cleanEntry(entry);
        String id = idOf(entry);
        if (id.startsWith("input:") || id.isEmpty()) return;   // 0.23-beta.7: Recent holds apps only
        List<String> l = recent();
        for (int i = l.size() - 1; i >= 0; i--) {
            if (!idOf(l.get(i)).equals(id)) continue;
            if (entry.endsWith("|")) entry = l.get(i);   // 0.23-beta.18: a nameless entry keeps the name known before
            l.remove(i);
        }
        l.add(0, entry);
        while (l.size() > 8) l.remove(l.size() - 1);
        t().edit().putString("recent", String.join("\n", l)).apply();
    }

    /** The app on the TV before Home was pressed, "id|name". */
    String lastApp() { return cleanEntry(t().getString("lastApp", "")); }
    void lastApp(String entry) {
        entry = cleanEntry(entry);
        if (entry.isEmpty()) return;   // 0.23-beta.18: never a blank id
        t().edit().putString("lastApp", entry).putLong("lastAppAt", System.currentTimeMillis()).apply(); }
    /** 0.23: when the app before Home was last opened or left (0 when not known). */
    long lastAppAt() { return t().getLong("lastAppAt", 0); }

    /** 1.18: controls on the lock screen and in the notifications while the TV is on. */
    boolean lockControls() { return p.getBoolean("lockControls", true); }

    long sleepAt() { return p.getLong("sleepAt", 0); }
    void sleepAt(long at) { p.edit().putLong("sleepAt", at).apply(); }


    String tab() { return p.getString("tab", "remote"); }
    void tab(String t) { p.edit().putString("tab", t).apply(); }


    /** Tizen ids of the apps that count as "playing" (a film or video app): the remote opens on Playing for them. */
    static final String[][] PLAYERS = {
        {"NuvioTV001.NuvioTV"}, {"xvvl3S1TT1.TizenTubeStandalone"}, {"xvvl3S1TT1.TizenBrewStandalone"}, {"3201907018807", "org.tizen.netflix-app"},
        {"3201910019365", "org.tizen.primevideo"}, {"111299001912", "9Ur5IzDKqV.TizenYouTube"}, {"DiON6xZMEA.disneyplus"},
        {"Ggl33q588H.MBC"}, {"J5PGJgxrjt.WatchIT"}, {"NuvioTV002.Nuvio"}, {"klciSQIYEM.plex"}, {"IkWsFHtOY9.Stremio"}
    };
}
