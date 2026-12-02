package io.tizenremote;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.RemoteViews;
import android.widget.Toast;

import java.util.List;

/**
 * 1.18: the remote away from the app. The same buttons in the notifications and on the lock screen (shown while the
 * TV is on, for up to 4 hours), and, for opening the app, the Quick Settings tile (RemoteTile). Each button is a
 * broadcast to this receiver, which does what the app's own button does (Actions).
 */
public class Controls extends BroadcastReceiver {
    static final String ACTION = "io.tizenremote.CONTROL";
    private static final String CHANNEL = "controls";
    static final int ID = 5;
    private static final Handler main = new Handler(Looper.getMainLooper());

    @Override public void onReceive(Context c, Intent i) {
        String cmd = i.getStringExtra("cmd");
        Tv tv = Tv.get(c);
        if (cmd == null || tv.host().isEmpty()) return;
        Prefs p = new Prefs(c);
        Actions.Say say = m -> Toast.makeText(c.getApplicationContext(), m, Toast.LENGTH_SHORT).show();
        switch (cmd) {
            case "t0": case "t1": case "t2": {
                List<String> tiles = p.tiles();
                int n = cmd.charAt(1) - '0';
                if (n < tiles.size()) Actions.open(c, tiles.get(n), say);
                break;
            }
            case "volup": Actions.volume(c, 1); break;
            case "voldown": Actions.volume(c, -1); break;
            case "play": Actions.playPause(c); break;
            case "mute": tv.key("KEY_MUTE"); Tv.muted = !Tv.muted; show(c); break;
            case "home": Actions.home(c); break;
            case "back": tv.key("KEY_RETURN"); break;
            default: break;
        }
        // 1.22: Android may close an app it started only for this press as soon as onReceive returns, before the key
        // has gone out. The press is kept open until it has (well under a second when connected, 5 s at most).
        PendingResult r = goAsync();
        tv.whenIdle(r::finish, 5000);
        // A key needs the remote connection: it's held while that opens (a few seconds at most), then sent. The
        // connection is let go 3 minutes later, as when the app goes away.
        main.removeCallbacks(letGo);
        main.postDelayed(letGo, 180_000);
        // 1.20: 1.18 and 1.19 held each press open for 9 seconds, and Android waits for that before delivering the next
        // press, so quick presses arrived seconds late. 1.22 holds it only until the key has gone out.
    }

    private static final Runnable letGo = () -> {
        if (!MainActivity.shown && MainActivity.lastShown < System.currentTimeMillis() - 170_000) Tv.disconnectIfAny();
    };

    // MARK: - The buttons, for the notification

    static PendingIntent command(Context c, String cmd) {
        Intent i = new Intent(c, Controls.class).setAction(ACTION + "." + cmd).putExtra("cmd", cmd)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND);   // the quick queue, as for a tap the person is waiting on
        return PendingIntent.getBroadcast(c, cmd.hashCode(), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 40, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static Bitmap icon(String svg, int color, boolean fill) {
        Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Drawable d = Icons.of(svg, color, fill);
        d.setBounds(0, 0, 96, 96);
        d.draw(new Canvas(b));
        return b;
    }

    /** A tile's picture: a screen or a game controller for an input, the app's logo where the remote has one. */
    static Bitmap tileIcon(Context c, String id, int color) {
        if (id.equals("input:4")) return icon(Icons.GAMEPAD, color, false);
        if (id.startsWith("input:")) return icon(Icons.MONITOR, color, false);
        String i = id.toLowerCase(java.util.Locale.ROOT);
        int res = 0;
        if (i.contains("nuvio")) res = R.drawable.logo_nuvio;
        else if (i.contains("netflix")) res = R.drawable.logo_netflix;
        else if (i.contains("youtube") || i.contains("tizentube")) res = R.drawable.logo_youtube;
        else if (i.contains("primevideo")) res = R.drawable.logo_prime;
        else if (i.contains("spotify")) res = R.drawable.logo_spotify;
        else if (i.contains("plex")) res = R.drawable.logo_plex;
        else if (i.contains("crunchyroll")) res = R.drawable.logo_crunchyroll;
        if (res != 0) {
            Bitmap b = BitmapFactory.decodeResource(c.getResources(), res);
            if (b != null) return b;
        }
        return icon(Icons.APP, color, true);
    }

    /** One button: its icon and what it sends. */
    static void control(Context c, RemoteViews v, int box, int img, String cmd, String svg, int color, boolean solid, String desc) {
        v.setImageViewBitmap(img, icon(svg, color, solid));
        v.setOnClickPendingIntent(box, command(c, cmd));
        v.setContentDescription(box, desc);
    }

    /** The everyday controls: volume, mute, play/pause, Home and Back (only the ones the layout has). */
    static void controls(Context c, RemoteViews v, int color, int playColor, boolean back, boolean home) {
        control(c, v, R.id.voldown, R.id.voldowni, "voldown", Icons.VOL_DOWN, color, false, "Volume down");
        control(c, v, R.id.volup, R.id.volupi, "volup", Icons.VOL_UP, color, false, "Volume up");
        // 0.23-beta.2: red while the TV's sound is off (as far as the phone knows).
        control(c, v, R.id.mute, R.id.mutei, "mute", Icons.MUTE, Tv.muted ? 0xFFFF453A : color, false, Tv.muted ? "Unmute" : "Mute");
        control(c, v, R.id.play, R.id.playi, "play", Icons.PLAY, playColor, true, "Play or pause");
        if (home) control(c, v, R.id.home, R.id.homei, "home", Icons.HOME, color, false, "Home");
        if (back) control(c, v, R.id.back, R.id.backi, "back", Icons.BACK, color, false, "Back");
    }

    /** The first three tiles, whatever they are on this TV (inputs or apps), with their names. */
    static void sources(Context c, RemoteViews v, int color) {
        Prefs p = new Prefs(c);
        List<String> tiles = p.tiles();
        int[][] ids = {{R.id.t0, R.id.t0i, R.id.t0l}, {R.id.t1, R.id.t1i, R.id.t1l}, {R.id.t2, R.id.t2i, R.id.t2l}};
        for (int n = 0; n < 3 && n < tiles.size(); n++) {
            String e = tiles.get(n);
            String own = p.tileName(n, Actions.idOf(e));   // 0.23-beta.7: a tile's own name
            String name = own.isEmpty() ? Prefs.clean(Actions.nameOf(e)) : own;
            if (name.isEmpty()) name = Actions.idOf(e);   // 0.23-beta.18: never a blank tile
            v.setImageViewBitmap(ids[n][1], tileIcon(c, Actions.idOf(e), color));
            v.setTextViewText(ids[n][2], name);
            v.setContentDescription(ids[n][0], name);
            v.setOnClickPendingIntent(ids[n][0], command(c, "t" + n));
        }
    }

    // MARK: - The notification (and the lock screen)

    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    /** Shown when the app goes away with the TV on; silent; gone after 4 hours, or when the TV is turned off. */
    static void show(Context c) {
        if (!new Prefs(c).lockControls() || !allowed(c)) return;
        try { ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(ID, build(c)); } catch (SecurityException ignored) {}
    }

    /** The controls notification itself (0.23-beta.6: also what keeps the remote connected, LinkService). */
    static Notification build(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "TV controls", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        ch.setDescription("Volume, play and Home from the notifications and the lock screen; sources when pulled down");
        nm.createNotificationChannel(ch);

        boolean night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int color = night ? 0xFFF2F2F7 : 0xFF1C1C1E;
        // 1.19: the collapsed notification (and the lock screen) holds the everyday controls only, so a source is
        // never changed by accident; the sources come when it's pulled down.
        RemoteViews small = new RemoteViews(c.getPackageName(), R.layout.notif_small);
        controls(c, small, color, color, false, true);
        RemoteViews big = new RemoteViews(c.getPackageName(), R.layout.notif_big);
        controls(c, big, color, color, true, true);
        sources(c, big, color);

        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(Tv.get(c).tvName())
                .setContentText("TV remote")
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setCustomContentView(small)
                .setCustomBigContentView(big)
                .setContentIntent(openApp(c))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_STATUS)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setColor(0xFF2C6BED)
                .setTimeoutAfter(4 * 3600_000L)
                .build();
        return n;
    }

    /** 0.23-beta.7: shown again with what changed (a renamed tile), only if it's showing. */
    static void refresh(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        for (android.service.notification.StatusBarNotification n : nm.getActiveNotifications()) if (n.getId() == ID) { show(c); return; }
    }

    static void hide(Context c) {
        LinkService.stop(c);
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(ID);
    }
}
