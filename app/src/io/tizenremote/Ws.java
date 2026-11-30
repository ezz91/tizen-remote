package io.tizenremote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * A small WebSocket client (RFC 6455), enough for the TV's remote channel: text frames, ping and close. The TV's
 * certificate is self-signed, so TLS trusts any certificate, and only for the TV's own address on the home network.
 */
final class Ws {

    interface Listener {
        void onText(String text);
        void onClosed(String why);
    }

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final SecureRandom random = new SecureRandom();
    private volatile boolean closed;

    private Ws(Socket socket) throws IOException {
        this.socket = socket;
        this.in = socket.getInputStream();
        this.out = socket.getOutputStream();
    }

    /** Opens wss://host:port/path (or ws:// when tls is false) and reads in a thread of its own. */
    static Ws open(String host, int port, String path, boolean tls, int timeoutMs, Listener listener) throws IOException {
        Socket s;
        if (tls) {
            try {
                SSLContext ctx = SSLContext.getInstance("TLS");
                ctx.init(null, new TrustManager[]{new X509TrustManager() {
                    public void checkClientTrusted(X509Certificate[] c, String a) {}
                    public void checkServerTrusted(X509Certificate[] c, String a) {}
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                }}, random());
                Socket plain = new Socket();
                plain.connect(new InetSocketAddress(host, port), timeoutMs);
                SSLSocket ssl = (SSLSocket) ctx.getSocketFactory().createSocket(plain, host, port, true);
                ssl.setSoTimeout(timeoutMs);
                ssl.startHandshake();
                s = ssl;
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException(e);
            }
        } else {
            s = new Socket();
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            s.setSoTimeout(timeoutMs);
        }
        Ws ws = new Ws(s);
        ws.handshake(host, port, path);
        // The TV waits for "Allow?" on screen before it answers anything: no read timeout from here on.
        s.setSoTimeout(0);
        Thread t = new Thread(() -> ws.readLoop(listener), "tv-ws");
        t.setDaemon(true);
        t.start();
        return ws;
    }

    private static SecureRandom random() { return new SecureRandom(); }

    private void handshake(String host, int port, String path) throws IOException {
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String key = b64(nonce);
        String req = "GET " + path + " HTTP/1.1\r\n" +
                "Host: " + host + ":" + port + "\r\n" +
                "Upgrade: websocket\r\n" +
                "Connection: Upgrade\r\n" +
                "Sec-WebSocket-Key: " + key + "\r\n" +
                "Sec-WebSocket-Version: 13\r\n\r\n";
        out.write(req.getBytes(StandardCharsets.US_ASCII));
        out.flush();
        String status = readLine();
        if (status == null || !status.contains(" 101")) throw new IOException("TV refused the connection: " + status);
        for (String line; (line = readLine()) != null && !line.isEmpty(); ) { /* headers */ }
    }

    private String readLine() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
        }
        if (c == -1 && b.size() == 0) return null;
        return b.toString("US-ASCII");
    }

    private void readLoop(Listener listener) {
        String why = "closed";
        try {
            ByteArrayOutputStream message = new ByteArrayOutputStream();
            while (!closed) {
                int b0 = in.read();
                if (b0 < 0) break;
                int b1 = in.read();
                if (b1 < 0) break;
                boolean fin = (b0 & 0x80) != 0;
                int op = b0 & 0x0F;
                long len = b1 & 0x7F;
                if (len == 126) len = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF);
                else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) len = (len << 8) | (in.read() & 0xFF);
                }
                byte[] mask = null;
                if ((b1 & 0x80) != 0) {
                    mask = new byte[4];
                    readFully(mask);
                }
                if (len > 8 * 1024 * 1024) throw new IOException("frame too large");
                byte[] payload = new byte[(int) len];
                readFully(payload);
                if (mask != null) for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];
                heardAt = System.currentTimeMillis();
                if (op == 0x8) { why = "closed by the TV"; break; }
                if (op == 0x9) { frame(0xA, payload); continue; }
                if (op == 0xA) continue;
                if (op == 0x1 || op == 0x0 || op == 0x2) {
                    message.write(payload);
                    if (fin) {
                        String text = message.toString("UTF-8");
                        message.reset();
                        try { listener.onText(text); } catch (RuntimeException ignored) {}
                    }
                }
            }
        } catch (IOException e) {
            why = e.getMessage() == null ? "connection lost" : e.getMessage();
        }
        closeQuietly();
        listener.onClosed(why);
    }

    private void readFully(byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) throw new IOException("connection lost");
            off += n;
        }
    }

    synchronized boolean send(String text) {
        if (closed) return false;
        try {
            frame(0x1, text.getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            closeQuietly();
            return false;
        }
    }

    /** When anything last came from the TV (a message, a ping or the answer to ours). */
    volatile long heardAt = System.currentTimeMillis();

    /** A ping: the TV answers with a pong, which updates heardAt. False if it couldn't be sent. */
    boolean ping() {
        try { frame(0x9, new byte[0]); return true; } catch (IOException e) { return false; }
    }

    private synchronized void frame(int op, byte[] payload) throws IOException {
        ByteArrayOutputStream f = new ByteArrayOutputStream(payload.length + 14);
        f.write(0x80 | op);
        int n = payload.length;
        if (n < 126) f.write(0x80 | n);
        else if (n < 65536) { f.write(0x80 | 126); f.write(n >> 8); f.write(n); }
        else {
            f.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) f.write((int) (((long) n) >> (8 * i)));
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        f.write(mask, 0, 4);
        for (int i = 0; i < n; i++) f.write(payload[i] ^ mask[i & 3]);
        out.write(f.toByteArray());
        out.flush();
    }

    void close() {
        if (closed) return;
        try { frame(0x8, new byte[0]); } catch (IOException ignored) {}
        closeQuietly();
    }

    private void closeQuietly() {
        closed = true;
        try { socket.close(); } catch (IOException ignored) {}
    }

    boolean isOpen() { return !closed; }

    static String b64(byte[] data) {
        return java.util.Base64.getEncoder().encodeToString(data);
    }
}
