package io.tizenremote;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * The phone as a Bluetooth mouse and keyboard (Android's HID device profile, Android 9 and newer), paired once with the
 * TV in its Bluetooth settings. The TV then treats it as a real mouse: apps that accept one (Free My TV, Nuvio, the
 * browser) follow the cursor, click, drag and scroll. Registered only while the app is open.
 */
@SuppressLint("MissingPermission")
final class Hid {

    enum State { UNSUPPORTED, BUSY, NO_PERMISSION, BLUETOOTH_OFF, STARTING, WAITING_FOR_TV, CONNECTED }

    interface Listener { void onHidState(State s); }

    private static final byte KEYBOARD = 1, MOUSE = 2, SYSTEM = 3, CONSUMER = 4;

    /**
     * 0.23-beta.15: Bluetooth wake. Two more collections, after the mouse (and keyboard): Generic Desktop System Control
     * (report 3: Power Down, Sleep, Wake Up as bits) and Consumer Control (report 4: one 16-bit usage, Power is 0x30).
     * Settings > Bluetooth wake turns them off again, in case the TV stops taking the mouse with them.
     */
    private static final byte[] WAKE = bytes(
        0x05, 0x01, 0x09, 0x80, 0xA1, 0x01, 0x85, 0x03,
        0x19, 0x81, 0x29, 0x83, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x03, 0x81, 0x02,
        0x95, 0x05, 0x81, 0x01,
        0xC0,
        0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, 0x04,
        0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00,
        0xC0);

    boolean btWake() { return prefs.getBoolean("btWake", false); }   // 0.23-beta.16: off by default (no wake on the test TV)

    void btWake(boolean on, boolean permitted) {
        prefs.edit().putBoolean("btWake", on).apply();
        stop();
        start(permitted);
    }

    private byte[] descriptor() {
        byte[] base = keyboard() ? DESCRIPTOR : DESCRIPTOR_MOUSE;
        if (!btWake()) return base;
        byte[] out = new byte[base.length + WAKE.length];
        System.arraycopy(base, 0, out, 0, base.length);
        System.arraycopy(WAKE, 0, out, base.length, WAKE.length);
        return out;
    }

    /** A keyboard (report 1) and a mouse with a wheel and sideways scrolling (report 2). */
    private static final byte[] DESCRIPTOR = bytes(
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
        0xC0,
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x02, 0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x05, 0x81, 0x03,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
        0xC0, 0xC0);

    /**
     * 1.13: the mouse alone (the same report 2), the default. With a Bluetooth keyboard connected, the TV treats the
     * phone as a physical keyboard with its own layout (Arabic on the test TV) and converts typed text, even text sent
     * through its own keyboard, by that layout. Without it, typing goes through the TV's own keyboard, letter for
     * letter, in any language.
     */
    private static final byte[] DESCRIPTOR_MOUSE = bytes(
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x02, 0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x05, 0x81, 0x03,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
        0xC0, 0xC0);

    boolean keyboard() { return prefs.getBoolean("keyboard", false); }

    /** Bluetooth keyboard on or off: starts over with the new description of the device. */
    void keyboard(boolean on, boolean permitted) {
        prefs.edit().putBoolean("keyboard", on).apply();
        stop();
        start(permitted);
    }

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) b[i] = (byte) v[i];
        return b;
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor executor = Executors.newSingleThreadExecutor();
    private volatile BluetoothHidDevice hid;
    private volatile BluetoothDevice tv;
    private volatile boolean registered, started;
    private int generation;   // each start: a proxy that arrives after a stop is closed, not used
    private volatile State state = State.STARTING;
    private Listener listener;
    private int buttons;
    private String tvKey = "tv", tvName = "";   // which saved TV this phone connects to as a mouse

    Hid(Context c) {
        context = c.getApplicationContext();
        prefs = context.getSharedPreferences("hid", Context.MODE_PRIVATE);
    }

    State state() { return state; }

    /** The saved TV in use: its Bluetooth address is kept apart from the others'. */
    void setTv(String slot, String name) {
        tvKey = "tv".equals(slot) ? "tv" : "tv:" + slot;
        tvName = name == null ? "" : name;
    }
    boolean connected() { return state == State.CONNECTED; }
    void setListener(Listener l) { listener = l; }

    static boolean supported() { return Build.VERSION.SDK_INT >= 28; }

    private void set(State s) {
        state = s;
        main.post(() -> { if (listener != null) listener.onHidState(s); });
    }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    /** The phone's Bluetooth name, as the TV will list it. */
    String phoneName() {
        try { BluetoothAdapter a = adapter(); return a == null ? "this phone" : a.getName(); }
        catch (SecurityException e) { return "this phone"; }
    }

    // MARK: - Start and stop (with the app)

    void start(boolean permitted) {
        if (!supported()) { set(State.UNSUPPORTED); return; }
        if (!permitted) { set(State.NO_PERMISSION); return; }
        BluetoothAdapter a = adapter();
        if (a == null) { set(State.UNSUPPORTED); return; }
        if (!a.isEnabled()) { set(State.BLUETOOTH_OFF); return; }
        if (started && hid != null && registered) {
            // Kept running while the app was away (1.8): just make sure the TV is connected again.
            if (tv == null) reconnect();
            return;
        }
        // Started before but the phone's Bluetooth service let it go meanwhile (stuck on "Starting the mouse"
        // in 1.8): start over.
        if (started) stop();
        started = true;
        final int mine = ++generation;
        set(State.STARTING);
        boolean ok = a.getProfileProxy(context, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                if (mine != generation || !started) {
                    try { a.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy); } catch (RuntimeException ignored) {}
                    return;
                }
                hid = (BluetoothHidDevice) proxy;
                register();
            }
            @Override public void onServiceDisconnected(int profile) {
                if (mine != generation) return;
                hid = null; registered = false; tv = null;
                if (started) {
                    set(State.STARTING);
                    // Starts over by itself a moment later, instead of waiting for the app to be reopened.
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                        if (mine == generation && started && hid == null) { started = false; start(true); }
                    }, 1000);
                }
            }
        }, BluetoothProfile.HID_DEVICE);
        if (!ok) { started = false; set(State.UNSUPPORTED); }
    }

    /** Bluetooth was turned off or on while the app is open. */
    void bluetoothChanged(boolean on, boolean permitted) {
        stop();
        if (on) start(permitted); else set(State.BLUETOOTH_OFF);
    }

    void stop() {
        started = false;
        generation++;
        buttons = 0;
        try {
            if (hid != null) {
                if (tv != null) hid.disconnect(tv);
                if (registered) hid.unregisterApp();
                BluetoothAdapter a = adapter();
                if (a != null) a.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
            }
        } catch (SecurityException ignored) {}
        hid = null; registered = false; tv = null;
    }

    private void register() {
        if (hid == null) return;
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                Tv.NAME, keyboard() ? "Mouse and keyboard" : "Mouse", "Tizen Remote",
                keyboard() ? BluetoothHidDevice.SUBCLASS1_COMBO : BluetoothHidDevice.SUBCLASS1_MOUSE,
                descriptor());
        try {
            boolean ok = hid.registerApp(sdp, null, null, executor, new BluetoothHidDevice.Callback() {
                @Override public void onAppStatusChanged(BluetoothDevice device, boolean reg) {
                    registered = reg;
                    if (!reg) { set(State.STARTING); return; }
                    set(State.WAITING_FOR_TV);
                    reconnect();
                }
                @Override public void onConnectionStateChanged(BluetoothDevice device, int s) {
                    if (s == BluetoothProfile.STATE_CONNECTED) {
                        tv = device;
                        prefs.edit().putString(tvKey, device.getAddress()).apply();
                        set(State.CONNECTED);
                        if (wakeUntil > System.currentTimeMillis()) main.postDelayed(Hid.this::sendWake, 300);
                    } else if (s == BluetoothProfile.STATE_DISCONNECTED) {
                        if (device.equals(tv)) tv = null;
                        if (registered) {
                            set(State.WAITING_FOR_TV);
                            // The TV dropped the mouse: ask it to connect again, twice, a moment apart.
                            int mine2 = generation;
                            android.os.Handler hh = new android.os.Handler(android.os.Looper.getMainLooper());
                            hh.postDelayed(() -> { if (mine2 == generation && tv == null) reconnect(); }, 1500);
                            hh.postDelayed(() -> { if (mine2 == generation && tv == null) reconnect(); }, 5000);
                        }
                    }
                }
            });
            // Only one app at a time can be a Bluetooth mouse or keyboard on a phone.
            if (!ok) set(State.BUSY);
        } catch (SecurityException e) {
            set(State.NO_PERMISSION);
        }
    }

    /** Connects to the TV paired before (the one it last connected to, else a paired device that looks like a TV). */
    void reconnect() {
        if (hid == null || !registered) return;
        try {
            List<BluetoothDevice> now = hid.getConnectedDevices();
            if (!now.isEmpty()) { tv = now.get(0); set(State.CONNECTED); return; }
            BluetoothAdapter a = adapter();
            if (a == null) return;
            String saved = prefs.getString(tvKey, "");
            BluetoothDevice target = null;
            for (BluetoothDevice d : a.getBondedDevices()) {
                if (d.getAddress().equals(saved)) { target = d; break; }
            }
            if (target == null) {
                // Not connected before: a paired TV with this TV's name; for the first TV, any paired Samsung TV.
                String want = tvName.toLowerCase();
                for (BluetoothDevice d : a.getBondedDevices()) {
                    String n = d.getName() == null ? "" : d.getName();
                    boolean named = !want.isEmpty() && n.toLowerCase().contains(want);
                    // 0.23: the model name counts only for an install that had its TV before (not a fresh one).
                    boolean known = !"fresh".equals(context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("install", ""))
                            && n.contains("Q80C");
                    boolean anyTv = "tv".equals(tvKey) && (known || n.contains("[TV]") || n.toLowerCase().contains("samsung") && n.contains("TV"));
                    if (named || anyTv) { target = d; break; }
                }
            }
            if (target != null) hid.connect(target);
        } catch (SecurityException ignored) {}
    }

    // MARK: - 0.23-beta.15: Bluetooth wake

    private volatile long wakeUntil;
    private volatile java.util.function.Consumer<String> wakeLog;

    /** Asks the TV to connect (it may while in standby), then sends System Wake Up and Consumer Power. */
    void wake(java.util.function.Consumer<String> log) {
        wakeLog = log;
        if (!btWake()) { log.accept("Bluetooth wake: off in Settings"); return; }
        if (hid == null || !registered) { log.accept("Bluetooth wake: the phone isn't set up as the TV's mouse (" + state + ")"); return; }
        wakeUntil = System.currentTimeMillis() + 20_000;
        if (tv != null) { log.accept("Bluetooth wake: connected already, sending"); sendWake(); return; }
        log.accept("Bluetooth wake: asking the TV to connect");
        reconnect();
    }

    private void sendWake() {
        BluetoothDevice d = tv;
        java.util.function.Consumer<String> log = wakeLog;
        if (hid == null || d == null) return;
        wakeUntil = 0;
        try {
            boolean a = hid.sendReport(d, SYSTEM, new byte[]{0x04});
            main.postDelayed(() -> { try { hid.sendReport(d, SYSTEM, new byte[]{0x00}); } catch (RuntimeException ignored) {} }, 100);
            boolean b = hid.sendReport(d, CONSUMER, new byte[]{0x30, 0x00});
            main.postDelayed(() -> { try { hid.sendReport(d, CONSUMER, new byte[]{0x00, 0x00}); } catch (RuntimeException ignored) {} }, 150);
            if (log != null) log.accept("Bluetooth wake: System Wake Up " + (a ? "sent" : "refused") + ", Power " + (b ? "sent" : "refused"));
        } catch (RuntimeException e) {
            if (log != null) log.accept("Bluetooth wake: " + e);
        }
    }

    // MARK: - Mouse

    /** Moves by dx, dy (in mouse counts), with the button held if a drag is on. */
    void move(int dx, int dy) {
        while (dx != 0 || dy != 0) {
            int x = clamp(dx), y = clamp(dy);
            mouse(buttons, x, y, 0, 0);
            dx -= x; dy -= y;
        }
    }

    void click() {
        mouse(1, 0, 0, 0, 0);
        main.postDelayed(() -> mouse(0, 0, 0, 0, 0), 25);
    }

    void hold(boolean down) { buttons = down ? 1 : 0; mouse(buttons, 0, 0, 0, 0); }

    void rightClick() {
        mouse(2, 0, 0, 0, 0);
        main.postDelayed(() -> mouse(0, 0, 0, 0, 0), 25);
    }

    /** Wheel steps: positive scrolls up (vertical) or right (sideways). */
    void scroll(int vertical, int sideways) { mouse(buttons, 0, 0, clamp(vertical), clamp(sideways)); }

    private static int clamp(int v) { return Math.max(-127, Math.min(127, v)); }

    private void mouse(int b, int x, int y, int wheel, int pan) {
        BluetoothDevice d = tv;
        if (hid == null || d == null) return;
        try { hid.sendReport(d, MOUSE, new byte[]{(byte) b, (byte) x, (byte) y, (byte) wheel, (byte) pan}); }
        catch (SecurityException ignored) {}
    }

    // MARK: - Keyboard (US layout: what a keyboard can type; other letters go through the TV's own text request)

    static final int ENTER = 0x28, BACKSPACE = 0x2A;

    /** Whether every character can be typed as keys. */
    static boolean typeable(String s) {
        for (int i = 0; i < s.length(); i++) if (code(s.charAt(i)) == 0) return false;
        return true;
    }

    void type(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int k = code(c);
            if (k != 0) key(k, shifted(c));
        }
    }

    void key(int code, boolean shift) {
        keyboard(shift ? 0x02 : 0, code);
        keyboard(0, 0);
    }

    private void keyboard(int mods, int code) {
        if (!keyboard()) return;
        BluetoothDevice d = tv;
        if (hid == null || d == null) return;
        try { hid.sendReport(d, KEYBOARD, new byte[]{(byte) mods, 0, (byte) code, 0, 0, 0, 0, 0}); }
        catch (SecurityException ignored) {}
    }

    private static final String PLAIN = "1234567890-=[]\\;'`,./", SHIFTED = "!@#$%^&*()_+{}|:\"~<>?";
    private static final int[] PLAIN_CODES = {0x1E, 0x1F, 0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x2D, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38};

    static int code(char c) {
        if (c >= 'a' && c <= 'z') return 0x04 + (c - 'a');
        if (c >= 'A' && c <= 'Z') return 0x04 + (c - 'A');
        if (c == ' ') return 0x2C;
        if (c == '\n') return ENTER;
        int i = PLAIN.indexOf(c);
        if (i >= 0) return PLAIN_CODES[i];
        i = SHIFTED.indexOf(c);
        if (i >= 0) return PLAIN_CODES[i];
        return 0;
    }

    static boolean shifted(char c) { return (c >= 'A' && c <= 'Z') || SHIFTED.indexOf(c) >= 0; }
}
