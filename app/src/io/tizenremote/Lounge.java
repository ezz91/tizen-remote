package io.tizenremote;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 0.23-beta.18: the optional YouTube link. YouTube's own "Link with TV code" (the TV app's Settings), as phones use it
 * to cast: the 12-digit code gives a lounge token and a screen id, kept on the phone only. A lounge session as a
 * remote named "Tizen Remote" then hears what the TV's YouTube plays (nowPlaying, onStateChange) and can seek, play and
 * pause it. No Google account, no sign-in. The protocol as the open-source pyytlounge, casttube and iSponsorBlockTV
 * use it. Everything runs off the main thread; any failure just means no YouTube card (the remote works as before).
 * Tokens are never logged.
 */
final class Lounge {

    /** What YouTube on the TV is playing: times in seconds as of {@code at} (uptime ms). */
    static final class Now {
        final String videoId;
        final double time, duration;
        /** YouTube's states: -1 not started, 0 ended, 1 playing, 2 paused, 3 buffering. */
        final int state;
        final long at;
        final String title, channel;

        Now(String videoId, double time, double duration, int state, long at, String title, String channel) {
            this.videoId = videoId; this.time = time; this.duration = duration; this.state = state; this.at = at;
            this.title = title; this.channel = channel;
        }

        boolean playing() { return state == 1 || state == 3; }

        /** The position now, moved on from {@code at} while it plays. */
        double position() {
            double p = time + (state == 1 ? (SystemClock.uptimeMillis() - at) / 1000.0 : 0);
            return duration > 0 ? Math.min(p, duration) : p;
        }

        Now with(double t, double d, int s) { return new Now(videoId, t, d, s, SystemClock.uptimeMillis(), title, channel); }
        Now named(String t, String c) { return new Now(videoId, time, duration, state, at, t, c); }
    }

    interface Listener { void onYouTube(Now now); }

    private static final String BASE = "https://www.youtube.com/api/lounge";
    private static final String NAME = "Tizen Remote";

    private static Lounge instance;

    static synchronized Lounge get(Context c) {
        if (instance == null) instance = new Lounge(c.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService loop = Executors.newSingleThreadExecutor();
    private final ExecutorService lane = Executors.newSingleThreadExecutor();
    private final Map<String, String[]> names = new HashMap<>();

    private volatile boolean running;
    private volatile int generation;
    private volatile String sid, gsession;
    private volatile long aid = -1;
    private volatile int ofs, rid = 1;
    private volatile Listener listener;
    private volatile Now now;
    private volatile HttpURLConnection polling;

    private Lounge(Context c) {
        context = c;
        prefs = c.getSharedPreferences("youtube", Context.MODE_PRIVATE);
    }

    private void log(String s) { Tv.get(context).log("YouTube link: " + s); }

    boolean linked() { return !prefs.getString("screenId", "").isEmpty(); }

    /** The TV's name as YouTube knows it ("" when not linked). */
    String screenName() { return prefs.getString("screenName", ""); }

    Now now() { return now; }

    /** 0.23-beta.19: where the link is, in plain words, for the card on Playing ("" when not linked). */
    private volatile String status = "";

    String status() { return linked() ? status : ""; }

    private void status(String s) {
        if (s.equals(status)) return;
        status = s;
        Listener l = listener;
        if (l != null) main.post(() -> l.onYouTube(now));
    }

    /** Event types already logged in this session (each once). */
    private final java.util.Set<String> seen = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    private String deviceId() {
        String id = prefs.getString("deviceId", "");
        if (id.isEmpty()) { id = UUID.randomUUID().toString(); prefs.edit().putString("deviceId", id).apply(); }
        return id;
    }

    // MARK: - Linking

    /** Pairs with the code the TV's YouTube shows; done(true, the TV's name) or done(false, why) on the main thread. */
    void pair(String code, java.util.function.BiConsumer<Boolean, String> done) {
        String digits = code.replaceAll("[^0-9]", "");
        lane.execute(() -> {
            boolean ok = false;
            String said;
            try {
                JSONObject r = new JSONObject(post(BASE + "/pairing/get_screen", form("pairing_code", digits)));
                JSONObject s = r.optJSONObject("screen");
                String screenId = s == null ? "" : s.optString("screenId"), token = s == null ? "" : s.optString("loungeToken");
                if (screenId.isEmpty() || token.isEmpty()) {
                    said = "YouTube didn't accept that code. Check it on the TV and try again.";
                } else {
                    String name = s.optString("name", "");
                    prefs.edit().putString("screenId", screenId).putString("token", token)
                            .putLong("expires", s.optLong("expiration", 0)).putString("screenName", name).apply();
                    ok = true;
                    said = name;
                    log("pairing ok" + (name.isEmpty() ? "" : " (" + name + ")"));
                }
            } catch (HttpError e) {
                said = e.code == 404 || e.code == 400 ? "YouTube didn't accept that code. Check it on the TV and try again."
                        : "YouTube didn't answer (" + e.code + "). Try again in a moment.";
                log("pairing refused (HTTP " + e.code + ")");
            } catch (Exception e) {
                said = "Couldn't reach YouTube. Check the phone's internet connection.";
                log("pairing failed (" + e.getClass().getSimpleName() + ")");
            }
            boolean res = ok;
            String msg = said;
            main.post(() -> done.accept(res, msg));
        });
    }

    void unlink() {
        stop();
        String device = prefs.getString("deviceId", "");
        prefs.edit().clear().putString("deviceId", device).apply();
        log("unlinked");
    }

    /** A token that's still good for 5 minutes, refreshed from YouTube when it isn't. */
    private String token() throws Exception {
        String token = prefs.getString("token", "");
        long expires = prefs.getLong("expires", 0);
        if (!token.isEmpty() && (expires == 0 || expires - System.currentTimeMillis() > 300_000)) return token;
        JSONObject r = new JSONObject(post(BASE + "/pairing/get_lounge_token_batch", form("screen_ids", prefs.getString("screenId", ""))));
        JSONArray screens = r.optJSONArray("screens");
        JSONObject s = screens == null ? null : screens.optJSONObject(0);
        String fresh = s == null ? "" : s.optString("loungeToken");
        if (fresh.isEmpty()) { log("token refresh: no token in the answer"); throw new IOException("no new token"); }
        prefs.edit().putString("token", fresh).putLong("expires", s.optLong("expiration", 0)).apply();
        log("token refreshed");
        return fresh;
    }

    // MARK: - The session

    /** Listens while linked; the listener hears every change (null: nothing playing, or the link is down). */
    void start(Listener l) {
        listener = l;
        if (!linked() || running) return;
        running = true;
        int g = ++generation;
        loop.execute(() -> run(g));
    }

    /** 1.0: 0 not linked, 1 linked and connecting (or trying again), 2 linked and connected. */
    int linkState() { return !linked() ? 0 : running && connected ? 2 : 1; }

    private volatile boolean connected;

    void stop() {
        connected = false;
        if (!running) return;
        running = false;
        generation++;
        sid = null;
        HttpURLConnection c = polling;
        if (c != null) new Thread(c::disconnect, "lounge-close").start();   // never on the main thread
        status = "";
        setNow(null);
    }

    private void run(int g) {
        int fails = 0;
        while (running && g == generation) {
            try {
                status("Connecting to YouTube…");
                bind();
                connected = true;
                status("Connected. Play something in YouTube on the TV.");
                command("getNowPlaying");   // what's on now, even if nothing changes
                while (running && g == generation && sid != null) {
                    long t0 = SystemClock.uptimeMillis();
                    poll();
                    if (SystemClock.uptimeMillis() - t0 < 1000) Thread.sleep(1000);   // never a tight loop
                    if (fails > 0) { log("connected again"); fails = 0; }
                }
            } catch (Exception e) {
                if (!running || g != generation) break;
                if (e instanceof HttpError && (((HttpError) e).code == 401 || ((HttpError) e).code == 403))
                    prefs.edit().putLong("expires", 1).apply();   // asked for a new token next time
                sid = null;
                connected = false;
                setNow(null);
                String why = e instanceof HttpError ? "HTTP " + ((HttpError) e).code : e.getMessage() != null && e.getMessage().startsWith("no ") ? e.getMessage() : e.getClass().getSimpleName();
                status("Couldn't connect to YouTube (" + why + "). Trying again…");
                if (fails++ == 0) log("not connected (" + why + "); trying again");
                try { Thread.sleep(Math.min(60_000L, 3000L << Math.min(5, fails - 1))); } catch (InterruptedException ie) { break; }
            }
        }
    }

    private Map<String, String> sessionParams() throws Exception {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("name", NAME);
        q.put("loungeIdToken", token());
        q.put("device", "REMOTE_CONTROL");
        q.put("app", "youtube-desktop");
        q.put("VER", "8");
        q.put("v", "2");
        return q;
    }

    /** Opens a session: the answer carries its SID ("c") and gsessionid ("S"), and often what's playing. */
    private void bind() throws Exception {
        aid = -1;
        ofs = 0;
        rid = 1;
        String token = token();
        Map<String, String> q = new LinkedHashMap<>();
        q.put("RID", String.valueOf(rid++));
        q.put("VER", "8");
        q.put("CVER", "1");
        q.put("auth_failure_option", "send_error");
        String body = form("app", "web", "mdx-version", "3", "name", NAME, "id", deviceId(), "device", "REMOTE_CONTROL",
                "capabilities", "que,dsdtr,atp", "method", "setPlaylist", "magnaKey", "cloudPairedDevice", "ui", "false",
                "deviceContext", "user_agent=dunno&window_width_points=&window_height_points=&os_name=android&ms=",
                "theme", "cl", "loungeIdToken", token);
        seen.clear();
        sid = null;
        gsession = null;
        String r;
        try { r = post(BASE + "/bc/bind?" + query(q), body); }
        catch (HttpError e) { log("bind failed (HTTP " + e.code + ")"); throw e; }
        parse(new java.io.StringReader(r));
        if (sid == null || gsession == null) {
            log("bind answered without a session (" + (sid == null ? "no SID" : "no gsessionid") + ", " + r.length() + " characters)");
            throw new IOException("no session");
        }
        log("bind ok");
    }

    /** One long poll: the events as they come, until YouTube ends the answer (then it's asked again). */
    private void poll() throws Exception {
        Map<String, String> q = sessionParams();
        q.put("SID", sid);
        q.put("gsessionid", gsession);
        q.put("AID", String.valueOf(aid));
        q.put("RID", "rpc");
        q.put("CI", "0");
        q.put("TYPE", "xmlhttp");
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + "/bc/bind?" + query(q)).openConnection();
        polling = c;
        try {
            c.setConnectTimeout(10_000);
            c.setReadTimeout(120_000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "Mozilla/5.0");
            int code = c.getResponseCode();
            if (code == 400 || code == 404 || code == 410) { log("session ended (HTTP " + code + "), opening a new one"); sid = null; return; }
            if (code < 200 || code >= 300) throw new HttpError(code);
            parse(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
        } finally {
            polling = null;
            c.disconnect();
        }
    }

    /**
     * YouTube's "browser channel" answer: a line with a length, then a JSON array of events (over one or more lines).
     * 0.23-beta.19: read line by line and parsed as soon as the array is whole, as pyytlounge does, rather than by
     * counting characters (the length counts differently for titles with emoji, which threw the rest off).
     */
    private void parse(Reader in) throws Exception {
        java.io.BufferedReader r = in instanceof java.io.BufferedReader ? (java.io.BufferedReader) in : new java.io.BufferedReader(in);
        StringBuilder chunk = new StringBuilder();
        boolean inChunk = false;
        String line;
        while ((line = r.readLine()) != null) {
            String t = line.trim();
            if (!inChunk) {
                if (t.matches("\\d+")) { inChunk = true; chunk.setLength(0); }
                else if (t.startsWith("[")) { inChunk = true; chunk.setLength(0); chunk.append(line).append('\n'); if (tryEvents(chunk)) inChunk = false; }
                continue;
            }
            if (t.matches("\\d+")) { chunk.setLength(0); continue; }   // a chunk that never closed: start again here
            chunk.append(line).append('\n');
            if (tryEvents(chunk)) inChunk = false;
        }
    }

    private boolean tryEvents(StringBuilder chunk) {
        String t = chunk.toString().trim();
        if (!t.endsWith("]")) return false;
        JSONArray a;
        try { a = new JSONArray(t); } catch (Exception e) { return false; }
        try { events(a); } catch (Exception e) { log("couldn't read an event (" + e.getClass().getSimpleName() + ")"); }
        return true;
    }

    private void events(JSONArray list) {
        for (int i = 0; i < list.length(); i++) {
            JSONArray item = list.optJSONArray(i);
            if (item == null) continue;
            aid = Math.max(aid, item.optLong(0, aid));
            JSONArray ev = item.optJSONArray(1);
            if (ev == null || ev.length() == 0) continue;
            String name = ev.optString(0);
            JSONObject d = ev.optJSONObject(1);
            if (!"noop".equals(name) && seen.add(name)) log("event: " + name);
            switch (name) {
                case "c": sid = ev.optString(1, null); break;
                case "S": gsession = ev.optString(1, null); break;
                case "nowPlaying": {
                    String id = d == null ? "" : d.optString("videoId", "");
                    if (id.isEmpty()) { setNow(null); log("now playing: nothing"); break; }
                    int st = d.has("state") ? state(d) : 1;   // no state given: it's on, so taken as playing
                    playing(id, num(d, "currentTime"), num(d, "duration"), st);
                    log("now playing parsed (state " + st + ", " + Math.round(num(d, "duration")) + " s)");
                    break;
                }
                case "onVideoChanged": {
                    String id = d == null ? "" : d.optString("videoId", "");
                    if (!id.isEmpty()) playing(id, 0, 0, 3);
                    break;
                }
                case "onStateChange": {
                    Now n = now;
                    if (n == null || d == null) break;
                    double dur = num(d, "duration");
                    setNow(n.with(num(d, "currentTime"), dur > 0 ? dur : n.duration, state(d)));
                    break;
                }
                default: break;
            }
        }
    }

    private static double num(JSONObject d, String k) {
        try { return Double.parseDouble(d.optString(k, "0")); } catch (NumberFormatException e) { return 0; }
    }

    private static int state(JSONObject d) {
        try { return Integer.parseInt(d.optString("state", "-1")); } catch (NumberFormatException e) { return -1; }
    }

    private void playing(String id, double t, double d, int s) {
        Now n = now;
        String[] known = names.get(id);
        String title = known != null ? known[0] : n != null && id.equals(n.videoId) ? n.title : "";
        String channel = known != null ? known[1] : n != null && id.equals(n.videoId) ? n.channel : "";
        if (d <= 0 && n != null && id.equals(n.videoId)) d = n.duration;
        setNow(new Now(id, t, d, s, SystemClock.uptimeMillis(), title, channel));
        if (known == null) lane.execute(() -> name(id));
    }

    /** The video's title and channel from YouTube's public oEmbed (no key, no account). */
    private void name(String id) {
        if (names.containsKey(id)) return;
        try {
            String watch = "https://www.youtube.com/watch?v=" + URLEncoder.encode(id, "UTF-8");
            JSONObject o = new JSONObject(get("https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode(watch, "UTF-8")));
            String[] tc = {o.optString("title", ""), o.optString("author_name", "")};
            names.put(id, tc);
            Now n = now;
            if (n != null && id.equals(n.videoId)) setNow(n.named(tc[0], tc[1]));
        } catch (Exception ignored) {}
    }

    private void setNow(Now n) {
        now = n;
        Listener l = listener;
        if (l != null) main.post(() -> l.onYouTube(now));
    }

    // MARK: - Commands

    void play() { Now n = now; if (n != null) setNow(n.with(n.position(), n.duration, 1)); command("play"); }
    void pause() { Now n = now; if (n != null) setNow(n.with(n.position(), n.duration, 2)); command("pause"); }

    void seek(double seconds) {
        Now n = now;
        if (n != null) setNow(n.with(seconds, n.duration, n.state));
        command("seekTo", "newTime", String.format(Locale.ROOT, "%.1f", seconds));
    }

    /** One command into the session, in order, off the main thread; dropped when there's no session. */
    private void command(String sc, String... args) {
        lane.execute(() -> {
            if (sid == null || gsession == null) return;
            try {
                Map<String, String> q = sessionParams();
                q.put("SID", sid);
                q.put("gsessionid", gsession);
                q.put("RID", String.valueOf(rid++));
                q.put("AID", String.valueOf(aid));
                StringBuilder b = new StringBuilder(form("count", "1", "ofs", String.valueOf(ofs++), "req0__sc", sc));
                for (int i = 0; i + 1 < args.length; i += 2) b.append('&').append(form("req0_" + args[i], args[i + 1]));
                post(BASE + "/bc/bind?" + query(q), b.toString());
                if ("getNowPlaying".equals(sc)) log("asked for what's playing");
            } catch (Exception e) {
                log(sc + " not sent (" + (e instanceof HttpError ? "HTTP " + ((HttpError) e).code : e.getClass().getSimpleName()) + ")");
            }
        });
    }

    // MARK: - HTTP

    private static final class HttpError extends IOException {
        final int code;
        HttpError(int code) { super("HTTP " + code); this.code = code; }
    }

    private static String form(String... kv) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (b.length() > 0) b.append('&');
            b.append(URLEncoder.encode(kv[i], "UTF-8")).append('=').append(URLEncoder.encode(kv[i + 1], "UTF-8"));
        }
        return b.toString();
    }

    private static String query(Map<String, String> q) throws IOException {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : q.entrySet()) {
            if (b.length() > 0) b.append('&');
            b.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=').append(URLEncoder.encode(e.getValue(), "UTF-8"));
        }
        return b.toString();
    }

    private static String post(String url, String body) throws IOException { return http("POST", url, body); }
    private static String get(String url) throws IOException { return http("GET", url, null); }

    private static String http(String method, String url, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(10_000);
            c.setReadTimeout(15_000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "Mozilla/5.0");
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                OutputStream o = c.getOutputStream();
                o.write(body.getBytes(StandardCharsets.UTF_8));
                o.close();
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new HttpError(code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) { b.write(buf, 0, n); if (b.size() > 1 << 20) break; }
            return b.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }
}
