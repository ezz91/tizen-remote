package io.tizenremote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.0.1: the TV's volume as it changes, from its media renderer's own events (UPnP GENA on RenderingControl's
 * LastChange), as Home Assistant's async-upnp-client does: a small HTTP listener on the phone takes the TV's NOTIFY
 * messages, the subscription is renewed before it runs out and cancelled when the app is left. Any failure only means
 * no events: the volume is still read every 5 s while the app is on screen.
 */
final class Gena {
    interface Sink {
        /** level 0-100 or -1, mute or null when the event didn't carry it. Called on the listener's thread. */
        void changed(int level, Boolean mute);
        void log(String line);
    }

    private final Sink sink;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private ServerSocket server;
    private String host = "", path = "", subUrl, sid;
    private long expiresAt;
    private ScheduledFuture<?> renewal;
    private boolean running, loggedOk, loggedFail;
    private int gen;

    Gena(Sink sink) { this.sink = sink; }

    /** True while the TV has taken our subscription and it hasn't run out. */
    synchronized boolean live() { return sid != null && System.currentTimeMillis() < expiresAt; }

    /** Starts (or keeps) a subscription to the TV at host. Any thread. */
    synchronized void start(String h) {
        if (h == null || h.isEmpty()) return;
        if (running && h.equals(host)) return;
        if (running) stopNow();
        running = true;
        host = h;
        int g = ++gen;
        timer.execute(() -> subscribe(g));
    }

    /** Cancels the subscription and closes the listener (leaving the app). Any thread. */
    synchronized void stop() {
        if (!running) return;
        stopNow();
    }

    private void stopNow() {
        running = false;
        gen++;
        if (renewal != null) { renewal.cancel(false); renewal = null; }
        String oldSid = sid, oldUrl = subUrl;
        sid = null;
        expiresAt = 0;
        ServerSocket s = server;
        server = null;
        timer.execute(() -> {
            if (oldSid != null && oldUrl != null) {
                Map<String, String> hd = new HashMap<>();
                hd.put("SID", oldSid);
                request("UNSUBSCRIBE", oldUrl, hd, 1500);
            }
            try { if (s != null) s.close(); } catch (IOException ignored) {}
        });
    }

    // MARK: - Subscribing

    private void subscribe(int g) {
        String h;
        synchronized (this) { if (g != gen || !running) return; h = host; }
        String url = eventUrl(h);
        if (url == null) { failed(g, "the TV's media renderer didn't describe its events"); return; }
        try {
            InetAddress local = localAddressTowards(h);
            ServerSocket s = new ServerSocket(0, 8, local);
            String p = "/tizenremote/" + Long.toHexString(new java.util.Random().nextLong() & Long.MAX_VALUE);
            synchronized (this) {
                if (g != gen || !running) { s.close(); return; }
                if (server != null) try { server.close(); } catch (IOException ignored) {}
                server = s;
                path = p;
                subUrl = url;
            }
            Thread t = new Thread(() -> serve(s, p), "volume-events");
            t.setDaemon(true);
            t.start();
            Map<String, String> hd = new HashMap<>();
            hd.put("CALLBACK", "<http://" + local.getHostAddress() + ":" + s.getLocalPort() + p + ">");
            hd.put("NT", "upnp:event");
            hd.put("TIMEOUT", "Second-300");
            Map<String, String> r = request("SUBSCRIBE", url, hd, 2500);
            String newSid = r == null ? null : r.get("SID");
            if (newSid == null || newSid.isEmpty()) {
                failed(g, r == null ? "no answer" : "HTTP " + r.get(":status"));
                return;
            }
            took(g, newSid, timeoutOf(r.get("TIMEOUT")));
        } catch (IOException e) {
            failed(g, e.getClass().getSimpleName());
        }
    }

    private void renew(int g) {
        String s, url;
        synchronized (this) { if (g != gen || !running) return; s = sid; url = subUrl; }
        if (s == null || url == null) { subscribe(g); return; }
        Map<String, String> hd = new HashMap<>();
        hd.put("SID", s);
        hd.put("TIMEOUT", "Second-300");
        Map<String, String> r = request("SUBSCRIBE", url, hd, 2500);
        String back = r == null ? null : r.get("SID");
        if (back != null && !back.isEmpty()) { took(g, back, timeoutOf(r.get("TIMEOUT"))); return; }
        synchronized (this) { if (g != gen) return; sid = null; }
        subscribe(g);   // a renewal the TV no longer knows (412): a new subscription
    }

    private synchronized void took(int g, String newSid, int seconds) {
        if (g != gen || !running) return;
        sid = newSid;
        expiresAt = System.currentTimeMillis() + seconds * 1000L;
        if (!loggedOk) { loggedOk = true; sink.log("Volume events: subscribed (" + seconds + " s, renewed before it runs out)"); }
        long renewIn = Math.max(20, Math.min(seconds - 30, seconds * 3 / 4));
        renewal = timer.schedule(() -> renew(g), renewIn, TimeUnit.SECONDS);
    }

    private synchronized void failed(int g, String why) {
        if (g != gen || !running) return;
        sid = null;
        expiresAt = 0;
        if (!loggedFail) { loggedFail = true; sink.log("Volume events: not subscribed (" + why + "); reading the volume every 5 s instead"); }
        renewal = timer.schedule(() -> subscribe(g), 60, TimeUnit.SECONDS);   // tried again quietly
    }

    private static int timeoutOf(String t) {
        if (t != null) {
            Matcher m = Pattern.compile("(?i)second-(\\d+)").matcher(t);
            if (m.find()) try { return Math.max(30, Math.min(3600, Integer.parseInt(m.group(1)))); } catch (NumberFormatException ignored) {}
        }
        return 300;
    }

    /** RenderingControl's eventSubURL from the renderer's description (port 9197, /dmr). */
    private static String eventUrl(String h) {
        String desc = Tv.http("GET", "http://" + h + ":9197/dmr", null, null, 1500);
        if (desc == null) return null;
        int s = desc.indexOf("RenderingControl");
        int e = s < 0 ? -1 : desc.indexOf("<eventSubURL>", s);
        int f = e < 0 ? -1 : desc.indexOf("</eventSubURL>", e);
        if (e < 0 || f < e) return null;
        String p = desc.substring(e + 13, f).trim();
        if (p.startsWith("http")) return p;
        return "http://" + h + ":9197" + (p.startsWith("/") ? p : "/" + p);
    }

    /** The phone's own address on the way to the TV (its Wi-Fi), for the TV to send events to. */
    private static InetAddress localAddressTowards(String h) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(h, 9197), 1500);
            return s.getLocalAddress();
        }
    }

    // MARK: - Raw HTTP (HttpURLConnection refuses SUBSCRIBE and UNSUBSCRIBE)

    /** Sends one request and returns the answer's headers (upper-case names, ":status" the code), or null. */
    static Map<String, String> request(String method, String url, Map<String, String> headers, int timeoutMs) {
        try {
            URL u = new URL(url);
            int port = u.getPort() > 0 ? u.getPort() : 80;
            String p = u.getFile().isEmpty() ? "/" : u.getFile();
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(u.getHost(), port), timeoutMs);
                s.setSoTimeout(timeoutMs);
                StringBuilder b = new StringBuilder();
                b.append(method).append(' ').append(p).append(" HTTP/1.1\r\n");
                b.append("HOST: ").append(u.getHost()).append(':').append(port).append("\r\n");
                for (Map.Entry<String, String> e : headers.entrySet()) b.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
                b.append("Content-Length: 0\r\nConnection: close\r\n\r\n");
                OutputStream o = s.getOutputStream();
                o.write(b.toString().getBytes(StandardCharsets.US_ASCII));
                o.flush();
                InputStream in = s.getInputStream();
                String status = line(in);
                if (status == null) return null;
                Map<String, String> out = new HashMap<>();
                String[] parts = status.split(" ");
                out.put(":status", parts.length > 1 ? parts[1] : "?");
                for (String l; (l = line(in)) != null && !l.isEmpty(); ) {
                    int c = l.indexOf(':');
                    if (c > 0) out.put(l.substring(0, c).trim().toUpperCase(Locale.ROOT), l.substring(c + 1).trim());
                }
                if (!parts[parts.length > 1 ? 1 : 0].startsWith("2")) out.remove("SID");
                return out;
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) break;
        }
        if (c < 0 && b.size() == 0) return null;
        return b.toString("ISO-8859-1");
    }

    // MARK: - Taking the TV's events

    private void serve(ServerSocket s, String p) {
        while (!s.isClosed()) {
            try (Socket c = s.accept()) {
                c.setSoTimeout(3000);
                InputStream in = c.getInputStream();
                String req = line(in);
                int len = 0;
                for (String l; (l = line(in)) != null && !l.isEmpty(); ) {
                    int i = l.indexOf(':');
                    if (i > 0 && l.substring(0, i).trim().equalsIgnoreCase("Content-Length"))
                        try { len = Integer.parseInt(l.substring(i + 1).trim()); } catch (NumberFormatException ignored) {}
                }
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int want = Math.min(len > 0 ? len : 65536, 1 << 18);
                while (body.size() < want) {
                    int n = in.read(buf, 0, Math.min(buf.length, want - body.size()));
                    if (n < 0) break;
                    body.write(buf, 0, n);
                }
                boolean ours = req != null && req.startsWith("NOTIFY ") && req.contains(" " + p + " ");
                OutputStream o = c.getOutputStream();
                o.write((ours ? "HTTP/1.1 200 OK" : "HTTP/1.1 412 Precondition Failed")
                        .concat("\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                o.flush();
                if (ours) parse(body.toString("UTF-8"));
            } catch (IOException | RuntimeException e) {
                if (s.isClosed()) return;
            }
        }
    }

    private static final Pattern VOLUME = Pattern.compile("<Volume\\b([^>]*)>");
    private static final Pattern MUTE = Pattern.compile("<Mute\\b([^>]*)>");
    private static final Pattern VAL = Pattern.compile("\\bval\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern CHANNEL = Pattern.compile("\\bchannel\\s*=\\s*\"([^\"]*)\"");

    /** The LastChange event: its Master Volume and Mute (the XML inside is escaped once, sometimes twice). */
    void parse(String body) {
        String x = body;
        for (int i = 0; i < 3 && (x.contains("&lt;") || x.contains("&amp;lt;")); i++)
            x = x.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
        int level = -1;
        Boolean mute = null;
        Matcher m = VOLUME.matcher(x);
        while (m.find()) {
            if (!master(m.group(1))) continue;
            Matcher v = VAL.matcher(m.group(1));
            if (v.find()) try { level = Math.max(0, Math.min(100, Integer.parseInt(v.group(1).trim()))); } catch (NumberFormatException ignored) {}
        }
        m = MUTE.matcher(x);
        while (m.find()) {
            if (!master(m.group(1))) continue;
            Matcher v = VAL.matcher(m.group(1));
            if (v.find()) mute = "1".equals(v.group(1).trim()) || "true".equalsIgnoreCase(v.group(1).trim());
        }
        if (level >= 0 || mute != null) sink.changed(level, mute);
    }

    private static boolean master(String attrs) {
        Matcher c = CHANNEL.matcher(attrs);
        return !c.find() || "Master".equalsIgnoreCase(c.group(1));
    }
}
