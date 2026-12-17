package io.tizenremote;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * A Samsung TV over Samsung's own remote-control connection (the one SmartThings uses):
 * wss://TV:8002/api/v2/channels/samsung.remote.control. The first connection makes the TV ask "Allow?"; its answer
 * carries a token, kept so it never asks again. Everything the TV sends comes back to the listeners on the main thread.
 */
final class Tv {

    static final String NAME = "Tizen Remote";
    static final String FREE_MY_TV = "FreeMyTVio.FreeMyTV";

    enum State { IDLE, CONNECTING, WAITING_FOR_ALLOW, CONNECTED, OFF, FAILED }

    interface Listener {
        default void onState(State state, String detail) {}
        default void onImeStart(String text) {}
        default void onImeEnd() {}
        default void onApps(List<App> apps) {}
        /** 1.0.1: the TV's volume (or -1 when unknown) and mute (null when not known) changed. Main thread. */
        default void onVolume(int level, Boolean mute) {}
    }

    /** An installed app as the TV lists it. */
    static final class App {
        final String id, name, iconPath;
        final int type;   // 2: web app (launched as DEEP_LINK), 4: native (NATIVE_LAUNCH)
        App(String id, String name, int type, String iconPath) { this.id = id; this.name = name; this.type = type; this.iconPath = iconPath; }
    }

    private static Tv instance;

    static synchronized Tv get(Context c) {
        if (instance == null) instance = new Tv(c.getApplicationContext());
        return instance;
    }

    private final Context context;
    /** Saved TVs: "current" names the one in use, "slots" all of them; each keeps its own file ("tv" is the first). */
    private final SharedPreferences tvs;
    private volatile SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = counted(Executors.newSingleThreadExecutor());
    private final ExecutorService side = counted(Executors.newFixedThreadPool(4));
    /** The Mouse auto-switch's checks, kept apart so they never hold up an app opening. */
    private final ExecutorService background = Executors.newFixedThreadPool(2);
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, List<Callback<byte[]>>> iconWaiters = new HashMap<>();
    private volatile Ws ws;
    private volatile State state = State.IDLE;
    private volatile String detail = "";
    private volatile List<App> apps = new ArrayList<>();
    private int generation;

    interface Callback<T> { void done(T value); }

    // MARK: - 1.22: knowing when a press has gone out (for the lock-screen controls)

    /** Work queued or running on the lanes that send to the TV. */
    private static final java.util.concurrent.atomic.AtomicInteger busy = new java.util.concurrent.atomic.AtomicInteger();

    /** The same executor, counting its work in busy. */
    private static ExecutorService counted(ExecutorService base) {
        return new java.util.concurrent.AbstractExecutorService() {
            @Override public void execute(Runnable r) {
                busy.incrementAndGet();
                try {
                    base.execute(() -> { try { r.run(); } finally { busy.decrementAndGet(); } });
                } catch (RuntimeException e) { busy.decrementAndGet(); throw e; }
            }
            @Override public void shutdown() { base.shutdown(); }
            @Override public List<Runnable> shutdownNow() { return base.shutdownNow(); }
            @Override public boolean isShutdown() { return base.isShutdown(); }
            @Override public boolean isTerminated() { return base.isTerminated(); }
            @Override public boolean awaitTermination(long t, TimeUnit u) throws InterruptedException { return base.awaitTermination(t, u); }
        };
    }

    /** Nothing left to send: no work on the lanes, not connecting, and no press waiting for a connection that can come. */
    private boolean idle() {
        if (busy.get() > 0 || state == State.CONNECTING || state == State.WAITING_FOR_ALLOW) return false;
        boolean waiting;
        synchronized (pending) { waiting = !pending.isEmpty(); }
        return !waiting || state == State.OFF || state == State.FAILED;
    }

    /**
     * Calls done (on the main thread) once what was asked has gone out to the TV, seen idle twice 0.1 s apart (a lane's
     * answer can queue more work), or after maxMs at the latest.
     */
    void whenIdle(Runnable done, long maxMs) {
        long end = System.currentTimeMillis() + maxMs;
        main.postDelayed(new Runnable() {
            boolean once;
            @Override public void run() {
                boolean now = idle();
                if ((now && once) || System.currentTimeMillis() >= end) { done.run(); return; }
                once = now;
                main.postDelayed(this, 100);
            }
        }, 100);
    }

    private Tv(Context c) {
        context = c;
        tvs = c.getSharedPreferences("tvs", Context.MODE_PRIVATE);
        prefs = c.getSharedPreferences(slot(), Context.MODE_PRIVATE);
    }

    // MARK: - Saved TVs

    String slot() { return tvs.getString("current", "tv"); }

    List<String> slots() {
        List<String> l = new ArrayList<>();
        for (String x : tvs.getString("slots", "tv").split(",")) if (!x.isEmpty()) l.add(x);
        if (!l.contains(slot())) l.add(slot());
        return l;
    }

    private SharedPreferences slotPrefs(String slot) { return context.getSharedPreferences(slot, Context.MODE_PRIVATE); }
    String nameOf(String slot) { return slotPrefs(slot).getString("name", slotPrefs(slot).getString("host", "New TV")); }
    String hostOf(String slot) { return slotPrefs(slot).getString("host", ""); }

    /** A new, empty TV (set up next with its address). */
    String newSlot() {
        List<String> l = slots();
        int n = 2;
        while (l.contains("tv" + n)) n++;
        l.add("tv" + n);
        tvs.edit().putString("slots", String.join(",", l)).apply();
        return "tv" + n;
    }

    /** Switches to another saved TV: its own address, pairing, apps and inputs. */
    void useSlot(String slot) {
        disconnect();
        List<String> l = slots();
        if (!l.contains(slot)) l.add(slot);
        tvs.edit().putString("current", slot).putString("slots", String.join(",", l)).apply();
        prefs = slotPrefs(slot);
        apps = new ArrayList<>();
        tileIds.clear();
        bffMissing = false;
        bffWorked = false;
        state = State.IDLE;
    }

    void removeSlot(String slot) {
        slotPrefs(slot).edit().clear().apply();
        context.getSharedPreferences("settings-" + slot, Context.MODE_PRIVATE).edit().clear().apply();
        List<String> l = slots();
        l.remove(slot);
        if (l.isEmpty()) l.add("tv");
        tvs.edit().putString("slots", String.join(",", l)).apply();
        if (slot.equals(slot())) useSlot(l.get(0));
    }

    /** Whether Free My TV is on this TV (Home opens it, PC and PS5 can go through it); else Samsung's home. */
    boolean hasFmt() { return prefs.getBoolean("hasFmt", slot().equals("tv") && !freshInstall()); }

    /** 0.23: an install that started with no saved TV assumes nothing about the TV (Free My TV, its Bluetooth name). */
    private boolean freshInstall() {
        return "fresh".equals(context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("install", ""));
    }

    /** The TV's own name for an input (from its home screen, e.g. a console's name over HDMI-CEC), or "". */
    String inputName(int port) { return prefs.getString("inputName" + port, ""); }

    // MARK: - What the phone keeps about the TV

    String host() { return prefs.getString("host", ""); }
    String tvName() { return prefs.getString("name", "TV"); }
    String mac() { return prefs.getString("mac", ""); }
    boolean paired() { return !prefs.getString("token", "").isEmpty(); }
    State state() { return state; }
    String detail() { return detail; }
    List<App> apps() { return apps; }

    void setHost(String host) {
        if (!host.equals(host())) prefs.edit().putString("host", host).remove("token").apply();
    }

    void forget() { prefs.edit().clear().apply(); disconnect(); }

    private boolean refusedOnce;

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    private void setState(State s, String why) {
        state = s;
        detail = why == null ? "" : why;
        main.post(() -> { for (Listener l : listeners) l.onState(s, detail); });
    }

    // MARK: - Connecting

    /** Connects if not already connected; finds the TV again on the network when its address changed. */
    void connect() {
        if (host().isEmpty()) return;
        if (ws != null && ws.isOpen()) return;
        final int gen = ++generation;
        setState(State.CONNECTING, "");
        net.execute(() -> {
            if (gen != generation) return;
            JSONObject info = info(host(), 2500);
            if (info == null) {
                // Not answering: off, or a new address from the router. Look for the same TV by its Wi-Fi address.
                String found = findAgain();
                if (found != null && !found.equals(host())) {
                    prefs.edit().putString("host", found).apply();
                    info = info(found, 2500);
                }
            }
            if (info == null) { offBy = "8001 not answering (connect)"; setState(State.OFF, "The TV isn't answering. It may be off."); return; }
            saveInfo(info);
            JSONObject device = info.optJSONObject("device");
            if (device != null && "standby".equalsIgnoreCase(device.optString("PowerState"))) {
                offBy = "8001 said standby (connect)";
                setState(State.OFF, "The TV is in standby.");
                return;
            }
            contact("8001");
            openSocket(gen);
        });
    }

    private void saveInfo(JSONObject info) {
        JSONObject d = info.optJSONObject("device");
        SharedPreferences.Editor e = prefs.edit();
        String name = d != null ? d.optString("name", info.optString("name")) : info.optString("name");
        if (!name.isEmpty()) e.putString("name", name.replace("[TV] ", ""));
        if (d != null) {
            if (!d.optString("wifiMac").isEmpty()) e.putString("mac", d.optString("wifiMac"));
            rememberMacs(d, e);
            if (!d.optString("modelName").isEmpty()) e.putString("model", d.optString("modelName"));
            if (!d.optString("networkType").isEmpty()) e.putString("netType", d.optString("networkType"));
            if (!d.optString("id").isEmpty()) e.putString("id", d.optString("id"));
        }
        e.apply();
    }

    private void openSocket(int gen) {
        String name = Ws.b64(NAME.getBytes(StandardCharsets.UTF_8));
        String path = "/api/v2/channels/samsung.remote.control?name=" + enc(name);
        String token = prefs.getString("token", "");
        if (!token.isEmpty()) path += "&token=" + enc(token);
        else setState(State.WAITING_FOR_ALLOW, "Accept “Allow” on the TV with its remote.");
        try {
            // While the TV asks "Allow?", it may hold its answer until someone chooses: a long wait then.
            Ws socket = Ws.open(host(), 8002, path, true, token.isEmpty() ? 45000 : 5000, new Ws.Listener() {
                public void onText(String text) { handle(text, gen); }
                public void onClosed(String why) {
                    if (gen != generation) return;
                    ws = null;
                    if (state == State.CONNECTED || state == State.WAITING_FOR_ALLOW || state == State.CONNECTING)
                        setState(State.FAILED, "Connection to the TV lost.");
                }
            });
            if (gen != generation) { socket.close(); return; }
            ws = socket;
        } catch (IOException e) {
            log("connect failed: " + e.getMessage());
            setState(State.FAILED, "Couldn't connect to the TV (" + e.getMessage() + ").");
        }
    }

    private void handle(String text, int gen) {
        if (gen != generation) return;
        JSONObject m;
        try { m = new JSONObject(text); } catch (Exception e) { return; }
        String event = m.optString("event");
        JSONObject data = m.optJSONObject("data");
        // 0.23-beta.18: only what isn't routine (errors, refusals), not every message
        if (event.contains("error") || event.contains("unauthorized") || event.contains("timeOut"))
            log("TV: " + (text.length() > 200 ? text.substring(0, 200) : text));
        switch (event) {
            case "ms.channel.connect": {
                refusedOnce = false;
                String token = data != null ? data.optString("token") : "";
                log(token.isEmpty() ? "Connected with the saved permission" : (paired() ? "Connected" : "New permission from the TV (Allow)"));
                if (!token.isEmpty()) prefs.edit().putString("token", token).apply();
                contact("8002");
                setState(State.CONNECTED, "");
                flushPending();
                main.removeCallbacks(keepAlive);
                main.postDelayed(keepAlive, 20_000);
                requestApps();
                probeApps();
                loadTiles();
                break;
            }
            case "ms.channel.unauthorized":
            case "ms.channel.timeOut": {
                // 1.21: a TV still starting up can refuse a good token. The first refusal keeps it and tries again
                // in 4 seconds; only a second one in a row drops it (the TV then asks Allow).
                boolean had = !prefs.getString("token", "").isEmpty();
                if (had && !refusedOnce) {
                    refusedOnce = true;
                    log("TV refused the saved permission (" + event + "): keeping it, trying again in 4 s");
                    disconnect();
                    main.postDelayed(this::connect, 4000);
                    break;
                }
                refusedOnce = false;
                log("TV refused the permission twice (" + event + "): it will ask Allow again");
                prefs.edit().remove("token").apply();
                setState(State.FAILED, "The TV didn't allow the connection. Try again and choose Allow on the TV.");
                disconnect();
                break;
            }
            case "ms.remote.imeStart": {
                String t = decode(m.optString("data"));
                main.post(() -> { for (Listener l : listeners) l.onImeStart(t); });
                break;
            }
            case "ms.remote.imeEnd":
            case "ms.remote.imeDone":
                main.post(() -> { for (Listener l : listeners) l.onImeEnd(); });
                break;
            case "ed.installedApp.get": {
                JSONArray list = data != null ? data.optJSONArray("data") : null;
                if (list == null) break;
                List<App> out = new ArrayList<>();
                for (int i = 0; i < list.length(); i++) {
                    JSONObject a = list.optJSONObject(i);
                    if (a == null) continue;
                    out.add(new App(a.optString("appId"), a.optString("name"), a.optInt("app_type", 2), a.optString("icon")));
                }
                apps = out;
                main.post(() -> { for (Listener l : listeners) l.onApps(out); });
                break;
            }
            case "ed.apps.icon": {
                String path = data != null ? data.optString("iconPath") : "";
                String image = data != null ? data.optString("imageBase64") : "";
                byte[] bytes = null;
                try { if (!image.isEmpty()) bytes = java.util.Base64.getDecoder().decode(image); } catch (IllegalArgumentException ignored) {}
                List<Callback<byte[]>> waiting;
                synchronized (iconWaiters) { waiting = iconWaiters.remove(path); }
                if (waiting != null) {
                    byte[] b = bytes;
                    main.post(() -> { for (Callback<byte[]> c : waiting) c.done(b); });
                }
                break;
            }
            default:
                break;
        }
    }

    private static String decode(String maybeB64) {
        if (maybeB64 == null || maybeB64.isEmpty()) return "";
        try { return new String(java.util.Base64.getDecoder().decode(maybeB64), StandardCharsets.UTF_8); }
        catch (IllegalArgumentException e) { return maybeB64; }
    }

    /** 1.18: lets go of the connection, if this process made one (for the lock-screen controls). */
    static synchronized void disconnectIfAny() { if (instance != null) instance.disconnect(); }

    void disconnect() {
        generation++;
        Ws w = ws;
        ws = null;
        if (w != null) net.execute(w::close);
        if (state != State.OFF) state = State.IDLE;
    }

    boolean connected() { return state == State.CONNECTED && ws != null && ws.isOpen(); }

    /**
     * Whether the connection still works, checked when the app comes back: a socket can look open after the phone
     * slept while the TV has long let it go. Pings, and reconnects at once if no answer comes within 1.2 s. A ping
     * every 20 s while connected keeps the line from going idle.
     */
    void checkAlive() {
        Ws w = ws;
        if (w == null || !w.isOpen()) { connect(); return; }
        if (System.currentTimeMillis() - w.heardAt < 15_000) return;
        long asked = System.currentTimeMillis();
        net.execute(() -> {
            if (!w.ping()) { main.post(this::reconnectNow); return; }
            main.postDelayed(() -> {
                if (ws == w && w.heardAt < asked) { log("connection: no answer to a ping, reconnecting"); reconnectNow(); }
            }, 1200);
        });
    }

    private void reconnectNow() {
        Ws w = ws;
        generation++;
        ws = null;
        if (w != null) net.execute(w::close);
        state = State.IDLE;
        connect();
    }

    private final Runnable keepAlive = new Runnable() {
        @Override public void run() {
            Ws w = ws;
            if (w == null || !w.isOpen() || state != State.CONNECTED) return;
            net.execute(w::ping);
            main.postDelayed(this, 20_000);
        }
    };

    // MARK: - Sending

    /** Sent while the connection was down: kept a few seconds and sent once it's back, so a press isn't lost. */
    private final java.util.ArrayDeque<Object[]> pending = new java.util.ArrayDeque<>();

    private void send(JSONObject o) {
        Ws w = ws;
        String s = o.toString();
        if (w == null || !w.isOpen()) {
            if (!replayable(o)) {
                log("not sent (no connection): " + describe(o));
                if (!host().isEmpty() && state != State.CONNECTING && state != State.WAITING_FOR_ALLOW) main.post(this::connect);
                return;
            }
            synchronized (pending) {
                pending.add(new Object[]{System.currentTimeMillis(), s});
                // Over 20: the oldest that isn't a Release goes (a Release must always reach the TV, 0.23-beta.5).
                while (pending.size() > 20) {
                    Object[] drop = null;
                    for (Object[] q : pending) if (!isRelease((String) q[1])) { drop = q; break; }
                    if (drop == null) break;
                    pending.remove(drop);
                }
            }
            if (isRelease(s)) log("queued until the connection is back: " + describe(o));
            if (!host().isEmpty() && state != State.CONNECTING && state != State.WAITING_FOR_ALLOW) main.post(this::connect);
            return;
        }
        net.execute(() -> w.send(s));
    }

    /**
     * 1.22: only a plain key press or typed text waits for the connection. A Press, a mouse move, Power and an input
     * key are dropped: sent seconds late they could turn the TV off or change its input after you had moved on.
     * 0.23-beta.5: a Release always waits, however long, and is always sent: dropped, it left the TV holding the key
     * (OK repeating by itself after the finger was up).
     */
    private static boolean replayable(JSONObject o) {
        JSONObject p = o.optJSONObject("params");
        if (p == null || !"ms.remote.control".equals(o.optString("method"))) return false;
        String type = p.optString("TypeOfRemote");
        if ("SendInputString".equals(type) || "SendInputEnd".equals(type)) return true;
        if ("SendRemoteKey".equals(type) && "Release".equals(p.optString("Cmd"))) return true;
        if (!"SendRemoteKey".equals(type) || !"Click".equals(p.optString("Cmd"))) return false;
        String key = p.optString("DataOfCmd");
        return !key.equals("KEY_POWER") && !key.equals("KEY_POWEROFF") && !key.startsWith("KEY_HDMI");
    }

    private static String describe(JSONObject o) {
        JSONObject p = o.optJSONObject("params");
        if (p == null) return o.optString("method");
        String key = p.optString("DataOfCmd");
        return p.optString("TypeOfRemote", p.optString("event")) + (key.isEmpty() || "base64".equals(key) ? "" : " " + p.optString("Cmd") + " " + key);
    }

    private void flushPending() {
        Ws w = ws;
        if (w == null) return;
        long now = System.currentTimeMillis();
        List<String> out = new ArrayList<>();
        synchronized (pending) {
            for (Object[] o : pending) if (now - (Long) o[0] < 6000 || isRelease((String) o[1])) out.add((String) o[1]);
            pending.clear();
        }
        if (!out.isEmpty()) log("sent " + out.size() + " held while reconnecting");
        for (String s : out) net.execute(() -> w.send(s));
    }

    private static JSONObject remote(String type, Object... kv) {
        try {
            JSONObject p = new JSONObject();
            for (int i = 0; i + 1 < kv.length; i += 2) p.put((String) kv[i], kv[i + 1]);
            p.put("TypeOfRemote", type);
            return new JSONObject().put("method", "ms.remote.control").put("params", p);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    void key(String key) { send(remote("SendRemoteKey", "Cmd", "Click", "DataOfCmd", key, "Option", "false")); }
    void press(String key) { held.add(key); send(remote("SendRemoteKey", "Cmd", "Press", "DataOfCmd", key, "Option", "false")); }
    void release(String key) { held.remove(key); send(remote("SendRemoteKey", "Cmd", "Release", "DataOfCmd", key, "Option", "false")); }

    /** 0.23-beta.5: keys pressed and not yet released (a held OK), so leaving the app can let them go. */
    private final java.util.Set<String> held = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Releases every key still held (the app going to the background, a touch cancelled). */
    void releaseHeld() {
        for (String k : new ArrayList<>(held)) { log("released on leaving: " + k); release(k); }
    }

    private static boolean isRelease(String json) { return json.contains("\"Cmd\":\"Release\""); }

    /** The whole text of the TV's search box, as typed so far. */
    void text(String text) {
        send(remote("SendInputString", "Cmd", Ws.b64(text.getBytes(StandardCharsets.UTF_8)), "DataOfCmd", "base64"));
    }

    void textDone() { send(remote("SendInputEnd")); }

    void mouseMove(int dx, int dy) {
        try {
            JSONObject pos = new JSONObject().put("x", dx).put("y", dy).put("Time", "0");
            send(remote("ProcessMouseDevice", "Cmd", "Move", "Position", pos));
        } catch (Exception ignored) {}
    }

    void click() { send(remote("ProcessMouseDevice", "Cmd", "LeftClick")); }

    private void emit(String event, JSONObject data) {
        try {
            JSONObject p = new JSONObject().put("event", event).put("to", "host");
            if (data != null) p.put("data", data);
            send(new JSONObject().put("method", "ms.channel.emit").put("params", p));
        } catch (Exception ignored) {}
    }

    void requestApps() { emit("ed.installedApp.get", null); }

    /** Opens an app by its Tizen id; type from the TV's list (web apps as DEEP_LINK, the rest NATIVE_LAUNCH). */
    /**
     * Opens an app. Samsung's TV server on port 8001 does it (POST /api/v2/applications/<id>), by an app's Smart Hub
     * number for store apps and by its Tizen id for the others; on the test TV (a Q80C) the remote channel's ed.apps.launch did
     * nothing. That one is still sent when the server refuses both. done(true) once the TV took it.
     */
    void launch(String appId, Callback<Boolean> done) {
        String h = host();
        List<String> ids = new ArrayList<>();
        String hub = HUB_IDS.get(appId);
        if (hub != null) ids.add(hub);
        ids.add(appId);
        side.execute(() -> {
            boolean ok = false;
            for (String id : ids) {
                String r = http("POST", "http://" + h + ":8001/api/v2/applications/" + enc(id), "", null, 3000);
                log("launch " + id + (r != null ? ": accepted" : ": refused"));
                if (r != null) { ok = true; break; }
            }
            String tile = tileIds.get(appId);
            if (!ok && tile != null) {
                try { ok = Boolean.TRUE.equals(withChannel(h, (w, in) -> isOk(request(w, in, "launch.app", new JSONObject().put("requestId", tile), "9")))); }
                catch (Exception ignored) {}
                log("launch " + tile + " through the home screen: " + (ok ? "ok" : "refused"));
            }
            if (!ok) {
                int type = 2;
                for (App a : apps) if (a.id.equals(appId)) { type = a.type; break; }
                try {
                    JSONObject d = new JSONObject().put("appId", appId).put("action_type", type == 4 ? "NATIVE_LAUNCH" : "DEEP_LINK").put("metaTag", "");
                    emit("ed.apps.launch", d);
                } catch (Exception ignored) {}
            }
            boolean result = ok;
            if (done != null) main.post(() -> done.done(result));
        });
    }

    void launch(String appId) { launch(appId, null); }

    /** Store apps' Smart Hub numbers, which the TV's server knows them by (from Free My TV's list). */
    static final Map<String, String> HUB_IDS = new HashMap<>();
    static {
        HUB_IDS.put("org.tizen.netflix-app", "3201907018807");
        HUB_IDS.put("org.tizen.primevideo", "3201910019365");
        HUB_IDS.put("9Ur5IzDKqV.TizenYouTube", "111299001912");
        HUB_IDS.put("MCmYXNxgcu.DisneyPlus", "3201901017640");
        HUB_IDS.put("rJeHak5zRg.Spotify", "3201606009684");
        HUB_IDS.put("com.samsung.tv.aria-video", "3201807016597");
        HUB_IDS.put("IkWsFHtOY9.Stremio", "3202306031311");
    }

    /**
     * Apps the TV's server confirms it has, from a list of known ids (the test TV's and common store apps): the remote
     * channel's full list (ed.installedApp.get) went unanswered on the test TV (a Q80C). Merged with that list if it comes.
     */
    void probeApps() {
        String h = host();
        // 1.22: on the background lane: a slow list of checks, never counted as a press still going out.
        background.execute(() -> {
            List<App> found = new ArrayList<>();
            String fmt = http("GET", "http://" + h + ":8001/api/v2/applications/" + FREE_MY_TV, null, null, 1500);
            boolean answers = http("GET", "http://" + h + ":8001/api/v2/", null, null, 1500) != null;
            // 1.21: a TV just woken from a long sleep can be too slow to answer this in time; one miss used to mark
            // Free My TV as missing, so Home went to Samsung's home. Now "missing" takes three misses in a row.
            if (answers) {
                int miss = fmt != null ? 0 : prefs.getInt("fmtMiss", 0) + 1;
                SharedPreferences.Editor e = prefs.edit().putInt("fmtMiss", miss);
                if (fmt != null) e.putBoolean("hasFmt", true);
                else if (miss >= 3) e.putBoolean("hasFmt", false);
                e.apply();
                log("Free My TV on this TV: " + (fmt != null ? "yes" : "no answer (" + miss + " of 3)"));
            }
            for (String[] k : KNOWN_APPS) {
                String body = http("GET", "http://" + h + ":8001/api/v2/applications/" + enc(k[0]), null, null, 1500);
                if (body == null) continue;
                String name = k[1];
                try { String n = new JSONObject(body).optString("name"); if (!n.isEmpty()) name = n; } catch (Exception ignored) {}
                String id = k.length > 2 ? k[2] : k[0];
                found.add(new App(id, name, 2, ""));
            }
            List<App> merged = merge(apps, found);
            apps = merged;
            main.post(() -> { for (Listener l : listeners) l.onApps(merged); });
        });
    }

    /** {id the server knows, name, Tizen id if different}. */
    static final String[][] KNOWN_APPS = {
        {"NuvioTV001.NuvioTV", "Nuvio TV"}, {"NuvioTV002.Nuvio", "Nuvio Legacy"}, {"xvvl3S1TT1.TizenTubeStandalone", "TizenTube"}, {"xvvl3S1TT1.TizenBrewStandalone", "TizenBrew"},
        {"3201907018807", "Netflix", "org.tizen.netflix-app"}, {"3201910019365", "Prime Video", "org.tizen.primevideo"},
        {"111299001912", "YouTube", "9Ur5IzDKqV.TizenYouTube"}, {"DiON6xZMEA.disneyplus", "Disney+"}, {"Ggl33q588H.MBC", "Shahid"},
        {"J5PGJgxrjt.WatchIT", "WATCH IT"}, {"klciSQIYEM.plex", "Plex"}, {"IkWsFHtOY9.Stremio", "Stremio"},
        {"HEPsqFNie0.tvplusstandalone", "Samsung TV Plus"}, {"3201807016597", "Apple TV", "com.samsung.tv.aria-video"},
        {"3201606009684", "Spotify", "rJeHak5zRg.Spotify"}, {"org.tizen.browser", "Internet"}, {"WSRedi0001.WorkspaceRedi", "Workspace"},
        {"25emanual3.emanual", "e-Manual"}, {"3201901017640", "Disney+", "MCmYXNxgcu.DisneyPlus"},
        {"3202203026799", "Xbox", "GHI3a0zMSx.XboxGamePass"}, {"3202302030097", "Crunchyroll", "OGLLvqej7u.CrunchyrollWebApp"}
    };

    // MARK: - Connection log (Settings > Connection log), to see what the TV answers

    private final java.util.LinkedList<String> log = new java.util.LinkedList<>();

    void log(String line) {
        String t = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(new java.util.Date());
        synchronized (log) {
            log.add(t + "  " + (line.length() > 300 ? line.substring(0, 300) + "\u2026" : line));
            while (log.size() > 60) log.removeFirst();
        }
    }

    String logText() {
        synchronized (log) { return String.join("\n", log); }
    }

    void icon(String path, Callback<byte[]> cb) {
        if (path == null || path.isEmpty()) { cb.done(null); return; }
        if (path.startsWith("file:")) {
            side.execute(() -> {
                byte[] b = null;
                try { b = java.nio.file.Files.readAllBytes(new java.io.File(path.substring(5)).toPath()); } catch (Exception ignored) {}
                byte[] r = b;
                main.post(() -> cb.done(r));
            });
            return;
        }
        boolean ask;
        synchronized (iconWaiters) {
            List<Callback<byte[]>> l = iconWaiters.get(path);
            ask = l == null;
            if (ask) { l = new ArrayList<>(); iconWaiters.put(path, l); }
            l.add(cb);
        }
        if (ask) {
            try { emit("ed.apps.icon", new JSONObject().put("iconPath", path)); } catch (Exception ignored) {}
        }
    }

    // MARK: - Over plain HTTP on port 8001

    static JSONObject info(String host, int timeoutMs) {
        String body = http("GET", "http://" + host + ":8001/api/v2/", null, null, timeoutMs);
        if (body == null) return null;
        try { return new JSONObject(body); } catch (Exception e) { return null; }
    }

    // MARK: - Inputs, directly (the TV's local SmartThings channel)

    /**
     * The channel Samsung's SmartThings app uses on the home network (com.samsung.tv.mobilebff, found by the Home
     * Assistant samsungtv_smart project): get.extsources lists the inputs ("s/source.layer.hdmi@HDMI3") and
     * launch.extsource switches to one. Where that list is empty (a 2023 Frame), the home screen's tile for the input
     * does the same through launch.app. No pairing. done(true) once the TV said ok; false sends the caller to Free My
     * TV's route. A TV that doesn't answer the channel isn't asked again until the app is opened again.
     */
    private final ExecutorService bffLane = counted(Executors.newSingleThreadExecutor());
    private volatile boolean bffMissing, bffWorked;

    void switchInput(int port, Callback<Boolean> done) {
        String h = host();
        if (bffMissing && !hasIpControl()) { done.done(false); return; }
        bffLane.execute(() -> {
            boolean ok = false;
            try { ok = switchInputNow(h, port); } catch (Exception e) { log("input channel: " + e); }
            boolean r = ok;
            main.post(() -> done.done(r));
        });
    }

    void forgetInputChannel() { bffMissing = false; }

    interface ChannelWork<T> { T run(Ws w, java.util.concurrent.BlockingQueue<JSONObject> in) throws Exception; }

    /** Opens the local channel, waits for its greeting, runs the work, closes it. null when the TV didn't answer. */
    private <T> T withChannel(String h, ChannelWork<T> work) throws Exception {
        java.util.concurrent.LinkedBlockingQueue<JSONObject> in = new java.util.concurrent.LinkedBlockingQueue<>();
        Ws.Listener l = new Ws.Listener() {
            public void onText(String text) {
                try { in.offer(new JSONObject(text)); } catch (Exception ignored) {}
            }
            public void onClosed(String why) { in.offer(new JSONObject()); }
        };
        String path = "/api/v2/channels/com.samsung.tv.mobilebff?name=" + enc(Ws.b64(NAME.getBytes(StandardCharsets.UTF_8)));
        Ws w = null;
        for (int port2 : new int[]{8002, 8001}) {
            try { w = Ws.open(h, port2, path, port2 == 8002, 2500, l); break; }
            catch (IOException e) { log("input channel on " + port2 + ": " + e.getMessage()); }
        }
        // A TV that answered before is only busy (waking, or opening an app): asked again next time.
        if (w == null) { if (!bffWorked) bffMissing = true; return null; }
        try {
            if (waitFor(in, null, 3000, "ms.channel.connect") == null) {
                log("input channel: no greeting");
                if (!bffWorked) bffMissing = true;
                return null;
            }
            bffWorked = true;
            return work.run(w, in);
        } finally {
            w.close();
        }
    }

    // MARK: - 0.23-beta.4: the Nuvio link (Samsung's app-to-app channel, the one Multiscreen apps use)

    static final String NUVIO_CHANNEL = "io.tizenremote.nuvio";

    /**
     * 0.23-beta.6: one request to our Nuvio build over the channel ({"t":"cw"}, {"t":"play",…}, {"t":"ping"}) and its
     * answer (the reply whose "t" is replyT), or why there was none; on the main thread.
     */
    void nuvioAsk(JSONObject request, String replyT, int waitMs, java.util.function.BiConsumer<String, JSONObject> done) {
        String h = host();
        String what = request.optString("t");
        side.execute(() -> {
            String why = null;
            JSONObject pong = null;
            java.util.concurrent.LinkedBlockingQueue<JSONObject> in = new java.util.concurrent.LinkedBlockingQueue<>();
            Ws.Listener l = new Ws.Listener() {
                public void onText(String text) {
                    try { in.offer(new JSONObject(text)); } catch (Exception ignored) {}
                }
                public void onClosed(String why2) { in.offer(new JSONObject()); }
            };
            String path = "/api/v2/channels/" + NUVIO_CHANNEL + "?name=" + enc(Ws.b64(NAME.getBytes(StandardCharsets.UTF_8)));
            Ws w = null;
            String fail = "";
            for (int port2 : new int[]{8001, 8002}) {
                try { w = Ws.open(h, port2, path, port2 == 8002, 4000, l); break; }
                catch (IOException e) { fail += " " + port2 + ": " + e.getMessage(); log("Nuvio link: can't connect on " + port2 + ": " + e.getMessage()); }
            }
            if (w == null) {
                why = "Can't connect to the TV's channel (" + fail.trim() + ")";
            } else {
                try {
                    long end = System.currentTimeMillis() + waitMs;
                    boolean greeted = false, sent = false;
                    while (why == null && pong == null) {
                        long left = end - System.currentTimeMillis();
                        JSONObject m = left <= 0 ? null : in.poll(Math.min(left, sent ? left : 1500), TimeUnit.MILLISECONDS);
                        if (m == null && !sent) {
                            // No greeting yet: ping anyway (some firmware greets late or not at all).
                            sent = true;
                        } else if (m == null) {
                            why = greeted ? "No reply from Nuvio within " + waitMs / 1000 + " s (is our Nuvio build open on the TV?)"
                                    : "The TV opened the channel but said nothing within 5 s";
                            break;
                        } else if (m.length() == 0) {
                            why = "The TV closed the channel";
                            break;
                        } else {
                            String ev = m.optString("event");
                            if (ev.startsWith("ms.channel.unauthorized") || ev.equals("ms.error")) {
                                why = "The TV refused (" + ev + (m.has("data") ? ": " + m.opt("data") : "") + ")";
                                break;
                            }
                            if (ev.equals("ms.channel.connect")) { greeted = true; sent = true; }
                            else if (ev.equals("nuvio")) {
                                Object d = m.opt("data");
                                JSONObject data = d instanceof JSONObject ? (JSONObject) d : null;
                                if (d instanceof String) { try { data = new JSONObject((String) d); } catch (Exception ignored) {} }
                                if (data != null && replyT.equals(data.optString("t"))) { pong = data; break; }
                                continue;
                            } else continue;
                        }
                        if (sent && (greeted || m == null)) {
                            JSONObject msg = new JSONObject().put("method", "ms.channel.emit").put("params",
                                    new JSONObject().put("event", "nuvio").put("data", request.toString()).put("to", "broadcast"));
                            if (!w.send(msg.toString())) { why = "The channel closed before the " + what + " went out"; break; }
                            end = System.currentTimeMillis() + waitMs;
                            greeted = true;
                        }
                    }
                } catch (Exception e) {
                    why = "Link test failed: " + e;
                } finally {
                    w.close();
                }
            }
            if (pong == null) log("Nuvio link: " + what + ": " + why);   // 0.23-beta.18: failures only
            String r = why;
            JSONObject p = pong;
            main.post(() -> done.accept(r, p));
        });
    }

    // MARK: - 0.23-beta.11: listening to Nuvio ("now": what's playing) while the Playing tab shows

    private volatile Ws nuvioWatchWs;
    private volatile boolean nuvioWatching;
    private volatile java.util.function.Consumer<JSONObject> nuvioNow;
    private final ExecutorService watchLane = Executors.newSingleThreadExecutor();

    /** Joins the Nuvio channel and keeps it (trying again every 5 s) until turned off; "now" messages to the listener. */
    void nuvioWatch(boolean on, java.util.function.Consumer<JSONObject> listener) {
        nuvioNow = listener;
        if (on == nuvioWatching) return;
        nuvioWatching = on;
        // 0.23-beta.12: closed off the main thread. Ws.close() writes a close frame, and network I/O on the main thread
        // throws (NetworkOnMainThreadException): leaving Playing with the link open crashed the app.
        if (!on) { Ws w = nuvioWatchWs; nuvioWatchWs = null; if (w != null) net.execute(w::close); return; }
        watchLane.execute(this::watchLoop);
    }

    private void watchLoop() {
        String path = "/api/v2/channels/" + NUVIO_CHANNEL + "?name=" + enc(Ws.b64(NAME.getBytes(StandardCharsets.UTF_8)));
        while (nuvioWatching) {
            String h = host();
            CountDownLatch closed = new CountDownLatch(1);
            Ws.Listener l = new Ws.Listener() {
                public void onText(String text) {
                    try {
                        JSONObject m = new JSONObject(text);
                        if (!"nuvio".equals(m.optString("event"))) return;
                        Object d = m.opt("data");
                        JSONObject data = d instanceof JSONObject ? (JSONObject) d : d instanceof String ? new JSONObject((String) d) : null;
                        if (data == null || !"now".equals(data.optString("t"))) return;
                        java.util.function.Consumer<JSONObject> c = nuvioNow;
                        if (c != null) main.post(() -> c.accept(data));
                    } catch (Exception ignored) {}
                }
                public void onClosed(String why) { closed.countDown(); }
            };
            Ws w = null;
            for (int port2 : new int[]{8001, 8002}) {
                if (h.isEmpty()) break;
                try { w = Ws.open(h, port2, path, port2 == 8002, 4000, l); break; } catch (IOException ignored) {}
            }
            if (w != null) {
                nuvioWatchWs = w;
                if (!nuvioWatching) w.close();
                try { closed.await(); } catch (InterruptedException e) { return; }
                nuvioWatchWs = null;
            }
            if (!nuvioWatching) return;
            try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
        }
    }

    /** One message to Nuvio ("seek"): on the listening channel when it's open, else on a channel of its own. */
    void nuvioTell(JSONObject request) {
        try {
            JSONObject msg = new JSONObject().put("method", "ms.channel.emit").put("params",
                    new JSONObject().put("event", "nuvio").put("data", request.toString()).put("to", "broadcast"));
            Ws w = nuvioWatchWs;
            if (w != null && w.isOpen()) { String s = msg.toString(); net.execute(() -> w.send(s)); return; }
            nuvioAsk(request, "-", 1500, (why, r) -> {});
        } catch (Exception ignored) {}
    }

    // MARK: - IP Control (the TV's "IP Remote" setting)

    /**
     * Samsung's IP Control for consumer TVs (2020 and newer): JSON-RPC 2.0 over HTTPS on port 1516, opened by
     * Settings > Connection > Network > Expert Settings > IP Remote. createAccessToken makes the TV ask "Allow?" and
     * answers {"result":{"AccessToken":…}}; each call then carries it in params. inputSourceControl
     * {inputSource:"HDMI3"} switches the input. A bad or replaced token answers -32700 or -32010. As documented by
     * the Q-SYS Samsung plugin (bayside-church) and the Home Assistant SamsungTV Smart fork (TheFab21).
     */
    boolean hasIpControl() { return !prefs.getString("ipToken", "").isEmpty(); }

    void pairIpControl(Callback<Boolean> done) {
        String h = host();
        side.execute(() -> {
            JSONObject r = rpc(h, "createAccessToken", null, 35_000);
            JSONObject res = r == null ? null : r.optJSONObject("result");
            String token = res == null ? "" : res.optString("AccessToken");
            if (token.isEmpty()) {
                log("IP Control: pairing " + (r == null ? "got no answer (IP Remote off?)" : "refused: " + r));
            } else {
                prefs.edit().putString("ipToken", token).putInt("ipRefused", 0).apply();
                log("IP Control: paired");
                JSONObject st = rpc(h, "getTVStates", new JSONObject(), 3000);
                log("IP Control: TV states " + st);
            }
            boolean ok = !token.isEmpty();
            main.post(() -> done.done(ok));
        });
    }

    /** One JSON-RPC call to the TV's IP Control; the parsed answer, or null when it didn't answer. */
    private JSONObject rpc(String h, String method, JSONObject params, int timeoutMs) {
        return rpc(h, method, params, timeoutMs, false);
    }

    private JSONObject rpc(String h, String method, JSONObject params, int timeoutMs, boolean quiet) {
        // 1.19: one call at a time: the TV resets overlapping connections on port 1516 (as the Home Assistant
        // SamsungTV Smart fork found).
        synchronized (RPC_LOCK) { return rpcNow(h, method, params, timeoutMs, quiet); }
    }

    private static final Object RPC_LOCK = new Object();

    private JSONObject rpcNow(String h, String method, JSONObject params, int timeoutMs, boolean quiet) {
        javax.net.ssl.HttpsURLConnection c = null;
        try {
            JSONObject p = params == null ? null : params;
            String token = prefs.getString("ipToken", "");
            if (p != null && !token.isEmpty()) p.put("AccessToken", token);
            JSONObject body = new JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", method);
            if (p != null) body.put("params", p);
            c = (javax.net.ssl.HttpsURLConnection) new URL("https://" + h + ":1516/").openConnection();
            c.setSSLSocketFactory(trustTv());
            c.setHostnameVerifier((name, session) -> name.equals(h));   // the TV's own certificate, for its address only
            c.setRequestMethod("POST");
            c.setConnectTimeout(Math.min(timeoutMs, 2000));
            c.setReadTimeout(timeoutMs);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Accept", "application/json");
            c.setDoOutput(true);
            OutputStream o = c.getOutputStream();
            o.write(body.toString().getBytes(StandardCharsets.UTF_8));
            o.close();
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return new JSONObject().put("error", new JSONObject().put("code", code));
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            String t = b.toString("UTF-8").trim();
            return t.isEmpty() ? new JSONObject() : new JSONObject(t);
        } catch (Exception e) {
            if (!quiet) log("IP Control: " + method + ": " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " " + e.getMessage()));
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static javax.net.ssl.SSLSocketFactory tvSsl;

    private static synchronized javax.net.ssl.SSLSocketFactory trustTv() throws Exception {
        if (tvSsl == null) {
            javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
            ctx.init(null, new javax.net.ssl.TrustManager[]{new javax.net.ssl.X509TrustManager() {
                public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a) {}
                public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a) {}
                public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
            }}, null);
            tvSsl = ctx.getSocketFactory();
        }
        return tvSsl;
    }

    /** true once the TV said it switched; false when not paired or it didn't. */
    private boolean switchByIpControl(String h, int port) {
        if (!hasIpControl()) return false;
        long t0 = System.currentTimeMillis();
        JSONObject r;
        try { r = rpc(h, "inputSourceControl", new JSONObject().put("inputSource", "HDMI" + port), 2500); }
        catch (Exception e) { return false; }
        long ms = System.currentTimeMillis() - t0;
        if (r != null && r.has("result")) {
            if (prefs.getInt("ipRefused", 0) != 0) prefs.edit().putInt("ipRefused", 0).apply();
            log("IP Control: HDMI" + port + " ok in " + ms + " ms");
            return true;
        }
        JSONObject err = r == null ? null : r.optJSONObject("error");
        int code = err != null ? err.optInt("code") : r != null ? r.optInt("code") : 0;
        if (code == -32700 || code == -32010) {
            // 1.22: one such answer (a TV still starting up can give one) no longer drops the pairing: two in a row do.
            int bad = prefs.getInt("ipRefused", 0) + 1;
            if (bad >= 2) {
                prefs.edit().remove("ipToken").putInt("ipRefused", 0).apply();
                log("IP Control: the TV refused the pairing twice (" + code + "); pair again in Settings");
            } else {
                prefs.edit().putInt("ipRefused", bad).apply();
                log("IP Control: the TV refused the pairing (" + code + "): keeping it, it counts only if it happens again");
            }
        } else {
            log("IP Control: HDMI" + port + (r == null ? " no answer" : " refused " + r) + " in " + ms + " ms");
        }
        return false;
    }

    /**
     * 1.18: what the TV says it's showing (getTVStates): inputSource ("HDMI3", "TV"), volume, mute, pictureMode
     * ("FilmmakerMode"), soundMode. done(null) when not paired or no answer.
     */
    private volatile int statesFails;
    private volatile long statesNextTry;

    void tvStates(Callback<JSONObject> done) {
        if (!hasIpControl()) { done.done(null); return; }
        // 0.23-beta.17: after 3 failures in a row, asked only every 60 s (and logged once) until it answers again.
        if (statesFails >= 3 && System.currentTimeMillis() < statesNextTry) { done.done(null); return; }
        String h = host();
        background.execute(() -> {
            boolean quiet = statesFails >= 3;
            JSONObject r = rpc(h, "getTVStates", new JSONObject(), 2500, quiet);
            JSONObject res = r == null ? null : r.optJSONObject("result");
            if (res != null) {
                if (statesFails >= 3) log("IP Control: getTVStates answers again");
                statesFails = 0;
                contact("IP Control");
                noteSoundOutput(res);
                int v = res.optInt("volume", -1);
                if (v >= 0 && v <= 100 && res.opt("volume") instanceof Number) noteVolume(v, null);
            } else if (++statesFails >= 3) {
                statesNextTry = System.currentTimeMillis() + 60_000;
                if (statesFails == 3) log("IP Control: getTVStates failed 3 times in a row; asking every 60 s until it answers (not logged again)");
            }
            if (res != null) { SharedPreferences.Editor e = prefs.edit(); rememberMacs(res, e); e.apply(); }   // 0.23-beta.12
            main.post(() -> done.done(res));
        });
    }

    private boolean switchInputNow(String h, int port) throws Exception {
        if (switchByIpControl(h, port)) return true;
        return Boolean.TRUE.equals(switchOnce(h, port));
    }

    /** true switched; false or null (no greeting) when it didn't. */
    private Boolean switchOnce(String h, int port) throws Exception {
        return withChannel(h, (w, in) -> {
            String want = "HDMI" + port;
            // The input's id from last time: straight to the switch, without listing first.
            String known = prefs.getString("input" + port, "");
            // It answers in under a second when it's free: no answer in 1.5 s means it's busy, so Free My TV's
            // route goes at once instead of waiting through the lists too.
            if (!known.isEmpty()) {
                long t0 = System.currentTimeMillis();
                JSONObject a = request(w, in, prefs.getBoolean("inputTile" + port, false) ? "launch.app" : "launch.extsource",
                        new JSONObject().put("requestId", known), "0", 1500);
                long ms = System.currentTimeMillis() - t0;
                if (a == null) { log("input channel: " + known + ": no answer in " + ms + " ms"); return false; }
                if (isOk(a)) { log("input channel: " + known + ": ok in " + ms + " ms"); return true; }
                log("input channel: " + known + " refused, listing again");
            }
            JSONObject a = request(w, in, "get.extsources", null, "1");
            JSONArray list = a == null ? null : a.optJSONArray("response");
            log("input channel: get.extsources " + (list == null ? "no answer" : list.length() + " inputs"));
            if (list == null) return false;
            String id = list == null ? null : matchInput(list, "sourceId", want);
            if (id != null) {
                JSONObject b = request(w, in, "launch.extsource", new JSONObject().put("requestId", id), "2");
                boolean ok = isOk(b);
                log("input channel: launch.extsource " + id + (ok ? ": ok" : ": refused " + b));
                if (ok) { prefs.edit().putString("input" + port, id).putBoolean("inputTile" + port, false).apply(); return true; }
            }
            JSONObject t = request(w, in, "get.apptiles", null, "3");
            JSONArray tiles = t == null ? null : t.optJSONArray("response");
            log("input channel: get.apptiles " + (tiles == null ? "no answer" : tiles.length() + " tiles"));
            String tile = tiles == null ? null : matchInput(tiles, "appId", want);
            if (tile == null) { log("input channel: no " + want + " among them"); return false; }
            JSONObject c = request(w, in, "launch.app", new JSONObject().put("requestId", tile), "4");
            boolean ok = isOk(c);
            log("input channel: launch.app " + tile + (ok ? ": ok" : ": refused " + c));
            if (ok) prefs.edit().putString("input" + port, tile).putBoolean("inputTile" + port, true).apply();
            return ok;
        });
    }

    // MARK: - The TV's home screen: its apps, their icons, its inputs' names (same channel)

    /** Tizen id (or Smart Hub number) -> the home screen's tile id, to open an app there when the server won't. */
    private final Map<String, String> tileIds = new java.util.concurrent.ConcurrentHashMap<>();

    /** Reads the home screen's tiles once per connection: apps with their icons (kept as files), inputs' names. */
    private final ExecutorService tilesLane = Executors.newSingleThreadExecutor();   // apart: never holds up an input

    void loadTiles() {
        String h = host(), slot = slot();
        tilesLane.execute(() -> {
            try {
                List<App> found = withChannel(h, (w, in) -> {
                    JSONObject t = request(w, in, "get.apptiles", null, "t1");
                    JSONArray tiles = t == null ? null : t.optJSONArray("response");
                    if (tiles == null) { log("home tiles: no answer"); return null; }
                    java.io.File dir = new java.io.File(context.getCacheDir(), "icons-" + slot);
                    dir.mkdirs();
                    List<App> out = new ArrayList<>();
                    SharedPreferences.Editor e = prefs.edit();
                    for (int i = 0; i < tiles.length(); i++) {
                        JSONObject o = tiles.optJSONObject(i);
                        if (o == null) continue;
                        String tileId = o.optString("appId"), title = o.optString("title"), iconPath = o.optString("iconPath");
                        int at = tileId.indexOf('@');
                        if (tileId.startsWith("s/source.layer.") && at > 0) {
                            String rest = tileId.substring(at + 1);
                            String port = (rest.contains("/") ? rest.substring(0, rest.indexOf('/')) : rest).replaceAll("[^0-9]", "");
                            if (!port.isEmpty() && !title.isEmpty() && !title.replace(" ", "").equalsIgnoreCase("HDMI" + port))
                                e.putString("inputName" + port, title);
                            continue;
                        }
                        if (!tileId.startsWith("d/webapp@") || at < 0) continue;
                        String id = tizenId(tileId.substring(at + 1));
                        tileIds.put(id, tileId);
                        String file = "";
                        if (!iconPath.isEmpty()) {
                            java.io.File f = new java.io.File(dir, Integer.toHexString(iconPath.hashCode()) + ".png");
                            if (!f.exists()) {
                                JSONObject ic = request(w, in, "get.icon", new JSONObject().put("requestId", iconPath), "i" + i);
                                JSONObject r = ic == null ? null : ic.optJSONObject("response");
                                String b64 = r == null ? "" : r.optString("base64");
                                if (!b64.isEmpty()) {
                                    try { java.nio.file.Files.write(f.toPath(), java.util.Base64.getMimeDecoder().decode(b64)); }
                                    catch (Exception ignored) {}
                                }
                            }
                            if (f.exists()) file = "file:" + f.getAbsolutePath();
                        }
                        out.add(new App(id, title.isEmpty() ? id : title, 2, file));
                    }
                    e.apply();
                    return out;
                });
                if (found == null || !slot.equals(slot())) return;
                List<App> merged = merge(found, apps);
                apps = merged;
                main.post(() -> { for (Listener l : listeners) l.onApps(merged); });
            } catch (Exception e) {
                log("home tiles: " + e);
            }
        });
    }

    /** A Smart Hub number as the Tizen id the rest of the remote uses, where known. */
    private static String tizenId(String id) {
        for (Map.Entry<String, String> e : HUB_IDS.entrySet()) if (e.getValue().equals(id)) return e.getKey();
        for (String[] k : KNOWN_APPS) if (k.length > 2 && k[0].equals(id)) return k[2];
        return id;
    }

    /** Both lists, each app once: the first list's name and icon win, else the second's icon fills in. */
    private List<App> merge(List<App> first, List<App> second) {
        List<App> out = new ArrayList<>(first);
        for (App b : second) {
            int at = -1;
            for (int i = 0; i < out.size(); i++) if (out.get(i).id.equals(b.id)) { at = i; break; }
            // 1.13: the same app under two ids (the home screen's Smart Hub number, the server's Tizen id) showed
            // twice (WATCH IT, MBC Shahid): matched by name too, keeping the id the TV's server opens, with the icon.
            if (at < 0) for (int i = 0; i < out.size(); i++) if (sameName(out.get(i).name, b.name)) { at = i; break; }
            if (at < 0) { out.add(b); continue; }
            App a = out.get(at);
            String icon = a.iconPath.isEmpty() ? b.iconPath : a.iconPath;
            // 0.23-beta.18: a blank or id-only name takes the other list's real one.
            String name = a.name.trim().isEmpty() || a.name.equals(a.id) ? b.name : a.name;
            if (a.id.equals(b.id)) { out.set(at, new App(a.id, name, a.type, icon)); continue; }
            String tile = tileIds.get(a.id);
            if (tile != null) tileIds.put(b.id, tile);
            out.set(at, new App(b.id, name, b.type, icon));
        }
        return out;
    }

    private static boolean sameName(String x, String y) {
        String a = x.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        String b = y.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        return !a.isEmpty() && a.equals(b);
    }

    /** "s/source.layer.hdmi@HDMI3" or "…@HDMI1/1" for HDMI3 / HDMI1: the part between @ and an optional /. */
    private static String matchInput(JSONArray items, String key, String want) {
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            String id = o == null ? "" : o.optString(key);
            if (!id.startsWith("s/source.layer.")) continue;
            int at = id.indexOf('@');
            if (at < 0) continue;
            String rest = id.substring(at + 1);
            int slash = rest.indexOf('/');
            if ((slash < 0 ? rest : rest.substring(0, slash)).equalsIgnoreCase(want)) return id;
        }
        return null;
    }

    private static boolean isOk(JSONObject answer) {
        JSONObject r = answer == null ? null : answer.optJSONObject("response");
        return r != null && "ok".equals(r.optString("status"));
    }

    /** Sends one request on the channel and waits for the answer that carries its seqId (its inner data). */
    private JSONObject request(Ws w, java.util.concurrent.BlockingQueue<JSONObject> in, String id, JSONObject params, String seq) throws Exception {
        return request(w, in, id, params, seq, 3000);
    }

    private JSONObject request(Ws w, java.util.concurrent.BlockingQueue<JSONObject> in, String id, JSONObject params, String seq, long ms) throws Exception {
        JSONObject inner = new JSONObject().put("version", "0.2").put("id", id).put("seqId", seq)
                .put("params", params == null ? new JSONObject() : params);
        JSONObject p = new JSONObject().put("event", "/sec/tv/appdata/mobilebff").put("to", "host").put("data", inner.toString());
        w.send(new JSONObject().put("method", "ms.channel.emit").put("params", p).toString());
        return waitFor(in, seq, ms, null);
    }

    /** The next message with this event, or the next channel answer with this seqId; null on timeout or close. */
    private static JSONObject waitFor(java.util.concurrent.BlockingQueue<JSONObject> in, String seq, long ms, String event) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (true) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) return null;
            JSONObject m = in.poll(left, TimeUnit.MILLISECONDS);
            if (m == null || m.length() == 0) return null;
            if (event != null) {
                if (event.equals(m.optString("event"))) return m;
                if (m.optString("event").startsWith("ms.channel.unauthorized") || "ms.error".equals(m.optString("event"))) return null;
                continue;
            }
            Object d = m.opt("data");
            JSONObject data = d instanceof JSONObject ? (JSONObject) d : null;
            if (d instanceof String) { try { data = new JSONObject((String) d); } catch (Exception ignored) {} }
            if (data != null && seq.equals(data.optString("seqId"))) return data;
        }
    }

    /** Whether the TV shows this app now: true, false, or null when it doesn't know the id. */
    void visible(String id, Callback<Boolean> cb) { visible(id, cb, false); }

    void visible(String id, Callback<Boolean> cb, boolean inBackground) {
        String h = host();
        (inBackground ? background : side).execute(() -> {
            Boolean v = null;
            String body = http("GET", "http://" + h + ":8001/api/v2/applications/" + enc(id), null, null, 1500);
            if (body != null) {
                try {
                    JSONObject o = new JSONObject(body);
                    if (o.has("visible")) v = o.optBoolean("visible");
                } catch (Exception ignored) {}
            }
            Boolean r = v;
            main.post(() -> cb.done(r));
        });
    }

    static String http(String method, String url, String body, Map<String, String> headers, int timeoutMs) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);
            if (headers != null) for (Map.Entry<String, String> h : headers.entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
            if (body != null) {
                c.setDoOutput(true);
                OutputStream o = c.getOutputStream();
                o.write(body.getBytes(StandardCharsets.UTF_8));
                o.close();
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) { b.write(buf, 0, n); if (b.size() > 1 << 20) break; }
            return b.toString("UTF-8");
        } catch (IOException e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    // MARK: - Power

    /** Turns the TV on over Wi-Fi (its "Power On with Mobile" setting), then connects once it answers. */
    /** 0.23-beta.12: every MAC the TV has told us (Wi-Fi and wired), kept for waking it. */
    List<String> macs() {
        List<String> out = new ArrayList<>();
        for (String m : (mac() + "," + prefs.getString("macs", "")).split(",")) {
            String hex = m.replaceAll("[^0-9A-Fa-f]", "").toUpperCase(java.util.Locale.ROOT);
            if (hex.length() == 12 && !out.contains(hex)) out.add(hex);
        }
        return out;
    }

    /** Any value under a key with "mac" in its name (wifiMac, ethernetMac, MAC…) that looks like a MAC address. */
    void rememberMacs(JSONObject o, SharedPreferences.Editor e) {
        if (o == null) return;
        List<String> known = new ArrayList<>(java.util.Arrays.asList(prefs.getString("macs", "").split(",")));
        known.remove("");
        boolean changed = false;
        for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
            String k = it.next();
            if (!k.toLowerCase(java.util.Locale.ROOT).contains("mac")) continue;
            String hex = o.optString(k).replaceAll("[^0-9A-Fa-f]", "").toUpperCase(java.util.Locale.ROOT);
            if (hex.length() == 12 && !hex.equals("000000000000") && !known.contains(hex)) { known.add(hex); changed = true; }
        }
        if (changed) e.putString("macs", String.join(",", known));
    }

    /** 0.23-beta.15: IP Control's power-on (port 1516, with the token we hold); logged, whatever the TV answers. */
    void ipControlPowerOn(Callback<Boolean> done) {
        String h = host();
        side.execute(() -> {
            boolean ok = false;
            if (!hasIpControl()) log("IP Control power-on: not paired (Settings > Instant inputs)");
            else {
                JSONObject r = null;
                try { r = rpc(h, "powerControl", new JSONObject().put("powerState", "powerOn"), 3000); } catch (Exception ignored) {}
                ok = r != null && r.has("result");
                log("IP Control power-on: " + (r == null ? "no answer (the TV's IP Control is off while it's off)" : r.toString()));
            }
            boolean res = ok;
            main.post(() -> done.done(res));
        });
    }

    /** Waits up to ms for the TV to answer as on (its own server, not in standby). */
    void waitForOn(int ms, Callback<Boolean> done) {
        String h = host();
        side.execute(() -> {
            long end = System.currentTimeMillis() + ms;
            boolean up = false;
            while (!up && System.currentTimeMillis() < end) {
                JSONObject info = info(h, 900);
                JSONObject d = info == null ? null : info.optJSONObject("device");
                up = info != null && (d == null || !"standby".equalsIgnoreCase(d.optString("PowerState")));
                if (!up) try { Thread.sleep(700); } catch (InterruptedException e) { break; }
            }
            boolean res = up;
            main.post(() -> done.done(res));
        });
    }

    /** 0.23-beta.12: the TV's power from its own server ("on", "standby"), or null when it doesn't answer. */
    void powerState(Callback<String> cb) {
        String h = host();
        side.execute(() -> {
            JSONObject info = h.isEmpty() ? null : info(h, 1500);
            JSONObject d = info == null ? null : info.optJSONObject("device");
            String st = info == null ? null : d == null ? "on" : d.optString("PowerState", "on");
            main.post(() -> {
                if ("standby".equalsIgnoreCase(st)) noteStandby();
                cb.done(st);
            });
        });
    }

    /**
     * 0.23-beta.17: the TV said "standby": the remote no longer counts as connected, so a Power tap wakes it instead
     * of sending KEY_POWER as a turn-off. The TV's network stays up in standby, so a socket can stay open. Main thread.
     */
    void noteStandby() {
        if (state == State.OFF) return;
        offBy = "8001 said standby";
        log("The TV says standby: the remote counts it as off");
        disconnect();
        setState(State.OFF, "The TV is in standby.");
    }

    /** "on", "standby" or another value from the TV's own server; a missing PowerState (older TVs) counts as "on". */
    private static String powerOf(JSONObject info) {
        JSONObject d = info.optJSONObject("device");
        String ps = d == null ? "" : d.optString("PowerState", "");
        return ps.isEmpty() ? "on" : ps.toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * 0.23-beta.17: a TV in standby whose network still answers ignores wake packets, but turns on for KEY_POWER sent
     * over its remote channel (8002, with our token), as samsungtvws and Home Assistant do. Only ever called after
     * the TV said "standby" (KEY_POWER to a TV that's on would turn it off). Blocking: off the main thread.
     */
    private boolean powerKeyFromStandby(String h) {
        String token = prefs.getString("token", "");
        if (token.isEmpty()) { log("Wake: no remote token saved yet, so KEY_POWER can't be sent (allow the remote on the TV once)"); return false; }
        String path = "/api/v2/channels/samsung.remote.control?name=" + enc(Ws.b64(NAME.getBytes(StandardCharsets.UTF_8)))
                + "&token=" + enc(token);
        CountDownLatch ready = new CountDownLatch(1);
        Ws w = null;
        try {
            w = Ws.open(h, 8002, path, true, 3000, new Ws.Listener() {
                public void onText(String text) { if (text.contains("ms.channel.connect")) ready.countDown(); }
                public void onClosed(String why) { ready.countDown(); }
            });
            if (!ready.await(3, TimeUnit.SECONDS) || !w.isOpen()) { log("Wake: the remote channel didn't open in standby"); return false; }
            w.send(remote("SendRemoteKey", "Cmd", "Click", "DataOfCmd", "KEY_POWER", "Option", "false").toString());
            Thread.sleep(300);
            return true;
        } catch (Exception e) {
            log("Wake: KEY_POWER in standby failed (" + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " " + e.getMessage()) + ")");
            return false;
        } finally {
            if (w != null) w.close();
        }
    }

    /** 0.23-beta.16: a wake under way, and a tap's request to stop it. */
    volatile boolean waking, wakeCancelled;

    void cancelWake() { if (waking) { wakeCancelled = true; log("Wake: stopped by a tap"); } }

    /** Opens the remote channel (8002, with our token) and closes it: a TV in standby may wake for it. Never waits. */
    private void knockRemote(String h) {
        String token = prefs.getString("token", "");
        String path = "/api/v2/channels/samsung.remote.control?name=" + enc(Ws.b64(NAME.getBytes(StandardCharsets.UTF_8)))
                + (token.isEmpty() ? "" : "&token=" + enc(token));
        new Thread(() -> {
            try {
                Ws w = Ws.open(h, 8002, path, true, 1500, new Ws.Listener() {
                    public void onText(String text) {}
                    public void onClosed(String why) {}
                });
                w.close();
            } catch (IOException ignored) {}
        }, "wake-knock").start();
    }

    /** 1.0: the steps of a wake, for the header: 1 the TV was sent Power from standby, 2 the TV says "on". */
    interface WakeSteps { void step(int n); }

    void wake(Callback<Boolean> done) { wake(null, done); }

    /**
     * Turns the TV on. 1.0: from the first moment the TV's own server is asked every 0.4 s, while the wake packets go
     * (every 0.3 s for the first 4 s, then every second, with a knock on the remote channel every 2 s, as Samsung's Smart
     * View SDK does). The first "standby" answer gets KEY_POWER over the remote channel at once (0.23-beta.17: this TV
     * hears the network in standby but ignores wake packets), again at most every 5 s while it still says "standby", and
     * never once it says "on". Done when it says "on", or after 60 s.
     */
    void wake(WakeSteps steps, Callback<Boolean> done) {
        waking = true;
        wakeCancelled = false;
        String h = host();
        List<String> allMacs = macs();
        side.execute(() -> {
            android.net.wifi.WifiManager.MulticastLock lock = null;
            try {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) { lock = wm.createMulticastLock("tizenremote-wake"); lock.setReferenceCounted(false); lock.acquire(); }
            } catch (RuntimeException ignored) {}
            List<String> targets = wakeTargets(h);
            android.net.Network wifi = wifiNetwork();
            log("Wake: MAC " + String.join(", ", allMacs) + " to " + String.join(", ", targets) + " on ports 9 and 7, "
                    + (wifi != null ? "over Wi-Fi" : "Wi-Fi network not found (sent on the default network)"));
            long start = System.currentTimeMillis();
            boolean sent = false, up = false, looked = false, answered = false;
            String at = h;
            long lastKey = 0, lastMagic = 0, lastKnock = 0;
            int keys = 0, sentN = 0, failedN = 0;
            while (!up && !wakeCancelled && System.currentTimeMillis() - start < 60_000) {
                long round = System.currentTimeMillis();
                long since = round - start;
                // Packets and knocks only while the TV doesn't answer at all.
                if (!answered && round - lastMagic >= (since < 4000 ? 300 : 1000)) {
                    lastMagic = round;
                    for (String m : allMacs) {
                        int[] r = sendMagic(m, since < 300 ? targets : wakeTargets(at), wifi, since < 300 ? this::log : null);
                        sentN += r[0]; failedN += r[1];
                        sent |= r[0] > 0;
                    }
                }
                if (!answered && round - lastKnock >= 2000) { lastKnock = round; knockRemote(at); }
                JSONObject info = info(at, 600);
                if (info != null && !answered) {
                    answered = true;
                    log("Wake: the TV first answered after " + (System.currentTimeMillis() - start) / 100 / 10f + " s (" + powerOf(info) + ")");
                }
                if (info == null && !looked && since >= 15_000) {
                    looked = true;
                    String found = findAgain();
                    if (found != null && !found.equals(at)) {
                        log("Wake: the TV answers at a new address, " + found);
                        prefs.edit().putString("host", found).apply();
                        at = found;
                        info = info(at, 600);
                    }
                }
                if (info != null) {
                    String ps = powerOf(info);
                    if ("on".equals(ps)) up = true;
                    else if ("standby".equals(ps) && !wakeCancelled && System.currentTimeMillis() - lastKey >= 5000) {
                        boolean ok = powerKeyFromStandby(at);
                        lastKey = System.currentTimeMillis();
                        keys++;
                        if (ok) {
                            sent = true;
                            if (keys == 1 && steps != null) main.post(() -> steps.step(1));
                        }
                        log("Wake: standby → " + (ok ? "sent KEY_POWER" : "KEY_POWER not sent") + (keys > 1 ? " (" + keys + ")" : ""));
                    }
                }
                long rest = 400 - (System.currentTimeMillis() - round);
                if (!up && rest > 0) try { Thread.sleep(rest); } catch (InterruptedException e) { break; }
            }
            try { if (lock != null) lock.release(); } catch (RuntimeException ignored) {}
            if (failedN > 0 || sentN == 0 && !answered) log("Wake: " + sentN + " packets sent, " + failedN + " failed");
            String secs = (System.currentTimeMillis() - start) / 100 / 10f + " s";
            log("Wake: " + (up ? "on after " + secs + (keys > 0 ? " (KEY_POWER from standby)" : "")
                    : wakeCancelled ? "stopped" : answered ? "the TV answered but didn't turn on in 60 s"
                    : sent ? "no answer in 60 s" : "couldn't send"));
            waking = false;
            boolean ok = up;
            if (ok && steps != null) main.post(() -> steps.step(2));
            main.post(() -> done.done(ok));
        });
    }

    /**
     * 1.0: the first of these apps the TV's server says is in front (visible), asked all at once; done(null) when none
     * is, or done("") when the TV didn't answer at all. For "never open Free My TV over an app you opened".
     */
    void anyVisible(List<String> ids, Callback<String> done) {
        String h = host();
        if (ids.isEmpty()) { done.done(null); return; }
        java.util.concurrent.atomic.AtomicInteger left = new java.util.concurrent.atomic.AtomicInteger(ids.size());
        java.util.concurrent.atomic.AtomicInteger answers = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<String> found = new java.util.concurrent.atomic.AtomicReference<>();
        for (String id : ids) {
            visiblePool.execute(() -> {
                String body = http("GET", "http://" + h + ":8001/api/v2/applications/" + enc(id), null, null, 900);
                if (body != null) {
                    answers.incrementAndGet();
                    try { if (new JSONObject(body).optBoolean("visible")) found.compareAndSet(null, id); } catch (Exception ignored) {}
                }
                if (left.decrementAndGet() == 0) {
                    String r = found.get() != null ? found.get() : answers.get() == 0 ? "" : null;
                    main.post(() -> done.done(r));
                }
            });
        }
    }

    private final ExecutorService visiblePool = Executors.newFixedThreadPool(8);

    /** 1.0: one quick request to open an app (the TV's server only); done(accepted). */
    void launchQuick(String appId, Callback<Boolean> done) {
        String h = host();
        String hub = HUB_IDS.get(appId);
        side.execute(() -> {
            String r = null;
            if (hub != null) r = http("POST", "http://" + h + ":8001/api/v2/applications/" + enc(hub), "", null, 1500);
            if (r == null) r = http("POST", "http://" + h + ":8001/api/v2/applications/" + enc(appId), "", null, 1500);
            boolean ok = r != null;
            main.post(() -> done.done(ok));
        });
    }

    /** Where the packets go: the Wi-Fi's own broadcast (from DHCP), 255.255.255.255, the TV's /24 broadcast and the TV. */
    private List<String> wakeTargets(String host) {
        List<String> t = new ArrayList<>();
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            android.net.DhcpInfo dh = wm == null ? null : wm.getDhcpInfo();
            if (dh != null && dh.ipAddress != 0 && dh.netmask != 0) {
                int b = (dh.ipAddress & dh.netmask) | ~dh.netmask;
                t.add((b & 0xFF) + "." + (b >> 8 & 0xFF) + "." + (b >> 16 & 0xFF) + "." + (b >>> 24 & 0xFF));
            }
        } catch (RuntimeException ignored) {}
        if (!t.contains("255.255.255.255")) t.add("255.255.255.255");
        int dot = host.lastIndexOf('.');
        if (dot > 0) {
            String b24 = host.substring(0, dot) + ".255";
            if (!t.contains(b24)) t.add(b24);
            t.add(host);
        }
        return t;
    }

    /** The phone's Wi-Fi network, so the packets don't go out over mobile data or a VPN. */
    private android.net.Network wifiNetwork() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return null;
            for (android.net.Network n : cm.getAllNetworks()) {
                android.net.NetworkCapabilities c = cm.getNetworkCapabilities(n);
                if (c != null && c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return n;
            }
        } catch (RuntimeException ignored) {}
        return null;
    }

    /**
     * The magic packet: 6 × 0xFF, then the TV's MAC 16 times (102 bytes), to each address on ports 9 and 7, from a
     * socket bound to the Wi-Fi network. {sent, failed}; each send is logged when log isn't null.
     */
    static int[] sendMagic(String mac, List<String> targets, android.net.Network wifi, java.util.function.Consumer<String> log) {
        int[] out = {0, 0};
        String hex = mac.replaceAll("[^0-9A-Fa-f]", "");
        if (hex.length() != 12) { if (log != null) log.accept("Wake: \"" + mac + "\" isn't a MAC address"); return out; }
        byte[] m = new byte[6];
        for (int i = 0; i < 6; i++) m[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        byte[] packet = new byte[6 + 16 * 6];
        for (int i = 0; i < 6; i++) packet[i] = (byte) 0xFF;
        for (int i = 0; i < 16; i++) System.arraycopy(m, 0, packet, 6 + i * 6, 6);
        String shown = hex.replaceAll("(..)(?!$)", "$1:").toUpperCase(java.util.Locale.ROOT);
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            if (wifi != null) try { wifi.bindSocket(s); } catch (IOException | RuntimeException e) { if (log != null) log.accept("Wake: couldn't bind to Wi-Fi: " + e.getMessage()); }
            for (String t : targets) for (int port : new int[]{9, 7}) {
                try {
                    s.send(new DatagramPacket(packet, packet.length, InetAddress.getByName(t), port));
                    out[0]++;
                    if (log != null) log.accept("Wake: " + shown + " → " + t + ":" + port + " sent (" + packet.length + " bytes)");
                } catch (IOException e) {   // one address refusing doesn't stop the others
                    out[1]++;
                    if (log != null) log.accept("Wake: " + shown + " → " + t + ":" + port + " failed: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            if (log != null) log.accept("Wake: no socket: " + e.getMessage());
        }
        return out;
    }

    // MARK: - Finding the TV

    static final class Found {
        final String host, name, mac;
        Found(String host, String name, String mac) { this.host = host; this.name = name; this.mac = mac; }
    }

    /** Samsung TVs on this Wi-Fi: the network's addresses asked on port 8001 (about 3 s for a home network). */
    static List<Found> discover(String phoneIp) {
        List<Found> found = new CopyOnWriteArrayList<>();
        int dot = phoneIp == null ? -1 : phoneIp.lastIndexOf('.');
        if (dot < 0) return found;
        String prefix = phoneIp.substring(0, dot + 1);
        ExecutorService pool = Executors.newFixedThreadPool(48);
        CountDownLatch all = new CountDownLatch(254);
        for (int i = 1; i <= 254; i++) {
            String h = prefix + i;
            pool.execute(() -> {
                try {
                    JSONObject info = info(h, 700);
                    if (info != null) {
                        JSONObject d = info.optJSONObject("device");
                        String type = d != null ? d.optString("type") : "";
                        if (d != null && (type.contains("TV") || d.has("wifiMac"))) {
                            found.add(new Found(h, d.optString("name", info.optString("name")).replace("[TV] ", ""), d.optString("wifiMac")));
                        }
                    }
                } finally { all.countDown(); }
            });
        }
        try { all.await(8, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        pool.shutdownNow();
        return found;
    }

    private String findAgain() {
        String mac = mac();
        if (mac.isEmpty()) return null;
        String phone = Net.phoneIp(context);
        for (Found f : discover(phone)) if (mac.equalsIgnoreCase(f.mac)) return f.host;
        return null;
    }

    // MARK: - One-off sends from the background (sleep timer, phone calls)

    /** Connects with the saved token, sends the keys, and closes; for receivers. Blocking: call off the main thread. */
    static boolean sendOnce(Context c, String... keys) {
        SharedPreferences p = c.getSharedPreferences("tv", Context.MODE_PRIVATE);
        String host = p.getString("host", ""), token = p.getString("token", "");
        if (host.isEmpty() || token.isEmpty()) return false;
        JSONObject info = info(host, 2000);
        if (info == null) return false;
        JSONObject d = info.optJSONObject("device");
        if (d != null && "standby".equalsIgnoreCase(d.optString("PowerState"))) return false;
        CountDownLatch ready = new CountDownLatch(1);
        String name = Ws.b64(NAME.getBytes(StandardCharsets.UTF_8));
        try {
            Ws w = Ws.open(host, 8002, "/api/v2/channels/samsung.remote.control?name=" + enc(name) + "&token=" + enc(token), true, 4000,
                    new Ws.Listener() {
                        public void onText(String text) { if (text.contains("ms.channel.connect")) ready.countDown(); }
                        public void onClosed(String why) { ready.countDown(); }
                    });
            if (!ready.await(4, TimeUnit.SECONDS) || !w.isOpen()) { w.close(); return false; }
            for (String k : keys) {
                w.send(remote("SendRemoteKey", "Cmd", "Click", "DataOfCmd", k, "Option", "false").toString());
                Thread.sleep(150);
            }
            Thread.sleep(300);
            w.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // MARK: - Volume (the TV's media renderer, UPnP RenderingControl on port 9197)

    private volatile String volumeUrl;
    /** 1.22: the address volumeUrl was found at; a new address (or another TV) looks it up again. */
    private volatile String volumeHost;

    /** The TV's volume 0-100, or -1 when the TV doesn't let the phone read it. */
    void volume(Callback<Integer> cb) {
        String h = host();
        side.execute(() -> {
            int v = -1;
            String r = soap(h, "GetVolume", "<InstanceID>0</InstanceID><Channel>Master</Channel>");
            if (r != null) {
                int a = r.indexOf("<CurrentVolume>"), b = r.indexOf("</CurrentVolume>");
                if (a >= 0 && b > a) try { v = Integer.parseInt(r.substring(a + 15, b).trim()); } catch (NumberFormatException ignored) {}
            }
            if (v >= 0) { contact("volume read"); noteVolume(v, null); }
            int out = v;
            main.post(() -> cb.done(out));
        });
    }

    /**
     * 0.23-beta.2: whether the TV's sound is off, as far as the phone knows: flipped on each Mute press, and read from the
     * TV (GetMute) with the volume. Shared with the lock-screen controls.
     */
    static volatile boolean muted;

    /** The TV's mute (UPnP GetMute): done(true or false), or done(null) when the TV doesn't say. */
    void mute(Callback<Boolean> cb) {
        String h = host();
        side.execute(() -> {
            Boolean m = null;
            String r = soap(h, "GetMute", "<InstanceID>0</InstanceID><Channel>Master</Channel>");
            if (r != null) {
                int a = r.indexOf("<CurrentMute>"), b = r.indexOf("</CurrentMute>");
                if (a >= 0 && b > a) {
                    String s = r.substring(a + 13, b).trim();
                    m = "1".equals(s) || "true".equalsIgnoreCase(s);
                }
            }
            Boolean out = m;
            if (out != null) muted = out;
            main.post(() -> cb.done(out));
        });
    }

    // Volume changes go one at a time, newest first: a quick slide or quick presses only send the level wanted now,
    // and never arrive out of order.
    private final ExecutorService volumeLane = counted(Executors.newSingleThreadExecutor());
    private volatile int volumeWanted = -1;
    private boolean volumeQueued;

    void setVolume(int v) {
        String h = host();
        synchronized (this) {
            volumeWanted = v;
            if (volumeQueued) return;
            volumeQueued = true;
        }
        volumeLane.execute(() -> {
            int sent = -1;
            while (true) {
                int want;
                synchronized (this) {
                    want = volumeWanted;
                    if (want == sent) { volumeQueued = false; return; }
                }
                String ok = soap(h, "SetVolume", "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>" + want + "</DesiredVolume>");
                if (ok != null) { knownVolume = want; knownAt = System.currentTimeMillis(); }   // 1.0.1: the TV took it
                sent = want;
            }
        });
    }

    private String soap(String host, String action, String args) {
        String url = host.equals(volumeHost) ? volumeUrl : null;
        if (url == null) {
            url = "http://" + host + ":9197/upnp/control/RenderingControl1";
            String desc = http("GET", "http://" + host + ":9197/dmr", null, null, 1500);
            if (desc != null) {
                int s = desc.indexOf("RenderingControl");
                int c = s < 0 ? -1 : desc.indexOf("<controlURL>", s);
                int e = c < 0 ? -1 : desc.indexOf("</controlURL>", c);
                if (c > 0 && e > c) {
                    String path = desc.substring(c + 12, e).trim();
                    url = "http://" + host + ":9197" + (path.startsWith("/") ? path : "/" + path);
                }
                // 0.23-beta.18: kept only once the TV described itself; a TV still starting up is asked again next time.
                volumeUrl = url;
                volumeHost = host;
            }
        }
        String envelope = "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
                "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:" + action +
                " xmlns:u=\"urn:schemas-upnp-org:service:RenderingControl:1\">" + args + "</u:" + action + "></s:Body></s:Envelope>";
        Map<String, String> h = new HashMap<>();
        h.put("Content-Type", "text/xml; charset=\"utf-8\"");
        h.put("SOAPAction", "\"urn:schemas-upnp-org:service:RenderingControl:1#" + action + "\"");
        return http("POST", url, envelope, h, 1500);
    }

    // MARK: - 1.0.1: knowing the TV is on (any answer counts), and checking once before refusing

    private volatile long contactAt;
    private volatile String contactBy = "none yet";
    /** What last made the remote count the TV as off, for the log when a press is refused. */
    private volatile String offBy = "";
    private long lastRecheck;

    /**
     * Something on the TV answered: the remote channel (8001/8002), IP Control, the media renderer, a volume event, the
     * Bluetooth mouse. A remote that still counts the TV as off (an old "standby", read while it was starting) checks
     * the TV's server again and reconnects, at most every 5 s. Any thread.
     */
    void contact(String by) {
        contactAt = System.currentTimeMillis();
        contactBy = by;
        if (state != State.OFF || waking) return;
        main.post(() -> {
            if (state != State.OFF || waking || host().isEmpty()) return;
            long now = System.currentTimeMillis();
            if (now - lastRecheck < 5000) return;
            lastRecheck = now;
            log("The TV answered (" + by + ") while counted as off: checking and reconnecting");
            state = State.IDLE;
            connect();   // asks 8001 first: a TV really in standby goes back to off
        });
    }

    /** Where the remote's idea of the TV's power came from, for the log. */
    String stateSource() {
        long ago = contactAt == 0 ? -1 : (System.currentTimeMillis() - contactAt) / 1000;
        return "state " + state + (state == State.OFF && !offBy.isEmpty() ? " (from " + offBy + ")" : "")
                + ", last answer: " + contactBy + (ago < 0 ? "" : " " + ago + " s ago");
    }

    /**
     * Before refusing a press because the remote isn't connected: the TV's own server is asked once (1 s). done(null)
     * when it says "on" (reconnecting if needed; the press then goes ahead), else done(why) for the toast. Only an
     * unreachable server or "standby" counts as off.
     */
    void ensureOn(String what, Callback<String> done) {
        if (connected()) { done.done(null); return; }
        String h = host();
        if (h.isEmpty()) { done.done("no TV set up"); return; }
        String before = stateSource();
        visiblePool.execute(() -> {
            JSONObject info = info(h, 1000);
            String ps = info == null ? null : powerOf(info);
            main.post(() -> {
                if ("on".equals(ps)) {
                    contact("8001");
                    log(what + ": not connected (" + before + "), but the TV says on: reconnecting and sending");
                    if (state == State.OFF || state == State.FAILED || state == State.IDLE) { state = State.IDLE; connect(); }
                    done.done(null);
                    return;
                }
                log(what + " refused: the TV " + (info == null ? "isn't answering on 8001" : "says " + ps) + " (" + before + ")");
                if ("standby".equals(ps)) noteStandby();
                done.done(info == null ? "the TV isn't answering" : "the TV is in standby");
            });
        });
    }

    /** Runs then on the main thread once the remote channel is connected, or after maxMs anyway. */
    void whenConnected(long maxMs, Runnable then) {
        long end = System.currentTimeMillis() + maxMs;
        main.post(new Runnable() {
            @Override public void run() {
                if (connected() || System.currentTimeMillis() >= end) { then.run(); return; }
                main.postDelayed(this, 100);
            }
        });
    }

    // MARK: - 1.0.1: the volume as the TV has it (events, reads, our own changes), shared with the lock-screen controls

    volatile int knownVolume = -1;
    volatile long knownAt;
    /** IP Control says the sound goes to a soundbar, ARC or Bluetooth: only the volume keys work then. */
    volatile boolean soundbar;
    private String soundOutputSeen;

    private final Gena gena = new Gena(new Gena.Sink() {
        public void changed(int level, Boolean mute) {
            contact("volume event");
            if (mute != null) muted = mute;
            if (level >= 0) noteVolume(level, mute);
            else main.post(() -> { for (Listener l : listeners) l.onVolume(knownVolume, mute); });
        }
        public void log(String line) { Tv.this.log(line); }
    });

    /** Volume events from the TV while the app is on screen. */
    void startVolumeEvents() { if (!host().isEmpty()) gena.start(host()); }
    void stopVolumeEvents() { gena.stop(); }
    boolean volumeEventsLive() { return gena.live(); }

    private void noteVolume(int v, Boolean mute) {
        knownVolume = v;
        knownAt = System.currentTimeMillis();
        main.post(() -> { for (Listener l : listeners) l.onVolume(v, mute); });
    }

    /**
     * Whether the level can be trusted for an exact change: read, set or heard in an event within maxAgeMs, or kept
     * current by a live event subscription. Never with a soundbar (its level isn't the TV's).
     */
    boolean volumeFresh(long maxAgeMs) {
        if (knownVolume < 0 || soundbar) return false;
        return System.currentTimeMillis() - knownAt <= maxAgeMs || gena.live();
    }

    /** The sound output in getTVStates (its name differs by model): a soundbar, ARC, optical or Bluetooth. */
    private void noteSoundOutput(JSONObject res) {
        String key = null, value = null;
        for (java.util.Iterator<String> it = res.keys(); it.hasNext(); ) {
            String k = it.next();
            String lk = k.toLowerCase(java.util.Locale.ROOT);
            if (lk.contains("output") || lk.contains("speaker")) {
                Object o = res.opt(k);
                if (o instanceof String || o instanceof Number) { key = k; value = String.valueOf(o); break; }
            }
        }
        String seen = key == null ? "" : key + "=" + value;
        boolean bar = value != null && value.toLowerCase(java.util.Locale.ROOT)
                .matches(".*(soundbar|sound ?bar|arc|optical|bluetooth|\\bbt\\b|external|receiver|headphone|hdmi).*")
                && !value.toLowerCase(java.util.Locale.ROOT).matches(".*(internal|tv ?speaker).*");
        if (!seen.equals(soundOutputSeen)) {
            soundOutputSeen = seen;
            if (key == null) log("IP Control: no sound output in getTVStates (" + res.names() + "); volume as usual");
            else log("Sound output (IP Control " + key + "): " + value + (bar ? ": volume keys only" : ""));
        }
        if (bar != soundbar) {
            soundbar = bar;
            main.post(() -> { for (Listener l : listeners) l.onVolume(knownVolume, null); });
        }
    }
}
