package io.tizenremote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/**
 * 1.18: what a tile and the lock-screen controls do, in one place, so both behave the same: an input by the fastest
 * route (IP Control, then the local channel, then Free My TV, then the TV's own key), an app straight by its id.
 */
final class Actions {
    private Actions() {}

    private static final Handler main = new Handler(Looper.getMainLooper());

    /** Play and Pause are two keys on the TV: which one comes next, shared by the app and the lock-screen controls. */
    static volatile boolean playing = true;

    /** Only the latest press of an input acts: an earlier press still on its way gives up its fallback. */
    private static int inputPress;

    interface Say { void say(String message); }

    static String idOf(String entry) { int i = entry.indexOf('|'); return i < 0 ? entry : entry.substring(0, i); }
    static String nameOf(String entry) { int i = entry.indexOf('|'); return i < 0 ? entry : entry.substring(i + 1); }

    /** Opens a tile's entry ("input:3|PC" or "app.id|Name"). */
    static void open(Context c, String entry, Say say) {
        Tv tv = Tv.get(c);
        String id = idOf(entry);
        if (id.isEmpty()) return;   // 0.23: an empty pinned slot
        if (id.startsWith("input:")) { openInput(c, id, say); return; }
        tv.launch(id, ok -> { if (!ok) say.say("The TV didn't open " + nameOf(entry)); });
        Prefs p = new Prefs(c);
        p.lastApp(entry);
        p.opened(entry);
    }

    static void openInput(Context c, String id, Say say) {
        Tv tv = Tv.get(c);
        int port;
        try { port = Integer.parseInt(id.substring(6)); } catch (NumberFormatException e) { return; }
        int press = ++inputPress;
        tv.switchInput(port, direct -> {
            if (direct) return;
            if (press != inputPress) return;
            if (tv.hasFmt() && (port == 3 || port == 4)) {
                // Free My TV's shelf starts with PC (HDMI 3) and PS5 (HDMI 4): it opens an input by the port's number.
                tv.launch(Tv.FREE_MY_TV, ok -> {
                    if (!ok) { say.say("The TV didn't open Free My TV"); return; }
                    waitForFmt(tv, 0, () -> {
                        if (press != inputPress) return;
                        tv.whenConnected(3000, () -> tv.key("KEY_" + port));
                    }, say);
                });
                return;
            }
            tv.whenConnected(3000, () -> { if (press == inputPress) tv.key("KEY_HDMI" + port); });   // 1.0.1: after a reconnect
        });
    }

    /** Calls then() once Free My TV is in front (asked every 0.25 s, up to 6 s), plus 0.65 s for it to settle. */
    private static void waitForFmt(Tv tv, int tries, Runnable then, Say say) {
        tv.visible(Tv.FREE_MY_TV, v -> {
            if (Boolean.TRUE.equals(v)) { main.postDelayed(then, 650); return; }
            if (tries >= 24) { say.say("Free My TV didn't come up"); return; }
            main.postDelayed(() -> waitForFmt(tv, tries + 1, then, say), 250);
        });
    }

    /** Home: Free My TV where it's installed, else Samsung's home. */
    static void home(Context c) {
        Tv tv = Tv.get(c);
        if (tv.hasFmt()) tv.launch(Tv.FREE_MY_TV, ok -> { if (!ok) tv.key("KEY_HOME"); });
        else tv.key("KEY_HOME");
    }

    /**
     * The volume by the step in Settings. 1.0.1: an exact level only while the TV's level is known and fresh (read, set
     * or heard within 3 s, or kept current by the TV's volume events), never with a soundbar; otherwise the TV's own
     * volume keys, so a stale number can't jump the sound. The level is read again 0.3 s after each change.
     */
    static void volume(Context c, int dir) {
        Tv tv = Tv.get(c);
        int step = new Prefs(c).volumeStep();
        if (tv.volumeFresh(3000)) {
            int to = Math.max(0, Math.min(100, tv.knownVolume + dir * step));
            tv.knownVolume = to;
            tv.setVolume(to);
        } else {
            for (int i = 0; i < step; i++) tv.key(dir > 0 ? "KEY_VOLUP" : "KEY_VOLDOWN");
        }
        rereadVolume(c);
    }

    private static Tv rereadTv;
    private static final Runnable reread = () -> { if (rereadTv != null) rereadTv.volume(v -> {}); };

    static void rereadVolume(Context c) {
        rereadTv = Tv.get(c);
        main.removeCallbacks(reread);
        main.postDelayed(reread, 300);
    }

    static void playPause(Context c) {
        Tv.get(c).key(playing ? "KEY_PAUSE" : "KEY_PLAY");
        playing = !playing;
    }
}
